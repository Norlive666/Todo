package cn.norlive.focus;

import java.util.LinkedHashMap;
import java.util.Map;

/** Window events identify a package even when its view hierarchy is unavailable. */
final class GuardWindowState {
    private final Map<Integer, String> packages = new LinkedHashMap<>();
    private int latest = -1;
    private long latestAt;
    private int foreground = -1;
    private String foregroundPackage = "";
    private long nextBackAt;

    void observe(int window, String pkg, long now) {
        if (window < 0 || pkg.isEmpty()) return;
        remember(window, pkg);
        latest = window;
        latestAt = now;
    }

    void remember(int window, String pkg) {
        if (window < 0 || pkg.isEmpty()) return;
        if (!packages.containsKey(window) && packages.size() >= 24) {
            packages.remove(packages.keySet().iterator().next());
        }
        packages.put(window, pkg);
    }

    void remove(int window) {
        packages.remove(window);
        if (latest == window) latest = -1;
    }

    String packageFor(int window) { return packages.getOrDefault(window, ""); }

    int recentWindow(long now) { return latest >= 0 && now - latestAt <= 1000 ? latest : -1; }

    boolean enter(int window, String pkg) {
        if (foreground == window && foregroundPackage.equals(pkg)) return false;
        foreground = window;
        foregroundPackage = pkg;
        return true;
    }

    boolean isForeground(int window) { return foreground >= 0 && foreground == window; }

    boolean requestBack(long now) {
        if (now < nextBackAt) return false;
        nextBackAt = now + 2000;
        return true;
    }

    void clear() {
        packages.clear();
        latest = -1;
        foreground = -1;
        foregroundPackage = "";
    }
}
