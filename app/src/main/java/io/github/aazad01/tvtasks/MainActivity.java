package io.github.aazad01.tvtasks;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One screen: each task's switch, a try-out that changes nothing, and what happened lately. */
public final class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private Button monthly, time;
    private TextView about, log;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(56), dp(36), dp(56), dp(28));
        page.setBackgroundColor(0xFF1B2A33);
        page.addView(text("TV Tasks", 30));
        about = text("", 16);
        page.addView(about);
        monthly = button("", () -> {
            boolean on = !Tasks.prefs(this).getBoolean(Tasks.RESTART_ON, false);
            Tasks.prefs(this).edit().putBoolean(Tasks.RESTART_ON, on).commit();
            Tasks.schedule(this);
            if (on) run("Checking the connection…", Tasks::tryOut);
        });
        page.addView(monthly);
        time = button("", () -> Tasks.WORK.execute(() -> {
            Tasks.learnNow(getApplicationContext());
            runOnUiThread(this::pickTime);
        }));
        page.addView(time);
        page.addView(button("Try it without restarting", () -> run("Checking…", Tasks::tryOut)));
        page.addView(button("Restart now", () -> new AlertDialog.Builder(this)
            .setMessage("Restart this TV device now?")
            .setPositiveButton("Restart", (d, w) -> run("Restarting…", Tasks::restartNow))
            .setNegativeButton("Cancel", null).show()));
        log = text("", 15);
        log.setPadding(0, dp(20), 0, 0);
        page.addView(log);
        setContentView(page);
        monthly.requestFocus();
        Tasks.schedule(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Tasks.prefs(this).registerOnSharedPreferenceChangeListener(this);
        show();
    }

    @Override
    protected void onPause() {
        Tasks.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        runOnUiThread(this::show);
    }

    private void show() {
        monthly.setText(Tasks.prefs(this).getBoolean(Tasks.RESTART_ON, false) ? "Monthly restart: On" : "Monthly restart: Off");
        String at = RestartRule.time(Tasks.hour(this));
        time.setText("Time: " + at);
        about.setText("Restarts this TV device on the first Tuesday of the month at " + at + ", only when nobody is using it. "
            + "If it's in use, it tries again the next Tuesday.");
        log.setText(Tasks.prefs(this).getString(Tasks.LOG, "Nothing has run yet."));
    }

    /** Every hour, the suggested ones first, with how much of it the TV is usually idle. */
    private void pickTime() {
        if (isFinishing() || isDestroyed()) return;
        QuietHours q = Tasks.quiet(this);
        List<Integer> hours = new ArrayList<>(q.suggest());
        int suggested = hours.size();
        for (int h = 0; h < 24; h++) if (!hours.contains(h)) hours.add(h);
        String[] rows = new String[24];
        for (int i = 0; i < 24; i++) {
            int h = hours.get(i), idle = q.percent(h);
            rows[i] = RestartRule.time(h) + (i < suggested ? "   Suggested" : "") + (idle < 0 ? "" : "   TV idle " + idle + "%");
        }
        new AlertDialog.Builder(this)
            .setTitle(suggested > 0 ? "Restart at (idle: off or on the screensaver)" : "Restart at (suggestions come after a day of use)")
            .setSingleChoiceItems(rows, hours.indexOf(Tasks.hour(this)), (d, i) -> {
                Tasks.prefs(this).edit().putInt(Tasks.RESTART_HOUR, hours.get(i)).commit();
                Tasks.schedule(this);
                d.dismiss();
            })
            .setNegativeButton("Cancel", null).show();
    }

    private void run(String busy, Consumer<Context> task) {
        log.setText(busy + " If the TV asks to allow debugging, choose \"Always allow\".");
        Context c = getApplicationContext();
        Tasks.WORK.execute(() -> task.accept(c));
    }

    private Button button(String label, Runnable onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(20), 0, dp(20), 0);
        b.setOnClickListener(v -> onClick.run());
        b.setStateListAnimator(null);
        look(b, false);
        b.setOnFocusChangeListener((v, focused) -> look(b, focused));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(360), dp(52));
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /** The focused button is gold, so it can be told apart from the sofa. */
    private void look(Button b, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(focused ? 0xFFD8B266 : 0xFF2B414D);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        b.setTextColor(focused ? 0xFF1B2A33 : 0xFFF0E8D6);
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(0xFFF0E8D6);
        t.setPadding(0, 0, 0, dp(12));
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
