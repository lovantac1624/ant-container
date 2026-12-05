package vn.antcontainer.virtualdisplay;

import java.util.function.LongSupplier;

/**
 * Verify-and-relaunch state machine for VirtualDisplay game launches.
 *
 * <p>A VD launch is a fire-and-forget chain: the controller's {@code launchApk}
 * call returns success as soon as the engine has routed the launch, but the
 * guest activity is only started later, when the host main process acts on the
 * engine's {@code START_VIRTUAL_DISPLAY_ACTIVITY} broadcast (ADB trampoline or
 * direct same-UID start). If that handoff is lost — the broadcast is dropped
 * or never acted on — nothing in the chain notices: the launch was already
 * reported successful, the guest process never appears, and the region stays
 * black until a human reads a log (field case 2026-12-05, region 29: launch
 * "succeeded" at 08:00:53, the touch bridge was refused for hours and every
 * Web Control session streamed 0 frames).
 *
 * <p>This tracker closes the loop. After each initial launch the controller
 * arms a verification due {@link #VERIFY_DELAY_MS} later. The guest counts as
 * up once its touch bridge connects (the bridge server is created by the
 * guest game application/activity, so a connection proves the guest actually
 * started). If the verification finds no guest, the controller relaunches —
 * at most {@link #MAX_RELAUNCHES} times per chain — and then gives up loudly
 * instead of leaving a silently dead region.
 *
 * <p>Loop safety: relaunches are host-initiated, spaced
 * {@link #VERIFY_DELAY_MS} (20 s) apart — beyond the engine's 10 s in-flight
 * guard window ({@code VirtualDisplayLaunchGuard.DEFAULT_WINDOW_MS}), so a
 * relaunch is always a fresh dispatch, never a guard-suppressed re-entry —
 * and they only fire when no guest appeared at all, which is exactly the
 * condition that distinguishes a lost handoff from the trampoline re-entry
 * loop (where dispatches repeat at sub-second speed while a guest process
 * already exists). The chain is hard-capped, so it cannot cycle forever.
 */
final class VdLaunchRecovery {
    static final long VERIFY_DELAY_MS = 20_000L;
    static final int MAX_RELAUNCHES = 2;

    enum Decision {
        /** Not armed (no launch chain in progress, or already finished). */
        IDLE,
        /** Verification is armed but not due yet. */
        WAIT,
        /** The guest appeared; the launch chain settled. */
        SETTLED,
        /** No guest at the due time; relaunch and verify again. */
        RELAUNCH,
        /** No guest after the last allowed relaunch; stop trying. */
        GIVE_UP
    }

    private final LongSupplier mClockMs;
    private boolean mArmed;
    private long mVerifyDueAtMs;
    private int mRelaunchesUsed;

    VdLaunchRecovery(LongSupplier clockMs) {
        if (clockMs == null) {
            throw new IllegalArgumentException("clockMs must not be null");
        }
        mClockMs = clockMs;
    }

    /** Arms verification for a fresh launch chain (an initial dispatch). */
    void begin() {
        mArmed = true;
        mRelaunchesUsed = 0;
        mVerifyDueAtMs = mClockMs.getAsLong() + VERIFY_DELAY_MS;
    }

    /** Disarms without a verdict (session closed or superseded). */
    void cancel() {
        mArmed = false;
    }

    boolean isArmed() {
        return mArmed;
    }

    int relaunchesUsed() {
        return mRelaunchesUsed;
    }

    long verifyDueAtMs() {
        return mVerifyDueAtMs;
    }

    /**
     * Evaluates the chain at a verification tick. {@code guestUp} is the
     * caller's liveness signal for the guest (touch bridge connected). A
     * guest that is up settles the chain even before the due time; a missing
     * guest only counts once the due time has been reached.
     */
    Decision check(boolean guestUp) {
        if (!mArmed) {
            return Decision.IDLE;
        }
        if (guestUp) {
            mArmed = false;
            return Decision.SETTLED;
        }
        long nowMs = mClockMs.getAsLong();
        if (nowMs < mVerifyDueAtMs) {
            return Decision.WAIT;
        }
        if (mRelaunchesUsed < MAX_RELAUNCHES) {
            mRelaunchesUsed++;
            mVerifyDueAtMs = nowMs + VERIFY_DELAY_MS;
            return Decision.RELAUNCH;
        }
        mArmed = false;
        return Decision.GIVE_UP;
    }
}
