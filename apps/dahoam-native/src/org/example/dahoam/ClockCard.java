package org.example.dahoam;

import android.content.Context;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static org.example.dahoam.Widgets.*;

/** Glanceable clock; only its text updates, without rebuilding the dashboard. */
final class ClockCard extends LinearLayout {
    private final View settings;
    private final TextView weekday, time, seconds, date;
    private final boolean showSeconds, automatic;
    ClockCard(Context c, boolean showSeconds, boolean automatic, Runnable edit) {
        super(c);
        this.showSeconds=showSeconds;
        this.automatic=automatic;
        setOrientation(VERTICAL);
        setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 18));
        setBackground(outline(PANEL, dp(c, 16)));
        setMinimumHeight(dp(c, 218));
        setContentDescription("Datum & Uhrzeit");
        LinearLayout top=row(c);
        weekday=text(c, "", 13, CYAN);
        weekday.setLetterSpacing(.12f);
        weekday.setTypeface(null, Typeface.BOLD);
        top.addView(weekday, new LayoutParams(0, -2, 1));
        settings=iconButton(c, "settings", MUTED, 21, "Uhrkarte bearbeiten", edit);
        settings.setVisibility(INVISIBLE);
        top.addView(settings, new LayoutParams(dp(c, 48), dp(c, 48)));
        addView(top);
        LinearLayout digits=row(c);
        digits.setGravity(Gravity.BOTTOM);
        time=text(c, "", 56, TEXT);
        time.setTextSize(56);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        time.setMaxLines(1);
        time.setHorizontallyScrolling(false);
        time.setAutoSizeTextTypeUniformWithConfiguration(16, 56, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        digits.addView(time, new LayoutParams(0, dp(c, 76), 1));
        seconds=text(c, "", 20, CYAN);
        seconds.setGravity(Gravity.BOTTOM);
        seconds.setPadding(dp(c, 4), 0, 0, dp(c, 10));
        seconds.setVisibility(showSeconds?VISIBLE:GONE);
        digits.addView(seconds, new LayoutParams(-2, dp(c, 76)));
        addView(digits);
        gap(this, 8);
        View accent=new View(c);
        accent.setBackground(bg(CYAN, dp(c, 2)));
        addView(accent, new LayoutParams(dp(c, 32), dp(c, 3)));
        gap(this, 14);
        date=text(c, "", 15, TEXT);
        addView(date);
    }

    void visibilityEditing(boolean shown, Runnable toggle) {
        setAlpha(shown?1:.35f);
        setTag(R.id.layout_visibility, shown);
        settings.setVisibility(VISIBLE);
        setOnClickListener(v->toggle.run());
        setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCheckable(true);
                info.setChecked(shown);
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                        shown?"Ausblenden":"Einblenden"));
            }
        });
    }

    void update(ClockModel clock, boolean live) {
        long elapsed=android.os.SystemClock.elapsedRealtime();
        LocalDateTime now=clock.time(System.currentTimeMillis(), elapsed, live, automatic);
        set(weekday, now.format(DateTimeFormatter.ofPattern("EEEE", Locale.GERMAN)).toUpperCase(Locale.GERMAN));
        set(time, now.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)));
        if (showSeconds) set(seconds, now.format(DateTimeFormatter.ofPattern("ss", Locale.ROOT)));
        set(date, now.format(DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN)));
    }

    private static void set(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }
}
