package cn.norlive.focus.guard

import java.util.Locale
import java.util.regex.Pattern

/** Pure rule evaluator: never receives or stores screenshots or user input text. */
object GuardRules {
    private val BILI_SHORT_ACTIVITY: Pattern = Pattern.compile(
        "(?i)(?:^|[.$])(?:story|vertical_?video|short_?video)(?:[a-z0-9_$]*activity|\\.)"
    )
    private val BILI_VIDEO_ACTIVITY: Pattern = Pattern.compile(
        "(?i)(?:videodetail|videoplayer|unitedbizdetails|videodetails)(?:[a-z0-9_$]*activity)?"
    )
    private val BILI_SHORT_VIEW: Pattern = Pattern.compile(
        "(?:story_ctrl_router|vertical_container|(?:story(?:_video)?|vertical(?:_video)?|short_video)_(?:root|container|pager|view_?pager|recycler|player|ctrl_router|like|reply|share|danmaku|video))"
    )
    private val BV_PATTERN: Pattern = Pattern.compile("(?i)BV[0-9a-z]{10}")

    fun isBilibili(pkg: String): Boolean =
        pkg == "tv.danmaku.bili" || pkg == "com.bilibili.app.in"

    fun isBiliShortActivity(activity: String): Boolean =
        BILI_SHORT_ACTIVITY.matcher(activity).find()

    fun isBiliVideoActivity(activity: String): Boolean =
        BILI_VIDEO_ACTIVITY.matcher(activity).find()

    fun isBiliShortView(
        idSuffix: String,
        selected: Boolean,
        text: CharSequence?,
        description: CharSequence?
    ): Boolean {
        return BILI_SHORT_VIEW.matcher(idSuffix).matches() ||
            (selected && (isShortLabel(text) || isShortLabel(description)))
    }

    private fun isShortLabel(value: CharSequence?): Boolean {
        if (value == null) return false
        val label = value.toString().trim()
        return label == "短视频" || label == "竖屏短视频"
    }

    fun match(text: String?, csv: String?): Boolean {
        if (text.isNullOrEmpty() || csv.isNullOrEmpty()) return false
        val lower = text.lowercase(Locale.ROOT)
        for (raw in csv.split(Regex("[,，、;；\\n]+"))) {
            var keyword = raw.trim().lowercase(Locale.ROOT)
            if (keyword.isEmpty()) continue
            val bvMatcher = BV_PATTERN.matcher(keyword)
            if (bvMatcher.find()) {
                keyword = bvMatcher.group().lowercase(Locale.ROOT)
            }
            if (lower.contains(keyword)) return true
        }
        return false
    }

    fun evaluateBilibili(
        shortPage: Boolean,
        recommend: Boolean,
        comment: Boolean,
        search: Boolean,
        video: Boolean,
        title: String?,
        visibleIds: String?,
        blockShort: Boolean,
        blockRecommend: Boolean,
        blockComments: Boolean,
        allowSearch: Boolean,
        restrictVideo: Boolean,
        keywords: String?,
        courses: String?
    ): String? {
        if (blockShort && shortPage) return "短视频页面"
        if (search) return if (allowSearch) null else "搜索页面"
        if (blockComments && comment) return "评论页面"
        if (blockRecommend && recommend && !video) return "推荐页面"
        if (restrictVideo && video && !title.isNullOrBlank() &&
            !match(title, keywords) &&
            !match("$title ${visibleIds.orEmpty()}", courses)
        ) {
            return "视频标题未匹配白名单"
        }
        // Fail open on inaccessible/unknown title so courses are not accidentally interrupted.
        return null
    }
}
