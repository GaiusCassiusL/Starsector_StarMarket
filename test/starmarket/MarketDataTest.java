package starmarket;

import java.util.*;
import starmarket.model.*;
import static starmarket.Tests.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;
import static starmarket.model.MarketData.*;

final class MarketDataTest {
    private static void indicesAndPortfolio() {
        Book b=start();
        b.stocks.keySet().retainAll(Set.of("apc","ipg"));
        Company a=b.stocks.get("apc"), z=b.stocks.get("ipg");
        Rules r=config.rules;
        trade(b,a,quote(a,r,true,100),r,5000000);
        long before=a.quote, second=z.quote;
        var inputs=signals(b);
        inputs.get("apc").disrupted=true;
        Simulation.advance(b,r,inputs,b.day+1);
        Series market=b.indices.get(SECTOR), oil=b.indices.get(industry(a));
        check(market.members==2 && market.at(1)==100000 && oil.members==1,"sector index base and constituents");
        check(market.at(0)==Math.round(50000*(a.quote/(double)before+z.quote/(double)second))
            && oil.at(0)==Math.round(100000*a.quote/(double)before),"equal weighting");
        check(b.holdings.at(0)==a.held*bid(a,r) && b.performance.at(0)==paper(a,r),"marked value excludes contributions");
        inputs.get("ipg").missing=true;
        long old=market.at(0);
        before=a.quote;
        Simulation.advance(b,r,inputs,b.day+1);
        check(market.members==1 && market.at(0)==Math.round(old*(double)a.quote/before),
                "suspension avoids constituent jump");
        old=market.at(0);
        trade(b,a,quote(a,r,false,100),r,5000000);
        inputs.get("apc").missing=true;
        Simulation.advance(b,r,inputs,b.day+1);
        check(market.at(0)==old && market.members==0 && b.performance.at(0)==a.realized &&
                b.holdings.at(0)==0,"flat inactive index, realized return survives sale");
        Book copy=b.snapshot();
        copy.performance.record(1);
        copy.indices.get(SECTOR).record(2);
        copy.stocks.get("apc").dispatches.clear();
        check(market.at(0)==old && b.performance.at(0)==a.realized && !a.dispatches.isEmpty(),"isolated research draft");
        Simulation.advance(b,r,signals(b),b.day+180);
        check(b.performance.count==90 && b.holdings.count==90 && market.count==90,"bounded history");
        check(b.performance.at(89)==a.realized,"ring ordering");
    }
    private static void privateCharter() {
        Book b=start(), control=b.snapshot();
        charter(b,"haven","Haven","player",5,CHARTER_COST);
        Company c=b.stocks.get("charter_haven");
        Rules r=config.rules;
        var inputs=signals(b);
        inputs.get(c.spec.id).disrupted=true;
        Simulation.advance(b,r,inputs,b.day+1);
        Simulation.openOffer(b,c,true);
        Simulation.advance(b,r,inputs,c.offer.deadline-1);
        Simulation.advance(control,r,inputs,b.day);
        for (String key:List.of(SECTOR,"spaceport")) {
            Series actual=b.indices.get(key), expected=control.indices.get(key);
            check(actual.members==expected.members && Arrays.equals(actual.points,expected.points),
                    "no private returns before the IPO closes");
        }
        check(!screen(b,"CH1",Filter.ACTIVE,"spaceport",Sort.SYMBOL,false).contains(c)
                && screen(b,"CH1",Filter.OWNED,"",Sort.SYMBOL,false).contains(c)
                && b.holdings.at(0)==c.held*bid(c,r),"private company remains in portfolio only");
        rejects(()->quote(c,r,true,1));
        rejects(()->quote(c,r,false,1));
        long privateMark=c.quote;
        inputs.get(c.spec.id).disrupted=false;
        Simulation.advance(b,r,inputs,b.day+1);
        Simulation.advance(control,r,inputs,b.day);
        check(c.publicIssue && b.indices.get(SECTOR).members==b.stocks.size() &&
                b.indices.get("spaceport").members==control.indices.get("spaceport").members+1 &&
                screen(b,"CH1",Filter.ACTIVE,"spaceport",Sort.SYMBOL,false).contains(c),
                "funded charter joins public indices and trading filter");
        check(c.quote!=privateMark && c.previous==c.quote && !c.hasMove() && c.historyCount()==1 &&
                risk(c).changes()==0,"IPO establishes a new public baseline");
        check(quote(c,r,true,1).quantity()==1 && quote(c,r,false,1).quantity()==1,"trading opens at flotation");
        for (String key:List.of(SECTOR,"spaceport"))
            check(b.indices.get(key).at(0)==control.indices.get(key).at(0),"IPO cannot move or dilute "+key);
        for (Sort sort:List.of(Sort.MOVE,Sort.RISK)) for (boolean reverse:List.of(false,true))
            check(screen(b,"",Filter.ALL,"",sort,reverse).get(b.stocks.size()-1)==c,
                    "first public close stays unranked");
        Book legacy=b.snapshot();
        legacy.schema=8;
        Company old=legacy.stocks.get(c.spec.id);
        old.publicCloses=0;
        old.previous=privateMark;
        legacy.migrate();
        check(old.historyCount()==1 && !old.hasMove() && old.previous==c.quote && old.held==c.held,
                "legacy charter uses only verified public prices");
        var xml=serializer();
        Book saved=(Book)xml.fromXML(xml.toXML(b));
        saved.migrate();
        Company listed=saved.stocks.get(c.spec.id);
        check(!listed.hasMove() && listed.historyCount()==1,"public baseline persists on reload");
        long prior=saved.indices.get("spaceport").at(0);
        Simulation.advance(saved,r,inputs,saved.day+1);
        double change=saved.stocks.values().stream().filter(x->industry(x).equals("spaceport"))
                .mapToDouble(x->(x.quote-x.previous)/(double)x.previous).average().orElseThrow();
        check(listed.hasMove() && listed.previous==c.quote && risk(listed).changes()==1 &&
                saved.indices.get("spaceport").at(0)==Math.round(prior*(1+change)),
                "second public close contributes its actual return");
        Simulation.advance(saved,r,inputs,saved.day+1);
        check(risk(listed).changes()==2 && listed.historyCount()==3,"three public closes establish volatility");
    }
    private static void haltedDividend() {
        Book b=start();
        long start=b.day;
        charter(b,"haven","Haven","player",5,CHARTER_COST);
        Company c=b.stocks.get("charter_haven");
        Rules r=config.rules;
        var inputs=signals(b);
        Simulation.advance(b,r,inputs,start+1);
        Simulation.openOffer(b,c,true);
        Simulation.advance(b,r,inputs,c.offer.deadline);
        long first=c.quote, cash=b.wallet;
        inputs.get(c.spec.id).missing=true;
        Simulation.advance(b,r,inputs,start+31);
        check(c.suspended() && c.lastDividend>0 && b.wallet==cash+c.lastDividend && c.quote<first,
                "a halted charter still pays earned dividends and adjusts its mark");
        check(c.historyCount()==1 && c.close(0)==first && risk(c).changes()==0 &&
                b.holdings.at(0)==c.held*bid(c,r),"a mark adjustment is not a trading close");
        var xml=serializer();
        Book saved=(Book)xml.fromXML(xml.toXML(b));
        saved.migrate();
        Company reopened=saved.stocks.get(c.spec.id);
        long level=saved.indices.get("spaceport").at(0);
        inputs.get(c.spec.id).missing=false;
        Simulation.advance(saved,r,inputs,saved.day+1);
        check(reopened.hasMove() && reopened.previous==first && reopened.historyCount()==2 &&
                risk(reopened).changes()==1,"reopening compares actual trading closes across reload");
        double change=saved.stocks.values().stream().filter(x->industry(x).equals("spaceport"))
                .mapToDouble(x->(x.close(0)-x.close(1))/(double)x.close(1)).average().orElseThrow();
        check(saved.indices.get("spaceport").at(0)==Math.round(level*(1+change)),
                "resumed index uses the same prices as the chart");
        for (boolean reverse:List.of(false,true))
            check(screen(saved,"",Filter.ACTIVE,"",Sort.RISK,reverse).get(saved.stocks.size()-1)==reopened,
                    "a dividend during a halt cannot qualify a stock for volatility ranking");
        Simulation.advance(saved,r,inputs,saved.day+1);
        check(reopened.historyCount()==3 && risk(reopened).changes()==2,"three actual closes qualify");
    }
    private static void searchAndRank() {
        Book b=start();
        for (var term:Map.of("Heavy Machinery","heavy_machinery","Tri-Tachyon","tritachyon",
                "Persean League","persean").entrySet()) {
            var ids=screen(b,term.getValue(),Filter.ALL,"",Sort.SYMBOL,false);
            check(!ids.isEmpty() && screen(b,term.getKey(),Filter.ALL,"",Sort.SYMBOL,false).equals(ids),
                    "display name search "+term.getKey());
        }
        b.observations=signals(b);
        Signal signal=b.observations.get("apc");
        signal.factionName="Colonial Union";
        signal.commodityName="Refined Propellant";
        for (String query:List.of("colonial union","refined propellant"))
            check(screen(b,query,Filter.ALL,"",Sort.SYMBOL,false).equals(List.of(b.stocks.get("apc"))),
                    "search live display name "+query);
        b.stocks.keySet().retainAll(Set.of("apc","ccs","ipg","eve"));
        var inputs=signals(b);
        inputs.get("apc").disrupted=true;
        Simulation.advance(b,config.rules,inputs,b.day+1);
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,b.day+20);
        Company halted=b.stocks.get("apc"), young=b.stocks.get("eve");
        check(halted.previous==halted.quote && halted.suspended(),"no stale daily movement");
        for (Sort sort:List.of(Sort.MOVE,Sort.RISK)) {
            young.count=sort==Sort.MOVE ? 1 : 2;
            for (boolean reverse:List.of(false,true)) {
                List<Company> rows=screen(b,"",Filter.ALL,"",sort,reverse);
                check(rows.size()==4 && rows.get(2)==halted && rows.get(3)==young,
                        "rank unavailable values last in ticker order");
            }
        }
    }
    private static void annual() {
        Book b=start();
        Company a=b.stocks.get("apc");
        a.nextOffer=Long.MAX_VALUE;
        a.held=1000;
        var inputs=signals(b);
        long begin=b.day;
        Simulation.advance(b,config.rules,inputs,begin+365);
        check(a.yearMonths==0 && a.annualMonths==12 && a.annualDay==b.day,"cycle boundary");
        check(a.annualSales==12*a.spec.revenue && a.annualCost==12*a.spec.expenses &&
                a.annualPool==12*6000000 && a.dividends==720000,"annual income and dividends");
        check(b.performance.at(0)==paper(a,config.rules)+a.dividends,"portfolio includes distributions");
        Simulation.advance(b,config.rules,inputs,b.day+31);
        inputs.get("apc").missing=true;
        Simulation.advance(b,config.rules,inputs,begin+730);
        check(a.annualMonths==1 && a.annualSales==a.spec.revenue && a.yearMonths==0,"unavailable December closes year");
    }
    private static void alertsAndScreen() {
        Book b=start();
        Company a=b.stocks.get("apc");
        watch(b,a);
        check(a.watched,"watch");
        watch(b,a);
        rejects(()->priceAlert(b,a,true,a.quote));
        rejects(()->priceAlert(b,a,false,a.quote+1));
        priceAlert(b,a,false,a.quote-1);
        priceAlert(b,a,true,a.quote+500);
        check(a.watched,"alert adds watch");
        var inputs=signals(b);
        inputs.get("apc").disrupted=true;
        Simulation.advance(b,config.rules,inputs,b.day+1);
        check(b.alertCount==1 && a.alertBelow==0 && a.alertAbove>0 && b.alerts.get(0).contains("APC"),"one-shot lower alert");
        var serializer=serializer();
        Book saved=(Book)serializer.fromXML(serializer.toXML(b));
        Company s=saved.stocks.get("apc");
        check(s.watched && s.alertAbove>0 && s.dispatches.equals(a.dispatches),"watch and company news persist");
        Simulation.advance(saved,config.rules,inputs,saved.day+15);
        check(saved.alertCount==1,"reload does not duplicate alerts");
        priceAlert(saved,s,true,0);
        check(s.alertAbove==0,"clear target");
        s.quote=100; // Strong mean reversion hits the 8% daily movement limit.
        priceAlert(saved,s,true,108);
        Simulation.advance(saved,config.rules,signals(saved),saved.day+1);
        check(saved.alertCount==2 && s.alertAbove==0 && saved.alerts.get(0).contains("upper target"),
                "upper target fires on equality");
        for (int i=0;i<60;i++) saved.alert(s,"test "+i);
        check(saved.alerts.size()==32 && s.dispatches.size()==16 && s.dispatches.get(0).endsWith("test 59"),"bounded company news");
        check(screen(b," ASKONIA ",Filter.WATCHED,"fuelprod",Sort.SYMBOL,false).equals(List.of(a)),"combined search");
        check(screen(b,"unknown-ticker",Filter.ACTIVE,"",Sort.PRICE,true).isEmpty(),"empty search");
        check(screen(b,"",Filter.ALL,"spaceport",Sort.SYMBOL,false).stream()
                .anyMatch(c->c.spec.industry.equals("megaport")),"port index and screen share membership");
        a.held=40;
        check(screen(b,"sindria",Filter.OWNED,"",Sort.STAKE,false).equals(List.of(a)),"market search");
        List<Company> sorted=screen(b,"",Filter.ALL,"",Sort.PRICE,true);
        for(int i=1;i<sorted.size();i++) check(sorted.get(i-1).quote>=sorted.get(i).quote,"reverse sort");
        a.count=a.cursor=0;
        for(long price:new long[]{100,110,99}) { a.quote=price; a.recordClose(); }
        check(Math.abs(risk(a).volatility()-10)<1e-6 && Math.abs(risk(a).drawdown()-10)<1e-6,"volatility and drawdown");
    }
    private static void upgrade() {
        Book old=start();
        Company c=old.stocks.get("apc");
        Simulation.advance(old,config.rules,signals(old),old.day+31);
        old.schema=6;
        old.holdings=old.performance=null;
        old.indices=null; old.alerts=null;
        c.dispatches=null;
        long cash=old.wallet, quote=c.quote;
        old.migrate();
        check(c.yearSales==c.quarterSales && c.yearMonths==1 && c.annualMonths==0,"partial year on upgrade");
        check(c.dispatches.isEmpty() && old.holdings.count==0 && old.indices.isEmpty() &&
                old.wallet==cash && c.quote==quote,"no invented history or financial changes");
        Simulation.advance(old,config.rules,signals(old),old.day+1);
        check(old.performance.count==1 && old.indices.get(SECTOR).count==2,"tracking after upgrade");
    }
    static void verify() {
        indicesAndPortfolio();
        privateCharter();
        haltedDividend();
        searchAndRank();
        annual();
        alertsAndScreen();
        upgrade();
    }
}
