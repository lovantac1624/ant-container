package vn.antcontainer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RegionStopQueueTest {

    @Test
    public void ordersLifecycleAndRejectsDuplicateSubmitWhileStopping() throws Exception {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            RegionStopQueue queue = new RegionStopQueue(worker, Runnable::run);

            boolean first = queue.submit(1, () -> {
                events.add("before");
                assertTrue(queue.isStopping(1));
            }, () -> {
                events.add("stop");
                assertFalse(queue.submit(1, () -> {}, () -> {}, err -> {}));
            }, err -> {
                assertNull(err);
                events.add("finished");
                assertTrue(queue.isStopping(1));
            });

            assertTrue(first);
            queue.await(1, 5, TimeUnit.SECONDS);

            assertFalse(queue.isStopping(1));
            assertEquals(Arrays.asList("before", "stop", "finished"), events);
            assertTrue(queue.submit(1, () -> {}, () -> {}, err -> {}));
            queue.await(1, 5, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void propagatesStopFailureAndClearsPendingState() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            RegionStopQueue queue = new RegionStopQueue(worker, Runnable::run);
            AtomicReference<Throwable> seenError = new AtomicReference<>();

            queue.submit(2, () -> {}, () -> {
                throw new IllegalStateException("stop-boom");
            }, seenError::set);

            try {
                queue.await(2, 5, TimeUnit.SECONDS);
                fail("Expected ExecutionException");
            } catch (ExecutionException expected) {
                assertTrue(expected.getCause() instanceof IllegalStateException);
                assertEquals("stop-boom", expected.getCause().getMessage());
            }
            assertTrue(seenError.get() instanceof IllegalStateException);
            assertFalse(queue.isStopping(2));
        } finally {
            worker.shutdownNow();
        }
    }
}
