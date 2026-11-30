package vn.antcontainer;

import java.util.WeakHashMap;

/** A task remains running while any of its game activities is still alive. */
final class RegionActivityTracker {
    private final WeakHashMap<Object, Integer> activities = new WeakHashMap<>();

    synchronized void track(Object activity, int taskId) {
        activities.put(activity, taskId);
    }

    synchronized boolean destroyed(Object activity, int taskId, boolean finishing) {
        boolean tracked = activities.remove(activity) != null;
        return tracked && finishing && !activities.containsValue(taskId);
    }
}
