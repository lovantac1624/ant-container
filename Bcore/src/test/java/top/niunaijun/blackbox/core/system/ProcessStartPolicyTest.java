package top.niunaijun.blackbox.core.system;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProcessStartPolicyTest {

    @Test
    public void parkedGmsBlocksOnlyGoogleServicesInThatRegionUntilInteractiveWake() {
        ProcessStartPolicy policy = new ProcessStartPolicy();

        assertFalse(policy.isBackgroundStartBlocked(1, "com.google.android.gms"));
        assertFalse(policy.isGmsParked(1));

        policy.setGmsParked(1, true);
        assertTrue(policy.isGmsParked(1));
        assertTrue(policy.isBackgroundStartBlocked(1, "com.google.android.gms"));
        assertTrue(policy.isBackgroundStartBlocked(1, "com.google.android.gsf"));
        assertTrue(policy.isBackgroundStartBlocked(1, "com.google.android.gsf.login"));

        // Game process in same region and GMS in other regions stay unaffected.
        assertFalse(policy.isBackgroundStartBlocked(1, "com.global.antgameru"));
        assertFalse(policy.isBackgroundStartBlocked(2, "com.google.android.gms"));

        // Interactive Google authenticator bind unparks GMS for that region only.
        policy.setGmsParked(2, true);
        policy.allowRegionGoogleServices(1);
        assertFalse(policy.isGmsParked(1));
        assertFalse(policy.isBackgroundStartBlocked(1, "com.google.android.gms"));
        assertTrue(policy.isBackgroundStartBlocked(2, "com.google.android.gms"));
    }

    @Test
    public void stoppedPackageBlocksBackgroundRevivalUntilExplicitInteractiveLaunch() {
        ProcessStartPolicy policy = new ProcessStartPolicy();

        policy.markPackageStopped(5, "com.global.antgameru");
        policy.markPackageStopped(5, "com.google.android.gms");

        assertTrue(policy.isStopped(5, "com.global.antgameru"));
        assertTrue(policy.isBackgroundStartBlocked(5, "com.global.antgameru"));
        assertTrue(policy.isBackgroundStartBlocked(5, "com.google.android.gms"));
        // Region 1 is completely isolated.
        assertFalse(policy.isBackgroundStartBlocked(1, "com.global.antgameru"));

        // Re-launching the game Activity clears both the game and core Google stopped marks.
        policy.allowRegionInteractiveStart(5, "com.global.antgameru");
        assertFalse(policy.isStopped(5, "com.global.antgameru"));
        assertFalse(policy.isBackgroundStartBlocked(5, "com.global.antgameru"));
        assertFalse(policy.isBackgroundStartBlocked(5, "com.google.android.gms"));
        assertFalse(policy.isGmsParked(5));
    }

    @Test
    public void clearUserRemovesOnlyTargetRegionState() {
        ProcessStartPolicy policy = new ProcessStartPolicy();
        policy.setGmsParked(3, true);
        policy.markPackageStopped(3, "com.global.antgameru");
        policy.setGmsParked(4, true);
        policy.markPackageStopped(4, "com.global.antgameru");

        policy.clearUser(3);

        assertFalse(policy.isGmsParked(3));
        assertFalse(policy.isBackgroundStartBlocked(3, "com.global.antgameru"));
        assertFalse(policy.isBackgroundStartBlocked(3, "com.google.android.gms"));
        assertTrue(policy.isGmsParked(4));
        assertTrue(policy.isBackgroundStartBlocked(4, "com.global.antgameru"));
    }
}
