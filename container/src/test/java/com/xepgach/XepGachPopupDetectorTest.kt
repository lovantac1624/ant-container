package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class XepGachPopupDetectorTest {

    private fun createSolidBuffer(width: Int, height: Int, rgbFn: (Int, Int) -> Int): ByteBuffer {
        val ps = 4
        val rs = width * ps
        val bytes = ByteArray(height * rs)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val rgb = rgbFn(x, y)
                val offset = y * rs + x * ps
                bytes[offset] = ((rgb shr 16) and 0xFF).toByte()
                bytes[offset + 1] = ((rgb shr 8) and 0xFF).toByte()
                bytes[offset + 2] = (rgb and 0xFF).toByte()
                bytes[offset + 3] = 0xFF.toByte()
            }
        }
        return ByteBuffer.wrap(bytes)
    }

    @Test
    fun detectScoreRewardPopup_returnsFalseOnBlankFrame() {
        val buf = createSolidBuffer(360, 720) { _, _ -> 0x10141A }
        val result = XepGachPopupDetector.detectScoreRewardPopup(
            buffer = buf,
            width = 360,
            height = 720,
            ps = 4,
            rs = 360 * 4,
            detectedBoardLeft = 20f,
            detectedBoardTop = 100f,
            detectedBoardSize = 320f
        )
        assertFalse(result.detected)
    }

    @Test
    fun detectScoreRewardPopup_detectsGreenRingOverBoard() {
        val width = 360
        val height = 720
        val boardLeft = 20f
        val boardTop = 100f
        val boardSize = 320f
        val cx = boardLeft + boardSize * 0.5f
        val cy = boardTop + boardSize * 0.5f
        val rInner = boardSize * 0.16f
        val rOuter = boardSize * 0.28f

        val buf = createSolidBuffer(width, height) { x, y ->
            val dx = x - cx
            val dy = y - cy
            val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (dist in rInner..rOuter) 0x2EE055 else 0x10141A
        }

        val result = XepGachPopupDetector.detectScoreRewardPopup(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4,
            detectedBoardLeft = boardLeft,
            detectedBoardTop = boardTop,
            detectedBoardSize = boardSize
        )
        assertTrue(result.detected)
    }

    @Test
    fun detectWinnerChallengeAgainPopup_returnsNullOnBlankFrame() {
        val buf = createSolidBuffer(360, 720) { _, _ -> 0x10141A }
        val result = XepGachPopupDetector.detectWinnerChallengeAgainPopup(
            buffer = buf,
            width = 360,
            height = 720,
            ps = 4,
            rs = 360 * 4
        )
        assertNull(result)
        assertEquals(0, XepGachPopupDetector.pixelRgb(buf, -1, 0, 360, 720, 4, 360 * 4))
    }

    @Test
    fun detectTipGiveUpPopup_detectsModalAndTargetsRedGiveUpButton() {
        val width = 400
        val height = 900
        val buf = createSolidBuffer(width, height) { x, y ->
            when {
                // Red "Give Up" pill button (left): x=44..174, y=515..551
                x in 44..174 && y in 515..551 -> 0xD24A42
                // Orange "Confirm" pill button (right): x=224..354, y=515..551
                x in 224..354 && y in 515..551 -> 0xDF9A36
                // Dark modal card interior: x=30..370, y=310..570
                x in 30..370 && y in 310..570 -> 0x1D2321
                else -> 0x10141A
            }
        }
        val result = XepGachPopupDetector.detectTipGiveUpPopup(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4
        )
        assertNotNull("Tip modal with Give Up + Confirm + dark interior should be detected", result)
        assertTrue(result!!.highConfidence)
        assertEquals(109f, result.tapX, 2f)
        assertEquals(533f, result.tapY, 2f)

        // Must NOT trigger Winner/Lose detector on Tip modal
        assertNull(
            XepGachPopupDetector.detectWinnerChallengeAgainPopup(buf, width, height, 4, width * 4)
        )
    }

    @Test
    fun detectTipGiveUpPopup_rejectsGameplayBoardBlocksWithoutDarkModalCard() {
        val width = 400
        val height = 900
        val buf = createSolidBuffer(width, height) { x, y ->
            when {
                // Bright board cells in the middle (not dark card interior)
                x in 50..350 && y in 330..480 -> 0x40A0B0
                // Scattered red/orange blocks in button band
                x in 44..174 && y in 515..551 -> 0xD24A42
                x in 224..354 && y in 515..551 -> 0xDF9A36
                else -> 0x18221D
            }
        }
        assertNull(
            XepGachPopupDetector.detectTipGiveUpPopup(buf, width, height, 4, width * 4)
        )
    }

    @Test
    fun detectWinnerChallengeAgainPopup_detectsLoseScreenWithSilverBannerAndTargetsChallengeAgain() {
        val width = 400
        val height = 900
        val buf = createSolidBuffer(width, height) { x, y ->
            when {
                // Silver/white "LOSE" title banner in y=34%..44%
                x in 110..290 && y in 330..375 -> 0xC8C8C4
                // Green "Back" button (left): x=50..180, y=614..650
                x in 50..180 && y in 614..650 -> 0x56A844
                // Orange "Challenge Again" button (right): x=220..350, y=614..650
                x in 220..350 && y in 614..650 -> 0xDF9A36
                else -> 0x1A2422
            }
        }
        val result = XepGachPopupDetector.detectWinnerChallengeAgainPopup(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4
        )
        assertNotNull("LOSE screen with aligned Back + Challenge Again buttons should be detected", result)
        assertTrue(result!!.highConfidence)
        assertTrue(result.isLoseScreen)
        assertEquals(285f, result.tapX, 2f)
        assertEquals(632f, result.tapY, 2f)

        // Must NOT trigger Tip Give Up detector on LOSE screen
        assertNull(XepGachPopupDetector.detectTipGiveUpPopup(buf, width, height, 4, width * 4))
    }

    @Test
    fun detectWinnerChallengeAgainPopup_isHighConfidenceOn720x1600VirtualDisplay() {
        val width = 720
        val height = 1600
        val buf = createSolidBuffer(width, height) { x, y ->
            val inLeftPill = x in 80..310 && y in 1085..1142
            val inRightPill = x in 410..640 && y in 1085..1142
            // Simulate crisp white text stripes inside both pill buttons so colored pixel
            // count is ~8,500 px (realistic on 720x1600, below the old hardcoded 10,000 floor).
            val isTextCutout = y in 1105..1124 && (x % 4 == 0 || x % 4 == 1)
            when {
                // Gold WINNER title banner (~1,800 samples at step 2, below old 2,500 floor)
                x in 220..500 && y in 280..330 -> 0xE6B83A
                inLeftPill && !isTextCutout -> 0x56A844
                inRightPill && !isTextCutout -> 0xDF9A36
                inLeftPill || inRightPill -> 0xF8F8F8
                else -> 0x161D1B
            }
        }

        val result = XepGachPopupDetector.detectWinnerChallengeAgainPopup(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4
        )
        assertNotNull("WINNER screen on 720x1600 VirtualDisplay must be detected", result)
        assertTrue(
            "WINNER screen with aligned dual pill buttons on 720x1600 must be highConfidence so dimmed tray blocks cannot suppress it",
            result!!.highConfidence
        )
        assertFalse(result.isLoseScreen)
        assertEquals(525f, result.tapX, 3f)
        assertEquals(1113.5f, result.tapY, 3f)
    }

    @Test
    fun detectWinnerChallengeAgainPopup_ignoresStrayConfettiAndDimmedTrayBlocksInButtonBand() {
        val width = 720
        val height = 1600
        val buf = createSolidBuffer(width, height) { x, y ->
            val inLeftPill = x in 80..310 && y in 1085..1142
            val inRightPill = x in 410..640 && y in 1085..1142
            val isTextCutout = y in 1105..1124 && (x % 4 == 0 || x % 4 == 1)
            when {
                // Gold WINNER title banner
                x in 220..500 && y in 280..330 -> 0xE6B83A
                // Real buttons
                inLeftPill && !isTextCutout -> 0x56A844
                inRightPill && !isTextCutout -> 0xDF9A36
                inLeftPill || inRightPill -> 0xF8F8F8
                // Stray orange confetti near top edge of button band (y=60.6%)
                x in 460..490 && y in 970..985 -> 0xDF9A36
                // Dimmed orange/green leftover tray pieces near bottom of button band (y=79%..81%)
                x in 500..565 && y in 1265..1305 -> 0xDF9A36
                x in 130..195 && y in 1265..1305 -> 0x56A844
                else -> 0x161D1B
            }
        }

        val result = XepGachPopupDetector.detectWinnerChallengeAgainPopup(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4
        )
        assertNotNull("WINNER screen with stray confetti and tray blocks must still be detected", result)
        assertTrue(
            "Dominant pill clustering must preserve highConfidence despite stray background blocks",
            result!!.highConfidence
        )
        assertFalse(result.isLoseScreen)
        // Tap coordinate must stay locked onto the real button (y=1085..1142 -> 1113.5),
        // NOT stretched toward y=1265..1305 or y=970..985.
        assertEquals(525f, result.tapX, 3f)
        assertEquals(1113.5f, result.tapY, 3f)
    }

    @Test
    fun detectWinnerChallengeAgainPopup_rejectsNormalGameplaySquareBlocks() {
        val width = 720
        val height = 1600
        val buf = createSolidBuffer(width, height) { x, y ->
            when {
                // Normal square blocks in tray/board band (not wide pill buttons)
                x in 120..185 && y in 1100..1165 -> 0x56A844
                x in 490..555 && y in 1100..1165 -> 0xDF9A36
                else -> 0x18221D
            }
        }
        assertNull(
            XepGachPopupDetector.detectWinnerChallengeAgainPopup(
                buffer = buf,
                width = width,
                height = height,
                ps = 4,
                rs = width * 4
            )
        )
    }
}
