package io.github.aazad01.tvtasks;

import java.util.Calendar;
import java.util.GregorianCalendar;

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
     * @param playing     how many media sessions are playing or loading; anything but a number counts as in use
     * @param sound       whether any app is playing sound, such as the radio behind a dark screen
     */
    static String inUse(String wakefulness, String playing, boolean sound) {
        if (sound || !"0".equals(playing)) return "something is playing";
        if (!wakefulness.matches("(?s).*mWakefulness=(Dreaming|Dozing|Asleep)\\b.*")) return "the TV is in use";
        return null;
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
