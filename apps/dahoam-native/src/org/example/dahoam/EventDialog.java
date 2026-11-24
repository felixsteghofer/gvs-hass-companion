package org.example.dahoam;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.time.*;
import static org.example.dahoam.Widgets.*;

/**
 * "Neuer Termin" with an inline, touch-sized picker: a month grid for the day (a second tap
 * selects the last day of an all-day event), −/+ for the start time (hold to repeat) and
 * duration chips. No nested system pickers.
 */
final class EventDialog {
    interface Host {
        boolean test();
        void form(AlertDialog dialog, Runnable save);
        void created(LocalDate day);
    }

    private final Activity activity;
    private final Ha ha;
    private final Host host;
    private final JSONObject target;
    private final EventDraft draft;
    private final LocalDate today;
    private YearMonth month;
    private LinearLayout grid, timeSection, rangeSection, segments, durations;
    private TextView fromDay, toDay;
    private TextView monthTitle, startTime, durationValue, summary, hint;

    EventDialog(Activity activity, Ha ha, Host host, JSONObject target, LocalDate day, ZoneId zone) {
        this.activity=activity;
        this.ha=ha;
        this.host=host;
        this.target=target;
        LocalDateTime now=LocalDateTime.now(zone);
        today=now.toLocalDate();
        draft=EventDraft.initial(day, now);
        month=YearMonth.from(day);
    }

    void show() {
        LinearLayout content=row(activity);
        content.setGravity(Gravity.TOP);
        content.setPadding(dp(activity, 24), dp(activity, 4), dp(activity, 24), dp(activity, 8));
        LinearLayout left=column(activity), right=column(activity);
        content.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(activity, 400), -2);
        rp.leftMargin=dp(activity, 24);
        content.addView(right, rp);

        settingsLabel(left, "Titel");
        EditText title=field("z. B. Zahnarzt");
        left.addView(title);
        settingsLabel(left, "Ort (optional)");
        EditText place=field("");
        left.addView(place);
        gap(left, 16);
        segments=row(activity);
        left.addView(segments, new LinearLayout.LayoutParams(-1, -2));
        // Both sections share one slot, so switching keeps the dialog's size and position.
        FrameLayout slot=new FrameLayout(activity);
        left.addView(slot, new LinearLayout.LayoutParams(-1, -2));
        timeSection=column(activity);
        slot.addView(timeSection, new FrameLayout.LayoutParams(-1, -2));
        timeControls(timeSection);
        rangeSection=column(activity);
        slot.addView(rangeSection, new FrameLayout.LayoutParams(-1, -2));
        rangeControls(rangeSection);

        monthHeader(right);
        grid=column(activity);
        right.addView(grid);
        gap(right, 12);
        summary=text(activity, "", 15, TEXT);
        summary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        right.addView(summary);
        hint=text(activity, "Für mehrere Tage den letzten Tag antippen", 13, MUTED);
        right.addView(hint);
        gap(right, 6);
        LinearLayout destination=row(activity);
        View dot=new View(activity);
        dot.setBackground(oval(CalendarModel.color(target.optString("color"), dark)));
        destination.addView(dot, new LinearLayout.LayoutParams(dp(activity, 10), dp(activity, 10)));
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2, -2);
        wp.leftMargin=dp(activity, 10);
        destination.addView(text(activity, "Wird in „"+target.optString("name", "Kalender")+"“ gespeichert", 13, MUTED), wp);
        right.addView(destination);
        refresh();

        ScrollView scroll=new ScrollView(activity);
        scroll.addView(content);
        AlertDialog dialog=settingsDialog(activity).setTitle("Neuer Termin").setView(scroll)
                .setPositiveButton("Anlegen", null).setNegativeButton("Abbrechen", null).create();
        boolean[] saving={false};
        host.form(dialog, ()->{
            if (saving[0]) return;
            JSONObject request;
            try {
                request=draft.request(title.getText().toString(), place.getText().toString());
            } catch (IllegalArgumentException invalid) {
                Feedback.show(activity, invalid.getMessage());
                return;
            } catch (JSONException invalid) {
                return;
            }
            if (host.test()) {
                Feedback.show(activity, "Testmodus: Termin wurde nicht angelegt");
                dialog.dismiss();
                return;
            }
            saving[0]=true;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            ha.calendarCreate(request, (result, failure)->{
                saving[0]=false;
                if (!failure.isEmpty()) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Feedback.show(activity, "Termin konnte nicht angelegt werden");
                    return;
                }
                dialog.dismiss();
                Feedback.show(activity, "Termin angelegt");
                host.created(draft.start);
            });
        });
    }

    private EditText field(String hint) {
        EditText field=new EditText(activity);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        styleSettingsField(field);
        return field;
    }

    // --- Time --------------------------------------------------------------------------

    private void timeControls(LinearLayout section) {
        settingsLabel(section, "Beginn");
        LinearLayout start=row(activity);
        start.addView(stepper("−", "15 Minuten früher", ()->draft.shiftStart(-EventDraft.STEP)));
        startTime=text(activity, "", 26, TEXT);
        startTime.setGravity(Gravity.CENTER);
        startTime.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        start.addView(startTime, new LinearLayout.LayoutParams(0, -2, 1));
        start.addView(stepper("+", "15 Minuten später", ()->draft.shiftStart(EventDraft.STEP)));
        section.addView(start);
        settingsLabel(section, "Dauer");
        durations=row(activity);
        section.addView(durations, new LinearLayout.LayoutParams(-1, -2));
        gap(section, 8);
        LinearLayout custom=row(activity);
        custom.addView(stepper("−", "Kürzer", ()->draft.shiftDuration(-EventDraft.STEP)));
        durationValue=text(activity, "", 16, MUTED);
        durationValue.setGravity(Gravity.CENTER);
        custom.addView(durationValue, new LinearLayout.LayoutParams(0, -2, 1));
        custom.addView(stepper("+", "Länger", ()->draft.shiftDuration(EventDraft.STEP)));
        section.addView(custom);
    }

    private void rangeControls(LinearLayout section) {
        settingsLabel(section, "Zeitraum");
        fromDay=dayField("Von", false);
        section.addView(fromDay);
        gap(section, 8);
        toDay=dayField("Bis", true);
        section.addView(toDay);
    }

    /** Von/Bis field; the highlighted one is set by the next tap in the grid. */
    private TextView dayField(String label, boolean end) {
        TextView field=button(activity, label, ()->{
            draft.editingEnd=end;
            refresh();
        });
        field.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        field.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(activity, 56)));
        return field;
    }

    /** Large square −/+ button; holding it keeps stepping. */
    private View stepper(String label, String description, Runnable step) {
        TextView button=button(activity, label, ()->{});
        button.setTextSize(readableSize(20));
        button.setContentDescription(description);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 56)));
        RepeatButton.attach(button, new RepeatButton.Host() {
            public boolean allowed() {
                return true;
            }
            public void interacting(boolean active) {}
            public void send(PressRepeat.Reply reply) {
                step.run();
                refresh();
                reply.done(true);
            }
        });
        return button;
    }

    // --- Date ----------------------------------------------------------------------------

    private void monthHeader(LinearLayout parent) {
        LinearLayout header=row(activity);
        View previous=iconButton(activity, "chevron-right", MUTED, 22, "Vorheriger Monat", ()->{
            month=month.minusMonths(1);
            refresh();
        });
        previous.setRotation(180);
        ((LinearLayout.LayoutParams) previous.getLayoutParams()).leftMargin=0;
        header.addView(previous);
        monthTitle=text(activity, "", 17, TEXT);
        monthTitle.setGravity(Gravity.CENTER);
        monthTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(monthTitle, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(iconButton(activity, "chevron-right", MUTED, 22, "Nächster Monat", ()->{
            month=month.plusMonths(1);
            refresh();
        }));
        parent.addView(header);
        LinearLayout quick=row(activity);
        quick.addView(chip("Heute", false, ()->pick(today)));
        quick.addView(chip("Morgen", false, ()->pick(today.plusDays(1))));
        quick.addView(chip("Übermorgen", false, ()->pick(today.plusDays(2))));
        parent.addView(quick);
        gap(parent, 8);
        LinearLayout names=row(activity);
        for (String name:new String[]{"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"}) {
            TextView label=text(activity, name, 12, MUTED);
            label.setGravity(Gravity.CENTER);
            names.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        }
        parent.addView(names);
        gap(parent, 4);
    }

    private void pick(LocalDate day) {
        draft.pick(day);
        month=YearMonth.from(day);
        refresh();
    }

    private void drawGrid() {
        grid.removeAllViews();
        LocalDate day=CalendarModel.gridStart(month);
        for (int week=0;week<6;week++) {
            LinearLayout line=row(activity);
            for (int i=0;i<7;i++, day=day.plusDays(1)) line.addView(dayCell(day), new LinearLayout.LayoutParams(0, dp(activity, 42), 1));
            grid.addView(line);
        }
    }

    private View dayCell(LocalDate day) {
        boolean inMonth=YearMonth.from(day).equals(month), edge=day.equals(draft.start)||day.equals(draft.end), inside=draft.inRange(day);
        FrameLayout cell=new FrameLayout(activity);
        if (inside&&!edge) {
            View band=new View(activity);
            band.setBackgroundColor(NAV);
            cell.addView(band, new FrameLayout.LayoutParams(-1, dp(activity, 36), Gravity.CENTER));
        }
        TextView number=text(activity, String.valueOf(day.getDayOfMonth()), 14, edge?0xffffffff:day.equals(today)?CYAN:inMonth?TEXT:MUTED);
        number.setGravity(Gravity.CENTER);
        if (edge) number.setBackground(oval(CYAN));
        else if (day.equals(today)) {
            GradientDrawable ring=new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(dp(activity, 1.5f), CYAN);
            number.setBackground(ring);
        }
        if (edge||day.equals(today)) number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (!inMonth&&!edge) number.setAlpha(.5f);
        cell.addView(number, new FrameLayout.LayoutParams(dp(activity, 36), dp(activity, 36), Gravity.CENTER));
        cell.setContentDescription(CalendarModel.dateLabel(day)+(inside?", ausgewählt":""));
        cell.setOnClickListener(v->pick(day));
        return cell;
    }

    // --- State -> views ----------------------------------------------------------------

    private void refresh() {
        monthTitle.setText(CalendarModel.monthLabel(month));
        drawGrid();
        segments.removeAllViews();
        segments.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        segments.setBackground(outline(PANEL, dp(activity, 14)));
        segments.addView(segment("Mit Uhrzeit", !draft.allDay, ()->setAllDay(false)), new LinearLayout.LayoutParams(0, dp(activity, 46), 1));
        segments.addView(segment("Ganztägig", draft.allDay, ()->setAllDay(true)), new LinearLayout.LayoutParams(0, dp(activity, 46), 1));
        timeSection.setVisibility(draft.allDay?View.INVISIBLE:View.VISIBLE);
        rangeSection.setVisibility(draft.allDay?View.VISIBLE:View.INVISIBLE);
        styleDayField(fromDay, "Von", draft.start, !draft.editingEnd);
        styleDayField(toDay, "Bis", draft.end, draft.editingEnd);
        startTime.setText(CalendarModel.clock(draft.from));
        durationValue.setText("bis "+CalendarModel.clock(draft.to())+(draft.overnight()?" (+1 Tag)":"")+" · "+EventDraft.durationLabel(draft.minutes));
        durations.removeAllViews();
        for (int minutes:EventDraft.DURATIONS) {
            TextView c=chip(EventDraft.durationLabel(minutes), draft.minutes==minutes, ()->{
                draft.duration(minutes);
                refresh();
            });
            durations.addView(c);
        }
        summary.setText(draft.summary());
        hint.setText(draft.editingEnd?"Letzten Tag im Kalender antippen":"Ersten Tag im Kalender antippen");
        hint.setVisibility(draft.allDay?View.VISIBLE:View.INVISIBLE);
    }

    private void styleDayField(TextView field, String label, LocalDate day, boolean active) {
        field.setText(label+"   "+CalendarModel.shortDate(day));
        field.setTextColor(active?CYAN:TEXT);
        field.setTypeface(Typeface.create(active?"sans-serif-medium":"sans-serif", Typeface.NORMAL));
        GradientDrawable box=new GradientDrawable();
        box.setColor(active?NAV:PANEL);
        box.setCornerRadius(dp(activity, 12));
        box.setStroke(dp(activity, active?2:1), active?CYAN:LINE);
        field.setBackground(box);
        field.setContentDescription(label+" "+CalendarModel.dateLabel(day)+(active?", wird als Nächstes gewählt":""));
    }

    private void setAllDay(boolean value) {
        if (draft.allDay==value) return;
        draft.allDay(value);
        refresh();
    }

    private TextView segment(String label, boolean active, Runnable action) {
        TextView option=text(activity, label, 15, active?CYAN:TEXT);
        option.setGravity(Gravity.CENTER);
        if (active) {
            option.setBackground(bg(NAV, dp(activity, 10)));
            option.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        option.setContentDescription(label+(active?", ausgewählt":""));
        option.setOnClickListener(v->action.run());
        return option;
    }

    private TextView chip(String label, boolean active, Runnable action) {
        TextView c=button(activity, label, action);
        c.setMinHeight(dp(activity, 44));
        c.setPadding(dp(activity, 14), dp(activity, 6), dp(activity, 14), dp(activity, 6));
        if (active) {
            c.setTextColor(CYAN);
            c.setBackground(bg(NAV, dp(activity, 12)));
        }
        return c;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }
}
