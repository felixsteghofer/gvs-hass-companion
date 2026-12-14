package org.example.dahoam;
import org.json.*;

/** App-owned blanking preferences. Sensitivity is temporal, not sensor distance calibration. */
final class DisplayPrefs {
    final int timeoutSeconds;
    final boolean approach, screensaver;
    final String sensitivity;
    DisplayPrefs(JSONObject data) {
        if (data==null) data=new JSONObject();
        screensaver=data.optBoolean("screensaver", false);
        timeoutSeconds=data.optInt("timeout_seconds", 0);
        approach=data.optBoolean("wake_on_approach", true);
        sensitivity=data.optString("sensitivity", "normal");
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
        if (screensaver) result.put("screensaver", true);
        return result.put("timeout_seconds", timeoutSeconds).put("wake_on_approach", approach).put("sensitivity", sensitivity);
    }

    static void validate(JSONObject value) throws JSONException {
        if (value==null) return;
        if (value.has("screensaver")&&!(value.opt("screensaver") instanceof Boolean))
            throw new JSONException("Invalid screensaver preference");
        int timeout=value.optInt("timeout_seconds", 0);
        if (timeout!=0&&(timeout<15||timeout>3600)) throw new JSONException("Display timeout outside range");
        String sensitivity=value.optString("sensitivity", "normal");
        if (!java.util.Arrays.asList("low", "normal", "high")
                .contains(sensitivity)) throw new JSONException("Invalid approach sensitivity");
    }
}
