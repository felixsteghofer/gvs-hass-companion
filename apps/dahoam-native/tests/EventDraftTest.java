package org.example.dahoam;
import java.time.*;
final class EventDraftTest {
    static void run() throws Exception {
        LocalDate day=LocalDate.of(2026, 11, 24);
        EventDraft d=EventDraft.initial(day, LocalDateTime.of(2026, 11, 24, 14, 20));
        ModelTest.check(d.from.equals(LocalTime.of(15, 0))&&d.to().equals(LocalTime.of(16, 0)), "Today starts at the next full hour");
        ModelTest.check(EventDraft.initial(day, LocalDateTime.of(2026, 11, 24, 23, 30)).from.equals(LocalTime.of(23, 0)), "Late evening stays on the day");
        ModelTest.check(EventDraft.initial(day.plusDays(2), LocalDateTime.of(2026, 11, 24, 14, 20)).from.equals(LocalTime.of(9, 0)), "Other days start at 09:00");
        d.shiftStart(15);
        ModelTest.check(d.from.equals(LocalTime.of(15, 15))&&d.to().equals(LocalTime.of(16, 15)), "Start step keeps the duration");
        d.shiftStart(-24*60);
        ModelTest.check(d.from.equals(LocalTime.MIDNIGHT), "Start clamps at 00:00");
        d.shiftStart(48*60);
        ModelTest.check(d.from.equals(LocalTime.of(23, 45))&&d.overnight(), "Start clamps at 23:45; end runs into the next day");
        d.from=LocalTime.of(10, 7);
        d.shiftStart(0);
        ModelTest.check(d.from.equals(LocalTime.of(10, 0)), "Start snaps to the step");
        d.shiftDuration(-500);
        ModelTest.check(d.minutes==EventDraft.MIN_MINUTES, "Duration minimum");
        d.shiftDuration(10000);
        ModelTest.check(d.minutes==EventDraft.MAX_MINUTES, "Duration maximum");
        d.duration(90);
        ModelTest.check(EventDraft.durationLabel(90).equals("1 Std 30 Min")&&EventDraft.durationLabel(30).equals("30 Min")
                &&EventDraft.durationLabel(120).equals("2 Std"), "Duration labels");
        d.pick(day.plusDays(3));
        ModelTest.check(d.start.equals(day.plusDays(3))&&d.end.equals(d.start), "Timed pick sets one day");
        d.allDay(true);
        d.pick(day);
        d.pick(day.plusDays(2));
        ModelTest.check(d.start.equals(day)&&d.end.equals(day.plusDays(2))&&d.days()==3&&d.inRange(day.plusDays(1)), "All-day range by second tap");
        d.pick(day.plusDays(5));
        ModelTest.check(d.start.equals(day.plusDays(5))&&d.days()==1, "Third tap starts a new range");
        d.pick(day);
        ModelTest.check(d.start.equals(day)&&d.days()==1, "Earlier tap moves the start");
        d.pick(day.plusDays(1));
        ModelTest.check(d.request("Urlaub", "").getString("end").equals("2026-11-25"), "All-day request uses the last day");
        d.allDay(false);
        ModelTest.check(d.end.equals(d.start), "Leaving all-day drops the range");
        d.from=LocalTime.of(22, 0);
        d.duration(180);
        ModelTest.check(d.request("Party", "").getString("end").equals("2026-11-25T01:00")&&d.summary().endsWith("(+1 Tag)"), "Overnight request and summary");
    }
}
