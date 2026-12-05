package hieu9779.automate.core.ui.components.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * End (right in LTR) inset that top bars must reserve at the end of
 * their actions area because the HOST floats its own affordance over
 * the content's top-right corner, on the same row as the top bar.
 *
 * Provided by the in-VD Studio window (AutoMateStudioWindow), whose
 * ✕ close chip shares the top-bar row at the window's top-right:
 * bars pad their actions by this amount so no action — e.g. the
 * Builder top bar's Play All / Stop Test button, which the chip used
 * to cover completely — can ever sit under the host affordance.
 *
 * Defaults to 0.dp: hosts without an overlaid affordance reserve
 * nothing and their bars are unchanged.
 */
val LocalTopBarEndInset = staticCompositionLocalOf { 0.dp }
