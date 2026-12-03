package vn.antcontainer.automate

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import vn.antcontainer.virtualdisplay.PanelFocusLoanPolicy
import org.junit.Test

/**
 * The pure window-param decisions behind the in-window variable
 * panel's focus loan: the loan must engage in maximized windows too
 * (the 3606b37 grant no-oped there and the keyboard never showed),
 * survive the wholesale flag rewrites of maximize / un-maximize /
 * restore transitions, restore the mode-correct baseline on revoke,
 * and never let a re-applied grant overwrite the saved pre-grant
 * softInputMode with the loan's own value.
 */
class PanelFocusLoanPolicyTest {

    private val notFocusable = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    private val otherFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    @Test
    fun grant_clearsNotFocusable_preservesOtherFlags() {
        val result = PanelFocusLoanPolicy.flagsWithLoan(otherFlags or notFocusable)
        assertFalse(result and notFocusable != 0)
        assertEquals(otherFlags, result and otherFlags)
    }

    @Test
    fun revoke_windowed_restoresNotFocusable() {
        val result = PanelFocusLoanPolicy.flagsWithoutLoan(otherFlags, false, false)
        assertTrue(result and notFocusable != 0)
        assertEquals(otherFlags, result and otherFlags)
    }

    @Test
    fun revoke_maximized_keepsFocusableBaseline() {
        // A maximized window's baseline has no NOT_FOCUSABLE; putting
        // it back on revoke would break the fullscreen surface.
        val result = PanelFocusLoanPolicy.flagsWithoutLoan(otherFlags, true, false)
        assertFalse(result and notFocusable != 0)
    }

    @Test
    fun revoke_otherLoanOwnsFocus_leavesFlagsUntouched() {
        val windowed = PanelFocusLoanPolicy.flagsWithoutLoan(otherFlags, false, true)
        assertEquals(otherFlags, windowed)
        val maximized = PanelFocusLoanPolicy.flagsWithoutLoan(
            otherFlags or notFocusable, true, true)
        assertEquals(otherFlags or notFocusable, maximized)
    }

    @Test
    fun modeRewrite_unmaximizeWithLoan_reappliesFocusable() {
        // Un-maximize rewrites the params with NOT_FOCUSABLE set; an
        // active loan must clear it again or the panel goes dead.
        val rewritten = otherFlags or notFocusable
        val result = PanelFocusLoanPolicy.flagsAfterModeRewrite(rewritten, false, true, false)
        assertFalse(result and notFocusable != 0)
    }

    @Test
    fun modeRewrite_unmaximizeWithoutLoan_restoresNotFocusable() {
        val rewritten = otherFlags or notFocusable
        val result = PanelFocusLoanPolicy.flagsAfterModeRewrite(rewritten, false, false, false)
        assertTrue(result and notFocusable != 0)
    }

    @Test
    fun modeRewrite_maximizeWithLoan_staysFocusable() {
        val rewritten = otherFlags // maximized rewrite has no NOT_FOCUSABLE
        val result = PanelFocusLoanPolicy.flagsAfterModeRewrite(rewritten, true, true, false)
        assertFalse(result and notFocusable != 0)
    }

    @Test
    fun modeRewrite_restoreWindowedWithLoan_reappliesFocusable() {
        // Restore-from-minimized rewrites with NOT_FOCUSABLE (and had
        // masked the loan while minimized); the loan wins on top.
        val rewritten = otherFlags or notFocusable or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val result = PanelFocusLoanPolicy.flagsAfterModeRewrite(rewritten, false, true, false)
        assertFalse(result and notFocusable != 0)
    }

    @Test
    fun grantSoftInputMode_showsKeyboardWithoutResizing() {
        val mode = PanelFocusLoanPolicy.GRANT_SOFT_INPUT_MODE
        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE,
            mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE)
        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
            mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
    }

    @Test
    fun savedSoftInput_firstGrantSavesCurrent() {
        assertEquals(
            0,
            PanelFocusLoanPolicy.savedSoftInputOnGrant(
                PanelFocusLoanPolicy.NO_SAVED_SOFT_INPUT_MODE, 0))
        assertEquals(
            0x30,
            PanelFocusLoanPolicy.savedSoftInputOnGrant(
                PanelFocusLoanPolicy.NO_SAVED_SOFT_INPUT_MODE, 0x30))
    }

    @Test
    fun savedSoftInput_reapplyKeepsOriginal_notLoanValue() {
        // After the first grant the params carry GRANT_SOFT_INPUT_MODE;
        // a re-apply (mode transition) must keep the ORIGINAL saved
        // value, or revoke would restore the loan mode itself.
        val saved = PanelFocusLoanPolicy.savedSoftInputOnGrant(
            PanelFocusLoanPolicy.NO_SAVED_SOFT_INPUT_MODE, 0)
        val afterReapply = PanelFocusLoanPolicy.savedSoftInputOnGrant(
            saved, PanelFocusLoanPolicy.GRANT_SOFT_INPUT_MODE)
        assertEquals(0, afterReapply)
    }
}
