package org.example.dahoam;
import android.app.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.view.View;
import android.view.SurfaceView;
import android.view.Gravity;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;

/** One foreground HLS decoder, with an explicit low-bandwidth still-image option. */
final class CameraDialog {
    private final Activity activity;
    private final Ha ha;
    private final String entity;
    private final Handler handler=new Handler();
    private AlertDialog dialog;
    private SurfaceView video;
    private FrameLayout videoFrame;
    private ExoPlayer player;
    private boolean videoFailed, firstFrame;
    private MapImage still;
    private TextView status, audioToggle;
    private boolean muted;
    private boolean closed, stills, startedHere, streamRequested;
    private final NativeCards.Host host;
    CameraDialog(Activity a, Ha ha, String entity, NativeCards.Host host) {
        activity=a;
        this.ha=ha;
        this.entity=entity;
        this.host=host;
    }

    void show() {
        LinearLayout panel=column(activity);
        FrameLayout frame=new FrameLayout(activity);
        videoFrame=frame;
        frame.setBackgroundColor(android.graphics.Color.BLACK);
        video=new SurfaceView(activity);
        still=new MapImage(activity);
        still.setVisibility(View.GONE);
        frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        frame.addView(still, new FrameLayout.LayoutParams(-1, -1));
        panel.addView(frame, new LinearLayout.LayoutParams(-1, dp(activity, 440)));
        status=text(activity, "Videoverbindung wird aufgebaut …", 14, MUTED);
        panel.addView(status);
        audioToggle=button(activity, "Ton stummschalten", ()->{
            muted=!muted;
            updateAudio();
        });
        audioToggle.setEnabled(false);
        panel.addView(audioToggle);
        panel.addView(button(activity, "Standbilder statt Video", this::startStills));
        dialog=new AlertDialog.Builder(activity).setTitle(EntityNames.name(host.config(), entity, ha.states.get(entity), "Kamera"))
                .setView(panel).setNegativeButton("Schließen", null).create();
        dialog.setOnDismissListener(d->close());
        dialog.show();
        dialog.getWindow().setLayout(dp(activity, 1100), -2);
        host.depend(entity);
        JSONObject state=ha.states.get(entity);
        if (state!=null&&state.optString("state").equals("off")&&host.can(entity, "turn_on", new JSONObject())) {
            status.setText("Kamera ist aus · wird nach dieser Sitzung wieder ausgeschaltet");
            TextView enable=button(activity, "Kamera für diese Sitzung einschalten", ()->{});
            enable.setOnClickListener(v->{
                enable.setEnabled(false);
                startedHere=true;
                host.send(entity, "turn_on", new JSONObject());
                status.setText("Warte auf Kamerastatus …");
                awaitCamera(0);
            });
            panel.addView(enable);
            return;
        }
        if (!active()) {
            status.setText("Kamera ist nicht verfügbar");
            return;
        }
        startVideo();
    }

    private boolean active() {
        JSONObject state=ha.states.get(entity);
        return state!=null&&!java.util.Arrays.asList("off", "unavailable", "unknown").contains(state.optString("state"));
    }

    private void awaitCamera(int attempt) {
        if (closed) return;
        if (active()&&!ha.busy(entity)) {
            startVideo();
            return;
        }
        if (attempt>=20) {
            status.setText("Kamera hat die Aktivierung nicht bestätigt");
            return;
        }
        handler.postDelayed(()->awaitCamera(attempt+1), 500);
    }

    private void startVideo() {
        if (closed||streamRequested) return;
        streamRequested=true;
        try {
            JSONObject query=new JSONObject().put("type", "camera/stream").put("entity_id", entity).put("format", "hls");
            ha.readQuery(query, (result, error)->{
                if (closed||stills) return;
                String path=result instanceof JSONObject?((JSONObject) result).optString("url"):"";
                if (!error.isEmpty()||!path.startsWith("/api/hls/")||path.contains("..")||path.contains("#")) {
                    status.setText("Videostream nicht verfügbar · Standbilder können separat geöffnet werden");
                    return;
                }
                androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF);
                DefaultLoadControl load=new DefaultLoadControl.Builder().setBufferDurationsMs(3000, 10000, 1000, 2000)
                        .setTargetBufferBytes(8*1024*1024).build();
                player=new ExoPlayer.Builder(activity).setLoadControl(load).build();
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, host.test()).setMaxVideoSize(1920, 1080).build());
                player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(), true);
                player.setHandleAudioBecomingNoisy(true);
                player.setVolume(host.test()?0:1);
                player.setVideoSurfaceView(video);
                player.addListener(new Player.Listener() {
                    @Override public void onRenderedFirstFrame() {
                        if (closed||stills) return;
                        firstFrame=true;
                        updateAudio();
                    }
                    @Override public void onTracksChanged(Tracks tracks) {
                        updateAudio();
                    }
                    @Override public void onVideoSizeChanged(VideoSize size) {
                        if (size.width<=0||size.height<=0) return;
                        videoFrame.post(()->{
                            if (closed) return;
                            float ratio=size.width*size.pixelWidthHeightRatio/size.height;
                            int w=videoFrame.getWidth(), h=videoFrame.getHeight();
                            if (w<=0||h<=0) return;
                            if (w/(float) h>ratio) w=Math.round(h*ratio);
                            else h=Math.round(w/ratio);
                            video.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
                        });
                    }
                    @Override public void onPlayerError(PlaybackException failure) {
                        videoFailed=true;
                        if (!closed) status.setText("Videoformat konnte nicht wiedergegeben werden · Standbilder verfügbar");
                        releasePlayer();
                    }
                });
                DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
                        .setAllowCrossProtocolRedirects(false);
                MediaItem media=new MediaItem.Builder().setUri(Uri.parse(ha.server()+path))
                        .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(4000).build()).build();
                player.setMediaSource(new HlsMediaSource.Factory(http).createMediaSource(media));
                player.prepare();
                player.play();
                handler.postDelayed(()->{
                    if (!closed&&!stills&&!videoFailed&&!firstFrame) status.setText("Videostart dauert länger · Standbilder verfügbar");
                }, 15000);
            });
        } catch (Exception e) {
            status.setText("Video nicht verfügbar");
        }
    }

    private void updateAudio() {
        if (closed||stills||player==null) return;
        boolean test=host.test();
        boolean available=player.getCurrentTracks().isTypeSupported(C.TRACK_TYPE_AUDIO);
        player.setVolume(test||muted?0:1);
        audioToggle.setEnabled(available&&!test);
        audioToggle.setText(test?"Ton im Testmodus unterdrückt":!available?"Kein unterstützter Audiokanal":muted?"Ton einschalten"
                :"Ton stummschalten");
        if (firstFrame) status.setText("Livevideo · "+(test?"Ton im Testmodus unterdrückt":!available?"kein unterstützter Audiokanal":muted
                ?"Ton aus":"Ton an"));
    }

    private void releasePlayer() {
        ExoPlayer previous=player;
        player=null;
        if (audioToggle!=null) audioToggle.setEnabled(false);
        if (previous!=null) previous.release();
    }

    private void startStills() {
        if (closed||stills) return;
        stills=true;
        releasePlayer();
        video.setVisibility(View.GONE);
        still.setVisibility(View.VISIBLE);
        handler.removeCallbacksAndMessages(null);
        nextStill();
    }

    private void nextStill() {
        if (closed||!stills) return;
        ha.readImage("/api/camera_proxy/"+entity, 1280, 720, (result, error)->{
            if (closed||!stills) return;
            if (result instanceof Bitmap) {
                still.image((Bitmap) result);
                status.setText("Live-Standbilder · 1 Bild / Sekunde");
            } else status.setText(error);
            handler.postDelayed(this::nextStill, 1000);
        });
    }

    void close() {
        if (closed) return;
        closed=true;
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        if (dialog!=null&&dialog.isShowing()) dialog.dismiss();
        if (startedHere) restoreCamera(0);
    }

    private void restoreCamera(int attempt) {
        if (!ha.ready) return;
        if (active()&&!ha.busy(entity)&&host.can(entity, "turn_off", new JSONObject())) {
            host.send(entity, "turn_off", new JSONObject());
            return;
        }
        if (attempt<20) handler.postDelayed(()->restoreCamera(attempt+1), 500);
    }
}
