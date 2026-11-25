package org.example.dahoam;
import org.json.*;
import java.util.*;

final class MediaTest {
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    static void run() throws Exception {
        JSONObject stale=new JSONObject("{state:'unavailable',attributes:{media_title:'Old track',volume_level:0.7}}");
        check(MediaPresentation.summary(stale, true).equals("Nicht verfügbar")&&MediaPresentation.summary(stale, false)
                .equals("Nicht verbunden"), "Stale title and volume cannot hide offline state");
        check(MediaPresentation.nextRepeat("off").equals("all")&&MediaPresentation.nextRepeat("all").equals("one")
                &&MediaPresentation.nextRepeat("one").equals("off")&&MediaPresentation.nextRepeat("").equals("all"), "Repeat cycles off, all, one");
        check(MediaPresentation.title(stale).equals("Nicht verfügbar"), "Unavailable player is never ready for music");
        stale.put("state", "paused");
        check(MediaPresentation.summary(stale, true).equals("Pausiert · Old track · 70 %"),
                "Compact cards retain paused feedback alongside metadata");
        stale.put("state", "off");
        check(MediaPresentation.summary(stale, true).equals("Aus")&&MediaPresentation.title(stale).equals("Aus"),
                "Off player hides stale track metadata");
        JSONObject card=new JSONObject("{entity_id:'media_player.receiver',native_type:'custom:mushroom-template-card',card_config:{primary:'Player'}}");
        check(MediaPresentation.canonicalCard(card), "Media template shares the standard card");
        card.put("native_type", "history-graph");
        check(!MediaPresentation.canonicalCard(card), "History remains a separate specialist card");
        card.put("native_type", "custom:button-card").getJSONObject("card_config")
                .put("tap_action", new JSONObject("{action:'call-service',service:'media_player.media_stop'}"));
        check(!MediaPresentation.canonicalCard(card), "Explicit command card is preserved");
        check(MediaVolume.percent(.02)==2&&MediaVolume.percent(.15)==15&&MediaVolume.percent(Double.NaN)==-1&&MediaVolume.percent(1.1)==-1,
                "Percent range and unavailable feedback");
        check(MediaVolume.step(.02, 1)==.03&&MediaVolume.step(.15, -1)==.14&&MediaVolume.step(0, -1)==0&&MediaVolume.step(1, 1)==1,
                "One percent volume steps and clamps");
        check(MediaVolume.step(.16, 1, 5)==.21&&MediaVolume.step(.03, -1, 5)==0&&MediaVolume.step(.98, 1, 5)==1
                &&Double.isNaN(MediaVolume.step(Double.NaN, 1, 5)), "Five percent volume buttons clamp and need feedback");
        for (int percent=0;percent<=100;percent++) check(MediaVolume.at(MediaVolume.position(percent))==percent,
                "Slider percent roundtrip");
        check(MediaVolume.position(20)==750&&MediaVolume.position(2)==75&&MediaVolume.position(15)==563, "Quiet range uses most of slider");
        check(MediaVolume.at(1000)==100&&MediaVolume.at(-10)==0, "Full range and clamping");
        for (String folder:SonosFavorites.FOLDERS) check(SonosFavorites.query(SonosFavorites.query("media_player.test", folder)),
                "Only configured Sonos favorites folders");
        JSONObject arbitrary=new JSONObject("{type:'media_player/browse_media',entity_id:'media_player.test',media_content_type:'library',media_content_id:'A:ALBUM'}");
        check(!SonosFavorites.query(arbitrary), "No entire library browsing");
        arbitrary.put("media_content_type", "favorites_folder").put("media_content_id", "object.container.podcast");
        check(!SonosFavorites.query(arbitrary), "Podcasts are outside requested categories");
        JSONObject result=new JSONObject("{media_content_type:'favorites',children:[{can_play:true,media_content_type:'favorite_item_id',media_content_id:'FV:2/1',title:'Album',thumbnail:'/local/cover.png'},{can_play:true,media_content_type:'music',media_content_id:'https://example.invalid/music'},{can_play:false,media_content_type:'favorite_item_id',media_content_id:'FV:2/2'},{can_play:true,media_content_type:'favorite_item_id',media_content_id:'FV:2/1',title:'Album',thumbnail:'/local/cover.png'}]}");
        check(SonosFavorites.items(result).size()==1&&SonosFavorites.items(result).containsKey("FV:2/1"),
                "Playable favorite membership only, deduplicated");
        check(SonosFavorites.items(result).get("FV:2/1").optString("thumbnail").equals("/local/cover.png"), "Favorite thumbnail retained");
        boolean rejected=false;
        try {
            SonosFavorites.items(new JSONObject("{media_content_type:'library',children:[]}"));
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Foreign browse response rejected");
        check(!SonosFavorites.id("https://example.invalid/music")&&!SonosFavorites.id("FV:2/1\n"), "No arbitrary media URLs/invalid ids");
        JSONObject player=new JSONObject("{state:'playing',attributes:{supported_features:517}}"),
                services=new JSONObject("{media_player:{play_media:{},volume_set:{}}}");
        check(HaCommands.supported("media_player.test", player, services, "browse_favorites", new JSONObject()),
                "Favorites picker capability via play_media");
        check(HaCommands.supported("media_player.test", player, services, "play_media",
                new JSONObject("{media_content_type:'favorite_item_id',media_content_id:'FV:2/1'}")), "Favorite request vocabulary");
        check(!HaCommands.supported("media_player.test", player, services, "play_media", new JSONObject("{media_content_type:'music',media_content_id:'https://example.invalid'}")), "Arbitrary playback is not allowed");
        check(!HaCommands.supported("media_player.test", player, services, "play_media",
                new JSONObject("{media_content_type:'favorite_item_id',media_content_id:'FV:2/1',volume_level:1}")),
                "Favorite playback never raises volume");
    }
}
