package top.niunaijun.blackbox.utils;

import java.util.ArrayList;
import java.util.List;

/** Reassembles ordered component pages without silently accepting missing records. */
public final class PagedQuery {
    private PagedQuery() { }
    public interface Loader<T> { List<T> load(int start, int count) throws Exception; }
    public static <T> List<T> collect(int total, int pageSize, Loader<T> loader) throws Exception {
        if (total < 0 || pageSize <= 0) throw new IllegalArgumentException("Invalid page limits");
        List<T> result = new ArrayList<>();
        for (int start = 0; start < total; ) {
            int expected = Math.min(pageSize, total - start);
            List<T> page = loader.load(start, expected);
            if (page == null || page.size() != expected) throw new IllegalStateException("Incomplete component page at " + start);
            result.addAll(page);
            start += expected;
        }
        return result;
    }
}
