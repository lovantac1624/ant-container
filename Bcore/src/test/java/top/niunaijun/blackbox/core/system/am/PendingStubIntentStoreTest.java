package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PendingStubIntentStoreTest {

    @Test
    public void consumeIsSingleUseAndReturnsSavedStubWithinTtl() {
        AtomicLong clock = new AtomicLong(1_000L);
        PendingStubIntentStore<String> store = new PendingStubIntentStore<>(15_000L, clock::get);

        store.save(4, "shadow-game-vd");
        assertEquals(1, store.size());

        clock.set(16_000L);
        assertEquals("shadow-game-vd", store.consume(4));
        assertEquals(0, store.size());
        assertNull(store.consume(4));
    }

    @Test
    public void expiredStubIsRejectedAndPruned() {
        AtomicLong clock = new AtomicLong(10_000L);
        PendingStubIntentStore<String> store = new PendingStubIntentStore<>(15_000L, clock::get);

        store.save(4, "stale-game-vd");
        clock.set(25_001L);

        assertNull(store.consume(4));
        assertEquals(0, store.size());
    }

    @Test
    public void clearRemovesRecycledProcessSlotStub() {
        AtomicLong clock = new AtomicLong(5_000L);
        PendingStubIntentStore<String> store = new PendingStubIntentStore<>(15_000L, clock::get);

        store.save(4, "shadow-game");
        store.save(5, "shadow-other");
        store.clear(4);

        assertNull(store.consume(4));
        assertEquals("shadow-other", store.consume(5));
    }

    @Test
    public void savePrunesExpiredOtherSlotsAndIgnoresInvalidInputs() {
        AtomicLong clock = new AtomicLong(1_000L);
        PendingStubIntentStore<String> store = new PendingStubIntentStore<>(5_000L, clock::get);

        store.save(-1, "invalid-slot");
        store.save(1, null);
        assertEquals(0, store.size());

        store.save(2, "old-slot-2");
        clock.set(10_000L);
        store.save(3, "fresh-slot-3");

        assertEquals(1, store.size());
        assertNull(store.consume(2));
        assertEquals("fresh-slot-3", store.consume(3));
    }

    @Test
    public void backwardsClockJumpExpiresEntryConservatively() {
        AtomicLong clock = new AtomicLong(20_000L);
        PendingStubIntentStore<String> store = new PendingStubIntentStore<>(15_000L, clock::get);

        store.save(4, "shadow");
        clock.set(19_999L);

        assertNull(store.consume(4));
    }
}
