package cn.norlive.focus;

import android.app.*;
import android.content.*;
import android.os.Build;

public class TimerReceiver extends BroadcastReceiver {
    private static final String FINISHED_CHANNEL = "focus_finished";
    private static final String COUNTDOWN_CHANNEL = "focus_countdown";
    private static final int COUNTDOWN_ID = 44;
    private static final int FINISHED_ID = 43;

    static void createChannels(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(FINISHED_CHANNEL, "番茄钟结束提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
        manager.createNotificationChannel(new NotificationChannel(COUNTDOWN_CHANNEL, "番茄钟倒计时", NotificationManager.IMPORTANCE_LOW));
    }

    static boolean countdownEnabled(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(COUNTDOWN_CHANNEL);
        return manager.areNotificationsEnabled() && channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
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
        if(left <= 0 || !countdownEnabled(c)) return;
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
        try { c.getSystemService(NotificationManager.class).notify(COUNTDOWN_ID, notification); }
        catch(SecurityException ignored) {}
    }

    static void cancel(Context c) {
        FocusSupervisor.prefs(c).edit().remove("timerEnd").remove("timerMode").putLong("until", 0).apply();
        PendingIntent p = pending(c, 0, PendingIntent.FLAG_NO_CREATE);
        if(p != null) { c.getSystemService(AlarmManager.class).cancel(p); p.cancel(); }
        c.getSystemService(NotificationManager.class).cancel(COUNTDOWN_ID);
    }

    static void complete(Context c, long end) {
        SharedPreferences prefs = FocusSupervisor.prefs(c);
        if(end <= 0 || end > System.currentTimeMillis() || end != prefs.getLong("timerEnd", 0)) return;
        boolean focus = "focus".equals(prefs.getString("timerMode", "focus"));
        cancel(c);
        createChannels(c);
        Notification n = new Notification.Builder(c, FINISHED_CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(focus?"专注完成":"休息结束").setContentText(focus?"该休息一下了，点击查看下一轮。":"准备好开启下一轮专注了吗？").setContentIntent(openTimer(c)).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build();
        try { c.getSystemService(NotificationManager.class).notify(FINISHED_ID,n); } catch(SecurityException ignored) {}
    }

    @Override public void onReceive(Context c, Intent i) {
        complete(c, i.getLongExtra("end", 0));
    }
}
