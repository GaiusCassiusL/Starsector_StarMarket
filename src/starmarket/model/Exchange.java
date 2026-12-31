package starmarket.model;

import java.math.BigInteger;
import java.util.Locale;
import static starmarket.model.Book.*;

/** Pure financial operations. Callers apply commands to a private draft before publishing. */
public final class Exchange {
    private Exchange() {}
    public static String money(long value) {
        return String.format(Locale.US, "%,.2f", value / 100d);
    }
    public static String signed(long value) { return (value > 0 ? "+" : "") + money(value); }
    public static String percent(double value) { return String.format(Locale.US, "%.2f%%", value); }
    private static long charge(long gross, int bps) {
        return (Math.multiplyExact(gross, bps) + 9999) / 10000;
    }
    public static long bid(Company c, Rules rules) {
        return Math.max(1, c.quote - charge(c.quote, rules.halfSpread));
    }
    public static long ask(Company c, Rules rules) {
        return c.quote + charge(c.quote, rules.halfSpread);
    }
    public static long paper(Company c, Rules r) { return bid(c,r) * c.held - c.cost; }

    public static void watch(Book b,Company c) {
        c.watched=!c.watched;
        b.revision++;
    }
    public static void priceAlert(Book b,Company c,boolean above,long price) {
        require(price==0 || (!c.suspended() && price>=10 && price<=100000000000L &&
                (above ? price>c.quote : price<c.quote)),
                above ? "Set a target above the current close." : "Set a target below the current close.");
        if (above) c.alertAbove=price;
        else c.alertBelow=price;
        if (price!=0) c.watched=true;
        b.revision++;
    }

    public record Ticket(boolean buy, int quantity, long unit, long fee, long transfer, long costOut) {}
    public static Ticket quote(Company c, Rules rules, boolean buy, int n) {
        require(!c.suspended(), "Trading suspended.");
        require(c.trading(), "Trading opens after a successful public offering.");
        require(n > 0 && n <= c.volume(), "Quantity exceeds remaining daily volume.");
        require(buy ? n <= c.publicSupply() : n <= c.saleLimit(),
                buy ? "Insufficient public float." : "Not enough unlocked shares.");
        long unit = buy ? ask(c,rules) : bid(c,rules);
        long gross = Math.multiplyExact(unit, n);
        long fee = charge(gross, rules.fee);
        long transfer = buy ? -gross - fee : gross - fee;
        long removed = 0;
        if (!buy) {
            removed = n == c.held ? c.cost : BigInteger.valueOf(c.cost).multiply(BigInteger.valueOf(n))
                      .add(BigInteger.valueOf(c.held/2)).divide(BigInteger.valueOf(c.held)).longValueExact();
        }
        return new Ticket(buy,n,unit,fee,transfer,removed);
    }
    public static void trade(Book b, Company c, Ticket t, Rules r, long availableFleet) {
        require(t.equals(quote(c,r,t.buy,t.quantity)), "Quote expired.");
        transfer(b,t.transfer,availableFleet);
        c.traded += t.quantity;
        if (t.buy) {
            c.held += t.quantity;
            c.cost = Math.subtractExact(c.cost,t.transfer);
        } else {
            c.held -= t.quantity;
            c.cost -= t.costOut;
            c.realized = Math.addExact(c.realized,t.transfer - t.costOut);
        }
        b.entry(c.spec.ticker + (t.buy ? "   Bought " : "   Sold ") + t.quantity + " at " +
            money(t.unit) + "   Fee " + money(t.fee) + "   Net " + signed(t.transfer));
        b.revision++;
    }

    public static void transfer(Book b, long delta, long availableFleet) {
        long after = Math.addExact(b.wallet,delta);
        require(after >= -Math.max(0,availableFleet), "Insufficient fleet credits.");
        b.wallet = after;
    }

    /** Carry sub-credit change, including any difference imposed by float granularity. */
    public record Payment(float balance, long remainder) {}
    public static Payment settle(long wallet, float balance) {
        require(Float.isFinite(balance), "Invalid fleet balance.");
        if (wallet == 0) return new Payment(balance,0);
        long before = Math.round((double)balance * 100);
        long after = Math.addExact(before,wallet);
        require(wallet > 0 || after >= 0, "Insufficient fleet credits.");
        double target = after / 100d;
        float result = (float) target;
        long delivered = Math.round((double) result * 100) - before;
        if (delivered > wallet || (delivered == 0 && wallet < 0)) {
            result = Math.nextDown(result);
            delivered = Math.round((double) result * 100) - before;
        }
        require(Float.isFinite(result) && delivered <= wallet && (wallet > 0 || result >= 0),
              "Balance too large to settle this order.");
        return new Payment(result,Math.subtractExact(wallet,delivered));
    }

    public static void subscribe(Book b, Company c, int n, long fleet) {
        Offer o = c.offer;
        require(!c.suspended() && o != null && b.day < o.deadline, "Offer closed.");
        require(n > 0 && n <= o.entitlement - o.subscribed, "Exceeds the remaining allocation.");
        long cost = Math.multiplyExact(o.price,n);
        transfer(b,-cost,fleet);
        o.subscribed += n;
        b.entry(c.spec.ticker + "   Reserved " + n + " new shares   Escrow " + money(cost));
        b.revision++;
    }

    public static final String[] POLICIES = {"Standard", "Income", "Reinvestment", "Security"};
    public static void vote(Book b, Company c, int motion) {
        require(!c.suspended() && c.stake() >= c.spec.boardStake, "A board seat requires " + c.spec.boardStake + "% ownership.");
        require(motion >= 1 && motion <= 3 && (motion != 3 || c.stake() >= c.spec.controlStake),
                "Control requires " + c.spec.controlStake + "%.");
        require(c.motion == 0, "A motion is already scheduled.");
        c.motion = motion;
        b.entry(c.spec.ticker + "   Next board meeting: " + POLICIES[motion]);
        b.revision++;
    }

    public static final long CHARTER_COST = 70000000L;
    public static void charter(Book b, String marketId, String name, String owner, int size, long fleet) {
        String id = "charter_" + marketId;
        require(!b.stocks.containsKey(id), "Already incorporated.");
        int count = 0;
        for (Company c : b.stocks.values()) if (c.spec.founder) count++;
        require(count < 10, "Charter limit reached.");
        Spec s = new Spec();
        s.founder = true;
        s.id = id;
        s.ticker = "CH" + (count + 1);
        s.name = name + " Colonial Freight";
        s.description = "A separate freight business chartered on " + name +
                ". Founder lock: 5,100 shares. A public issue finances new berths.";
        s.market = marketId;
        s.faction = owner;
        s.industry = "spaceport";
        s.commodity = "supplies";
        s.size = size;
        s.shares = 7000;
        s.price = 10000;
        s.revenue = 6500000;
        s.expenses = 5700000;
        s.payout = 40;
        s.liquidity = 250;
        s.project = "Orbital freight berths";
        Company c = new Company(s,b.day);
        c.held = c.shares;
        c.cost = CHARTER_COST;
        transfer(b,-CHARTER_COST,fleet);
        b.stocks.put(id,c);
        b.dispatch(c,"Freight charter founded at "+name+".");
        b.entry(s.ticker + "   Founded " + s.name + " for 700,000 cr");
        b.revision++;
    }
    public static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }
}
