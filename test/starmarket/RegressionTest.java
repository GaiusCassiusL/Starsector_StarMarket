package starmarket;

import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.util.MutableValue;
import java.util.*;
import starmarket.model.Book;
import starmarket.model.Exchange;
import starmarket.model.Simulation;
import static starmarket.model.MarketData.*;
import static starmarket.model.Book.*;
import static starmarket.Tests.*;

/** Boundary cases using the production scheduler and serializer. */
final class RegressionTest extends Campaign.Host {
    private long today;
    private int reads, alerts;
    private boolean outage, paused, missing;
    private final MutableValue credits=new MutableValue(450000);
    long day() { return today; }
    long dayKey() { return today; }
    boolean inCampaign() { return true; }
    boolean paused() { return paused; }
    MutableValue balance() { return credits; }
    void save(Book b) {}
    void notifyPayment(long amount) {}
    void notifyAlert(String message) { alerts++; }
    Signal read(Spec d,Map<String,MarketAPI> cache) {
        reads++;
        Signal signal=new Signal();
        signal.size=signal.supply=d.size;
        signal.location=d.market;
        signal.disrupted=outage;
        signal.missing=missing && d.id.equals("apc");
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

    private void overlap(boolean worker,boolean save,boolean partial) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        today=start().day+30; // Operations start on 31 January.
        Book b=new Book(4951,today);
        StarMarketPlugin.registerListings(cfg,b);
        for (Company c:b.stocks.values()) c.held=100;
        Campaign run=new Campaign(cfg,b,this);
        try {
            int before=reads;
            outage=true;
            run.reportEconomyTick(0);
            if (partial) frame(run);
            int captured=reads-before;
            check(captured<=8 && (captured>0)==partial,"bounded January pass");
            today++;
            outage=false;
            run.reportEconomyMonthEnd();
            check(reads-before==captured,"new tick cannot drain stale work from live markets");
            if (save) run=reload(run,cfg);
            settle(run);
            check(run.fleet()+run.book().wallet==45000000 && run.book().ledger.stream().noneMatch(x->x.contains("+")),
                    "February recovery paid no January dividends");
            int active=0;
            for (Company c:run.book().stocks.values()) {
                if (c.statementDays>0) {
                    active++;
                    check(c.reason.contains("Disrupted") && c.profit()<0,"known January outage");
                } else check(c.count==1 && c.cash==c.initialCash(),"unseen days keep prior mark and cash");
                check(!c.suspended() && c.dividends==0,"resumed and no phantom payout");
            }
            check(active==captured,"settle only the January observations actually captured");
            today++;
            settle(run);
            check(run.book().stocks.values().stream().allMatch(c->c.days==1 && c.reason.contains("Routine")),
                    "all companies reflect recovery on 1 February");
        } finally { run.dispose(); }
    }
    private void repeatedOverlap(boolean worker,int framesBeforeReplacement) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            // Repeatedly interrupt each pass after one frame. At least one
            // issuer must be served per pass even on a slow machine.
            for (int i=0;i<b.stocks.size();i++) {
                run.reportEconomyTick(i);
                if (framesBeforeReplacement>=0) {
                    for (int n=0;n<framesBeforeReplacement;n++) frame(run);
                    run.reportEconomyMonthEnd();
                }
                frame(run);
                today++;
            }
            run.reportEconomyTick(0);
            settle(run);
            check(run.book().stocks.values().stream().allMatch(c->c.count>=2 && !c.suspended()),
                    "overlapping passes cannot starve the end of the roster");
        } finally { run.dispose(); }
    }
    private String offerAcrossReload(boolean worker,boolean savedMissing,boolean restore) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        b.stocks.keySet().retainAll(Set.of("apc"));
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            Company apc=b.stocks.get("apc");
            var ticket=Exchange.quote(apc,cfg.rules,true,100);
            long available=run.fleet();
            run.command(b.revision,draft->Exchange.trade(draft,draft.stocks.get("apc"),ticket,cfg.rules,available));
            today=apc.nextOffer;
            settle(run);
            Offer offer=run.book().stocks.get("apc").offer;
            check(offer!=null && offer.entitlement==10,"APC rights available");
            long funds=run.fleet();
            run.command(run.book().revision,draft->Exchange.subscribe(draft,draft.stocks.get("apc"),10,funds));
            today=offer.deadline-1;
            settle(run);
            missing=savedMissing;
            run.reportEconomyTick(1);
            settle(run);
            long escrow=run.book().stocks.get("apc").escrow();
            long cash=run.fleet()+run.book().wallet;
            missing=!savedMissing; // Live availability changes between ticks.
            if (restore) run=reload(run,cfg);
            run.command(run.book().revision,draft->Exchange.watch(draft,draft.stocks.get("apc")));
            if (restore) {
                check(run.book().stocks.get("apc").suspended()==missing,"publication keeps live trading status");
                run=reload(run,cfg);
                check(run.book().currentSignal("apc").missing==missing &&
                        run.book().stocks.get("apc").suspended()==missing,"live availability after repeated load");
            }
            check(run.book().observations.get("apc").missing==savedMissing,"saved settlement signal preserved");
            today++;
            run.reportEconomyTick(2);
            settle(run);
            Company result=run.book().stocks.get("apc");
            check(result.offer==null && result.held==(savedMissing ? 100 : 110) &&
                    run.fleet()+run.book().wallet==cash+(savedMissing ? escrow : 0),"subscription issues or refunds once");
            check(result.suspended()==missing && run.book().observations.get("apc").missing==missing,
                    "next tick replaces the saved interval");
            return serializer().toXML(run.book());
        } finally { run.dispose(); }
    }
    private void priorityAcrossReload(boolean worker) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        today=start().day+29;
        Book b=new Book(4951,today);
        StarMarketPlugin.registerListings(cfg,b);
        for (Company c:b.stocks.values()) c.held=100;
        List<String> order=new ArrayList<>(b.stocks.keySet());
        Campaign run=new Campaign(cfg,b,this);
        try {
            int before=reads;
            run.reportEconomyTick(0);
            frame(run);
            int first=reads-before;
            today++;
            run.reportEconomyTick(1);
            settle(run);
            Collections.rotate(order,-first);
            check(first>0 && order.equals(new ArrayList<>(run.book().observations.keySet())),"unread companies first");
            run=reload(run,cfg);
            check(order.equals(new ArrayList<>(run.book().observations.keySet())),"reload retains sampling priority");
            before=reads;
            run.reportEconomyTick(2);
            frame(run);
            int second=reads-before;
            today++;
            run.reportEconomyMonthEnd();
            settle(run);
            // The soft time budget can shorten either pass. Every sampled company gets exactly one day.
            int index=0;
            for (Company c:run.book().stocks.values()) {
                check(c.statementDays==(index<first+second ? 1 : 0),"distinct days across reload for "+c.spec.ticker);
                index++;
            }
        } finally { run.dispose(); }
    }
    private void trigger(boolean worker) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            run.command(b.revision,draft->Exchange.priceAlert(draft,draft.stocks.get("apc"),false,9999));
            outage=true;
            run.reportEconomyTick(0);
            settle(run);
            today+=7;
            frame(run);
            run=reload(run,cfg);
            settle(run);
            check(alerts==1 && run.book().alertCount==1,"one campaign notification across save and replay");
            check(run.book().stocks.get("apc").alertBelow==0 && run.book().alerts.size()==1,
                    "notification disarmed and recorded");
            run=reload(run,cfg);
            today+=7;
            settle(run);
            check(alerts==1 && run.fleet()==45000000,"no repeated alerts or cash changes");
        } finally { run.dispose(); }
    }
    private void resumeTrading(boolean worker,int daysHalted) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            today+=5;
            settle(run);
            check(run.book().stocks.get("apc").hasMove(),"trading stock begins with a current change");
            missing=true;
            run.reportEconomyTick(0);
            settle(run);
            today+=daysHalted;
            settle(run);
            missing=false;
            run.reportEconomyTick(1);
            settle(run);
            Company reopened=run.book().stocks.get("apc");
            check(reopened.trading() && !reopened.hasMove(),"resumption alone cannot create a close");
            run=reload(run,cfg);
            Company restored=run.book().stocks.get("apc");
            check(restored.trading() && !restored.hasMove(),"waiting for a fresh close survives reload");
            for (Sort sort:List.of(Sort.MOVE,Sort.RISK)) for (boolean reverse:List.of(false,true)) {
                List<Company> rows=screen(run.book(),"",Filter.ACTIVE,"",sort,reverse);
                check(rows.get(rows.size()-1)==restored,"reopened stock stays unranked before settlement");
            }
            today++;
            settle(run);
            Company current=run.book().stocks.get("apc");
            check(current.hasMove() && current.previous==restored.quote,"first live close restores movement");
        } finally { run.dispose(); }
    }
    private void pausedOrder(boolean worker) throws Exception {
        Config cfg=load();
        cfg.rules.background=worker;
        Book b=start();
        today=b.day;
        Campaign run=new Campaign(cfg,b,this);
        try {
            var order=Exchange.quote(b.stocks.get("apc"),cfg.rules,true,100);
            Runnable buy=()->run.command(b.revision,draft->
                    Exchange.trade(draft,draft.stocks.get("apc"),order,cfg.rules,run.fleet()));
            missing=true;
            run.reportEconomyTick(0);
            frame(run);
            paused=true;
            check(!run.ready(),"partial refresh holds orders");
            rejects(buy);
            settle(run);
            check(run.book().stocks.get("apc").suspended(),"refresh finishes in Intel while paused");
            rejects(buy);
            missing=false;
            run.reportEconomyTick(1);
            settle(run);
            missing=true; // Removal after preview without a notification.
            rejects(buy);
            check(run.fleet()==45000000 && run.book().wallet==0 && run.book().stocks.get("apc").held==0
                    && run.book().ledger.isEmpty(),"rejected orders do not move credits or positions");
            missing=false;
            settle(run);
            buy.run();
            check(run.book().stocks.get("apc").held==100 && run.fleet()+run.book().wallet==45000000+order.transfer(),
                    "recovered market permits one purchase");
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
        int previousCursor=c.cursor;
        check(c.days==30 && c.months==2,"March 31 setup");
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,start+90);
        check(c.suspended() && c.statementDays==30 && c.lastClose==b.day && c.profit()==11612903,
              "partially observed March settled through day 30");
        check(c.distributed==5806451 && c.lastDividend==58064 && c.cash-previousCash==c.profit()-c.distributed
                && b.wallet-previousPaid==c.lastDividend,"partial dividend, company and player reconcile");
        check(c.quote==previousQuote-58 && c.close(0)==previousQuote && c.cursor==previousCursor,
                "partial dividend adjusts the mark once without changing the trading history");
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

    private static void mixedQuarter(int schema) {
        Book b=start();
        b.schema=schema;
        long start=b.day;
        b.day=start+151; // 1 June
        Company c=b.stocks.get("apc");
        c.nextOffer=Long.MAX_VALUE;
        c.months=2; // January and May, no March quarter close.
        c.lastClose=b.day;
        c.quarterSales=2*(c.revenue=c.spec.revenue);
        c.quarterCost=2*(c.expenses=c.spec.expenses);
        c.quarterPool=2*(c.distributed=6000000);
        c.dividends=12000;
        Company valid=b.stocks.get("ccs");
        valid.lastClose=b.day;
        valid.months=2;
        valid.quarterSales=12345678;
        valid.reportDay=start+90;
        Company recent=b.stocks.get("ipg");
        recent.opened=start+93;
        recent.lastClose=b.day;
        recent.months=2;
        recent.quarterSales=87654321;
        b.migrate();
        b.migrate();
        check(c.months==1 && c.quarterSales==c.revenue && c.quarterCost==c.expenses &&
                c.quarterPool==c.distributed && c.dividends==12000 && b.wallet==0,"retain May only and preserve cash");
        check(valid.months==2 && valid.quarterSales==12345678 && recent.months==2 &&
                recent.quarterSales==87654321,"intact quarter and new listings unchanged");
        Simulation.advance(b,config.rules,signals(b),b.day+30);
        check(c.reportMonths==2 && c.reportSales==160000000 && c.reportPool==12000000,"June report excludes January");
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
        mixedQuarter(4);
        mixedQuarter(5);
        tickers();
        for (boolean worker : new boolean[]{false,true}) {
            new RegressionTest().trigger(worker);
            new RegressionTest().priorityAcrossReload(worker);
            for (boolean missing : new boolean[]{false,true}) {
                String uninterrupted=new RegressionTest().offerAcrossReload(worker,missing,false);
                String restored=new RegressionTest().offerAcrossReload(worker,missing,true);
                check(uninterrupted.equals(restored),"market availability cannot change historical subscription results");
            }
            // Single tick, then replacements before any reads, mid-pass and after completion.
            for (int frames:new int[]{-1,0,1,32}) new RegressionTest().repeatedOverlap(worker,frames);
            new RegressionTest().pausedOrder(worker);
            new RegressionTest().resumeTrading(worker,0);
            new RegressionTest().resumeTrading(worker,20);
            for (boolean partial : new boolean[]{false,true}) {
                new RegressionTest().overlap(worker,false,partial);
                new RegressionTest().overlap(worker,true,partial);
                String control=new RegressionTest().saveAtTick(worker,partial,false);
                String restored=new RegressionTest().saveAtTick(worker,partial,true);
                check(control.equals(restored),"save after notification matches uninterrupted run");
                new RegressionTest().crossDate(worker,partial);
            }
        }
    }
}
