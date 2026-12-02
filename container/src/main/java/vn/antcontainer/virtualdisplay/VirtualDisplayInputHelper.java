package vn.antcontainer.virtualdisplay;

import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Hỗ trợ hiển thị bàn phím ảo (IME) và gửi văn bản/phím vào VirtualDisplay.
 * Giải quyết triệt để việc hệ thống Android không tự động bật IME trên VirtualDisplay.
 */
public final class VirtualDisplayInputHelper {
    private static FrameLayout sCurrentInputView = null;

    public interface TextSender {
        void send(String text, boolean sendEnter);
    }

    private VirtualDisplayInputHelper() {}

    public static void show(Context context, int regionId, VirtualDisplayTouchBridge.Client bridge, int displayId) {
        show(context, regionId, (text, sendEnter) -> {
            if (bridge != null && bridge.isConnected()) {
                bridge.sendText(text, sendEnter);
            } else if (displayId > 0 && LocalAdbClient.getInstance().isConnected()) {
                LocalAdbClient.getInstance().inputText(displayId, text, sendEnter);
            }
        });
    }

    public static void show(Context context, int regionId, TextSender sender) {
        new Handler(Looper.getMainLooper()).post(() -> doShow(context, regionId, sender));
    }

    @SuppressWarnings("deprecation")
    private static void doShow(Context context, int regionId, TextSender sender) {
        dismiss(context);

        Context overlayCtx = vn.antcontainer.OverlayDisplayContext.forDefaultDisplay(context);
        WindowManager wm = (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;

        float density = overlayCtx.getResources().getDisplayMetrics().density;
        DisplayMetrics dm = overlayCtx.getResources().getDisplayMetrics();

        FrameLayout overlay = new FrameLayout(overlayCtx);
        sCurrentInputView = overlay;

        // Khung thẻ nhập liệu
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(12 * density);
        card.setPadding(pad, pad, pad, pad);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#0F172A")); // Slate 900
        cardBg.setCornerRadius(12 * density);
        cardBg.setStroke(Math.round(1.5f * density), Color.parseColor("#38BDF8")); // Cyan viền
        card.setBackground(cardBg);

        // Hàng tiêu đề
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("⌨ Nhập chữ vào Game (Vùng " + regionId + ")");
        title.setTextColor(Color.parseColor("#38BDF8"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(context);
        btnClose.setText("✕");
        btnClose.setTextColor(Color.parseColor("#EF4444"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        btnClose.setPadding(Math.round(8 * density), 0, Math.round(4 * density), 0);
        btnClose.setOnClickListener(v -> dismiss(context));
        header.addView(btnClose);
        card.addView(header);

        // Ô nhập văn bản
        EditText input = new EditText(context);
        input.setHint("Nhập tin nhắn, mã quà, nội dung cần gửi...");
        input.setHintTextColor(Color.parseColor("#64748B"));
        input.setTextColor(Color.WHITE);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        int editPad = Math.round(10 * density);
        input.setPadding(editPad, editPad, editPad, editPad);
        input.setMaxLines(3);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        GradientDrawable editBg = new GradientDrawable();
        editBg.setColor(Color.parseColor("#1E293B"));
        editBg.setCornerRadius(8 * density);
        input.setBackground(editBg);

        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editLp.topMargin = Math.round(8 * density);
        editLp.bottomMargin = Math.round(8 * density);
        card.addView(input, editLp);

        // Hàng thao tác dưới: checkbox enter + Dán + Gửi
        LinearLayout bottomRow = new LinearLayout(context);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);

        CheckBox cbEnter = new CheckBox(context);
        cbEnter.setText("Kèm Enter");
        cbEnter.setTextColor(Color.parseColor("#94A3B8"));
        cbEnter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        cbEnter.setChecked(true);
        bottomRow.addView(cbEnter, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Nút Dán
        TextView btnPaste = new TextView(context);
        btnPaste.setText("📋 Dán");
        btnPaste.setTextColor(Color.parseColor("#FBBF24"));
        btnPaste.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnPaste.setPadding(Math.round(8 * density), Math.round(6 * density), Math.round(8 * density), Math.round(6 * density));
        btnPaste.setOnClickListener(v -> {
            try {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence clipText = cm.getPrimaryClip().getItemAt(0).getText();
                    if (clipText != null) {
                        input.append(clipText);
                    }
                }
            } catch (Throwable error) {
                recordHelperFailure("paste-read", error);
            }
        });
        bottomRow.addView(btnPaste);

        // Nút Gửi
        TextView btnSend = new TextView(context);
        btnSend.setText("Gửi ➔");
        btnSend.setTextColor(Color.WHITE);
        btnSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btnSend.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        int btnPadH = Math.round(14 * density);
        int btnPadV = Math.round(6 * density);
        btnSend.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);

        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setColor(Color.parseColor("#0284C7"));
        sendBg.setCornerRadius(6 * density);
        btnSend.setBackground(sendBg);

        Runnable doSend = () -> {
            String text = input.getText().toString();
            if (text.isEmpty()) {
                if (cbEnter.isChecked() && sender != null) {
                    sender.send("", true);
                }
            } else if (sender != null) {
                sender.send(text, cbEnter.isChecked());
            }
            dismiss(context);
        };

        btnSend.setOnClickListener(v -> doSend.run());
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_UP)) {
                doSend.run();
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = Math.round(8 * density);
        bottomRow.addView(btnSend, sendLp);

        card.addView(bottomRow);

        int cardW = Math.min(Math.round(dm.widthPixels * 0.95f), Math.round(420 * density));
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        cardLp.bottomMargin = Math.round(16 * density);
        overlay.addView(card, cardLp);

        int windowType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE;

        overlay.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_OUTSIDE) {
                dismiss(context);
                return true;
            }
            return false;
        });

        try {
            wm.addView(overlay, lp);
            input.requestFocus();
            input.postDelayed(() -> {
                InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            }, 100);
        } catch (Throwable t) {
            LaunchDiagnostics.record("VDInputHelper show error: " + t.getMessage());
        }
    }

    public static void dismiss(Context context) {
        if (sCurrentInputView == null) return;
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(sCurrentInputView.getWindowToken(), 0);
            }
            WindowManager wm = vn.antcontainer.OverlayDisplayContext.getWindowManager(context);
            if (wm != null && sCurrentInputView.isAttachedToWindow()) {
                wm.removeViewImmediate(sCurrentInputView);
            }
        } catch (Throwable error) {
            recordHelperFailure("dismiss", error);
        }
        sCurrentInputView = null;
    }

    // These two spots used to swallow failures whole, leaving touch
    // problems with no trace in the diagnostics log (the project
    // rule everywhere else). Throttled to one line a minute.
    private static long sLastFailureLogMs;

    private static void recordHelperFailure(String what, Throwable error) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastFailureLogMs < 60_000L) return;
        sLastFailureLogMs = now;
        LaunchDiagnostics.record("InputHelper " + what + " failed: " + error);
    }
}
