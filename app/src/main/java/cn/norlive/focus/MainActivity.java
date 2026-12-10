package cn.norlive.focus;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.View;
import android.webkit.*;

public class MainActivity extends Activity {
    static final String SHOW_TIMER = "cn.norlive.focus.SHOW_TIMER";
    private WebView web;
    private String pendingCsv;
    private boolean visible;
    private static final int EXPORT_CSV = 802;
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if(request != EXPORT_CSV) return;
        String csv = pendingCsv; pendingCsv = null;
        if(result != RESULT_OK || data == null || data.getData() == null || csv == null) return;
        try (java.io.OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
            if(out == null) throw new java.io.IOException("Cannot open destination");
            out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            android.widget.Toast.makeText(this, "统计数据已导出", android.widget.Toast.LENGTH_SHORT).show();
        } catch(Exception e) { android.widget.Toast.makeText(this, "导出失败，请重试", android.widget.Toast.LENGTH_LONG).show(); }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        recordLastProcessExit();
        web = new WebView(this);
        web.setBackgroundColor(0xfff5f3ee);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        if(Build.VERSION.SDK_INT>=33)web.getSettings().setAlgorithmicDarkeningAllowed(false);
        else if(Build.VERSION.SDK_INT>=29)web.getSettings().setForceDark(WebSettings.FORCE_DARK_OFF);
        web.getSettings().setAllowFileAccessFromFileURLs(false);
        web.getSettings().setAllowUniversalAccessFromFileURLs(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "FocusNative");
        setContentView(web);
        TimerReceiver.createChannels(this);
        web.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
    }
    @Override protected void onResume() {
        super.onResume();
        visible = true;
        TimerReceiver.restoreCountdown(this);
        SupervisionForegroundService.sync(this);
        if(web != null) web.evaluateJavascript("window.refreshFocus && window.refreshFocus()", null);
    }
    @Override protected void onPause() {
        visible = false;
        super.onPause();
    }

    private void recordLastProcessExit() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            java.util.List<ApplicationExitInfo> exits = getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(null, 0, 1);
            if (exits.isEmpty()) return;
            ApplicationExitInfo last = exits.get(0);
            SharedPreferences preferences = FocusSupervisor.prefs(this);
            if (last.getTimestamp() <= preferences.getLong("lastReportedExit", 0)) return;
            String details = last.getDescription();
            String reason = details != null && details.contains("SwipeUpClean") ? "（SwipeUpClean）" : "";
            FocusSupervisor.writeDiagnostic(this, "上次进程退出 · 原因码 " + last.getReason() + reason
                    + " · 无障碍开关" + (FocusSupervisor.authorized(this) ? "开启" : "关闭"));
            preferences.edit().putLong("lastReportedExit", last.getTimestamp()).apply();
        } catch (RuntimeException error) {
            android.util.Log.w("FocusSupervisor", "Could not read process exit information");
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if(web != null && SHOW_TIMER.equals(intent.getAction()))
            web.evaluateJavascript("window.openFocusTimer && window.openFocusTimer()", null);
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if(request == 1 && web != null) {
            TimerReceiver.restoreCountdown(this);
            web.evaluateJavascript("window.refreshFocus && window.refreshFocus()", null);
        }
    }
    @Override public void onBackPressed() { if(web != null) web.evaluateJavascript("window.focusBack && window.focusBack()", r -> { if("false".equals(r)) super.onBackPressed(); }); else super.onBackPressed(); }
    class Bridge {
        @JavascriptInterface public void exportCsv(String csv, String filename) {
            runOnUiThread(() -> {
                pendingCsv = csv;
                try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE, filename), EXPORT_CSV); }
                catch(ActivityNotFoundException e) { pendingCsv = null; android.widget.Toast.makeText(MainActivity.this, "找不到文件保存工具", android.widget.Toast.LENGTH_LONG).show(); }
            });
        }
        @JavascriptInterface public void schedule(double millis, String mode) {
            runOnUiThread(() -> {
                TimerReceiver.schedule(MainActivity.this, (long) millis, mode);
                if (visible && "focus".equals(mode)) SupervisionForegroundService.sync(MainActivity.this);
            });
        }
        @JavascriptInterface public void cancel() { runOnUiThread(() -> TimerReceiver.cancel(MainActivity.this)); }
        @JavascriptInterface public void complete(double millis) { runOnUiThread(() -> TimerReceiver.complete(MainActivity.this, (long)millis)); }
        @JavascriptInterface public void timerAlerts(boolean countdown, boolean finished, boolean vibrate) {
            runOnUiThread(() -> TimerReceiver.setAlerts(MainActivity.this, countdown, finished, vibrate));
        }
        @JavascriptInterface public void guardConfig(String json, String taskRules) {
            try { new org.json.JSONObject(json); new org.json.JSONObject(taskRules); }
            catch (org.json.JSONException ignored) { return; }
            runOnUiThread(() -> {
                SharedPreferences preferences = FocusSupervisor.prefs(MainActivity.this);
                boolean changed = !json.equals(preferences.getString("config", ""));
                preferences.edit().putString("config", json).putString("taskRules", taskRules).apply();
                if (changed && visible) SupervisionForegroundService.sync(MainActivity.this);
            });
        }
        @JavascriptInterface public boolean guardPermission() {
            return FocusSupervisor.authorized(MainActivity.this);
        }
        @JavascriptInterface public void guardSettings(){runOnUiThread(()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));}
        @JavascriptInterface public String guardStatus() {
            if (!guardPermission()) return "未授权";
            if (!FocusSupervisor.connected) return "已授权，服务未连接";
            return FocusSupervisor.supervisionStatus(MainActivity.this, FocusSupervisor.config(MainActivity.this));
        }
        @JavascriptInterface public String guardDiagnostics() {
            return FocusSupervisor.prefs(MainActivity.this).getString("diagnostics", "[]");
        }
        @JavascriptInterface public void copyGuardDiagnostics(String text) {
            runOnUiThread(() -> {
                getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText("监督诊断", text));
            });
        }
        @JavascriptInterface public String guardLogs(){return FocusSupervisor.prefs(MainActivity.this).getString("logs","[]");}
        @JavascriptInterface public String installedApps(){
            org.json.JSONArray arr=new org.json.JSONArray(); java.util.Set<String> seen=new java.util.HashSet<>();
            android.content.pm.PackageManager pm=getPackageManager();
            java.util.List<android.content.pm.ResolveInfo> apps=pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0);
            apps.sort(new android.content.pm.ResolveInfo.DisplayNameComparator(pm));
            android.content.pm.ResolveInfo home=pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_DEFAULT_ONLY);
            String launcher=home!=null&&home.activityInfo!=null?home.activityInfo.packageName:"";
            for(android.content.pm.ResolveInfo r:apps){String pkg=r.activityInfo.packageName;if(pkg.equals(launcher)||pkg.equals(getPackageName())||pkg.equals("com.android.settings")||pkg.equals("com.android.systemui")||!seen.add(pkg))continue;
                try{arr.put(new org.json.JSONObject().put("pkg",pkg).put("name",r.loadLabel(pm).toString()));}catch(org.json.JSONException ignored){}
            }return arr.toString();
        }
        @JavascriptInterface public boolean exactEnabled() { return Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager.class).canScheduleExactAlarms(); }
        @JavascriptInterface public void openExactSettings() { runOnUiThread(() -> { if(Build.VERSION.SDK_INT >= 31) { try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))); } catch(ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } } }); }
        @JavascriptInterface public void notifications() { runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))); }
        @JavascriptInterface public boolean countdownEnabled() { return TimerReceiver.countdownEnabled(MainActivity.this); }
        @JavascriptInterface public void theme(boolean dark) { runOnUiThread(() -> { int c=dark?0xff18191c:0xfffaf5ee; getWindow().setStatusBarColor(c); getWindow().setNavigationBarColor(c); getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); }); }
    }
}
