package cn.norlive.focus.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import cn.norlive.focus.MainActivity
import cn.norlive.focus.R
import cn.norlive.focus.data.TimerSettings

/**
 * Reliable Pomodoro completion notifications, sound, and hardware alarm-usage vibration.
 *
 * Key fix over Focus 1.x:
 * - Never early-returns after posting the notification before calling vibrate().
 * - Always drives vibration directly via VibratorManager/Vibrator with USAGE_ALARM + WakeLock
 *   and disables channel-level vibration on the finished channel so system notification vibration
 *   cannot cancel our custom 3-pulse waveform.
 */
object TimerAlertHelper {
    const val CHANNEL_SESSION = "focus_session_ongoing"
    const val CHANNEL_FINISHED = "focus_finished_v2"
    const val CHANNEL_GUARD_ALERT = "focus_guard_alerts_v2"

    const val NOTIF_ID_SESSION = 75
    const val NOTIF_ID_FINISHED = 43
    const val NOTIF_ID_GUARD = 74

    private val FINISH_VIBRATION_TIMINGS = longArrayOf(0L, 450L, 180L, 450L, 180L, 650L)
    private val FINISH_VIBRATION_AMPLITUDES = intArrayOf(0, 255, 0, 255, 0, 255)

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val sessionChannel = NotificationChannel(
            CHANNEL_SESSION,
            "番茄钟与专注监督运行状态",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        // Direct Vibrator handles vibration with USAGE_ALARM so it works reliably on HyperOS/MIUI.
        val finishedChannel = NotificationChannel(
            CHANNEL_FINISHED,
            "番茄钟结束提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(false)
            setSound(null, null)
        }

        val guardChannel = NotificationChannel(
            CHANNEL_GUARD_ALERT,
            "专注监督分心提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
        }

        nm.createNotificationChannel(sessionChannel)
        nm.createNotificationChannel(finishedChannel)
        nm.createNotificationChannel(guardChannel)
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    fun notifyTimerFinished(context: Context, wasFocus: Boolean, settings: TimerSettings) {
        createChannels(context)

        val pm = context.getSystemService(PowerManager::class.java)
        val wakeLock = try {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Focus:TimerFinishAlert")?.apply {
                setReferenceCounted(false)
                acquire(4000L)
            }
        } catch (_: RuntimeException) {
            null
        }

        try {
            if (settings.finishedNotification) {
                postFinishedNotification(context, wasFocus)
            }
            if (settings.finishedVibration) {
                vibrateAlarmPattern(context)
            }
            if (settings.finishedSound) {
                playFinishedSound(context)
            }
        } finally {
            try {
                if (wakeLock?.isHeld == true) wakeLock.release()
            } catch (_: RuntimeException) {
                // Ignore wakeLock release failure
            }
        }
    }

    fun testVibration(context: Context): Boolean = vibrateAlarmPattern(context)

    @Suppress("DEPRECATION")
    fun vibrateAlarmPattern(context: Context): Boolean {
        val vibrator = resolveVibrator(context) ?: return false
        if (!vibrator.hasVibrator()) return false

        return try {
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(FINISH_VIBRATION_TIMINGS, FINISH_VIBRATION_AMPLITUDES, -1)
            } else {
                VibrationEffect.createWaveform(FINISH_VIBRATION_TIMINGS, -1)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                vibrator.vibrate(effect, attrs)
            }
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }
    }

    private fun playFinishedSound(context: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            ringtone.play()
        } catch (_: RuntimeException) {
            // Ignore ringtone errors on restricted devices
        }
    }

    private fun postFinishedNotification(context: Context, wasFocus: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        val channel = nm.getNotificationChannel(CHANNEL_FINISHED)
        if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TIMER
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tapIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_FINISHED,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_FINISHED)
            .setSmallIcon(R.drawable.ic_focus_notif)
            .setContentTitle(if (wasFocus) "专注完成" else "休息结束")
            .setContentText(if (wasFocus) "该休息一下了，点击查看下一轮。" else "准备好开启下一轮专注了吗？")
            .setContentIntent(tapIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()

        try {
            nm.notify(NOTIF_ID_FINISHED, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted
        }
    }

    fun postGuardAlertNotification(context: Context, appLabel: String, reason: String): Boolean {
        createChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled()) return false
        val channel = nm.getNotificationChannel(CHANNEL_GUARD_ALERT)
        if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TIMER
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tapIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_GUARD,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_GUARD_ALERT)
            .setSmallIcon(R.drawable.ic_focus_notif)
            .setContentTitle("现在是专注时间")
            .setContentText("$appLabel · $reason")
            .setContentIntent(tapIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()

        return try {
            nm.notify(NOTIF_ID_GUARD, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
