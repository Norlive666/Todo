package cn.norlive.focus;

public class GuardWindowStateTest {
    public static void main(String[] args) {
        GuardWindowState windows = new GuardWindowState();
        String bili = "tv.danmaku.bili";
        String home = "com.miui.home";
        windows.observe(31, bili, 100);
        eq(windows.packageFor(31), bili);
        eq(windows.enter(31, bili), true);
        eq(windows.enter(31, bili), false);
        windows.observe(4, home, 300);
        eq(windows.packageFor(4), home);
        eq(windows.enter(4, home), true);
        eq(windows.packageFor(8), "");
        // A resumed activity can reuse its window ID without sending a new activity event.
        eq(windows.recentWindow(1800), -1);
        eq(windows.packageFor(31), bili);
        eq(windows.enter(31, windows.packageFor(31)), true);
        // Once removed, a reused ID cannot inherit identity from its previous owner.
        windows.remove(31);
        eq(windows.packageFor(31), "");
        windows.observe(31, bili, 1900);
        eq(windows.recentWindow(2000), 31);
        windows.remove(31);
        eq(windows.recentWindow(2000), -1);
        windows.clear();
        eq(windows.packageFor(4), "");
        System.out.println("12 window identity and re-entry checks passed");
    }

    private static void eq(Object actual, Object expected) {
        if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected);
    }
}
