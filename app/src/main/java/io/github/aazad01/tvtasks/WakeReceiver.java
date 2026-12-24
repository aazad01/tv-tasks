package io.github.aazad01.tvtasks;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The nightly alarm, and whatever clears or moves alarms: a restart, an update, a clock change. */
public final class WakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        String action = String.valueOf(intent.getAction());
        Tasks.schedule(c);
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) Tasks.booted(c);
        boolean nightly = Tasks.NIGHTLY.equals(action);
        if (!nightly && !Tasks.AFTER_RESTART.equals(action)) return;
        PendingResult done = goAsync();
        Tasks.WORK.execute(() -> {
            try {
                if (nightly) Tasks.nightly(c);
                else Tasks.afterRestart(c);
            } finally {
                done.finish();
            }
        });
    }
}
