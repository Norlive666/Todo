package cn.norlive.focus

import cn.norlive.focus.guard.GuardRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardRulesTest {
    private fun eval(
        shortPage: Boolean = false,
        recommend: Boolean = false,
        comment: Boolean = false,
        search: Boolean = false,
        video: Boolean = false,
        title: String = "",
        ids: String = ""
    ): String? = GuardRules.evaluateBilibili(
        shortPage = shortPage,
        recommend = recommend,
        comment = comment,
        search = search,
        video = video,
        title = title,
        visibleIds = ids,
        blockShort = true,
        blockRecommend = true,
        blockComments = true,
        allowSearch = true,
        restrictVideo = true,
        keywords = "STM32、Linux",
        courses = "https://www.bilibili.com/video/BV1234567890"
    )

    @Test
    fun bilibiliPageClassificationAndWhitelist() {
        assertEquals("短视频页面", eval(shortPage = true, video = true, title = "STM32"))
        assertNull(eval(search = true))
        assertEquals("推荐页面", eval(recommend = true))
        assertEquals("评论页面", eval(comment = true, video = true, title = "STM32"))
        assertNull(eval(recommend = true, video = true, title = "Linux 入门"))
        assertEquals("视频标题未匹配白名单", eval(video = true, title = "娱乐"))
        assertNull(eval(video = true, title = "课程", ids = "BV1234567890"))
        assertNull(eval(video = true, title = ""))
        assertNull(eval())
    }

    @Test
    fun shortVideoActivityAndViewDetection() {
        assertTrue(GuardRules.isBiliShortActivity("com.bilibili.story.StoryPlayerActivity"))
        assertTrue(GuardRules.isBiliShortActivity("com.bilibili.video.story.StoryVideoActivity"))
        assertTrue(GuardRules.isBiliShortActivity("com.bilibili.video.story.StoryTransparentActivity"))
        assertTrue(GuardRules.isBiliShortActivity("com.bilibili.vertical_video.PlayerActivity"))
        assertFalse(GuardRules.isBiliShortActivity("tv.danmaku.bili.ui.HistoryActivity"))
        assertTrue(GuardRules.isBiliVideoActivity("com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"))
        assertTrue(GuardRules.isBiliVideoActivity("com.bilibili.video.videodetail.VideoDetailsActivity"))
        assertTrue(GuardRules.isBiliShortView("story_video_view_pager", false, null, null))
        assertTrue(GuardRules.isBiliShortView("story_ctrl_router", false, null, null))
        assertTrue(GuardRules.isBiliShortView("vertical_container", false, null, null))
        assertTrue(GuardRules.isBiliShortView("tab_short", true, null, "竖屏短视频"))
        assertFalse(GuardRules.isBiliShortView("story_card", false, "短视频", null))
        assertFalse(GuardRules.isBiliShortView("tab_short", false, "短视频", null))
    }
}
