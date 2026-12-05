package vn.antcontainer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.security.SecureRandom;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * Web Control settings: just the server address and the publisher key.
 * Sharing itself is always-on and automatic (WebControlAutoShare), and
 * per-region work — access codes, customer keys, opening and closing
 * regions — lives on the server's /admin page, so this dialog no longer
 * picks regions or runs sessions of its own; saving the configuration
 * is all it does, plus a live summary line.
 */
final class WebControlDialog {
    static final String PREFS = "web_control";
    static final String LAST_SERVER = "server";
    static final String CODE_PREFIX = "code_";
    static final String PUBLISHER_KEY = "publisher_key";
    static final String HOST_ID = "host_id";

    /** The host every device belongs to until the operator gives it its
     * own ID: the shop server's original single-device world. */
    static final String DEFAULT_HOST_ID = "main";

    private WebControlDialog() {}

    /**
     * Folds an operator-typed host ID to its canonical form (trimmed,
     * lowercased), or returns null when it is not a usable label:
     * 1–32 characters of letters, digits, '-' and '_'. Mirrors the
     * server's normalizeHostID.
     */
    static String normalizeHostId(String raw) {
        if (raw == null) return null;
        String id = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (id.isEmpty() || id.length() > 32) return null;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) return null;
        }
        return id;
    }

    /** This device's effective host ID: the saved label, or "main". */
    static String hostId(SharedPreferences prefs) {
        String id = normalizeHostId(prefs.getString(HOST_ID, ""));
        return id != null ? id : DEFAULT_HOST_ID;
    }

    private static String newRoomCode() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    /** Returns the region's standing room code, generating and storing one when asked. */
    static String roomCodeFor(SharedPreferences prefs, int regionId, boolean create) {
        String code = prefs.getString(CODE_PREFIX + regionId, null);
        if (code == null && create) {
            code = newRoomCode();
            prefs.edit().putString(CODE_PREFIX + regionId, code).apply();
        }
        return code;
    }

    static void show(Context appContext, Context dialogContext, boolean overlay) {
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinearLayout content = new LinearLayout(dialogContext);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * dialogContext.getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding / 2, padding, padding / 2);

        EditText server = new EditText(dialogContext);
        server.setHint("Địa chỉ HTTPS của máy chủ");
        server.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        server.setSingleLine(true);
        server.setText(prefs.getString(LAST_SERVER, ""));
        content.addView(server);

        EditText key = new EditText(dialogContext);
        key.setHint("Khóa tạo phiên");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setSingleLine(true);
        key.setSaveEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setText(prefs.getString(PUBLISHER_KEY, ""));
        content.addView(key);

        // The host ID tells the shop server WHICH device this is when
        // several devices share one shop: machines, codes and remote
        // open/close commands are kept apart per ID. Every device must
        // have a DIFFERENT ID; a device left on the default ("main")
        // is the shop's original device, and two devices on the same
        // ID collide exactly like one device seen twice.
        EditText host = new EditText(dialogContext);
        host.setHint("Mã máy chủ — vd: pad2 (để trống = main)");
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        host.setSingleLine(true);
        String savedHost = prefs.getString(HOST_ID, "");
        host.setText(savedHost != null && savedHost.equals(DEFAULT_HOST_ID) ? "" : savedHost);
        content.addView(host);
        TextView hostHint = new TextView(dialogContext);
        hostHint.setText("Chỉ đổi mã khi shop có nhiều thiết bị: mỗi thiết bị một mã khác nhau,"
                + " nếu không các máy sẽ trùng nhau trên web. Đổi mã khi đang có khách chơi"
                + " sẽ làm máy của khách mất kết nối.");
        hostHint.setPadding(0, 0, 0, padding / 4);
        content.addView(hostHint);

        TextView status = new TextView(dialogContext);
        status.setPadding(0, padding / 2, 0, padding / 4);
        content.addView(status);

        ScrollView scroll = new ScrollView(dialogContext);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                .setTitle("Điều khiển trên web")
                .setView(scroll)
                .setNegativeButton("Đóng", null)
                .setPositiveButton("Lưu", null)
                .create();
        if (overlay && dialog.getWindow() != null) dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        try {
            dialog.show();
        } catch (RuntimeException error) {
            OverlayDisplayContext.showToast(appContext, "Không mở được điều khiển web.", Toast.LENGTH_SHORT);
            return;
        }

        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Handler main = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                boolean configured = !server.getText().toString().trim().isEmpty()
                        && !key.getText().toString().trim().isEmpty();
                if (!configured) {
                    status.setText("Nhập địa chỉ máy chủ và khóa tạo phiên rồi bấm Lưu."
                            + " Mọi vùng đang mở sẽ tự động chia sẻ thường trực;"
                            + " mở/đóng vùng, xem mã và tạo key khách ở trang /admin của máy chủ.");
                } else {
                    int open = 0;
                    int live = 0;
                    for (int regionId : VirtualDisplayManager.getActiveRegionIds()) {
                        open++;
                        if (WebControlSessions.isLive(regionId)) live++;
                    }
                    status.setText("Chia sẻ tự động đang bật: " + open + " vùng đang mở · "
                            + live + " vùng đang trực tuyến · Mã máy chủ: " + hostId(prefs) + "."
                            + " Quản lý từng vùng ở trang /admin của máy chủ.");
                }
                main.postDelayed(this, 1000L);
            }
        };
        save.setOnClickListener(view -> {
            String publisherKey = key.getText().toString().trim();
            if (publisherKey.length() < 24 || publisherKey.length() > 512 || publisherKey.matches("(?s).*\\s.*")) {
                key.setError("Nhập khóa tạo phiên do máy chủ cấp.");
                return;
            }
            String address = server.getText().toString().trim();
            try {
                new WebControlSignaling(address);
            } catch (IOException error) {
                server.setError(error.getMessage());
                return;
            }
            String hostRaw = host.getText().toString().trim();
            String hostValue = hostRaw.isEmpty() ? DEFAULT_HOST_ID : normalizeHostId(hostRaw);
            if (hostValue == null) {
                host.setError("Mã máy chủ chỉ gồm chữ thường, số, - và _ (tối đa 32 ký tự).");
                return;
            }
            prefs.edit().putString(LAST_SERVER, address).putString(PUBLISHER_KEY, publisherKey)
                    .putString(HOST_ID, hostValue).apply();
            // Sharing follows the saved configuration on its own; kicking
            // the sweep makes a fresh save take effect immediately instead
            // of at the next pass.
            WebControlAutoShare.shareAllOpen(appContext);
            OverlayDisplayContext.showToast(appContext,
                    "Đã lưu. Mọi vùng đang mở sẽ tự chia sẻ.", Toast.LENGTH_SHORT);
            main.removeCallbacks(refresh);
            refresh.run();
        });
        dialog.setOnDismissListener(ignored -> {
            main.removeCallbacks(refresh);
            FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appContext);
        });
        refresh.run();
    }
}
