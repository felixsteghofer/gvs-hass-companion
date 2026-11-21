package org.example.dahoam;
import android.os.*;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.*;

/** Bounded read-through cache. Detached card trees are never retained by requests. */
final class CardCache {
    interface Loader {
        void load(Ha.ReadCallback callback);
    }

    private static final class Entry {
        Object value;
        String error="";
        long time;
        boolean loading;
        final List<WeakReference<Ha.ReadCallback>> callbacks=new ArrayList<>();
    }

    private final LinkedHashMap<String, Entry> entries=new LinkedHashMap<>(32, .75f, true);
    private String server="";
    void bind(String server) {
        if (!this.server.equals(server)) {
            entries.clear();
            this.server=server;
        }
    }

    void get(View owner, String key, long ttl, Loader loader, Ha.ReadCallback callback) {
        owner.setTag(callback);
        Entry entry=entries.get(key);
        long now=SystemClock.elapsedRealtime();
        if (entry!=null&&!entry.loading&&now-entry.time<(entry.error.isEmpty()?ttl:Math.min(ttl, 3000))) {
            callback.complete(entry.value, entry.error);
            return;
        }
        if (entry==null) {
            entry=new Entry();
            entries.put(key, entry);
        }
        entry.callbacks.add(new WeakReference<>(callback));
        if (entry.loading) return;
        entry.loading=true;
        final Entry current=entry;
        loader.load((value, error)->{
            current.loading=false;
            current.value=value;
            current.error=error;
            current.time=SystemClock.elapsedRealtime();
            for (WeakReference<Ha.ReadCallback> weak:current.callbacks) {
                Ha.ReadCallback target=weak.get();
                if (target!=null) target.complete(value, error);
            }
            current.callbacks.clear();
            while (entries.size()>24||bitmapBytes()>12*1024*1024) {
                Iterator<Map.Entry<String, Entry>> it=entries.entrySet().iterator();
                boolean removed=false;
                while (it.hasNext()) {
                    if (!it.next().getValue().loading) {
                        it.remove();
                        removed=true;
                        break;
                    }
                }
                if (!removed) break;
            }
        });
    }

    private long bitmapBytes() {
        long size=0;
        for (Entry entry:entries.values()) if (entry.value instanceof android.graphics.Bitmap) size+=((android.graphics.Bitmap) entry.value)
                .getAllocationByteCount();
        return size;
    }

    void clear() {
        entries.clear();
    }
}
