package starmarket;

import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import com.thoughtworks.xstream.XStream;
import org.json.JSONObject;
import starmarket.model.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

public class Tests {
    private static final long START = LocalDate.of(206,1,1).toEpochDay();
    static Config config;
    static int checks;
    static void check(boolean condition,String detail) {
        if (!condition) throw new AssertionError(detail);
        checks++;
    }
    static void rejects(Runnable action) {
        try { action.run(); throw new AssertionError("invalid command accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    static Config load() throws Exception {
        Path data = Path.of("data/config/starmarket");
        return new Config(new JSONObject(Files.readString(data.resolve("settings.json"))),
                          new JSONObject(Files.readString(data.resolve("securities.json"))));
    }
    static XStream serializer() {
        XStream xml=new XStream(new com.thoughtworks.xstream.io.xml.DomDriver());
        XStream.setupDefaultSecurity(xml);
        xml.allowTypesByWildcard(new String[]{"starmarket.model.**"});
        return xml;
    }
    static Book start() {
        Book b=new Book(4951,START);
        for(Spec spec:config.definitions.values()) b.stocks.put(spec.id,new Company(spec,START));
        return b;
    }
    static LinkedHashMap<String,Signal> signals(Book b) {
        LinkedHashMap<String,Signal> map = new LinkedHashMap<>();
        for(Company c:b.stocks.values()) {
            Signal s=new Signal();
            s.location=c.spec.market;
            s.supply=s.size=c.spec.size;
            map.put(c.spec.id,s);
        }
        return map;
    }
    static void verifyMarkets(String game) throws Exception {
        Path base=Path.of(game,"starsector-core/data/campaign");
        List<String> rows=new ArrayList<>();
        try(var files=Files.list(base.resolve("econ"))) {
            for(Path f:files.toList()) {
                String json=Files.readString(f).replaceAll("(?m)#.*","").replaceAll("\\s+","");
                rows.addAll(Arrays.asList(json.split("\"entities\":")));
            }
        }
        String commodities=Files.readString(base.resolve("commodities.csv"),java.nio.charset.StandardCharsets.ISO_8859_1);
        for(Spec s:config.definitions.values()) {
            String row=rows.stream().filter(x->x.startsWith("[\""+s.market+"\"")).findFirst().orElseThrow();
            check(row.contains("\"faction\":\""+s.faction+"\""),s.id+" affiliation");
            check(row.contains("\"size\":"+s.size+","),s.id+" market size");
            check(row.contains("\""+s.industry+"\""),s.id+" industry");
            check(commodities.contains(","+s.commodity+","),s.id+" commodity");
            // Stockpiles and imports do not prove that a local producer can supply the listing.
            boolean supported=switch (s.industry) {
                case "mining" -> Set.of("ore","rare_ore","organics","volatiles").contains(s.commodity)
                        && row.contains("\""+s.commodity+"_");
                case "aquaculture" -> s.commodity.equals("food") && row.contains("\"water_surface\"")
                        || s.commodity.equals("lobster") && row.contains("\"volturnian_lobster_pens\"");
                case "farming" -> s.commodity.equals("food") && row.contains("\"farmland_");
                case "refining" -> Set.of("metals","rare_metals").contains(s.commodity);
                case "lightindustry" -> Set.of("domestic_goods","luxury_goods","drugs").contains(s.commodity);
                case "orbitalworks","heavyindustry" -> Set.of("supplies","heavy_machinery","ships","hand_weapons").contains(s.commodity);
                case "fuelprod" -> s.commodity.equals("fuel");
                case "spaceport","megaport","commerce" -> true;
                default -> false;
            };
            check(supported,s.id+" cannot produce "+s.commodity+" at "+s.market);
        }
    }
    static void accounting() throws Exception {
        Book b=new Book(4951,START);
        Spec spec=load().definitions.get("apc");
        spec.revenue=spec.expenses+10000000; // Guide example earns exactly 100,000 cr.
        b.stocks.put("apc",new Company(spec,START));
        Company c=b.stocks.get("apc");
        Rules r=new Rules();
        r.halfSpread=0;
        r.fee=50;
        long fleet=20000000;
        Ticket t=quote(c,r,true,1000);
        rejects(()->trade(b,c,t,r,100));
        check(c.held==0 && b.wallet==0,"rejected order");
        trade(b,c,t,r,fleet);
        check(c.cost==10050000 && fleet+b.wallet==9950000 && c.stake()==1,"purchase");
        fleet+=b.wallet;
        b.wallet=0;
        Signal s=signals(b).get("apc");
        Simulation.advance(b,r,Map.of("apc",s),START+31);
        check(c.lastDividend==50000 && b.wallet==50000 && c.distributed==5000000,"monthly payout");
        check(c.cash==c.initialCash()+5000000,"outside shareholder payments leave the treasury");
        c.quote=11000;
        Ticket sale=quote(c,r,false,400);
        check(sale.transfer()==4378000 && sale.costOut()==4020000,"sale");
        trade(b,c,sale,r,fleet);
        c.quote=9000;
        check(c.realized==358000 && paper(c,r)==-630000 && c.cost==6030000,"cost basis");
        check(c.realized+paper(c,r)+c.dividends==-222000 && fleet+b.wallet==14378000,"return");
        rejects(()->trade(b,c,sale,r,1000));
        rejects(()->quote(c,r,false,601));
        rejects(()->quote(c,r,false,0));
        rejects(()->quote(c,r,true,1601));
        trade(b,c,quote(c,r,false,600),r,fleet);
        check(c.cost==0 && c.held==0,"liquidation");
        for(float f:new float[]{0,10.20f,1_000_000,50_000_000,1_000_000_000}) {
            for(long cents:new long[]{1,105,201,202021,-1,-100,-55555}) {
                if (cents<0 && f*100 < -cents) continue;
                Payment p=settle(cents,f);
                check(Math.round(((double)p.balance()-f)*100)+p.remainder()==cents && p.remainder()>=0,"cash rounding");
            }
        }
        rejects(()->settle(-200,1));
        rejects(()->settle(0,Float.NaN));
        Payment normal=settle(-1007513,50000);
        check(normal.remainder()==0 && Math.round((double)normal.balance()*100)==3992487,"exact cents");
        Payment back=settle(1007513,normal.balance());
        check(back.balance()==50000 && back.remainder()==0,"round trip cash");
        weightedCost();
    }
    static void cutoff() {
        Book b=start();
        var input=signals(b);
        Rules r=config.rules;
        Simulation.advance(b,r,input,START+30);
        Company c=b.stocks.get("apc");
        Ticket purchase=quote(c,r,true,100);
        trade(b,c,purchase,r,20000000);
        Book early=b.snapshot();
        Company e=early.stocks.get("apc");
        trade(early,e,quote(e,r,false,100),r,20000000);
        check(e.realized<0 && e.held==0 && e.cost==0,"same-day spread and commission");
        Simulation.advance(early,r,input,START+31);
        check(e.dividends==0,"seller before cutoff excluded");
        Simulation.advance(b,r,input,START+31);
        check(c.dividends==6000 && c.cash==e.cash && c.quote==e.quote,"record date ownership");
        trade(b,c,quote(c,r,false,100),r,20000000);
        check(c.realized+c.dividends<0,"buy immediately before payout and sell after");
        Simulation.advance(b,r,input,START+59);
        check(c.dividends==6000 && c.lastDividend==0,"no payment after exit");
        Book partial=new Book(5,START+30);
        Company p=new Company(c.spec,partial.day);
        partial.stocks.put("apc",p);
        p.held=1000;
        Simulation.advance(partial,r,input,START+31);
        check(Math.abs(p.lastDividend-60000d/31)<1,"partial month accrual");
    }
    static void dividendPrecision() {
        Book b=start();
        Rules r=config.rules;
        var inputs=signals(b);
        Simulation.advance(b,r,inputs,START+31);
        Company eve=b.stocks.get("eve");
        trade(b,eve,quote(eve,r,true,10),r,5000000);
        long cash=b.wallet;
        Simulation.advance(b,r,inputs,START+59);
        check(eve.lastDividend==791 && eve.dividendRemainder*3==eve.dividendScale*2,
                "carry exactly two thirds of a cent");
        var xml=serializer();
        b=(Book)xml.fromXML(xml.toXML(b));
        b.migrate();
        eve=b.stocks.get("eve");
        Simulation.advance(b,r,inputs,START+120);
        check(eve.lastDividend==792 && eve.dividends==2375 && b.wallet==cash+2375 &&
                eve.dividendRemainder==0,"three equal payouts after reload deliver every cent");
        trade(b,eve,quote(eve,r,false,10),r,5000000);
        Simulation.advance(b,r,inputs,b.day+365);
        check(eve.dividends==2375 && b.performance.at(0)==eve.realized+2375,"correct return after exit");

        // Force relatively prime share counts before and after an offer.
        Book rights=new Book(1,START);
        Spec spec=eve.spec.copy();
        spec.shares=101;
        spec.liquidity=10;
        spec.locked=0;
        Company c=new Company(spec,START);
        rights.stocks.put(spec.id,c);
        c.nextOffer=Long.MAX_VALUE;
        c.held=10;
        Simulation.advance(rights,r,inputs,START+31);
        long first=c.distributed;
        Simulation.openOffer(rights,c,false);
        Simulation.advance(rights,r,inputs,START+59);
        long expected=(first*111+c.distributed*101)*10;
        check(c.shares==111 && c.dividendScale==101*111 &&
                c.dividends*c.dividendScale+c.dividendRemainder==expected,"carry across dilution");

        Book legacy=start();
        legacy.schema=7;
        Company old=legacy.stocks.get("eve");
        old.shares=52800;
        old.dividends=2374;
        old.residual=.9999999999998863;
        Company partial=legacy.stocks.get("apc");
        partial.residual=.375;
        legacy.migrate();
        legacy.migrate();
        check(legacy.schema==SCHEMA && legacy.wallet==1 && old.dividends==2375 &&
                old.dividendRemainder==0 && legacy.ledger.size()==1,"correct a stranded cent once after sale");
        check(partial.dividendRemainder*8==partial.dividendScale*3 && partial.dividends==0,
                "preserve real fractional cents on upgrade");
    }
    static void weightedCost() {
        Book b=start();
        Company c=b.stocks.get("ipg");
        trade(b,c,quote(c,config.rules,true,10),config.rules,99999999);
        long cost=c.cost;
        c.quote+=100;
        Ticket add=quote(c,config.rules,true,10);
        trade(b,c,add,config.rules,99999999);
        check(c.cost==cost-add.transfer(),"weighted cost");
    }
    static void scenarios() {
        Book b=start(), down=b.snapshot(), rival=b.snapshot();
        var s=signals(b);
        Simulation.advance(b,config.rules,s,START+31);
        s.get("apc").disrupted=true;
        down.stocks.get("apc").held=100;
        Simulation.advance(down,config.rules,s,START+31);
        s.get("apc").disrupted=false;
        s.get("apc").rivalDown=true;
        Simulation.advance(rival,config.rules,s,START+31);
        Company normal=b.stocks.get("apc"), hurt=down.stocks.get("apc");
        check(hurt.profit()<0 && hurt.quote<normal.quote && hurt.distributed==0,"raid");
        check(rival.stocks.get("apc").quote>normal.quote,"rival");
        check(down.stocks.get("ccs").quote==b.stocks.get("ccs").quote,"unaffected route");
        long low=hurt.quote;
        Simulation.advance(down,config.rules,signals(down),START+190);
        check(hurt.quote>low && hurt.profit()>0,"recovery");
        Signal lost=signals(b).get("ipg"); lost.lost=true;
        Simulation.advance(b,config.rules,Map.of("ipg",lost),b.day+1);
        check(normal.suspended() && b.stocks.get("ipg").reason.contains("control"),"occupation and missing");
        rejects(()->quote(normal,config.rules,true,1));
        Simulation.advance(b,config.rules,signals(b),b.day+1);
        check(!normal.suspended(),"resumed");
        b.schema=1; b.migrate();
        check(b.schema==SCHEMA && normal.count==1,"migration");
    }
    static void capital() {
        Book b=start();
        Company c=b.stocks.get("ccs");
        c.held=c.shares/10;
        Simulation.openOffer(b,c,false);
        int original=c.shares;
        int n=c.offer.entitlement;
        long capital=c.offer.price*c.offer.quantity;
        subscribe(b,c,n,99999999);
        check(c.escrow()==-b.wallet && c.cost==0,"escrow");
        rejects(()->subscribe(b,c,1,99999999));
        Book failed=b.snapshot(), absent=b.snapshot();
        var inputs=signals(b);
        Simulation.advance(b,config.rules,inputs,START+20);
        check(c.stake()==10 && c.shares==original*1.1 && c.offer==null && c.projectBudget==capital,"funding");
        check(c.cost==-b.wallet,"shares issued once");
        Simulation.advance(b,config.rules,inputs,START+110);
        check(c.completed==1 && c.projectBudget==0,"commissioning");
        inputs.get("ccs").disrupted=true;
        Simulation.advance(failed,config.rules,inputs,START+20);
        Simulation.advance(absent,config.rules,Map.of(),START+20);
        for(Book f:List.of(failed,absent)) check(f.wallet==0 && f.stocks.get("ccs").shares==original,"refund");
        charter(b,"fixture","Fixture","player",4,200000000);
        Company ch=b.stocks.get("charter_fixture");
        check(ch.held==7000 && ch.cash==CHARTER_COST && ch.stake()==100,"private charter");
        rejects(()->quote(ch,config.rules,false,1));
        rejects(()->charter(b,"fixture","Fixture","player",4,200000000));
        Simulation.advance(b,config.rules,signals(b),b.day+1);
        Simulation.openOffer(b,ch,true);
        vote(b,ch,3);
        Simulation.advance(b,config.rules,signals(b),b.day+35);
        check(ch.stake()==70 && ch.policy==3 && ch.publicIssue,"public issue and board");
        check(ch.saleLimit()==1900 && ch.publicSupply()==3000,"founder lock");
        rejects(()->vote(b,c,1));
    }
    static void dilution() {
        Book b=start();
        Company c=b.stocks.get("apc");
        c.held=10000;
        Simulation.openOffer(b,c,false);
        c.offer.quantity=25000;
        c.offer.entitlement=2500;
        Book skipped=b.snapshot();
        subscribe(b,c,2500,25000000);
        Book rejected=b.snapshot();
        var inputs=signals(b);
        Simulation.advance(b,config.rules,inputs,START+20);
        Simulation.advance(skipped,config.rules,inputs,START+20);
        check(c.stake()==10 && c.shares==125000 && c.projectBudget==250000000 && b.wallet==-25000000,
              "fully subscribed rights example");
        check(skipped.stocks.get("apc").stake()==8 && skipped.wallet==0,"dilution when skipped");
        inputs.get("apc").lost=true;
        Simulation.advance(rejected,config.rules,inputs,START+20);
        check(rejected.wallet==0 && rejected.stocks.get("apc").shares==100000,"failed rights example");
    }
    static void replayYear() {
        Book baseline=start();
        baseline.stocks.get("apc").held=1000;
        var xml=serializer();
        Book raid=(Book)xml.fromXML(xml.toXML(baseline));
        var inputs=signals(baseline);
        var damaged=signals(raid);
        long[] closes=new long[365];
        int[] milestones={31,59,181,365};
        for (int day=1;day<=365;day++) {
            damaged.get("apc").disrupted=day>31 && day<=59;
            Simulation.advance(baseline,config.rules,inputs,START+day);
            Simulation.advance(raid,config.rules,damaged,START+day);
            var c=raid.stocks.get("apc");
            closes[day-1]=c.quote;
            if (Arrays.binarySearch(milestones,day)>=0) {
                System.out.printf("Day %d APC in cr: sales %s, close %s, dividend %s, %s%n",day,
                    money(c.revenue),money(c.quote),money(c.lastDividend),c.reason);
            }
            if (day==59) check(c.lastDividend==0 && c.revenue<baseline.stocks.get("apc").revenue
                 && raid.news.stream().anyMatch(n->n.contains("Disrupted production")),"February outage news");
        }
        check(raid.wallet>0 && raid.wallet<baseline.wallet && raid.stocks.get("apc").lastDividend>0,
              "full year income after outage");
        check(Arrays.equals(baseline.stocks.get("ipg").closes,raid.stocks.get("ipg").closes),"isolated exposure");
        Book again=start();
        again.stocks.get("apc").held=1000;
        for (int day=1;day<=365;day++) {
            damaged.get("apc").disrupted=day>31 && day<=59;
            Simulation.advance(again,config.rules,damaged,START+day);
            if(closes[day-1]!=again.stocks.get("apc").quote) throw new AssertionError("replay day "+day);
        }
        check(xml.toXML(again).equals(xml.toXML(raid)),"all closes and full year book replay");
    }
    static void ownership() {
        XStream xml=serializer();
        Book b=start();
        Company apc=b.stocks.get("apc");
        apc.held=apc.publicSupply();
        Simulation.openOffer(b,apc,false);
        subscribe(b,apc,apc.offer.entitlement,100000000);
        long paid=apc.escrow();
        Book restored=(Book)xml.fromXML(xml.toXML(b));
        apc=restored.stocks.get("apc");
        check(paid==apc.escrow() && apc.publicSupply()==0,"allocation survives load");
        var input=signals(restored);
        Simulation.advance(restored,config.rules,input,START+20);
        check(apc.strategicShares==66000 && apc.held==44000 && apc.publicSupply()==0,"strategic allocation");
        check(apc.escrow()==0 && apc.cost==paid,"escrow moved once");
        Company locked=apc;
        rejects(()->vote(restored,locked,3));
        input.get("apc").missing=true;
        Simulation.advance(restored,config.rules,input,START+60);
        check(apc.buildDays==90 && apc.suspended(),"missing construction site");
        input.get("apc").missing=false;
        Simulation.advance(restored,config.rules,input,START+150);
        check(apc.completed==1 && apc.publicSupply()==0,"construction resumes");
        Company c=restored.stocks.get("ipg");
        int old=c.spec.controlStake;
        c.spec.controlStake=60;
        c.held=c.shares*55/100;
        rejects(()->vote(restored,c,3));
        c.held=c.shares*60/100;
        vote(restored,c,3);
        c.held--;
        Simulation.advance(restored,config.rules,input,START+180);
        check(c.motion==0 && c.policy==0,"board rechecks threshold");
        c.spec.controlStake=old;
        Book migrated=(Book)xml.fromXML(xml.toXML(restored));
        migrated.schema=2;
        migrated.stocks.get("apc").strategicShares=0;
        migrated.migrate();
        check(migrated.schema==SCHEMA && migrated.stocks.get("apc").strategicShares==60000,"legacy locked shares");

        Book a=start(), protectedBook=a.snapshot();
        var shortage=signals(a);
        shortage.get("ccs").deficit=4;
        var security=protectedBook.stocks.get("ccs");
        security.policy=3;
        Simulation.advance(a,config.rules,shortage,START+31);
        Simulation.advance(protectedBook,config.rules,shortage,START+31);
        check(security.profit()>a.stocks.get("ccs").profit(),"security reduces shortage losses");
    }
    static void persistence() throws Exception {
        XStream xml=serializer();
        Book b=start();
        b.stocks.get("ipg").held=500;
        var window=new Interval(START+365,signals(b));
        b.pending.add(window);
        String saved=xml.toXML(b);
        Book replay=(Book)xml.fromXML(saved);
        check(replay.pending.size()==1 && replay.stocks.get("ipg").held==500,"roundtrip");
        Worker w=new Worker();
        try {
            Book reference=b.snapshot();
            Simulation.advance(reference,config.rules,window.inputs,window.through);
            Book d=replay.snapshot();
            while(d.day<window.through) {
                w.submit(d.snapshot(),config.rules,replay.pending.get(0));
                Worker.Output out=null;
                long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while(out==null && System.nanoTime()<until) {out=w.poll();Thread.yield();}
                check(out!=null && out.sourceRevision()==d.revision,"worker completion");
                d=out.book();
            }
            check(xml.toXML(d).equals(xml.toXML(reference)),"async deterministic");
            check(xml.toXML(b).equals(saved),"isolated state");
            long cash=d.wallet;
            Simulation.advance(d,config.rules,window.inputs,window.through);
            check(d.wallet==cash && cash>0 && d.stocks.get("ipg").count==90,"replay safe");
            w.submit(d.snapshot(),config.rules,new Interval(d.day+3,signals(d)));
        } finally { w.close(); }
        check(!w.busy(),"shutdown");
    }
    static void stress() {
        Random random=new Random(442);
        Book b=start();
        Rules rules=config.rules;
        Company c=b.stocks.get("ipg");
        float fleet=5_000_000;
        long startCash=Math.round((double)fleet*100);
        var inputs=signals(b);
        for(int day=0;day<1800;day++) {
            boolean buy=random.nextBoolean();
            int available=Math.min(c.volume(),buy?c.publicSupply():c.saleLimit());
            if (available>0) {
                int n=random.nextInt(Math.min(available,250))+1;
                Ticket t=quote(c,rules,buy,n);
                if(t.transfer()>=0 || -t.transfer()<=Math.round((double)fleet*100)+b.wallet)
                    trade(b,c,t,rules,Math.round((double)fleet*100));
            }
            inputs.get("ipg").disrupted=day%181<9;
            Simulation.advance(b,rules,inputs,b.day+1);
            Payment p=settle(b.wallet,fleet);
            fleet=p.balance();
            b.wallet=p.remainder();
            long marked=Math.round((double)fleet*100)+b.wallet+c.held*bid(c,rules)-startCash;
            check(marked==c.realized+paper(c,rules)+c.dividends,"cash reconciliation on day "+day);
            check(c.cost>=0 && c.held>=0 && c.held<=c.shares && c.quote>0 && c.cash>=0,"bounds");
        }
        check(b.ledger.size()==80 && b.news.size()<=48 && c.count==90,"bounded history");
        check(c.reportMonths==3,"quarterly aggregation");
        Book future=start();
        future.schema=999;
        try { future.migrate(); throw new AssertionError("unknown schema accepted"); }
        catch (IllegalStateException expected) { check(future.schema==999,"schema preserved"); }
    }
    public static void main(String[] args) throws Exception {
        config=load();
        check(config.errors.isEmpty() && config.definitions.size()==32,config.errors.toString());
        verifyMarkets(args[0]);
        accounting(); cutoff(); dividendPrecision(); scenarios(); replayYear(); capital(); dilution(); ownership(); persistence(); stress();
        CampaignTest.verify();
        LocalListingsTest.verify();
        RegressionTest.verify();
        MarketDataTest.verify();
        starmarket.ui.HistoryTest.verify();
        IntelTest.verify();
        CommandTest.verify();
        System.out.println("PASS Java "+System.getProperty("java.version")+" / "+checks+" checks");
    }
}
