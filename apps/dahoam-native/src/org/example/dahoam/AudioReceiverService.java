package org.example.dahoam;

import android.app.*;
import android.content.*;
import android.os.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.DefaultDataSource;
import org.json.*;

/** Opt-in audio receiver. No UART, hardware lease, launcher or KNX dependencies. */
public final class AudioReceiverService extends Service {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Ha ha;
    private ExoPlayer player;
    private String identity="", bellIdentity="";
    private boolean testMode, muted, error, closing;
    private float volume=.5f;
    private boolean bellPlaying;
    private static final String BELL="org.example.dahoam.audio.BELL";
    private static final String CALL_BELL_STOP="org.example.dahoam.audio.CALL_BELL_STOP";
    static void stopBellForCall(Context c) {
        if (bell(c).enabled) c.startService(new Intent(c, AudioReceiverService.class).setAction(CALL_BELL_STOP));
    }

    private static final String STOP="org.example.dahoam.audio.STOP";
    private Notification foregroundNotification;
    private final java.util.ArrayDeque<Intent> pendingStarts=new java.util.ArrayDeque<>();
    private static final String CHANNEL="dahoam_audio";
    static boolean enabled(Context c) {
        return c.getSharedPreferences("ha", 0).getBoolean("audio_receiver", false);
    }

    static void disable(Context c) {
        c.getSharedPreferences("ha", 0).edit().putBoolean("audio_receiver", false).apply();
        sync(c);
    }

    static synchronized void saveBell(Context c, BellPrefs prefs) throws Exception {
        new Store(c).write("bell.json", prefs.json());
    }

    static synchronized BellPrefs bell(Context c) {
        try {
            return new BellPrefs(new Store(c).read("bell.json"));
        } catch (Exception missing) {
            try {
                return new BellPrefs(null);
            } catch (Exception impossible) {
                throw new IllegalStateException();
            }
        }
    }

    static void ring(Context c, String fingerprint) {
        c.startService(new Intent(c, AudioReceiverService.class).setAction(BELL).putExtra("fingerprint", fingerprint));
    }

    static void sync(Context c) {
        if (enabled(c)||bell(c).enabled) c.startService(new Intent(c, AudioReceiverService.class));
        else c.stopService(new Intent(c, AudioReceiverService.class));
    }

    static void testMode(Context c, boolean test) {
        c.getSharedPreferences("ha", 0).edit().putBoolean("audio_test", test).apply();
        sync(c);
    }

    private final Runnable tick=new Runnable() {
        public void run() {
            if (closing) return;
            if (ha!=null&&ha.audioReady()) report(0, false);
            handler.postDelayed(this, 10000);
        }
    };
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager manager=(NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Panel-Audio", NotificationManager.IMPORTANCE_LOW));
        Intent open=new Intent(this, MainActivity.class);
        PendingIntent pending=PendingIntent.getActivity(this, 38, open, PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this, 39, new Intent(this, AudioReceiverService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        foregroundNotification=new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Audioempfänger aktiv").setContentText("Audioempfänger / lokale KNX-Klingel").setContentIntent(pending)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause, "Stopp", stop).build()).setOngoing(true)
                .build();
        startForeground(38, foregroundNotification);
        new Thread(()->{
            float savedVolume=getSharedPreferences("audio", 0).getFloat("volume", .5f);
            boolean savedMuted=getSharedPreferences("audio", 0).getBoolean("muted", false);
            getSharedPreferences("ha", 0).getBoolean("audio_receiver", false);
            new TokenStore(this).hasToken();
            handler.post(()->{
                if (closing) return;
                initializePlayer(savedVolume, savedMuted);
                while (!pendingStarts.isEmpty()&&!closing) handleStart(pendingStarts.removeFirst());
            });
        }, "dahoam-audio-init").start();
    }

    private void initializePlayer(float savedVolume, boolean savedMuted) {
        volume=savedVolume;
        if (!Float.isFinite(volume)||volume<0||volume>1) volume=.5f;
        muted=savedMuted;
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF);
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(false);
        player=new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http)))
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(3000, 15000, 500, 1000)
                .setTargetBufferBytes(4*1024*1024).build()).build();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build());
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_LOCAL);
        player.setVolume(muted?0:volume);
        player.addListener(new Player.Listener() {
            @Override public void onEvents(Player p, Player.Events events) {
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                        ||events.contains(Player.EVENT_IS_PLAYING_CHANGED)) android.util.Log.i("DahoamAudio",
                        "playback_state="+p.getPlaybackState()+" playing="+p.isPlaying()+" bell="+bellPlaying);
                if (bellPlaying&&p.getPlaybackState()==Player.STATE_ENDED) {
                    bellPlaying=false;
                    player.setVolume(muted?0:volume);
                }
                report(0, false);
            }
            @Override public void onPlayerError(PlaybackException failure) {
                error=true;
                android.util.Log.w("DahoamAudio",
                        "playback_error="+failure.errorCode+" cause="+(failure.getCause()==null?"none":failure.getCause().getClass()
                        .getSimpleName()));
                report(0, true);
            }
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(38, foregroundNotification);
        if (player==null) {
            if (pendingStarts.size()<8) pendingStarts.addLast(intent==null?new Intent():new Intent(intent));
            return START_NOT_STICKY;
        }
        return handleStart(intent);
    }

    private int handleStart(Intent intent) {
        android.content.SharedPreferences preferences=getSharedPreferences("ha", 0);
        String next=preferences.getString("server", "")+"|"+preferences.getString("profile_id", "");
        boolean test=preferences.getBoolean("audio_test", false)||new java.io.File(getFilesDir(), "interaction-test").exists();
        BellPrefs local=bell(this);
        String bellRoute=local.uid+":"+local.fingerprint+":"+local.file+":"+local.enabled;
        if (!bellIdentity.equals(bellRoute)&&bellPlaying) {
            player.stop();
            player.clearMediaItems();
            bellPlaying=false;
            player.setVolume(muted?0:volume);
        }
        bellIdentity=bellRoute;
        boolean remote=enabled(this)&&!preferences.getString("profile_id", "").isEmpty()&&new TokenStore(this).hasToken();
        if (!remote&&!local.enabled) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (testMode!=test) {
            player.stop();
            player.clearMediaItems();
            bellPlaying=false;
        }
        testMode=test;
        if (remote&&(ha==null||!identity.equals(next))) {
            if (ha!=null) ha.shutdown();
            player.stop();
            player.clearMediaItems();
            bellPlaying=false;
            identity=next;
            error=false;
            ha=new Ha(getApplicationContext(), ()->null, JSONObject::new, new Ha.Listener() {
                public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d) {}
                public void changed() {}
                public void message(String message) {}
            });
            ha.audio(new Ha.AudioListener() {
                public void command(JSONObject command) {
                    receive(command);
                }
                public void disconnected() {}
            });
            ha.start();
        } else if (!remote&&ha!=null) {
            ha.shutdown();
            ha=null;
            identity="";
            if (!bellPlaying) {
                player.stop();
                player.clearMediaItems();
            }
        }
        if (intent!=null&&CALL_BELL_STOP.equals(intent.getAction())&&bellPlaying) {
            bellPlaying=false;
            player.stop();
            player.clearMediaItems();
            player.setVolume(muted?0:volume);
        }
        SipService sip=SipService.instance;
        boolean sipRinging=sip!=null&&sip.incoming();
        if (intent!=null&&BELL.equals(intent.getAction())&&!sipRinging&&!testMode&&local.enabled
                &&local.fingerprint.equals(intent.getStringExtra("fingerprint"))) {
            // The private caller validates the live receive route before each dispatch.
            // Recheck the selected file and fingerprint here without parsing the dashboard.
            try {
                java.io.File file=new java.io.File(getFilesDir(), local.file);
                if (file.isFile()) {
                    error=false;
                    bellPlaying=true;
                    player.setVolume((float) local.volume);
                    player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)));
                    player.prepare();
                    player.play();
                }
            } catch (Exception failure) {
                error=true;
            }
        }
        if (intent!=null&&STOP.equals(intent.getAction())) {
            bellPlaying=false;
            player.stop();
            player.clearMediaItems();
            player.setVolume(muted?0:volume);
            report(0, false);
        }
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
        return START_NOT_STICKY;
    }

    private void receive(JSONObject value) {
        if (closing||ha==null||!ha.audioReady()) return;
        int id=value.optInt("command_id");
        try {
            AudioCommand command=new AudioCommand(value);
            if (!value.optString("kind").equals("audio_command")) throw new IllegalArgumentException();
            if (testMode) {
                report(id, true);
                return;
            }
            if (bellPlaying) {
                bellPlaying=false;
                player.setVolume(muted?0:volume);
            }
            error=false;
            switch (command.action) {
                case "play_media":
                    player.setMediaItem(MediaItem.fromUri(command.url));
                    player.prepare();
                    player.play();
                    break;
                case "play":
                    if (player.getMediaItemCount()==0||player.getPlaybackState()==Player.STATE_ENDED) throw new IllegalStateException();
                    player.play();
                    break;
                case "pause":
                    player.pause();
                    break;
                case "stop":
                    player.stop();
                    player.clearMediaItems();
                    break;
                case "volume":
                    volume=(float) command.volume;
                    player.setVolume(muted?0:volume);
                    break;
                case "mute":
                    muted=command.muted;
                    player.setVolume(muted?0:volume);
                    break;
            }
            getSharedPreferences("audio", 0).edit().putFloat("volume", volume).putBoolean("muted", muted).apply();
            report(id, false);
        } catch (Exception failure) {
            report(id, true);
        }
    }

    private void report(int commandId, boolean failed) {
        if (closing||ha==null||!ha.audioReady()) return;
        try {
            int playback=player.getPlaybackState();
            String state=playback==Player.STATE_IDLE||playback==Player.STATE_ENDED?"idle":playback==Player.STATE_BUFFERING?"buffering"
                    :player.isPlaying()?"playing":"paused";
            JSONObject report=new JSONObject().put("state", state).put("volume", volume).put("muted", muted).put("test_mode", testMode)
                    .put("error", failed||error);
            if (commandId>0) report.put("command_id", commandId);
            ha.audioStatus(report);
        } catch (Exception ignored) {
            Logs.ignored("AudioReceiverService.report", ignored);
        }
    }

    @Override public void onDestroy() {
        closing=true;
        pendingStarts.clear();
        handler.removeCallbacksAndMessages(null);
        if (ha!=null) ha.shutdown();
        if (player!=null) player.release();
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
