package cn.norlive.focus;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.accessibility.*;
import android.widget.Toast;
import org.json.*;
import java.util.*;

public class FocusSupervisor extends AccessibilityService {
    static final String PREF="focus_guard";
    static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREF, MODE_PRIVATE); }
    static boolean active(Context c) { return prefs(c).getLong("until",0)>System.currentTimeMillis(); }
    static volatile boolean connected;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private String currentPackage="", activity="", episodePackage="", episodeReason="", lastAction="";
    private int currentWindow=-1;
    private long windowChangedAt;
    private String episodeAction="toast";
    private long episodeStart=0, lastSeen=0, actionAt=0;
    private final Runnable recheck=()->{try{inspect();}catch(RuntimeException e){endEpisode();}};
    private final Runnable loop=new Runnable(){public void run(){recheck.run();handler.postDelayed(this,750);}};
    @Override protected void onServiceConnected(){super.onServiceConnected();connected=true;handler.removeCallbacks(loop);handler.post(loop);}
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(!active(this)) return;
        if(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName()!=null){
            String pkg=e.getPackageName().toString();
            int window=e.getWindowId();
            if(!pkg.equals(currentPackage)||window!=currentWindow)activity="";
            currentPackage=pkg;
            currentWindow=window;
            windowChangedAt=SystemClock.uptimeMillis();
            String cls=String.valueOf(e.getClassName());
            // Dialog/view class names are not reliable activity identifiers.
            if(cls.toLowerCase(Locale.ROOT).endsWith("activity"))activity=cls;
            handler.removeCallbacks(recheck);
            handler.post(recheck);
        }
    }
    @Override public void onInterrupt(){endEpisode();}
    @Override public boolean onUnbind(Intent i){disconnect();return super.onUnbind(i);}
    @Override public void onDestroy(){disconnect();super.onDestroy();}
    private void disconnect(){connected=false;handler.removeCallbacks(loop);handler.removeCallbacks(recheck);endEpisode();}
    private boolean isLauncher(String pkg){android.content.pm.ResolveInfo r=getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);return r!=null&&r.activityInfo!=null&&pkg.equals(r.activityInfo.packageName);}
    private JSONObject config(){try{return new JSONObject(prefs(this).getString("config","{}"));}catch(JSONException e){return new JSONObject();}}
    private boolean contains(JSONArray a,String value){if(a!=null)for(int i=0;i<a.length();i++)if(value.equals(a.optString(i)))return true;return false;}
    private void inspect(){
        JSONObject cfg=config(); long now=System.currentTimeMillis();
        if(!cfg.optBoolean("enabled") || !active(this) || !getSystemService(PowerManager.class).isInteractive() || getSystemService(KeyguardManager.class).isKeyguardLocked()){endEpisode();activity="";currentPackage="";currentWindow=-1;return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        String pkg=root==null||root.getPackageName()==null?"":root.getPackageName().toString();
        if(pkg.isEmpty() && SystemClock.uptimeMillis()-windowChangedAt<=1000)pkg=currentPackage;
        String reason=null; String action="toast";
        try {
            if(pkg.equals(getPackageName()) || pkg.equals("com.android.settings") || pkg.equals("com.android.systemui") || pkg.isEmpty() || isLauncher(pkg)) return;
            JSONObject rules=cfg.optJSONObject("rules");
            JSONObject rule=rules==null?null:rules.optJSONObject(pkg);
            if(rule==null || !rule.optBoolean("enabled",true))return;
            action=rule.optString("action","toast");
            String scope=rule.optString("scope","app");
            if("app".equals(scope))reason="限制应用";
            else if("keyword".equals(scope)&&root!=null&&root.getPackageName()!=null){
                if(pageMatches(root,rule.optString("words",""),0,new int[]{0}))reason="指定页面关键词";
            }
            else if("bili".equals(scope)&&GuardRules.bili(pkg)){
                Page p=new Page(); if(root!=null&&root.getPackageName()!=null)collect(root,p,0);
                String cls=pkg.equals(currentPackage)&&(root==null||root.getWindowId()==currentWindow)?activity.toLowerCase(Locale.ROOT):"";
                boolean sh=GuardRules.biliShortActivity(cls)||p.shortPage;
                boolean search=cls.contains("searchactivity")||p.search;
                boolean video=cls.contains("videodetail")||cls.contains("videoplayer")||p.video;
                String kw=rule.optString("keywords",cfg.optString("keywords","")); String courses=rule.optString("courses",cfg.optString("courses",""));
                try { JSONObject override=new JSONObject(prefs(this).getString("taskRules","{}"));if(!override.optString("keywords").trim().isEmpty())kw=override.optString("keywords");if(!override.optString("courses").trim().isEmpty())courses=override.optString("courses"); }catch(JSONException ignored){}
                reason=GuardRules.evaluate(sh,p.recommend,p.comment,search,video,p.title,p.ids,rule.optBoolean("short",cfg.optBoolean("short",true)),rule.optBoolean("recommend",cfg.optBoolean("recommend",false)),rule.optBoolean("comments",cfg.optBoolean("comments",false)),rule.optBoolean("search",cfg.optBoolean("search",true)),rule.optBoolean("restrict",cfg.optBoolean("restrict",false)),kw,courses);
            }
        } finally {if(root!=null)root.recycle(); if(reason==null)endEpisode();}
        if(reason==null)return;
        if(!pkg.equals(episodePackage)||!reason.equals(episodeReason)||!action.equals(episodeAction)){endEpisode();episodePackage=pkg;episodeReason=reason;episodeAction=action;episodeStart=now;lastSeen=now;writeEpisode();}
        else {lastSeen=now;writeEpisode();}
        String key=pkg+"/"+reason+"/"+action;
        boolean exit="home".equals(action)||"back".equals(action);
        if(!key.equals(lastAction)||(exit&&SystemClock.elapsedRealtime()-actionAt>2000)){
            lastAction=key;actionAt=SystemClock.elapsedRealtime();
            if(active(this))applyAction(action,pkg,reason);
        }
    }
    private boolean pageMatches(AccessibilityNodeInfo n,String words,int depth,int[] visited){
        if(depth>25||visited[0]++>=350||!n.isVisibleToUser()||n.isPassword()||n.isEditable())return false;
        // Inspect only selected app, and never persist matched text.
        if(GuardRules.match(n.getText()==null?null:n.getText().toString(),words)||GuardRules.match(n.getContentDescription()==null?null:n.getContentDescription().toString(),words)||GuardRules.match(n.getViewIdResourceName(),words))return true;
        for(int i=0;i<n.getChildCount()&&visited[0]<350;i++){AccessibilityNodeInfo child=n.getChild(i);if(child!=null)try{if(pageMatches(child,words,depth+1,visited))return true;}finally{child.recycle();}}
        return false;
    }
    private void applyAction(String action,String pkg,String reason){
        if("record".equals(action))return;
        if("home".equals(action)){
            if(performGlobalAction(GLOBAL_ACTION_HOME))return;
            try{
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }catch(ActivityNotFoundException | SecurityException ignored){}
        } else if("back".equals(action)){
            if(performGlobalAction(GLOBAL_ACTION_BACK))return;
        } else if("notify".equals(action)){
            NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm.areNotificationsEnabled()){
                NotificationChannel c=new NotificationChannel("focus_guard_alerts","专注监督提醒",NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(c);
                NotificationChannel actual=nm.getNotificationChannel("focus_guard_alerts");
                if(actual!=null&&actual.getImportance()!=NotificationManager.IMPORTANCE_NONE){
                    String name=pkg;try{name=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){}
                    PendingIntent tap=PendingIntent.getActivity(this,74,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                    try{nm.notify(74,new Notification.Builder(this,"focus_guard_alerts").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("现在是专注时间").setContentText(name+" · "+reason).setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build());return;}catch(SecurityException ignored){}
                }
            }
        }
        Toast.makeText(this,"专注监督："+reason+"，请返回学习",Toast.LENGTH_SHORT).show();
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
