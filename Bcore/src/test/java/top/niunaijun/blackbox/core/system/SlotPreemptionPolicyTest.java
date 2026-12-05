package top.niunaijun.blackbox.core.system;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class SlotPreemptionPolicyTest {

    private static final String GAME = "com.global.antgameru";
    private static final String GMS = "com.google.android.gms";
    private static final String GSF = "com.google.android.gsf";

    private static SlotPreemptionPolicy.SlotState shell(int slot) {
        return new SlotPreemptionPolicy.SlotState(slot, false, false, null, -1);
    }

    private static SlotPreemptionPolicy.SlotState orphan(int slot, String pkg, int region) {
        return new SlotPreemptionPolicy.SlotState(slot, false, false, pkg, region);
    }

    private static SlotPreemptionPolicy.SlotState tracked(int slot, String pkg, int region) {
        return new SlotPreemptionPolicy.SlotState(slot, true, false, pkg, region);
    }

    private static SlotPreemptionPolicy.SlotState initializing(int slot, String pkg, int region) {
        return new SlotPreemptionPolicy.SlotState(slot, true, true, pkg, region);
    }

    private static SlotPreemptionPolicy.SlotState initializingShell(int slot) {
        return new SlotPreemptionPolicy.SlotState(slot, false, true, null, -1);
    }

    private static List<SlotPreemptionPolicy.SlotState> slots(
            SlotPreemptionPolicy.SlotState... states) {
        List<SlotPreemptionPolicy.SlotState> list = new ArrayList<>();
        for (SlotPreemptionPolicy.SlotState state : states) list.add(state);
        return list;
    }

    @Test
    public void emptyShellIsTheFirstVictim() {
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(tracked(3, GMS, 7), shell(9), orphan(5, GMS, 2)), 29, GAME);
        assertEquals(9, choice.slot);
        assertEquals(SlotPreemptionPolicy.VictimKind.EMPTY_SHELL, choice.kind);
    }

    @Test
    public void orphanGoogleBeatsTrackedGoogleAndPrefersOtherRegion() {
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(tracked(1, GMS, 4), orphan(8, GSF, 29), orphan(6, GMS, 12)), 29, GAME);
        // Orphan in another region (12) wins over the tracked GMS and over the
        // orphan in the requesting region itself.
        assertEquals(6, choice.slot);
        assertEquals(SlotPreemptionPolicy.VictimKind.ORPHAN_GOOGLE, choice.kind);
    }

    @Test
    public void trackedGoogleIsTheLastResortVictim() {
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(tracked(2, GAME, 5), tracked(4, GMS, 5), tracked(7, GMS, 29)), 29, GAME);
        assertEquals(4, choice.slot);
        assertEquals(SlotPreemptionPolicy.VictimKind.TRACKED_GOOGLE, choice.kind);
    }

    @Test
    public void gamesAndOtherRealAppsAreNeverVictims() {
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(tracked(0, GAME, 1), orphan(1, GAME, 2), tracked(2, "com.example.app", 3)),
                29, GAME);
        assertEquals(-1, choice.slot);
        assertEquals(SlotPreemptionPolicy.VictimKind.NONE, choice.kind);
    }

    @Test
    public void initializingSlotsAreNeverVictims() {
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(initializing(0, GMS, 3), initializingShell(1)), 29, GAME);
        assertEquals(-1, choice.slot);
    }

    @Test
    public void ownGoogleProcessInOwnRegionIsNotPreemptedForItself() {
        // A GMS sign-in launch must not kill the region's only GMS process to
        // make room for itself; with no other victim the launch simply fails.
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(
                slots(tracked(0, GAME, 1), tracked(1, GMS, 29)), 29, GMS);
        assertEquals(-1, choice.slot);
    }

    @Test
    public void fullPoolOfShellsAndGmsFreesASlotForTheGame() {
        // The 2026-12-06 pad census in miniature: shells + GMS guests from
        // many regions, no games — a game launch must still get a slot.
        List<SlotPreemptionPolicy.SlotState> pool = new ArrayList<>();
        for (int slot = 0; slot < 14; slot++) pool.add(shell(slot));
        int[] gmsRegions = {23, 17, 4, 9, 14, 22, 1, 10, 5};
        for (int i = 0; i < gmsRegions.length; i++) {
            pool.add(tracked(14 + i, GMS, gmsRegions[i]));
        }
        SlotPreemptionPolicy.Choice choice = SlotPreemptionPolicy.chooseVictim(pool, 29, GAME);
        assertEquals(0, choice.slot);
        assertEquals(SlotPreemptionPolicy.VictimKind.EMPTY_SHELL, choice.kind);
    }

    @Test
    public void nullAndEmptyPoolsYieldNoVictim() {
        assertEquals(-1, SlotPreemptionPolicy.chooseVictim(null, 29, GAME).slot);
        assertEquals(-1, SlotPreemptionPolicy.chooseVictim(
                new ArrayList<SlotPreemptionPolicy.SlotState>(), 29, GAME).slot);
    }
}
