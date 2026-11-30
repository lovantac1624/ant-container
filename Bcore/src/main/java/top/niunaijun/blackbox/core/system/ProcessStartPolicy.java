package top.niunaijun.blackbox.core.system;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Pure JVM policy controlling whether a background process start (service, bind,
 * content provider, job, broadcast, or pending-intent wake) is permitted for a
 * {@code (region, package)} pair.
 *
 * <p>Two states are tracked independently:
 * <ul>
 *   <li><b>Parked Google services</b>: set when the memory optimizer intentionally
 *       reaps idle GMS/GSF in a running region. Background SDK reconnects are
 *       refused immediately in 0ms instead of triggering a respawn storm, while
 *       interactive user flows (launching a Google Sign-In Activity, binding an
 *       {@code AccountAuthenticator}, or launching a region fresh) automatically
 *       unpark GMS.</li>
 *   <li><b>Stopped packages</b>: set when a package is explicitly stopped via
 *       {@code stopPackage}/{@code killPackageAsUser}. Queued Binder calls and
 *       delayed host AlarmManager/JobScheduler wakes cannot revive a closed
 *       region until the user launches it again interactively.</li>
 * </ul>
 */
public final class ProcessStartPolicy {

    private static final Set<String> GOOGLE_SERVICE_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.google.android.gms",
                    "com.google.android.gsf",
                    "com.google.android.gsf.login",
                    "com.google.android.backuptransport",
                    "com.google.android.backup",
                    "com.google.android.configupdater",
                    "com.google.android.syncadapters.contacts",
                    "com.google.android.feedback",
                    "com.google.android.onetimeinitializer",
                    "com.google.android.partnersetup",
                    "com.google.android.setupwizard",
                    "com.google.android.syncadapters.calendar"
            ))
    );

    private static final String[] CORE_GOOGLE_PACKAGES = {
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.gsf.login"
    };

    private final Set<Integer> parkedGmsRegions = new HashSet<>();
    private final Set<String> stoppedPackages = new HashSet<>();

    private static String key(int userId, String packageName) {
        return userId + "\u0000" + packageName;
    }

    public static boolean isGoogleServicePackage(String packageName) {
        return packageName != null && GOOGLE_SERVICE_PACKAGES.contains(packageName);
    }

    public synchronized void setGmsParked(int userId, boolean parked) {
        if (userId < 0) return;
        if (parked) {
            parkedGmsRegions.add(userId);
        } else {
            parkedGmsRegions.remove(userId);
            clearCoreGoogleStoppedLocked(userId);
        }
    }

    public synchronized boolean isGmsParked(int userId) {
        return userId >= 0 && parkedGmsRegions.contains(userId);
    }

    public synchronized void markPackageStopped(int userId, String packageName) {
        if (userId < 0 || packageName == null || packageName.isEmpty()) return;
        stoppedPackages.add(key(userId, packageName));
    }

    public synchronized void clearPackageStopped(int userId, String packageName) {
        if (userId < 0 || packageName == null || packageName.isEmpty()) return;
        stoppedPackages.remove(key(userId, packageName));
    }

    public synchronized boolean isStopped(int userId, String packageName) {
        if (userId < 0 || packageName == null || packageName.isEmpty()) return false;
        return stoppedPackages.contains(key(userId, packageName));
    }

    /**
     * Called on an explicit interactive start (launching an Activity in {@code userId}).
     * Unblocks the target package and also unparks regional Google services so a fresh
     * game launch or Google Sign-In flow has full GMS availability.
     */
    public synchronized void allowRegionInteractiveStart(int userId, String packageName) {
        if (userId < 0) return;
        if (packageName != null && !packageName.isEmpty()) {
            stoppedPackages.remove(key(userId, packageName));
        }
        parkedGmsRegions.remove(userId);
        clearCoreGoogleStoppedLocked(userId);
    }

    /**
     * Called when interactive AccountManager authenticator binding or an explicit
     * Google flow needs regional GMS/GSF to wake up.
     */
    public synchronized void allowRegionGoogleServices(int userId) {
        if (userId < 0) return;
        parkedGmsRegions.remove(userId);
        clearCoreGoogleStoppedLocked(userId);
    }

    public synchronized boolean isBackgroundStartBlocked(int userId, String packageName) {
        if (userId < 0 || packageName == null || packageName.isEmpty()) {
            return false;
        }
        if (stoppedPackages.contains(key(userId, packageName))) {
            return true;
        }
        return isGoogleServicePackage(packageName) && parkedGmsRegions.contains(userId);
    }

    public synchronized void clearUser(int userId) {
        if (userId < 0) return;
        parkedGmsRegions.remove(userId);
        String prefix = userId + "\u0000";
        Iterator<String> it = stoppedPackages.iterator();
        while (it.hasNext()) {
            if (it.next().startsWith(prefix)) {
                it.remove();
            }
        }
    }

    private void clearCoreGoogleStoppedLocked(int userId) {
        for (String pkg : CORE_GOOGLE_PACKAGES) {
            stoppedPackages.remove(key(userId, pkg));
        }
    }
}
