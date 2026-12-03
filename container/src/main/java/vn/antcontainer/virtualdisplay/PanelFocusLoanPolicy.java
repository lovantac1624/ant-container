package vn.antcontainer.virtualdisplay;

import android.view.WindowManager;

/**
 * Pure window-param decisions for the AutoMate variable panel's focus
 * loan (see {@code VirtualDisplayOverlayWindow.setAutoMatePanelFocusNeeded}).
 *
 * While the execution overlay's runtime-variable panel is hosted inside
 * a Virtual Display window, that window must be able to take the soft
 * keyboard. The loan therefore (a) clears FLAG_NOT_FOCUSABLE in EVERY
 * window mode — a maximized window's baseline happens to be focusable
 * already, but its softInputMode still has to ask the IME to show, so
 * the loan must engage there too — and (b) applies a softInputMode
 * that shows the keyboard without resizing or panning the VD window's
 * content (the IME overlays the screen instead).
 *
 * Window-mode transitions (maximize / un-maximize / restore from
 * minimized) rewrite the window params' flags wholesale in
 * {@link VirtualDisplayWindowState}; {@link #flagsAfterModeRewrite}
 * is what the window re-applies on top of the rewritten params so the
 * loan survives those transitions in both directions, and a revoke
 * after them still lands on the mode's correct baseline.
 *
 * All methods are pure int arithmetic on WindowManager constants so
 * the decisions are unit-testable without a device.
 */
public final class PanelFocusLoanPolicy {

    /** Sentinel for "no pre-grant softInputMode saved" (real values are &gt;= 0). */
    public static final int NO_SAVED_SOFT_INPUT_MODE = -1;

    /**
     * softInputMode applied for the duration of the loan: the keyboard
     * becomes visible when input starts, and the window's content is
     * neither resized nor panned for it (the IME draws over the
     * overlay window, as it does over the system execution overlay).
     */
    public static final int GRANT_SOFT_INPUT_MODE =
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;

    private PanelFocusLoanPolicy() {
    }

    /** Flags while the loan is active: focusable in every window mode. */
    public static int flagsWithLoan(int flags) {
        return flags & ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    }

    /**
     * Flags once the loan is handed back. A windowed window returns to
     * its deliberately non-focusable idle state; a maximized window's
     * baseline is focusable and stays so (restoring the flag there
     * would break the fullscreen surface). When another loan (key
     * focus, inline IME) currently owns the window's focus, the flags
     * are exactly what that loan dictates and are left untouched.
     */
    public static int flagsWithoutLoan(int flags, boolean maximized, boolean otherLoanOwnsFocus) {
        if (otherLoanOwnsFocus) {
            return flags;
        }
        if (maximized) {
            return flags & ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        return flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    }

    /**
     * Flags after a window-mode transition rewrote them wholesale:
     * the mode's own baseline, with the loan re-applied on top while
     * a focus need is active.
     */
    public static int flagsAfterModeRewrite(
            int rewrittenFlags, boolean maximized, boolean loanActive, boolean otherLoanOwnsFocus) {
        return loanActive
                ? flagsWithLoan(rewrittenFlags)
                : flagsWithoutLoan(rewrittenFlags, maximized, otherLoanOwnsFocus);
    }

    /**
     * The pre-grant softInputMode to remember at grant time. A grant
     * that is re-applied (e.g. after a mode transition) must NOT
     * overwrite the original with the loan's own value, or the revoke
     * would "restore" the loan mode instead of the true original.
     */
    public static int savedSoftInputOnGrant(int alreadySaved, int currentSoftInputMode) {
        return alreadySaved != NO_SAVED_SOFT_INPUT_MODE ? alreadySaved : currentSoftInputMode;
    }
}
