package vn.antcontainer;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class RegionStopQueueTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        RegionStopQueue queue = new RegionStopQueue(worker, ui::add);
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicBoolean finished = new AtomicBoolean(), before = new AtomicBoolean();
        try {
            Thread uiThread = Thread.currentThread();
            check(queue.submit(6, () -> before.set(true), () -> {
                check(Thread.currentThread() != uiThread); started.countDown(); release.await();
            }, error -> { check(error == null); check(Thread.currentThread() == uiThread); finished.set(true); }));
            check(before.get() && started.await(2, TimeUnit.SECONDS));
            check(queue.isStopping(6) && !queue.isStopping(5) && !finished.get());
            check(!queue.submit(6, () -> {}, () -> { throw new AssertionError(); }, error -> {}));
            boolean timeout = false;
            try { queue.await(6, 20, TimeUnit.MILLISECONDS); } catch (TimeoutException expected) { timeout = true; }
            check(timeout);
            release.countDown();
            Runnable callback = ui.poll(2, TimeUnit.SECONDS); check(callback != null);
            check(queue.isStopping(6) && !finished.get());
            callback.run(); queue.await(6, 1, TimeUnit.SECONDS);
            check(!queue.isStopping(6) && finished.get());
            AtomicBoolean failed = new AtomicBoolean();
            queue.submit(5, () -> {}, () -> { throw new IllegalStateException("test"); }, error -> failed.set(error instanceof IllegalStateException));
            callback = ui.poll(2, TimeUnit.SECONDS); check(callback != null); callback.run();
            check(failed.get() && !queue.isStopping(5));
            queue.submit(5, () -> {}, () -> {}, error -> { throw new IllegalArgumentException(); });
            callback = ui.poll(2, TimeUnit.SECONDS); check(callback != null); callback.run();
            check(!queue.isStopping(5));
            System.out.println("PASS: nonblocking UI, duplicate stops, bounded reopen wait, UI completion ordering and error cleanup");
        } finally { release.countDown(); worker.shutdownNow(); }
    }
}
