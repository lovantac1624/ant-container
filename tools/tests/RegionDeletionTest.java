package vn.antcontainer;

import java.util.*;

public final class RegionDeletionTest {
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    interface Action { void run() throws Exception; }
    static void fails(Action action, String message) throws Exception {
        checks++;
        try { action.run(); } catch (Exception error) {
            if (message == null || message.equals(error.getMessage())) return;
            throw error;
        }
        throw new AssertionError("Expected deletion failure");
    }
    public static void main(String[] args) throws Exception {
        Set<Integer> data = new HashSet<>(Arrays.asList(1, 2));
        Set<Integer> saved = new HashSet<>(data);
        List<String> order = new ArrayList<>();
        RegionDeletion.run(1, new HashSet<>(saved), id -> { order.add("data"); data.remove(id); },
                id -> { order.add("list"); saved.remove(id); });
        check(data.equals(Collections.singleton(2)) && saved.equals(Collections.singleton(2)));
        check(order.equals(Arrays.asList("data", "list")));
        fails(() -> RegionDeletion.run(0, saved, id -> { throw new AssertionError(); }, id -> { throw new AssertionError(); }), null);
        fails(() -> RegionDeletion.run(3, saved, id -> { throw new AssertionError(); }, id -> { throw new AssertionError(); }), null);
        fails(() -> RegionDeletion.run(2, saved, id -> { throw new Exception("engine failed"); },
                id -> { throw new AssertionError("Must not hide a region after engine failure"); }), "engine failed");
        check(data.contains(2) && saved.contains(2));
        fails(() -> RegionDeletion.run(2, saved, data::remove, id -> { throw new Exception("storage failed"); }), "storage failed");
        check(!data.contains(2) && saved.contains(2));
        // Retry must be possible after data deletion succeeds but saving the list fails.
        RegionDeletion.run(2, new HashSet<>(saved), data::remove, saved::remove);
        check(saved.isEmpty() && data.isEmpty());
        System.out.println("PASS: " + checks + " region deletion checks");
    }
}
