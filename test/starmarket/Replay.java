package starmarket;

import java.util.concurrent.locks.LockSupport;
import starmarket.model.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;
import static starmarket.Tests.*;

/** Multi-year settlement with deterministic outages, rights issues and repeated saves. */
final class Replay {
    private static Book run(boolean background) throws Exception {
        Book book=Bench.roster(48);
        Worker worker=new Worker();
        int subscribed=0;
        try {
            for (Company c:book.stocks.values()) c.held=100;
            for (int day=0;day<1095;day++) {
                var inputs=signals(book);
                for (var e:inputs.entrySet()) {
                    int d=Math.floorMod(day+e.getKey().hashCode(),127);
                    e.getValue().disrupted=d<9;
                    e.getValue().deficit=d>90 ? 2 : 0;
                }
                Company apc=book.stocks.get("apc");
                if (apc.offer!=null && apc.offer.entitlement>0 && apc.offer.subscribed==0) {
                    subscribe(book,apc,apc.offer.entitlement,100000000);
                    subscribed++;
                }
                Interval step=new Interval(book.day+1,inputs);
                if (background) {
                    worker.submit(book.snapshot(),config.rules,step);
                    Worker.Output result;
                    long stop=System.nanoTime()+3_000_000_000L;
                    while ((result=worker.poll())==null) {
                        if (System.nanoTime()>stop) throw new AssertionError("Worker stalled");
                        LockSupport.parkNanos(100_000);
                    }
                    book=result.book();
                } else book=Worker.calculate(book.snapshot(),config.rules,step).book();
                if (day%100==99) {
                    var xml=serializer();
                    book=(Book)xml.fromXML(xml.toXML(book));
                    book.migrate();
                }
            }
            Company apc=book.stocks.get("apc");
            if (subscribed==0 || apc.dividends<=0 || apc.completed<1 || book.performance.count!=90)
                throw new AssertionError("Missing financing, payouts or portfolio history");
            return book;
        } finally { worker.close(); }
    }

    static void verify() throws Exception {
        var xml=serializer();
        Book control=run(false);
        if (!xml.toXML(control).equals(xml.toXML(run(true)))) throw new AssertionError("Three-year replay mismatch");
        long dividends=control.stocks.values().stream().mapToLong(c->c.dividends).sum();
        int projects=control.stocks.values().stream().mapToInt(c->c.completed).sum();
        System.out.println("Identical 1095-day replay after 10 reloads, "+projects+" projects, "+
                money(dividends)+" cr in dividends, "+money(control.wallet)+" cr after subscriptions");
    }
}
