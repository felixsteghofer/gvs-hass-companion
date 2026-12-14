package org.example.dahoam;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Three lines of context for the idle display, using HA calendar wall times. */
final class AmbientAgenda {
    static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN);
    static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("EEE", Locale.GERMAN);

    static List<CalendarModel.Event> select(CalendarModel model, LocalDateTime now) {
        List<CalendarModel.Event> rows=new ArrayList<>();
        LocalDate today=now.toLocalDate();
        for (CalendarModel.Event event:model.events) {
            if (event.allDay?event.on(today)||event.start.toLocalDate().isAfter(today)
                    :event.running(now)||!event.start.isBefore(now)) rows.add(event);
        }
        // Keep timed appointments prominent while leaving space for today's all-day items.
        rows.sort(Comparator.comparing((CalendarModel.Event e)->e.start.toLocalDate().isAfter(today)
                ?e.start.toLocalDate():today).thenComparing(e->e.allDay).thenComparing(e->e.start));
        return rows.subList(0, Math.min(3, rows.size()));
    }

    static String label(CalendarModel.Event e, LocalDateTime now, boolean primary) {
        LocalDate day=now.toLocalDate();
        if (e.running(now)) return "Bis "+(e.end.toLocalDate().equals(day)?"":DAY.format(e.end)+" ")+TIME.format(e.end);
        if (!primary&&e.allDay) return e.on(day)?"Heute":DAY.format(e.start);
        String time=e.allDay?"Ganztägig":TIME.format(e.start);
        if (e.start.toLocalDate().isAfter(day)) {
            String prefix=primary&&e.start.toLocalDate().equals(day.plusDays(1))?"Morgen":DAY.format(e.start);
            return prefix+" "+time;
        }
        long minutes=Duration.between(now, e.start).toMinutes();
        if (primary&&!e.allDay&&minutes>0&&minutes<=60) return time+" · in "+minutes+" Min.";
        return time;
    }
}
