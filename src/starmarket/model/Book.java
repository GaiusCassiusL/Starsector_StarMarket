package starmarket.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** The only durable financial state. Money is in hundredths of a credit. */
public final class Book {
    public static final int SCHEMA = 6;
    public int schema = SCHEMA;
    public long seed, day, revision, wallet;
    // Until the player makes an explicit choice the configuration supplies the default.
    public Boolean autoListings;
    public long nextListingDay;
    public int marketCursor;
    public LinkedHashMap<String, Company> stocks = new LinkedHashMap<>();
    public ArrayList<String> news = new ArrayList<>(), ledger = new ArrayList<>();
    public ArrayList<Interval> pending = new ArrayList<>();
    // The observation in effect for the current, unfinished trading day survives a reload.
    public LinkedHashMap<String,Signal> observations;

    public static final class Spec implements Cloneable {
        public String id, ticker, name, description, market, faction, industry, commodity, project, rival;
        public int size, shares, locked, liquidity, payout;
        public int briefingStake = 1, boardStake = 25, controlStake = 51;
        public long price, revenue, expenses;
        public boolean founder, generated;

        // Config definitions and outstanding calculations may share the original charter.
        public Spec copy() {
            try { return (Spec) super.clone(); }
            catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
        }

        public void validate() {
            if (!id.matches("[a-z0-9_]{1,96}") || !ticker.matches("[A-Z0-9]{2,10}") ||
                name.isBlank() || market.isBlank() || faction.isBlank() || commodity.isBlank() ||
                industry.isBlank() || project.isBlank() || description.isBlank() ||
                shares < 100 || shares > 1000000 || locked < 0 || locked >= shares ||
                price < 100 || price > 1000000 || size < 1 || size > 12 ||
                liquidity <= 0 || liquidity > shares || payout < 0 || payout > 90 ||
                briefingStake < 1 || briefingStake > boardStake || boardStake > controlStake ||
                controlStake < 51 || controlStake > 100 ||
                revenue <= expenses || expenses < 0 || revenue > 10000000000L)
                throw new IllegalArgumentException("Invalid security fields for " + id);
        }
    }

    public static final class Rules {
        public int halfSpread = 50, fee = 25, noise = 35, response = 1100;
        public boolean background = true, diagnostics, notify = true;
        public void validate() {
            if (halfSpread < 1 || halfSpread > 500 || fee < 0 || fee > 500 ||
                noise < 0 || noise > 500 || response < 1 || response > 10000)
                throw new IllegalArgumentException("Invalid StarMarket basis points");
        }
    }

    public static final class Company implements Cloneable {
        public Spec spec;
        public int shares, strategicShares, held, traded, payout;
        public long quote, previous, cost, realized, dividends, lastDividend, cash, reserve, arrears;
        public long revenue, expenses, distributed, lastClose, opened, nextOffer;
        public long quarterSales, quarterCost, quarterPool, reportSales, reportCost, reportPool, reportDay;
        public int reportMonths, months, statementDays;
        public double salesAcc, expenseAcc, earnings, residual;
        public int days, policy, motion, completed, attempts;
        public String reason = "Opening reference price", suspension = "";
        public long[] closes = new long[90];
        public int cursor, count;
        public Offer offer;
        public int buildDays;
        public long projectBudget;
        public boolean publicIssue;
        public Company copy() {
            try {
                Company c = (Company) super.clone();
                c.closes = closes.clone();
                c.offer = offer == null ? null : offer.copy();
                return c;
            } catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
        }

        public Company(Spec s, long day) {
            spec = s;
            shares = s.shares;
            strategicShares = s.locked;
            payout = s.payout;
            quote = previous = s.price;
            opened = day;
            lastClose = day - 1;
            nextOffer = day + (s.founder ? 1 : 14 + Math.floorMod(s.id.hashCode(), 48));
            earnings = s.revenue - s.expenses;
            cash = initialCash();
            reserve = s.expenses;
            recordClose();
        }

        public long initialCash() { return spec.founder ? spec.price * spec.shares : spec.expenses * 2; }
        public int founderLock() { return spec.founder ? (publicIssue ? 5100 : 7000) : 0; }
        public int publicSupply() { return shares - strategicShares - held; }
        public int saleLimit() { return Math.max(0, held - founderLock()); }
        public int volume() { return Math.max(0, spec.liquidity - traded); }
        public double stake() { return 100d * held / shares; }
        public boolean suspended() { return !suspension.isEmpty(); }
        public long escrow() { return offer == null ? 0 : offer.price * offer.subscribed; }
        public long profit() { return revenue - expenses; }
        public void recordClose() {
            closes[cursor] = quote;
            cursor = (cursor + 1) % closes.length;
            count = Math.min(count + 1, closes.length);
        }
        public long close(int ago) { return closes[Math.floorMod(cursor - 1 - ago, closes.length)]; }
    }

    public static final class Offer implements Cloneable {
        public int quantity, entitlement, subscribed;
        public long price, deadline;
        public boolean ipo;
        public Offer copy() {
            try { return (Offer) super.clone(); }
            catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
        }
    }

    /** Built by the game thread and never modified after submission. */
    public static final class Signal {
        public int size, deficit, supply;
        public double stability = 7, access = 0.75;
        public boolean disrupted, lost, war, rivalDown, missing;
        public String location = "";
    }
    public static final class Interval {
        public long through;
        public LinkedHashMap<String,Signal> inputs;
        public Interval(long through, LinkedHashMap<String,Signal> inputs) {
            this.through = through;
            this.inputs = inputs;
        }
    }

    public Book(long seed, long day) { this.seed = seed; this.day = day; }

    /** A worker owns all its writable data. No futures, game objects or backlog cross over. */
    public Book snapshot() {
        Book b = new Book(seed,day);
        b.wallet = wallet;
        b.revision = revision;
        b.autoListings = autoListings;
        b.nextListingDay = nextListingDay;
        b.marketCursor = marketCursor;
        b.observations = observations;
        b.ledger.addAll(ledger);
        b.news.addAll(news);
        for (Company c : stocks.values()) b.stocks.put(c.spec.id,c.copy());
        return b;
    }

    public void migrate() {
        if (schema < 1 || schema > SCHEMA) throw new IllegalStateException("Unknown exchange schema " + schema);
        if (schema == 1) {
            pending = new ArrayList<>();
            for (Company c : stocks.values()) {
                c.closes = new long[90];
                c.count = c.cursor = 0;
                c.recordClose();
            }
            schema = 2;
        }
        if (schema == 2) {
            for (Company c : stocks.values()) {
                c.spec.briefingStake = 1;
                c.spec.boardStake = 25;
                c.spec.controlStake = 51;
                c.strategicShares = c.spec.locked;
            }
            observations = null; // Re-sample commodity deficits in economic levels.
            schema = 3;
        }
        // Old saves have null/zero discovery settings and no generated issuers.
        if (schema == 3) schema = 4;
        if (schema == 4) {
            Company ipg=stocks.get("ipg");
            if (ipg!=null && "cethlenn".equals(ipg.spec.market) && "mining".equals(ipg.spec.industry)
                    && "ore".equals(ipg.spec.commodity)) {
                ipg.spec=ipg.spec.copy();
                ipg.spec.commodity="organics";
                // Force a new live observation. A pending interval can share the old map.
                if (observations!=null) {
                    observations=new LinkedHashMap<>(observations);
                    observations.remove("ipg");
                }
            }
            schema=5;
        }
        if (schema == 5) {
            // A missed quarter boundary in older versions could mix quarters.
            // Check the boundary itself: missed months can hide an extra month's
            // revenue even when both the count and latest statement look valid.
            LocalDate today=LocalDate.ofEpochDay(day);
            int elapsed=(today.getMonthValue()-1)%3;
            long quarterStart=today.withDayOfMonth(1).minusMonths(elapsed).toEpochDay();
            for (Company c : stocks.values()) {
                boolean missedBoundary=c.opened<quarterStart && c.reportDay!=quarterStart;
                if (c.months>elapsed || (c.months>0 && (c.lastClose<=quarterStart || missedBoundary))) {
                    // Only the latest monthly statement is independently recoverable.
                    boolean current=c.lastClose>quarterStart;
                    c.months=current ? 1 : 0;
                    c.quarterSales=current ? c.revenue : 0;
                    c.quarterCost=current ? c.expenses : 0;
                    c.quarterPool=current ? c.distributed : 0;
                }
                if (c.reportMonths>3) {
                    c.reportMonths=0;
                    c.reportSales=c.reportCost=c.reportPool=0;
                }
            }
            schema=6;
        }
    }
    public static String date(long day) {
        LocalDate d = LocalDate.ofEpochDay(day);
        return d.getDayOfMonth() + "/" + d.getMonthValue() + "/" + d.getYear();
    }
    public void note(String message) { append(news, date(day) + "   " + message, 48); }
    public void entry(String message) { append(ledger, date(day) + "   " + message, 80); }
    private void append(ArrayList<String> list, String message, int limit) {
        list.add(0, message);
        if (list.size() > limit) list.remove(list.size()-1);
    }
}
