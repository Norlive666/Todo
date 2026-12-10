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

        eq(windows.requestBack(100), true);
        // Temporary unknown windows end the current detection, not the Back cooldown.
        windows.enter(31, bili);
        windows.enter(32, "");
        windows.remove(31);
        windows.enter(33, bili);
        eq(windows.requestBack(550), false);
        eq(windows.requestBack(2099), false);
        eq(windows.requestBack(2100), true);
        System.out.println("16 window identity, re-entry and Back cooldown checks passed");
    }

    private static void eq(Object actual, Object expected) {
        if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected);
    }
}
