package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Detached ETS metadata; never substitutes for raw module evidence or actuator approval. */
final class KnxChannels {
    static void validate(JSONObject channels) throws JSONException {
        if (channels==null) return;
        JSONArray values=new JSONArray();
        JSONObject objects=new JSONObject();
        Iterator<String> keys=channels.keys();
        while (keys.hasNext()) {
            String uid=keys.next();
            JSONObject value=channels.getJSONObject(uid);
            if (!uid.equals(value.optString("uid"))) throw new JSONException("Channel identity mismatch");
            objects.put(uid, new JSONObject());
            values.put(value);
        }
        parse(values, objects);
    }

    static JSONObject display(Config config, JSONObject raw, String uid) {
        JSONObject all=config.data.optJSONObject("knx_channels"), channel=all==null?null:all.optJSONObject(uid);
        if (channel==null||channel.optString("name").isEmpty()) return raw;
        try {
            return new JSONObject(raw.toString()).put("title", channel.getString("name"));
        } catch (Exception invalid) {
            return raw;
        }
    }

    static JSONObject parse(JSONArray values, JSONObject objects) throws JSONException {
        if (values==null) return new JSONObject();
        if (values.length()>128) throw new JSONException("Too many channels");
        JSONObject result=new JSONObject();
        for (int i=0;i<values.length();i++) {
            JSONObject v=values.getJSONObject(i);
            String uid=v.getString("uid"), name=v.getString("name"), fingerprint=v.getString("fingerprint");
            if (!uid.matches("[1-3]\\.\\d{1,3}")||result.has(uid)||name.length()>160
                    ||!fingerprint.matches("[a-f0-9]{64}")) throw new JSONException("Invalid channel metadata");
            JSONArray addresses=v.getJSONArray("receive_addresses");
            if (addresses.length()>32) throw new JSONException("Too many receive addresses");
            Set<Integer> seen=new HashSet<>();
            for (int j=0;j<addresses.length();j++) {
                Object a=addresses.get(j);
                if (!(a instanceof Number)||((Number) a).doubleValue()!=((Number) a).intValue()||((Number) a).intValue()<0||((Number) a)
                        .intValue()>65535||!seen.add(((Number) a).intValue())) throw new JSONException("Invalid receive address");
            }
            if (objects.has(uid)) result.put(uid, new JSONObject(v.toString()));
        }
        return result;
    }
}
