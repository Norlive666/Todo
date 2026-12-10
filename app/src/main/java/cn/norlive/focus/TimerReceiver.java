package cn.norlive.focus;

import android.app.*;
import android.content.*;
import android.os.Build;

public class TimerReceiver extends BroadcastReceiver {
    static final String CHANNEL = "focus_finished";
    static void createChannel(Context c) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "番茄钟结束提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        c.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    static PendingIntent pending(Context c, String mode, int flags) {
        Intent i = new Intent(c, TimerReceiver.class).putExtra("mode", mode);
        return PendingIntent.getBroadcast(c, 42, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }
    static void schedule(Context c, long end, String mode) {
        if(end <= System.currentTimeMillis()) return;
        AlarmManager a = c.getSystemService(AlarmManager.class);
        PendingIntent p = pending(c, mode, PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if(Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p);
            else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p);
        } catch(SecurityException ex) { a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, p); }
    }
    static void cancel(Context c) {
        PendingIntent p = pending(c, "", PendingIntent.FLAG_NO_CREATE);
        if(p != null) { c.getSystemService(AlarmManager.class).cancel(p); p.cancel(); }
    }
    @Override public void onReceive(Context c, Intent i) {
        createChannel(c);
        boolean focus = "focus".equals(i.getStringExtra("mode"));
        PendingIntent tap = PendingIntent.getActivity(c, 43, new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(focus?"专注完成":"休息结束").setContentText(focus?"该休息一下了，点击查看下一轮。":"准备好开启下一轮专注了吗？").setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build();
        try { c.getSystemService(NotificationManager.class).notify(43,n); } catch(SecurityException ignored) {}
    }
}
