package vn.antcontainer.virtualdisplay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import vn.antcontainer.ContainerApplication;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Cửa sổ nhận phím ảo Android (Gboard / Samsung Keyboard / Laban Key)
 * trong suốt 100%, kết nối trực tiếp với game trong VirtualDisplay.
 * Không hộp thoại, không thẻ chắn màn hình.
 * Chạm ra ngoài vùng nhập hoặc bấm Huỷ (✕) / Back sẽ lập tức ẩn bàn phím và đóng cửa sổ.
 */
public final class VirtualDisplayInputActivity extends Activity {
    public static final String EXTRA_REGION = "extra_region";
    private int regionId;
    private EditText editInput;
    private View inputBar;

    public static void launch(Context context, int regionId) {
        if (context == null || regionId <= 0) return;
        Intent intent = new Intent(context, VirtualDisplayInputActivity.class);
        intent.putExtra(EXTRA_REGION, regionId);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        configureSoftInputResize();
        regionId = getIntent().getIntExtra(EXTRA_REGION, 1);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::hideKeyboardAndFinish
            );
        }

        float density = getResources().getDisplayMetrics().density;

        // Nền ngoài 100% trong suốt: nhìn xuyên thấu game phía sau.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setClickable(true);
        root.setFocusable(true);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int imeHeight = insets.getInsets(WindowInsets.Type.ime()).bottom;
                VirtualDisplayOverlayWindow.onImeVisibilityChanged(regionId, imeHeight);
                return insets;
            });
        }

        // Thanh nhập tin nhắn siêu mỏng (1 dòng) nằm sát ngay trên đỉnh bàn phím ảo
        LinearLayout bar = new LinearLayout(this);
        this.inputBar = bar;
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Math.round(10 * density);
        int padV = Math.round(4 * density);
        bar.setPadding(padH, padV, padH, padV);

        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor("#E60F172A")); // Slate 900 kính mờ
        barBg.setCornerRadius(10 * density);
        barBg.setStroke(Math.max(1, Math.round(1.5f * density)), Color.parseColor("#38BDF8")); // Cyan viền
        bar.setBackground(barBg);
        bar.setOnTouchListener((v, e) -> true); // Chạm trong thanh thì không đóng

        TextView tvIcon = new TextView(this);
        tvIcon.setText("⌨ ");
        tvIcon.setTextColor(Color.parseColor("#38BDF8"));
        tvIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bar.addView(tvIcon);

        editInput = new EditText(this);
        editInput.setHint("Nhập nội dung trò chuyện...");
        editInput.setHintTextColor(Color.parseColor("#64748B"));
        editInput.setTextColor(Color.WHITE);
        editInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        editInput.setBackground(null);
        editInput.setSingleLine(true);
        editInput.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editInput.setInputType(InputType.TYPE_CLASS_TEXT);
        editInput.setPadding(Math.round(4 * density), Math.round(6 * density), Math.round(4 * density), Math.round(6 * density));
        bar.addView(editInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnSend = new TextView(this);
        btnSend.setText("Gửi ➔");
        btnSend.setTextColor(Color.WHITE);
        btnSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnSend.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        int btnPadH = Math.round(12 * density);
        int btnPadV = Math.round(6 * density);
        btnSend.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);

        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setColor(Color.parseColor("#0284C7"));
        sendBg.setCornerRadius(6 * density);
        btnSend.setBackground(sendBg);
        btnSend.setOnClickListener(v -> doSendAndFinish());
        bar.addView(btnSend);

        // Nút đóng nhanh ✕ trên thanh nhập
        TextView btnClose = new TextView(this);
        btnClose.setText("✕");
        btnClose.setTextColor(Color.parseColor("#94A3B8"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btnClose.setGravity(Gravity.CENTER);
        int padClose = Math.round(6 * density);
        btnClose.setPadding(padClose, padClose, padClose, padClose);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = Math.round(6 * density);
        btnClose.setLayoutParams(closeLp);
        btnClose.setOnClickListener(v -> hideKeyboardAndFinish());
        bar.addView(btnClose);

        editInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_UP)) {
                doSendAndFinish();
                return true;
            }
            return false;
        });

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        barLp.leftMargin = Math.round(8 * density);
        barLp.rightMargin = Math.round(8 * density);
        barLp.bottomMargin = Math.round(4 * density);
        root.addView(bar, barLp);

        setContentView(root);
        showKeyboard();
    }

    @SuppressWarnings("deprecation")
    private void configureSoftInputResize() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(true);
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        } else {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            if (inputBar != null) {
                int[] loc = new int[2];
                inputBar.getLocationOnScreen(loc);
                int left = loc[0];
                int top = loc[1];
                int right = left + inputBar.getWidth();
                int bottom = top + inputBar.getHeight();
                float x = ev.getRawX();
                float y = ev.getRawY();
                // Chạm ra khỏi thanh nhập (bấm vào khoảng trống, game phía trên, v.v.)
                if (x < left || x > right || y < top || y > bottom) {
                    hideKeyboardAndFinish();
                    return true;
                }
            } else {
                hideKeyboardAndFinish();
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_OUTSIDE) {
            hideKeyboardAndFinish();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            hideKeyboardAndFinish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        regionId = intent.getIntExtra(EXTRA_REGION, regionId);
        showKeyboard();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            showKeyboard();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        hideKeyboardAndFinish();
    }

    private void showKeyboard() {
        if (editInput == null || isFinishing() || isDestroyed()) return;
        editInput.setFocusable(true);
        editInput.setFocusableInTouchMode(true);
        editInput.requestFocus();

        requestImeVisible();

        editInput.post(() -> {
            if (!isFinishing() && !isDestroyed()) {
                requestImeVisible();
            }
        });

        editInput.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                requestImeVisible();
            }
        }, 120L);
    }

    private void requestImeVisible() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.show(WindowInsets.Type.ime());
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_ime_show_insets",
                        "WindowInsetsController.show(ime) failed: " + t.getClass().getSimpleName(),
                        5_000L);
            }
        }
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && editInput != null) {
                imm.showSoftInput(editInput, InputMethodManager.SHOW_IMPLICIT);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_ime_show_imm",
                    "InputMethodManager.showSoftInput failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
    }

    private void doSendAndFinish() {
        String text = (editInput != null && editInput.getText() != null)
                ? editInput.getText().toString() : "";
        if (!text.isEmpty()) {
            VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(regionId);
            VirtualDisplayTouchBridge.Client bridge = (win != null) ? win.getTouchBridge() : null;
            int displayId = (win != null) ? win.getDisplayId() : VirtualDisplayManager.getDisplayId(regionId);

            // Ưu tiên TouchBridge (hỗ trợ đầy đủ Unicode/tiếng Việt) và chỉ fallback sang ADB khi bridge chưa nối,
            // tránh gửi đúp cùng một đoạn text hai lần.
            if (bridge != null && bridge.isConnected()) {
                bridge.sendText(text, true);
            } else if (displayId > 0 && LocalAdbClient.getInstance().isConnected()) {
                LocalAdbClient.getInstance().inputText(displayId, text, true);
            }
        }
        hideKeyboardAndFinish();
    }

    private void hideKeyboardAndFinish() {
        ContainerApplication.markInputDismissed();
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                View focused = getCurrentFocus();
                android.os.IBinder token = (focused != null) ? focused.getWindowToken() :
                        (editInput != null ? editInput.getWindowToken() : null);
                if (token != null) {
                    imm.hideSoftInputFromWindow(token, 0);
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.ime());
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_ime_hide",
                    "Hide IME failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
        finish();
        disableCloseTransition();
    }

    @SuppressWarnings("deprecation")
    private void disableCloseTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onDestroy() {
        VirtualDisplayOverlayWindow.onImeVisibilityChanged(regionId, 0);
        super.onDestroy();
    }
}
