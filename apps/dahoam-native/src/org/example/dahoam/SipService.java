package org.example.dahoam;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.*;
import org.json.*;
import org.linphone.core.*;
import java.util.*;

/** App-owned SIP endpoint. No HA credentials, UART, vendor app or hardware lease. */
public final class SipService extends Service {
    static final String CHANNEL="dahoam_sip", CALL_CHANNEL="dahoam_sip_calls";
    static volatile SipService instance;
    static String status="Aus";
    static final String[] registrations={"Aus", "Aus"};
    final Handler handler=new Handler(Looper.getMainLooper());
    private AccessDeclineSync declineSync;
    private volatile int callEpoch;
    private Core core;
    private SipPrefs prefs;
    private Call active;
    private volatile String callKey="";
    private String callState="", peer="";
    private android.media.AudioFocusRequest ringFocus;
    private int focusGeneration;
    private int previousAudioMode=-1;
    private boolean previousSpeakerphone;
    private MediaPlayer ring;
    private int generation;
    private boolean closing, loading, test, reloadPending;
    private Notification notification;
    private final Map<Account, Integer> accounts=new HashMap<>();
    private final Map<Integer, Account> byIndex=new HashMap<>();
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener testListener=(p, k)->{
        if ("audio_test".equals(k)) reload();
    };
    static boolean test(Context context) {
        return context.getSharedPreferences("ha", 0).getBoolean("audio_test", false)
                ||new java.io.File(context.getFilesDir(), "interaction-test").exists();
    }

    static void sync(Context context) {
        context.startService(new Intent(context, SipService.class));
    }

    static String state() {
        return status;
    }

    boolean hasCore() {
        return core!=null;
    }

    String key() {
        return callKey;
    }

    String peer() {
        return peer;
    }

    String callState() {
        return callState;
    }

    boolean incoming() {
        return active!=null&&(active.getState()==Call.State.IncomingReceived||active.getState()==Call.State.IncomingEarlyMedia);
    }

    boolean connected() {
        return active!=null&&(active.getState()==Call.State.StreamsRunning||active.getState()==Call.State.Connected);
    }

    boolean muted() {
        return active!=null&&active.getMicrophoneMuted();
    }

    boolean video() {
        return active!=null&&active.getCurrentParams().isVideoEnabled();
    }

    private final CoreListenerStub listener=new CoreListenerStub() {
        @Override public void onAccountRegistrationStateChanged(Core c, Account a, RegistrationState state, String message) {
            Integer index=accounts.get(a);
            if (index!=null) registrations[index]=state==RegistrationState.Ok?"Angemeldet":state==RegistrationState.Failed
                    ?"Anmeldung fehlgeschlagen":state==RegistrationState.Progress||state==RegistrationState.Refreshing?"Anmeldung läuft"
                    :"Nicht angemeldet";
        }
        @Override public void onCallStateChanged(Core c, Call call, Call.State state, String message) {
            handleCall(call, state);
        }
    };
    @Override public void onCreate() {
        super.onCreate();
        declineSync=new AccessDeclineSync(this);
        instance=this;
        NotificationManager manager=(NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "SIP-Verbindung", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel calls=new NotificationChannel(CALL_CHANNEL, "SIP-Anrufe", NotificationManager.IMPORTANCE_HIGH);
        calls.setSound(null, null);
        manager.createNotificationChannel(calls);
        notification=baseNotification("SIP wird geladen").build();
        startForeground(71, notification);
        getSharedPreferences("ha", 0).registerOnSharedPreferenceChangeListener(testListener);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(71, notification);
        if (intent!=null&&intent.hasExtra("command")) {
            command(intent.getStringExtra("command"), intent.getStringExtra("call_key"));
            return START_STICKY;
        }
        reload();
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification.Builder baseNotification(String text) {
        PendingIntent open=PendingIntent.getActivity(this, 71, new Intent(this, MainActivity.class).putExtra("setup_page", "sip"),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("SIP-Verbindung")
                .setContentText(text).setContentIntent(open).setOngoing(true);
    }

    private void publish(String next) {
        status=next;
        notification=baseNotification(next).build();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(71, notification);
    }

    void reload() {
        if (closing) return;
        if (test(this)&&core!=null) {
            stopCore();
            publish("Testmodus · SIP-Verbindungen gesperrt");
        }
        if (loading) {
            reloadPending=true;
            return;
        }
        loading=true;
        final int expected=++generation;
        new Thread(()->{
            SipPrefs loaded=null;
            try {
                loaded=new SipStore(this).load();
            } catch (Exception ignored) {
                Logs.ignored("SipService.reload", ignored);
            }
            final SipPrefs value=loaded;
            handler.post(()->{
                loading=false;
                if (closing||generation!=expected) return;
                if (reloadPending) {
                    reloadPending=false;
                    reload();
                    return;
                }
                stopCore();
                prefs=value;
                test=test(this);
                if (value==null) {
                    publish("SIP-Konfiguration kann nicht entschlüsselt werden");
                    stopSelf();
                    return;
                }
                if (!value.enabled()) {
                    status="Aus";
                    stopSelf();
                    return;
                }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                    publish("Mikrofonberechtigung fehlt");
                    stopSelf();
                    return;
                }
                if (test) {
                    publish("Testmodus · SIP-Verbindungen gesperrt");
                    return;
                }
                try {
                    startCore();
                } catch (Throwable failed) {
                    stopCore();
                    publish("SIP-Engine konnte nicht gestartet werden");
                    android.util.Log.w("DahoamSip", "engine_start_failed="+failed.getClass().getSimpleName());
                }
            });
        }, "dahoam-sip-config").start();
    }

    private void startCore() throws Exception {
        Factory factory=Factory.instance();
        factory.setDebugMode(false, "DahoamSip");
        factory.enableLogcatLogs(false);
        factory.getLoggingService().setLogLevelMask(0);
        factory.getLoggingService().setStackTraceDumpsEnabled(false);
        // Buffer-backed config has no file destination; authentication never enters a linphonerc.
        org.linphone.core.Config cfg=factory.createConfigFromString("[audio]\nandroid_disable_audio_focus_requests=1\n[misc]\nmax_calls=1\n[net]\nmtu=1300\n[sip]\nstore_auth_info=0\n[storage]\nuri=null\n");
        core=factory.createCoreWithConfig(cfg, getApplicationContext());
        core.setAutoIterateEnabled(true);
        core.addListener(listener);
        core.verifyServerCertificates(true);
        core.verifyServerCn(true);
        core.setUserAgent(Brand.SLUG, "0.1");
        core.setMaxCalls(1);
        core.setIncTimeout(prefs.data.optInt("ring_seconds", 30));
        core.setNortpTimeout(30);
        core.setEchoCancellationEnabled(prefs.data.optBoolean("echo_cancel", true));
        core.setVideoCaptureEnabled(false);
        core.setVideoDisplayEnabled(prefs.data.optBoolean("video", true));
        core.setNativeRingingEnabled(false);
        core.setRing(null);
        core.setRingback(null);
        core.setUseRfc2833ForDtmf(!prefs.data.optBoolean("dtmf_info"));
        core.setUseInfoForDtmf(prefs.data.optBoolean("dtmf_info"));
        core.setMediaEncryption("srtp".equals(prefs.data.optString("encryption"))?MediaEncryption.SRTP:MediaEncryption.None);
        core.setMediaEncryptionMandatory("srtp".equals(prefs.data.optString("encryption")));
        boolean udp=false, tcp=false, tls=false;
        for (int i=0;i<prefs.accounts().length();i++) {
            JSONObject a=prefs.accounts().getJSONObject(i);
            if (!a.optBoolean("enabled")) continue;
            String transport=a.optString("transport", "UDP");
            udp|=transport.equals("UDP");
            tcp|=transport.equals("TCP");
            tls|=transport.equals("TLS");
        }
        if (tcp&&tls
                &&prefs.data.optInt("local_port", 5060)==prefs.data.optInt("local_tls_port", 5061)) throw new IllegalArgumentException();
        Transports transports=factory.createTransports();
        transports.setUdpPort(udp?prefs.data.optInt("local_port", 5060):0);
        transports.setTcpPort(tcp?prefs.data.optInt("local_port", 5060):0);
        transports.setTlsPort(tls?prefs.data.optInt("local_tls_port", 5061):0);
        transports.setDtlsPort(0);
        if (core.setTransports(transports)!=0) throw new IllegalStateException();
        NatPolicy nat=core.createNatPolicy();
        String stun=prefs.data.optString("stun", "");
        nat.setStunEnabled(!stun.isEmpty());
        nat.setStunServer(stun);
        nat.setIceEnabled(prefs.data.optBoolean("ice"));
        nat.setTurnEnabled(false);
        nat.setUpnpEnabled(false);
        core.setNatPolicy(nat);
        VideoActivationPolicy video=factory.createVideoActivationPolicy();
        video.setAutomaticallyAccept(prefs.data.optBoolean("early_media")&&prefs.data.optBoolean("video", true));
        video.setAutomaticallyInitiate(false);
        video.setAutomaticallyAcceptDirection(MediaDirection.RecvOnly);
        core.setVideoActivationPolicy(video);
        PayloadType[] payloads=core.getAudioPayloadTypes();
        String preferred=prefs.data.optString("codec", "PCMA");
        Arrays.sort(payloads, (a, b)->Boolean.compare(!a.getMimeType().equalsIgnoreCase(preferred), !b.getMimeType()
                .equalsIgnoreCase(preferred)));
        core.setAudioPayloadTypes(payloads);
        JSONArray list=prefs.accounts();
        for (int i=0;i<list.length();i++) {
            JSONObject a=list.getJSONObject(i);
            if (!a.optBoolean("enabled")) continue;
            AccountParams params=core.createAccountParams();
            String domain=a.getString("domain"), user=a.getString("username");
            Address identity=factory.createAddress("sip:"+user+"@"+domain);
            identity.setDisplayName(a.optString("name", Brand.NAME));
            if (params.setIdentityAddress(identity)!=0) throw new IllegalArgumentException();
            TransportType transport=TransportType.valueOf(a.optString("transport", "UDP")
                    .equals("TLS")?"Tls":a.optString("transport", "UDP").equals("TCP")?"Tcp":"Udp");
            Address server=factory.createAddress("sip:"+domain+":"+a.optInt("port", 5060));
            server.setTransport(transport);
            if (params.setServerAddress(server)!=0) throw new IllegalArgumentException();
            String proxy=a.optString("proxy", "");
            if (!proxy.isEmpty()) {
                Address route=factory.createAddress("sip:"+proxy);
                route.setTransport(transport);
                params.setRoutesAddresses(new Address[]{route});
                params.setOutboundProxyEnabled(true);
            }
            params.setTransport(transport);
            params.setRegisterEnabled(a.optBoolean("register", true));
            params.setExpires(a.optInt("expires", 600));
            params.setPushNotificationAllowed(false);
            params.setRemotePushNotificationAllowed(false);
            String password=a.optString("password", "");
            if (!password.isEmpty()) core.addAuthInfo(factory.createAuthInfo(user, a.optString("auth_user", "")
                    .isEmpty()?null:a.optString("auth_user"), password, null, a.optString("realm", "").isEmpty()?null:a.optString("realm"),
                    domain));
            Account account=core.createAccount(params);
            accounts.put(account, i);
            byIndex.put(i, account);
            core.addAccount(account);
            if (byIndex.size()==1) {
                core.setDefaultAccount(account);
                core.setPrimaryContact(identity.asStringUriOnly());
            }
            registrations[i]=a.optBoolean("register", true)?"Anmeldung läuft":"Direktkonto · ohne Registrierung";
        }
        if (byIndex.isEmpty()) throw new IllegalArgumentException();
        core.start();
        publish("Bereit · SIP aktiv");
    }

    private CallParams callParams(Call call) {
        CallParams p=core.createCallParams(call);
        p.setAudioEnabled(true);
        p.setAudioDirection(MediaDirection.SendRecv);
        p.setMicEnabled(true);
        p.setVideoEnabled(prefs.data.optBoolean("video", true)
                &&(call==null||call.getRemoteParams()!=null&&call.getRemoteParams().isVideoEnabled()));
        p.setVideoDirection(MediaDirection.RecvOnly);
        p.setCameraEnabled(false);
        return p;
    }

    boolean dial(String uri, int index) {
        if (!allowed()||active!=null||!SipPrefs.target(uri)||!byIndex.containsKey(index)) return false;
        CallParams p=callParams(null);
        p.setAccount(byIndex.get(index));
        Call dialed=core.inviteAddressWithParams(Factory.instance().createAddress(uri), p);
        return dialed!=null&&active!=null;
    }

    private boolean allowed() {
        return !closing&&!loading&&!test(this)&&core!=null&&prefs!=null&&prefs.enabled()
                &&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }

    private void handleCall(Call call, Call.State state) {
        if (state==Call.State.IncomingReceived) {
            if (!allowed()||active!=null&&active!=call) {
                call.decline(Reason.Busy);
                return;
            }
            String remote=call.getRemoteAddress().asStringUriOnly();
            if (prefs.data.optBoolean("trusted_only")&&!prefs.trusted(remote)) {
                call.decline(Reason.Declined);
                return;
            }
            callEpoch++;
            active=call;
            callKey=UUID.randomUUID().toString();
            peer=remote;
            callState="Eingehender Anruf";
            showCall();
            if (prefs.data.optBoolean("early_media")&&prefs.data.optBoolean("video", true)&&call.getRemoteParams()!=null
                    &&call.getRemoteParams().isVideoEnabled()) {
                CallParams preview=callParams(call);
                preview.setAudioDirection(MediaDirection.RecvOnly);
                preview.setMicEnabled(false);
                preview.setEarlyMediaSendingEnabled(false);
                call.setMicrophoneMuted(true);
                if (call.acceptEarlyMediaWithParams(preview)!=0) {
                    call.setMicrophoneMuted(false);
                    android.util.Log.w("DahoamSip", "early_media_not_started");
                }
            }
            startRing();
            if (prefs.data.optBoolean("auto_answer")&&prefs.trusted(remote)) {
                String key=callKey;
                handler.postDelayed(()->command("answer", key), 1000);
            }
            return;
        }
        if (state==Call.State.OutgoingInit) {
            callEpoch++;
            active=call;
            callKey=UUID.randomUUID().toString();
            peer=call.getRemoteAddress().asStringUriOnly();
            callState="Anruf wird aufgebaut";
            requestCallFocus();
            showCall();
            return;
        }
        if (call!=active) return;
        if (state==Call.State.Connected||state==Call.State.StreamsRunning) {
            stopRing();
            requestCallFocus();
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(72);
            callState="Verbunden";
            call.setSpeakerVolumeGain(prefs.data.optInt("call_volume", 70)/100f);
            speaker(true);
        }
        else if (state==Call.State.IncomingEarlyMedia) {
            callState="Vorschau · eingehender Anruf";
            call.setSpeakerVolumeGain(prefs.data.optInt("call_volume", 70)/100f);
            speaker(true);
        }
        else if (state==Call.State.OutgoingRinging) callState="Gegenstelle klingelt";
        else if (state==Call.State.Paused||state==Call.State.PausedByRemote) callState="Gehalten";
        else if (state==Call.State.Error||state==Call.State.End||state==Call.State.Released) {
            stopRing();
            releaseCallFocus();
            active=null;
            peer="";
            callKey="";
            callState=state==Call.State.Error?"Anruf fehlgeschlagen":"Anruf beendet";
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(72);
            return;
        }
    }

    private void showCall() {
        Intent open=new Intent(this, MainActivity.class).putExtra("sip_call", callKey)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending=PendingIntent.getActivity(this, 72, open, PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n=new Notification.Builder(this, CALL_CHANNEL).setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("SIP-Anruf").setContentText(peer).setCategory(Notification.CATEGORY_CALL)
                .setContentIntent(pending).setFullScreenIntent(pending, true).setOngoing(true);
        if (incoming()) n.addAction(new Notification.Action.Builder(android.R.drawable.sym_action_call, "Annehmen", action("answer", 73))
                .build());
        n.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Beenden", action("hangup", 74))
                .build());
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(72, n.build());
        try {
            startActivity(open);
        } catch (Exception ignored) {
            Logs.ignored("SipService.showCall", ignored);
        }
    }

    private PendingIntent action(String command, int code) {
        return PendingIntent.getService(this, code, new Intent(this, SipService.class).putExtra("command", command)
                .putExtra("call_key", callKey), PendingIntent.FLAG_CANCEL_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    void command(String command, String key) {
        if (!allowed()||active==null||key==null||!key.equals(callKey)) return;
        switch (command) {
            case "answer":
                if (incoming()) {
                stopRing();
                if (active.getState()==Call.State.IncomingEarlyMedia) active.setMicrophoneMuted(false);
                active.acceptWithParams(callParams(active));
                }
                break;
            case "hangup":
                stopRing();
                if (incoming()) {
                String declinedPeer=peer;
                int epoch=callEpoch;
                active.decline(Reason.Declined);
                declineSync.rejected(declinedPeer, ()->callEpoch==epoch);
                } else active.terminate();
                break;
            case "mute":
                active.setMicrophoneMuted(!active.getMicrophoneMuted());
                break;
        }
    }

    boolean dtmf(String digits, String key) {
        if (!allowed()||!connected()||!callKey.equals(key)||digits==null||!digits.matches("[0-9A-D*#]{1,16}")) return false;
        return active.sendDtmfs(digits)==0;
    }

    String doorDigits() {
        return prefs==null?"":prefs.data.optString("door_dtmf", "");
    }

    void attachVideo(android.view.TextureView view) {
        if (core!=null) core.setNativeVideoWindowId(view);
    }

    @Override protected void dump(java.io.FileDescriptor fd, java.io.PrintWriter out, String[] args) {
        out.println("ring_volume="+(prefs==null?-1
                :prefs.data.optInt("ring_volume", 60))+" ring_playing="+ringPlaying()+" call_audio_focus="+(ringFocus!=null));
        out.println("SIP core="+(core!=null)+" call="+(active!=null));
        if (active==null) return;
        CallParams p=active.getCurrentParams();
        out.println("state="+active.getState()+" video="+p.isVideoEnabled()+" direction="+p.getVideoDirection()+" audio_direction="+p.getAudioDirection()+" mic_enabled="+p.isMicEnabled()+" microphone_muted="+active.getMicrophoneMuted());
        PayloadType codec=p.getUsedVideoPayloadType();
        VideoDefinition size=p.getReceivedVideoDefinition();
        out.println("video_codec="+(codec==null?"none"
                :codec.getMimeType())+" received_fps="+p.getReceivedFramerate()+" received_size="+(size==null?"none"
                :size.getWidth()+"x"+size.getHeight()));
        CallStats stats=active.getVideoStats();
        if (stats!=null) out.println("video_download_kbit="+stats.getDownloadBandwidth()+" video_upload_kbit="+stats.getUploadBandwidth()+" video_ice="+stats.getIceState());
    }

    private void speaker(boolean on) {
        if (core==null||active==null) return;
        for (AudioDevice device:core.getAudioDevices()) if (device.getType()==AudioDevice.Type.Speaker) {
            active.setOutputAudioDevice(device);
            return;
        }
    }

    // One app-owned focus request spans ringing, early media and the answered call.
    // The SDK's independent exclusive request otherwise interrupts our own bell.
    private boolean requestCallFocus() {
        if (ringFocus!=null) return true;
        android.media.AudioManager audio=(android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        final int epoch=++focusGeneration;
        ringFocus=new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .build())
        .setOnAudioFocusChangeListener(focus->{
            if (epoch!=focusGeneration) return;
            if (focus<0) {
                stopRing();
                releaseCallFocus();
                if (connected()) active.pause();
            }
        }, handler).build();
        boolean granted=audio.requestAudioFocus(ringFocus)==android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!granted) {
            ringFocus=null;
            focusGeneration++;
        } else {
            previousAudioMode=audio.getMode();
            previousSpeakerphone=audio.isSpeakerphoneOn();
            audio.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION);
            audio.setSpeakerphoneOn(true);
        }
        android.util.Log.i("DahoamSip", "call_audio_focus="+granted);
        return granted;
    }

    private void releaseCallFocus() {
        focusGeneration++;
        android.media.AudioManager audio=(android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (ringFocus!=null) {
            audio.abandonAudioFocusRequest(ringFocus);
            ringFocus=null;
        }
        if (previousAudioMode>=0) {
            audio.setSpeakerphoneOn(previousSpeakerphone);
            audio.setMode(previousAudioMode);
            previousAudioMode=-1;
        }
    }

    private void startRing() {
        stopRing();
        AudioReceiverService.stopBellForCall(this);
        if (!requestCallFocus()||prefs.data.optInt("ring_volume", 60)==0) return;
        try {
            BellPrefs local=AudioReceiverService.bell(this);
            java.io.File file=new java.io.File(getFilesDir(), local.file);
            boolean custom=local.enabled&&file.isFile();
            ring=new MediaPlayer();
            ring.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (custom) ring.setDataSource(file.getAbsolutePath());
            else ring.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            ring.setLooping(true);
            float v=custom?(float) local.volume:prefs.data.optInt("ring_volume", 60)/100f;
            ring.setVolume(v, v);
            ring.setOnErrorListener((p, what, extra)->{
                android.util.Log.w("DahoamSip", "ring_error="+what+":"+extra);
                stopRing();
                return true;
            });
            ring.setOnPreparedListener(p->{
                if (p==ring&&allowed()&&incoming()) {
                    p.start();
                    android.util.Log.i("DahoamSip", "ring_playing=true custom="+custom+" volume="+v);
                }
            });
            ring.prepareAsync();
        } catch (Exception failure) {
            android.util.Log.w("DahoamSip", "ring_start_failed="+failure.getClass().getSimpleName());
            stopRing();
        }
    }

    private boolean ringPlaying() {
        try {
            MediaPlayer current=ring;
            return current!=null&&current.isPlaying();
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    private void stopRing() {
        if (ring!=null) {
            try {
                ring.release();
            } catch (Exception ignored) {
                Logs.ignored("SipService.stopRing", ignored);
            }
            ring=null;
        }
    }

    private void stopCore() {
        callEpoch++;
        stopRing();
        releaseCallFocus();
        if (core!=null) {
            try {
                core.removeListener(listener);
                core.terminateAllCalls();
                core.stop();
                core.clearAllAuthInfo();
                core.clearAccounts();
                core.clearCallLogs();
            } catch (Throwable ignored) {
                Logs.ignored("SipService.stopCore", ignored);
            }
            core=null;
        }
        active=null;
        peer="";
        callKey="";
        accounts.clear();
        byIndex.clear();
        Arrays.fill(registrations, "Aus");
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(72);
    }

    @Override public void onDestroy() {
        closing=true;
        if (declineSync!=null) declineSync.close();
        generation++;
        handler.removeCallbacksAndMessages(null);
        getSharedPreferences("ha", 0).unregisterOnSharedPreferenceChangeListener(testListener);
        stopCore();
        if (instance==this) instance=null;
        stopForeground(true);
        super.onDestroy();
    }
}
