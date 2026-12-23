package org.example.dahoam;

import java.time.LocalDate;
import org.json.JSONObject;

/** One transient illustration. Previewing never edits the calendar or display preferences. */
final class AmbientPreview {
    final CalendarModel.Birthday birthday;
    final AmbientHoliday holiday;

    private AmbientPreview(CalendarModel.Birthday birthday, AmbientHoliday holiday) {
        this.birthday=birthday;
        this.holiday=holiday;
    }

    static AmbientPreview parse(JSONObject event) {
        switch (event.optString("kind")) {
            case "birthday_preview":
                CalendarModel.Birthday birthday=CalendarModel.Birthday.parse(event);
                return birthday==null?null:new AmbientPreview(birthday,null);
            case "holiday_preview":
                String field="holiday_"+event.optString("holiday");
                for (AmbientHoliday holiday:AmbientHoliday.values())
                    if (holiday.field.equals(field)) return new AmbientPreview(null,holiday);
        }
        return null;
    }

    // AmbientSeason already advances the year for New Year's Eve.
    int seasonYear(LocalDate today) {
        return holiday==AmbientHoliday.NEW_YEAR&&today.getDayOfYear()!=1?today.getYear()+1:today.getYear();
    }
}
