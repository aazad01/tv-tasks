package io.github.aazad01.tvtasks;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Learns the hours when the TV is off or on its screensaver, from Android's own usage log. That log only goes back a
 * day, so each night's share is added up here. Plain Java, so it can be tested off the TV.
 */
final class QuietHours {
    /** What to ask the TV for: its screen going idle (the screensaver counts) and coming back, for the last day. */
    static final String COMMAND = "dumpsys usagestats | grep -E 'type=SCREEN_(NON_)?INTERACTIVE'";

    private static final Pattern EVENT = Pattern.compile("time=\"(\\d+)-(\\d+)-(\\d+) (\\d+):(\\d+):\\d+\" type=SCREEN_(NON_)?INTERACTIVE");
    /** Four weeks of an hour; beyond that the past counts for half, so new habits show. */
    private static final int FULL = 28 * 60;

    /** Minutes known and minutes idle, for each hour of the day. */
    final int[] known = new int[24], idle = new int[24];
    private long upTo;   // epoch minute already counted

    /** Reads what {@link #save} wrote; anything else starts afresh. */
    static QuietHours load(String saved) {
        QuietHours q = new QuietHours();
        try {
            String[] s = saved.split(",");
            if (s.length != 49) return q;
            long upTo = Long.parseLong(s[48]);
            for (int h = 0; h < 24; h++) {
                q.known[h] = Integer.parseInt(s[h]);
                q.idle[h] = Integer.parseInt(s[24 + h]);
            }
            q.upTo = upTo;
            return q;
        } catch (NumberFormatException e) {
            return new QuietHours();
        }
    }

    String save() {
        StringBuilder s = new StringBuilder();
        for (int m : known) s.append(m).append(',');
        for (int m : idle) s.append(m).append(',');
        return s.append(upTo).toString();
    }

    /** Adds the time since the last call that {@link #COMMAND}'s output covers. */
    void learn(String log, Calendar now) {
        long end = now.getTimeInMillis() / 60_000, from = -1;
        if (upTo > end) upTo = end;   // the clock was set back
        boolean quiet = false;
        Matcher m = EVENT.matcher(log);
        while (m.find()) {
            long at = new GregorianCalendar(num(m, 1), num(m, 2) - 1, num(m, 3), num(m, 4), num(m, 5)).getTimeInMillis() / 60_000;
            if (from >= 0) add(from, Math.min(at, end), quiet);
            from = at;
            quiet = m.group(6) != null;
        }
        if (from >= 0) add(from, end, quiet);
        if (from >= 0) upTo = end;
        for (int h = 0; h < 24; h++) {
            if (known[h] <= FULL) continue;
            known[h] /= 2;
            idle[h] /= 2;
        }
    }

    private static int num(Matcher m, int group) { return Integer.parseInt(m.group(group)); }

    private void add(long from, long to, boolean quiet) {
        Calendar c = new GregorianCalendar();
        for (long t = Math.max(from, upTo); t < to; t++) {
            c.setTimeInMillis(t * 60_000);
            int h = c.get(Calendar.HOUR_OF_DAY);
            known[h]++;
            if (quiet) idle[h]++;
        }
    }

    /** How much of this hour the TV is idle, in percent, or -1 if less than half an hour of it has been seen. */
    int percent(int hour) {
        return known[hour] < 30 ? -1 : 100 * idle[hour] / known[hour];
    }

    /** The two best hours: idle, with idle hours around them, and otherwise the closest to the middle of the night. */
    List<Integer> suggest() {
        List<Integer> best = new ArrayList<>();
        for (int h = 0; h < 24; h++) if (percent(h) >= 90) best.add(h);
        best.sort((a, b) -> score(b) != score(a) ? score(b) - score(a) : fromNight(a) != fromNight(b) ? fromNight(a) - fromNight(b) : a - b);
        return best.subList(0, Math.min(2, best.size()));
    }

    private int score(int h) {
        return 2 * percent(h) + Math.max(0, percent((h + 23) % 24)) + Math.max(0, percent((h + 1) % 24));
    }

    /** Half hours between the middle of this hour and 4:00 AM, either way round the clock. */
    private static int fromNight(int h) {
        int d = Math.abs(2 * h + 1 - 8);
        return Math.min(d, 48 - d);
    }
}
