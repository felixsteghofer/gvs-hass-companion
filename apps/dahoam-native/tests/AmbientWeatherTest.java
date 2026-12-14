package org.example.dahoam;

import java.time.*;
import org.json.*;
import static org.example.dahoam.ModelTest.check;

final class AmbientWeatherTest {
    static void run() throws JSONException {
        forecast();
        String roof="weather.roof";
        JSONObject attrs=new JSONObject().put("temperature",4).put("temperature_unit","°C");
        JSONObject state=new JSONObject().put("entity_id",roof).put("state","rainy").put("attributes",attrs);
        String line=AmbientWeather.current(roof,state,"°F");
        check(line.equals("Regen  ·  4 °C"),"Current condition and temperature use the entity unit");
        check(AmbientWeather.current("weather.other",state,"°C").isEmpty(),"Do not mix providers");
        attrs.remove("temperature_unit");
        attrs.put("temperature",-2.65);
        check(AmbientWeather.current(roof,state,"°F").equals("Regen  ·  -2,7 °F"),"Localized system unit");
        attrs.put("temperature",JSONObject.NULL);
        check(AmbientWeather.current(roof,state,"°C").equals("Regen"),"Missing temperature is not zero");
        attrs.put("temperature",0);
        for (String invalid:new String[]{"unknown","unavailable",""}) {
            state.put("state",invalid);
            check(AmbientWeather.current(roof,state,"°C").isEmpty(),"Hide unavailable weather");
        }
        LocalDateTime now=LocalDateTime.of(2026,12,14,18,0);
        AmbientFrame both=new AmbientFrame(now,null,false,line,"Bewölkt");
        check(both.twoWeatherRows()&&both.hasWeather(),"Reserve two weather rows");
        for (AmbientFrame one:new AmbientFrame[]{new AmbientFrame(now,null,false,line,""),
                new AmbientFrame(now,null,false,"","Bewölkt")}) {
            check(one.hasWeather()&&!one.twoWeatherRows(),"One weather row when the other source fails");
        }
        check(!new AmbientFrame(now,null,false).hasWeather(),"Original layout when weather unavailable");
    }

    private static void forecast() throws JSONException {
        String entity="weather.roof";
        ZoneId zone=ZoneId.of("Europe/Berlin");
        LocalDate target=LocalDate.of(2026,12,15);
        JSONObject day=new JSONObject().put("datetime","2026-12-14T23:00:00+00:00")
                .put("condition","cloudy").put("templow",4.2).put("temperature",10.2);
        JSONArray days=new JSONArray().put(new JSONObject().put("datetime","bad"))
                .put(new JSONObject().put("datetime","2026-12-14T11:00:00Z").put("condition","rainy"))
                .put(day);
        JSONObject result=new JSONObject().put("response",new JSONObject().put(entity,new JSONObject().put("forecast",days)));
        check(AmbientWeather.forecast(result,entity,target,zone,"°C").equals("Bewölkt  ·  4 bis 10 °C"),
                "Use HA local date across midnight, independent of row index");
        check(AmbientWeather.forecast(result,entity,target.plusDays(1),zone,"°C").isEmpty(),"Do not show yesterday's forecast");
        check(AmbientWeather.forecast(result,"weather.other",target,zone,"°C").isEmpty(),"Do not mix providers");
        day.put("datetime","2026-12-15").remove("templow");
        check(AmbientWeather.forecast(result,entity,target,zone,"°F").equals("Bewölkt  ·  bis 10 °F"),"Date only and missing low");
        day.remove("temperature");
        check(AmbientWeather.forecast(result,entity,target,zone,"°C").equals("Bewölkt"),"Condition alone");
        check(AmbientWeather.forecast(null,entity,target,zone,"°C").isEmpty(),"Unavailable forecast");
    }
}
