package vn.antcontainer;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

final class WebControlDialog {
    static final String PREFS = "web_control";
    static final String LAST_SERVER = "server";
    static final String CODE_PREFIX = "code_";
    static final String PUBLISHER_KEY = "publisher_key";
    // Cached pool: session.run() blocks for the session's whole life, so a
    // single thread would starve every later start queued behind it.
    private static final ExecutorService WORKER = LaunchDiagnostics.newNamedDaemonExecutor("WebControl", false);

    private WebControlDialog() {}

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
        List<Integer> ids = VirtualDisplayManager.getActiveRegionIds();
        List<String> labels = new ArrayList<>();
        for (int id : ids) {
            labels.add("Vùng " + id + " · " + RegionSessionCoordinator.getRegionName(appContext, id, null));
        }

        SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinearLayout content = new LinearLayout(dialogContext);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * dialogContext.getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding / 2, padding, padding / 2);
        Spinner selector = new Spinner(dialogContext);
        selector.setContentDescription("Vùng điều khiển");
        ArrayAdapter<String> options = new ArrayAdapter<>(dialogContext, android.R.layout.simple_spinner_item, labels);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        selector.setAdapter(options);
        content.addView(selector, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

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

        TextView codeLabel = new TextView(dialogContext);
        codeLabel.setTextIsSelectable(true);
        codeLabel.setPadding(0, padding / 4, 0, 0);
        content.addView(codeLabel);

        Button regen = new Button(dialogContext);
        regen.setText("Đổi mã truy cập");
        content.addView(regen);

        TextView status = new TextView(dialogContext);
        status.setPadding(0, padding / 2, 0, padding / 4);
        content.addView(status);

        ScrollView scroll = new ScrollView(dialogContext);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                .setTitle("Điều khiển trên web")
                .setView(scroll)
                .setNeutralButton("Sao chép liên kết", null)
                .setNegativeButton("Đóng", null)
                .setPositiveButton("Chia sẻ thường trực", null)
                .create();
        if (overlay && dialog.getWindow() != null) dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        try {
            dialog.show();
        } catch (RuntimeException error) {
            OverlayDisplayContext.showToast(appContext, "Không mở được điều khiển web.", Toast.LENGTH_SHORT);
            return;
        }

        Button action = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button copy = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        Handler main = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                int selPos = selector.getSelectedItemPosition();
                int selRegion = selPos >= 0 && selPos < ids.size() ? ids.get(selPos) : -1;
                WebControlSession current = selRegion >= 0 ? WebControlSessions.get(selRegion) : null;
                boolean busy = current != null && !current.finished;
                selector.setEnabled(!ids.isEmpty());
                server.setEnabled(!busy);
                key.setEnabled(!busy);
                regen.setEnabled(!busy && !ids.isEmpty());
                int codePosition = selector.getSelectedItemPosition();
                if (codePosition >= 0 && codePosition < ids.size()) {
                    String code = roomCodeFor(prefs, ids.get(codePosition), false);
                    String label = code == null
                            ? "Mã truy cập của vùng: sẽ có khi vùng bắt đầu chia sẻ."
                            : "Mã truy cập của vùng:\n" + code;
                    if (!label.contentEquals(codeLabel.getText())) codeLabel.setText(label);
                } else if (codeLabel.getText().length() > 0) {
                    codeLabel.setText("");
                }
                action.setText(busy ? "Dừng chia sẻ" : "Chia sẻ thường trực");
                action.setEnabled(busy || !ids.isEmpty());
                copy.setVisibility(busy && current.link != null ? View.VISIBLE : View.GONE);
                if (busy) {
                    status.setText("Vùng " + current.regionId + " · " + current.status
                            + (current.roomCode != null
                                    ? "\nChế độ thường trực: mở trang web của máy chủ và nhập mã của vùng này để điều khiển."
                                    : current.link == null ? "" : "\nLiên kết chỉ cấp cho một trình duyệt và có hạn 15 phút."));
                } else if (ids.isEmpty()) {
                    status.setText("Mở một vùng ở chế độ màn ảo — vùng sẽ tự động chia sẻ thường trực.");
                } else if (current != null) {
                    status.setText(current.status);
                } else {
                    status.setText("Mọi vùng đang mở đều tự động chia sẻ thường trực.");
                }
                main.postDelayed(this, 300L);
            }
        };
        for (int regionId : ids) {
            if (WebControlSessions.isLive(regionId)) {
                int selected = ids.indexOf(regionId);
                if (selected >= 0) selector.setSelection(selected);
                break;
            }
        }
        action.setOnClickListener(view -> {
            int selected = selector.getSelectedItemPosition();
            if (selected < 0 || selected >= ids.size()) return;
            int regionId = ids.get(selected);
            WebControlSession existing = WebControlSessions.get(regionId);
            if (existing != null && !existing.finished) {
                existing.stop("Đã dừng chia sẻ.");
                return;
            }
            VirtualDisplayManager.Session display = VirtualDisplayManager.getSession(regionId);
            if (display == null || !display.isValid() || DataBackupManager.areRegionsSuspended()) {
                OverlayDisplayContext.showToast(appContext, "Màn ảo đã đóng hoặc đang sao lưu.", Toast.LENGTH_SHORT);
                return;
            }
            String publisherKey = key.getText().toString().trim();
            if (publisherKey.length() < 24 || publisherKey.length() > 512 || publisherKey.matches("(?s).*\\s.*")) {
                key.setError("Nhập khóa tạo phiên do máy chủ cấp.");
                return;
            }
            String address = server.getText().toString().trim();
            WebControlSignaling signaling;
            try {
                signaling = new WebControlSignaling(address);
            } catch (IOException error) {
                server.setError(error.getMessage());
                return;
            }
            prefs.edit().putString(LAST_SERVER, address).putString(PUBLISHER_KEY, publisherKey).apply();
            // Sharing is always standing and always automatic: this button
            // (re)starts the selected region now, and the auto-share sweep
            // covers every other open region without any picking.
            WebControlSession session = new WebControlSession(appContext, display, signaling);
            session.setRoomCode(roomCodeFor(prefs, regionId, true));
            WebControlSessions.put(session);
            String regionName = RegionSessionCoordinator.getRegionName(appContext, regionId, null);
            WORKER.execute(() -> {
                session.setRoomCode(WebControlSessions.resolveRoomCode(
                        signaling, prefs, publisherKey, regionId, regionName));
                session.run(publisherKey);
            });
            WebControlAutoShare.shareAllOpen(appContext);
            main.removeCallbacks(refresh);
            refresh.run();
        });
        copy.setOnClickListener(view -> {
            int selected = selector.getSelectedItemPosition();
            WebControlSession current = selected >= 0 && selected < ids.size()
                    ? WebControlSessions.get(ids.get(selected)) : null;
            String link = current == null ? null : current.link;
            ClipboardManager clipboard = (ClipboardManager) appContext.getSystemService(Context.CLIPBOARD_SERVICE);
            if (link != null && clipboard != null) {
                ClipData clip = ClipData.newPlainText("Điều khiển Ant Container", link);
                PersistableBundle flags = new PersistableBundle();
                flags.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(flags);
                clipboard.setPrimaryClip(clip);
                OverlayDisplayContext.showToast(appContext, "Đã sao chép liên kết điều khiển.", Toast.LENGTH_SHORT);
            }
        });
        regen.setOnClickListener(view -> {
            int selected = selector.getSelectedItemPosition();
            if (selected < 0 || selected >= ids.size()) return;
            prefs.edit().putString(CODE_PREFIX + ids.get(selected), newRoomCode()).apply();
            OverlayDisplayContext.showToast(appContext,
                    "Đã đổi mã. Mã cũ hết hiệu lực khi phiên thường trực khởi động lại.", Toast.LENGTH_SHORT);
        });
        dialog.setOnDismissListener(ignored -> {
            main.removeCallbacks(refresh);
            FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appContext);
        });
        refresh.run();
    }
}
