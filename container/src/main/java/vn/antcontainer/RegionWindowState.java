package vn.antcontainer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;

/** Orders host open/close commands against delayed lifecycle events and process queries. */
final class RegionWindowState {
    private final Map<Integer, Long> revisions = new HashMap<>();
    private final Map<Integer, Long> openingUntil = new HashMap<>();
    private final Map<Integer, Set<Integer>> retiredTasks = new HashMap<>();
    private final Set<Integer> closed = new HashSet<>();

    synchronized long revision(int region) { return revisions.getOrDefault(region, 0L); }
    private void advance(int region) { revisions.put(region, revision(region) + 1); }
    synchronized void beginOpen(int region, long now) {
        advance(region);
        closed.remove(region);
        openingUntil.put(region, now + 10_000);
    }
    synchronized void close(int region, int task) {
        advance(region);
        closed.add(region);
        openingUntil.remove(region);
        if (task > 0) {
            Set<Integer> tasks = retiredTasks.computeIfAbsent(region, key -> new LinkedHashSet<>());
            tasks.add(task);
            if (tasks.size() > 16) tasks.remove(tasks.iterator().next());
        }
    }
    synchronized void cancelClose(int region, int task) {
        advance(region);
        closed.remove(region);
        Set<Integer> tasks = retiredTasks.get(region);
        if (tasks != null) tasks.remove(task);
    }
    synchronized boolean accept(int region, int task) {
        return !closed.contains(region)
                && !retiredTasks.getOrDefault(region, java.util.Collections.emptySet()).contains(task);
    }
    synchronized void registered(int region, int task) {
        advance(region);
        if (task > 0) openingUntil.remove(region);
    }
    synchronized boolean canRemove(int region, long observedRevision, long now) {
        return revision(region) == observedRevision && now >= openingUntil.getOrDefault(region, 0L);
    }
}
