package io.github.aazad01.tvtasks;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** When the monthly restart may happen. Plain Java, so every case can be tested off the TV. */
final class RestartRule {
    private RestartRule() {}

    static final int DEFAULT_HOUR = 3;
    /** The alarm may come up to WINDOW minutes past the hour; after LAST_MINUTE it is too late. */
    static final int WINDOW = 10, LAST_MINUTE = 15;

    /** Null when it is time for the month's restart, otherwise why not. */
    static String notNow(Calendar now, String lastMonth, int hour) {
        if (month(now).equals(lastMonth)) return "already restarted this month";
        if (now.get(Calendar.DAY_OF_WEEK) != Calendar.TUESDAY) return "it only restarts on a Tuesday";
        // Never late: an alarm that comes hours after its time must not restart the TV in the daytime.
        if (now.get(Calendar.HOUR_OF_DAY) != hour || now.get(Calendar.MINUTE) > LAST_MINUTE) return "it only restarts at " + time(hour);
        return null;
    }

    /**
     * Null when nobody is using the TV, otherwise why not.
     *
     * @param wakefulness the "mWakefulness=" line of dumpsys power
     * @param sessions    what {@link #SESSIONS} printed
     * @param sound       whether any app is playing sound, such as the radio behind a dark screen
     */
    static String inUse(String wakefulness, String sessions, boolean sound) {
        if (sound || playing(sessions)) return "something is playing";
        if (!wakefulness.matches("(?s).*mWakefulness=(Dreaming|Dozing|Asleep)\\b.*")) return "the TV is in use";
        return null;
    }

    /** Prints the report's title, so an empty answer isn't mistaken for silence, and each media session's state. */
    static final String SESSIONS = "dumpsys media_session | grep -oE '^MEDIA SESSION SERVICE|PlaybackState .state=[^,]*'";
    /** "state=3" on Android 11, "state=PLAYING(3)" on Android 14. */
    private static final Pattern STATE = Pattern.compile("PlaybackState .state=(?:[A-Z_]+\\()?(\\d{1,3})\\)?");

    /** Whether any media session is playing, loading or skipping. What can't be read counts as playing. */
    static boolean playing(String sessions) {
        boolean title = false;
        for (String line : sessions.split("\n")) {
            if (line.equals("MEDIA SESSION SERVICE")) {
                title = true;
                continue;
            }
            Matcher m = STATE.matcher(line);
            if (!m.matches()) return true;
            int state = Integer.parseInt(m.group(1));
            // PlaybackState: 0 none, 1 stopped, 2 paused, 7 error; the others are on their way to playing.
            if (state > 2 && state != 7) return true;
        }
        return !title;
    }

    static String month(Calendar c) {
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1);
    }

    /** The next time it is this hour, after now; an hour later on the night the clocks skip it. */
    static Calendar nextRun(Calendar now, int hour) {
        Calendar c = at(now, 0, hour);
        return c.after(now) ? c : at(now, 1, hour);
    }

    private static Calendar at(Calendar day, int daysLater, int hour) {
        return new GregorianCalendar(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH) + daysLater, hour, 0);
    }

    /** "3 AM". */
    static String time(int hour) {
        return (hour % 12 == 0 ? 12 : hour % 12) + (hour < 12 ? " AM" : " PM");
    }
}
