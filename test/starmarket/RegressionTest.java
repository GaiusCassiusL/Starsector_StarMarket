package starmarket;

import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.util.MutableValue;
import java.util.*;
import starmarket.model.Book;
import starmarket.model.Simulation;
import static starmarket.model.Book.*;
import static starmarket.Tests.*;

/** Boundary cases from the 1.1.0 review, using the production scheduler and serializer. */
final class RegressionTest extends Campaign.Host {
    private long today;
    private int reads;
    private boolean outage;
    private final MutableValue credits=new MutableValue(450000);
    long day() { return today; }
    long dayKey() { return today; }
    boolean inCampaign() { return true; }
    boolean paused() { return false; }
    MutableValue balance() { return credits; }
    void save(Book b) {}
    void notifyPayment(long amount) {}
    Signal read(Spec d,Map<String,MarketAPI> cache) {
        reads++;
        Signal signal=new Signal();
        signal.size=signal.supply=d.size;
        signal.location=d.market;
        signal.disrupted=outage;
        return signal;
    }

    private void frame(Campaign run) {
        int before=reads;
        run.advance(.01f);
        if (reads-before>Campaign.READS_PER_FRAME)
            throw new AssertionError("Frame read "+(reads-before)+" companies");
    }
    private void settle(Campaign run) throws Exception {
        long stop=System.nanoTime()+3_000_000_000L;
        do {
            frame(run);
            if (run.ready()) return;
            Thread.sleep(1);
        } while (System.nanoTime()<stop);
        throw new AssertionError("Timed out at "+date(run.book().day));
    }
    private Campaign reload(Campaign run,Config cfg) {
        run.beforeSave();
        var xml=serializer();
        String saved=xml.toXML(run.book());
        run.dispose();
        Book restored=(Book)xml.fromXML(saved);
        restored.migrate();
        return new Campaign(cfg,restored,this);
    }
    private String saveAtTick(boolean worker,boolean partial,boolean reload) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            if (partial) {
                run.reportEconomyMonthEnd();
                frame(run);
            }
            outage=true;
            run.reportEconomyTick(0);
            if (reload) run=reload(run,cfg);
            for (int i=0;i<80;i++) frame(run);
            check(run.book().observations.values().stream().allMatch(s->s.disrupted),
                  "latest tick survives save before first read and during another pass");
            today+=6;
            settle(run);
            Company c=run.book().stocks.get("apc");
            check(c.reason.contains("Disrupted") && c.quote<9000,"outage affects saved close");
            return serializer().toXML(run.book());
        } finally { run.dispose(); }
    }

    private void crossDate(boolean worker,boolean saveDuringPass) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=Bench.roster(48);
        today=b.day;
        b.stocks.get("apc").held=1000;
        Book expected=b.snapshot();
        var inputs=signals(expected);
        Campaign run=new Campaign(cfg,b,this);
        try {
            today+=23;
            outage=true;
            run.reportEconomyTick(1);
            frame(run);
            Simulation.advance(expected,cfg.rules,inputs,today);
            inputs.values().forEach(s->s.disrupted=true);
            int before=reads;
            today+=12;
            frame(run);
            check(reads-before<=8 && !run.ready(),"date change defers incomplete close");
            if (saveDuringPass) run=reload(run,cfg);
            settle(run);
            Simulation.advance(expected,cfg.rules,inputs,today);
            check(run.fleet()+run.book().wallet==45000000+expected.wallet,"historical payout once");
            for (Company c : run.book().stocks.values()) {
                Company ref=expected.stocks.get(c.spec.id);
                check(Arrays.equals(c.closes,ref.closes) && c.cash==ref.cash && c.lastDividend==ref.lastDividend,
                      "dated input before and after crossing "+c.spec.ticker);
            }
            // A second burst can span several dates without forcing the remaining reads into a frame.
            outage=false;
            run.reportEconomyTick(2);
            for (int i=0;i<8;i++) { frame(run); today++; }
            settle(run);
            inputs.values().forEach(s->s.disrupted=false);
            Simulation.advance(expected,cfg.rules,inputs,today);
            check(run.book().day==today && run.book().pending.isEmpty() &&
                    run.book().stocks.values().stream().allMatch(c->Arrays.equals(c.closes,expected.stocks.get(c.spec.id).closes)),
                    "no lost or repeated days during fast forward");
        } finally { run.dispose(); }
    }

    private static void quarters() {
        Book b=start();
        Company c=b.stocks.get("apc");
        c.nextOffer=Long.MAX_VALUE;
        c.held=1000;
        var inputs=signals(b);
        long start=b.day;
        Simulation.advance(b,config.rules,inputs,start+89);
        long previousCash=c.cash, previousPaid=b.wallet, previousQuote=c.quote;
        check(c.days==30 && c.months==2,"March 31 setup");
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,start+90);
        check(c.suspended() && c.statementDays==30 && c.lastClose==b.day && c.profit()==11612903,
              "partially observed March settled through day 30");
        check(c.distributed==5806451 && c.lastDividend==58064 && c.cash-previousCash==c.profit()-c.distributed
                && b.wallet-previousPaid==c.lastDividend,"partial dividend, company and player reconcile");
        check(c.quote==previousQuote-58 && c.close(0)==c.quote,"partial dividend adjusts marked quote once");
        check(c.reportDay==b.day && c.reportMonths==3 && c.reportSales==160000000+c.revenue &&
                c.months==0 && c.quarterSales==0,"quarter on missing date");
        long paid=b.wallet;
        Simulation.advance(b,config.rules,inputs,b.day);
        check(b.wallet==paid,"repeated cutoff ignored");
        inputs.get("apc").missing=false;
        Simulation.advance(b,config.rules,inputs,start+181);
        check(c.reportMonths==3 && c.reportSales==240000000,"July report covers only April through June");
        long last=c.lastClose, dividend=c.lastDividend;
        paid=b.wallet;
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,start+273);
        check(c.reportMonths==0 && c.reportDay==b.day && c.lastClose==last && c.lastDividend==dividend &&
                b.wallet==paid,"wholly missing quarter preserves last statement without repaying");
        inputs.get("apc").missing=false;
        Simulation.advance(b,config.rules,inputs,start+334);
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,start+365);
        check(c.reportMonths==2 && c.months==0 && c.reportSales==160000000,"wholly missing December rolls quarter");
    }

    private static void upgrade() {
        Book b=start();
        Company c=b.stocks.get("ipg");
        c.spec=c.spec.copy();
        c.spec.commodity="ore";
        c.held=100;
        c.cost=380000;
        b.schema=4;
        b.day+=90;
        c.months=2;
        c.quarterSales=1000;
        c.reportMonths=5;
        b.observations=signals(b);
        b.observations.get("ipg").supply=0;
        b.pending.add(new Interval(b.day+2,b.observations));
        b.migrate();
        check(c.spec.commodity.equals("organics") && c.held==100 && c.cost==380000 && c.count==1,
              "migrate existing IPG stock without altering holdings");
        check(!b.observations.containsKey("ipg") && b.pending.get(0).inputs.get("ipg").supply==0,
              "refresh current IPG only, preserve historical inputs");
        check(c.months==0 && c.quarterSales==0 && c.reportMonths==0,"clear contaminated legacy quarters");
        Industry mine=LocalListingsTest.industry("mining",false,LocalListingsTest.output("organics",4));
        check(Campaign.Host.hasOutput(c.spec,mine),"Cethlenn has local production");
        Spec old=c.spec.copy();
        old.commodity="ore";
        check(!Campaign.Host.hasOutput(old,mine),"imports do not substitute for an absent product");
        check(Campaign.Host.hasOutput(b.stocks.get("ccs").spec,LocalListingsTest.industry("spaceport",false)),
              "nonproducing service issuer");
    }

    private static void tickers() throws Exception {
        Book b=start();
        LocalListingsTest host=new LocalListingsTest();
        host.populate(2);
        LocalListings.discover(b,16,host);
        List<Company> locals=b.stocks.values().stream().filter(c->c.spec.generated).toList();
        Company first=locals.get(0);
        String ticker=first.spec.ticker, id=first.spec.id;
        first.held=99;
        first.cost=330000;
        Config expanded=load();
        Spec added=expanded.definitions.get("apc").copy();
        added.id="new_entry";
        added.ticker=ticker;
        expanded.definitions.put(added.id,added);
        StarMarketPlugin.registerListings(expanded,b);
        check(first==b.stocks.get(id) && first.held==99 && first.cost==330000 &&
              first.spec.ticker.equals(ticker+"3") && locals.get(1).spec.ticker.equals(ticker+"2") &&
              b.stocks.get(added.id).spec.ticker.equals(ticker),"reserve unaffected tickers and keep local holding");
        check(b.stocks.values().stream().map(c->c.spec.ticker).distinct().count()==b.stocks.size(),"unique across roster");
        var xml=serializer();
        String saved=xml.toXML(b);
        Book restored=(Book)xml.fromXML(saved);
        StarMarketPlugin.registerListings(expanded,restored);
        check(xml.toXML(restored).equals(saved),"no ticker churn or duplicate announcements on reload");
    }

    static void verify() throws Exception {
        quarters();
        upgrade();
        tickers();
        for (boolean worker : new boolean[]{false,true}) {
            for (boolean partial : new boolean[]{false,true}) {
                String control=new RegressionTest().saveAtTick(worker,partial,false);
                String restored=new RegressionTest().saveAtTick(worker,partial,true);
                check(control.equals(restored),"save after notification matches uninterrupted run");
                new RegressionTest().crossDate(worker,partial);
            }
        }
    }
}
