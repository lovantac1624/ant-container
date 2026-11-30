package com.xepgach

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * Transparent helper Activity to request Android [MediaProjection] consent when
 * XepGach is launched in fullscreen or native Freeform mode from the floating menu.
 */
class XepGachLauncherActivity : Activity() {

    companion object {
        private const val REQUEST_MEDIA_PROJECTION = 4401

        @JvmStatic
        @JvmOverloads
        fun toggleOrLaunch(
            context: Context,
            regionId: String? = null,
            windowBounds: Rect? = null
        ) {
            if (ScreenCaptureService.isRunning) {
                ScreenCaptureService.stop(context)
                return
            }
            val intent = Intent(context, XepGachLauncherActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                if (!regionId.isNullOrBlank()) {
                    putExtra(ScreenCaptureService.EXTRA_REGION_ID, regionId)
                }
                if (windowBounds != null && !windowBounds.isEmpty) {
                    putExtra(ScreenCaptureService.EXTRA_WINDOW_BOUNDS, windowBounds)
                }
            }
            context.startActivity(intent)
        }
    }

    private var targetRegionId: String? = null
    private var targetBounds: Rect? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        targetRegionId = intent.getStringExtra(ScreenCaptureService.EXTRA_REGION_ID)
        targetBounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(ScreenCaptureService.EXTRA_WINDOW_BOUNDS, Rect::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(ScreenCaptureService.EXTRA_WINDOW_BOUNDS)
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Cần quyền Vẽ trên ứng dụng khác cho Xếp Gạch", Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
            }
            finish()
            return
        }

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION)
        } catch (error: Exception) {
            Toast.makeText(this, "Không mở được yêu cầu chụp màn hình", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_START_CAPTURE
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_DATA_INTENT, data)
                    if (!targetRegionId.isNullOrBlank()) {
                        putExtra(ScreenCaptureService.EXTRA_REGION_ID, targetRegionId)
                    }
                    if (targetBounds != null) {
                        putExtra(ScreenCaptureService.EXTRA_WINDOW_BOUNDS, targetBounds)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            } else {
                Toast.makeText(this, "Bạn chưa cấp quyền chụp màn hình", Toast.LENGTH_SHORT).show()
            }
            finish()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }
}
