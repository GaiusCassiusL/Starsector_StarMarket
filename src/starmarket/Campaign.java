package starmarket;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.campaign.listeners.EconomyTickListener;
import com.fs.starfarer.api.util.MutableValue;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import starmarket.model.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

/** The only bridge between the simulation clock, live markets and the fleet's credits. */
public final class Campaign implements EveryFrameScript, EconomyTickListener {
    private final Host host;
    private final Config config;
    public final Rules rules;
    private Book book;
    private LinkedHashMap<String,Signal> observations;
    private final Worker worker = new Worker();
    private boolean dirty, disposed, sync, failed;
    private long dirtySince;
    private boolean checkListings = true;
    private Sample refresh;
    static final int READS_PER_FRAME = 8;
    private static final class Sample {
        final ArrayDeque<Spec> remaining = new ArrayDeque<>();
        final Map<String,MarketAPI> markets = new HashMap<>();
        final LinkedHashMap<String,Signal> next = new LinkedHashMap<>();
    }
    boolean saving;
    private long observed, lastKey, maxSample, maxApply, maxCompute;
    private int batches, maxQueue;
    private final Set<String> warned = new HashSet<>();

    Campaign(Config config, Book book) {
        this(config,book,new Host());
    }
    Campaign(Config config, Book book, Host host) {
        this.host = host;
        this.config = config;
        this.rules = config.rules;
        this.book = book;
        sync = !rules.background;
        observed = book.pending.isEmpty() ? book.day : book.pending.get(book.pending.size()-1).through;
        LinkedHashMap<String,Signal> saved = book.observations;
        sample(true);
        if (rules.diagnostics) Global.getLogger(getClass()).info("[StarMarket] Initial sample microseconds: " + maxSample/1000);
        maxSample = 0;
        if (saved != null) {
            for (var e : saved.entrySet()) {
                Signal current = observations.get(e.getKey());
                if (current != null && !current.missing && !e.getValue().missing)
                    observations.put(e.getKey(),e.getValue());
            }
        }
    }
    public static Campaign current() {
        for (EveryFrameScript s : Global.getSector().getTransientScripts())
            if (s instanceof Campaign c && !c.disposed) return c;
        return null;
    }
    public static long today() {
        CampaignClockAPI clock = Global.getSector().getClock();
        return LocalDate.of(clock.getCycle(),clock.getMonth(),clock.getDay()).toEpochDay();
    }
    public Book book() { return book; }
    public int listingLimit() { return config.maxDynamicCompanies; }
    public int localCount() { return LocalListings.count(book); }
    public boolean autoListings() {
        return book.autoListings==null ? config.dynamicCompanies : book.autoListings;
    }
    public boolean listingsDue() {
        return book.nextListingDay==0 || book.day>=book.nextListingDay;
    }
    public void setAutoListings(long revision, boolean enable) {
        require(!enable || listingLimit()>0,"Local listings are disabled in settings.");
        command(revision,draft -> {
            draft.autoListings=enable;
            if (enable) LocalListings.discover(draft,listingLimit(),host);
            draft.revision++;
        });
        checkListings=false;
    }
    private void discoverIfDue() {
        checkListings=false;
        if (!autoListings() || !listingsDue() || localCount()>=listingLimit()) return;
        try {
            command(book.revision,draft -> {
                LocalListings.discover(draft,listingLimit(),host);
                draft.revision++;
            });
        } catch (RuntimeException ex) {
            // Discovery is optional. A broken third-party economy must not halt settlement.
            host.warnDiscovery(ex);
        }
    }
    public boolean ready() { return !failed && !saving && !disposed && book.pending.isEmpty() && book.day == host.day(); }
    public String status() {
        if (failed) return "Exchange halted. See starsector.log.";
        return ready() ? "Open" : "Settling. Refresh after advancing time.";
    }
    private MutableValue balance() { return host.balance(); }
    public long fleet() { return Math.round((double) balance().get()*100); }
    public Payment preview(long transfer) { return settle(Math.addExact(book.wallet,transfer),balance().get()); }
    public boolean runWhilePaused() { return true; }
    public boolean isDone() { return disposed; }
    public void reportEconomyTick(int iterIndex) { requestSample(); }
    public void reportEconomyMonthEnd() { requestSample(); }
    private void requestSample() {
        if (!dirty) dirtySince=host.day();
        dirty=true;
    }
    void beforeSave() {
        saving = true;
        // Drain both an in-progress pass and any newer, unsampled notification.
        // The save contains only complete observations and immutable dated intervals.
        if (refresh!=null || dirty) collect(host.day(),true);
    }

    public void dispose() { disposed = true; worker.close(); }

    static class Host {
        private boolean warnedDiscovery;
        List<MarketAPI> markets() { return Global.getSector().getEconomy().getMarketsCopy(); }
        void warnDiscovery(RuntimeException error) {
            if (!warnedDiscovery) Global.getLogger(getClass()).warn("[StarMarket] Local listing unavailable",error);
            warnedDiscovery=true;
        }
        long day() { return today(); }
        long dayKey() {
            CampaignClockAPI clock = Global.getSector().getClock();
            return clock.getCycle()*10000L + clock.getMonth()*100 + clock.getDay();
        }
        boolean inCampaign() { return Global.getCurrentState() == GameState.CAMPAIGN; }
        boolean paused() { return Global.getSector().isPaused(); }
        MutableValue balance() { return Global.getSector().getPlayerFleet().getCargo().getCredits(); }
        void save(Book data) { Global.getSector().getPersistentData().put(StarMarketPlugin.KEY,data); }
        void notifyPayment(long payout) {
            Global.getSector().getCampaignUI().addMessage("Sector Exchange: " + money(payout) + " cr in dividends or refunds.");
        }
        private static Industry industry(MarketAPI m,String id) {
            Industry i = m.getIndustry(id);
            if (i == null && id.equals("spaceport")) i = m.getIndustry("megaport");
            if (i == null && id.equals("orbitalworks")) i = m.getIndustry("heavyindustry");
            return i;
        }
        static boolean hasOutput(Spec d,Industry i) {
            // Ports and brokers depend on goods passing through the market.
            if (!d.generated && switch (d.industry) {
                case "spaceport","megaport","commerce" -> true;
                default -> false;
            }) return true;
            for (MutableCommodityQuantity product : i.getAllSupply()) {
                if (d.commodity.equals(product.getCommodityId()) && product.getQuantity().getModifiedInt()>0)
                    return true;
            }
            return false;
        }
        Signal read(Spec d, Map<String,MarketAPI> markets) {
            SectorAPI sector = Global.getSector();
            Signal s = new Signal();
            MarketAPI m = markets.computeIfAbsent(d.market, id -> sector.getEconomy().getMarket(id));
            if (m == null || !m.isInEconomy() || m.isHidden()
                || sector.getFaction(d.faction)==null || Global.getSettings().getCommoditySpec(d.commodity)==null) {
                s.missing = true;
                return s;
            }
            s.location = m.getName();
            s.size = m.getSize();
            s.stability = m.getStabilityValue();
            s.access = m.getAccessibilityMod().computeEffective(0);
            if (!Double.isFinite(s.stability) || !Double.isFinite(s.access)) throw new IllegalArgumentException("Bad market data");
            s.lost = d.founder ? !m.isPlayerOwned() : !d.faction.equals(m.getFactionId());
            Industry i = industry(m,d.industry);
            s.disrupted = i == null || i.isDisrupted() || !i.isFunctional() || !hasOutput(d,i);
            CommodityOnMarketAPI data = m.getCommodityData(d.commodity);
            if (data == null) { s.missing = true; return s; }
            s.supply = data.getAvailable();
            // Deficit quantity measures cargo units eligible for a premium, not economic levels.
            s.deficit = Math.max(0, data.getMaxDemand() - s.supply);
            if (d.rival != null && !d.rival.isEmpty()) {
                MarketAPI rival = markets.computeIfAbsent(d.rival,id -> sector.getEconomy().getMarket(id));
                if (rival != null && !rival.isHidden()) {
                    Industry other = industry(rival,d.industry);
                    s.rivalDown = other == null || other.isDisrupted();
                }
            }
            s.war = "hegemony".equals(d.faction) ? m.getFaction().isHostileTo("persean")
                    : m.getFaction().isHostileTo("hegemony");
            return s;
        }
    }
    private Signal read(Spec spec, Map<String,MarketAPI> markets) {
        Signal s;
        try {
            s = host.read(spec,markets);
            if (!spec.founder && !spec.generated && !config.definitions.containsKey(spec.id)) s.missing=true;
        } catch (RuntimeException ex) {
            s = new Signal();
            s.missing = true;
            if (warned.add("read:"+spec.id)) Global.getLogger(getClass()).warn("StarMarket " + spec.id,ex);
        }
        if (s.missing && warned.add(spec.id)) Global.getLogger(getClass()).warn("StarMarket suspended " + spec.id);
        return s;
    }

    // Publish only complete maps. Pending closes continue to own the previous immutable observations.
    private void sample(boolean finish) {
        long start = System.nanoTime();
        if (refresh==null) {
            refresh=new Sample();
            for (Company c : book.stocks.values()) refresh.remaining.add(c.spec);
            dirty=false;
        }
        int reads=0;
        while (!refresh.remaining.isEmpty()) {
            Spec spec=refresh.remaining.removeFirst();
            refresh.next.put(spec.id,read(spec,refresh.markets));
            if (!finish && (++reads>=READS_PER_FRAME || System.nanoTime()-start>=250_000)) break;
        }
        if (refresh.remaining.isEmpty()) {
            observations=refresh.next;
            book.observations=observations;
            refresh=null;
            if (book.pending.isEmpty()) applySuspensions(book);
        }
        maxSample = Math.max(maxSample,System.nanoTime()-start);
    }
    private static void applySuspensions(Book draft) {
        for (Company c : draft.stocks.values()) {
            Signal live=draft.observations.get(c.spec.id);
            if (live!=null) c.suspension=live.missing ? "Missing market, commodity or definition" : "";
        }
    }
    private void queueThrough(long through) {
        if (through<=observed) return;
        checkListings=true;
        // Never extend the interval currently being processed by the worker.
        int n = book.pending.size();
        if (n>1 && book.pending.get(n-1).inputs==observations)
            book.pending.set(n-1,new Interval(through,observations));
        else book.pending.add(new Interval(through,observations));
        observed=through;
        maxQueue=Math.max(maxQueue,book.pending.size());
    }
    private void collect(long now, boolean finish) {
        // Days before a notification use the old map. Defer later closes until
        // every company has been sampled, even when the date changes mid-pass.
        if (refresh==null && dirty) queueThrough(Math.min(now,dirtySince));
        do {
            if (refresh!=null || dirty) sample(finish);
            if (refresh!=null) return;
            queueThrough(dirty ? Math.min(now,dirtySince) : now);
        } while (finish && dirty);
    }
    private void observe() {
        long key = host.dayKey();
        if (key==lastKey && !dirty && refresh==null) return;
        lastKey=key;
        collect(host.day(),false);
    }
    public void advance(float amount) {
        if (disposed || failed || saving || !host.inCampaign()) return;
        try {
            if (!host.paused()) {
                boolean sampling=dirty || refresh!=null;
                observe();
                if (!sampling && checkListings && book.pending.isEmpty()) discoverIfDue();
            }
            if (book.pending.isEmpty()) return;
            if (worker.busy()) {
                try {
                    Worker.Output output = worker.poll();
                    if (output == null) return;
                    accept(output);
                } catch (Exception error) { fallback(error); }
            }
            if (book.pending.isEmpty() || host.paused()) return;
            Interval input = book.pending.get(0);
            if (sync) accept(Worker.calculate(book.snapshot(),rules,input));
            else {
                try { worker.submit(book.snapshot(),rules,input); }
                catch (RuntimeException | LinkageError error) { fallback(error); }
            }
        } catch (RuntimeException error) {
            failed = true;
            Global.getLogger(getClass()).error("StarMarket halted at " + date(book.day),error);
        }
    }
    private void fallback(Throwable error) {
        sync = true;
        worker.close();
        Global.getLogger(getClass()).warn("StarMarket retrying on campaign thread from " + date(book.day),error);
    }
    private void accept(Worker.Output result) {
        long start = System.nanoTime();
        if (disposed || result.sourceRevision() != book.revision) return;
        Book next = result.book();
        if (next.day <= book.day || next.day > book.pending.get(0).through) throw new IllegalStateException("Invalid batch");
        next.pending.addAll(book.pending);
        if (next.day == next.pending.get(0).through) next.pending.remove(0);
        long payout = next.wallet-book.wallet;
        publish(next);
        if (payout > 0 && rules.notify) host.notifyPayment(payout);
        maxApply = Math.max(maxApply,System.nanoTime()-start);
        maxCompute = Math.max(maxCompute,result.nanos());
        if (++batches % 30 == 0 && rules.diagnostics) {
            Global.getLogger(getClass()).info("[StarMarket] " + date(book.day) + " sync=" + sync +
                " worst microseconds sample/apply/model: " + maxSample/1000 + "/" + maxApply/1000 +
                "/" + maxCompute/1000 + " peak queue: " + maxQueue);
            maxSample = maxApply = maxCompute = maxQueue = 0;
        }
    }

    /** Trade previews are revision-bound. All mutations happen on the unpublished draft. */
    public void command(long revision, Consumer<Book> action) {
        require(ready() && book.revision == revision,"Exchange changed. Refresh and review.");
        Book draft = book.snapshot();
        action.accept(draft);
        if (draft.revision <= revision) throw new IllegalStateException("Action made no change");
        publish(draft);
    }
    private void publish(Book draft) {
        draft.observations = observations;
        if (draft.stocks.size()>book.stocks.size()) {
            draft.observations=new LinkedHashMap<>(observations);
            Map<String,MarketAPI> markets=new HashMap<>();
            for (Company c : draft.stocks.values()) {
                if (!observations.containsKey(c.spec.id))
                    draft.observations.put(c.spec.id,read(c.spec,markets));
            }
        }
        if (draft.pending.isEmpty()) applySuspensions(draft);
        MutableValue credits = balance();
        float before = credits.get();
        Payment payment = settle(draft.wallet,before);
        draft.wallet = payment.remainder();
        try {
            if (before != payment.balance()) credits.set(payment.balance());
            if (credits.get() != payment.balance()) throw new IllegalStateException("Credit change rejected");
            host.save(draft);
            if (draft.observations!=observations) {
                if (refresh!=null) for (Company c : draft.stocks.values())
                    if (!observations.containsKey(c.spec.id)) refresh.remaining.add(c.spec);
                observations=draft.observations;
            }
            book = draft;
        } catch (RuntimeException ex) {
            credits.set(before);
            throw ex;
        }
    }
}
