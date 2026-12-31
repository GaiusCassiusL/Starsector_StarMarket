package starmarket;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.util.MutableValue;
import starmarket.model.Book;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

/** Time the actual campaign hook against a fixed synthetic economy, excluding waits and rendering. */
final class CampaignBench extends Campaign.Host {
    private final MutableValue credits = new MutableValue(250000);
    private long today = LocalDate.of(206,1,1).toEpochDay();
    private Book saved;
    private Campaign campaign;

    @Override long day() { return today; }
    @Override long dayKey() { return today; }
    @Override boolean inCampaign() { return true; }
    @Override boolean paused() { return false; }
    @Override MutableValue balance() { return credits; }
    @Override void save(Book b) { saved=b; }
    @Override void notifyPayment(long amount) {}
    @Override Book.Signal read(Book.Spec spec, Map<String,MarketAPI> markets) {
        Book.Signal s = new Book.Signal();
        s.location = spec.market;
        s.size = s.supply = spec.size;
        s.disrupted = today%63==0 && "ccs".equals(spec.id);
        return s;
    }

    private long frame() {
        long t = System.nanoTime();
        campaign.advance(.016f);
        return System.nanoTime()-t;
    }
    private static String timings(long[] ns) {
        Arrays.sort(ns);
        return String.format(Locale.US,"%.3f/%.3f/%.3f",ns[ns.length/2]/1000d,
                ns[(int)(ns.length*.95)]/1000d,ns[(int)(ns.length*.99)]/1000d);
    }
    private String run(boolean background,int size) throws Exception {
        Config cfg = Tests.load();
        cfg.rules.background = background;
        saved = Bench.roster(size);
        for (Book.Company c : saved.stocks.values()) c.held=100;
        campaign = new Campaign(cfg,saved,this);
        try {
            int n=90;
            long[] idle = new long[n*120], active = new long[n];
            for (int trial=-1;trial<3;trial++) {
                for (int i=0;i<n;i++) {
                    today++;
                    long start=System.nanoTime();
                    if (i%10==0) campaign.reportEconomyTick(i/10);
                    campaign.advance(.016f);
                    long worst=System.nanoTime()-start;
                    while (!campaign.ready()) {
                        if (System.nanoTime()-start>2_000_000_000L) throw new AssertionError("Timeout");
                        // Let the executor run between frames. The wait is outside the timer.
                        LockSupport.parkNanos(500000);
                        worst=Math.max(worst,frame());
                    }
                    // Include all of a sliced market refresh, even if it finishes after publication.
                    for (int j=0;j<12;j++) worst=Math.max(worst,frame());
                    active[i]=worst;
                    for (int j=0;j<120;j++) idle[120*i+j]=frame();
                }
                if (trial>=0) System.out.printf(Locale.US,
                    "Campaign %s %d stocks trial %d, microseconds p50/p95/p99: idle %s, busiest hook per day %s%n",
                    background?"worker":"sync",size,trial+1,timings(idle),timings(active));
            }
            return credits.get()+" "+Tests.serializer().toXML(saved);
        } finally { campaign.dispose(); }
    }

    static void measure() throws Exception {
        for (int size : new int[]{8,32,48,64}) {
            String reference = new CampaignBench().run(false,size);
            String async = new CampaignBench().run(true,size);
            if (!reference.equals(async)) throw new AssertionError("Benchmark state mismatch "+size);
        }
        System.out.println("Same final credits and serialized book across both benchmark modes");
    }
}
