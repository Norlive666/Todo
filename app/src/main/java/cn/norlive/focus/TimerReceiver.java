package cn.norlive.focus;

import android.app.*;
import android.content.*;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

public class TimerReceiver extends BroadcastReceiver {
    static final String STOP_SUPERVISION = "cn.norlive.focus.STOP_SUPERVISION";
    private static final String FINISHED_CHANNEL = "focus_finished";
    private static final String FINISHED_NO_VIBRATION_CHANNEL = "focus_finished_no_vibration";
    private static final String COUNTDOWN_CHANNEL = "focus_countdown";
    private static final int COUNTDOWN_ID = 44;
    private static final int FINISHED_ID = 43;

    static void createChannels(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(FINISHED_CHANNEL, "番茄钟结束提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
        manager.createNotificationChannel(new NotificationChannel(FINISHED_NO_VIBRATION_CHANNEL, "番茄钟结束提醒（无振动）", NotificationManager.IMPORTANCE_HIGH));
        manager.createNotificationChannel(new NotificationChannel(COUNTDOWN_CHANNEL, "番茄钟倒计时", NotificationManager.IMPORTANCE_LOW));
    }

    static boolean countdownEnabled(Context c) {
        return canNotify(c, COUNTDOWN_CHANNEL);
    }

    private static boolean canNotify(Context c, String channelId) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(channelId);
        return manager.areNotificationsEnabled() && channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static void setAlerts(Context c, boolean countdown, boolean finished, boolean vibrate) {
        FocusSupervisor.prefs(c).edit().putBoolean("countdownNotification", countdown)
                .putBoolean("finishedNotification", finished).putBoolean("finishedVibration", vibrate).apply();
        restoreCountdown(c);
    }

    private static PendingIntent pending(Context c, long end, int flags) {
        Intent i = new Intent(c, TimerReceiver.class).putExtra("end", end);
        return PendingIntent.getBroadcast(c, 42, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openTimer(Context c) {
        Intent i = new Intent(c, MainActivity.class).setAction(MainActivity.SHOW_TIMER)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, FINISHED_ID, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c, long end, String mode) {
        if(end <= System.currentTimeMillis()) return;
        FocusSupervisor.prefs(c).edit().putLong("timerEnd", end).putString("timerMode", mode)
                .putLong("until", "focus".equals(mode) ? end : 0).apply();
        AlarmManager a = c.getSystemService(AlarmManager.class);
        PendingIntent p = pending(c, end, PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if(Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p);
            else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p);
        } catch(SecurityException ex) { a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p); }
        restoreCountdown(c);
    }

    static void restoreCountdown(Context c) {
        SharedPreferences prefs = FocusSupervisor.prefs(c);
        long end = prefs.getLong("timerEnd", 0);
        long left = end - System.currentTimeMillis();
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if(left <= 0 || !prefs.getBoolean("countdownNotification", true) || !countdownEnabled(c)) {
            manager.cancel(COUNTDOWN_ID);
            return;
        }
        String title = switch (prefs.getString("timerMode", "focus")) {
            case "short" -> "短休息中";
            case "long" -> "长休息中";
            default -> "专注中";
        };
        Notification notification = new Notification.Builder(c, COUNTDOWN_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(title)
                .setContentText("点击返回番茄钟").setContentIntent(openTimer(c))
                .setWhen(end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setOngoing(true).setOnlyAlertOnce(true).setTimeoutAfter(left)
                .setCategory(Notification.CATEGORY_STOPWATCH).build();
        try { manager.notify(COUNTDOWN_ID, notification); }
        catch(SecurityException ignored) {}
    }

    static void cancel(Context c) {
        FocusSupervisor.prefs(c).edit().remove("timerEnd").remove("timerMode")
                .remove("supervisionStoppedFor").putLong("until", 0).apply();
        PendingIntent p = pending(c, 0, PendingIntent.FLAG_NO_CREATE);
        if(p != null) { c.getSystemService(AlarmManager.class).cancel(p); p.cancel(); }
        c.getSystemService(NotificationManager.class).cancel(COUNTDOWN_ID);
    }

    static void complete(Context c, long end) {
        SharedPreferences prefs = FocusSupervisor.prefs(c);
        if(end <= 0 || end > System.currentTimeMillis() || end != prefs.getLong("timerEnd", 0)) return;
        boolean focus = "focus".equals(prefs.getString("timerMode", "focus"));
        cancel(c);
        boolean vibrate = prefs.getBoolean("finishedVibration", true);
        if(prefs.getBoolean("finishedNotification", true)) {
            createChannels(c);
            String channel = vibrate ? FINISHED_CHANNEL : FINISHED_NO_VIBRATION_CHANNEL;
            if(canNotify(c, channel)) {
                Notification notification = new Notification.Builder(c, channel).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                        .setContentTitle(focus ? "专注完成" : "休息结束")
                        .setContentText(focus ? "该休息一下了，点击查看下一轮。" : "准备好开启下一轮专注了吗？")
                        .setContentIntent(openTimer(c)).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build();
                try {
                    c.getSystemService(NotificationManager.class).notify(FINISHED_ID, notification);
                    return;
                } catch(SecurityException ignored) {}
            }
        }
        if(vibrate) vibrate(c);
    }

    @SuppressWarnings("deprecation")
    private static void vibrate(Context c) {
        Vibrator vibrator = c.getSystemService(Vibrator.class);
        if(vibrator == null || !vibrator.hasVibrator()) return;
        VibrationEffect effect = VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE);
        if(Build.VERSION.SDK_INT >= 33)
            vibrator.vibrate(effect, new VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build());
        else
            vibrator.vibrate(effect, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
    }

    @Override public void onReceive(Context c, Intent i) {
        if (STOP_SUPERVISION.equals(i.getAction())) {
            FocusSupervisor.stopCurrentRound(c);
            return;
        }
        complete(c, i.getLongExtra("end", 0));
    }
}
