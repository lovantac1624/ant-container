package vn.antcontainer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Hàng đợi quản lý quá trình dừng bất đồng bộ an toàn cho từng vùng ảo (Region Stop Queue).
 * 
 * <p>Mục tiêu kỹ thuật:
 * <ul>
 *   <li>Tách biệt các cuộc gọi IPC Binder chặn luồng (blocking Binder calls) ra khỏi main thread.</li>
 *   <li>Ngăn chặn các lệnh dừng trùng lặp cùng lúc cho cùng một vùng (idempotent stop).</li>
 *   <li>Bảo đảm thứ tự thực thi: lệnh dừng hoàn tất và dọn dẹp xong thì mới cho phép khởi chạy lại.</li>
 * </ul>
 */
final class RegionStopQueue {
    interface Operation { void run() throws Exception; }
    private final Executor worker;
    private final Executor ui;
    private final ConcurrentHashMap<Integer, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();

    RegionStopQueue(Executor worker, Executor ui) { this.worker = worker; this.ui = ui; }
    boolean isStopping(int region) { return pending.containsKey(region); }
    void await(int region, long timeout, TimeUnit unit) throws Exception {
        CompletableFuture<Void> future = pending.get(region);
        if (future != null) future.get(timeout, unit);
    }
    // Runs action on the UI executor once the region's queued stop
    // settles (successfully or not); runs it immediately when no stop
    // is pending for the region.
    void whenStopped(int region, Runnable action) {
        CompletableFuture<Void> future = pending.get(region);
        if (future == null) {
            action.run();
            return;
        }
        future.whenCompleteAsync((ignored, error) -> action.run(), ui);
    }

    boolean submit(int region, Runnable before, Operation stop, Consumer<Throwable> finished) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (pending.putIfAbsent(region, future) != null) return false;
        try {
            before.run();
            worker.execute(() -> {
                Throwable error = null;
                try { stop.run(); } catch (Exception failure) { error = failure; }
                final Throwable result = error;
                ui.execute(() -> {
                    Throwable outcome = result;
                    try { finished.accept(result); } catch (RuntimeException failure) { outcome = failure; }
                    finally {
                        pending.remove(region, future);
                        if (outcome == null) future.complete(null);
                        else future.completeExceptionally(outcome);
                    }
                });
            });
        } catch (RuntimeException failure) {
            pending.remove(region, future);
            future.completeExceptionally(failure);
            throw failure;
        }
        return true;
    }
}
