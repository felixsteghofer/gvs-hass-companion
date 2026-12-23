package org.example.dahoam;
import org.json.*;
import java.time.LocalDate;
import java.util.EnumSet;

/** App-owned blanking preferences. Sensitivity is temporal, not sensor distance calibration. */
final class DisplayPrefs {
    final int timeoutSeconds;
    final boolean approach, screensaver;
    final String sensitivity;
    private final EnumSet<AmbientHoliday> holidays=EnumSet.noneOf(AmbientHoliday.class);
    DisplayPrefs(JSONObject data) {
        if (data==null) data=new JSONObject();
        screensaver=data.optBoolean("screensaver", false);
        for (AmbientHoliday holiday:AmbientHoliday.values())
            if (data.optBoolean(holiday.field,true)) holidays.add(holiday);
        timeoutSeconds=data.optInt("timeout_seconds", 0);
        approach=data.optBoolean("wake_on_approach", true);
        sensitivity=data.optString("sensitivity", "normal");
    }

    AmbientHoliday holidayOn(LocalDate date) {
        AmbientHoliday holiday=AmbientHoliday.on(date);
        return holidays.contains(holiday)?holiday:null;
    }

    long nearDelayMs() {
        return sensitivity.equals("high")?100:sensitivity.equals("low")?800:350;
    }

    int idleSeconds() {
        return screensaver&&timeoutSeconds==0?30:timeoutSeconds;
    }

    boolean expired(long now, long lastActivity) {
        return idleSeconds()>0&&now-lastActivity>=idleSeconds()*1000L;
    }

    JSONObject json() throws JSONException {
        JSONObject result=new JSONObject();
        for (AmbientHoliday holiday:AmbientHoliday.values())
            if (!holidays.contains(holiday)) result.put(holiday.field,false);
        if (screensaver) result.put("screensaver", true);
        return result.put("timeout_seconds", timeoutSeconds).put("wake_on_approach", approach).put("sensitivity", sensitivity);
    }

    static void validate(JSONObject value) throws JSONException {
        if (value==null) return;
        if (value.has("screensaver")&&!(value.opt("screensaver") instanceof Boolean))
            throw new JSONException("Invalid screensaver preference");
        for (AmbientHoliday holiday:AmbientHoliday.values())
            if (value.has(holiday.field)&&!(value.opt(holiday.field) instanceof Boolean))
                throw new JSONException("Invalid holiday preference");
        int timeout=value.optInt("timeout_seconds", 0);
        if (timeout!=0&&(timeout<15||timeout>3600)) throw new JSONException("Display timeout outside range");
        String sensitivity=value.optString("sensitivity", "normal");
        if (!java.util.Arrays.asList("low", "normal", "high")
                .contains(sensitivity)) throw new JSONException("Invalid approach sensitivity");
    }
}
