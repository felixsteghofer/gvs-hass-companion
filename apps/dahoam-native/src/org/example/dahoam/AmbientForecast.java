package org.example.dahoam;

import java.time.*;
import org.json.*;

/** UI-thread cache for the fixed weather source and its daily forecast. */
final class AmbientForecast {
    private static final String ENTITY="weather.dach_knx_forecast";
    static final String STATE_PATH="/api/states/"+ENTITY;
    private String stateKey="";
    private long nextStateRead, stateExpires;
    private String currentLine="";

    // Prefer the profile stream. A missing subscription only needs one read per minute
    // while the saver is visible, even across repeated wake/idle cycles.
    String current(Ha ha, long elapsed, Runnable changed) {
        if (!ha.profileReady()) return "";
        String unit=ha.temperatureUnit;
        String session=ha.connectedAt+"/"+ha.profileId()+"/"+unit;
        if (!session.equals(stateKey)) {
            stateKey=session;
            currentLine="";
            nextStateRead=0;
        }
        JSONObject live=ha.states.get(ENTITY);
        if (live!=null) {
            currentLine="";
            nextStateRead=0;
            return AmbientWeather.current(ENTITY,live,unit);
        }
        if (elapsed>=nextStateRead) {
            nextStateRead=elapsed+60000;
            if (elapsed>=stateExpires) currentLine="";
            ha.readJson(STATE_PATH,(result,error)->{
                if (!session.equals(stateKey)) return;
                currentLine=error.isEmpty()&&result instanceof JSONObject?AmbientWeather.current(ENTITY,(JSONObject)result,unit):"";
                stateExpires=elapsed+120000;
                changed.run();
            });
        }
        return currentLine;
    }

    private String key="", value="";
    private long nextRead, expires;
    private boolean loading;

    String get(Ha ha, LocalDate tomorrow, ZoneId zone, long elapsed, Runnable changed) {
        if (zone==null||!ha.profileReady()) return "";
        String unit=ha.temperatureUnit;
        String current=ha.connectedAt+"/"+ha.profileId()+"/"+zone+"/"+tomorrow+"/"+unit;
        if (!key.equals(current)) {
            key=current;
            value="";
            nextRead=0;
        }
        if (elapsed>=expires) value="";
        if (!loading&&elapsed>=nextRead) {
            nextRead=elapsed+60000;
            try {
                loading=true;
                ha.readQuery(AmbientWeather.dailyQuery(ENTITY),(result,error)->{
                    loading=false;
                    if (current.equals(key)&&error.isEmpty()) {
                        String line=AmbientWeather.forecast(result,ENTITY,tomorrow,zone,unit);
                        if (!line.isEmpty()) {
                            value=line;
                            nextRead=elapsed+900000;
                            expires=elapsed+3600000;
                        }
                    }
                    changed.run();
                });
            } catch (JSONException invalid) {
                loading=false;
                Logs.ignored("AmbientForecast.get",invalid);
            }
        }
        return value;
    }
}
