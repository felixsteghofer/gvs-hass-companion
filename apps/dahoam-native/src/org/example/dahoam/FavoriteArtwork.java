package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;

/** Bounded thumbnail cache: no Activity ownership, credentials only through HA's local reader. */
final class FavoriteArtwork {
    private static FavoriteArtwork instance;
    static synchronized FavoriteArtwork get(Context c) {
        if (instance==null) instance=new FavoriteArtwork(c.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final File directory;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .followSslRedirects(false).build();
    private final LruCache<String, Bitmap> memory=new LruCache<String, Bitmap>(4*1024*1024) {
        protected int sizeOf(String key, Bitmap value) {
            return value.getAllocationByteCount();
        }
    };
    private final Map<String, List<WeakReference<ImageView>>> pending=new HashMap<>();
    private final Map<String, Long> failures=new HashMap<>();
    private static final long TTL=7L*24*60*60*1000;
    private FavoriteArtwork(Context c) {
        context=c;
        directory=new File(c.getCacheDir(), "sonos-artwork");
    }

    void load(ImageView view, Ha ha, String source) {
        if (source.isEmpty()||source.length()>8192) return;
        String key=key((ha.mock?"mock:":"live:")+ha.server()+":"+source);
        view.setTag(key);
        Bitmap hit=memory.get(key);
        if (hit!=null) {
            view.setImageBitmap(hit);
            return;
        }
        Long failed=failures.get(key);
        if (failed!=null&&SystemClock.elapsedRealtime()-failed<30000) return;
        List<WeakReference<ImageView>> waiting=pending.get(key);
        if (waiting!=null) {
            waiting.add(new WeakReference<>(view));
            return;
        }
        waiting=new ArrayList<>();
        waiting.add(new WeakReference<>(view));
        pending.put(key, waiting);
        final List<WeakReference<ImageView>> request=waiting;
        ui.postDelayed(()->{
            if (pending.get(key)==request) pending.remove(key);
        }, 20000);
        worker.execute(()->{
            File file=new File(directory, key+".png");
            Bitmap cached=null;
            if (file.isFile()&&System.currentTimeMillis()-file.lastModified()<TTL) cached=BitmapFactory.decodeFile(file.getPath());
            if (cached!=null) {
                finish(key, cached);
                return;
            }
            if (ha.mock) {
                Bitmap sample=null;
                try {
                    String encoded=new Store(context).read("mock-ha-reads.json").optJSONObject("images").optString(source);
                    sample=decode(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT));
                } catch (Exception ignored) {
                    Logs.ignored("FavoriteArtwork.load", ignored);
                }
                save(key, sample);
                return;
            }
            String local=ha.localPath(source);
            if (!local.isEmpty()) {
                if (!(local.startsWith("/api/media_player_proxy/")||local.startsWith("/api/image_proxy/")
                        ||local.startsWith("/api/image/serve/")||local.startsWith("/local/"))) {
                    finish(key, null);
                    return;
                }
                ha.readImage(local, 256, 256, (value, error)->worker.execute(()->save(key, value instanceof Bitmap?(Bitmap) value:null)));
                return;
            }
            Bitmap image=null;
            try {
                URI uri=new URI(source);
                if (!Arrays.asList("http", "https").contains(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null
                        ||uri.getFragment()!=null) throw new IOException();
                // This independent client never carries the HA Authorization header.
                try (Response response=http.newCall(new Request.Builder().url(source).build()).execute()) {
                    if (!response.isSuccessful()||response.body()==null||response.body()
                            .contentLength()>4*1024*1024) throw new IOException();
                    try (InputStream in=response.body().byteStream();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                        byte[] buffer=new byte[8192];
                        int n;
                        while ((n=in.read(buffer))!=-1) {
                            if (out.size()+n>4*1024*1024) throw new IOException();
                            out.write(buffer, 0, n);
                        }
                        image=decode(out.toByteArray());
                    }
                }
            } catch (Exception ignored) {
                Logs.ignored("FavoriteArtwork.load", ignored);
            }
            save(key, image);
        });
    }

    private static Bitmap decode(byte[] bytes) throws IOException {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth<=0||bounds.outHeight<=0||bounds.outWidth>16000||bounds.outHeight>16000) throw new IOException();
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=1;
        while (bounds.outWidth/options.inSampleSize>512||bounds.outHeight/options.inSampleSize>512) options.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private void save(String key, Bitmap image) {
        if (image!=null) try {
            directory.mkdirs();
            File file=new File(directory, key+".png"), temp=new File(directory, key+".tmp");
            try (OutputStream out=new FileOutputStream(temp)) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            if (!temp.renameTo(file)) temp.delete();
            prune();
        } catch (Exception ignored) {
            Logs.ignored("FavoriteArtwork.save", ignored);
        }
        finish(key, image);
    }

    private void prune() {
        File[] files=directory.listFiles();
        if (files==null) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        long bytes=0;
        for (int i=0;i<files.length;i++) {
            bytes+=files[i].length();
            if (i>=128||bytes>24*1024*1024||System.currentTimeMillis()-files[i].lastModified()>TTL) files[i].delete();
        }
    }

    private void finish(String key, Bitmap image) {
        ui.post(()->{
            if (image!=null) memory.put(key, image);
            else {
                if (failures.size()>128) failures.clear();
                failures.put(key, SystemClock.elapsedRealtime());
            }
            List<WeakReference<ImageView>> views=pending.remove(key);
            if (views!=null&&image!=null) for (WeakReference<ImageView> ref:views) {
                ImageView view=ref.get();
                if (view!=null&&key.equals(view.getTag())) view.setImageBitmap(image);
            }
        });
    }

    private static String key(String value) {
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder s=new StringBuilder();
            for (byte b:bytes) s.append(String.format(java.util.Locale.ROOT, "%02x", b&255));
            return s.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
