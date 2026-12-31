package starmarket.model;

import java.util.concurrent.*;
import static starmarket.model.Book.*;

/** One outstanding job per campaign. An idle executor releases its daemon thread. */
public final class Worker {
    private ThreadPoolExecutor pool;
    private Future<Output> task;
    public record Output(long sourceRevision, Book book, long nanos) {}
    public static Output calculate(Book draft, Rules rules, Interval window) {
        long start = System.nanoTime();
        long source = draft.revision;
        Simulation.advance(draft,rules,window.inputs,Math.min(window.through,draft.day+Simulation.BATCH));
        return new Output(source,draft,System.nanoTime()-start);
    }
    public void submit(Book draft, Rules rules, Interval window) {
        if (task != null) throw new IllegalStateException("A job is already running");
        if (pool == null) {
            pool = new ThreadPoolExecutor(0,1,20,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1),
                runnable -> {
                    Thread thread = new Thread(runnable,"StarMarket-finance");
                    thread.setDaemon(true);
                    return thread;
                });
        }
        task = pool.submit(() -> calculate(draft,rules,window));
    }
    public boolean busy() { return task != null; }
    public Output poll() throws Exception {
        if (task == null || !task.isDone()) return null;
        try { return task.get(); }
        finally { task = null; }
    }
    public void close() {
        if (task != null) task.cancel(true);
        if (pool != null) pool.shutdownNow();
        pool = null;
        task = null;
    }
}
