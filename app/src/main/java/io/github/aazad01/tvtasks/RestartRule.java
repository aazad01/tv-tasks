package io.github.aazad01.tvtasks;

import java.util.Calendar;
import java.util.GregorianCalendar;

/** When the monthly restart may happen. Plain Java, so every case can be tested off the TV. */
final class RestartRule {
    private RestartRule() {}

    /** 2:00 AM: when a TV is least used, and between the night and dawn prayers all year at most latitudes. */
    static final int HOUR = 2, LAST_MINUTE = 44;

    /** Null when it is time for the month's restart, otherwise why not. */
    static String notNow(Calendar now, String lastMonth) {
        if (month(now).equals(lastMonth)) return "already restarted this month";
        if (now.get(Calendar.DAY_OF_WEEK) != Calendar.TUESDAY) return "it only restarts on a Tuesday";
        // Never late: an alarm that comes hours after its time must not restart the TV in the daytime.
        if (now.get(Calendar.HOUR_OF_DAY) != HOUR || now.get(Calendar.MINUTE) > LAST_MINUTE) return "it only restarts at 2 AM";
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

    /** The next 2:00 AM after now; 3:00 on the night the clocks skip 2:00. */
    static Calendar nextRun(Calendar now) {
        Calendar c = at2(now, 0);
        return c.after(now) ? c : at2(now, 1);
    }

    private static Calendar at2(Calendar day, int daysLater) {
        return new GregorianCalendar(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH) + daysLater, HOUR, 0);
    }
}
