package org.example.dahoam;

import java.time.LocalDate;
import org.json.JSONObject;
import static org.example.dahoam.ModelTest.check;

final class AmbientHolidayTest {
    static void run() throws Exception {
        Config config=Config.empty();
        JSONObject defaults=PanelSettings.snapshot(config,false);
        for (String date:new String[]{"2026-12-25","2026-12-31","2027-01-01","2027-03-28"}) {
            LocalDate day=LocalDate.parse(date);
            AmbientHoliday holiday=AmbientHoliday.on(day);
            String key="display."+holiday.field;
            check(defaults.getBoolean(key)&&new DisplayPrefs(null).holidayOn(day)==holiday,"Default "+key);
            PanelSettings.Change change=PanelSettings.apply(config,false,new JSONObject().put(key,false));
            DisplayPrefs prefs=new DisplayPrefs(change.sections.get("display"));
            DisplayPrefs saved=new DisplayPrefs(prefs.json().put("screensaver",true));
            check(saved.holidayOn(day)==null,"Disabled after local display edit "+key);
            LocalDate other=LocalDate.parse(date.equals("2026-12-31")?"2027-01-01":"2026-12-31");
            check(saved.holidayOn(other)==AmbientHoliday.on(other),"Independent "+key);
        }
        JSONObject event=new JSONObject().put("kind","holiday_preview");
        LocalDate today=LocalDate.parse("2026-12-23");
        for (String id:new String[]{"christmas","new_year_eve","new_year","easter"}) {
            AmbientPreview preview=AmbientPreview.parse(event.put("holiday",id));
            check(preview.birthday==null&&preview.holiday.field.equals("holiday_"+id),"Preview "+id);
            check(preview.seasonYear(today)==(id.equals("new_year")?2027:2026),"Preview year "+id);
            check(preview.seasonYear(LocalDate.parse("2027-01-01"))==2027,"Current year on Jan 1");
        }
        check(AmbientPreview.parse(event.put("holiday","invalid"))==null,"Reject unknown holiday");
        AmbientPreview birthday=AmbientPreview.parse(new JSONObject().put("kind","birthday_preview")
                .put("name","Lea").put("theme","teddy"));
        check(birthday.holiday==null&&birthday.birthday.name.equals("Lea"),"Preserve birthday previews");
        expect("2026-12-23",null);
        expect("2026-12-24",AmbientHoliday.CHRISTMAS);
        expect("2026-12-25",AmbientHoliday.CHRISTMAS);
        expect("2026-12-26",AmbientHoliday.CHRISTMAS);
        expect("2026-12-27",null);
        expect("2026-12-30",null);
        expect("2026-12-31",AmbientHoliday.NEW_YEAR_EVE);
        expect("2027-01-01",AmbientHoliday.NEW_YEAR);
        expect("2027-01-02",null);
        for (String date:new String[]{"2026-04-05","2027-03-28","2024-03-31","2038-04-25"}) {
            LocalDate sunday=LocalDate.parse(date);
            expect(sunday.minusDays(1).toString(),null);
            expect(date,AmbientHoliday.EASTER);
            expect(sunday.plusDays(1).toString(),AmbientHoliday.EASTER);
            expect(sunday.plusDays(2).toString(),null);
        }
    }

    private static void expect(String date,AmbientHoliday holiday) {
        check(AmbientHoliday.on(LocalDate.parse(date))==holiday,"Holiday on "+date);
    }
}
