package cn.norlive.focus.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import cn.norlive.focus.MainActivity
import cn.norlive.focus.R
import cn.norlive.focus.data.TimerSettings

/**
 * Reliable Pomodoro completion notifications, headphone-respecting sound (USAGE_MEDIA),
 * and hardware alarm-usage vibration with separate Focus vs Break settings.
 */
object TimerAlertHelper {
    const val CHANNEL_SESSION = "focus_session_ongoing"
    const val CHANNEL_FINISHED = "focus_finished_v2"

    const val NOTIF_ID_SESSION = 75
    const val NOTIF_ID_FINISHED = 43

    // Focus finished: 3 clear pulses
    private val FOCUS_VIBRATION_TIMINGS = longArrayOf(0L, 450L, 180L, 450L, 180L, 650L)
    private val FOCUS_VIBRATION_AMPLITUDES = intArrayOf(0, 255, 0, 255, 0, 255)

    // Break finished: 2 crisp pulses so you can distinguish it by feel
    private val BREAK_VIBRATION_TIMINGS = longArrayOf(0L, 300L, 160L, 380L)
    private val BREAK_VIBRATION_AMPLITUDES = intArrayOf(0, 220, 0, 255)

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var activePlayer: MediaPlayer? = null

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val sessionChannel = NotificationChannel(
            CHANNEL_SESSION,
            "番茄钟倒计时",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        // Direct Vibrator & MediaPlayer drive alerts so channel defaults never conflict or leak to speaker.
        val finishedChannel = NotificationChannel(
            CHANNEL_FINISHED,
            "番茄钟结束提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(false)
            setSound(null, null)
        }

        nm.createNotificationChannel(sessionChannel)
        nm.createNotificationChannel(finishedChannel)
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    fun openNotificationSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppDetails(context)
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppDetails(context)
        }
    }

    private fun openAppDetails(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Ignore if unavailable
        }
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

        val shouldVibrate = if (wasFocus) settings.finishedVibration else settings.breakFinishedVibration
        val shouldPlaySound = if (wasFocus) settings.finishedSound else settings.breakFinishedSound

        try {
            if (settings.finishedNotification) {
                postFinishedNotification(context, wasFocus)
            }
            if (shouldVibrate) {
                vibratePattern(context, forFocus = wasFocus)
            }
            if (shouldPlaySound) {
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

    fun testVibration(context: Context, forFocus: Boolean = true): Boolean =
        vibratePattern(context, forFocus)

    fun testSound(context: Context): Boolean = playFinishedSound(context)

    @Suppress("DEPRECATION")
    fun vibratePattern(context: Context, forFocus: Boolean): Boolean {
        val vibrator = resolveVibrator(context) ?: return false
        if (!vibrator.hasVibrator()) return false

        val timings = if (forFocus) FOCUS_VIBRATION_TIMINGS else BREAK_VIBRATION_TIMINGS
        val amplitudes = if (forFocus) FOCUS_VIBRATION_AMPLITUDES else BREAK_VIBRATION_AMPLITUDES

        return try {
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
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

    /**
     * Uses AudioAttributes.USAGE_MEDIA (instead of USAGE_ALARM) so audio routes EXCLUSIVELY
     * to Bluetooth/wired headphones when connected — never leaking out of the phone speaker.
     * Plays through the speaker normally when no headphones are connected.
     */
    fun playFinishedSound(context: Context): Boolean {
        releaseActivePlayer()
        val appCtx = context.applicationContext
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (uri != null) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.setDataSource(appCtx, uri)
                player.isLooping = false
                player.setOnCompletionListener { mp ->
                    if (activePlayer === mp) activePlayer = null
                    safeRelease(mp)
                }
                player.setOnErrorListener { mp, _, _ ->
                    if (activePlayer === mp) activePlayer = null
                    safeRelease(mp)
                    true
                }
                player.prepare()
                activePlayer = player
                player.start()
                // Guard against long custom notification tones playing forever.
                mainHandler.postDelayed({
                    if (activePlayer === player) {
                        activePlayer = null
                        safeRelease(player)
                    }
                }, 3500L)
                return true
            } catch (_: Exception) {
                safeRelease(player)
            }
        }

        // Fallback short chime on STREAM_MUSIC (also strictly respects headphone routing).
        return try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 420)
            mainHandler.postDelayed({
                try {
                    tone.release()
                } catch (_: RuntimeException) {
                    // Ignore
                }
            }, 600L)
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun releaseActivePlayer() {
        val current = activePlayer
        activePlayer = null
        if (current != null) safeRelease(current)
    }

    private fun safeRelease(player: MediaPlayer) {
        try {
            if (player.isPlaying) player.stop()
        } catch (_: IllegalStateException) {
            // Ignore
        }
        try {
            player.release()
        } catch (_: RuntimeException) {
            // Ignore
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
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()

        try {
            nm.notify(NOTIF_ID_FINISHED, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted
        }
    }
}
