package org.example.dahoam;

import org.json.*;
import java.time.*;
import java.time.format.*;
import java.time.temporal.*;
import java.util.*;

/** Validated, merged calendar window from HA's dahoam/calendar/events. Times are HA wall-clock times. */
final class CalendarModel {
    static final int WINDOW_DAYS=49, MAX_EVENTS=400;
    static final Locale DE=Locale.GERMAN;

    static final class Source {
        final String id, name, color;
        final boolean failed;
        Source(String id, String name, String color, boolean failed) {
            this.id=id;
            this.name=name;
            this.color=color;
            this.failed=failed;
        }
    }

    static final class Birthday {
        final String name, theme;

        private Birthday(String name, String theme) {
            this.name=name;
            this.theme=theme;
        }

        static Birthday parse(JSONObject value) {
            if (value==null) return null;
            String name=clip(value.optString("name"),80), theme=value.optString("theme");
            if (name.isEmpty()||!("teddy".equals(theme)||"fireworks".equals(theme))) return null;
            return new Birthday(name,theme);
        }
    }

    static final class Event {
        final String source, title, location;
        final LocalDateTime start, end;
        final boolean allDay;
        final Birthday birthday;
        Event(String source, String title, String location, LocalDateTime start, LocalDateTime end, boolean allDay, Birthday birthday) {
            this.source=source;
            this.title=title;
            this.location=location;
            this.start=start;
            this.end=end;
            this.allDay=allDay;
            this.birthday=birthday;
        }

        /** Whether the event occupies any part of ``day`` (all-day ends are exclusive). */
        boolean on(LocalDate day) {
            LocalDateTime from=day.atStartOfDay(), to=from.plusDays(1);
            if (allDay) return !start.isAfter(from)&&(end.isAfter(from)||end.equals(start)&&start.equals(from));
            if (start.equals(end)) return !start.isBefore(from)&&start.isBefore(to);
            return start.isBefore(to)&&end.isAfter(from);
        }

        boolean running(LocalDateTime now) {
            return !allDay&&!now.isBefore(start)&&now.isBefore(end);
        }
    }

    final Map<String, Source> sources=new LinkedHashMap<>();
    final List<Event> events=new ArrayList<>();
    final LocalDate first, today;
    final int days;
    final ZoneId zone;

    private CalendarModel(LocalDate first, int days, LocalDate today, ZoneId zone) {
        this.first=first;
        this.days=days;
        this.today=today;
        this.zone=zone;
    }

    static CalendarModel parse(Object value) throws JSONException {
        if (!(value instanceof JSONObject)) throw new JSONException("Calendar result");
        JSONObject result=(JSONObject) value;
        ZoneId zone=ClockModel.validZone(result.optString("time_zone"));
        LocalDate first=LocalDate.parse(result.getString("start")), today=LocalDate.parse(result.getString("today"));
        int days=result.getInt("days");
        if (days<1||days>62) throw new JSONException("Calendar range");
        CalendarModel model=new CalendarModel(first, days, today, zone==null?ZoneId.systemDefault():zone);
        JSONArray sources=result.getJSONArray("sources");
        for (int i=0;i<sources.length()&&i<16;i++) {
            JSONObject s=sources.getJSONObject(i);
            String id=s.getString("id");
            if (!id.matches("[0-9a-f]{32}")) throw new JSONException("Calendar identity");
            model.sources.put(id, new Source(id, clip(s.optString("name"), 60), s.optString("color", "cyan"), !s.optString("error").isEmpty()));
        }
        JSONArray rows=result.getJSONArray("events");
        for (int i=0;i<rows.length()&&i<MAX_EVENTS;i++) {
            JSONObject e=rows.optJSONObject(i);
            if (e==null||!model.sources.containsKey(e.optString("source"))) continue;
            try {
                boolean allDay=e.optBoolean("all_day");
                LocalDateTime start=time(e.getString("start"), allDay), end=time(e.getString("end"), allDay);
                if (end.isBefore(start)) end=start;
                model.events.add(new Event(e.getString("source"), clip(e.optString("title"), 160), clip(e.optString("location"), 160), start, end, allDay,
                        allDay?Birthday.parse(e.optJSONObject("birthday")):null));
            } catch (DateTimeException|JSONException invalid) {
                Logs.ignored("CalendarModel.parse", invalid);
            }
        }
        model.events.sort(Comparator.<Event, Boolean>comparing(e->!e.allDay).thenComparing(e->e.start).thenComparing(e->e.title.toLowerCase(DE)));
        return model;
    }

    private static LocalDateTime time(String value, boolean allDay) {
        return allDay?LocalDate.parse(value).atStartOfDay():LocalDateTime.parse(value);
    }

    private static String clip(String value, int max) {
        String text=value==null?"":value.trim();
        return text.length()>max?text.substring(0, max):text;
    }

    boolean covers(LocalDate day) {
        return !day.isBefore(first)&&day.isBefore(first.plusDays(days));
    }

    /** Rotate once per minute, including birthdays outside the three agenda rows. */
    Birthday birthdayAt(LocalDateTime now) {
        Map<String,Birthday> matches=new LinkedHashMap<>();
        for (Event event:events) {
            if (event.birthday!=null&&event.start.toLocalDate().equals(now.toLocalDate()))
                matches.put(event.title,event.birthday);
        }
        if (matches.isEmpty()) return null;
        int minute=now.getHour()*60+now.getMinute();
        return new ArrayList<>(matches.values()).get(minute%matches.size());
    }

    List<Event> on(LocalDate day) {
        List<Event> result=new ArrayList<>();
        for (Event e:events) if (e.on(day)) result.add(e);
        return result;
    }

    /** Distinct source colours with events on ``day``, at most three, in source order. */
    List<String> markers(LocalDate day) {
        Set<String> ids=new HashSet<>();
        for (Event e:events) if (e.on(day)) ids.add(e.source);
        List<String> colors=new ArrayList<>();
        for (Source s:sources.values()) if (ids.contains(s.id)&&colors.size()<3) colors.add(s.color);
        return colors;
    }

    /** Monday on or before the first of ``month``: the first cell of a six-week grid. */
    static LocalDate gridStart(YearMonth month) {
        return month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    static int weekNumber(LocalDate day) {
        return day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    /** "23.–29. November 2026", or "30. Nov. – 6. Dez. 2026" across months. */
    static String weekLabel(LocalDate start) {
        return rangeLabel(start, start.plusDays(6));
    }

    /** "26.–28. November 2026", or "30. Nov. – 2. Dez. 2026" across months. */
    static String rangeLabel(LocalDate start, LocalDate end) {
        if (start.getMonth()==end.getMonth()) return start.getDayOfMonth()+".–"+end.format(DateTimeFormatter.ofPattern("d. MMMM yyyy", DE));
        String from=start.format(DateTimeFormatter.ofPattern(start.getYear()==end.getYear()?"d. MMM":"d. MMM yyyy", DE));
        return from+" – "+end.format(DateTimeFormatter.ofPattern("d. MMM yyyy", DE));
    }

    static String monthLabel(YearMonth month) {
        String name=month.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, DE);
        return name.substring(0, 1).toUpperCase(DE)+name.substring(1)+" "+month.getYear();
    }

    static String dayLabel(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        if (day.equals(today.plusDays(1))) return "Morgen";
        if (day.equals(today.minusDays(1))) return "Gestern";
        return day.format(DateTimeFormatter.ofPattern("EEEE", DE));
    }

    static String dateLabel(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", DE));
    }

    static String shortDate(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, d. MMM yyyy", DE));
    }

    static String clock(LocalTime time) {
        return time.format(DateTimeFormatter.ofPattern("HH:mm", DE));
    }

    /** {main, secondary} time column text for an event shown on ``day``. */
    static String[] timeLabel(Event e, LocalDate day) {
        if (e.allDay) {
            long span=Math.max(1, ChronoUnit.DAYS.between(e.start.toLocalDate(), e.end.toLocalDate()));
            if (span<=1) return new String[]{"Ganztägig", ""};
            return new String[]{"Ganztägig", "Tag "+(ChronoUnit.DAYS.between(e.start.toLocalDate(), day)+1)+"/"+span};
        }
        boolean starts=e.start.toLocalDate().equals(day), ends=e.end.toLocalDate().equals(day)
                ||e.end.equals(day.plusDays(1).atStartOfDay());
        if (starts&&ends) return new String[]{clock(e.start.toLocalTime()), e.start.equals(e.end)?"":clock(e.end.toLocalTime())};
        if (starts) return new String[]{clock(e.start.toLocalTime()), "mehrtägig"};
        if (ends) return new String[]{"bis "+clock(e.end.toLocalTime()), ""};
        return new String[]{"Ganztägig", "mehrtägig"};
    }

    /** Light/dark colour for a source colour name; unknown names use cyan. */
    static int color(String name, boolean dark) {
        switch (name==null?"":name) {
            case "amber": return dark?0xffffbf59:0xffed9c20;
            case "green": return dark?0xff7bc9a4:0xff4c9573;
            case "blue": return dark?0xff82b1dc:0xff4b7da5;
            case "rose": return dark?0xfff08aa6:0xffd4587a;
            case "violet": return dark?0xffb59cf0:0xff8a6cc9;
            default: return dark?0xff4bc5df:0xff009fc7;
        }
    }

    /** dahoam/calendar/create fields; IllegalArgumentException with a German message for the dialog. */
    static JSONObject createRequest(String title, LocalDate date, LocalDate lastDay, boolean allDay, LocalTime from, LocalTime to,
            String location) throws JSONException {
        String name=title==null?"":title.trim(), place=location==null?"":location.trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Bitte einen Titel eingeben");
        if (name.length()>160||place.length()>160) throw new IllegalArgumentException("Text ist zu lang");
        JSONObject request=new JSONObject().put("title", name).put("all_day", allDay).put("location", place);
        if (allDay) {
            LocalDate last=lastDay==null?date:lastDay;
            if (last.isBefore(date)) throw new IllegalArgumentException("Das Ende liegt vor dem Beginn");
            return request.put("start", date.toString()).put("end", last.toString());
        }
        LocalDateTime start=date.atTime(from), end=date.atTime(to);
        if (!end.isAfter(start)) end=end.plusDays(1); // 22:00–01:00 ends the next day
        if (ChronoUnit.HOURS.between(start, end)>=24) throw new IllegalArgumentException("Das Ende liegt vor dem Beginn");
        DateTimeFormatter wire=DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT);
        return request.put("start", start.format(wire)).put("end", end.format(wire));
    }
}
