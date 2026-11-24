package org.example.dahoam;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.time.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/**
 * Calendar page with three views: month overview beside an agenda for the chosen day
 * ("Monat + Tag"), a full month grid with event titles ("Monat") and seven day columns
 * ("Woche"). The chosen view is remembered on the panel. Events come merged from HA (dahoam/calendar/events);
 * new events go to the profile's default calendar (dahoam/calendar/create).
 */
final class CalendarScreen {
    interface Host {
        boolean test();
        void form(AlertDialog dialog, Runnable save);
    }

    private static final long REFRESH_MS=5*60000;
    private static final int AGENDA_DAYS=7;
    private final Activity activity;
    private final Ha ha;
    private final Host host;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private YearMonth month;
    private LocalDate selected;
    private CalendarModel model;
    private LocalDate loadedFrom;
    private long loadedAt;
    private String error="";
    private boolean loading;
    private int generation;
    private final Runnable periodic=this::periodicRefresh;
    enum Mode {
        SPLIT("Monat + Tag"), MONTH("Monat"), WEEK("Woche");
        final String label;
        Mode(String label) {
            this.label=label;
        }
    }
    private Mode view;

    private Mode view() {
        if (view==null) {
            try {
                view=Mode.valueOf(activity.getSharedPreferences("calendar", 0).getString("view", "SPLIT"));
            } catch (IllegalArgumentException unknown) {
                view=Mode.SPLIT;
            }
        }
        return view;
    }

    private void show(Mode next) {
        view=next;
        activity.getSharedPreferences("calendar", 0).edit().putString("view", next.name()).apply();
        draw();
    }

    CalendarScreen(Activity activity, Ha ha, Host host) {
        this.activity=activity;
        this.ha=ha;
        this.host=host;
    }

    /** Sources from the current profile snapshot; empty hides the sidebar entry. */
    static boolean available(Ha ha) {
        return ha.calendars().length()>0;
    }

    private LocalDate today() {
        if (model!=null) return LocalDate.now(model.zone);
        ZoneId zone=ha.clockZone();
        return LocalDate.now(zone==null?ZoneId.systemDefault():zone);
    }

    void build(LinearLayout content) {
        if (selected==null) {
            selected=today();
            month=YearMonth.from(selected);
        }
        root=column(activity);
        content.addView(root, new LinearLayout.LayoutParams(-1, -2));
        draw();
        load(false);
        ui.removeCallbacks(periodic);
        ui.postDelayed(periodic, REFRESH_MS);
    }

    private void periodicRefresh() {
        if (root==null||!root.isAttachedToWindow()) return;
        load(true);
        ui.postDelayed(periodic, REFRESH_MS);
    }

    private JSONObject defaultSource() {
        JSONArray sources=ha.calendars();
        for (int i=0;i<sources.length();i++) {
            JSONObject s=sources.optJSONObject(i);
            if (s!=null&&s.optBoolean("default")) return s;
        }
        return null;
    }

    private void load(boolean force) {
        LocalDate from=CalendarModel.gridStart(month);
        boolean fresh=model!=null&&from.equals(loadedFrom)&&System.currentTimeMillis()-loadedAt<REFRESH_MS;
        if (loading&&from.equals(loadedFrom)||fresh&&!force) return;
        int request=++generation;
        loading=true;
        loadedFrom=from;
        ha.calendarEvents(from.toString(), CalendarModel.WINDOW_DAYS, (result, failure)->{
            if (request!=generation) return;
            loading=false;
            if (failure.isEmpty()) {
                try {
                    model=CalendarModel.parse(result);
                    loadedAt=System.currentTimeMillis();
                    error="";
                } catch (Exception invalid) {
                    error="Kalenderdaten konnten nicht gelesen werden";
                }
            } else {
                error=failure;
            }
            if (root!=null&&root.isAttachedToWindow()) draw();
        });
    }

    private void draw() {
        root.removeAllViews();
        root.addView(toolbar());
        gap(root, 14);
        switch (view()) {
            case MONTH:
                monthOnly();
                break;
            case WEEK:
                week();
                break;
            default:
                split();
        }
        load(false); // No-op while the shown window is fresh or already loading.
    }

    // --- Toolbar: navigation, title, view switch, new event --------------------------

    private android.view.View toolbar() {
        LocalDate today=today();
        boolean week=view()==Mode.WEEK;
        LinearLayout bar=row(activity);
        android.view.View previous=iconButton(activity, "chevron-right", MUTED, 24, week?"Vorherige Woche":"Vorheriger Monat", ()->step(-1));
        previous.setRotation(180);
        ((LinearLayout.LayoutParams) previous.getLayoutParams()).leftMargin=0;
        bar.addView(previous);
        bar.addView(iconButton(activity, "chevron-right", MUTED, 24, week?"Nächste Woche":"Nächster Monat", ()->step(1)));
        LinearLayout titles=column(activity);
        LocalDate start=CalendarModel.weekStart(selected);
        TextView title=text(activity, week?CalendarModel.weekLabel(start):CalendarModel.monthLabel(month), 20, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        // Explicit wrap sizes: match-parent children collapse a wrap-content column inside this row.
        titles.addView(title, new LinearLayout.LayoutParams(-2, -2));
        if (week) {
            gap(titles, 3);
            titles.addView(text(activity, "Kalenderwoche "+CalendarModel.weekNumber(start), 12, MUTED), new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin=dp(activity, 12);
        bar.addView(titles, tp);
        boolean current=week?CalendarModel.weekStart(today).equals(start):YearMonth.from(today).equals(month)&&(view()==Mode.MONTH||selected.equals(today));
        if (!current) {
            TextView back=button(activity, "Heute", ()->select(today()));
            ((LinearLayout.LayoutParams) back.getLayoutParams()).leftMargin=dp(activity, 16);
            bar.addView(back);
        }
        android.view.View space=new android.view.View(activity);
        bar.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(segments());
        JSONObject target=defaultSource();
        if (target!=null) {
            TextView add=primary(activity, "+  Neuer Termin", ()->createEvent(target));
            add.setContentDescription("Neuen Termin im Kalender "+target.optString("name")+" anlegen");
            LinearLayout.LayoutParams ap=(LinearLayout.LayoutParams) add.getLayoutParams();
            ap.leftMargin=dp(activity, 12);
            ap.rightMargin=0;
            bar.addView(add);
        }
        return bar;
    }

    /** Segmented view switch in the app's chip style. */
    private android.view.View segments() {
        LinearLayout group=row(activity);
        group.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        group.setBackground(outline(PANEL, dp(activity, 14)));
        for (Mode v:Mode.values()) {
            boolean active=v==view();
            TextView option=text(activity, v.label, 14, active?CYAN:TEXT);
            option.setGravity(Gravity.CENTER);
            option.setPadding(dp(activity, 16), 0, dp(activity, 16), 0);
            option.setMinWidth(dp(activity, 84));
            if (active) {
                option.setBackground(bg(NAV, dp(activity, 10)));
                option.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            }
            option.setContentDescription("Ansicht "+v.label+(active?", ausgewählt":""));
            option.setOnClickListener(x->{
                if (view()!=v) show(v);
            });
            group.addView(option, new LinearLayout.LayoutParams(-2, dp(activity, 46)));
        }
        return group;
    }

    private void step(int direction) {
        if (view()==Mode.WEEK) select(selected.plusWeeks(direction));
        else showMonth(month.plusMonths(direction));
    }

    private void loadingOrFailure(LinearLayout card) {
        if (!error.isEmpty()&&!loading) failure(card);
        else card.addView(text(activity, "Termine werden geladen …", 14, MUTED));
    }

    // --- Monat + Tag -----------------------------------------------------------------

    private void split() {
        LinearLayout row=row(activity);
        row.setGravity(Gravity.TOP);
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout monthCard=card(activity);
        row.addView(monthCard, new LinearLayout.LayoutParams(dp(activity, 400), -2));
        miniMonth(monthCard);
        LinearLayout agenda=card(activity);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0, -2, 1);
        ap.leftMargin=dp(activity, 16);
        row.addView(agenda, ap);
        agendaView(agenda);
    }

    private void weekdayHeader(LinearLayout card) {
        LinearLayout names=row(activity);
        for (String name:new String[]{"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"}) {
            TextView label=text(activity, name, 12, MUTED);
            label.setGravity(Gravity.CENTER);
            names.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        }
        card.addView(names);
        gap(card, 6);
    }

    private void miniMonth(LinearLayout card) {
        LocalDate today=today();
        weekdayHeader(card);
        LocalDate day=CalendarModel.gridStart(month);
        for (int week=0;week<6;week++) {
            LinearLayout line=row(activity);
            for (int i=0;i<7;i++, day=day.plusDays(1)) line.addView(dayCell(day, today), new LinearLayout.LayoutParams(0, dp(activity, 50), 1));
            card.addView(line);
        }
        legend(card);
    }

    // --- Monat -------------------------------------------------------------------------

    private void monthOnly() {
        LinearLayout card=card(activity);
        card.setPadding(dp(activity, 12), dp(activity, 14), dp(activity, 12), dp(activity, 12));
        root.addView(card, new LinearLayout.LayoutParams(-1, -2));
        weekdayHeader(card);
        LocalDate today=today(), day=CalendarModel.gridStart(month);
        for (int week=0;week<6;week++) {
            LinearLayout line=row(activity);
            line.setGravity(Gravity.TOP);
            for (int i=0;i<7;i++, day=day.plusDays(1)) {
                LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0, dp(activity, 78), 1);
                cp.setMargins(dp(activity, 2), dp(activity, 2), dp(activity, 2), dp(activity, 2));
                line.addView(monthCell(day, today), cp);
            }
            card.addView(line);
        }
        if (model==null&&!error.isEmpty()&&!loading) {
            gap(card, 8);
            failure(card);
        }
    }

    private android.view.View monthCell(LocalDate day, LocalDate today) {
        LinearLayout cell=column(activity);
        cell.setPadding(dp(activity, 6), dp(activity, 2), dp(activity, 6), dp(activity, 2));
        boolean inMonth=YearMonth.from(day).equals(month), isToday=day.equals(today);
        cell.setBackground(bg(isToday?NAV:inMonth?BG:PANEL, dp(activity, 10)));
        TextView number=text(activity, String.valueOf(day.getDayOfMonth()), 13, isToday?0xffffffff:inMonth?TEXT:MUTED);
        number.setGravity(Gravity.CENTER);
        if (isToday) {
            number.setBackground(oval(CYAN));
            number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        if (!inMonth) number.setAlpha(.55f);
        cell.addView(number, new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)));
        List<CalendarModel.Event> events=model!=null&&model.covers(day)?model.on(day):Collections.emptyList();
        int fit=events.size()>2?1:2;
        for (int i=0;i<events.size()&&i<fit;i++) {
            gap(cell, 2);
            cell.addView(chip(events.get(i), day, true));
        }
        if (events.size()>fit) {
            gap(cell, 2);
            cell.addView(text(activity, "+"+(events.size()-fit)+" weitere", 11, MUTED));
        }
        if (!inMonth) cell.setAlpha(.7f);
        cell.setContentDescription(CalendarModel.dateLabel(day)+(events.isEmpty()?"":", "+events.size()+" Termine"));
        cell.setOnClickListener(v->{
            selected=day;
            month=YearMonth.from(day);
            show(Mode.SPLIT);
        });
        return cell;
    }

    /** Compact event row: colour bar and title, with the start time for timed events. */
    private android.view.View chip(CalendarModel.Event e, LocalDate day, boolean compact) {
        CalendarModel.Source source=model.sources.get(e.source);
        int color=CalendarModel.color(source==null?"":source.color, dark);
        LinearLayout chip=row(activity);
        chip.setPadding(dp(activity, 6), dp(activity, compact?2:6), dp(activity, 6), dp(activity, compact?2:6));
        chip.setBackground(bg(e.allDay?(color&0x00ffffff)|(dark?0x44000000:0x2a000000):PANEL, dp(activity, 6)));
        android.view.View bar=new android.view.View(activity);
        bar.setBackground(bg(color, dp(activity, 2)));
        chip.addView(bar, new LinearLayout.LayoutParams(dp(activity, 3), compact?dp(activity, 14):-1));
        String time=e.allDay?"":CalendarModel.timeLabel(e, day)[0];
        if (compact) {
            TextView t=text(activity, (time.isEmpty()?"":time+"  ")+(e.title.isEmpty()?"Termin":e.title), 11, TEXT);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin=dp(activity, 5);
            chip.addView(t, lp);
        } else {
            LinearLayout body=column(activity);
            if (!time.isEmpty()) {
                TextView when=text(activity, time, 12, CYAN);
                when.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                body.addView(when);
                gap(body, 2);
            }
            TextView t=text(activity, e.title.isEmpty()?"Termin":e.title, 13, TEXT);
            t.setMaxLines(3);
            t.setTextLocale(Locale.GERMAN);
            t.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NORMAL);
            t.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(t);
            if (!e.location.isEmpty()) {
                gap(body, 2);
                TextView where=text(activity, e.location, 11, MUTED);
                where.setSingleLine(true);
                where.setEllipsize(TextUtils.TruncateAt.END);
                body.addView(where);
            }
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin=dp(activity, 8);
            chip.addView(body, lp);
            chip.setGravity(Gravity.TOP);
        }
        LocalDateTime now=LocalDateTime.now(model.zone);
        if (!e.allDay&&!e.end.isAfter(now)&&!e.start.equals(e.end)) chip.setAlpha(.55f);
        return chip;
    }

    private void legendRow(LinearLayout card) {
        JSONArray sources=ha.calendars();
        if (sources.length()==0) return;
        gap(card, 10);
        LinearLayout line=row(activity);
        line.setPadding(dp(activity, 6), 0, dp(activity, 6), 0);
        for (int i=0;i<sources.length();i++) {
            JSONObject s=sources.optJSONObject(i);
            if (s==null) continue;
            android.view.View dot=new android.view.View(activity);
            dot.setBackground(oval(CalendarModel.color(s.optString("color"), dark)));
            LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(dp(activity, 10), dp(activity, 10));
            dp.leftMargin=i==0?0:dp(activity, 20);
            line.addView(dot, dp);
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-2, -2);
            np.leftMargin=dp(activity, 8);
            line.addView(text(activity, s.optString("name", "Kalender"), 13, TEXT), np);
        }
        card.addView(line);
    }

    // --- Woche -------------------------------------------------------------------------

    private void week() {
        LinearLayout card=card(activity);
        card.setPadding(dp(activity, 10), dp(activity, 12), dp(activity, 10), dp(activity, 14));
        root.addView(card, new LinearLayout.LayoutParams(-1, -2));
        LocalDate today=today(), start=CalendarModel.weekStart(selected);
        LinearLayout columns=row(activity);
        columns.setGravity(Gravity.TOP);
        card.addView(columns);
        for (int i=0;i<7;i++) {
            LocalDate day=start.plusDays(i);
            LinearLayout column=column(activity);
            column.setPadding(dp(activity, 6), 0, dp(activity, 6), dp(activity, 8));
            boolean isToday=day.equals(today);
            if (isToday) column.setBackground(bg(NAV, dp(activity, 12)));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0, -2, 1);
            cp.setMargins(dp(activity, 2), 0, dp(activity, 2), 0);
            columns.addView(column, cp);
            LinearLayout head=column(activity);
            head.setGravity(Gravity.CENTER_HORIZONTAL);
            head.setPadding(0, dp(activity, 8), 0, dp(activity, 8));
            head.addView(text(activity, day.format(java.time.format.DateTimeFormatter.ofPattern("EEE", CalendarModel.DE)).replace(".", ""), 12, isToday?CYAN:MUTED),
                    new LinearLayout.LayoutParams(-2, -2));
            gap(head, 4);
            TextView number=text(activity, String.valueOf(day.getDayOfMonth()), 18, isToday?0xffffffff:TEXT);
            number.setGravity(Gravity.CENTER);
            number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            if (isToday) number.setBackground(oval(CYAN));
            head.addView(number, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
            head.setContentDescription(CalendarModel.dateLabel(day));
            head.setOnClickListener(v->{
                selected=day;
                month=YearMonth.from(day);
                show(Mode.SPLIT);
            });
            column.addView(head, new LinearLayout.LayoutParams(-1, -2));
            column.setMinimumHeight(dp(activity, 420));
            if (model==null||!model.covers(day)) continue;
            List<CalendarModel.Event> events=model.on(day);
            for (CalendarModel.Event e:events) {
                gap(column, 6);
                column.addView(chip(e, day, false));
            }
        }
        if (model==null) {
            gap(card, 8);
            loadingOrFailure(card);
        }
        legendRow(card);
    }

    private android.view.View dayCell(LocalDate day, LocalDate today) {
        LinearLayout cell=column(activity);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        boolean inMonth=YearMonth.from(day).equals(month), isToday=day.equals(today), isSelected=day.equals(selected);
        TextView number=text(activity, String.valueOf(day.getDayOfMonth()), 14, isToday?0xffffffff:isSelected?CYAN:inMonth?TEXT:MUTED);
        number.setGravity(Gravity.CENTER);
        if (isToday) number.setBackground(oval(CYAN));
        else if (isSelected) number.setBackground(oval(NAV));
        if (isToday||isSelected) number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (!inMonth) number.setAlpha(.55f);
        cell.addView(number, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        LinearLayout dots=row(activity);
        dots.setGravity(Gravity.CENTER);
        if (model!=null&&model.covers(day)) for (String color:model.markers(day)) {
            View dot=new View(activity);
            dot.setBackground(oval(CalendarModel.color(color, dark)));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(activity, 6), dp(activity, 6));
            size.leftMargin=size.rightMargin=dp(activity, 1.5f);
            dots.addView(dot, size);
        }
        LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(-1, dp(activity, 6));
        dl.topMargin=dp(activity, 4);
        cell.addView(dots, dl);
        cell.setContentDescription(CalendarModel.dateLabel(day)+(model!=null&&!model.markers(day).isEmpty()?", Termine":""));
        cell.setOnClickListener(v->select(day));
        return cell;
    }

    private void legend(LinearLayout card) {
        JSONArray sources=ha.calendars();
        if (sources.length()==0) return;
        gap(card, 14);
        View divider=new View(activity);
        divider.setBackgroundColor(LINE);
        card.addView(divider, new LinearLayout.LayoutParams(-1, dp(activity, 1)));
        gap(card, 12);
        for (int i=0;i<sources.length();i++) {
            JSONObject s=sources.optJSONObject(i);
            if (s==null) continue;
            CalendarModel.Source loaded=model==null?null:model.sources.get(s.optString("id"));
            LinearLayout line=row(activity);
            View dot=new View(activity);
            dot.setBackground(oval(CalendarModel.color(s.optString("color"), dark)));
            line.addView(dot, new LinearLayout.LayoutParams(dp(activity, 10), dp(activity, 10)));
            TextView name=text(activity, s.optString("name", "Kalender"), 13, TEXT);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0, -2, 1);
            np.leftMargin=dp(activity, 10);
            line.addView(name, np);
            String note=loaded!=null&&loaded.failed?"nicht erreichbar":s.optBoolean("default")?"Standard":"";
            if (!note.isEmpty()) line.addView(text(activity, note, 12, loaded!=null&&loaded.failed?AMBER:MUTED));
            line.setMinimumHeight(dp(activity, 30));
            card.addView(line);
        }
    }

    private void showMonth(YearMonth next) {
        month=next;
        LocalDate today=today();
        selected=YearMonth.from(today).equals(next)?today:next.atDay(1);
        draw();
        load(false);
    }

    private void select(LocalDate day) {
        selected=day;
        YearMonth target=YearMonth.from(day);
        boolean changed=!target.equals(month);
        month=target;
        draw();
        if (changed) load(false);
    }

    // --- Agenda ------------------------------------------------------------------

    private void agendaView(LinearLayout card) {
        LocalDate today=today();
        LinearLayout header=row(activity);
        LinearLayout titles=column(activity);
        TextView title=text(activity, CalendarModel.dayLabel(selected, today), 24, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titles.addView(title);
        gap(titles, 4);
        // "Heute" → "Dienstag, 24. November"; a weekday title → "28. November 2026".
        boolean relative=!CalendarModel.dayLabel(selected, today).equals(selected.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", CalendarModel.DE)));
        titles.addView(text(activity, relative?CalendarModel.dateLabel(selected):selected.format(java.time.format.DateTimeFormatter
                .ofPattern("d. MMMM yyyy", CalendarModel.DE)), 13, MUTED));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(header);
        gap(card, 16);
        if (model==null||!model.covers(selected)) {
            loadingOrFailure(card);
            return;
        }
        LocalDateTime now=LocalDateTime.now(model.zone);
        int shown=0;
        for (int offset=0;offset<AGENDA_DAYS;offset++) {
            LocalDate day=selected.plusDays(offset);
            if (!model.covers(day)) break;
            List<CalendarModel.Event> events=model.on(day);
            if (offset==0&&events.isEmpty()) {
                empty(card, day.equals(today)?"Heute keine Termine":"Keine Termine an diesem Tag");
                continue;
            }
            if (events.isEmpty()) continue;
            if (offset>0) {
                gap(card, shown>0?18:6);
                TextView heading=text(activity, CalendarModel.dayLabel(day, today)+" · "+day.format(java.time.format.DateTimeFormatter
                        .ofPattern("d. MMMM", CalendarModel.DE)), 13, CYAN);
                heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                card.addView(heading);
                gap(card, 8);
            }
            for (CalendarModel.Event e:events) {
                card.addView(eventRow(e, day, now));
                gap(card, 8);
                shown++;
            }
        }
        if (shown==0) {
            gap(card, 8);
            card.addView(text(activity, "Auch in den folgenden Tagen ist nichts eingetragen.", 13, MUTED));
        }
        if (!error.isEmpty()) {
            gap(card, 10);
            card.addView(text(activity, "Aktualisierung fehlgeschlagen · "+error, 12, AMBER));
        }
    }

    private void empty(LinearLayout card, String label) {
        LinearLayout box=row(activity);
        box.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14));
        box.setBackground(bg(BG, dp(activity, 12)));
        box.addView(Icons.view(activity, "calendar", MUTED, 24, false));
        TextView text=text(activity, label, 15, MUTED);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin=dp(activity, 12);
        box.addView(text, tp);
        card.addView(box);
    }

    private void failure(LinearLayout card) {
        empty(card, error.isEmpty()?"Termine konnten nicht geladen werden":error);
        gap(card, 10);
        card.addView(button(activity, "Erneut versuchen", ()->{
            draw();
            load(true);
        }));
    }

    private android.view.View eventRow(CalendarModel.Event e, LocalDate day, LocalDateTime now) {
        CalendarModel.Source source=model.sources.get(e.source);
        int color=CalendarModel.color(source==null?"":source.color, dark);
        boolean running=e.running(now), past=!e.allDay&&!e.end.isAfter(now)&&!e.start.equals(e.end);
        LinearLayout row=row(activity);
        row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 14), dp(activity, 10));
        row.setBackground(bg(running?NAV:BG, dp(activity, 12)));
        row.setMinimumHeight(dp(activity, 64));
        View bar=new View(activity);
        bar.setBackground(bg(color, dp(activity, 2)));
        row.addView(bar, new LinearLayout.LayoutParams(dp(activity, 4), dp(activity, 40)));
        String[] time=CalendarModel.timeLabel(e, day);
        LinearLayout times=column(activity);
        TextView main=text(activity, time[0], 15, running?CYAN:TEXT);
        main.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        times.addView(main);
        if (!time[1].isEmpty()) {
            gap(times, 3);
            times.addView(text(activity, time[1], 12, MUTED));
        }
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(dp(activity, 104), -2);
        tp.leftMargin=dp(activity, 12);
        row.addView(times, tp);
        LinearLayout body=column(activity);
        TextView title=text(activity, e.title.isEmpty()?"Termin":e.title, 17, TEXT);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title);
        String detail=(running?"Läuft gerade":"")+(e.location.isEmpty()?"":(running?" · ":"")+e.location);
        String sourceName=source==null?"":source.name;
        if (ha.calendars().length()>1&&!sourceName.isEmpty()) detail+=(detail.isEmpty()?"":" · ")+sourceName;
        if (!detail.isEmpty()) {
            gap(body, 3);
            TextView sub=text(activity, detail, 12, running?CYAN:MUTED);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(sub);
        }
        row.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
        if (past) row.setAlpha(.55f);
        row.setContentDescription(time[0]+" "+time[1]+", "+e.title+(e.location.isEmpty()?"":", "+e.location));
        return row;
    }

    /** Half-width button with a gap between the pair and room between rows. */
    private LinearLayout.LayoutParams half(boolean first) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, 1);
        p.rightMargin=first?dp(activity, 6):0;
        p.leftMargin=first?0:dp(activity, 6);
        p.topMargin=p.bottomMargin=dp(activity, 4);
        return p;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    // --- New event ---------------------------------------------------------------

    private void createEvent(JSONObject target) {
        LocalDateTime now=LocalDateTime.now(model==null?ZoneId.systemDefault():model.zone);
        LocalDate[] date={selected}, last={selected};
        LocalTime start=selected.equals(now.toLocalDate())?now.toLocalTime().withMinute(0).withSecond(0).withNano(0).plusHours(1)
                :LocalTime.of(9, 0);
        LocalTime[] from={start}, to={start.plusHours(1)};
        boolean[] allDay={false};
        LinearLayout form=column(activity);
        form.setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), dp(activity, 8));
        settingsLabel(form, "Titel");
        EditText title=new EditText(activity);
        title.setSingleLine(true);
        title.setHint("z. B. Zahnarzt");
        title.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        styleSettingsField(title);
        form.addView(title);
        CheckBox whole=new CheckBox(activity);
        whole.setText("Ganztägig");
        whole.setTextSize(18);
        whole.setTextColor(TEXT);
        whole.setMinHeight(dp(activity, 56));
        gap(form, 8);
        form.addView(whole);
        LinearLayout dates=row(activity);
        TextView dateButton=button(activity, "", ()->{});
        TextView lastButton=button(activity, "", ()->{});
        dates.addView(dateButton, half(true));
        dates.addView(lastButton, half(false));
        LinearLayout times=row(activity);
        TextView fromButton=button(activity, "", ()->{});
        TextView toButton=button(activity, "", ()->{});
        times.addView(fromButton, half(true));
        times.addView(toButton, half(false));
        settingsLabel(form, "Wann");
        form.addView(dates);
        form.addView(times);
        Runnable update=()->{
            dateButton.setText((allDay[0]?"Von  ":"")+CalendarModel.shortDate(date[0]));
            lastButton.setText("Bis  "+CalendarModel.shortDate(last[0]));
            lastButton.setVisibility(allDay[0]?View.VISIBLE:View.GONE);
            times.setVisibility(allDay[0]?View.GONE:View.VISIBLE);
            fromButton.setText("Beginn  "+CalendarModel.clock(from[0]));
            toButton.setText("Ende  "+CalendarModel.clock(to[0])+(to[0].isAfter(from[0])?"":"  (+1 Tag)"));
        };
        int style=activity.getResources().getIdentifier(dark?"DahoamDarkSettingsDialog":"DahoamLightSettingsDialog", "style", activity.getPackageName());
        dateButton.setOnClickListener(v->new DatePickerDialog(activity, style, (picker, y, m, d)->{
            date[0]=LocalDate.of(y, m+1, d);
            if (last[0].isBefore(date[0])) last[0]=date[0];
            update.run();
        }, date[0].getYear(), date[0].getMonthValue()-1, date[0].getDayOfMonth()).show());
        lastButton.setOnClickListener(v->new DatePickerDialog(activity, style, (picker, y, m, d)->{
            last[0]=LocalDate.of(y, m+1, d);
            update.run();
        }, last[0].getYear(), last[0].getMonthValue()-1, last[0].getDayOfMonth()).show());
        fromButton.setOnClickListener(v->new TimePickerDialog(activity, style, (picker, h, m)->{
            long minutes=java.time.Duration.between(from[0], to[0]).toMinutes();
            from[0]=LocalTime.of(h, m);
            to[0]=from[0].plusMinutes(minutes<=0?60:minutes); // keep the duration, like other calendar apps
            update.run();
        }, from[0].getHour(), from[0].getMinute(), true).show());
        toButton.setOnClickListener(v->new TimePickerDialog(activity, style, (picker, h, m)->{
            to[0]=LocalTime.of(h, m);
            update.run();
        }, to[0].getHour(), to[0].getMinute(), true).show());
        whole.setOnCheckedChangeListener((button, checked)->{
            allDay[0]=checked;
            update.run();
        });
        settingsLabel(form, "Ort (optional)");
        EditText place=new EditText(activity);
        place.setSingleLine(true);
        styleSettingsField(place);
        form.addView(place);
        gap(form, 14);
        LinearLayout destination=row(activity);
        View dot=new View(activity);
        dot.setBackground(oval(CalendarModel.color(target.optString("color"), dark)));
        destination.addView(dot, new LinearLayout.LayoutParams(dp(activity, 10), dp(activity, 10)));
        TextView where=text(activity, "Wird in „"+target.optString("name", "Kalender")+"“ gespeichert", 13, MUTED);
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2, -2);
        wp.leftMargin=dp(activity, 10);
        destination.addView(where, wp);
        form.addView(destination);
        update.run();
        ScrollView scroll=new ScrollView(activity);
        scroll.addView(form);
        AlertDialog dialog=settingsDialog(activity).setTitle("Neuer Termin").setView(scroll)
                .setPositiveButton("Anlegen", null).setNegativeButton("Abbrechen", null).create();
        boolean[] saving={false};
        host.form(dialog, ()->{
            if (saving[0]) return;
            JSONObject request;
            try {
                request=CalendarModel.createRequest(title.getText().toString(), date[0], last[0], allDay[0], from[0], to[0],
                        place.getText().toString());
            } catch (IllegalArgumentException invalid) {
                Feedback.show(activity, invalid.getMessage());
                return;
            } catch (JSONException invalid) {
                return;
            }
            if (host.test()) {
                // Interaction test mode never writes to HA.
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
                selected=date[0];
                month=YearMonth.from(date[0]);
                if (root!=null&&root.isAttachedToWindow()) {
                    draw();
                    load(true);
                }
            });
        });
    }
}
