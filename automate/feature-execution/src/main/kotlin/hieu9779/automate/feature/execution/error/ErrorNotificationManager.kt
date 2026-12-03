package hieu9779.automate.feature.execution.error

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import hieu9779.automate.core.domain.error.ExecutionError
import hieu9779.automate.core.domain.error.ErrorHandler
import hieu9779.automate.feature.execution.R

class ErrorNotificationManager(
    private val context: Context,
    private val errorHandler: ErrorHandler
) {
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    
    init {
        createNotificationChannel()
    }
    
    fun showErrorNotification(error: ExecutionError) {
        val message = errorHandler.getUserFriendlyMessage(error)
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.error_notification_title))
            .setContentText(getShortMessage(error))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(ERROR_NOTIFICATION_ID, notification)
    }
    
    private fun getShortMessage(error: ExecutionError): String {
        return when (error) {
            is ExecutionError.TemplateNotFound -> context.getString(R.string.error_template_not_found)
            ExecutionError.AccessibilityServiceDisconnected -> context.getString(R.string.error_accessibility_disabled)
            ExecutionError.ScreenOrientationChanged -> context.getString(R.string.error_orientation_changed)
            ExecutionError.ScreenTurnedOff -> context.getString(R.string.error_screen_off)
            ExecutionError.LowMemory -> context.getString(R.string.error_low_memory)
            is ExecutionError.TemplateMatchingFailed -> context.getString(R.string.error_matching_failed)
            is ExecutionError.GestureExecutionFailed -> context.getString(R.string.error_gesture_failed)
            is ExecutionError.Unknown -> context.getString(R.string.error_unknown)
        }
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_error_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notification_channel_error_desc)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    companion object {
        private const val CHANNEL_ID = "execution_errors"
        private const val ERROR_NOTIFICATION_ID = 2001
    }
}
