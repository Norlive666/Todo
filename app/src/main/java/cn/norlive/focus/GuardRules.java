package cn.norlive.focus;

import java.util.Locale;
import java.util.regex.*;

/** Pure rule evaluator: never receives or stores screenshots. */
final class GuardRules {
    private static final Pattern BILI_SHORT_ACTIVITY = Pattern.compile("(?i)(?:^|[.$])(?:story|vertical_?video|short_?video)(?:[a-z0-9_$]*activity|\\.)");
    private static final Pattern BILI_SHORT_VIEW = Pattern.compile("(?:story(?:_video)?|vertical(?:_video)?|short_video)_(?:root|container|pager|view_?pager|recycler|player)");

    static boolean bili(String p) { return "tv.danmaku.bili".equals(p) || "com.bilibili.app.in".equals(p); }
    static boolean biliShortActivity(String activity) { return BILI_SHORT_ACTIVITY.matcher(activity).find(); }
    static boolean biliShortView(String id, boolean selected, CharSequence text, CharSequence description) {
        return BILI_SHORT_VIEW.matcher(id).matches() ||
                (selected && (shortLabel(text) || shortLabel(description)));
    }
    private static boolean shortLabel(CharSequence value) {
        if(value == null) return false;
        String label = value.toString().trim();
        return "短视频".equals(label) || "竖屏短视频".equals(label);
    }

    static boolean match(String text, String csv) {
        if (text == null || csv == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String x : csv.split("[,，、;；\\n]+")) {
            String k=x.trim().toLowerCase(Locale.ROOT);
            if(k.isEmpty()) continue;
            Matcher m=Pattern.compile("(?i)BV[0-9a-z]{10}").matcher(k);
            if(m.find()) k=m.group().toLowerCase(Locale.ROOT);
            if(lower.contains(k)) return true;
        }
        return false;
    }
    static String evaluate(boolean shortPage, boolean recommend, boolean comment, boolean search, boolean video,
                           String title, String visibleIds, boolean blockShort, boolean blockRecommend, boolean blockComments,
                           boolean allowSearch, boolean restrictVideo, String keywords, String courses) {
        // Explicit short-video restrictions cannot be overridden by incidental text.
        if(blockShort && shortPage) return "短视频页面";
        if(search) return allowSearch ? null : "搜索页面";
        if(blockComments && comment) return "评论页面";
        if(blockRecommend && recommend && !video) return "推荐页面";
        if(restrictVideo && video && title != null && !title.trim().isEmpty()
                && !match(title,keywords) && !match(title+" "+visibleIds,courses)) return "视频标题未匹配白名单";
        // Fail open on inaccessible/unknown title: don't interrupt a possible course.
        return null;
    }
}
