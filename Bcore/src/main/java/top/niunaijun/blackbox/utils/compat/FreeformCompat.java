package top.niunaijun.blackbox.utils.compat;

import android.content.pm.ActivityInfo;

import java.lang.reflect.Field;

import top.niunaijun.blackbox.utils.Slog;

/**
 * Compatibility helper to ensure activities can be launched in free‑form mode
 * on Samsung devices.
 * It sets the hidden {@code resizeMode} field to
 * {@link ActivityInfo#RESIZE_MODE_RESIZEABLE}
 * and adds the Samsung‑specific {@code FLAG_ALWAYS_FOCUSABLE} flag (0x00040000)
 * via reflection.
 * It also clears maxAspectRatio / minAspectRatio to allow free resizing on
 * Samsung One UI.
 */
public class FreeformCompat {
    private static final String TAG = "FreeformCompat";
    private static final int RESIZE_MODE_RESIZEABLE = 2; // ActivityInfo.RESIZE_MODE_RESIZEABLE
    private static final int FLAG_ALWAYS_FOCUSABLE = 0x00040000; // Samsung private flag
    private static final int FLAG_ALLOW_EMBEDDED = 0x80000000; // ActivityInfo.FLAG_ALLOW_EMBEDDED

    /**
     * Apply the necessary flags to an {@link ActivityInfo} so that the activity can
     * be
     * resized and remains focusable when launched in free‑form window mode.
     */
    public static void applyFreeformFlags(ActivityInfo activityInfo) {
        if (activityInfo == null) {
            return;
        }
        setIntField(activityInfo, "resizeMode", RESIZE_MODE_RESIZEABLE);
        try {
            // set FLAG_ALWAYS_FOCUSABLE on the hidden flags field
            Field flagsField = ActivityInfo.class.getDeclaredField("flags");
            flagsField.setAccessible(true);
            int flags = flagsField.getInt(activityInfo);
            flags |= FLAG_ALWAYS_FOCUSABLE;
            flags |= FLAG_ALLOW_EMBEDDED;
            flagsField.setInt(activityInfo, flags);
        } catch (Throwable error) {
            Slog.d(TAG, "Unable to set ActivityInfo freeform flags: " + error.getMessage());
        }
        // Clear aspect ratio limits so Samsung does not lock the window size
        setFloatField(activityInfo, "maxAspectRatio", 0f);
        setFloatField(activityInfo, "minAspectRatio", 0f);
    }

    private static void setIntField(ActivityInfo info, String fieldName, int value) {
        try {
            Field field = ActivityInfo.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.setInt(info, value);
        } catch (Throwable error) {
            Slog.d(TAG, "Unable to set ActivityInfo." + fieldName + ": " + error.getMessage());
        }
    }

    private static void setFloatField(ActivityInfo info, String fieldName, float value) {
        try {
            Field field = ActivityInfo.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.setFloat(info, value);
        } catch (Throwable error) {
            Slog.d(TAG, "Unable to set ActivityInfo." + fieldName + ": " + error.getMessage());
        }
    }
}
