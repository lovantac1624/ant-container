package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.IBinder;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;

import vn.antcontainer.LaunchDiagnostics;

/**
 * Cầu nối bàn phím ảo (Gboard / IME hệ thống) vô hình (0 giao diện trung gian) nhúng vào
 * cửa sổ {@link VirtualDisplayOverlayWindow} và {@link RegionFullscreenActivity}.
 *
 * <p>Trên Android 14 không root, {@code DisplayContent.getImePolicy()} khóa cứng màn hình ảo
 * untrusted về {@code DISPLAY_IME_POLICY_FALLBACK_DISPLAY}, nên hệ thống không vẽ trực tiếp
 * Surface của Gboard vào trong {@code VirtualDisplay}. Lớp này dùng một {@link EditText}
 * trong suốt 1×1 px để bật thẳng Gboard (không hiện thanh nhập hay nút Gửi trung gian) và
 * đồng bộ từng ký tự / dấu Telex / xóa / dán / Enter theo thời gian thực vào ô nhập gốc của game.
 */
final class VirtualDisplayInlineInputBar {

    interface Callbacks {
        void onTextDelta(int deleteBeforeCursor, String insertText);
        void onSubmit(String fullBufferedText);
        void onDismissRequested();
    }

    static final class TextDelta {
        final int deleteBeforeCursor;
        final String insertText;

        TextDelta(int deleteBeforeCursor, String insertText) {
            this.deleteBeforeCursor = Math.max(0, deleteBeforeCursor);
            this.insertText = (insertText != null) ? insertText : "";
        }

        boolean isEmpty() {
            return deleteBeforeCursor == 0 && insertText.isEmpty();
        }
    }

    private interface OverflowDeleteListener {
        void onDeleteBefore(int count);
    }

    private static final class DirectImeEditText extends EditText {
        private Runnable onBackPreIme;
        private Runnable onWindowFocused;
        private Runnable onWindowFocusLost;
        private OverflowDeleteListener onOverflowDelete;
        private Runnable onInputConnectionCreated;

        DirectImeEditText(Context context) {
            super(context);
        }

        void setOnBackPreIme(Runnable callback) {
            this.onBackPreIme = callback;
        }

        void setOnWindowFocused(Runnable callback) {
            this.onWindowFocused = callback;
        }

        void setOnWindowFocusLost(Runnable callback) {
            this.onWindowFocusLost = callback;
        }

        void setOnOverflowDelete(OverflowDeleteListener listener) {
            this.onOverflowDelete = listener;
        }

        void setOnInputConnectionCreated(Runnable callback) {
            this.onInputConnectionCreated = callback;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            // View ẩn 2×2 px không bao giờ được chặn chạm của game
            return false;
        }

        @Override
        public void onWindowFocusChanged(boolean hasWindowFocus) {
            super.onWindowFocusChanged(hasWindowFocus);
            if (hasWindowFocus) {
                if (onWindowFocused != null) {
                    onWindowFocused.run();
                }
            } else if (onWindowFocusLost != null) {
                onWindowFocusLost.run();
            }
        }

        @Override
        public boolean onKeyPreIme(int keyCode, KeyEvent event) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event != null && event.getAction() == KeyEvent.ACTION_UP && onBackPreIme != null) {
                    onBackPreIme.run();
                }
                return true;
            }
            return super.onKeyPreIme(keyCode, event);
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
            InputConnection base = super.onCreateInputConnection(outAttrs);
            if (base == null) {
                return null;
            }
            if (onInputConnectionCreated != null) {
                onInputConnectionCreated.run();
            }
            return new InputConnectionWrapper(base, true) {
                @Override
                public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                    int before = Math.max(0, beforeLength);
                    if (before > 0) {
                        int selStart = getSelectionStart();
                        int available = (selStart >= 0) ? selStart : length();
                        if (available <= 0) {
                            if (onOverflowDelete != null) {
                                onOverflowDelete.onDeleteBefore(before);
                            }
                            return true;
                        }
                        boolean handled = super.deleteSurroundingText(beforeLength, afterLength);
                        if (before > available && onOverflowDelete != null) {
                            onOverflowDelete.onDeleteBefore(before - available);
                        }
                        return handled;
                    }
                    return super.deleteSurroundingText(beforeLength, afterLength);
                }

                @Override
                public boolean sendKeyEvent(KeyEvent event) {
                    if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_DEL) {
                        if (length() == 0) {
                            if (event.getAction() == KeyEvent.ACTION_DOWN && onOverflowDelete != null) {
                                onOverflowDelete.onDeleteBefore(1);
                            }
                            return true;
                        }
                    }
                    return super.sendKeyEvent(event);
                }
            };
        }
    }

    private final Context context;
    private final Callbacks callbacks;
    private final DirectImeEditText proxyInput;
    private boolean visible = false;
    private boolean imeSeenVisible = false;
    private boolean windowFocusSeen = false;
    private boolean suppressTextSync = false;
    private String lastSyncedText = "";
    private final Runnable pendingFocusLossDismiss;

    VirtualDisplayInlineInputBar(Context context, float density, Callbacks callbacks) {
        this.context = context;
        this.callbacks = callbacks;

        proxyInput = new DirectImeEditText(context);
        // Dùng alpha > 0 cùng màu trong suốt hoàn toàn để tránh bộ lọc view alpha==0 trên HyperOS/OEM
        proxyInput.setAlpha(0.01f);
        proxyInput.setBackground(null);
        proxyInput.setCursorVisible(false);
        proxyInput.setTextColor(Color.TRANSPARENT);
        proxyInput.setHighlightColor(Color.TRANSPARENT);
        proxyInput.setPadding(0, 0, 0, 0);
        proxyInput.setSingleLine(true);
        proxyInput.setClickable(false);
        proxyInput.setLongClickable(false);
        proxyInput.setFocusable(false);
        proxyInput.setFocusableInTouchMode(false);
        proxyInput.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        proxyInput.setInputType(InputType.TYPE_CLASS_TEXT);

        pendingFocusLossDismiss = () -> {
            if (shouldDismissOnWindowFocusLost(visible, windowFocusSeen, proxyInput.hasWindowFocus())) {
                if (callbacks != null) {
                    callbacks.onDismissRequested();
                }
            }
        };

        proxyInput.setOnBackPreIme(() -> {
            if (callbacks != null) {
                callbacks.onDismissRequested();
            }
        });
        proxyInput.setOnWindowFocused(() -> {
            proxyInput.removeCallbacks(pendingFocusLossDismiss);
            if (visible) {
                windowFocusSeen = true;
                if (shouldRetryImeBind(visible, true, imeSeenVisible, isImeActiveForProxy())) {
                    proxyInput.requestFocus();
                    boolean shown = requestImeShow(true);
                    LaunchDiagnostics.recordThrottled(
                            "direct_ime_focus_bind",
                            "Direct IME bound on window focus: immShown=" + shown
                                    + "; immActive=" + isImeActiveForProxy()
                                    + "; imeSeen=" + imeSeenVisible,
                            1_000L);
                }
            }
        });
        proxyInput.setOnWindowFocusLost(() -> {
            if (visible && windowFocusSeen) {
                proxyInput.removeCallbacks(pendingFocusLossDismiss);
                proxyInput.postDelayed(pendingFocusLossDismiss, 120L);
            }
        });
        proxyInput.setOnInputConnectionCreated(() -> LaunchDiagnostics.recordThrottled(
                "direct_ime_ic",
                "Direct IME InputConnection active: hasWinFocus=" + proxyInput.hasWindowFocus()
                        + "; visible=" + visible,
                2_000L));
        proxyInput.setOnOverflowDelete(count -> {
            if (visible && count > 0 && callbacks != null) {
                callbacks.onTextDelta(count, "");
            }
        });
        proxyInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressTextSync || !visible) {
                    return;
                }
                String current = (s != null) ? s.toString() : "";
                TextDelta delta = computeTextDelta(lastSyncedText, current);
                lastSyncedText = current;
                if (!delta.isEmpty() && callbacks != null) {
                    callbacks.onTextDelta(delta.deleteBeforeCursor, delta.insertText);
                }
            }
        });
        proxyInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean isAction = actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_SEARCH;
            boolean isEnterUp = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (isAction || isEnterUp) {
                dispatchSubmit();
                return true;
            }
            return false;
        });
    }

    View getView() {
        return proxyInput;
    }

    boolean isVisible() {
        return visible;
    }

    void attachTo(FrameLayout container) {
        if (container == null || proxyInput.getParent() != null) return;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(2, 2, Gravity.TOP | Gravity.START);
        container.addView(proxyInput, lp);
    }

    void show(int containerWidthPx) {
        boolean alreadyActive = visible;
        visible = true;
        proxyInput.removeCallbacks(pendingFocusLossDismiss);
        proxyInput.setFocusable(true);
        proxyInput.setFocusableInTouchMode(true);
        boolean hasWinFocus = proxyInput.hasWindowFocus();
        if (!alreadyActive) {
            imeSeenVisible = false;
            windowFocusSeen = hasWinFocus;
            resetBufferQuietly();
        } else if (hasWinFocus) {
            windowFocusSeen = true;
        }
        boolean focused = proxyInput.requestFocus();
        // Chỉ gọi showSoftInput/controller.show ngay khi cửa sổ đã thực sự có window focus.
        // Nếu cửa sổ vừa bỏ FLAG_NOT_FOCUSABLE qua updateViewLayout (bất đồng bộ), chờ callback
        // onWindowFocusChanged(true) hoặc các nhịp retry gắn lại InputConnection đúng lúc.
        boolean shown = hasWinFocus && requestImeShow(true);
        LaunchDiagnostics.record("Direct IME show requested: alreadyActive=" + alreadyActive
                + "; hasWinFocus=" + hasWinFocus
                + "; focused=" + focused
                + "; immShown=" + shown
                + "; immActive=" + isImeActiveForProxy());
        scheduleRetryImeBind(0L);
        scheduleRetryImeBind(80L);
        scheduleRetryImeBind(200L);
        scheduleRetryImeBind(400L);
    }

    private void scheduleRetryImeBind(long delayMs) {
        Runnable task = () -> {
            if (!visible) return;
            boolean hasFocus = proxyInput.hasWindowFocus();
            if (hasFocus) {
                windowFocusSeen = true;
            }
            if (shouldRetryImeBind(visible, hasFocus, imeSeenVisible, isImeActiveForProxy())) {
                proxyInput.requestFocus();
                requestImeShow(true);
            }
        };
        if (delayMs <= 0L) {
            proxyInput.post(task);
        } else {
            proxyInput.postDelayed(task, delayMs);
        }
    }

    void hide() {
        if (!visible) {
            return;
        }
        visible = false;
        imeSeenVisible = false;
        windowFocusSeen = false;
        proxyInput.removeCallbacks(pendingFocusLossDismiss);
        requestImeHide();
        proxyInput.clearFocus();
        proxyInput.setFocusable(false);
        proxyInput.setFocusableInTouchMode(false);
        resetBufferQuietly();
    }

    /**
     * Theo dõi trạng thái ẩn/hiện thực của Gboard qua {@code WindowInsets.isVisible(Type.ime())}
     * (không dùng {@code insets.bottom > 0} vì khi cửa sổ tự nâng/co lên phía trên Gboard,
     * phần giao nhau với IME sẽ về 0 dù Gboard vẫn đang mở).
     */
    boolean onImeVisibilityChanged(boolean imeVisible) {
        if (!visible) return false;
        boolean dismiss = shouldDismissOnImeTransition(visible, imeSeenVisible, imeVisible);
        if (imeVisible) {
            imeSeenVisible = true;
            if (proxyInput.hasWindowFocus() && !isImeActiveForProxy()) {
                proxyInput.requestFocus();
                requestImeShow(true);
            }
        }
        return dismiss;
    }

    static boolean shouldDismissOnImeTransition(boolean active, boolean imeSeenVisible, boolean imeVisibleNow) {
        return active && imeSeenVisible && !imeVisibleNow;
    }

    static boolean shouldRetryImeBind(
            boolean active,
            boolean hasWindowFocus,
            boolean imeSeenVisible,
            boolean immActiveForProxy
    ) {
        return active && hasWindowFocus && (!imeSeenVisible || !immActiveForProxy);
    }

    static boolean shouldDismissOnWindowFocusLost(
            boolean active,
            boolean windowFocusSeen,
            boolean hasWindowFocusNow
    ) {
        return active && windowFocusSeen && !hasWindowFocusNow;
    }

    private boolean isImeActiveForProxy() {
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            return imm != null && imm.isActive(proxyInput);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Tính delta tối thiểu {@code (deleteBeforeCursor, insertText)} để biến đổi chuỗi
     * {@code previous} thành {@code current}, bảo toàn ranh giới UTF-16 surrogate pair
     * cho emoji và hỗ trợ đầy đủ bộ gõ Telex/VNI tiếng Việt.
     */
    static TextDelta computeTextDelta(String previous, String current) {
        String prev = (previous != null) ? previous : "";
        String curr = (current != null) ? current : "";
        int minLen = Math.min(prev.length(), curr.length());
        int prefix = 0;
        while (prefix < minLen && prev.charAt(prefix) == curr.charAt(prefix)) {
            prefix++;
        }
        // Không cắt giữa cặp high/low surrogate UTF-16 (tránh tách đôi emoji thành byte UTF-8 hỏng)
        if (prefix > 0) {
            boolean prevHigh = prefix <= prev.length() && Character.isHighSurrogate(prev.charAt(prefix - 1));
            boolean currHigh = prefix <= curr.length() && Character.isHighSurrogate(curr.charAt(prefix - 1));
            if (prevHigh || currHigh) {
                prefix--;
            }
        }
        int deleteCount = prev.length() - prefix;
        String insert = curr.substring(prefix);
        return new TextDelta(deleteCount, insert);
    }

    /**
     * Tính vị trí và chiều cao tạm thời {@code [newY, newHeight]} cho cửa sổ nổi khi Gboard mở,
     * đảm bảo phần đáy màn ảo (nơi đặt ô chat gốc của game) luôn nằm phía trên Gboard.
     */
    static int[] computeWindowBoundsAboveIme(
            int windowY,
            int windowHeight,
            int screenHeight,
            int imeHeight,
            int minVisibleHeight
    ) {
        if (imeHeight <= 0 || screenHeight <= 0 || windowHeight <= 0) {
            return new int[]{windowY, windowHeight};
        }
        int availableHeight = Math.max(0, screenHeight - imeHeight);
        if (windowY + windowHeight <= availableHeight) {
            return new int[]{windowY, windowHeight};
        }
        if (windowHeight <= availableHeight) {
            return new int[]{Math.max(0, availableHeight - windowHeight), windowHeight};
        }
        int safeMin = Math.max(1, Math.min(windowHeight, minVisibleHeight));
        int newHeight = Math.max(safeMin, availableHeight);
        return new int[]{0, Math.min(windowHeight, newHeight)};
    }

    private void resetBufferQuietly() {
        suppressTextSync = true;
        try {
            lastSyncedText = "";
            proxyInput.setText("");
        } finally {
            suppressTextSync = false;
        }
    }

    private void dispatchSubmit() {
        String buffered = (proxyInput.getText() != null) ? proxyInput.getText().toString() : "";
        if (callbacks != null) {
            callbacks.onSubmit(buffered);
        }
    }

    private boolean requestImeShow(boolean restartInput) {
        boolean immShown = false;
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                if (restartInput) {
                    // Ép InputMethodManager gắn lại mServedView = proxyInput ngay cả khi cửa sổ toàn màn hình đã có focus sẵn
                    imm.restartInput(proxyInput);
                }
                // Dùng cờ 0 (explicit show) thay vì SHOW_IMPLICIT để Android 14 / HyperOS không bỏ qua trong chế độ toàn màn hình
                immShown = imm.showSoftInput(proxyInput, 0);
                if (!immShown) {
                    immShown = imm.showSoftInput(proxyInput, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "inline_ime_show_imm",
                    "Direct IME showSoftInput failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && proxyInput.hasWindowFocus()) {
            try {
                WindowInsetsController controller = proxyInput.getWindowInsetsController();
                if (controller != null) {
                    controller.show(WindowInsets.Type.ime());
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "inline_ime_show_ctrl",
                        "Direct IME controller.show failed: " + t.getClass().getSimpleName(),
                        5_000L);
            }
        }
        return immShown;
    }

    private void requestImeHide() {
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            IBinder token = proxyInput.getWindowToken();
            if (imm != null && token != null) {
                imm.hideSoftInputFromWindow(token, 0);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "inline_ime_hide_imm",
                    "Direct IME hideSoftInput failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                WindowInsetsController controller = proxyInput.getWindowInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.ime());
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "inline_ime_hide_ctrl",
                        "Direct IME controller.hide failed: " + t.getClass().getSimpleName(),
                        5_000L);
            }
        }
    }
}
