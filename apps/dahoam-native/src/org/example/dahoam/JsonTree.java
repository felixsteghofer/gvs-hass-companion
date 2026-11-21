package org.example.dahoam;
import org.json.*;
import java.util.Iterator;

/** Independent JSON tree without a serialize/parse round trip on the panel. */
final class JsonTree {
    static JSONObject copy(JSONObject object) throws JSONException {
        return (JSONObject) copyValue(object);
    }

    private static Object copyValue(Object value) throws JSONException {
        if (value instanceof JSONObject) {
            JSONObject result=new JSONObject(), source=(JSONObject) value;
            Iterator<String> keys=source.keys();
            while (keys.hasNext()) {
                String key=keys.next();
                result.put(key, copyValue(source.get(key)));
            }
            return result;
        }
        if (value instanceof JSONArray) {
            JSONArray source=(JSONArray) value, result=new JSONArray();
            for (int i=0;i<source.length();i++) result.put(copyValue(source.get(i)));
            return result;
        }
        return value;
    }
}
