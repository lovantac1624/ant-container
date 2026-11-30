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
import android.widget.CheckBox;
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
    private static final String PREFS = "web_control";
    private static final String LAST_SERVER = "server";
    private static final String CODE_PREFIX = "code_";
    private static final ExecutorService WORKER = LaunchDiagnostics.newNamedDaemonExecutor("WebControl", true);
    private static WebControlSession active;

    private WebControlDialog() {}

    private static String newRoomCode() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    /** Returns the region's standing room code, generating and storing one when asked. */
    private static String roomCodeFor(SharedPreferences prefs, int regionId, boolean create) {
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
        content.addView(key);

        CheckBox standing = new CheckBox(dialogContext);
        standing.setText("Chế độ thường trực — lên web nhập mã là vào");
        content.addView(standing);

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
                .setPositiveButton("Tạo liên kết", null)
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
                WebControlSession current = active;
                boolean busy = current != null && !current.finished;
                selector.setEnabled(!busy && !ids.isEmpty());
                server.setEnabled(!busy);
                key.setEnabled(!busy);
                standing.setEnabled(!busy);
                regen.setEnabled(!busy && !ids.isEmpty());
                int codePosition = selector.getSelectedItemPosition();
                if (codePosition >= 0 && codePosition < ids.size()) {
                    String code = roomCodeFor(prefs, ids.get(codePosition), false);
                    String label = code == null
                            ? "Mã truy cập của vùng: chưa có — bật chế độ thường trực để tạo mã."
                            : "Mã truy cập của vùng:\n" + code;
                    if (!label.contentEquals(codeLabel.getText())) codeLabel.setText(label);
                } else if (codeLabel.getText().length() > 0) {
                    codeLabel.setText("");
                }
                action.setText(busy ? "Dừng chia sẻ" : standing.isChecked() ? "Chia sẻ thường trực" : "Tạo liên kết");
                action.setEnabled(busy || !ids.isEmpty());
                copy.setVisibility(busy && current.link != null ? View.VISIBLE : View.GONE);
                if (busy) {
                    status.setText("Vùng " + current.regionId + " · " + current.status
                            + (current.roomCode != null
                                    ? "\nChế độ thường trực: mở trang web của máy chủ và nhập mã của vùng này để điều khiển."
                                    : current.link == null ? "" : "\nLiên kết chỉ cấp cho một trình duyệt và có hạn 15 phút."));
                } else if (ids.isEmpty()) {
                    status.setText("Mở một vùng ở chế độ màn ảo, sau đó quay lại đây.");
                } else if (current != null) {
                    status.setText(current.status);
                } else {
                    status.setText("Chọn vùng đang chạy mà bạn muốn chia sẻ.");
                }
                main.postDelayed(this, 300L);
            }
        };
        if (active != null) {
            int selected = ids.indexOf(active.regionId);
            if (selected >= 0) selector.setSelection(selected);
        }
        action.setOnClickListener(view -> {
            if (active != null && !active.finished) {
                active.stop("Đã dừng chia sẻ.");
                return;
            }
            int selected = selector.getSelectedItemPosition();
            if (selected < 0 || selected >= ids.size()) return;
            VirtualDisplayManager.Session display = VirtualDisplayManager.getSession(ids.get(selected));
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
            prefs.edit().putString(LAST_SERVER, address).apply();
            key.setText("");
            WebControlSession session = new WebControlSession(appContext, display, signaling);
            if (standing.isChecked()) session.setRoomCode(roomCodeFor(prefs, display.regionId, true));
            active = session;
            WORKER.execute(() -> session.run(publisherKey));
            main.removeCallbacks(refresh);
            refresh.run();
        });
        copy.setOnClickListener(view -> {
            String link = active == null ? null : active.link;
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
        standing.setOnCheckedChangeListener((button, checked) -> {
            int selected = selector.getSelectedItemPosition();
            if (checked && selected >= 0 && selected < ids.size()) roomCodeFor(prefs, ids.get(selected), true);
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
            key.setText("");
            FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appContext);
        });
        refresh.run();
    }
}
