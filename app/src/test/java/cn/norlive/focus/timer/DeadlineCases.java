package cn.norlive.focus.timer;

import static cn.norlive.focus.timer.Deadline.Action.*;

/** Runs from JUnit or directly with an ordinary host JDK. */
public final class DeadlineCases {
    private static void expect(boolean ok, String scenario) {
        if (!ok) throw new AssertionError(scenario);
    }

    public static void runAll() {
        long end = 1800000060000L;
        expect(Deadline.action(true,false,end,end,end+11000) == COMPLETE, "screen off, 11 s late");
        expect(Deadline.seconds(end,end+11000)==0, "never display -00:11");
        expect(Deadline.action(true,false,end,end,end) == COMPLETE, "on time");
        expect(Deadline.action(true,false,end,end,end-1) == REARM, "1 ms early");
        expect(Deadline.action(true,false,end+5000,end,end+7000) == IGNORE, "stale previous alarm");
        expect(Deadline.action(false,false,0,end,end+1000) == IGNORE, "paused");
        expect(Deadline.action(true,true,0,-1,end+11000) == IGNORE, "stopwatch");
        expect(Deadline.action(true,false,end,-1,end+11000) == COMPLETE, "cold restart");
        expect(Deadline.waitMillis(end,end+11000,false)==0, "no sleep when overdue");
        expect(Deadline.waitMillis(end,end-1,true)==1, "final millisecond");
        expect(Deadline.waitMillis(end,end-100001,false)==60000, "screen-off check");
        // Alarm, service, app resume and widget can all arrive for a single deadline.
        for (boolean auto : new boolean[]{false,true}) {
            long current = end;
            int writes = 0;
            for (int n=0; n<4; n++) {
                if (Deadline.action(current>0,false,current,end,end+11000+n)==COMPLETE) {
                    writes++;
                    current = auto ? end+311000 : 0;
                }
            }
            expect(writes==1, "duplicate callbacks, auto="+auto);
        }
        for (long left = -11000; left <= 180*60000; left += 37) {
            long now = end-left;
            int seconds = Deadline.seconds(end,now);
            expect(seconds == Math.max(0, (int)Math.ceil(left/1000.0)), "rounding");
            for (boolean screen : new boolean[]{false,true}) {
                long wait = Deadline.waitMillis(end,now,screen);
                expect(left<=0 ? wait==0 : wait>0 && wait<=left, "next check does not skip deadline");
            }
        }
    }

    public static void main(String[] args) {
        runAll();
        System.out.println("Deadline cases passed, including -00:11, early/duplicate events and 0-180 min sweeps.");
    }
}
