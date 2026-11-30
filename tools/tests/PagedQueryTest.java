import top.niunaijun.blackbox.utils.PagedQuery;
import java.util.*;

public class PagedQueryTest {
    static int checks;
    static void check(boolean value) { checks++; if (!value) throw new AssertionError("Check " + checks); }
    interface Action { void run() throws Exception; }
    static void fails(Action action) throws Exception {
        checks++;
        try { action.run(); } catch (IllegalArgumentException | IllegalStateException expected) { return; }
        throw new AssertionError("Expected failure");
    }
    public static void main(String[] args) throws Exception {
        for (int total : new int[]{0, 1, 7, 8, 9, 16, 17, 48, 406, 1000}) {
            List<Integer> expected = new ArrayList<>();
            for (int i = 0; i < total; i++) expected.add(i);
            List<Integer> actual = PagedQuery.collect(total, 8, (start, count) -> {
                if (count > 8 || count <= 0) throw new AssertionError();
                return expected.subList(start, start + count);
            });
            check(expected.equals(actual));
        }
        fails(() -> PagedQuery.collect(9, 8, (start, count) -> Collections.emptyList()));
        fails(() -> PagedQuery.collect(1, 8, (start, count) -> null));
        fails(() -> PagedQuery.collect(-1, 8, (start, count) -> Collections.emptyList()));
        fails(() -> PagedQuery.collect(1, 0, (start, count) -> Collections.emptyList()));
        Exception marker = new Exception("Binder failed");
        try {
            PagedQuery.collect(9, 8, (start, count) -> {
                if (start == 8) throw marker;
                return Arrays.asList(0,1,2,3,4,5,6,7);
            });
            throw new AssertionError();
        } catch (Exception error) { check(error == marker); }
        System.out.println("PASS: " + checks + " component paging checks");
    }
}
