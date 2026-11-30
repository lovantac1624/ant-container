package vn.antcontainer;

import android.content.Context;
import android.graphics.Rect;

/**
 * Lưu trữ và tính toán tọa độ, kích thước hình học của cửa sổ đa nhiệm cho từng vùng.
 * 
 * <p>Nguyên lý hoạt động:
 * <ul>
 *   <li>Lưu trữ vị trí {@link Rect} gần nhất vào {@link android.content.SharedPreferences}.</li>
 *   <li>Chuẩn hóa tỷ lệ khung hình (chuẩn tỷ lệ dọc game 9:20) và giới hạn kích thước phù hợp với màn hình thiết bị.</li>
 *   <li>Tự động căn chỉnh vừa vặn trong ranh giới hiển thị thực tế (fit bounds).</li>
 * </ul>
 */
final class RegionWindowPlacement {
    private RegionWindowPlacement() {}
    static String key(int region) { return "window_bounds_" + region; }
    static Rect load(Context context, int region, Rect fallback, Rect screen) {
        String encoded = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString(key(region), null);
        Rect saved = encoded == null ? null : Rect.unflattenFromString(encoded);
        if (saved == null || saved.isEmpty()) return fallback;
        if (screen != null && screen.height() > screen.width() && saved.width() > saved.height()) {
            return fallback;
        }

        float density = context.getResources().getDisplayMetrics().density;
        int captionHeight = WindowBoundsReceiver.headerHeight(context);
        int w = saved.width();
        int contentH = saved.height() - captionHeight;
        if (w <= 0 || contentH <= 0) return fallback;

        float ratio = w / (float) contentH;
        if (Math.abs(ratio - (9f / 20f)) > 0.02f) {
            int fixedW = w;
            if (screen != null && screen.height() > screen.width()) {
                int minOsWidth = Math.round(220 * density);
                int maxW = Math.round(screen.width() * 0.9f);
                if (fixedW < minOsWidth && maxW >= minOsWidth) fixedW = minOsWidth;
                if (fixedW > maxW) fixedW = maxW;
            }
            int fixedContentH = Math.max(1, Math.round(fixedW * 20f / 9f));
            int fixedH = fixedContentH + captionHeight;
            if (screen != null && fixedH > screen.height()) {
                fixedH = Math.max(captionHeight + 1, Math.round(screen.height() * 0.85f));
                fixedContentH = Math.max(1, fixedH - captionHeight);
                fixedW = Math.max(1, Math.round(fixedContentH * 9f / 20f));
                fixedH = fixedContentH + captionHeight;
            }
            saved = new Rect(saved.left, saved.top, saved.left + fixedW, saved.top + fixedH);
        }

        int[] fitted = WindowPlacementGeometry.fit(saved.left, saved.top, saved.width(), saved.height(),
                screen.width(), screen.height());
        if (fitted == null) return fallback;
        return new Rect(fitted[0], fitted[1], fitted[0] + fitted[2], fitted[1] + fitted[3]);
    }
    static void save(Context context, int region, Rect bounds) {
        if (region <= 0 || bounds == null || bounds.isEmpty()) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        if (!prefs.getStringSet("regions", java.util.Collections.emptySet()).contains(String.valueOf(region))) return;
        String value = bounds.flattenToString();
        if (value.equals(prefs.getString(key(region), null))) return;
        prefs.edit().putString(key(region), value).apply();
        LaunchDiagnostics.record("Window placement saved: region=" + region + "; bounds=" + bounds);
    }

    static void cleanupBadPlacements(Context context) {
        // Giữ nguyên vị trí và kích thước cửa sổ do người dùng đã đặt, không tự ý xóa
    }
}
