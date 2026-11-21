package org.example.dahoam;
import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import org.json.*;

final class Store {
    final Context context;
    Store(Context c) {
        context=c;
    }

    synchronized JSONObject read(String name) throws Exception {
        try (InputStream f=new AtomicFile(new File(context.getFilesDir(), name)).openRead()) {
            ByteArrayOutputStream b=new ByteArrayOutputStream();
            byte[] a=new byte[8192];
            int n;
            while ((n=f.read(a))!=-1) {
                if (b.size()+n>4*1024*1024) throw new IOException("Configuration too large");
                b.write(a, 0, n);
            }
            return new JSONObject(b.toString("UTF-8"));
        }
    }

    synchronized void write(String name, JSONObject value) throws Exception {
        AtomicFile a=new AtomicFile(new File(context.getFilesDir(), name));
        FileOutputStream f=a.startWrite();
        try {
            Writer writer=new BufferedWriter(new OutputStreamWriter(f, "UTF-8"));
            JsonStream.write(writer, value);
            writer.flush();
            a.finishWrite(f);
        } catch (Exception|Error e) {
            a.failWrite(f);
            throw e;
        }
    }

    Config config() throws Exception {
        File f=new File(context.getFilesDir(), "config.json");
        Config config=f.exists()||new File(f.getPath()+".bak").exists()?new Config(read("config.json")):Config.empty();
        if (config.removedLegacyControlFlags) save(config);
        return config;
    }

    void save(Config c) throws Exception {
        JSONObject snapshot=c.data;
        Config.validate(snapshot);
        write("config.json", snapshot);
    }
}
