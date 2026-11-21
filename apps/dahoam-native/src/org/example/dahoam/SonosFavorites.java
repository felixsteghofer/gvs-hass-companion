package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Only playable entries returned from the three explicit Sonos Favorites folders. */
final class SonosFavorites {
    static final List<String> FOLDERS=Collections.unmodifiableList(Arrays.asList("object.container.album.musicAlbum",
            "object.container.playlistContainer", "object.item.audioItem.audioBroadcast"));
    static boolean id(String value) {
        return value!=null&&value.matches("FV:[0-9]+/[0-9]+")&&value.length()<128;
    }

    static JSONObject query(String entity, String folder) throws JSONException {
        if (!entity.matches("media_player\\.[a-z0-9_]+")||!FOLDERS.contains(folder)) throw new JSONException("Invalid favorites folder");
        return new JSONObject().put("type", "media_player/browse_media").put("entity_id", entity)
                .put("media_content_type", "favorites_folder").put("media_content_id", folder);
    }

    static boolean query(JSONObject query) {
        return query.optString("type").equals("media_player/browse_media")
                &&HaCommands.keys(query, "type", "entity_id", "media_content_type", "media_content_id")&&query.optString("entity_id")
                .matches("media_player\\.[a-z0-9_]+")&&query.optString("media_content_type").equals("favorites_folder")
                &&FOLDERS.contains(query.optString("media_content_id"));
    }

    static Map<String, JSONObject> items(Object value) throws JSONException {
        if (!(value instanceof JSONObject)) throw new JSONException("Invalid favorites response");
        JSONObject response=(JSONObject) value;
        if (!response.optString("media_content_type").equals("favorites")) throw new JSONException("Not a favorites response");
        JSONArray children=response.optJSONArray("children");
        if (children==null||children.length()>2000) throw new JSONException("Invalid favorites list");
        Map<String, JSONObject> result=new LinkedHashMap<>();
        for (int i=0;i<children.length();i++) {
            JSONObject item=children.optJSONObject(i);
            if (item==null||!item.optBoolean("can_play")||!item.optString("media_content_type").equals("favorite_item_id")
                    ||!id(item.optString("media_content_id"))) continue;
            result.put(item.optString("media_content_id"), new JSONObject().put("id", item.optString("media_content_id"))
                    .put("name", item.optString("title", "Sonos-Favorit")).put("thumbnail", item.optString("thumbnail")));
        }
        return result;
    }
}
