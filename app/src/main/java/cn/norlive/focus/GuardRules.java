package cn.norlive.focus;

import java.util.Locale;
import java.util.regex.*;

/** Pure rule evaluator: never receives or stores screenshots. */
final class GuardRules {
    static boolean bili(String p) { return "tv.danmaku.bili".equals(p) || "com.bilibili.app.in".equals(p); }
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
