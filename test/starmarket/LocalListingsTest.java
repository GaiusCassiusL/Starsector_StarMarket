package starmarket;

import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.util.MutableValue;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Function;
import java.nio.file.*;
import org.json.JSONObject;
import starmarket.model.*;
import static starmarket.Tests.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

/** Drive discovery through the same public market/industry interfaces used in a campaign. */
final class LocalListingsTest extends Campaign.Host {
    private final Thread main=Thread.currentThread();
    final List<MarketAPI> sector=new ArrayList<>();
    long now;
    int lookups, reads, inspections, failures;
    boolean paused, missing;
    final MutableValue credits=new MutableValue(500_000);
    private void guard() { if (Thread.currentThread()!=main) throw new AssertionError("Campaign access from worker"); }
    long day() { return now; }
    long dayKey() { return now; }
    boolean paused() { return paused; }
    boolean inCampaign() { return true; }
    MutableValue balance() { guard(); return credits; }
    void save(Book b) { guard(); }
    void notifyPayment(long amount) { guard(); }
    void warnDiscovery(RuntimeException error) { failures++; }
    List<MarketAPI> markets() { guard(); lookups++; return new ArrayList<>(sector); }
    Signal read(Spec s,Map<String,MarketAPI> cache) {
        guard(); reads++;
        Signal signal=new Signal();
        signal.size=signal.supply=s.size;
        signal.missing=missing && s.generated;
        signal.location=s.market;
        return signal;
    }

    static <T> T api(Class<T> type, Function<String,Object> method) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (p,m,args)->method.apply(m.getName())));
    }
    static MutableCommodityQuantity output(String id,int amount) {
        var q=new MutableCommodityQuantity(id);
        q.getQuantity().modifyFlat("fixture",amount);
        return q;
    }
    static Industry industry(String key,boolean damaged,MutableCommodityQuantity... products) {
        return new com.fs.starfarer.api.impl.campaign.econ.impl.BaseIndustry() {
            public String getId() { return key; }
            public boolean isIndustry() { return true; }
            public boolean isFunctional() { return true; }
            public boolean isDisrupted() { return damaged; }
            public boolean isHidden() { return false; }
            public List<MutableCommodityQuantity> getAllSupply() { return List.of(products); }
            public void apply() {}
        };
    }
    MarketAPI market(String id,Industry... industries) {
        var commodity=api(CommodityOnMarketAPI.class,method->null);
        return api(MarketAPI.class,method->switch (method) {
            case "getId" -> id;
            case "getName" -> switch(id) {
                case "name_null" -> null;
                case "name_blank" -> "   ";
                case "name_error" -> throw new IllegalStateException("No label");
                default -> "Agate "+id;
            };
            case "getFactionId" -> "independent";
            case "isInEconomy" -> { inspections++; yield !id.equals("removed"); }
            case "isHidden" -> id.equals("hidden");
            case "isPlayerOwned" -> id.equals("player");
            case "isPlanetConditionMarketOnly" -> false;
            case "getSize" -> 5;
            case "getIndustries" -> List.of(industries);
            case "getCommodityData" -> commodity;
            default -> throw new AssertionError(method);
        });
    }

    void populate(int n) {
        Industry mine=industry("mining",false,output("ore",4),output("organics",2));
        for (int i=0;i<n;i++) sector.add(market("colony-"+i,mine));
    }
    void filters() {
        Book b=start();
        b.seed=0;
        Industry mine=industry("mining",false,output("ore",5));
        sector.add(market("hidden",mine));
        sector.add(market("player",mine));
        sector.add(market("removed",mine));
        sector.add(market("cruor",mine)); // authored operation
        sector.add(market("culann",industry("heavyindustry",false,output("ships",5))));
        sector.add(market("raid",industry("mining",true,output("ore",5))));
        sector.add(market("dry",industry("mining",false,output("ore",0),output("unlisted",6))));
        sector.add(api(MarketAPI.class,m->{throw new IllegalStateException("mod market");}));
        sector.add(market("Aa",industry("new_industry",false,output("ore",3),output("volatiles",7))));
        sector.add(market("Aa",mine));
        sector.add(market("BB",industry("new_industry",false,output("volatiles",7))));
        sector.add(market("none"));
        // The rotating window uses sorted, distinct IDs. Broken IDs and repeated
        // market references are filtered before the twelve inspections.
        sector.add(market("unused1"));
        sector.add(market("unused2"));
        sector.add(market("zz_beyond_budget",mine));
        check(LocalListings.discover(b,16,this)==2 && failures==1,"filters, broken mod, scan budget");
        check(b.marketCursor==12 && b.nextListingDay==b.day+30,"rotating discovery cursor");
        var locals=b.stocks.values().stream().filter(c->c.spec.generated).toList();
        Spec a=locals.get(0).spec, z=locals.get(1).spec;
        check(a.market.equals("Aa") && a.commodity.equals("volatiles") && a.industry.equals("new_industry"),
              "highest supported actual output");
        check(z.market.equals("BB") && !a.id.equals(z.id) && !a.ticker.equals(z.ticker),"hash and symbol collisions");
        check(LocalListings.discover(b,16,this)==0 && lookups==1,"same date cannot reroll");
        b.day+=30;
        check(LocalListings.discover(b,3,this)==1 && LocalListings.count(b)==3,"fill last slot");
        b.day+=30;
        check(LocalListings.discover(b,3,this)==0 && lookups==2,"no market enumeration at cap");
        check(b.stocks.values().stream().anyMatch(c->"zz_beyond_budget".equals(c.spec.market)),"next page reached");
    }

    private void missingNames() {
        Book b=start();
        Industry mine=industry("mining",false,output("ore",5));
        for (String id:List.of("name_null","name_blank","name_error")) sector.add(market(id,mine));
        check(LocalListings.discover(b,16,this)==3 && failures==0,"optional labels cannot block admission");
        var locals=b.stocks.values().stream().filter(c->c.spec.generated).toList();
        for (Company c:locals) {
            String name=c.spec.market.replace('_',' ');
            check(c.spec.name.startsWith(name+" ") && c.spec.description.contains(name) &&
                    c.spec.ticker.startsWith("NA"),"use market ID consistently for local company");
        }
        check(locals.stream().map(c->c.spec.ticker).distinct().count()==3,"fallback tickers remain unique");
    }

    private void settle(Campaign c) throws Exception {
        long end=System.nanoTime()+3_000_000_000L;
        do {
            c.advance(.01f);
            if (c.ready()) { c.advance(.01f); return; }
            Thread.sleep(1);
        } while (System.nanoTime()<end);
        throw new AssertionError("Timeout waiting for settlement");
    }
    String lifecycle(boolean background) throws Exception {
        Config cfg=load();
        cfg.rules.background=background;
        populate(100);
        Book b=start();
        now=b.day;
        Campaign c=new Campaign(cfg,b,this);
        for (int i=0;i<500;i++) c.advance(.01f);
        check(!c.autoListings() && lookups==0 && reads==32,"disabled by default, no idle work");
        c.reportEconomyTick(0);
        c.advance(.01f);
        check(reads>32 && reads<=32+Campaign.READS_PER_FRAME,"bounded observation slice");
        int oldReads=reads;
        c.setAutoListings(b.revision,true);
        check(c.autoListings() && c.localCount()==4 && reads==oldReads+4 && lookups==1,"initial admissions");
        c.beforeSave();
        check(c.book().observations.size()==36,"save finishes refresh including new companies");
        c.saving=false;
        for (int i=0;i<250;i++) c.advance(.01f);
        check(lookups==1 && reads==72,"no repeating per-frame scan");
        Company first=c.book().stocks.values().stream().filter(x->x.spec.generated).findFirst().orElseThrow();
        String id=first.spec.id;
        var order=quote(first,c.rules,true,100);
        long cash=c.fleet();
        c.command(c.book().revision,draft->trade(draft,draft.stocks.get(id),order,cfg.rules,cash));
        c.setAutoListings(c.book().revision,false);
        now+=31;
        settle(c);
        check(lookups==1 && c.localCount()==4 && !c.autoListings(),"pause stops only new admissions");
        first=c.book().stocks.get(id);
        check(first.held==100 && first.cost==-order.transfer() && first.dividends>0 &&
              first.count==32 && !first.suspended(),"generated position still trades, earns and charts");
        var xml=serializer();
        Book loaded=(Book)xml.fromXML(xml.toXML(c.book()));
        c.dispose();
        c=new Campaign(cfg,loaded,this);
        check(!c.autoListings() && !c.book().stocks.get(id).suspended() && c.localCount()==4,"reload local companies");
        c.setAutoListings(c.book().revision,true);
        check(c.localCount()==8 && lookups==2,"resume generation");
        c.setAutoListings(c.book().revision,false);
        c.setAutoListings(c.book().revision,true);
        check(c.localCount()==8 && lookups==2,"toggle cannot force extra batches");
        paused=true;
        now+=30;
        c.advance(.01f);
        check(lookups==2,"no automatic scan while paused");
        paused=false;
        settle(c);
        check(lookups==3 && c.localCount()==12,"automatic 30 day cadence");
        now+=30;
        settle(c);
        now+=60;
        settle(c);
        check(lookups==4 && c.localCount()==16 && c.book().stocks.size()==48,"generation reaches cap then sleeps");
        missing=true;
        c.reportEconomyTick(0);
        for(int i=0;i<60;i++) c.advance(.01f);
        check(c.book().stocks.get(id).suspended() && c.book().stocks.get(id).held==100,"missing local market preserves stock");
        missing=false;
        c.reportEconomyTick(1);
        for(int i=0;i<60;i++) c.advance(.01f);
        check(!c.book().stocks.get(id).suspended() && lookups==4,"local recovery without rediscovery");
        Set<String> names=new HashSet<>();
        for (Company item:c.book().stocks.values()) {
            item.spec.validate();
            check(names.add(item.spec.ticker),"unique ticker "+item.spec.ticker);
        }
        c.dispose();
        return xml.toXML(c.book());
    }

    private void advanceUntilReady(Campaign c) throws Exception {
        long end=System.nanoTime()+3_000_000_000L;
        do {
            int initial=reads;
            c.advance(.01f);
            if (reads-initial>Campaign.READS_PER_FRAME) throw new AssertionError("review exceeded read limit");
            if (c.ready()) return; // Intentionally no idle frame after settlement.
            Thread.sleep(1);
        } while(System.nanoTime()<end);
        throw new AssertionError("Admission deadline stalled");
    }
    private String admissions(boolean background,boolean reverse,boolean jump) throws Exception {
        Config cfg=load();
        cfg.rules.background=background;
        populate(24);
        if (reverse) Collections.reverse(sector);
        Book b=start();
        b.autoListings=true;
        long first=now=b.day;
        Campaign c=new Campaign(cfg,b,this);
        try {
            advanceUntilReady(c);
            check(c.localCount()==4 && lookups==1,"initial discovery");
            if (jump) {
                now+=60;
                c.advance(.01f);
                c.beforeSave();
                var xml=serializer();
                Book restored=(Book)xml.fromXML(xml.toXML(c.book()));
                c.dispose();
                c=new Campaign(cfg,restored,this);
                advanceUntilReady(c);
            } else {
                for (int i=1;i<=60;i++) {
                    now++;
                    if (i==30) c.reportEconomyTick(1);
                    advanceUntilReady(c);
                    check(c.localCount()==4*(1+i/30),"review executed on time without idle frames");
                    if (i==45) Collections.reverse(sector);
                }
            }
            check(lookups==3 && c.localCount()==12 && c.book().nextListingDay==first+90,
                    "both dated reviews survive catch-up");
            List<Company> generated=c.book().stocks.values().stream().filter(x->x.spec.generated).toList();
            for (int i=0;i<generated.size();i++) {
                Company stock=generated.get(i);
                check(stock.opened==first+30*(i/4) && !stock.suspended(),"local opening date and availability");
                if (!jump) check(stock.count==1+now-stock.opened,"one close per observed day after admission");
            }
            return serializer().toXML(c.book());
        } finally { c.dispose(); }
    }

    static void upgrade() throws Exception {
        Book old=start();
        old.schema=3;
        old.stocks.keySet().removeIf(key->!List.of("apc","kzm","ebp","ccs","vaq","mrt","ipg","smd").contains(key));
        Company held=old.stocks.get("apc");
        held.held=75;
        held.cost=750000;
        old.pending.add(new Interval(old.day+35,signals(old)));
        old.migrate();
        StarMarketPlugin.registerListings(config,old);
        StarMarketPlugin.registerListings(config,old);
        check(old.schema==SCHEMA && old.stocks.size()==32 && held==old.stocks.get("apc") && held.held==75 &&
              held.cost==750000 && old.autoListings==null,"upgrade preserves portfolio");
        Simulation.advance(old,config.rules,old.pending.get(0).inputs,old.day+35);
        Company added=old.stocks.get("nfc");
        check(added.opened==old.day && added.count==1 && added.days==0 && !added.suspended() &&
              held.count==36 && held.dividends>0,"new listings never backdate earnings");
        Simulation.advance(old,config.rules,signals(old),old.day+1);
        check(added.count==2 && added.days==1,"new listing starts at first subsequent close");
    }
    static void settings() throws Exception {
        Path dir=Path.of("data/config/starmarket");
        JSONObject settings=new JSONObject(Files.readString(dir.resolve("settings.json")));
        JSONObject rows=new JSONObject(Files.readString(dir.resolve("securities.json")));
        settings.remove("dynamicCompanies");
        settings.remove("maxDynamicCompanies");
        Config legacy=new Config(settings,rows);
        check(!legacy.dynamicCompanies && legacy.maxDynamicCompanies==16,"old config defaults");
        settings.put("dynamicCompanies",true);
        settings.put("maxDynamicCompanies",2);
        LocalListingsTest host=new LocalListingsTest();
        host.populate(22);
        Book b=start();
        host.now=b.day;
        Campaign c=new Campaign(new Config(settings,rows),b,host);
        c.advance(.01f);
        check(c.autoListings() && c.localCount()==2 && host.lookups==1,"auto mode honors smaller cap");
        c.setAutoListings(c.book().revision,false);
        b=c.book();
        c.dispose();
        settings.put("maxDynamicCompanies",0);
        Campaign off=new Campaign(new Config(settings,rows),b,host);
        off.advance(.01f);
        check(!off.autoListings() && host.lookups==1 && off.localCount()==2,"explicit choice survives lower cap");
        rejects(()->off.setAutoListings(off.book().revision,true));
        off.dispose();
        for (int bad : new int[]{-1,33}) {
            settings.put("maxDynamicCompanies",bad);
            try {
                new Config(settings,rows);
                throw new AssertionError("Invalid limit accepted");
            } catch (IllegalArgumentException ok) { checks++; }
        }
    }
    static void verify() throws Exception {
        settings();
        upgrade();
        new LocalListingsTest().filters();
        new LocalListingsTest().missingNames();
        for (boolean jump:new boolean[]{false,true}) {
            String reference=new LocalListingsTest().admissions(false,false,jump);
            check(reference.equals(new LocalListingsTest().admissions(false,true,jump)),"market order independent");
            check(reference.equals(new LocalListingsTest().admissions(true,true,jump)),"worker independent admission schedule");
        }
        String serial=new LocalListingsTest().lifecycle(false);
        String worker=new LocalListingsTest().lifecycle(true);
        check(serial.equals(worker),"local listing replay parity");
    }
}
