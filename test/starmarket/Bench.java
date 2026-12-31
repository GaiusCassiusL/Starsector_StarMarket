package starmarket;

import java.util.*;
import java.time.LocalDate;
import starmarket.model.*;
import static starmarket.model.Book.*;

/** Time private draft creation and daily math separately. Excludes campaign API and rendering. */
public class Bench {
    public static void main(String[] args) throws Exception {
        Tests.config=Tests.load();
        for (int n : new int[]{8,32,48,64,150,500}) run(n);
        admissions();
        CampaignBench.measure();
        Replay.verify();
    }
    static Book roster(int n) {
        Book b=Tests.start();
        if (n<b.stocks.size()) {
            for (String k : b.stocks.keySet().stream().skip(n).toList()) b.stocks.remove(k);
        }
        if (n>b.stocks.size()) {
            LocalListingsTest host=new LocalListingsTest();
            host.populate(500);
            while (b.stocks.size()<Math.min(64,n)) {
                b.nextListingDay=b.day;
                if (LocalListings.discover(b,n-32,host)==0) throw new AssertionError("Empty batch");
            }
            b.autoListings=true;
        }
        return b;
    }
    private static void admissions() {
        LocalListingsTest host=new LocalListingsTest();
        host.populate(500);
        Book base=Tests.start();
        long[] sample=new long[1000];
        for (int i=-250;i<sample.length;i++) {
            Book draft=base.snapshot();
            draft.seed=i;
            long t=System.nanoTime();
            int n=LocalListings.discover(draft,16,host);
            long elapsed=System.nanoTime()-t;
            if (n!=4) throw new AssertionError("Admission count");
            if (i>=0) sample[i]=elapsed;
        }
        System.out.printf(Locale.US,"Discovery from 500 synthetic markets, four new companies p95 %.1f us%n",
            p95(sample,sample.length));
    }
    private static void run(int n) {
        Book b=roster(n);
        var source=new ArrayList<>(b.stocks.values());
        while(b.stocks.size()<n) {
            Spec s=new Spec(), old=source.get(b.stocks.size()%source.size()).spec;
            s.id="synthetic"+b.stocks.size();
            s.ticker="X"+b.stocks.size();
            s.price=old.price; s.revenue=old.revenue; s.expenses=old.expenses; s.size=old.size;
            s.shares=old.shares; s.industry=old.industry; s.commodity=old.commodity; s.payout=old.payout;
            b.stocks.put(s.id,new Company(s,b.day));
        }
        var signals=Tests.signals(b);
        int days=1095;
        long[] capture=new long[days],daily=new long[days],monthly=new long[days];
        int d=0,m=0;
        for(int i=-365;i<days;i++) {
            long begin=System.nanoTime();
            Book draft=b.snapshot();
            long middle=System.nanoTime();
            Simulation.advance(draft,Tests.config.rules,signals,b.day+1);
            long end=System.nanoTime();
            b=draft;
            if (i<0) continue;
            capture[i]=middle-begin;
            if (LocalDate.ofEpochDay(b.day).getDayOfMonth()==1) monthly[m++]=end-middle;
            else daily[d++]=end-middle;
        }
        System.out.printf(Locale.US,"%3d listings: p95 microseconds: copy %.1f, day %.1f, month end %.1f%n",
            n,p95(capture,days),p95(daily,d),p95(monthly,m));
    }
    static double p95(long[] data,int n) {
        Arrays.sort(data,0,n);
        return data[(int)(n*.95)]/1000d;
    }
}
