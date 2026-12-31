package starmarket;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.util.MutableValue;
import com.thoughtworks.xstream.XStream;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import starmarket.model.*;
import static starmarket.Tests.*;
import static starmarket.model.Exchange.*;

/** Exercise the real scheduler against public API interfaces, without touching live campaigns. */
final class CampaignTest extends Campaign.Host {
    private final Thread gameThread = Thread.currentThread();
    private final Map<String,Object> store = new HashMap<>();
    private final MutableValue cash = new MutableValue(2_000_000);
    private LocalDate date = LocalDate.of(206,12,30);
    private boolean paused, blockade, failWrite, failNotifications;
    private int alerts, payments;
    private GameState state=GameState.CAMPAIGN;
    private int reads;
    private Campaign run;

    private void guard() { if(Thread.currentThread()!=gameThread) throw new AssertionError("Off-thread game access"); }
    long day() { guard(); return date.toEpochDay(); }
    long dayKey() { return day(); }
    boolean paused() { guard(); return paused; }
    boolean inCampaign() { guard(); return state==GameState.CAMPAIGN; }
    MutableValue balance() { guard(); return cash; }
    void save(Book b) {
        guard();
        if (failWrite) throw new IllegalArgumentException("Simulated commit failure");
        store.put(StarMarketPlugin.KEY,b);
    }
    void notifyPayment(long amount) {
        guard();
        payments++;
        if (failNotifications) throw new IllegalStateException("Payment UI unavailable");
    }
    void notifyAlert(String message) {
        guard();
        alerts++;
        if (failNotifications) throw new IllegalStateException("Alert UI unavailable");
    }
    Book.Signal read(Book.Spec s,Map<String,MarketAPI> markets) {
        guard();
        reads++;
        Book.Signal input=new Book.Signal();
        input.location="Sindria";
        input.factionName="Example Faction";
        input.commodityName="Example Product";
        input.size=input.supply=7;
        input.disrupted=blockade;
        return input;
    }
    private void flush() throws Exception {
        long until=System.nanoTime()+5_000_000_000L;
        do {
            run.advance(.1f);
            if (run.ready()) return;
            Thread.sleep(1);
        } while (System.nanoTime()<until);
        throw new AssertionError("scheduler stopped "+run.status());
    }
    private String test(boolean background) throws Exception {
        Config cfg=load();
        cfg.rules.background=background;
        Book b=new Book(123,date.toEpochDay());
        b.stocks.put("apc",new Book.Company(cfg.definitions.get("apc"),b.day));
        run=new Campaign(cfg,b,this);
        flush();
        int initial=reads;
        for (int i=0;i<200;i++) run.advance(.01f);
        check(reads==initial,"no market polling while idle");
        var ticket=quote(b.stocks.get("apc"),cfg.rules,true,100);
        failWrite=true;
        rejects(()->run.command(0,draft->trade(draft,draft.stocks.get("apc"),ticket,cfg.rules,run.fleet())));
        check(run.fleet()==200000000 && run.book().stocks.get("apc").held==0 && run.book().revision==0,"rollback");
        failWrite=false;
        run.command(0,draft->trade(draft,draft.stocks.get("apc"),ticket,cfg.rules,run.fleet()));
        check(run.fleet()+run.book().wallet==200000000+ticket.transfer(),"credit transfer");
        rejects(()->run.command(0,draft->trade(draft,draft.stocks.get("apc"),ticket,cfg.rules,run.fleet())));
        check(run.book().stocks.get("apc").held==100,"double click");
        date=date.plusDays(2);
        paused=true;
        run.advance(1);
        check(run.book().day==b.day,"pause");
        paused=false;
        state=GameState.COMBAT;
        run.advance(1);
        check(run.book().day==b.day,"combat");
        state=GameState.CAMPAIGN;
        run.saving=true;
        run.advance(1);
        check(run.book().day==b.day,"save lock");
        run.saving=false;
        run.reportEconomyMonthEnd();
        run.reportEconomyTick(0);
        flush();
        check(run.book().stocks.get("apc").dividends>0,"payout");
        long credits=run.fleet()+run.book().wallet;
        run.reportEconomyMonthEnd();
        flush();
        check(credits==run.fleet()+run.book().wallet,"duplicate month callback");
        date=date.plusDays(95);
        run.advance(.2f);
        check(!run.ready(),"multiple elapsed months");
        rejects(()->run.command(run.book().revision,draft->{}));
        XStream xml=serializer();
        String saved=xml.toXML(store.get(StarMarketPlugin.KEY));
        check(!saved.contains("Example Faction") && !saved.contains("Example Product"),"display names stay out of saves");
        run.dispose();
        Book restored=(Book)xml.fromXML(saved);
        run=new Campaign(cfg,restored,this);
        flush();
        Book.Signal live=run.book().observations.get("apc");
        check("Example Faction".equals(live.factionName) && "Example Product".equals(live.commodityName),
                "restore display names while replaying saved inputs");
        check(run.book().day==date.toEpochDay() && run.book().pending.isEmpty(),"pending replay");
        long after=run.book().stocks.get("apc").dividends;
        check(run.fleet()+run.book().wallet==200000000+ticket.transfer()+after,"no duplicate settlement after reload");
        blockade=true;
        run.reportEconomyTick(1);
        flush();
        date=date.plusDays(55);
        flush();
        check(run.book().stocks.get("apc").profit()<0,"model sees disruption");
        run.dispose();
        return xml.toXML(run.book());
    }
    // Install controllable futures only in the fixture. Production code has no testing switches.
    private void failures() throws Exception {
        Config cfg=load();
        Book b=new Book(41,day());
        Book.Company c=new Book.Company(cfg.definitions.get("apc"),day());
        c.held=200;
        b.stocks.put("apc",c);
        run=new Campaign(cfg,b,this);
        var field=Campaign.class.getDeclaredField("worker");
        field.setAccessible(true);
        Worker worker=(Worker)field.get(run);
        var task=Worker.class.getDeclaredField("task");
        task.setAccessible(true);
        long cashBefore=run.fleet();
        Book reference=b.snapshot();
        var delayed=new CompletableFuture<Worker.Output>();
        task.set(worker,delayed);
        date=date.plusDays(2);
        run.advance(1);
        var first=Worker.calculate(b.snapshot(),cfg.rules,b.pending.get(0));
        date=date.plusDays(65);
        for (int i=0;i<200;i++) run.advance(.01f);
        check(b.pending.size()==2 && run.fleet()==cashBefore && !run.ready(),"slow worker retains all pending days");
        delayed.complete(first);
        run.saving=true;
        run.advance(1);
        check(run.book()==b && run.fleet()==cashBefore,"completed work deferred during save");
        run.saving=false;
        paused=true;
        run.advance(1);
        long paid=run.fleet();
        check(paid>cashBefore && run.book().pending.size()==1,"delayed first payment");
        task.set(worker,CompletableFuture.completedFuture(first));
        run.advance(1);
        check(paid==run.fleet() && run.book().pending.size()==1,"stale duplicate ignored");
        task.set(worker,CompletableFuture.failedFuture(new IllegalStateException("test calculation failure")));
        paused=false;
        flush();
        Simulation.advance(reference,cfg.rules,b.observations,day());
        var actual=run.book().stocks.get("apc");
        var expected=reference.stocks.get("apc");
        check(!worker.busy() && run.fleet()+run.book().wallet==cashBefore+reference.wallet,
              "synchronous retry reconciles all payments");
        check(actual.dividends==expected.dividends && run.book().ledger.equals(reference.ledger)
              && Arrays.equals(actual.closes,expected.closes),"fallback preserves history and ledger");
        run.dispose();
        long committed=run.fleet();
        run.advance(1);
        check(run.isDone() && committed==run.fleet(),"retired campaign cannot publish");
    }
    private void notificationFailures(boolean background) throws Exception {
        Config cfg=load();
        cfg.rules.background=background;
        Book b=new Book(41,day());
        Book.Company c=new Book.Company(cfg.definitions.get("apc"),day());
        b.stocks.put("apc",c);
        c.held=200;
        c.quote=100;
        priceAlert(b,c,true,108);
        failNotifications=true;
        run=new Campaign(cfg,b,this);
        try {
            long before=run.fleet();
            date=date.plusDays(2);
            flush();
            long earned=run.book().stocks.get("apc").dividends;
            check(alerts==1 && payments==1 && run.book().alertCount==1 && earned>0,
                    "independent notifications after settlement");
            date=date.plusDays(1);
            flush();
            var sync=Campaign.class.getDeclaredField("sync");
            sync.setAccessible(true);
            check(sync.getBoolean(run)!=background && run.ready(),"UI failure preserves execution mode");
            check(run.fleet()+run.book().wallet==before+earned && alerts==1 && payments==1,
                    "notification failures never replay credits or alerts");
        } finally { run.dispose(); }
    }
    private void missingDefinition() throws Exception {
        Config cfg=load();
        Book b=new Book(8,day());
        for(var d:cfg.definitions.values()) b.stocks.put(d.id,new Book.Company(d,day()));
        Book.Company held=b.stocks.get("apc");
        held.held=80;
        held.cost=800000;
        var d=cfg.definitions.remove("apc");
        run=new Campaign(cfg,b,this);
        check(held.suspended() && held.held==80 && held.cost==800000,"removed definition preserves position");
        rejects(()->quote(held,cfg.rules,true,1));
        var ticket=quote(b.stocks.get("ccs"),cfg.rules,true,5);
        run.command(b.revision,draft->trade(draft,draft.stocks.get("ccs"),ticket,cfg.rules,run.fleet()));
        check(run.book().stocks.get("ccs").held==5,"unrelated listing still trades");
        run.dispose();
        cfg.definitions.put("apc",d);
        run=new Campaign(cfg,run.book(),this);
        check(!run.book().stocks.get("apc").suspended(),"restored listing resumes");
        run.dispose();
    }
    static void verify() throws Exception {
        String serial=new CampaignTest().test(false);
        String parallel=new CampaignTest().test(true);
        check(serial.equals(parallel),"campaign replay parity");
        var log=Global.getLogger(Campaign.class);
        var output=new java.io.StringWriter();
        var capture=new org.apache.log4j.WriterAppender(new org.apache.log4j.PatternLayout("%m%n"),output);
        boolean previous=log.getAdditivity();
        log.setAdditivity(false);
        log.addAppender(capture);
        try {
            new CampaignTest().failures();
            new CampaignTest().notificationFailures(false);
            new CampaignTest().notificationFailures(true);
            new CampaignTest().missingDefinition();
        } finally {
            log.removeAppender(capture);
            log.setAdditivity(previous);
            capture.close();
        }
        check(output.toString().contains("retrying on campaign thread") && output.toString().contains("suspended apc"),
              "actionable diagnostics for failure and missing content");
        check(output.toString().contains("could not display alert") && output.toString().contains("could not display payment"),
              "diagnostics for skipped notifications");
        long deadline=System.nanoTime()+2_000_000_000L;
        boolean alive;
        do {
            alive=Thread.getAllStackTraces().keySet().stream().anyMatch(t->t.getName().equals("StarMarket-finance"));
            if(!alive) break;
            Thread.sleep(5);
        } while(System.nanoTime()<deadline);
        check(!alive,"worker shutdown after campaign replacement");
    }
}
