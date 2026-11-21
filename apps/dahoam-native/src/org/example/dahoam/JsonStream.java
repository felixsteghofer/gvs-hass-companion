package org.example.dahoam;

import java.io.*;
import java.util.Iterator;
import org.json.*;

/** Stream configuration without allocating an indented copy of the entire registry. */
final class JsonStream {
    static void write(Writer out, Object value) throws IOException, JSONException {
        if (value==null||value==JSONObject.NULL) {
            out.write("null");
            return;
        }
        if (value instanceof JSONObject) {
            JSONObject object=(JSONObject) value;
            out.write('{');
            Iterator<String> keys=object.keys();
            boolean first=true;
            while (keys.hasNext()) {
                String key=keys.next();
                if (!first) out.write(',');
                first=false;
                out.write(JSONObject.quote(key));
                out.write(':');
                write(out, object.get(key));
            }
            out.write('}');
            return;
        }
        if (value instanceof JSONArray) {
            JSONArray array=(JSONArray) value;
            out.write('[');
            for (int i=0;i<array.length();i++) {
                if (i>0) out.write(',');
                write(out, array.get(i));
            }
            out.write(']');
            return;
        }
        if (value instanceof Number) {
            out.write(JSONObject.numberToString((Number) value));
            return;
        }
        if (value instanceof Boolean) {
            out.write(value.toString());
            return;
        }
        out.write(JSONObject.quote(String.valueOf(value)));
    }
}
