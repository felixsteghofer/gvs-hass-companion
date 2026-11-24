package org.example.dahoam;

import org.json.*;
import java.time.*;
import java.time.temporal.ChronoUnit;

/**
 * New-event form state for the panel's inline picker. Times move in 15-minute steps and keep
 * the duration when the start moves, like other calendar apps. All-day events have explicit
 * Von/Bis fields: a grid tap sets the active one, and setting Von moves on to Bis.
 */
final class EventDraft {
    static final int STEP=15, MIN_MINUTES=15, MAX_MINUTES=12*60;
    static final int[] DURATIONS={30, 60, 120, 180};
    static final LocalTime LATEST=LocalTime.of(23, 45);
    LocalDate start, end;
    LocalTime from;
    int minutes=60;
    boolean allDay;
    /** All-day only: the next grid tap sets the last day instead of the first. */
    boolean editingEnd;

    /** Selected day; on today the next full hour (latest 23:00), otherwise 09:00. */
    static EventDraft initial(LocalDate day, LocalDateTime now) {
        EventDraft d=new EventDraft();
        d.start=d.end=day;
        if (day.equals(now.toLocalDate())) {
            int hour=Math.min(23, now.getHour()+1);
            d.from=LocalTime.of(hour, 0);
        } else {
            d.from=LocalTime.of(9, 0);
        }
        return d;
    }

    LocalTime to() {
        return from.plusMinutes(minutes);
    }

    /** True when the end time falls on the next day (e.g. 22:00–01:00); an end at 00:00 closes the day. */
    boolean overnight() {
        LocalTime end=to();
        return !end.isAfter(from)&&!end.equals(LocalTime.MIDNIGHT);
    }

    int days() {
        return (int) ChronoUnit.DAYS.between(start, end)+1;
    }

    void allDay(boolean value) {
        allDay=value;
        editingEnd=false;
        if (!value) end=start;
    }

    /** Grid tap. Timed: that day. All-day: sets Von (then moves on to Bis) or Bis. */
    void pick(LocalDate day) {
        if (!allDay) {
            start=end=day;
            return;
        }
        if (editingEnd&&!day.isBefore(start)&&ChronoUnit.DAYS.between(start, day)<=366) {
            end=day;
            editingEnd=false;
            return;
        }
        // A day before Von while choosing Bis starts the range there instead.
        long span=ChronoUnit.DAYS.between(start, end);
        start=day;
        end=editingEnd||span<0||span>366?day:day.plusDays(span);
        editingEnd=true;
    }

    boolean inRange(LocalDate day) {
        return !day.isBefore(start)&&!day.isAfter(end);
    }

    /** Move the start by ``delta`` minutes within the day, snapped to the step; duration stays. */
    void shiftStart(int delta) {
        int value=from.getHour()*60+from.getMinute()+delta;
        value=Math.round(value/(float) STEP)*STEP;
        value=Math.max(0, Math.min(LATEST.getHour()*60+LATEST.getMinute(), value));
        from=LocalTime.of(value/60, value%60);
    }

    void shiftDuration(int delta) {
        minutes=Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, minutes+delta));
    }

    void duration(int value) {
        minutes=Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, value));
    }

    static String durationLabel(int minutes) {
        if (minutes<60) return minutes+" Min";
        int h=minutes/60, m=minutes%60;
        return m==0?h+" Std":h+" Std "+m+" Min";
    }

    /** One-line summary shown above the save button. */
    String summary() {
        if (allDay) {
            return days()==1?CalendarModel.shortDate(start)+" · ganztägig"
                    :CalendarModel.rangeLabel(start, end)+" · "+days()+" Tage";
        }
        return CalendarModel.shortDate(start)+" · "+CalendarModel.clock(from)+"–"+CalendarModel.clock(to())+(overnight()?" (+1 Tag)":"");
    }

    JSONObject request(String title, String location) throws JSONException {
        return CalendarModel.createRequest(title, start, end, allDay, from, to(), location);
    }
}
