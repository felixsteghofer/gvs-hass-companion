package org.example.dahoam;
import org.json.*;
final class AudioCommandTest {
    static void run() throws Exception {
        ModelTest.check(AudioCommand.validUrl("https://example.invalid/audio.mp3?signature=example"), "Signed audio URL accepted");
        for (String url:new String[]{"file:///sdcard/a.wav", "content://test/a", "http://user:secret@example.invalid/a", "https://example.invalid/a#x", "http://example.invalid/\n"}) ModelTest.check(!AudioCommand.validUrl(url), "Invalid audio URL rejected");
        for (String action:new String[]{"play", "pause", "stop", "mute", "volume", "play_media"}) {
            JSONObject v=new JSONObject().put("command_id", 1).put("action", action).put("muted", true).put("volume", .4).put("url", "http://example.invalid/a.wav");
            ModelTest.check(new AudioCommand(v).action.equals(action), "Audio action parsed");
        }
        for (JSONObject v:new JSONObject[]{new JSONObject().put("command_id", 1).put("action", "volume").put("volume", 2), new JSONObject()
                .put("command_id", 1).put("action", "mute").put("muted", "true"), new JSONObject().put("command_id", 1)
                .put("action", "shell"), new JSONObject().put("command_id", 0).put("action", "stop")}) {
            boolean rejected=false;
            try {
                new AudioCommand(v);
            } catch (Exception expected) {
                rejected=true;
            }
            ModelTest.check(rejected, "Audio payload guard");
        }
    }
}
