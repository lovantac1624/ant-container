package top.niunaijun.blackbox.core.system;

import java.util.List;

/**
 * Pure policy deciding which occupied process slot an interactive launch may
 * preempt when the free pool ({@code ProxyManifest.FREE_COUNT} stub slots) is
 * exhausted.
 *
 * <p>Field failure this addresses (VMOS pad, 2026-12-06): all 50 slots were
 * held by Google-services guests across many regions plus ownerless empty
 * stub shells, so a user tapping a region to play got "Process slot
 * unavailable" even though not a single game was running. Google services are
 * restartable on demand (the start policy already treats them as parkable and
 * the memory optimizer reaps them), and an untracked stub process with no
 * owner file never ran any guest code, so both are safe victims. A real app
 * or game process — tracked or orphaned — is NEVER a victim: killing another
 * region's live game to start this one would trade one black screen for
 * another.
 */
public final class SlotPreemptionPolicy {

    public enum VictimKind {
        NONE,
        /** Live stub process with no process record and no owner file: it never hosted a guest. */
        EMPTY_SHELL,
        /** Untracked live process whose owner file names a Google-services package. */
        ORPHAN_GOOGLE,
        /** Tracked live process record belonging to a Google-services package. */
        TRACKED_GOOGLE
    }

    /** Immutable snapshot of one live slot, gathered by the process manager. */
    public static final class SlotState {
        public final int slot;
        /** A ProcessRecord currently tracks this slot. */
        public final boolean tracked;
        /** A process start is in flight for this slot; never disturb it. */
        public final boolean initializing;
        /** Owner-file package (untracked) or record package (tracked); null when unknown. */
        public final String ownerPackage;
        /** Owner-file/record region; -1 when unknown. */
        public final int ownerRegion;

        public SlotState(int slot, boolean tracked, boolean initializing,
                         String ownerPackage, int ownerRegion) {
            this.slot = slot;
            this.tracked = tracked;
            this.initializing = initializing;
            this.ownerPackage = ownerPackage;
            this.ownerRegion = ownerRegion;
        }
    }

    public static final class Choice {
        public final int slot;
        public final VictimKind kind;

        Choice(int slot, VictimKind kind) {
            this.slot = slot;
            this.kind = kind;
        }
    }

    private static final Choice NONE = new Choice(-1, VictimKind.NONE);

    private SlotPreemptionPolicy() {}

    /**
     * Picks the slot an interactive launch may take over, or {@link #NONE}
     * when every live slot holds something that must not be killed.
     * Preference order: empty shells first (pure zombies), then orphaned
     * Google processes, then tracked Google processes — within each class,
     * another region's process before the requesting region's, and the
     * lowest slot number for determinism.
     */
    public static Choice chooseVictim(List<SlotState> slots, int requestingRegion,
                                      String requestingPackage) {
        if (slots == null) return NONE;
        Choice shell = null;
        for (SlotState state : slots) {
            if (state == null || state.initializing || state.tracked) continue;
            if (state.ownerPackage == null && (shell == null || state.slot < shell.slot)) {
                shell = new Choice(state.slot, VictimKind.EMPTY_SHELL);
            }
        }
        if (shell != null) return shell;

        Choice orphan = pickGoogle(slots, requestingRegion, false);
        if (orphan != null) return orphan;
        Choice tracked = pickGoogle(slots, requestingRegion, true);
        if (tracked != null) {
            // Never preempt the requester's own package in its own region:
            // that record is either the target itself or a sibling process the
            // launch is about to rely on (e.g. a GMS sign-in helper).
            SlotState victim = find(slots, tracked.slot);
            if (victim != null && victim.ownerRegion == requestingRegion
                    && requestingPackage != null && requestingPackage.equals(victim.ownerPackage)) {
                return NONE;
            }
            return tracked;
        }
        return NONE;
    }

    private static Choice pickGoogle(List<SlotState> slots, int requestingRegion, boolean tracked) {
        Choice otherRegion = null;
        Choice sameRegion = null;
        for (SlotState state : slots) {
            if (state == null || state.initializing || state.tracked != tracked) continue;
            if (!ProcessStartPolicy.isGoogleServicePackage(state.ownerPackage)) continue;
            Choice candidate = new Choice(state.slot,
                    tracked ? VictimKind.TRACKED_GOOGLE : VictimKind.ORPHAN_GOOGLE);
            if (state.ownerRegion != requestingRegion) {
                if (otherRegion == null || state.slot < otherRegion.slot) otherRegion = candidate;
            } else {
                if (sameRegion == null || state.slot < sameRegion.slot) sameRegion = candidate;
            }
        }
        return otherRegion != null ? otherRegion : sameRegion;
    }

    private static SlotState find(List<SlotState> slots, int slot) {
        for (SlotState state : slots) {
            if (state != null && state.slot == slot) return state;
        }
        return null;
    }
}
