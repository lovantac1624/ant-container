package vn.antcontainer;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * Áp dụng kỹ thuật cảm ứng từ scrcpy (Genymobile):
 * 1. Chuẩn hóa ma trận tọa độ và kẹp biên an toàn (Position Clamping Matrix).
 * 2. Cấu trúc MotionEvent ngón tay thật với đầy đủ PointerProperties và PointerCoords
 *    (pressure = 1.0f, size = 1.0f, toolType = TOOL_TYPE_FINGER), giúp Unity Engine
 *    và C# EventSystem nhận diện 100% cú chạm như ngón tay người dùng thật.
 */
public final class ScrcpyTouchHelper {

    public static float clamp(float value, float min, float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    public static float computeScaledX(Rect gameBounds, float rx) {
        if (gameBounds == null || gameBounds.isEmpty()) return 0f;
        int width = Math.max(1, gameBounds.width());
        float rawX = gameBounds.left + (rx * width);
        return clamp(rawX, gameBounds.left, Math.max(gameBounds.left, gameBounds.right - 1));
    }

    public static float computeScaledY(Rect gameBounds, float ry) {
        if (gameBounds == null || gameBounds.isEmpty()) return 0f;
        int height = Math.max(1, gameBounds.height());
        float rawY = gameBounds.top + (ry * height);
        return clamp(rawY, gameBounds.top, Math.max(gameBounds.top, gameBounds.bottom - 1));
    }

    public static MotionEvent obtainFingerEvent(long downTime, long eventTime, int action, float x, float y) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[1];
        properties[0] = new MotionEvent.PointerProperties();
        properties[0].id = 0;
        properties[0].toolType = MotionEvent.TOOL_TYPE_FINGER;

        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1.0f; // Áp lực chạm ngón tay đầy đủ
        coords[0].size = 1.0f;     // Diện tích tiếp xúc ngón tay

        return MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                1,
                properties,
                coords,
                0, // metaState
                0, // buttonState
                1.0f, // xPrecision
                1.0f, // yPrecision
                0, // deviceId
                0, // edgeFlags
                InputDevice.SOURCE_TOUCHSCREEN,
                0 // flags
        );
    }

    public static boolean dispatchFingerTap(View targetView, float localX, float localY, long durationMs, Runnable onComplete) {
        if (targetView == null) return false;

        long downTime = SystemClock.uptimeMillis();
        MotionEvent downEvent = obtainFingerEvent(downTime, downTime, MotionEvent.ACTION_DOWN, localX, localY);

        try {
            targetView.dispatchTouchEvent(downEvent);
        } catch (Throwable t) {
            top.niunaijun.blackbox.utils.Slog.w("ScrcpyTouchHelper", "dispatchFingerTap down error: " + t.getMessage());
        } finally {
            downEvent.recycle();
        }

        long tapDuration = Math.max(20, Math.min(durationMs, 100));
        targetView.postDelayed(() -> {
            long upTime = SystemClock.uptimeMillis();
            MotionEvent upEvent = obtainFingerEvent(downTime, upTime, MotionEvent.ACTION_UP, localX, localY);
            try {
                targetView.dispatchTouchEvent(upEvent);
            } catch (Throwable t) {
                top.niunaijun.blackbox.utils.Slog.w("ScrcpyTouchHelper", "dispatchFingerTap up error: " + t.getMessage());
            } finally {
                upEvent.recycle();
            }

            if (onComplete != null) {
                onComplete.run();
            }
        }, tapDuration);

        return true;
    }
}
