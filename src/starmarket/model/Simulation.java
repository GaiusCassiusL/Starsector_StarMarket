package starmarket.model;

import java.time.LocalDate;
import java.util.Map;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

/** The date on the book is the current trading day. Its close occurs on entry into the next day. */
public final class Simulation {
    private Simulation() {}
    public static final int BATCH = 7;
    static final int BUILD_DAYS = 90;

    public static void advance(Book b, Rules r, Map<String,Signal> inputs, long through) {
        while (b.day < through) {
            LocalDate closing = LocalDate.ofEpochDay(b.day);
            boolean monthEnd = closing.getDayOfMonth() == closing.lengthOfMonth();
            boolean quarterEnd = monthEnd && closing.getMonthValue()%3==0;
            b.day++;
            MarketData.begin(b);
            for (Company c : b.stocks.values()) {
                if (b.day <= c.opened) continue;
                Signal s = inputs.get(c.spec.id);
                c.traded = 0;
                if (s == null || s.missing) {
                    // Null is a gap in a superseded observation pass. Never backfill
                    // it from a future signal or invent revenue for the missing days.
                    c.suspension = "Market or listing unavailable";
                    c.awaitingClose=true;
                    if (c.offer != null && b.day >= c.offer.deadline) refund(b,c);
                    // A halt blocks trades and new business, not an already earned dividend.
                    if (monthEnd) settleMonth(b,c,closing.lengthOfMonth());
                    c.previous=c.quote;
                } else {
                    c.suspension = "";
                    step(b,c,s,r,monthEnd,closing.lengthOfMonth());
                }
                if (quarterEnd) closeQuarter(b,c);
                if (quarterEnd && closing.getMonthValue()==12) closeYear(b,c);
                MarketData.observe(b,c);
            }
            MarketData.finish(b,r);
            b.revision++;
        }
    }

    private static void step(Book b, Company c, Signal s, Rules r, boolean monthEnd, int length) {
        Spec spec = c.spec;
        boolean armed = "hand_weapons".equals(spec.commodity);
        boolean freight = "spaceport".equals(spec.industry) || "megaport".equals(spec.industry);
        double interference = c.policy == 3 ? .45 : 1;
        double stability = clamp((s.stability - 7) * .024,-.18,.06);
        double access = clamp((s.access - .75) * (freight ? .15 : .08),-.2,.08);
        double supply = clamp((s.supply - spec.size) * .008, -.055, .045);
        double growth = clamp((s.size - spec.size) * (freight ? .10 : .05),-.25,.25);
        double demand = s.war && armed ? .085 : s.war ? -.014 : 0;
        if (s.rivalDown && !s.disrupted) demand += .105;
        double capacity = (s.disrupted ? .32 + .15*c.completed : 1) *
                          (s.lost ? .75 : 1);
        double shortage = Math.min(.30,Math.max(0,s.deficit) * .055);
        double factor = clamp(1 + stability + access + supply + growth + demand - shortage*interference,.45,1.38);
        double output = clamp(factor*capacity, .08,1.45);
        double expansion = 1 + (spec.founder ? .35 : .12) * c.completed;
        double sales = spec.revenue * output * expansion;
        double costs = spec.expenses * (.61 + .39 * output + .025 * (c.policy == 3 ? 1 : 0)
                 + (s.disrupted ? .06 : 0) + shortage*.22*interference) * (1 + (expansion-1)*.95);
        if (c.policy == 2) {
            sales *= 1.035;
            costs *= 1.016;
        }
        c.salesAcc += sales;
        c.expenseAcc += costs;
        c.days++;
        String reason;
        if (s.disrupted) reason = "Disrupted production at " + s.location;
        else if (s.lost) reason = "Charter at risk after change of control";
        else if (s.deficit > 0) reason = "Shortage at " + s.location + " (" + s.deficit + " levels)";
        else if (s.rivalDown) reason = "Rival refinery offline";
        else if (armed && s.war) reason = "Wartime equipment orders";
        else if (s.size != spec.size) reason = "Local market size " + s.size;
        else if (s.stability < 5) reason = "Low local stability";
        else if (s.access < .45) reason = "Restricted export access";
        else if (s.war) reason = "War raises transport risks";
        else reason = "Routine operations at " + s.location;
        if (!reason.equals(c.reason) && (c.count>1 || !reason.startsWith("Routine"))) b.dispatch(c,reason);
        c.reason = reason;

        // A distribution during a halt changes the mark, but the last trading
        // close remains the comparison price when the listing reopens.
        c.previous = c.awaitingClose && c.count>0 ? c.close(0) : c.quote;
        double normal = spec.revenue - spec.expenses;
        double earn = clamp((.74*c.earnings + .26*(sales-costs))/normal,-1,2.6);
        double assets = clamp((c.cash - c.initialCash() - c.arrears) / (double)(spec.price*spec.shares),-.42,.40);
        double value = .65 + .21*earn + .14*output + assets + .105*c.completed;
        // The new charter has 7,000 pre-IPO shares, then 10,000 after financing its berths.
        if (spec.founder && c.publicIssue) value += .31;
        double target = spec.price * (double)spec.shares / c.shares * clamp(value,.10,3);
        double shock = random(b,c,1);
        double noise = shock * r.noise / 10000d;
        if (random(b,c,2) > .99) {
            noise += shock * .026;
            b.dispatch(c,shock > 0 ? "New contract bids" : "Insurers revise risk premium");
        }
        double next = c.quote + (target-c.quote) * r.response/10000d + c.quote*noise;
        c.quote = Math.max(10,Math.round(clamp(next,.92*c.quote,1.08*c.quote)));
        if (monthEnd) settleMonth(b,c,length);
        projects(b,c,s,output);
        c.recordClose();
        c.awaitingClose=false;
    }

    private static void closeQuarter(Book b, Company c) {
        c.reportSales=c.quarterSales;
        c.reportCost=c.quarterCost;
        c.reportPool=c.quarterPool;
        c.reportDay=b.day;
        c.reportMonths=c.months;
        c.quarterSales=c.quarterCost=c.quarterPool=0;
        c.months=0;
    }

    private static void closeYear(Book b, Company c) {
        c.annualSales=c.yearSales;
        c.annualCost=c.yearCost;
        c.annualPool=c.yearPool;
        c.annualMonths=c.yearMonths;
        c.annualDay=b.day;
        c.yearSales=c.yearCost=c.yearPool=0;
        c.yearMonths=0;
    }

    static void settleMonth(Book b, Company c, int length) {
        if (c.lastClose >= b.day || c.days == 0) return;
        c.lastClose = b.day;
        c.statementDays = c.days;
        c.revenue = Math.round(c.salesAcc/length);
        c.expenses = Math.round(c.expenseAcc/length);
        c.earnings = .65*c.earnings + .35*(c.salesAcc-c.expenseAcc)/c.days;
        c.days = 0;
        c.salesAcc = c.expenseAcc = 0;
        long net = Math.addExact(c.cash-c.arrears,c.profit());
        c.cash = Math.max(0,net);
        c.arrears = Math.max(0,-net);
        c.distributed = Math.min(Math.max(0,c.cash-c.reserve),Math.max(0,c.profit()) * c.payout/100);
        c.cash -= c.distributed;
        c.quarterSales += c.revenue;
        c.quarterCost += c.expenses;
        c.quarterPool += c.distributed;
        c.months++;
        c.yearSales+=c.revenue;
        c.yearCost+=c.expenses;
        c.yearPool+=c.distributed;
        c.yearMonths++;
        if (c.watched || c.held>0)
            b.dispatch(c,"Monthly profit "+signed(c.profit())+" cr. Dividend pool "+money(c.distributed)+" cr.");
        c.lastDividend = dividend(c);
        c.dividends = Math.addExact(c.dividends,c.lastDividend);
        b.wallet = Math.addExact(b.wallet,c.lastDividend);
        // Mark ex-dividend now. The lower cash balance feeds subsequent daily targets.
        c.quote = Math.max(10,c.quote - Math.round(c.distributed/(double)c.shares));
        if (c.held > 0) {
            b.entry(c.spec.ticker + "   Dividend " + signed(c.lastDividend) + " on " + c.held + " shares");
            if (c.distributed == 0) b.dispatch(c,"Dividend suspended: " +
                    (c.profit() <= 0 ? "operating loss" : "reserve requirement"));
        }
        if (!c.suspended() && c.motion != 0) {
            if (c.stake() >= (c.motion == 3 ? c.spec.controlStake : c.spec.boardStake)) {
                c.policy = c.motion;
                c.payout = switch(c.policy) { case 1 -> 75; case 2 -> 15; default -> c.spec.payout; };
                b.dispatch(c,"Board adopted " + POLICIES[c.policy]);
            } else b.dispatch(c,"Motion lapsed after share sale");
            c.motion = 0;
        }
    }

    private static long dividend(Company c) {
        if (c.held==0 || c.distributed==0) return 0;
        long amount=Math.multiplyExact(c.distributed,c.held);
        long cents=amount/c.shares, fraction=amount%c.shares;
        if (fraction==0) return cents;
        c.includeShareCount(c.shares);
        long units=c.dividendRemainder+fraction*(c.dividendScale/c.shares);
        c.dividendRemainder=units%c.dividendScale;
        return cents+units/c.dividendScale;
    }

    private static void projects(Book b, Company c, Signal s, double output) {
        if (c.buildDays > 0) {
            if (!s.disrupted && !s.lost && --c.buildDays == 0) {
                c.completed++;
                c.projectBudget = 0;
                b.dispatch(c,"Online: " + c.spec.project);
                c.nextOffer = b.day + 120;
            }
        } else if (c.offer != null) {
            if (b.day >= c.offer.deadline) {
                if (output < .80 || s.lost || c.arrears > 0) refund(b,c);
                else issue(b,c);
            }
        } else if (!c.spec.founder && c.completed < 2 && c.attempts < 5 && c.arrears == 0 &&
                b.day >= c.nextOffer && output >= .85) {
            openOffer(b,c,false);
        }
    }
    public static void openOffer(Book b, Company c, boolean ipo) {
        require(!c.suspended() && c.offer == null && c.buildDays == 0, "Project unavailable.");
        if (ipo) require(c.spec.founder && !c.publicIssue && b.day >= c.nextOffer && c.arrears == 0,
                "The public offering is not available yet.");
        Offer o = new Offer();
        o.ipo = ipo;
        o.price = ipo ? c.spec.price : c.quote;
        o.quantity = ipo ? 3000 : c.shares/10;
        o.entitlement = ipo ? 0 : (int)((long)o.quantity*c.held/c.shares);
        o.deadline = b.day + 20;
        c.offer = o;
        c.attempts++;
        b.dispatch(c,"Subscriptions open for " + c.spec.project + " until " + date(o.deadline));
        b.revision++;
    }
    private static void refund(Book b, Company c) {
        long amount = c.escrow();
        b.wallet = Math.addExact(b.wallet,amount);
        if (amount > 0) b.entry(c.spec.ticker + "   Escrow returned " + money(amount));
        b.dispatch(c,"Funding withdrawn. Subscriptions refunded.");
        c.offer = null;
        c.nextOffer = b.day+75;
    }
    private static void issue(Book b, Company c) {
        Offer o = c.offer;
        long total = o.price * o.quantity;
        c.cost = Math.addExact(c.cost,c.escrow());
        c.held += o.subscribed;
        // Strategic investors take their proportional allocation from the outside subscriptions.
        c.strategicShares += (int)((long)c.strategicShares*o.quantity/c.shares);
        c.quote = Math.round((c.quote * (double)c.shares + total)/(c.shares + o.quantity));
        c.shares += o.quantity;
        // All proceeds are restricted construction capital. They never count as operating income.
        c.projectBudget = total;
        c.buildDays = BUILD_DAYS;
        if (o.ipo) {
            c.publicIssue=true;
            c.previous=c.quote;
        }
        if (o.subscribed > 0) b.entry(c.spec.ticker + "   Issued " + o.subscribed + " shares for " + money(c.escrow()));
        b.dispatch(c,"Raised " + money(total) + " for " + c.spec.project);
        c.offer = null;
    }
    private static double clamp(double x,double low,double high) { return Math.max(low, Math.min(x,high)); }
    private static double random(Book b, Company c, int channel) {
        long x = b.seed + b.day*0x9E3779B97F4A7C15L + (long)c.spec.id.hashCode()*31 + channel;
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        return ((x ^ (x >>> 31)) >>> 11) * 0x1.0p-52 - 1;
    }
}
