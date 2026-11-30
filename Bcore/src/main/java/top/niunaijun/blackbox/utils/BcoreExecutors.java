package top.niunaijun.blackbox.utils;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Centralized named daemon thread/executor factory for Bcore background work.
 */
public final class BcoreExecutors {
    private static final ExecutorService sBackgroundExecutor =
            newNamedDaemonExecutor("bcore-bg", false);

    private BcoreExecutors() {
    }

    public static ThreadFactory namedDaemonFactory(String prefix, boolean singleThread) {
        AtomicInteger seq = new AtomicInteger(1);
        return runnable -> {
            String name = singleThread ? prefix : (prefix + "-" + seq.getAndIncrement());
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    public static ExecutorService newNamedDaemonExecutor(String prefix, boolean singleThread) {
        ThreadFactory factory = namedDaemonFactory(prefix, singleThread);
        return singleThread
                ? Executors.newSingleThreadExecutor(factory)
                : Executors.newCachedThreadPool(factory);
    }

    public static void runBackground(String taskName, Runnable task) {
        if (task == null) return;
        sBackgroundExecutor.execute(() -> {
            Thread current = Thread.currentThread();
            String prevName = current.getName();
            if (taskName != null && !taskName.isEmpty()) {
                current.setName(taskName);
            }
            try {
                task.run();
            } finally {
                current.setName(prevName);
            }
        });
    }
}
