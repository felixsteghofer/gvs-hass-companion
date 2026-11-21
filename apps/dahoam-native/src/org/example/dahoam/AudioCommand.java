package org.example.dahoam;

import java.net.URI;
import java.util.Arrays;
import org.json.*;

/** Audio protocol validation, independent of Android and the future KNX trigger. */
final class AudioCommand {
    final String action, url;
    final double volume;
    final boolean muted;
    final int id;
    AudioCommand(JSONObject value) throws Exception {
        id=value.getInt("command_id");
        action=value.getString("action");
        url=value.optString("url");
        volume=value.optDouble("volume", 0);
        muted=value.optBoolean("muted");
        if (id<=0||!Arrays.asList("play_media", "play", "pause", "stop", "volume", "mute")
                .contains(action)) throw new IllegalArgumentException("Unsupported audio command");
        if (action.equals("play_media")&&!validUrl(url)) throw new IllegalArgumentException("Invalid audio URL");
        if (action.equals("volume")
                &&(!(value.opt("volume") instanceof Number)||!Double.isFinite(volume)||volume<0
                ||volume>1)) throw new IllegalArgumentException("Invalid volume");
        if (action.equals("mute")&&!(value.opt("muted") instanceof Boolean)) throw new IllegalArgumentException("Invalid mute");
    }

    static boolean validUrl(String value) {
        try {
            URI uri=new URI(value);
            if (value.length()>8192) return false;
            for (int i=0;i<value.length();i++) if (value.charAt(i)<32) return false;
            return Arrays.asList("http", "https").contains(uri.getScheme())&&uri.getHost()!=null&&uri.getRawUserInfo()==null
                    &&uri.getRawFragment()==null;
        } catch (Exception invalid) {
            return false;
        }
    }
}
