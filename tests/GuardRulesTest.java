package cn.norlive.focus;
public class GuardRulesTest {
 static void eq(String actual,String expected){if(!java.util.Objects.equals(actual,expected))throw new AssertionError(actual+" != "+expected);}
 static String run(boolean sh,boolean rec,boolean com,boolean search,boolean video,String title,String ids){return GuardRules.evaluate(sh,rec,com,search,video,title,ids,true,true,true,true,true,"STM32、Linux","https://www.bilibili.com/video/BV1234567890");}
 public static void main(String[] args){
  eq(run(true,false,false,false,true,"STM32",""),"短视频页面");
  eq(run(false,false,false,true,false,"",""),null);
  eq(run(false,true,false,false,false,"",""),"推荐页面");
  eq(run(false,false,true,false,true,"STM32",""),"评论页面");
  eq(run(false,true,false,false,true,"Linux 入门",""),null);
  eq(run(false,false,false,false,true,"娱乐",""),"视频标题未匹配白名单");
  eq(run(false,false,false,false,true,"课程","BV1234567890"),null);
  eq(run(false,false,false,false,true,"",""),null);
  eq(run(false,false,false,false,false,"",""),null);
  check(GuardRules.biliShortActivity("com.bilibili.story.StoryPlayerActivity"));
  check(GuardRules.biliShortActivity("com.bilibili.vertical_video.PlayerActivity"));
  check(!GuardRules.biliShortActivity("tv.danmaku.bili.ui.HistoryActivity"));
  check(GuardRules.biliShortView("story_video_view_pager",false,null,null));
  check(GuardRules.biliShortView("tab_short",true,null,"竖屏短视频"));
  check(!GuardRules.biliShortView("story_card",false,"短视频",null));
  check(!GuardRules.biliShortView("tab_short",false,"短视频",null));
  System.out.println("16 guard rule tests passed");
 }
 static void check(boolean result){if(!result)throw new AssertionError("unexpected short-video classification");}
}
