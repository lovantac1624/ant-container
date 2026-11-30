package top.niunaijun.blackbox.core.system;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import top.niunaijun.blackbox.utils.BcoreExecutors;

/** Bounded workers, no backlog. A timed-out Binder call retains its slot until it really returns. */
public final class ProcessInitExecutor implements AutoCloseable {
    private final ThreadPoolExecutor workers;
    public ProcessInitExecutor(int maximum) {
        workers = new ThreadPoolExecutor(0, maximum, 30, TimeUnit.SECONDS, new SynchronousQueue<>(),
                BcoreExecutors.namedDaemonFactory("process-init", false), new ThreadPoolExecutor.AbortPolicy());
    }
    public <T> T call(Callable<T> task,long timeoutMs,Runnable releaseSlot) throws Exception {
        AtomicInteger ends=new AtomicInteger(2);
        Runnable finished=()->{if(ends.decrementAndGet()==0)releaseSlot.run();};
        FutureTask<T> future=new FutureTask<>(()->{try{return task.call();}finally{finished.run();}});
        try {
            try { workers.execute(future); } catch(RejectedExecutionException full) { finished.run();throw full; }
            // Do not cancel: Binder need not honor interruption. The worker's
            // finally, not Future.cancel(), determines when reuse becomes safe.
            return future.get(timeoutMs,TimeUnit.MILLISECONDS);
        } finally { finished.run(); }
    }
    @Override public void close() { workers.shutdownNow(); }
}
