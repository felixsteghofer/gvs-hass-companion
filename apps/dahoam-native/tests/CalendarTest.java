package org.example.dahoam;
import org.json.*;
import java.time.*;
import java.util.*;
final class CalendarTest {
    static final String A="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", B="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    static JSONObject event(String source, String title, String start, String end, boolean allDay) throws JSONException {
        return new JSONObject().put("source", source).put("title", title).put("start", start).put("end", end).put("all_day", allDay);
    }

    static void run() throws Exception {
        JSONObject result=new JSONObject().put("time_zone", "Europe/Berlin").put("start", "2026-10-26").put("days", 49).put("today", "2026-11-24")
                .put("sources", new JSONArray().put(new JSONObject().put("id", A).put("name", "Familie").put("color", "amber"))
                        .put(new JSONObject().put("id", B).put("name", "Schule").put("color", "green").put("error", "unavailable")))
                .put("events", new JSONArray()
                        .put(event(A, "Zahnarzt", "2026-11-24T09:30", "2026-11-24T10:00", false))
                        .put(event(B, "Ferien", "2026-11-24", "2026-11-27", true))
                        .put(event(A, "Nachtschicht", "2026-11-24T22:00", "2026-11-25T06:00", false))
                        .put(event("cccccccccccccccccccccccccccccccc", "Unknown source", "2026-11-24", "2026-11-25", true))
                        .put(event(A, "Broken", "nope", "2026-11-25", false)));
        CalendarModel m=CalendarModel.parse(result);
        LocalDateTime morning=LocalDateTime.parse("2026-11-24T09:12");
        ModelTest.check(m.birthdayAt(morning)==null,"Unconfigured calendars stay quiet");
        JSONObject birthdays=new JSONObject(result.toString());
        JSONArray rows=birthdays.getJSONArray("events");
        for (String name:new String[]{"Lea","Mia"}) {
            rows.put(event(A,"🎂 "+name,"2026-11-24","2026-11-25",true).put("birthday",
                    new JSONObject().put("name",name).put("theme",name.equals("Lea")?"teddy":"fireworks")));
        }
        CalendarModel special=CalendarModel.parse(birthdays);
        ModelTest.check(special.birthdayAt(morning).name.equals("Lea")&&special.birthdayAt(morning).theme.equals("teddy"),
                "Birthday outside the visible agenda");
        ModelTest.check(special.birthdayAt(morning.plusMinutes(1)).theme.equals("fireworks"),"Shared birthday");
        ModelTest.check(special.birthdayAt(morning.minusDays(1))==null&&special.birthdayAt(morning.plusDays(1))==null,
                "Only on the birthday");
        ModelTest.check(CalendarModel.Birthday.parse(new JSONObject().put("name","Mia").put("theme","unknown"))==null,
                "Unknown effects are ignored");
        AmbientFrame clockOnly=new AmbientFrame(morning,null,false);
        ModelTest.check(clockOnly.events.isEmpty()&&clockOnly.calendarStatus.isEmpty(), "Clock without calendars");
        ModelTest.check(new AmbientFrame(morning,null,true).calendarStatus.equals("Kalender nicht verfügbar"), "Calendar offline");
        AmbientFrame quiet=new AmbientFrame(morning.plusDays(3),m,false);
        ModelTest.check(quiet.events.isEmpty()&&quiet.calendarStatus.contains("Keine Termine"), "Quiet day");
        AmbientFrame partial=new AmbientFrame(morning,m,true);
        ModelTest.check(partial.calendarStatus.contains("unvollständig")&&partial.now.equals(morning), "Partial calendar status");
        List<CalendarModel.Event> agenda=partial.events;
        ModelTest.check(agenda.size()==3&&agenda.get(0).title.equals("Zahnarzt")
                &&AmbientAgenda.label(agenda.get(0), morning, true).equals("09:30 · in 18 Min."), "Upcoming timed event first");
        ModelTest.check(AmbientAgenda.label(agenda.get(0), morning.plusMinutes(20), true).equals("Bis 10:00"), "Running event");
        ModelTest.check(AmbientAgenda.select(m, morning.plusHours(1)).get(0).title.equals("Nachtschicht"), "Drop finished events");
        ModelTest.check(AmbientAgenda.select(m, morning.plusDays(3)).isEmpty(), "Exclusive all-day end");
        ModelTest.check(AmbientAgenda.select(m, morning.plusHours(16)).get(0).title.equals("Nachtschicht"), "Overnight appointment");
        ModelTest.check(AmbientAgenda.label(agenda.get(2), morning, false).equals("Heute"), "Compact all-day label");
        ModelTest.check(AmbientAgenda.label(agenda.get(0), morning.minusDays(1), true).equals("Morgen 09:30"), "Tomorrow");
        ModelTest.check(m.zone.getId().equals("Europe/Berlin")&&m.today.equals(LocalDate.of(2026, 11, 24)), "Calendar zone and today from HA");
        ModelTest.check(m.events.size()==3, "Unknown sources and invalid times are dropped");
        LocalDate day=LocalDate.of(2026, 11, 24);
        List<CalendarModel.Event> today=m.on(day);
        ModelTest.check(today.size()==3&&today.get(0).title.equals("Ferien")&&today.get(1).title.equals("Zahnarzt"), "All-day first, then by time");
        ModelTest.check(m.on(day.plusDays(1)).size()==2&&m.on(day.plusDays(3)).isEmpty(), "All-day end is exclusive; overnight spans two days");
        ModelTest.check(m.markers(day).equals(Arrays.asList("amber", "green")), "Markers follow source order");
        ModelTest.check(m.sources.get(B).failed&&!m.sources.get(A).failed, "Failed sources are reported");
        ModelTest.check(m.covers(LocalDate.of(2026, 10, 26))&&m.covers(LocalDate.of(2026, 12, 13))&&!m.covers(LocalDate.of(2026, 12, 14)), "Window bounds");
        CalendarModel.Event night=today.get(2);
        ModelTest.check(Arrays.equals(CalendarModel.timeLabel(night, day), new String[]{"22:00", "mehrtägig"})
                &&Arrays.equals(CalendarModel.timeLabel(night, day.plusDays(1)), new String[]{"bis 06:00", ""}), "Overnight labels");
        ModelTest.check(Arrays.equals(CalendarModel.timeLabel(today.get(0), day.plusDays(1)), new String[]{"Ganztägig", "Tag 2/3"}), "Multi-day all-day label");
        ModelTest.check(Arrays.equals(CalendarModel.timeLabel(today.get(1), day), new String[]{"09:30", "10:00"}), "Timed label");
        ModelTest.check(today.get(1).running(LocalDateTime.of(2026, 11, 24, 9, 45))&&!today.get(1).running(LocalDateTime.of(2026, 11, 24, 10, 0)), "Running event");
        ModelTest.check(CalendarModel.gridStart(YearMonth.of(2026, 11)).equals(LocalDate.of(2026, 10, 26))
                &&CalendarModel.gridStart(YearMonth.of(2027, 2)).equals(LocalDate.of(2027, 2, 1)), "Grid starts on Monday");
        ModelTest.check(CalendarModel.monthLabel(YearMonth.of(2026, 3)).equals("März 2026"), "German month label");
        ModelTest.check(CalendarModel.weekStart(day).equals(LocalDate.of(2026, 11, 23))&&CalendarModel.weekStart(LocalDate.of(2026, 11, 29))
                .equals(LocalDate.of(2026, 11, 23))&&CalendarModel.weekNumber(LocalDate.of(2026, 11, 23))==48, "ISO week");
        ModelTest.check(CalendarModel.weekLabel(LocalDate.of(2026, 11, 23)).equals("23.–29. November 2026"), "Week label");
        ModelTest.check(CalendarModel.rangeLabel(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 28)).equals("26.–28. November 2026"), "Range label");
        ModelTest.check(CalendarModel.weekLabel(LocalDate.of(2026, 11, 30)).startsWith("30. Nov")&&CalendarModel.weekLabel(LocalDate.of(2026, 11, 30))
                .endsWith("6. Dez. 2026")&&CalendarModel.weekLabel(LocalDate.of(2026, 12, 28)).contains("2026 – ")
                &&CalendarModel.weekLabel(LocalDate.of(2026, 12, 28)).endsWith("2027"), "Week label across months and years");
        ModelTest.check(CalendarModel.dayLabel(day, day).equals("Heute")&&CalendarModel.dayLabel(day.plusDays(1), day).equals("Morgen"), "Relative day labels");
        ModelTest.check(CalendarModel.color("rose", false)!=CalendarModel.color("rose", true)&&CalendarModel.color("x", false)==CalendarModel.color("cyan", false), "Colours");

        JSONObject timed=CalendarModel.createRequest(" Arzt ", day, day, false, LocalTime.of(9, 30), LocalTime.of(10, 0), " Praxis ");
        ModelTest.check(timed.getString("title").equals("Arzt")&&timed.getString("start").equals("2026-11-24T09:30")
                &&timed.getString("end").equals("2026-11-24T10:00")&&timed.getString("location").equals("Praxis")&&!timed.getBoolean("all_day"), "Timed request");
        JSONObject late=CalendarModel.createRequest("Party", day, day, false, LocalTime.of(22, 0), LocalTime.of(1, 0), "");
        ModelTest.check(late.getString("end").equals("2026-11-25T01:00"), "End before start rolls to next day");
        JSONObject whole=CalendarModel.createRequest("Urlaub", day, day.plusDays(2), true, null, null, "");
        ModelTest.check(whole.getString("start").equals("2026-11-24")&&whole.getString("end").equals("2026-11-26"), "All-day request uses inclusive last day");
        for (Runnable bad:new Runnable[]{
                ()->request("", day, day, false, LocalTime.of(9, 0), LocalTime.of(10, 0)),
                ()->request("x", day, day.minusDays(1), true, null, null),
                ()->request("x", day, day, false, LocalTime.of(9, 0), LocalTime.of(9, 0))}) {
            boolean rejected=false;
            try {
                bad.run();
            } catch (IllegalArgumentException expected) {
                rejected=true;
            }
            ModelTest.check(rejected, "Invalid new event rejected");
        }
        boolean rejected=false;
        try {
            CalendarModel.parse(new JSONObject(result.toString()).put("days", 400));
        } catch (JSONException expected) {
            rejected=true;
        }
        ModelTest.check(rejected, "Out-of-range window rejected");
    }

    private static void request(String title, LocalDate day, LocalDate last, boolean allDay, LocalTime from, LocalTime to) {
        try {
            CalendarModel.createRequest(title, day, last, allDay, from, to, "");
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }
}
