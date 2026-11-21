package org.example.dahoam;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.*;
import android.util.Base64;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;

/** Configuration only: bounded copies over the dashboard's authenticated HA socket. */
final class HaBellBridge implements AutoCloseable {
    private static final int CHUNK=BellAsset.CHUNK;
    private final Context context;
    private final Ha ha;
    private final Supplier<Config> config;
    private final Supplier<Knx> knx;
    private final Runnable saved;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean closed, busy;
    private volatile String error="", failedRevision="";
    private long retryAt;
    HaBellBridge(Context c, Ha h, Supplier<Config> config, Supplier<Knx> knx, Runnable saved) {
        context=c.getApplicationContext();
        ha=h;
        this.config=config;
        this.knx=knx;
        this.saved=saved;
        ui.post(tick);
    }

    private final Runnable tick=new Runnable() {
        public void run() {
            if (closed) return;
            poll();
            ui.postDelayed(this, 15000);
        }
    };
    private void poll() {
        int session=ha.bellSession();
        String profile=ha.profileId();
        if (closed||busy||session==0||ha.mock) return;
        try {
            JSONObject status=status(profile);
            busy=true;
            ha.bellPoll(status, (result, failure)->{
                if (!current(session, profile)) {
                    busy=false;
                    return;
                }
                if (!failure.isEmpty()||!(result instanceof JSONObject)) {
                    busy=false;
                    return;
                }
                JSONObject response=(JSONObject) result, desired=response.optJSONObject("desired");
                String revision=response.optString("revision");
                if (desired==null||!revision.matches("[a-f0-9]{64}")||response.optInt("chunk_size")!=CHUNK) {
                    busy=false;
                    return;
                }
                try {
                    if (revision.equals(status(profile).optString("revision"))) {
                        error="";
                        busy=false;
                        return;
                    }
                } catch (Exception ignored) {
                    Logs.ignored("HaBellBridge.poll", ignored);
                }
                if (revision.equals(failedRevision)&&SystemClock.elapsedRealtime()<retryAt) {
                    busy=false;
                    return;
                }
                worker.execute(()->apply(session, profile, revision, desired));
            });
        } catch (Exception invalid) {
            busy=false;
        }
    }

    private boolean current(int session, String profile) {
        return !closed&&session!=0&&ha.bellSession()==session&&profile.equals(ha.profileId());
    }

    private void check(int session, String profile) throws IOException {
        if (!current(session, profile)) throw new IOException();
    }

    private JSONObject status(String profile) throws Exception {
        BellPrefs p=AudioReceiverService.bell(context);
        boolean file=!p.file.isEmpty()&&new File(context.getFilesDir(), p.file).isFile();
        boolean route=p.uid.isEmpty()||p.matches(config.get().data.optJSONObject("knx_channels"), knx.get().metadata(p.uid));
        String revision=profile.equals(p.profile)&&(p.assetSha.isEmpty()||file)&&route?p.revision:"";
        return new JSONObject().put("revision", revision).put("error", !route&&profile.equals(p.profile)?"route_unavailable":error)
        .put("uid", p.uid).put("address", p.address).put("enabled", p.enabled).put("volume", p.volume).put("file", file)
                .put("name", p.assetName);
    }

    private JSONObject query(JSONObject request, int session, String profile) throws Exception {
        check(session, profile);
        CountDownLatch latch=new CountDownLatch(1);
        Object[] result={null};
        String[] error={""};
        ha.readQuery(request, (value, failure)->{
            result[0]=value;
            error[0]=failure;
            latch.countDown();
        });
        if (!latch.await(16, TimeUnit.SECONDS)||!error[0].isEmpty()||!(result[0] instanceof JSONObject)) throw new IOException();
        check(session, profile);
        return (JSONObject) result[0];
    }

    private void apply(int session, String profile, String revision, JSONObject desired) {
        File created=null;
        boolean committed=false;
        String failure="transfer_failed";
        try {
            check(session, profile);
            JSONObject asset=desired.optJSONObject("asset");
            JSONObject value=new JSONObject(desired.toString()).put("file", "").put("revision", revision).put("profile", profile)
                    .put("asset_sha256", "").put("asset_name", "");
            value.remove("asset");
            if (asset!=null) {
                BellAsset.Result downloaded=BellAsset.obtain(context.getFilesDir(), asset, (offset, expected)->{
                    JSONObject chunk=query(new JSONObject().put("type", "dahoam/bell/chunk").put("profile_id", profile)
                            .put("revision", revision).put("offset", offset), session, profile);
                    String encoded=chunk.getString("data");
                    if (chunk.getInt("offset")!=offset||encoded.length()>CHUNK*4/3+4) throw new IOException();
                    return Base64.decode(encoded, Base64.DEFAULT);
                }, HaBellBridge::validateAudio, ()->current(session, profile));
                if (downloaded.created) created=downloaded.file;
                value.put("file", downloaded.file.getName()).put("asset_sha256", asset.getString("sha256"))
                        .put("asset_name", asset.getString("name"));
            }
            failure="route_unavailable";
            BellPrefs next=new BellPrefs(value);
            check(session, profile);
            if (!next.uid.isEmpty()
                    &&!next.matches(config.get().data.optJSONObject("knx_channels"), knx.get().metadata(next.uid))) throw new IOException();
            // All file/network validation precedes the single AtomicFile settings commit.
            failure="transfer_failed";
            check(session, profile);
            JSONObject finalState=query(new JSONObject().put("type", "dahoam/bell/poll").put("profile_id", profile)
                    .put("subscription", session).put("status", status(profile)), session, profile);
            if (!revision.equals(finalState.optString("revision"))) throw new IOException();
            check(session, profile);
            ha.commitBell(session, profile, next.json());
            committed=true;
            error="";
            failedRevision="";
            ui.post(()->{
                if (!closed) {
                    saved.run();
                    AudioReceiverService.sync(context);
                }
                busy=false;
                if (current(session, profile)) poll();
            });
            // Old working clips are retained for rollback; only failed new downloads are removed.
        } catch (Exception invalid) {
            if (current(session, profile)) {
                error=invalid instanceof BellAsset.InvalidAudio?"invalid_audio":failure;
                failedRevision=revision;
                retryAt=SystemClock.elapsedRealtime()+60000;
            }
            busy=false;
        }
        finally {
            if (created!=null&&!committed) created.delete();
        }
    }

    private static void validateAudio(File file) throws Exception {
        MediaMetadataRetriever metadata=new MediaMetadataRetriever();
        try {
            metadata.setDataSource(file.getPath());
            long duration=Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (duration<=0||duration>120000
                    ||!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))) throw new IOException();
        } finally {
            metadata.release();
        }
    }

    public void close() {
        closed=true;
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }
}
