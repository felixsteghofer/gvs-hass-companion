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
        d.from=LocalTime.of(23, 0);
        d.duration(60);
        ModelTest.check(!d.overnight()&&d.request("x", "").getString("end").equals("2026-11-25T00:00"), "Midnight end is not shown as next day");
        d.shiftDuration(10000);
        ModelTest.check(d.minutes==EventDraft.MAX_MINUTES, "Duration maximum");
        d.duration(90);
        ModelTest.check(EventDraft.durationLabel(90).equals("1 Std 30 Min")&&EventDraft.durationLabel(30).equals("30 Min")
                &&EventDraft.durationLabel(120).equals("2 Std"), "Duration labels");
        d.pick(day.plusDays(3));
        ModelTest.check(d.start.equals(day.plusDays(3))&&d.end.equals(d.start), "Timed pick sets one day");
        d.allDay(true);
        ModelTest.check(!d.editingEnd, "All-day starts by choosing Von");
        d.pick(day.plusDays(2));
        d.pick(day.plusDays(4));
        ModelTest.check(d.start.equals(day.plusDays(2))&&d.end.equals(day.plusDays(4))&&d.days()==3&&d.inRange(day.plusDays(3))
                &&!d.editingEnd, "Tap first day, then last day");
        d.pick(day.plusDays(10));
        ModelTest.check(d.start.equals(day.plusDays(10))&&d.end.equals(day.plusDays(12))&&d.editingEnd, "New Von keeps the length; Bis is next");
        d.pick(day.plusDays(10));
        ModelTest.check(d.days()==1&&!d.editingEnd, "Bis on the same day makes it one day");
        d.editingEnd=true;
        d.pick(day.plusDays(1));
        ModelTest.check(d.start.equals(day.plusDays(1))&&d.days()==1&&d.editingEnd, "Bis before Von restarts the range there");
        d.pick(day.plusDays(1));
        d.allDay(false);
        d.allDay(true);
        d.editingEnd=true;
        d.pick(day.plusDays(2));
        ModelTest.check(d.request("Urlaub", "").getString("start").equals("2026-11-25")&&d.request("Urlaub", "").getString("end")
                .equals("2026-11-26"), "Choosing only Bis extends from the shown day; request uses the last day");
        d.allDay(false);
        ModelTest.check(d.end.equals(d.start), "Leaving all-day drops the range");
        d.from=LocalTime.of(22, 0);
        d.duration(180);
        ModelTest.check(d.request("Party", "").getString("end").equals(d.start.plusDays(1)+"T01:00")&&d.summary().endsWith("(+1 Tag)"), "Overnight request and summary");
    }
}
