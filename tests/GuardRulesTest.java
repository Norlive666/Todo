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
  System.out.println("9 guard rule tests passed");
 }
}
