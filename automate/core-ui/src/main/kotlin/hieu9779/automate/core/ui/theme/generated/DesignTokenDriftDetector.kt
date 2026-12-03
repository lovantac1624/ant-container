package hieu9779.automate.core.ui.theme.generated

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import hieu9779.automate.core.ui.theme.Dimens

/**
 * Design Token Drift Detector (G5)
 *
 * Compares GeneratedDimens/GeneratedColors against the hand-crafted
 * Dimens/Color files to detect when Figma tokens and code have diverged.
 *
 * Usage in tests or CI:
 * ```
 * val drifts = DesignTokenDriftDetector.detectDimensionDrift()
 * assert(drifts.isEmpty()) { "Token drift detected:\n${drifts.joinToString("\n")}" }
 * ```
 */
object DesignTokenDriftDetector {

    data class TokenDrift(
        val category: String,
        val tokenName: String,
        val codeValue: String,
        val figmaValue: String
    ) {
        override fun toString(): String =
            "[$category.$tokenName] code=$codeValue figma=$figmaValue"
    }

    /**
     * Compare spacing tokens between hand-crafted Dimens and generated ones.
     */
    fun detectSpacingDrift(): List<TokenDrift> {
        val drifts = mutableListOf<TokenDrift>()

        fun check(name: String, code: Dp, figma: Dp) {
            if (code != figma) {
                drifts.add(TokenDrift("Spacing", name, "$code", "$figma"))
            }
        }

        check("xxxs", Dimens.Spacing.xxxs, GeneratedDimens.Spacing.xxxs)
        check("xxs", Dimens.Spacing.xxs, GeneratedDimens.Spacing.xxs)
        check("xs", Dimens.Spacing.xs, GeneratedDimens.Spacing.xs)
        check("sm", Dimens.Spacing.sm, GeneratedDimens.Spacing.sm)
        check("md", Dimens.Spacing.md, GeneratedDimens.Spacing.md)
        check("lg", Dimens.Spacing.lg, GeneratedDimens.Spacing.lg)
        check("xl", Dimens.Spacing.xl, GeneratedDimens.Spacing.xl)
        check("xxl", Dimens.Spacing.xxl, GeneratedDimens.Spacing.xxl)
        check("xxxl", Dimens.Spacing.xxxl, GeneratedDimens.Spacing.xxxl)

        return drifts
    }

    /**
     * Compare corner radius tokens.
     */
    fun detectCornerDrift(): List<TokenDrift> {
        val drifts = mutableListOf<TokenDrift>()

        fun check(name: String, code: Dp, figma: Dp) {
            if (code != figma) {
                drifts.add(TokenDrift("Corner", name, "$code", "$figma"))
            }
        }

        check("none", Dimens.Corner.none, GeneratedDimens.Corner.none)
        check("xs", Dimens.Corner.xs, GeneratedDimens.Corner.xs)
        check("sm", Dimens.Corner.sm, GeneratedDimens.Corner.sm)
        check("md", Dimens.Corner.md, GeneratedDimens.Corner.md)
        check("lg", Dimens.Corner.lg, GeneratedDimens.Corner.lg)
        check("xl", Dimens.Corner.xl, GeneratedDimens.Corner.xl)
        check("xxl", Dimens.Corner.xxl, GeneratedDimens.Corner.xxl)
        check("full", Dimens.Corner.full, GeneratedDimens.Corner.full)

        return drifts
    }

    /**
     * Compare icon size tokens.
     */
    fun detectIconDrift(): List<TokenDrift> {
        val drifts = mutableListOf<TokenDrift>()

        fun check(name: String, code: Dp, figma: Dp) {
            if (code != figma) {
                drifts.add(TokenDrift("Icon", name, "$code", "$figma"))
            }
        }

        check("tiny", Dimens.Icon.tiny, GeneratedDimens.Icon.tiny)
        check("sm", Dimens.Icon.sm, GeneratedDimens.Icon.sm)
        check("smMd", Dimens.Icon.smMd, GeneratedDimens.Icon.smMd)
        check("md", Dimens.Icon.md, GeneratedDimens.Icon.md)
        check("lg", Dimens.Icon.lg, GeneratedDimens.Icon.lg)
        check("xl", Dimens.Icon.xl, GeneratedDimens.Icon.xl)
        check("xxl", Dimens.Icon.xxl, GeneratedDimens.Icon.xxl)
        check("xxxl", Dimens.Icon.xxxl, GeneratedDimens.Icon.xxxl)
        check("display", Dimens.Icon.display, GeneratedDimens.Icon.display)

        return drifts
    }

    /**
     * Run all dimension drift checks.
     */
    fun detectAllDimensionDrift(): List<TokenDrift> {
        return detectSpacingDrift() + detectCornerDrift() + detectIconDrift()
    }
}
