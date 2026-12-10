package cn.norlive.focus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import org.json.JSONObject;

/** Keeps the user-started supervision session visible while Focus is in the background. */
public final class SupervisionForegroundService extends Service {
    private static final String CHANNEL = "focus_supervision_running";
    private static final int NOTIFICATION = 75;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable checkEnd = this::stopAtEnd;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (preferences, key) -> {
        if ("until".equals(key) || "config".equals(key) || "supervisionStoppedFor".equals(key)) {
            handler.removeCallbacks(checkEnd);
            handler.post(checkEnd);
        }
    };
    private boolean foreground;

    private static boolean needed(Context context) {
        JSONObject config = FocusSupervisor.config(context);
        return FocusSupervisor.active(context) && FocusSupervisor.authorized(context)
                && config.optBoolean("enabled") && FocusSupervisor.hasEnabledRule(config);
    }

    static void sync(Context context) {
        if (!needed(context)) return;
        Intent intent = new Intent(context, SupervisionForegroundService.class);
        try {
            context.startForegroundService(intent);
        } catch (IllegalStateException | SecurityException error) {
            FocusSupervisor.writeDiagnostic(context, "前台监督启动失败 · " + error.getClass().getSimpleName());
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!foreground) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "专注监督运行状态",
                    NotificationManager.IMPORTANCE_LOW));
            Intent open = new Intent(this, MainActivity.class).setAction(MainActivity.SHOW_TIMER)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent tap = PendingIntent.getActivity(this, NOTIFICATION, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent stop = new Intent(this, TimerReceiver.class).setAction(TimerReceiver.STOP_SUPERVISION);
            PendingIntent stopAction = PendingIntent.getBroadcast(this, NOTIFICATION, stop,
                    PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_focus)
                    .setContentTitle("专注监督运行中")
                    .setContentText("可停止本轮监督，计时继续")
                    .setContentIntent(tap).setOngoing(true).setOnlyAlertOnce(true)
                    .addAction(new Notification.Action.Builder(null, "停止监督", stopAction).build())
                    .setShowWhen(false).build();
            startForeground(NOTIFICATION, notification);
            foreground = true;
            FocusSupervisor.prefs(this).registerOnSharedPreferenceChangeListener(listener);
            FocusSupervisor.writeDiagnostic(this, "专注监督已进入前台服务");
        }
        stopAtEnd();
        return START_NOT_STICKY;
    }

    private void stopAtEnd() {
        handler.removeCallbacks(checkEnd);
        if (!needed(this)) {
            stopSelf();
            return;
        }
        long remaining = FocusSupervisor.prefs(this).getLong("until", 0) - System.currentTimeMillis();
        handler.postDelayed(checkEnd, Math.max(1, remaining));
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        FocusSupervisor.writeDiagnostic(this, "最近任务已移除");
        FocusSupervisor.stopCurrentRound(this);
        stopAtEnd();
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        FocusSupervisor.prefs(this).unregisterOnSharedPreferenceChangeListener(listener);
        handler.removeCallbacks(checkEnd);
        stopForeground(STOP_FOREGROUND_REMOVE);
        FocusSupervisor.writeDiagnostic(this, "前台监督服务已停止");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
