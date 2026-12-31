package starmarket;

import com.fs.starfarer.api.campaign.econ.*;
import java.util.*;
import starmarket.model.Book;
import static starmarket.model.Book.*;

/** Runs on the campaign thread. Only a plain company specification survives discovery. */
final class LocalListings {
    static final int INTERVAL = 30, BATCH = 4, MAX_INSPECTIONS = 12;

    private record Business(String name, String code, int premium, String project) {}
    private static final Map<String,Business> PRODUCTS = Map.ofEntries(
        Map.entry("food",new Business("Provisioners","F",0,"Regional food depots")),
        Map.entry("lobster",new Business("Mariculture","A",31,"Cold storage barges")),
        Map.entry("organics",new Business("Bioproducts","B",8,"Feedstock processing line")),
        Map.entry("ore",new Business("Mining Union","M",3,"Ore conveyors")),
        Map.entry("rare_ore",new Business("Deep Excavation","X",28,"Subsurface drilling rigs")),
        Map.entry("volatiles",new Business("Gas Recovery","G",21,"Collection platforms")),
        Map.entry("metals",new Business("Metalworks","W",15,"Induction furnaces")),
        Map.entry("rare_metals",new Business("Advanced Alloys","A",43,"Purification plant")),
        Map.entry("fuel",new Business("Propellants","P",25,"Fuel containment tanks")),
        Map.entry("supplies",new Business("Outfitters","S",19,"Supply packaging line")),
        Map.entry("heavy_machinery",new Business("Industrial Tools","T",34,"Machine shop")),
        Map.entry("hand_weapons",new Business("Armaments","D",35,"Ballistics laboratory")),
        Map.entry("ships",new Business("Shipbuilding","H",65,"Modular ship berths")),
        Map.entry("domestic_goods",new Business("Manufacturing","C",12,"Assembly plant")),
        Map.entry("luxury_goods",new Business("Artisans","L",45,"Precision workshop"))
    );

    static int count(Book book) {
        int n=0;
        for (Company c : book.stocks.values()) if (c.spec.generated) n++;
        return n;
    }

    private static String availableTicker(String prefix,Set<String> taken) {
        String ticker=prefix;
        for (int n=2;taken.contains(ticker);n++) {
            String suffix=Integer.toString(n);
            ticker=prefix.substring(0,Math.min(prefix.length(),10-suffix.length()))+suffix;
        }
        return ticker;
    }

    /** Fixed names win. Reserve every existing symbol before assigning suffixes. */
    static void reconcileTickers(Book book) {
        Set<String> reserved=new HashSet<>(), assigned=new HashSet<>();
        for (Company c : book.stocks.values()) reserved.add(c.spec.ticker);
        if (reserved.size()==book.stocks.size()) return;
        for (boolean generated : new boolean[]{false,true}) {
            for (Company c : book.stocks.values()) {
                if (generated!=c.spec.generated || assigned.add(c.spec.ticker)) continue;
                String old=c.spec.ticker;
                c.spec=c.spec.copy();
                c.spec.ticker=availableTicker(old,reserved);
                reserved.add(c.spec.ticker);
                assigned.add(c.spec.ticker);
                book.dispatch(c,c.spec.name+"   Ticker changed from "+old+" to "+c.spec.ticker);
            }
        }
    }

    private static String family(String industry) {
        return switch (industry) {
            case "heavyindustry" -> "orbitalworks";
            case "megaport" -> "spaceport";
            default -> industry;
        };
    }

    // Reuse a single market only for distinct industries. Never discover a second local company there.
    private static Spec inspect(MarketAPI m, Book b) {
        if (m == null || !m.isInEconomy() || m.isHidden() || m.isPlayerOwned() ||
            m.isPlanetConditionMarketOnly() || m.getSize()<3 || m.getSize()>12 ||
            m.getId()==null || m.getId().isBlank() || m.getName()==null || m.getName().isBlank() ||
            m.getFactionId()==null || m.getFactionId().isBlank()) return null;
        Set<String> used = new HashSet<>();
        for (Company c : b.stocks.values()) if (m.getId().equals(c.spec.market)) {
            if (c.spec.generated) return null;
            used.add(family(c.spec.industry));
        }
        String sector = null, product = null;
        int best=0;
        for (Industry i : m.getIndustries()) {
            if (i==null || i.getId()==null || !i.isIndustry() || i.isHidden() || i.isDisrupted() ||
                !i.isFunctional() || used.contains(family(i.getId()))) continue;
            for (MutableCommodityQuantity q : i.getAllSupply()) {
                String id=q.getCommodityId();
                if (id==null || !PRODUCTS.containsKey(id)) continue;
                int output=q.getQuantity().getModifiedInt();
                if (output<=0 || output<best) continue;
                // Resolve equal production without relying on industry or commodity iteration order.
                if (output==best && (id.compareTo(product)>0 ||
                    (id.equals(product) && i.getId().compareTo(sector)>=0))) continue;
                best=output;
                sector=i.getId();
                product=id;
            }
        }
        if (product==null || m.getCommodityData(product)==null) return null;
        Business type=PRODUCTS.get(product);
        Spec s=new Spec();
        s.generated=true;
        s.market=m.getId();
        s.faction=m.getFactionId();
        s.size=m.getSize();
        s.industry=family(sector);
        s.commodity=product;
        s.project=type.project;
        s.name=m.getName()+" "+type.name;
        s.description="Local producer of "+product.replace('_',' ')+" at "+m.getName()+
                      ". Earnings depend on the "+sector.replace('_',' ')+" industry.";
        String stem=m.getName().toUpperCase(Locale.ROOT).replaceAll("[^A-Z]","")+"EX";
        String prefix=stem.substring(0,2)+type.code;
        Set<String> taken=new HashSet<>();
        for (Company c : b.stocks.values()) taken.add(c.spec.ticker);
        s.ticker=availableTicker(prefix,taken);
        String key="local_"+Integer.toUnsignedString(s.market.hashCode(),36);
        s.id=key;
        for (int n=2;b.stocks.containsKey(s.id);n++) s.id=key+"_"+n;

        // Scale the capital base with the actual market and production level. Terms freeze at admission.
        Random rng=new Random(b.seed ^ ((long)s.market.hashCode()<<32) ^ sector.hashCode());
        s.price=(12 + 7*s.size + type.premium + rng.nextInt(21))*100L;
        s.shares=(9 + 3*s.size + Math.min(12,best) + rng.nextInt(8))*1000;
        s.locked=s.shares/100*(5*rng.nextInt(13));
        s.liquidity=s.shares/100*(2+rng.nextInt(4));
        s.revenue=s.price*s.shares*(74+rng.nextInt(27))/1000;
        s.expenses=s.revenue*(80+rng.nextInt(9))/100;
        s.payout=25+5*rng.nextInt(9);
        s.validate();
        return s;
    }

    static int discover(Book b, int limit, Campaign.Host host) {
        int room=Math.min(BATCH,limit-count(b));
        if (room<=0 || (b.nextListingDay!=0 && b.day<b.nextListingDay)) return 0;
        // The economy's iteration order can change on load. Read each ID once,
        // and only inspect industries for the bounded window below.
        TreeMap<String,MarketAPI> byId=new TreeMap<>();
        for (MarketAPI market : host.markets()) {
            try {
                String id=market==null ? null : market.getId();
                if (id!=null && !id.isBlank()) byId.putIfAbsent(id,market);
            } catch (RuntimeException error) {
                host.warnDiscovery(error);
            }
        }
        List<MarketAPI> markets=new ArrayList<>(byId.values());
        int n=markets.size(), added=0;
        int start=b.nextListingDay==0 && n>0 ? Math.floorMod(b.seed,n) : b.marketCursor;
        b.nextListingDay=b.day+INTERVAL;
        for (int j=0;j<Math.min(n,MAX_INSPECTIONS) && added<room;j++) {
            int index=Math.floorMod(start+j,n);
            b.marketCursor=(index+1)%n;
            Spec s;
            try {
                s=inspect(markets.get(index),b);
            } catch (RuntimeException error) {
                host.warnDiscovery(error);
                continue;
            }
            if (s==null) continue;
            Company company=new Company(s,b.day);
            b.stocks.put(s.id,company);
            b.dispatch(company,"New local listing: "+s.name);
            added++;
        }
        return added;
    }
}
