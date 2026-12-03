package vn.antcontainer.automate

import androidx.compose.ui.unit.Density
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow

/**
 * The Virtual Display's logical width in dp: the VD is
 * [VirtualDisplayOverlayWindow.VIRTUAL_WIDTH] px at
 * [VirtualDisplayOverlayWindow.VIRTUAL_DPI] dpi, and dp are defined at
 * 160 dpi — 720 px / (320 / 160) = 360 dp. This is the width of the
 * canvas the machine's own screen lays out on, so it is also the canvas
 * the in-window Studio must lay out on to render "tỉ lệ với màn ảo"
 * (proportional to the virtual screen) instead of inheriting the host
 * display's much larger density. Both VD constants are compile-time
 * constants, so this is a constant expression in practice.
 */
internal val VD_LOGICAL_WIDTH_DP: Float =
    VirtualDisplayOverlayWindow.VIRTUAL_WIDTH * 160f /
        VirtualDisplayOverlayWindow.VIRTUAL_DPI

/**
 * The [Density] the embedded in-window Studio composes with: chosen so
 * the Studio always lays out on exactly a [VD_LOGICAL_WIDTH_DP]-wide dp
 * canvas — [widthPx] (the Studio ComposeView's laid-out width in px)
 * divided by that logical width — and therefore scales uniformly with
 * the VD window, whatever the host display's density is. Height follows
 * from the width (the window keeps the VD's aspect), so no separate
 * vertical factor exists and touch coordinates stay native.
 *
 * [Density.fontScale] is taken from [hostDensity] unchanged: text must
 * keep following the user's system font-size setting (the density
 * factor already scales text with everything else; scaling fontScale
 * too would double-scale it, dropping it would ignore the setting).
 *
 * Until the ComposeView has been measured ([widthPx] <= 0) the host
 * density is returned as-is — a zero/unknown width must never produce
 * density 0.
 */
internal fun studioVdDensity(widthPx: Int, hostDensity: Density): Density {
    if (widthPx <= 0) return hostDensity
    return Density(
        density = widthPx / VD_LOGICAL_WIDTH_DP,
        fontScale = hostDensity.fontScale
    )
}
