package cn.norlive.focus.timer;

/** Shared by the alarm, service and UI. A deadline identifies one running countdown. */
public final class Deadline {
    private Deadline() {}

    public enum Action { IGNORE, REARM, COMPLETE }

    public static Action action(boolean running, boolean stopwatch, long end, long expected, long now) {
        if (!running || stopwatch || end <= 0 || (expected > 0 && expected != end)) {
            return Action.IGNORE;
        }
        return now < end ? Action.REARM : Action.COMPLETE;
    }

    public static int seconds(long end, long now) {
        if (end <= now) return 0;
        return (int) Math.min(Integer.MAX_VALUE, 1 + (end - now - 1) / 1000);
    }

    /** While asleep AlarmManager owns the wake-up. Do not wake the CPU for display ticks. */
    public static long waitMillis(long end, long now, boolean interactive) {
        if (end <= now) return 0;
        long left = end - now;
        return interactive ? 1 + (left - 1) % 1000 : Math.min(left, 60000);
    }
}
