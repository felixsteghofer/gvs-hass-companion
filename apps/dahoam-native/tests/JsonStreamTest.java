package org.example.dahoam;
import java.io.*;
import org.json.*;
final class JsonStreamTest {
    static void run() throws Exception {
        JSONObject original=new JSONObject()
                .put("escaped \" key", new JSONArray().put("line\nbreak\t\\quote\"").put(JSONObject.NULL).put(true).put(1.25)
                .put(new JSONObject().put("name", "Büro 🎵")));
        StringWriter text=new StringWriter();
        JsonStream.write(text, original);
        JSONObject copy=new JSONObject(text.toString());
        if (!copy.toString()
                .equals(original.toString())) throw new AssertionError("Streaming JSON must preserve values, nesting and escapes");
        JSONObject registry=new JSONObject();
        for (int i=0;i<5000;i++) registry.put("sensor.entity_"+i, new JSONObject().put("name", "Entity "+i).put("favorite", false));
        final long[] count={0};
        Writer counter=new Writer() {
            public void write(char[] chars, int offset, int length) {
                count[0]+=length;
            }
            public void flush() {}
            public void close() {}
        };
        JsonStream.write(counter, registry);
        if (count[0]<200000) throw new AssertionError("Full registry must stream without truncation");
        boolean failed=false;
        try {
            JsonStream.write(new Writer() {
                public void write(char[] chars, int offset, int length) throws IOException {
                    throw new IOException("Interrupted storage");
                }
                public void flush() {}
                public void close() {}
            }, registry);
        } catch (IOException expected) {
            failed=true;
        }
        if (!failed) throw new AssertionError("Write failure must reach atomic rollback");
    }
}
