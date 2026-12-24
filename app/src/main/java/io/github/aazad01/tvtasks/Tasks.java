package io.github.aazad01.tvtasks;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the app does, one task at a time on {@link #WORK}. A new task is a method here, a call in {@link #nightly} and
 * a row in {@link MainActivity}.
 */
final class Tasks {
    private Tasks() {}

    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    static final String NIGHTLY = "io.github.aazad01.tvtasks.NIGHTLY", AFTER_RESTART = "io.github.aazad01.tvtasks.AFTER_RESTART";
    static final String RESTART_ON = "restart_on", RESTART_HOUR = "restart_hour", LOG = "log";
    private static final String LAST_MONTH = "restart_month", ASKED = "restart_asked",
        QUIET = "quiet_hours", HOME_BEFORE = "home_before", SERVICES_BEFORE = "services_before";
    private static final int PORT = 5555, LOG_LINES = 12;
    /** Long enough to shut down, and within the minute Android gives a background alarm. */
    private static final int RESTART_WAIT = 40_000;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("tasks", Context.MODE_PRIVATE);
    }

    /** The hour of the monthly restart, 0 to 23. */
    static int hour(Context c) { return prefs(c).getInt(RESTART_HOUR, RestartRule.DEFAULT_HOUR); }

    static QuietHours quiet(Context c) { return QuietHours.load(prefs(c).getString(QUIET, "")); }

    // ---------------------------------------------------------------- schedule

    /** Sets or clears the nightly alarm; safe to call at any time. */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = pending(c, NIGHTLY);
        if (prefs(c).getBoolean(RESTART_ON, false)) {
            // A window needs no exact-alarm permission.
            am.setWindow(AlarmManager.RTC_WAKEUP, RestartRule.nextRun(Calendar.getInstance(), hour(c)).getTimeInMillis(),
                RestartRule.WINDOW * 60_000, pi);
        } else {
            am.cancel(pi);
        }
    }

    /** After a restart of ours, counts the month and looks at Home once it has had time to start. */
    static void booted(Context c) {
        String asked = prefs(c).getString(ASKED, "");
        if (asked.isEmpty()) return;
        prefs(c).edit().putString(LAST_MONTH, asked).remove(ASKED).commit();
        // Not by the clock, which may still be wrong this early.
        c.getSystemService(AlarmManager.class).setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + 90_000, 10 * 60_000, pending(c, AFTER_RESTART));
    }

    private static PendingIntent pending(Context c, String action) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, WakeReceiver.class).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---------------------------------------------------------------- tasks

    /**
     * Every night at the chosen hour. It signs in each time, restart or not: the TV forgets an approval that goes about seven
     * days unused, and its usage log only goes back a day.
     */
    static void nightly(Context c) {
        if (!prefs(c).getBoolean(RESTART_ON, false)) return;
        if (prefs(c).contains(ASKED)) notRestarted(c, "no restart followed the last try");
        try (AdbShell tv = connect(c, false)) {
            learn(c, tv);
            String why = RestartRule.notNow(Calendar.getInstance(), prefs(c).getString(LAST_MONTH, ""), hour(c));
            if (why != null) return;
            why = inUse(c, tv);
            if (why != null) log(c, "Not restarted: " + why + ". Trying again next Tuesday.");
            else restart(c, tv);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            log(c, "Problem: " + why(e));
        }
    }

    /** Reports what tonight's check would see, and changes nothing. */
    static void tryOut(Context c) {
        try (AdbShell tv = connect(c, true)) {
            String month = RestartRule.month(Calendar.getInstance()).equals(prefs(c).getString(LAST_MONTH, ""))
                ? "already restarted this month" : "this month's restart is still to come";
            String use = inUse(c, tv);
            log(c, "Connected; " + month + "; " + (use == null ? "the TV is idle" : use) + ".");
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            log(c, "Problem: " + why(e));
        }
    }

    /** Brings the quiet hours up to date for the time picker; without a connection it shows what it knew. */
    static void learnNow(Context c) {
        try (AdbShell tv = connect(c, false)) {
            learn(c, tv);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            // The picker works without suggestions.
        }
    }

    private static void learn(Context c, AdbShell tv) throws IOException {
        QuietHours q = quiet(c);
        q.learn(tv.run(QuietHours.COMMAND), Calendar.getInstance());
        prefs(c).edit().putString(QUIET, q.save()).commit();
    }

    static void restartNow(Context c) {
        try (AdbShell tv = connect(c, true)) {
            restart(c, tv);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            log(c, "Problem: " + why(e));
        }
    }

    static void afterRestart(Context c) {
        try (AdbShell tv = connect(c, false)) {
            String home = home(tv);
            boolean same = home.equals(prefs(c).getString(HOME_BEFORE, "")), running = !tv.run("pidof " + home.replaceAll("/.*", "")).isEmpty();
            boolean services = services(tv) >= prefs(c).getInt(SERVICES_BEFORE, 0);
            log(c, same && running && services ? "Back up: the same Home, and the accessibility services are on."
                : "Problem after the restart: same Home: " + yes(same) + ", running: " + yes(running) + ", accessibility services on: " + yes(services));
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            log(c, "Back up, but couldn't check Home: " + why(e));
        }
    }

    /** The Home app's component, such as "com.example/.Main". */
    private static String home(AdbShell tv) throws IOException {
        String s = tv.run("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1");
        if (!s.matches("[\\w.]+/[\\w.$]+")) throw new IOException("Home not found");
        return s;
    }

    /** How many accessibility services are running; launchers use one for the remote's buttons. */
    private static int services(AdbShell tv) throws IOException {
        try {
            return Integer.parseInt(tv.run("dumpsys accessibility | grep -o 'Service.label=' | wc -l"));
        } catch (NumberFormatException e) {
            throw new IOException("Accessibility services not found");
        }
    }

    private static String inUse(Context c, AdbShell tv) throws IOException {
        return RestartRule.inUse(tv.run("dumpsys power | grep mWakefulness="),
            tv.run(RestartRule.SESSIONS),
            c.getSystemService(AudioManager.class).isMusicActive());
    }

    /** The month only counts once the TV has started again: see {@link #booted}. */
    private static void restart(Context c, AdbShell tv) throws IOException {
        prefs(c).edit().putString(HOME_BEFORE, home(tv)).putInt(SERVICES_BEFORE, services(tv)).commit();
        log(c, "Restarting.");
        prefs(c).edit().putString(ASKED, RestartRule.month(Calendar.getInstance())).commit();
        String why;
        try {
            why = tv.restart(RESTART_WAIT);
        } catch (InterruptedException e) {
            why = "interrupted";
        }
        notRestarted(c, why);
    }

    private static void notRestarted(Context c, String why) {
        prefs(c).edit().remove(ASKED).commit();
        log(c, "Problem: the TV didn't restart: " + why + ". This month isn't counted.");
    }

    private static String why(Exception e) { return e.getMessage() == null ? e.toString() : e.getMessage(); }

    private static String yes(boolean b) { return b ? "yes" : "no"; }

    // ---------------------------------------------------------------- connection and log

    private static AdbShell connect(Context c, boolean ask) throws IOException, GeneralSecurityException {
        return new AdbShell(PORT, key(c), ask);
    }

    /** This app's own key, made once and kept in its private files. */
    private static KeyPair key(Context c) throws IOException, GeneralSecurityException {
        File f = new File(c.getFilesDir(), "key");
        if (!f.exists()) {
            File part = new File(c.getFilesDir(), "key.part");
            Files.write(part.toPath(), AdbShell.newKey());
            if (!part.renameTo(f)) throw new IOException("Couldn't save the key");
        }
        return AdbShell.loadKey(Files.readAllBytes(f.toPath()));
    }

    static synchronized void log(Context c, String text) {
        String[] old = prefs(c).getString(LOG, "").split("\n");
        StringBuilder s = new StringBuilder(new SimpleDateFormat("MMM d, h:mm a", Locale.US).format(new Date())).append("  ").append(text);
        for (int i = 0; i < old.length && i < LOG_LINES - 1; i++) if (!old[i].isEmpty()) s.append('\n').append(old[i]);
        prefs(c).edit().putString(LOG, s.toString()).commit();
    }
}
