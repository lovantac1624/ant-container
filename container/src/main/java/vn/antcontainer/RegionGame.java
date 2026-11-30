package vn.antcontainer;

import android.content.SharedPreferences;

/**
 * Tiện ích quản lý thông tin ánh xạ giữa vùng ảo (Region) và gói game (Package Name).
 * 
 * <p>Cung cấp các hàm lưu trữ và truy xuất tên gói game mục tiêu đã chọn trong
 * {@link SharedPreferences}, bảo đảm mỗi vùng biết chính xác game nào cần khởi chạy.
 */
public final class RegionGame {
    private RegionGame() {}

    public static String key(int regionId) {
        return "region_game_" + regionId;
    }

    public static String get(SharedPreferences prefs, int regionId) {
        return prefs.getString(key(regionId), prefs.getString("game", ""));
    }

    public static boolean select(SharedPreferences prefs, String game) {
        if (game.isEmpty()) return false;
        String selected = prefs.getString("game", "");
        if (!selected.isEmpty()) return selected.equals(game);
        return prefs.edit().putString("game", game).commit();
    }
}
