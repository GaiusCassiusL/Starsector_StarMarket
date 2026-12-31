package starmarket.model;

import java.util.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

/** End-of-day figures are computed on the financial draft. Screens are calculated only on request. */
public final class MarketData {
    private MarketData() {}
    public static final String SECTOR="";
    public static String industry(Company c) {
        return switch(c.spec.industry) {
            case "megaport" -> "spaceport";
            case "heavyindustry" -> "orbitalworks";
            default -> c.spec.industry;
        };
    }
    public static String label(String key) {
        return switch(key) {
            case SECTOR -> "Sector composite";
            case "fuelprod" -> "Fuel production";
            case "orbitalworks" -> "Heavy industry";
            case "lightindustry" -> "Light industry";
            case "spaceport" -> "Ports";
            default -> key.substring(0,1).toUpperCase(Locale.ROOT)+key.substring(1).replace('_',' ');
        };
    }
    static void begin(Book b) {
        for (Series s:b.indices.values()) {
            s.members=0;
            s.contributors=0;
            s.returns=0;
        }
    }
    private static void add(Book b,String key,Company c,long before) {
        Series s=b.indices.get(key);
        if (s==null) {
            s=new Series();
            s.record(100000);
            b.indices.put(key,s);
        }
        s.members++;
        // Count an IPO as a member immediately. A fabricated zero return
        // would dilute the other members' moves on its first public close.
        if (c.hasMove()) {
            s.returns+=(c.quote-before)/(double)before;
            s.contributors++;
        }
    }
    static void observe(Book b,Company c,long before) {
        if (c.suspended()) return;
        if (c.trading()) {
            add(b,SECTOR,c,before);
            add(b,industry(c),c,before);
        }
        if (c.alertAbove>0 && c.quote>=c.alertAbove) {
            b.alert(c,"Closed at "+money(c.quote)+" cr, reaching the upper target of "+money(c.alertAbove)+".");
            c.alertAbove=0;
        }
        if (c.alertBelow>0 && c.quote<=c.alertBelow) {
            b.alert(c,"Closed at "+money(c.quote)+" cr, reaching the lower target of "+money(c.alertBelow)+".");
            c.alertBelow=0;
        }
    }
    static void finish(Book b,Rules r) {
        for (Series s:b.indices.values()) {
            double factor=s.contributors==0 ? 1 : 1+s.returns/s.contributors;
            s.record(Math.max(1,Math.round(s.at(0)*factor)));
        }
        long value=0,result=0;
        for (Company c:b.stocks.values()) {
            value+=c.held*bid(c,r);
            result+=c.realized+c.dividends-c.cost;
        }
        b.holdings.record(value);
        b.performance.record(value+result);
    }

    public record Risk(int changes, double volatility, double drawdown) {}
    public static Risk risk(Company c) {
        int n=Math.min(c.historyCount()-1,30);
        if (n<=0) return new Risk(0,0,0);
        double sum=0, squares=0, drop=0, peak=c.close(n);
        for (int i=n-1;i>=0;i--) {
            double price=c.close(i);
            double pct=100*(price/c.close(i+1)-1);
            peak=Math.max(peak,price);
            drop=Math.max(drop,100*(1-price/peak));
            sum+=pct;
            squares+=pct*pct;
        }
        return new Risk(n,Math.sqrt(Math.max(0,squares/n-sum*sum/(n*n))),drop);
    }

    public enum Filter {
        ALL("All listings"), WATCHED("Watchlist"), OWNED("Held"), ACTIVE("Trading"), HALTED("Suspended");
        public final String title;
        Filter(String title) { this.title=title; }
    }
    public enum Sort {
        LISTED("Listing order"), SYMBOL("Ticker"), PRICE("Price"), MOVE("Daily change"), STAKE("Stake"), RISK("Volatility");
        public final String title;
        Sort(String title) { this.title=title; }
    }
    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replace('_',' ').replace('-',' ');
    }
    private static boolean matches(Book b,Company c,String query) {
        Spec s=c.spec;
        Signal live=b.observations==null ? null : b.observations.get(s.id);
        // Retain both the IDs and familiar names, even for a suspended or older listing.
        String faction=switch(s.faction) {
            case "persean" -> "Persean League";
            case "tritachyon" -> "Tri-Tachyon";
            case "independent" -> "Independents";
            default -> s.faction;
        };
        String fields=String.join("\n",s.ticker,s.name,s.market,s.faction,faction,s.commodity,label(industry(c)),
                live==null ? "" : live.location,
                live==null || live.factionName==null ? "" : live.factionName,
                live==null || live.commodityName==null ? "" : live.commodityName);
        return normalize(fields).contains(query);
    }
    private static Comparator<Company> ranking(List<Company> rows,Sort sort,boolean descending) {
        Map<Company,Double> values=new HashMap<>();
        for (Company c:rows) {
            if (sort==Sort.MOVE && c.hasMove()) values.put(c,c.quote/(double)c.previous);
            if (sort==Sort.RISK && c.hasMove() && c.historyCount()>=3) values.put(c,risk(c).volatility());
        }
        // Companies without a comparable value follow the ranked rows in both directions.
        Comparator<Double> order=descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
        return Comparator.comparing(values::get,Comparator.nullsLast(order));
    }
    public static List<Company> screen(Book b,String text,Filter filter,String group,Sort sort,boolean descending) {
        String query=normalize(text.strip());
        List<Company> results=new ArrayList<>();
        for (Company c:b.stocks.values()) {
            if (!group.isEmpty() && !industry(c).equals(group)) continue;
            boolean matches=switch(filter) {
                case ALL -> true;
                case WATCHED -> c.watched;
                case OWNED -> c.held>0;
                case ACTIVE -> c.trading();
                case HALTED -> c.suspended();
            };
            if (!matches) continue;
            if (!query.isEmpty() && !matches(b,c,query)) continue;
            results.add(c);
        }
        if (sort==Sort.LISTED) {
            if (descending) Collections.reverse(results);
            return results;
        }
        Comparator<Company> cmp=switch(sort) {
            case SYMBOL -> Comparator.comparing(c->c.spec.ticker);
            case PRICE -> Comparator.comparingLong(c->c.quote);
            case STAKE -> Comparator.comparingDouble(Company::stake);
            case MOVE,RISK -> ranking(results,sort,descending);
            default -> throw new IllegalStateException();
        };
        if (descending && sort!=Sort.MOVE && sort!=Sort.RISK) cmp=cmp.reversed();
        results.sort(cmp.thenComparing(c->c.spec.ticker));
        return results;
    }
}
