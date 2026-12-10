package cn.norlive.focus;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.view.accessibility.*;
import android.widget.Toast;
import org.json.*;
import java.util.*;

public class FocusSupervisor extends AccessibilityService {
    static final String PREF="focus_guard";
    static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREF, MODE_PRIVATE); }
    static boolean active(Context context) {
        SharedPreferences settings = prefs(context);
        long until = settings.getLong("until", 0);
        return until > System.currentTimeMillis() && until != settings.getLong("supervisionStoppedFor", 0);
    }

    static void stopCurrentRound(Context context) {
        SharedPreferences settings = prefs(context);
        long until = settings.getLong("until", 0);
        if (!active(context)) return;
        settings.edit().putLong("supervisionStoppedFor", until).apply();
        writeDiagnostic(context, "已停止本轮监督，番茄计时继续");
    }
    static boolean authorized(Context context) {
        String value = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (value == null) return false;
        ComponentName service = new ComponentName(context, FocusSupervisor.class);
        for (String name : value.split(":")) {
            if (service.equals(ComponentName.unflattenFromString(name))) return true;
        }
        return false;
    }
    static volatile boolean connected;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final GuardWindowState windows = new GuardWindowState();
    private String currentPackage = "", activity = "", episodePackage = "", episodeReason = "", lastAction = "";
    private int currentWindow = -1;
    private String lastDecision = "";
    private String episodeAction = "toast";
    private long episodeStart = 0, lastSeen = 0, actionAt = 0;

    private final Runnable recheck = () -> {
        try {
            inspect();
        } catch (RuntimeException error) {
            decision("检查失败 · " + error.getClass().getSimpleName());
            endEpisode();
        }
    };
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            recheck.run();
            JSONObject cfg = config(FocusSupervisor.this);
            if (active(FocusSupervisor.this) && cfg.optBoolean("enabled") && hasEnabledRule(cfg)) {
                handler.postDelayed(this, 750);
            }
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener sessionListener = (settings, key) -> {
        if ("until".equals(key) || "config".equals(key) || "supervisionStoppedFor".equals(key)) {
            refreshLoop();
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        diagnostics("无障碍服务已连接");
        prefs(this).registerOnSharedPreferenceChangeListener(sessionListener);
        refreshLoop();
    }

    private void refreshLoop() {
        handler.removeCallbacks(loop);
        if (connected) handler.post(loop);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!active(this)) return;
        JSONObject cfg = config(this);
        if (!cfg.optBoolean("enabled") || !hasEnabledRule(cfg)) return;
        int type = event.getEventType();
        int window = event.getWindowId();
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED && Build.VERSION.SDK_INT >= 28
                && (event.getWindowChanges() & AccessibilityEvent.WINDOWS_CHANGE_REMOVED) != 0) {
            windows.remove(window);
            if (windows.isForeground(window)) endEpisode();
            if (window == currentWindow) {
                currentWindow = -1;
                currentPackage = "";
                activity = "";
            }
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getPackageName() != null) {
            String pkg = event.getPackageName().toString();
            if (!pkg.equals(currentPackage) || window != currentWindow) activity = "";
            currentPackage = pkg;
            currentWindow = window;
            windows.observe(window, pkg, SystemClock.uptimeMillis());
            String cls = String.valueOf(event.getClassName());
            if (cls.toLowerCase(Locale.ROOT).endsWith("activity")) activity = cls;
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            handler.removeCallbacks(recheck);
            handler.post(recheck);
        }
    }

    @Override public void onInterrupt() {
        diagnostics("无障碍反馈被中断");
        endEpisode();
    }
    @Override public boolean onUnbind(Intent intent) { disconnect(); return super.onUnbind(intent); }
    @Override public void onDestroy() { disconnect(); super.onDestroy(); }

    private void disconnect() {
        if (connected) diagnostics("无障碍服务已断开");
        connected = false;
        prefs(this).unregisterOnSharedPreferenceChangeListener(sessionListener);
        if (!authorized(this)) stopService(new Intent(this, SupervisionForegroundService.class));
        handler.removeCallbacks(loop);
        handler.removeCallbacks(recheck);
        windows.clear();
        endEpisode();
    }

    private boolean isLauncher(String pkg){android.content.pm.ResolveInfo r=getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);return r!=null&&r.activityInfo!=null&&pkg.equals(r.activityInfo.packageName);}
    private boolean excluded(String pkg) {
        return pkg.equals(getPackageName()) || pkg.equals("com.android.settings")
                || pkg.equals("com.android.systemui") || isLauncher(pkg);
    }

    static JSONObject config(Context context) {
        try { return new JSONObject(prefs(context).getString("config", "{}")); }
        catch (JSONException error) { return new JSONObject(); }
    }

    static boolean hasEnabledRule(JSONObject config) {
        JSONObject rules = config.optJSONObject("rules");
        if (rules == null) return false;
        Iterator<String> packages = rules.keys();
        while (packages.hasNext()) {
            JSONObject rule = rules.optJSONObject(packages.next());
            if (rule != null && rule.optBoolean("enabled", true)) return true;
        }
        return false;
    }

    static String supervisionStatus(Context context, JSONObject config) {
        if (!config.optBoolean("enabled")) return "监督已关闭";
        if (!hasEnabledRule(config)) return "没有启用的规则";
        if (!active(context)) {
            return prefs(context).getLong("until", 0) > System.currentTimeMillis()
                    ? "本轮监督已停止" : "等待专注计时";
        }
        if (!context.getSystemService(PowerManager.class).isInteractive()
                || context.getSystemService(KeyguardManager.class).isKeyguardLocked()) return "等待屏幕解锁";
        return "监督中";
    }

    private AccessibilityWindowInfo foreground(List<AccessibilityWindowInfo> list) {
        AccessibilityWindowInfo activeWindow = null;
        for (AccessibilityWindowInfo window : list) {
            if (window.isFocused()) return window;
            if (activeWindow == null && window.isActive()) activeWindow = window;
        }
        return activeWindow;
    }

    private static String nodePackage(AccessibilityNodeInfo node) {
        return node == null || node.getPackageName() == null ? "" : node.getPackageName().toString();
    }

    private void inspect() {
        JSONObject cfg = config(this);
        String status = supervisionStatus(this, cfg);
        if (!"监督中".equals(status)) {
            decision(status);
            endEpisode();
            windows.clear();
            currentPackage = "";
            currentWindow = -1;
            activity = "";
            return;
        }

        List<AccessibilityWindowInfo> list = getWindows();
        AccessibilityWindowInfo window = foreground(list);
        AccessibilityNodeInfo root = null;
        String pkg = "", source = "", reason = null, action = "toast";
        int windowId = -1;
        long now = System.currentTimeMillis();
        try {
            if (window != null) {
                if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                    decision("当前焦点是系统窗口，等待应用窗口");
                    return;
                }
                windowId = window.getId();
                pkg = windows.packageFor(windowId);
                if (!pkg.isEmpty()) source = "窗口事件";
                else {
                    root = window.getRoot();
                    pkg = nodePackage(root);
                    if (!pkg.isEmpty()) {
                        source = "窗口根节点";
                        windows.remember(windowId, pkg);
                    }
                }
            } else if (list.isEmpty()) {
                root = getRootInActiveWindow();
                pkg = nodePackage(root);
                if (!pkg.isEmpty()) {
                    windowId = root.getWindowId();
                    source = "活动根节点";
                    windows.remember(windowId, pkg);
                } else {
                    windowId = windows.recentWindow(SystemClock.uptimeMillis());
                    pkg = windows.packageFor(windowId);
                    if (!pkg.isEmpty()) source = "近期窗口事件";
                }
            }
            if (pkg.isEmpty()) {
                if (windowId >= 0 && windows.enter(windowId, "")) endEpisode();
                decision("监督中 · 未取得当前窗口的应用包名");
                return;
            }
            if (windows.enter(windowId, pkg)) endEpisode();
            if (excluded(pkg)) {
                decision("离开受监督应用 · 当前为桌面、系统或 Focus");
                return;
            }
            JSONObject rules = cfg.optJSONObject("rules");
            JSONObject rule = rules == null ? null : rules.optJSONObject(pkg);
            if (rule == null || !rule.optBoolean("enabled", true)) {
                decision("当前应用没有启用的规则");
                return;
            }
            action = rule.optString("action", "toast");
            String scope = rule.optString("scope", "app");
            if (!"app".equals(scope) && root == null && window != null) root = window.getRoot();
            boolean ownRoot = pkg.equals(nodePackage(root));
            if("app".equals(scope))reason="限制应用";
            else if("keyword".equals(scope)&&ownRoot){
                if(pageMatches(root,rule.optString("words",""),0,new int[]{0}))reason="指定页面关键词";
            }
            else if("bili".equals(scope)&&GuardRules.bili(pkg)){
                Page p=new Page(); if(ownRoot)collect(root,p,0);
                String cls=pkg.equals(currentPackage)&&windowId==currentWindow?activity.toLowerCase(Locale.ROOT):"";
                boolean sh=GuardRules.biliShortActivity(cls)||p.shortPage;
                boolean search=cls.contains("searchactivity")||p.search;
                boolean video=cls.contains("videodetail")||cls.contains("videoplayer")||p.video;
                String kw=rule.optString("keywords",cfg.optString("keywords","")); String courses=rule.optString("courses",cfg.optString("courses",""));
                try { JSONObject override=new JSONObject(prefs(this).getString("taskRules","{}"));if(!override.optString("keywords").trim().isEmpty())kw=override.optString("keywords");if(!override.optString("courses").trim().isEmpty())courses=override.optString("courses"); }catch(JSONException ignored){}
                reason=GuardRules.evaluate(sh,p.recommend,p.comment,search,video,p.title,p.ids,rule.optBoolean("short",cfg.optBoolean("short",true)),rule.optBoolean("recommend",cfg.optBoolean("recommend",false)),rule.optBoolean("comments",cfg.optBoolean("comments",false)),rule.optBoolean("search",cfg.optBoolean("search",true)),rule.optBoolean("restrict",cfg.optBoolean("restrict",false)),kw,courses);
            }
            if (reason == null) decision(pkg + " · " + scope + (ownRoot ? " · 页面未命中" : " · 没有可用页面节点"));
            else decision(pkg + " · " + source + " · 命中 " + scope + " / " + action);
        } finally {
            if (root != null) root.recycle();
            for (AccessibilityWindowInfo info : list) info.recycle();
            if (reason == null) endEpisode();
        }
        if(reason==null)return;
        if(!pkg.equals(episodePackage)||!reason.equals(episodeReason)||!action.equals(episodeAction)){endEpisode();episodePackage=pkg;episodeReason=reason;episodeAction=action;episodeStart=now;lastSeen=now;writeEpisode();}
        else {lastSeen=now;writeEpisode();}
        String key=pkg+"/"+reason+"/"+action;
        boolean exit="home".equals(action)||"back".equals(action);
        long actionTime = SystemClock.elapsedRealtime();
        if ((!key.equals(lastAction) || (exit && actionTime - actionAt >= 2000))
                && (!"back".equals(action) || windows.requestBack(actionTime))) {
            lastAction = key;
            actionAt = actionTime;
            if (active(this)) diagnostics(pkg + " · " + action + " · " + applyAction(action, pkg, reason));
        }
    }
    private boolean pageMatches(AccessibilityNodeInfo n,String words,int depth,int[] visited){
        if(depth>25||visited[0]++>=350||!n.isVisibleToUser()||n.isPassword()||n.isEditable())return false;
        // Inspect only selected app, and never persist matched text.
        if(GuardRules.match(n.getText()==null?null:n.getText().toString(),words)||GuardRules.match(n.getContentDescription()==null?null:n.getContentDescription().toString(),words)||GuardRules.match(n.getViewIdResourceName(),words))return true;
        for(int i=0;i<n.getChildCount()&&visited[0]<350;i++){AccessibilityNodeInfo child=n.getChild(i);if(child!=null)try{if(pageMatches(child,words,depth+1,visited))return true;}finally{child.recycle();}}
        return false;
    }
    private String applyAction(String action,String pkg,String reason){
        if("record".equals(action))return "已记录";
        String fallback = "";
        if("home".equals(action)){
            if(performGlobalAction(GLOBAL_ACTION_HOME))return "系统已接受返回桌面";
            try{
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "系统返回桌面失败，已请求打开桌面";
            }catch(ActivityNotFoundException | SecurityException ignored){ fallback = "返回桌面失败，"; }
        } else if("back".equals(action)){
            if(performGlobalAction(GLOBAL_ACTION_BACK))return "系统已接受返回上一页";
            fallback = "返回上一页失败，";
        } else if("notify".equals(action)){
            NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm.areNotificationsEnabled()){
                NotificationChannel c=new NotificationChannel("focus_guard_alerts","专注监督提醒",NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(c);
                NotificationChannel actual=nm.getNotificationChannel("focus_guard_alerts");
                if(actual!=null&&actual.getImportance()!=NotificationManager.IMPORTANCE_NONE){
                    String name=pkg;try{name=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){}
                    PendingIntent tap=PendingIntent.getActivity(this,74,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                    try{nm.notify(74,new Notification.Builder(this,"focus_guard_alerts").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("现在是专注时间").setContentText(name+" · "+reason).setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build());return "已提交通知";}catch(SecurityException ignored){}
                }
            }
            fallback = "通知不可用，";
        }
        Toast.makeText(this,"专注监督："+reason+"，请返回学习",Toast.LENGTH_SHORT).show();
        return fallback + "已请求轻度提醒";
    }

    private void decision(String message) {
        if (message.equals(lastDecision)) return;
        lastDecision = message;
        diagnostics(message);
    }

    private void diagnostics(String message) { writeDiagnostic(this, message); }

    static void writeDiagnostic(Context context, String message) {
        SharedPreferences settings = prefs(context);
        try {
            JSONArray rows = new JSONArray(settings.getString("diagnostics", "[]"));
            JSONArray recent = new JSONArray();
            for (int i = Math.max(0, rows.length() - 59); i < rows.length(); i++) {
                recent.put(rows.get(i));
            }
            recent.put(new JSONObject().put("time", System.currentTimeMillis()).put("message", message));
            settings.edit().putString("diagnostics", recent.toString()).apply();
        } catch (JSONException error) {
            android.util.Log.w("FocusSupervisor", "Could not store diagnostic entry");
        }
    }
    private static class Page {boolean shortPage,search,video,recommend,comment;int nodes;String title="",ids="";}
    private void collect(AccessibilityNodeInfo n,Page p,int depth){
        if(depth>25||p.nodes++>=350||!n.isVisibleToUser()||n.isPassword()||n.isEditable())return;
        String id=n.getViewIdResourceName();id=id==null?"":id.toLowerCase(Locale.ROOT);String suffix=id.substring(id.lastIndexOf('/')+1);
        // Candidate IDs: require a real page-level container, not a tab label or card.
        p.shortPage|=GuardRules.biliShortView(suffix,n.isSelected(),n.getText(),n.getContentDescription());
        p.search|=suffix.matches("search_(root|result_container|result_list|result_recycler)");
        p.recommend|=suffix.matches("(recommend|home_recommend|feed)_(root|container|recycler|list)");
        p.comment|=suffix.matches("(comment|reply)_(root|dialog|panel|sheet)");
        if(suffix.matches("(video|archive|player|ugc|detail|video_detail)_title")){p.video=true;CharSequence text=n.getText();if(text==null)text=n.getContentDescription();if(text!=null&&p.title.isEmpty())p.title=text.toString();}
        if(suffix.matches("(video|archive|player|ugc|detail)_(bvid|bv_id|id)")){CharSequence text=n.getText();if(text!=null)p.ids+= " "+text;}
        p.video|=suffix.matches("(video_detail|video_player|player)_(root|container|view)");
        for(int i=0;i<n.getChildCount()&&p.nodes<350;i++){AccessibilityNodeInfo child=n.getChild(i);if(child!=null)try{collect(child,p,depth+1);}finally{child.recycle();}}
    }
    private void endEpisode(){if(episodeStart!=0)writeEpisode();episodeStart=0;lastSeen=0;episodePackage="";episodeReason="";lastAction="";}
    private void writeEpisode(){if(episodeStart==0)return;try{
        JSONArray arr=new JSONArray(prefs(this).getString("logs","[]")); JSONObject row=new JSONObject().put("start",episodeStart).put("end",lastSeen).put("seconds",Math.max(0,(lastSeen-episodeStart)/1000)).put("app",episodePackage).put("reason",episodeReason).put("action",episodeAction);
        int len=arr.length();if(len>0&&arr.getJSONObject(len-1).optLong("start")==episodeStart)arr.put(len-1,row);else arr.put(row);
        prefs(this).edit().putString("logs",arr.toString()).apply();
    }catch(JSONException ignored){}}
}
