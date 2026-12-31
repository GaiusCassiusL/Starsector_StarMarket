package starmarket;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.campaign.listeners.EconomyTickListener;
import com.fs.starfarer.api.util.MutableValue;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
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
    private boolean disposed, sync, failed;
    private int locals;
    private Sample refresh;
    static final int READS_PER_FRAME = 8;
    private static final class Sample {
        final long since;
        final ArrayDeque<Spec> remaining = new ArrayDeque<>();
        final Map<String,MarketAPI> markets = new HashMap<>();
        final LinkedHashMap<String,Signal> next = new LinkedHashMap<>();
        Sample(Book book, long since, Set<String> order) {
            this.since=since;
            for (String id:order) remaining.add(book.stocks.get(id).spec);
        }
        Sample(Book book, long since, Sample interrupted) {
            this.since=since;
            // Rotate only when an interval was sealed. A replacement tick on
            // the same date must re-read the same priority group first.
            if (since>interrupted.since) remaining.addAll(interrupted.remaining);
            for (String id : interrupted.next.keySet()) remaining.add(book.stocks.get(id).spec);
            if (since<=interrupted.since) remaining.addAll(interrupted.remaining);
        }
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
        locals=LocalListings.count(book);
        sync = !rules.background;
        observed = book.pending.isEmpty() ? book.day : book.pending.get(book.pending.size()-1).through;
        LinkedHashMap<String,Signal> saved = book.observations;
        Set<String> order=book.stocks.keySet();
        if (saved!=null) {
            // An interrupted pass rotated unread companies to the front. Append new listings last.
            order=new LinkedHashSet<>(saved.keySet());
            order.retainAll(book.stocks.keySet());
            order.addAll(book.stocks.keySet());
        }
        refresh=new Sample(book,observed,order);
        sample(Integer.MAX_VALUE);
        if (rules.diagnostics) Global.getLogger(getClass()).info("[StarMarket] Initial sample microseconds: " + maxSample/1000);
        maxSample = 0;
        if (saved != null) {
            // Use the fresh sample for order eligibility and Intel only. Even a missing
            // observation is a financial input, as it can determine a subscription refund.
            book.liveAtLoad=observations;
            book.observations=observations=new LinkedHashMap<>(book.liveAtLoad);
            for (var e : saved.entrySet()) {
                Signal current = book.liveAtLoad.get(e.getKey());
                Signal prior=e.getValue();
                if (current!=null && prior!=null) {
                    prior.factionName=current.factionName;
                    prior.commodityName=current.commodityName;
                    observations.put(e.getKey(),prior);
                }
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
    public static String marketName(MarketAPI market) {
        return Host.displayName(market.getId(),market::getName);
    }
    public Book book() { return book; }
    public int listingLimit() { return config.maxDynamicCompanies; }
    public int localCount() { return locals; }
    public boolean autoListings() {
        return book.autoListings==null ? config.dynamicCompanies : book.autoListings;
    }
    public boolean listingsDue() {
        return book.nextListingDay==0 || book.day>=book.nextListingDay;
    }
    public void setAutoListings(long revision, boolean enable) {
        require(!enable || listingLimit()>0,"Local listings are disabled in settings.");
        require(caughtUp() && revision==book.revision,"Exchange changed. Refresh and review.");
        Book draft=book.snapshot();
        draft.autoListings=enable;
        if (enable) LocalListings.discover(draft,listingLimit(),host);
        draft.revision++;
        publish(draft);
    }
    private boolean canDiscover() {
        return autoListings() && locals<listingLimit();
    }
    private void discoverIfDue() {
        if (!canDiscover() || !listingsDue()) return;
        Book draft=book.snapshot();
        draft.pending.addAll(book.pending);
        try {
            LocalListings.discover(draft,listingLimit(),host);
        } catch (RuntimeException ex) {
            // A broken economy must neither block settlement nor retry every frame.
            host.warnDiscovery(ex);
            draft.nextListingDay=book.day+LocalListings.INTERVAL;
        }
        draft.revision++;
        publish(draft);
    }
    private boolean caughtUp() { return !failed && !saving && !disposed && book.pending.isEmpty() && book.day == host.day(); }
    public boolean ready() { return refresh==null && caughtUp(); }
    public String status() {
        if (failed) return "Exchange halted. See starsector.log.";
        if (refresh!=null) return "Updating listings. Refresh shortly.";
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
        long now=host.day();
        // Live MarketAPI objects already describe the new tick. Seal the old
        // interval before touching them again. Absent entries are unobserved,
        // never assumed to have operated at a later tick's production level.
        if (refresh==null) {
            queueThrough(now,observations);
            // A second callback may replace even a completed pass on this date.
            refresh=new Sample(book,now,observations.keySet());
        } else {
            if (now>refresh.since) queueThrough(now,refresh.next);
            else if (now==refresh.since && refresh.next.isEmpty()) return;
            refresh=new Sample(book,now,refresh);
        }
    }
    void beforeSave() {
        saving = true;
        if (refresh!=null) sample(Integer.MAX_VALUE);
        queueThrough(host.day(),observations);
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
        void notifyAlert(String message) {
            Global.getSector().getCampaignUI().addMessage("Price alert: "+message);
        }
        // Optional display text must never make a valid economic input unavailable.
        static String displayName(String id,Supplier<String> lookup) {
            try {
                String name=lookup.get();
                if (name!=null && !name.isBlank()) return name;
            } catch (RuntimeException | LinkageError unavailable) {
                // A mod's display name may be unavailable even when its data is valid.
            }
            return id.replace('_',' ');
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
            if (m == null || !m.isInEconomy() || m.isHidden()) {
                s.missing = true;
                return s;
            }
            FactionAPI faction=sector.getFaction(d.faction);
            CommoditySpecAPI commodity=Global.getSettings().getCommoditySpec(d.commodity);
            if (faction==null || commodity==null) {
                s.missing = true;
                return s;
            }
            s.location=displayName(d.market,m::getName);
            s.factionName=displayName(d.faction,faction::getDisplayName);
            s.commodityName=displayName(d.commodity,commodity::getName);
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
        if (s.missing && book.stocks.containsKey(spec.id) && warned.add(spec.id))
            Global.getLogger(getClass()).warn("StarMarket suspended " + spec.id);
        return s;
    }

    // Only a completed pass can replace the live map. Intervals retain their own immutable inputs.
    private void sample(int limit) {
        long start = System.nanoTime();
        int reads=0;
        while (!refresh.remaining.isEmpty()) {
            Spec spec=refresh.remaining.removeFirst();
            refresh.next.put(spec.id,read(spec,refresh.markets));
            if (limit!=Integer.MAX_VALUE && (++reads>=limit || System.nanoTime()-start>=250_000)) break;
        }
        if (refresh.remaining.isEmpty()) {
            observations=refresh.next;
            book.observations=observations;
            book.liveAtLoad=null;
            refresh=null;
            if (book.pending.isEmpty()) applySuspensions(book);
        }
        maxSample = Math.max(maxSample,System.nanoTime()-start);
    }
    private static void applySuspensions(Book draft) {
        for (Company c : draft.stocks.values()) {
            Signal live=draft.currentSignal(c.spec.id);
            if (live==null) continue;
            if (live.missing) c.awaitingClose=true;
            c.suspension=live.missing ? "Missing market, commodity or definition" : "";
        }
    }
    private void queueThrough(long through, LinkedHashMap<String,Signal> inputs) {
        if (through<=observed) return;
        // Never extend the interval currently being processed by the worker.
        int n = book.pending.size();
        if (n>1 && book.pending.get(n-1).inputs==inputs)
            book.pending.set(n-1,new Interval(through,inputs));
        else book.pending.add(new Interval(through,inputs));
        observed=through;
        maxQueue=Math.max(maxQueue,book.pending.size());
    }
    private void observe() {
        long key = host.dayKey();
        if (key==lastKey && refresh==null) return;
        lastKey=key;
        if (refresh!=null) {
            // Reserve room for initial observations if this frame can admit new listings.
            boolean review=canDiscover() && (book.nextListingDay==0 || host.day()>=book.nextListingDay);
            sample(READS_PER_FRAME-(review ? LocalListings.BATCH : 0));
            if (refresh!=null) return;
        }
        queueThrough(host.day(),observations);
    }
    public void advance(float amount) {
        if (disposed || failed || saving || !host.inCampaign()) return;
        try {
            boolean paused=host.paused();
            // Intel pauses the campaign. Finish outstanding reads there so that
            // trading can reopen without advancing the simulation.
            if (!paused || refresh!=null) observe();
            if (worker.busy()) {
                try {
                    Worker.Output output = worker.poll();
                    if (output == null) return;
                    accept(output);
                } catch (Exception error) { fallback(error); }
            }
            if (paused) return;
            // Check immediately at settlement, even with more closes queued.
            // Never run discovery while a worker owns a pre-admission draft.
            discoverIfDue();
            if (book.pending.isEmpty()) return;
            Interval input = book.pending.get(0);
            if (canDiscover() && input.through>book.nextListingDay)
                input=new Interval(book.nextListingDay,input.inputs);
            if (sync) {
                accept(Worker.calculate(book.snapshot(),rules,input));
                discoverIfDue();
            }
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
    // Settlement is already committed. UI failures must not trigger a financial retry.
    private void notifyPlayer(String type,Runnable send) {
        try { send.run(); }
        catch (RuntimeException | LinkageError error) {
            if (warned.add("notification:"+type))
                Global.getLogger(getClass()).warn("StarMarket could not display "+type+" notification",error);
        }
    }
    private void accept(Worker.Output result) {
        long start = System.nanoTime();
        if (disposed || result.sourceRevision() != book.revision) return;
        Book next = result.book();
        if (next.day <= book.day || next.day > book.pending.get(0).through) throw new IllegalStateException("Invalid batch");
        next.pending.addAll(book.pending);
        if (next.day == next.pending.get(0).through) next.pending.remove(0);
        long payout = next.wallet-book.wallet;
        long fired = next.alertCount-book.alertCount;
        publish(next);
        if (fired>0) notifyPlayer("alert",()->host.notifyAlert(
                fired==1 ? next.alerts.get(0) : fired+" alerts. See the exchange watchlist."));
        if (payout>0 && rules.notify) notifyPlayer("payment",()->host.notifyPayment(payout));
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
        // A market can disappear after the preview, even before its next tick.
        // Recheck only the issuers touched by a player command on the game thread.
        for (Company before : book.stocks.values()) {
            Company after=draft.stocks.get(before.spec.id);
            boolean changed=before.held!=after.held || before.motion!=after.motion ||
                    before.escrow()!=after.escrow() || (before.offer==null && after.offer!=null);
            if (changed && read(before.spec,new HashMap<>()).missing) {
                requestSample();
                throw new IllegalArgumentException("Listing unavailable. Refresh and review.");
            }
        }
        publish(draft);
    }
    private void publish(Book draft) {
        draft.observations = observations;
        draft.liveAtLoad = book.liveAtLoad;
        if (draft.stocks.size()>book.stocks.size()) {
            draft.observations=new LinkedHashMap<>(observations);
            Map<String,MarketAPI> markets=new HashMap<>();
            for (Company c : draft.stocks.values()) {
                if (observations.containsKey(c.spec.id)) continue;
                Signal initial=read(c.spec,markets);
                // A new charter has no previous position to recheck in command().
                // Validate its first observation before any credits or state are committed.
                if (c.spec.founder)
                    require(!initial.missing && !initial.lost,"Colony unavailable. No charter funds were spent.");
                draft.observations.put(c.spec.id,initial);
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
                locals=LocalListings.count(draft);
            }
            book = draft;
        } catch (RuntimeException ex) {
            credits.set(before);
            throw ex;
        }
    }
}
