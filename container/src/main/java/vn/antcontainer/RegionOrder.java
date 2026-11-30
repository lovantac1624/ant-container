package vn.antcontainer;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Lưu trữ và áp dụng thứ tự hiển thị tùy chỉnh của danh sách vùng / màn ảo.
 *
 * <p>Thứ tự được lưu dưới dạng chuỗi ID phân cách bằng dấu phẩy tại khóa {@link #KEY_REGION_ORDER}
 * trong {@code regions_v1} {@link SharedPreferences} (nên tự động được sao lưu/khôi phục cùng
 * gói backup đầy đủ). Mọi hàm xử lý danh sách đều thuần túy để dễ kiểm thử JVM.</p>
 */
public final class RegionOrder {

    public static final String KEY_REGION_ORDER = "region_order";

    private RegionOrder() {}

    /**
     * Giải mã chuỗi thứ tự dạng {@code "33,1,5"} thành danh sách ID dương không trùng lặp.
     */
    public static List<Integer> parse(String encoded) {
        if (encoded == null || encoded.trim().isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<Integer> seen = new LinkedHashSet<>();
        String[] parts = encoded.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            try {
                int id = Integer.parseInt(trimmed);
                if (id > 0) {
                    seen.add(id);
                }
            } catch (NumberFormatException ignored) {
                // Bỏ qua token hỏng thay vì làm mất toàn bộ thứ tự còn lại.
            }
        }
        return new ArrayList<>(seen);
    }

    /**
     * Mã hóa danh sách ID thành chuỗi phân cách bằng dấu phẩy, loại bỏ giá trị {@code <= 0} và trùng lặp.
     */
    public static String serialize(Collection<Integer> order) {
        if (order == null || order.isEmpty()) {
            return "";
        }
        LinkedHashSet<Integer> unique = new LinkedHashSet<>();
        for (Integer id : order) {
            if (id != null && id > 0) {
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(unique.size() * 4);
        boolean first = true;
        for (Integer id : unique) {
            if (!first) sb.append(',');
            sb.append(id);
            first = false;
        }
        return sb.toString();
    }

    /**
     * Sắp xếp tập {@code availableRegionIds} theo {@code savedOrder}.
     *
     * <p>Các ID có trong {@code savedOrder} giữ nguyên vị trí tương đối; các ID mới tạo chưa có
     * trong {@code savedOrder} được nối ở cuối theo thứ tự tăng dần; các ID đã xóa bị bỏ qua.</p>
     */
    public static List<Integer> applyOrder(Collection<Integer> availableRegionIds,
                                           List<Integer> savedOrder) {
        if (availableRegionIds == null || availableRegionIds.isEmpty()) {
            return new ArrayList<>();
        }
        TreeSet<Integer> remaining = new TreeSet<>();
        for (Integer id : availableRegionIds) {
            if (id != null && id > 0) {
                remaining.add(id);
            }
        }
        if (remaining.isEmpty()) {
            return new ArrayList<>();
        }
        List<Integer> result = new ArrayList<>(remaining.size());
        if (savedOrder != null) {
            for (Integer id : savedOrder) {
                if (id != null && remaining.remove(id)) {
                    result.add(id);
                }
            }
        }
        result.addAll(remaining);
        return result;
    }

    /**
     * Cập nhật thứ tự của một tập con (ví dụ chỉ mục ĐANG CHẠY hoặc chỉ mục CHƯA MỞ) bên trong
     * danh sách tổng {@code fullOrder} mà vẫn bảo toàn nguyên vị trí khe (slot) của các vùng thuộc
     * mục còn lại.
     */
    public static List<Integer> reorderSubset(List<Integer> fullOrder,
                                              List<Integer> newSubsetOrder) {
        if (fullOrder == null || fullOrder.isEmpty()) {
            return new ArrayList<>();
        }
        List<Integer> base = new ArrayList<>(fullOrder.size());
        Set<Integer> fullSet = new HashSet<>();
        for (Integer id : fullOrder) {
            if (id != null && id > 0 && fullSet.add(id)) {
                base.add(id);
            }
        }
        if (newSubsetOrder == null || newSubsetOrder.size() < 2) {
            return base;
        }
        LinkedHashSet<Integer> cleanSubset = new LinkedHashSet<>();
        for (Integer id : newSubsetOrder) {
            if (id != null && fullSet.contains(id)) {
                cleanSubset.add(id);
            }
        }
        if (cleanSubset.size() < 2) {
            return base;
        }
        Iterator<Integer> replacement = cleanSubset.iterator();
        List<Integer> updated = new ArrayList<>(base.size());
        for (Integer id : base) {
            if (cleanSubset.contains(id)) {
                updated.add(replacement.next());
            } else {
                updated.add(id);
            }
        }
        return updated;
    }

    /**
     * Xóa một region ID khỏi danh sách thứ tự đã lưu.
     */
    public static List<Integer> removeRegion(List<Integer> order, int regionId) {
        if (order == null || order.isEmpty()) {
            return new ArrayList<>();
        }
        List<Integer> result = new ArrayList<>(order.size());
        for (Integer id : order) {
            if (id != null && id > 0 && id != regionId) {
                result.add(id);
            }
        }
        return result;
    }

    public static List<Integer> load(SharedPreferences prefs) {
        if (prefs == null) {
            return Collections.emptyList();
        }
        return parse(prefs.getString(KEY_REGION_ORDER, ""));
    }

    public static boolean save(SharedPreferences prefs, Collection<Integer> order) {
        if (prefs == null) {
            return false;
        }
        String encoded = serialize(order);
        SharedPreferences.Editor editor = prefs.edit();
        if (encoded.isEmpty()) {
            editor.remove(KEY_REGION_ORDER);
        } else {
            editor.putString(KEY_REGION_ORDER, encoded);
        }
        return editor.commit();
    }

    public static List<Integer> apply(SharedPreferences prefs, Collection<Integer> availableRegionIds) {
        return applyOrder(availableRegionIds, load(prefs));
    }
}
