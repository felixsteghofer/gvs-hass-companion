package org.example.dahoam;

import java.time.LocalDateTime;
import java.util.*;

/** One snapshot per refresh, shared by every element. No Android or network dependencies. */
final class AmbientFrame {
    final LocalDateTime now;
    final List<CalendarModel.Event> events;
    final String calendarStatus, currentWeather, tomorrow;

    boolean twoWeatherRows() {
        return !currentWeather.isEmpty()&&!tomorrow.isEmpty();
    }

    boolean hasWeather() {
        return !currentWeather.isEmpty()||!tomorrow.isEmpty();
    }

    AmbientFrame(LocalDateTime now, CalendarModel calendar, boolean failed) {
        this(now,calendar,failed,"","");
    }

    AmbientFrame(LocalDateTime now, CalendarModel calendar, boolean failed, String currentWeather, String tomorrow) {
        this.tomorrow=tomorrow;
        this.now=now;
        this.currentWeather=currentWeather;
        events=calendar==null?Collections.emptyList():Collections.unmodifiableList(AmbientAgenda.select(calendar,now));
        if (failed) calendarStatus=events.isEmpty()?"Kalender nicht verfügbar":"Kalenderdaten unvollständig";
        else calendarStatus=calendar!=null&&events.isEmpty()?"Keine Termine in den nächsten 7 Tagen":"";
    }
}
