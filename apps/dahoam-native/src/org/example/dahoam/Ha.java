package org.example.dahoam;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.*;
import org.json.*;
import okhttp3.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** HA registry sync and bounded entity actions; physical writes are suppressed in tests. */
final class Ha {
    interface Listener {
        void synced(JSONArray floors, JSONArray areas, JSONArray entities, JSONArray devices);
        default void synced(JSONArray floors, JSONArray areas, JSONArray entities, JSONArray devices, CompanionProfile profile) {
            synced(floors, areas, entities, devices);
        }

        default void syncStarted(boolean manual) {}
        default void syncFailed(String reason) {}
        default void syncReset() {}
        void changed();
        default void stateChanged(String entity) {
            changed();
        }

        void message(String s);
        /** HA changed a mirrored panel setting; sync now instead of waiting for the next poll. */
        default void settingsRequested() {}
        default boolean previewAnimation(JSONObject event) { return false; }
        /** The shopping list changed (on the panel or anywhere else); items are in {@link Ha#shoppingItems()}. */
        default void shoppingChanged() {}
    }

    interface LedListener {
        void command(JSONObject event, java.util.function.BooleanSupplier current);
        void disconnected();
    }

    private LedListener leds;
    private volatile boolean ledsReady;
    private int ledsSubscription;
    private final Set<Integer> ledReports=new HashSet<>();
    void leds(LedListener listener) {
        leds=listener;
    }

    boolean ledsReady() {
        return ready&&ledsReady;
    }

    private synchronized void subscribeLeds() {
        if (leds==null||audio!=null||!ready||profileId().isEmpty()||socket==null) return;
        try {
            if (ledsSubscription!=0) socket.send(new JSONObject().put("id", ++seq).put("type", "unsubscribe_events")
                    .put("subscription", ledsSubscription).toString());
            ledsReady=false;
            ledReports.clear();
            ledsSubscription=++seq;
            socket.send(new JSONObject().put("id", ledsSubscription).put("type", "dahoam/leds/subscribe").put("protocol", 1)
                    .put("profile_id", profileId()).toString());
        } catch (Exception ignored) {
            ledsReady=false;
        }
    }

    synchronized void ledsStatus(JSONObject state) {
        if (!ledsReady()||socket==null) return;
        try {
            int id=++seq;
            ledReports.add(id);
            if (ledReports.size()>16) throw new IOException();
            JSONObject report=new JSONObject(state.toString()).put("id", id).put("type", "dahoam/leds/status")
                    .put("profile_id", profileId()).put("subscription", ledsSubscription);
            if (!socket.send(report.toString())) throw new IOException();
            final int gen=generation;
            ui.postDelayed(()->{
                synchronized (Ha.this) {
                    if (gen==generation&&ledReports.contains(id)) {
                        ledsReady=false;
                        ledReports.clear();
                        if (leds!=null) leds.disconnected();
                    }
                }
            }, 15000);
        } catch (Exception error) {
            ledsReady=false;
            ledReports.clear();
            if (leds!=null) ui.post(leds::disconnected);
        }
    }

    interface CameraListener {
        void command(JSONObject event, java.util.function.BooleanSupplier current);
        void disconnected();
        void connected();
    }

    private CameraListener cameraListener;
    private volatile boolean cameraReady;
    private int cameraSubscription;
    private final Set<Integer> cameraReports=new HashSet<>();
    void camera(CameraListener listener) {
        cameraListener=listener;
    }

    boolean cameraReady() {
        return ready&&cameraReady;
    }

    synchronized boolean cameraCanSend() {
        return cameraReady()&&socket!=null&&cameraReports.size()<2&&socket.queueSize()<262144;
    }

    private synchronized void subscribeCamera() {
        if (cameraListener==null||audio!=null||!ready||profileId().isEmpty()||socket==null) return;
        try {
            cameraReady=false;
            cameraReports.clear();
            cameraSubscription=++seq;
            socket.send(new JSONObject().put("id", cameraSubscription).put("type", "dahoam/camera/subscribe").put("protocol", 1)
                    .put("profile_id", profileId()).toString());
        } catch (Exception ignored) {
            cameraReady=false;
        }
    }

    private synchronized void cameraDisconnected() {
        cameraReady=false;
        cameraSubscription=0;
        cameraReports.clear();
        if (cameraListener!=null) ui.post(cameraListener::disconnected);
    }

    synchronized void cameraStatus(JSONObject state) {
        cameraReport("dahoam/camera/status", state);
    }

    synchronized void cameraFrame(String stream, long sequence, byte[] jpeg) {
        if (!cameraCanSend()) return;
        try {
            cameraReport("dahoam/camera/frame", new JSONObject().put("stream_id", stream).put("sequence", sequence)
                    .put("jpeg", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)));
        } catch (Exception ignored) {
            Logs.ignored("Ha.cameraFrame", ignored);
        }
    }

    private synchronized void cameraReport(String type, JSONObject state) {
        if (!cameraReady()||socket==null) return;
        try {
            if (cameraReports.size()>=4) throw new IOException();
            int id=++seq;
            cameraReports.add(id);
            JSONObject report=new JSONObject(state.toString()).put("id", id).put("type", type).put("profile_id", profileId())
                    .put("subscription", cameraSubscription);
            if (!socket.send(report.toString())) throw new IOException();
            final int gen=generation;
            ui.postDelayed(()->{
                synchronized (Ha.this) {
                    if (gen==generation&&cameraReports.contains(id)) cameraDisconnected();
                }
            }, 15000);
        } catch (Exception failure) {
            cameraDisconnected();
        }
    }

    interface AudioListener {
        void command(JSONObject command);
        void disconnected();
    }

    private AudioListener audio;
    private volatile boolean audioReady;
    private int audioSubscription;
    private final Set<Integer> audioReports=new HashSet<>();
    void audio(AudioListener listener) {
        audio=listener;
    }

    boolean audioReady() {
        return audioReady;
    }

    synchronized void audioStatus(JSONObject state) {
        if (!audioReady||socket==null) return;
        try {
            int id=++seq;
            audioReports.add(id);
            if (audioReports.size()>32) throw new IOException("No audio heartbeat acknowledgement");
            JSONObject report=new JSONObject(state.toString()).put("id", id).put("type", "dahoam/audio/status")
                    .put("profile_id", profileId()).put("subscription", audioSubscription);
            if (!socket.send(report.toString())) throw new IOException("Disconnected");
            final int gen=generation;
            ui.postDelayed(()->{
                synchronized (Ha.this) {
                    if (gen==generation&&audioReports.contains(id)) connectionLost(gen, "Audio-Verbindung unterbrochen.");
                }
            }, 15000);
        } catch (Exception failure) {
            connectionLost(generation, "Audio-Verbindung unterbrochen.");
        }
    }

    synchronized int bellSession() {
        return ready&&profileCurrent&&!profileId().isEmpty()?subscription:0;
    }

    synchronized void commitBell(int session, String profile, JSONObject value) throws Exception {
        if (bellSession()!=session||!profileId().equals(profile)) throw new IOException();
        AudioReceiverService.saveBell(context, new BellPrefs(value));
    }

    /** Report mirrored panel settings; HA replies with any changes it wants applied. */
    synchronized void settingsSync(JSONObject values, ReadCallback callback) {
        try {
            if (!ready||!profileCurrent||profileId().isEmpty()||subscription<=0) throw new IOException();
            readQuery(new JSONObject().put("type", "dahoam/settings/sync").put("profile_id", profileId()).put("subscription", subscription)
                    .put("values", values.put("birthday_preview",true).put("holiday_preview",true).put("sip_editor",true)), callback);
        } catch (Exception failed) {
            ui.post(()->callback.complete(null, "Profil nicht verfügbar"));
        }
    }

    synchronized void bellPoll(JSONObject status, ReadCallback callback) {
        try {
            if (bellSession()==0) throw new IOException();
            readQuery(new JSONObject().put("type", "dahoam/bell/poll").put("profile_id", profileId()).put("subscription", subscription)
                    .put("status", status), callback);
        } catch (Exception failed) {
            ui.post(()->callback.complete(null, "Profil nicht verfügbar"));
        }
    }

    /** The profile's shopping list (name and what the panel may do), or null without one. */
    JSONObject shopping() {
        CompanionProfile p=companion;
        return ready&&profileCurrent&&p!=null?p.data.optJSONObject("shopping_list"):null;
    }

    private volatile JSONArray shoppingItems;
    /** Last list HA pushed for the current profile, or null before the first push. */
    JSONArray shoppingItems() {
        return shopping()==null?null:shoppingItems;
    }

    void shoppingItems(JSONArray items) {
        shoppingItems=items;
        ui.post(listener::shoppingChanged);
    }

    /** dahoam/shopping/{items,add,check,clear}; results carry the updated items. */
    synchronized void shoppingQuery(String action, JSONObject fields, ReadCallback callback) {
        try {
            if (!ready||!profileCurrent||profileId().isEmpty()||shopping()==null) throw new IOException();
            JSONObject query=new JSONObject().put("type", "dahoam/shopping/"+action).put("profile_id", profileId());
            Iterator<String> keys=fields.keys();
            while (keys.hasNext()) {
                String key=keys.next();
                query.put(key, fields.get(key));
            }
            readQuery(query, callback);
        } catch (Exception failed) {
            ui.post(()->callback.complete(null, "Einkaufsliste nicht verfügbar"));
        }
    }

    /** Ask HA to push the list on this subscription; only current apps understand the event. */
    private void watchShopping(CompanionProfile profile) {
        shoppingItems=null;
        if (profile.data.optJSONObject("shopping_list")==null||subscription<=0) return;
        try {
            readQuery(new JSONObject().put("type", "dahoam/shopping/watch").put("profile_id", profileId()).put("subscription", subscription),
                    (result, error)->{
                        if (!error.isEmpty()) Logs.ignored("Ha.watchShopping", new IOException("watch"));
                    });
        } catch (JSONException invalid) {
            Logs.ignored("Ha.watchShopping", invalid);
        }
    }

    // Shared between idle sessions, scoped to this HA connection.
    final AmbientForecast ambientForecast=new AmbientForecast();

    /** Calendar sources of the current profile (id, name, colour, default); empty without a profile. */
    JSONArray calendars() {
        CompanionProfile p=companion;
        JSONArray sources=ready&&profileCurrent&&p!=null?p.data.optJSONArray("calendars"):null;
        return sources==null?new JSONArray():sources;
    }

    synchronized void calendarEvents(String start, int days, ReadCallback callback) {
        try {
            if (!ready||!profileCurrent||profileId().isEmpty()) throw new IOException();
            readQuery(new JSONObject().put("type", "dahoam/calendar/events").put("profile_id", profileId()).put("start", start)
                    .put("days", days), callback);
        } catch (Exception failed) {
            ui.post(()->callback.complete(null, "Profil nicht verfügbar"));
        }
    }

    /** Adds an event to the profile's default calendar; HA checks write support and the account's rights. */
    synchronized void calendarCreate(JSONObject event, ReadCallback callback) {
        try {
            if (!ready||!profileCurrent||profileId().isEmpty()) throw new IOException();
            JSONObject query=new JSONObject().put("type", "dahoam/calendar/create").put("profile_id", profileId());
            for (String key:new String[]{"title", "start", "end", "all_day", "location"}) query.put(key, event.get(key));
            readQuery(query, callback);
        } catch (Exception failed) {
            ui.post(()->callback.complete(null, "Profil nicht verfügbar"));
        }
    }

    interface ReadCallback {
        void complete(Object result, String error);
    }

    private final Map<Integer, ReadCallback> reads=new ConcurrentHashMap<>();
    private final ExecutorService readWorker=Executors.newFixedThreadPool(2);
    private volatile String accessToken="";
    // HA access tokens expire (30 min by default). The WebSocket stays authenticated,
    // but REST reads (camera, artwork, history) need a current token.
    static final long ACCESS_DEFAULT_LIFETIME_S=1800, ACCESS_REFRESH_MARGIN_MS=120000;
    private Runnable accessRefresh;
    private final Object refreshLock=new Object();
    // Keep a successfully decrypted session in process; reconnects must not depend on repeated hardware Keystore reads.
    private String refreshToken;
    private final java.util.function.Supplier<JSONObject> knxInventory;
    private final java.util.function.Supplier<Config> currentConfig;
    private final Listener listener;
    private final Context context;
    private final TokenStore tokens;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS).build();
    final Map<String, JSONObject> states=new ConcurrentHashMap<>();
    private WebSocket socket;
    private int seq;
    private volatile int generation;
    private boolean active, closed;
    private int retry;
    private Runnable reconnect;
    volatile boolean ready;
    boolean mock;
    private volatile String status="idle", detail="Verbinde Home Assistant, um Bereiche und Anzeigen zu übernehmen.";
    volatile long connectedAt, syncedAt;
    private JSONArray floors, areas, entities, devices;
    private boolean syncStates;
    private final Map<Integer, String> syncRequests=new HashMap<>();
    final Map<String, Integer> pending=new ConcurrentHashMap<>();
    private final Map<Integer, String> calls=new ConcurrentHashMap<>();
    private final Map<Integer, Long> commandTimes=new ConcurrentHashMap<>();
    volatile JSONObject services=new JSONObject();
    private int servicesRequest, configRequest;
    volatile String temperatureUnit="";
    private volatile java.time.ZoneId clockZone;
    java.time.ZoneId clockZone() {
        return ready&&!mock?clockZone:null;
    }

    private String server;
    private int subscription;
    private volatile CompanionProfile companion;
    private volatile boolean profileCurrent;
    private int profileRequest;
    String profileId() {
        return context.getSharedPreferences("ha", 0).getString("profile_id", "");
    }

    synchronized void profileId(String id) {
        context.getSharedPreferences("ha", 0).edit().putString("profile_id", id).apply();
        AudioReceiverService.sync(context);
        start();
    }

    boolean cardReady(JSONObject card) {
        CompanionProfile p=companion;
        if (!ready||!profileCurrent||p==null||!p.data.optString("profile_id").equals(card.optString("profile_id"))) return false;
        JSONArray cards=p.data.optJSONArray("cards");
        for (int i=0;cards!=null&&i<cards.length();i++) {
            JSONObject c=cards.optJSONObject(i);
            if (c!=null&&c.optString("id").equals(card.optString("id"))&&c.optString("revision")
                    .equals(card.optString("revision"))) return true;
        }
        return false;
    }

    synchronized void cardAction(JSONObject card, String action, Double value, boolean test, ReadCallback callback) {
        if (!cardReady(card)) {
            callback.complete(null, "Karte nicht verfügbar");
            return;
        }
        try {
            JSONObject query=new JSONObject().put("type", "dahoam/cards/action").put("profile_id", card.getString("profile_id"))
                    .put("card_id", card.getString("id")).put("revision", card.getString("revision")).put("action", action)
                    .put("interaction_test", test);
            if (value!=null) query.put("value", value);
            readQuery(query, (result, error)->callback.complete(result, error.isEmpty()?"":result instanceof JSONObject
                    ?RoomLighting.error((JSONObject) result):error));
        } catch (Exception invalid) {
            callback.complete(null, "Kartenaktion nicht verfügbar");
        }
    }

    boolean profileReady() {
        return ready&&(profileId().isEmpty()||profileCurrent);
    }

    boolean canControl(String entity) {
        CompanionProfile p=companion;
        return profileId().isEmpty()||profileCurrent&&p!=null&&p.controls.contains(entity);
    }

    boolean currentProfile(CompanionProfile profile) {
        return ready
                &&(profile==null?profileId().isEmpty():profileCurrent&&companion==profile&&profile.data.optString("profile_id")
                .equals(profileId()));
    }

    static final String CLIENT="http://localhost:55883/", REDIRECT=CLIENT+"callback";
    Ha(Context c, java.util.function.Supplier<Config> configuration, java.util.function.Supplier<JSONObject> inventory, Listener l) {
        knxInventory=inventory;
        currentConfig=configuration;
        context=c;
        listener=l;
        tokens=new TokenStore(c);
        server=c.getSharedPreferences("ha", 0).getString("server", "");
    }

    void loadMock() {
        disconnect();
        mock=true;
        try {
            JSONObject data=new Store(context).read("mock-ha.json").getJSONObject("states");
            Iterator<String> keys=data.keys();
            while (keys.hasNext()) {
                String id=keys.next();
                states.put(id, data.getJSONObject(id));
            }
            JSONObject fixture=new Store(context).read("mock-ha.json");
            services=fixture.optJSONObject("services")==null?new JSONObject():fixture.getJSONObject("services");
            ready=true;
            status("connected", "Simulierte HA-Daten · keine echte Serversitzung.");
        } catch (Exception e) {
            status("error", "HA-Mockdatei konnte nicht geladen werden.");
            message("HA-Mockdatei nicht geladen");
        }
    }

    String server() {
        return server;
    }

    String status() {
        return status;
    }

    String detail() {
        return detail;
    }

    boolean hasSession() {
        return tokens.hasToken();
    }

    String statusLabel() {
        if (mock&&ready) return "Simulation · verbunden";
        switch (status) {
            case "connected":
                return "Verbunden";
            case "reconnecting":
                return "Verbindung unterbrochen · neuer Versuch …";
            case "connecting":
                return "Verbindung wird aufgebaut …";
            case "login":
                return "Anmeldung läuft …";
            case "error":
                return "Verbindung fehlgeschlagen";
            case "signedout":
                return "Abgemeldet";
            case "required":
                return "Anmeldung erforderlich";
            default:
                return "Nicht verbunden";
        }
    }

    void status(String value, String description) {
        status=value;
        detail=description;
        changed();
    }

    void loginCancelled() {
        if (status.equals("login")) status(hasSession()?"idle":"required",
                "Anmeldung abgebrochen. Du kannst sie jederzeit erneut starten.");
    }

    void message(String s) {
        ui.post(()->listener.message(s));
    }

    void changed() {
        ui.post(listener::changed);
    }

    static boolean validServer(String url) {
        try {
            URI u=new URI(url);
            return Arrays.asList("http", "https").contains(u.getScheme())&&u.getHost()!=null&&u.getRawUserInfo()==null
                    &&u.getRawQuery()==null&&u.getRawFragment()==null;
        } catch (Exception e) {
            return false;
        }
    }

    void setServer(String url) {
        server=url.replaceAll("/+$", "");
        context.getSharedPreferences("ha", 0).edit().putString("server", server).apply();
    }

    // Explicit stops invalidate socket callbacks, refresh work and the single pending retry.
    synchronized void start() {
        if (closed) return;
        if (mock) {
            loadMock();
            return;
        }
        disconnect();
        retry=0;
        if (server.isEmpty()) {
            status("idle", "Noch kein Home-Assistant-Server eingerichtet.");
            return;
        }
        active=true;
        connectAttempt();
    }

    private synchronized void connectAttempt() {
        if (!active||closed) return;
        final int gen=++generation;
        final String endpoint=server;
        status("connecting", "Gespeicherte Sitzung wird geprüft.");
        worker.execute(()->{
            try {
                String refresh;
                synchronized (Ha.this) {
                    if (gen!=generation||!active) return;
                    refresh=refreshToken;
                }
                if (refresh==null) refresh=tokens.load();
                synchronized (Ha.this) {
                    if (gen!=generation||!active) return;
                    refreshToken=refresh;
                    if (refresh==null) {
                        active=false;
                        status("required", "Bitte melde dich an deinem Home-Assistant-Server an.");
                        return;
                    }
                }
                JSONObject t=token(refreshGrant(refresh), endpoint, gen);
                synchronized (Ha.this) {
                    if (gen==generation&&active) {
                        open(t.getString("access_token"), gen);
                        scheduleAccessRefresh(gen, refreshDelay(lifetimeMs(t)));
                    }
                }
            } catch (Exception e) {
                synchronized (Ha.this) {
                    if (gen!=generation||!active) return;
                    if (!tokens.hasToken()) {
                        disconnect();
                        status("required", "Die Sitzung ist abgelaufen. Bitte erneut anmelden.");
                    } else connectionLost(gen, e instanceof java.security.GeneralSecurityException
                            ?"Gespeicherte Sitzung kann derzeit nicht entschlüsselt werden.":"Home Assistant ist nicht erreichbar.");
                }
            }
        });
        ui.postDelayed(()->{
            synchronized (Ha.this) {
                if (gen==generation&&active&&!ready) connectionLost(gen, "Zeitüberschreitung beim Verbindungsaufbau.");
            }
        }, 30000);
    }

    private synchronized void connectionLost(int gen, String reason) {
        if (gen!=generation||!active||closed) return;
        boolean syncing=profileRequest!=0&&!profileCurrent||!syncRequests.isEmpty();
        disconnect();
        if (syncing) ui.post(()->listener.syncFailed(reason));
        active=true;
        final int expected=generation;
        long delay=Math.min(30000L, 3000L*(1L<<Math.min(retry++, 4)));
        status("reconnecting", reason+" Automatischer Neuversuch in "+(delay/1000)+" s.");
        reconnect=()->{
            synchronized (Ha.this) {
                if (expected!=generation||!active||closed) return;
                reconnect=null;
                connectAttempt();
            }
        };
        ui.postDelayed(reconnect, delay);
    }

    private static RequestBody refreshGrant(String refresh) {
        return new FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refresh).add("client_id", CLIENT).build();
    }

    static long lifetimeMs(JSONObject token) {
        long seconds=token.optLong("expires_in", ACCESS_DEFAULT_LIFETIME_S);
        return (seconds>0?seconds:ACCESS_DEFAULT_LIFETIME_S)*1000L;
    }

    /** Refresh well before expiry; very short lifetimes refresh at half-life. */
    static long refreshDelay(long lifetimeMs) {
        long delay=lifetimeMs>4*ACCESS_REFRESH_MARGIN_MS?lifetimeMs-ACCESS_REFRESH_MARGIN_MS:lifetimeMs/2;
        return Math.max(5000L, delay);
    }

    private synchronized void scheduleAccessRefresh(int gen, long delay) {
        if (accessRefresh!=null) ui.removeCallbacks(accessRefresh);
        Runnable task=new Runnable() {
            @Override public void run() {
                synchronized (Ha.this) {
                    if (accessRefresh!=this||gen!=generation||!active||closed) return;
                    accessRefresh=null;
                }
                worker.execute(()->refreshAccess(gen, null));
            }
        };
        accessRefresh=task;
        ui.postDelayed(task, delay);
    }

    /**
     * Obtain a new access token for the current session without touching the live
     * WebSocket. Never runs on the UI thread. Returns the token, or null if the
     * session changed or the refresh failed. {@code stale} is the token a caller saw
     * rejected; if another thread already replaced it, that newer token is returned.
     */
    String refreshAccess(int gen, String stale) {
        synchronized (refreshLock) {
            String endpoint, refresh;
            synchronized (this) {
                if (gen!=generation||!active||closed||mock) return null;
                if (stale!=null&&!accessToken.isEmpty()&&!stale.equals(accessToken)) return accessToken;
                endpoint=server;
                refresh=refreshToken;
            }
            if (refresh==null) return null;
            try {
                JSONObject t=token(refreshGrant(refresh), endpoint, gen);
                String access=t.getString("access_token");
                synchronized (this) {
                    if (gen!=generation||!active) return null;
                    accessToken=access;
                    scheduleAccessRefresh(gen, refreshDelay(lifetimeMs(t)));
                    return access;
                }
            } catch (Exception e) {
                synchronized (this) {
                    if (gen!=generation||!active) return null;
                    if (!tokens.hasToken()) {
                        disconnect();
                        status("required", "Die Sitzung ist abgelaufen. Bitte erneut anmelden.");
                    } else {
                        // Transient failure: keep the live socket and try again shortly.
                        scheduleAccessRefresh(gen, 60000);
                    }
                }
                return null;
            }
        }
    }

    private JSONObject token(RequestBody b, String endpoint, int gen) throws Exception {
        try (Response r=http.newCall(new Request.Builder().url(endpoint+"/auth/token").post(b).build()).execute()) {
            if (!r.isSuccessful()) {
                synchronized (this) {
                    if (gen==generation&&(r.code()==400||r.code()==401)) {
                        refreshToken=null;
                        tokens.clear();
                    }
                }
                throw new IOException("Authentication failed");
            }
            return new JSONObject(r.body().string());
        }
    }

    void login(Activity a, String url) {
        if (!validServer(url)) {
            message("Bitte eine gültige HA-Adresse eingeben");
            return;
        }
        AudioReceiverService.disable(context);
        disconnect();
        refreshToken=null;
        mock=false;
        if (!server.equals(url.replaceAll("/+$", ""))) tokens.clear();
        setServer(url);
        status("login", "Anmeldung direkt in der Panel-App.");
        new NativeLogin(a, this).start();
    }

    synchronized void completeLogin(String code, String verifier) {
        if (closed) return;
        final int gen=generation;
        final String endpoint=server;
        status("connecting", "Anmeldung wird abgeschlossen …");
        worker.execute(()->{
            try {
                JSONObject t=token(new FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("client_id", CLIENT)
                        .add("code_verifier", verifier).build(), endpoint, gen);
                synchronized (Ha.this) {
                    if (gen!=generation||closed) return;
                    tokens.save(t.getString("refresh_token"));
                    refreshToken=t.getString("refresh_token");
                    ui.post(()->{
                        synchronized (Ha.this) {
                            if (gen==generation&&!closed) start();
                        }
                    });
                }
            } catch (Exception e) {
                synchronized (Ha.this) {
                    if (gen!=generation||closed) return;
                    status("error", "Anmeldung konnte nicht abgeschlossen werden. Bitte erneut versuchen.");
                    message("HA-Anmeldung konnte nicht abgeschlossen werden");
                }
            }
        });
    }

    private synchronized int send(String type) throws JSONException {
        int id=++seq;
        if (socket==null
                ||!socket.send(new JSONObject().put("id", id).put("type", type)
                .toString())) throw new IllegalStateException("HA disconnected");
        return id;
    }

    private void open(String access, int gen) {
        accessToken=access;
        socket=http.newWebSocket(new Request.Builder().url(server.replaceFirst("^http", "ws")+"/api/websocket").build(),
                new WebSocketListener() {
            @Override public void onMessage(WebSocket ws, String text) {
                // Parse, and validate any profile snapshot, before taking the client lock:
                // the UI thread calls synchronized methods (busy, cardAction, ...) while drawing.
                if (gen!=generation) return;
                JSONObject parsed=null;
                CompanionProfile prepared=null;
                try {
                    parsed=new JSONObject(text);
                    prepared=prepareSnapshot(parsed);
                } catch (JSONException malformed) {
                    parsed=null;
                }
                final JSONObject message=parsed;
                synchronized (Ha.this) {
                    if (gen!=generation||!active) return;
                    try {
                        if (message==null) throw new JSONException("Malformed message");
                        JSONObject m=message;
                        preparedProfile=prepared;
                        String type=m.optString("type");
                        if (type.equals("auth_required")) {
                            ws.send(new JSONObject().put("type", "auth").put("access_token", access).toString());
                            return;
                        }
                        if (type.equals("auth_ok")) {
                            if (audio!=null||profileId().isEmpty()) retry=0;
                            ready=true;
                            connectedAt=System.currentTimeMillis();
                            status("connected", "Live verbunden · HA- und lokale KNX-Steuerung sind getrennt.");
                            if (audio!=null) {
                                synchronized (Ha.this) {
                                    audioSubscription=++seq;
                                    ws.send(new JSONObject().put("id", audioSubscription).put("type", "dahoam/audio/subscribe")
                                            .put("protocol", 1).put("profile_id", profileId()).toString());
                                }
                                final int expected=audioSubscription;
                                ui.postDelayed(()->{
                                    synchronized (Ha.this) {
                                        if (gen==generation&&audioSubscription==expected&&!audioReady) connectionLost(gen,
                                                "Audio-Anmeldung ohne Antwort.");
                                    }
                                }, 10000);
                                return;
                            }
                            subscribeLeds();
                            subscribeCamera();
                            sync(false);
                            servicesRequest=send("get_services");
                            configRequest=send("get_config");
                            if (profileId().isEmpty()) {
                                subscription=++seq;
                                ws.send(new JSONObject().put("id", subscription).put("type", "subscribe_events")
                                        .put("event_type", "state_changed").toString());
                            }
                            changed();
                            return;
                        }
                        if (type.equals("auth_invalid")) {
                            message("HA-Anmeldung erneuern");
                            disconnect();
                            status("required", "Die Sitzung wurde abgelehnt. Bitte erneut anmelden.");
                            return;
                        }
                        if (audio!=null) {
                            if (type.equals("result")) {
                                synchronized (Ha.this) {
                                    int id=m.optInt("id");
                                    if (id==audioSubscription) {
                                        if (m.optBoolean("success")) audioReady=true;
                                        else connectionLost(gen, "Audio-Anmeldung abgelehnt.");
                                    } else if (audioReports.remove(id)&&!m.optBoolean("success")) connectionLost(gen,
                                            "Audio-Verbindung unterbrochen.");
                                }
                                return;
                            }
                            if (type.equals("event")&&m.optInt("id")==audioSubscription&&audioReady) {
                                JSONObject event=m.getJSONObject("event");
                                ui.post(()->{
                                    if (gen==generation&&audioReady) audio.command(event);
                                });
                            }
                            return;
                        }
                        if (type.equals("result")) {
                            synchronized (Ha.this) {
                                int request=m.optInt("id");
                                if (request==cameraSubscription&&cameraSubscription!=0) {
                                    cameraReady=m.optBoolean("success");
                                    if (cameraListener!=null) ui.post(cameraReady?cameraListener::connected:cameraListener::disconnected);
                                    return;
                                }
                                if (cameraReports.remove(request)) {
                                    if (!m.optBoolean("success")) cameraDisconnected();
                                    return;
                                }
                                if (request==ledsSubscription&&ledsSubscription!=0) {
                                    ledsReady=m.optBoolean("success");
                                    if (!ledsReady&&leds!=null) ui.post(leds::disconnected);
                                    return;
                                }
                                if (ledReports.remove(request)) {
                                    if (!m.optBoolean("success")) {
                                        ledsReady=false;
                                        if (leds!=null) ui.post(leds::disconnected);
                                    }
                                    return;
                                }
                            }
                            result(m);
                        }
                        if (type.equals("event")&&m.optInt("id")==cameraSubscription&&cameraReady&&cameraListener!=null) {
                            JSONObject event=m.getJSONObject("event");
                            final int session=cameraSubscription;
                            final String profile=profileId();
                            ui.post(()->{
                                java.util.function.BooleanSupplier current=()->gen==generation&&cameraReady()&&session==cameraSubscription
                                        &&profile.equals(profileId());
                                if (current.getAsBoolean()) cameraListener.command(event, current);
                            });
                            return;
                        }
                        if (type.equals("event")&&m.optInt("id")==ledsSubscription&&ledsReady&&leds!=null) {
                            JSONObject event=m.getJSONObject("event");
                            final int session=ledsSubscription;
                            final String profile=profileId();
                            ui.post(()->{
                                java.util.function.BooleanSupplier current=()->gen==generation&&ledsReady()&&session==ledsSubscription
                                        &&profile.equals(profileId());
                                if (current.getAsBoolean()) leds.command(event, current);
                            });
                            return;
                        }

                        if (type.equals("event")&&m.optInt("id")==subscription) {
                            if (!profileId().isEmpty()) {
                                profileEvent(m.getJSONObject("event"));
                                return;
                            }
                            JSONObject d=m.getJSONObject("event").getJSONObject("data"), v=d.optJSONObject("new_state");
                            String id=d.getString("entity_id");
                            if (v==null) states.remove(id);
                            else states.put(id, v);
                            Integer request=pending.remove(id);
                            if (request!=null) {
                                Long started=commandTimes.remove(request);
                                android.util.Log.i("DahoamCommand",
                                        "state request="+request+" elapsed_ms="+(started==null?-1:SystemClock.elapsedRealtime()-started));
                            }
                            ui.post(()->listener.stateChanged(id));
                        }
                    } catch (Exception e) {
                        if (!profileId().isEmpty()) profileFailure();
                        else message("HA-Daten konnten nicht gelesen werden");
                    }
                }
            }
            @Override public void onFailure(WebSocket ws, Throwable t, Response r) {
                connectionLost(gen, "Die Verbindung wurde unterbrochen.");
            }
            @Override public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(1000, "");
                connectionLost(gen, "Die Verbindung wurde geschlossen.");
            }
            @Override public void onClosed(WebSocket ws, int code, String reason) {
                connectionLost(gen, "Die Verbindung wurde geschlossen.");
            }
        });
    }

    private synchronized void result(JSONObject m) throws JSONException {
        int id=m.optInt("id");
        if (id==configRequest) {
            if (m.optBoolean("success")) {
                JSONObject result=m.getJSONObject("result");
                clockZone=ClockModel.validZone(result.optString("time_zone"));
                JSONObject units=result.optJSONObject("unit_system");
                temperatureUnit=units==null?"":units.optString("temperature");
                changed();
            }
            return;
        }
        if (id==profileRequest) {
            if (!m.optBoolean("success")) profileFailure();
            return;
        }
        ReadCallback read=reads.remove(id);
        if (read!=null) {
            Object result=m.optBoolean("success")?m.opt("result"):m.opt("error");
            String error=m.optBoolean("success")?"":"Daten konnten nicht geladen werden";
            ui.post(()->read.complete(result, error));
            return;
        }
        String called=calls.remove(id);
        if (called!=null) {
            Long started=commandTimes.get(id);
            android.util.Log.i("DahoamCommand",
                    "result request="+id+" elapsed_ms="+(started==null?-1
                    :SystemClock.elapsedRealtime()-started)+" success="+m.optBoolean("success"));
            if (!m.optBoolean("success")) {
                pending.remove(called, id);
                message("HA-Befehl abgelehnt");
            }
            changed();
            return;
        }
        String kind=syncRequests.remove(id);
        if (!m.optBoolean("success")) {
            if (kind!=null) {
                syncRequests.clear();
                String reason="Synchronisierung fehlgeschlagen. Bestehende Räume und Zuordnungen bleiben erhalten.";
                status("connected", reason);
                ui.post(()->listener.syncFailed(reason));
            } else if (id==servicesRequest) {
                services=new JSONObject();
                message("HA-Aktionen konnten nicht geladen werden");
            }
            return;
        }
        if (id==servicesRequest) {
            services=m.getJSONObject("result");
            changed();
            return;
        }
        if (kind==null) return;
        switch (kind) {
            case "floors":
                floors=m.getJSONArray("result");
                break;
            case "areas":
                areas=m.getJSONArray("result");
                break;
            case "entities":
                entities=m.getJSONArray("result");
                break;
            case "devices":
                devices=m.getJSONArray("result");
                break;
            case "states":
                JSONArray result=m.getJSONArray("result");
                states.clear();
                for (int i=0;i<result.length();i++) {
                JSONObject v=result.getJSONObject(i);
                states.put(v.getString("entity_id"), v);
                }
                syncStates=true;
                break;
        }
        if (floors!=null&&areas!=null&&entities!=null&&devices!=null&&syncStates) {
            JSONArray f=floors, a=areas, e=entities, d=devices;
            floors=null;
            areas=null;
            entities=null;
            devices=null;
            syncStates=false;
            syncedAt=System.currentTimeMillis();
            status("connected", "Räume und Geräte synchronisiert.");
            ui.post(()->listener.synced(f, a, e, d));
        }
        changed();
    }

    void sync() {
        sync(true);
    }

    private synchronized void sync(boolean manual) {
        ui.post(()->listener.syncStarted(manual));
        if (!ready) {
            ui.post(()->listener.syncFailed("Home Assistant ist nicht verbunden"));
            return;
        }
        if (mock) {
            try {
                JSONObject fixture=new Store(context).read("mock-ha-registry.json");
                JSONArray f=fixture.getJSONArray("floors"), a=fixture.getJSONArray("areas"), e=fixture.getJSONArray("entities"),
                        d=fixture.getJSONArray("devices");
                syncedAt=System.currentTimeMillis();
                ui.post(()->listener.synced(f, a, e, d));
            } catch (Exception e) {
                ui.post(()->listener.syncFailed("HA-Sync-Mockdatei fehlt oder ist ungültig"));
            }
            return;
        }
        if (!profileId().isEmpty()) {
            syncProfile();
            return;
        }
        try {
            floors=null;
            areas=null;
            entities=null;
            devices=null;
            syncStates=false;
            syncRequests.clear();
            for (String[] request:new String[][]{{"floors", "config/floor_registry/list"},{"areas", "config/area_registry/list"},
                    {"entities", "config/entity_registry/list"},{"devices", "config/device_registry/list"},{"states",
                    "get_states"}}) syncRequests.put(send(request[1]), request[0]);
        } catch (Exception e) {
            syncRequests.clear();
            ui.post(()->listener.syncFailed("HA-Synchronisierung konnte nicht gestartet werden"));
        }
    }

    private synchronized void syncProfile() {
        profileCurrent=false;
        companion=null;
        states.clear();
        syncRequests.clear();
        status("connecting", "Panel-Profil wird geladen …");
        try {
            if (subscription!=0) socket.send(new JSONObject().put("id", ++seq).put("type", "unsubscribe_events")
                    .put("subscription", subscription).toString());
            subscription=++seq;
            profileRequest=subscription;
            JSONObject inventory=knxInventory.get();
            if (!socket.send(new JSONObject().put("id", subscription).put("type", "dahoam/subscribe").put("profile_id", profileId())
                    .put("inventory", inventory).toString())) throw new IOException("Disconnected");
            final int request=profileRequest, gen=generation;
            ui.postDelayed(()->{
                synchronized (Ha.this) {
                    if (gen==generation&&request==profileRequest&&!profileCurrent) profileFailure();
                }
            }, 15000);
        } catch (Exception failed) {
            profileFailure();
        }
    }

    // A live socket is insufficient: the selected profile must supply a valid snapshot.
    // Recycle the session so auxiliary subscriptions and pending work are invalidated too.
    private synchronized void profileFailure() {
        connectionLost(generation, "Panel-Profil nicht verfügbar. Auswahl und Berechtigung in HA prüfen.");
    }

    /** Snapshot validated off-lock by the reader thread; consumed only by the same message. */
    private CompanionProfile preparedProfile;

    private CompanionProfile prepareSnapshot(JSONObject m) {
        JSONObject event=m.optJSONObject("event");
        if (!m.optString("type").equals("event")||event==null||!event.optString("kind").equals("snapshot")) return null;
        String expected=profileId();
        if (expected.isEmpty()) return null;
        try {
            return new CompanionProfile(event.getJSONObject("snapshot"), expected);
        } catch (JSONException invalid) {
            return null; // Rebuilt under the lock so the error path is unchanged.
        }
    }

    private void previewAnimation(JSONObject event) {
        final int gen=generation, stream=subscription;
        final String profile=profileId(), request=event.optString("request");
        if (!profileCurrent||request.isEmpty()||!profile.equals(event.optString("profile_id"))) return;
        ui.post(()->{
            synchronized (Ha.this) {
                if (gen!=generation||stream!=subscription||!profileCurrent||!profile.equals(profileId())) return;
            }
            boolean shown=listener.previewAnimation(event);
            synchronized (Ha.this) {
                if (gen!=generation||stream!=subscription) return;
                try {
                    readQuery(new JSONObject().put("type","dahoam/birthday/result").put("profile_id",profile)
                            .put("subscription",stream).put("request",request).put("shown",shown), (result,error)->{});
                } catch (JSONException invalid) {
                    Logs.ignored("Ha.previewAnimation",invalid);
                }
            }
        });
    }

    private synchronized void profileEvent(JSONObject event) throws JSONException {
        switch (event.getString("kind")) {
            case "invalidate":
                sync(false);
                return;
            case "snapshot":
                CompanionProfile ready=preparedProfile;
                preparedProfile=null;
                CompanionProfile next=ready!=null&&ready.data.optString("profile_id")
                        .equals(profileId())?ready:new CompanionProfile(event.getJSONObject("snapshot"), profileId());
                companion=next;
                states.clear();
                states.putAll(next.states);
                profileCurrent=true;
                retry=0;
                syncedAt=System.currentTimeMillis();
                status("connected", "Panel-Profil: "+next.data.optString("name")+" · "+next.entities.size()+" Entitäten");
                watchShopping(next);
                ui.post(()->listener.synced(next.data.optJSONArray("floors"), next.data.optJSONArray("areas"),
                        next.data.optJSONArray("entities"), next.data.optJSONArray("devices"), next));
                return;
            case "state":
                if (!profileCurrent||companion==null) return;
                String id=event.getString("entity_id");
                JSONObject value=event.optJSONObject("state");
                companion.state(id, value);
                if (value==null) states.remove(id);
                else states.put(id, value);
                Integer request=pending.remove(id);
                if (request!=null) commandTimes.remove(request);
                ui.post(()->listener.stateChanged(id));
                return;
            case "sip":
                // Socket reader thread, serialized with profile changes. Never queue offline writes.
                if (profileCurrent&&profileId().equals(event.optString("profile_id"))&&!event.optString("request").isEmpty()) {
                    JSONObject result=new SipStore(context).edit(event.optJSONObject("config"));
                    readQuery(new JSONObject().put("type","dahoam/sip/result").put("profile_id",profileId())
                            .put("subscription",subscription).put("request",event.getString("request"))
                            .put("result",result), (reply,error)->{});
                }
                return;
            case "birthday_preview":
            case "holiday_preview":
                previewAnimation(event);
                return;
            case "settings":
                // Only sent to sessions that synced settings, so older apps never receive it.
                ui.post(listener::settingsRequested);
                return;
            case "shopping":
                // Only sent after dahoam/shopping/watch, so older apps never receive it.
                JSONArray items=event.optJSONArray("items");
                if (profileCurrent&&items!=null) shoppingItems(items);
                return;
            default:
                throw new JSONException("Unknown companion event");
        }
    }

    /** Lock-free: called many times per render on the UI thread. */
    boolean busy(String entity) {
        return pending.containsKey(entity)||favoriteLoading.contains(entity);
    }

    void command(String entity, String action, JSONObject data, boolean test) {
        final int gen=generation;
        try {
            long queued=SystemClock.elapsedRealtime();
            JSONObject copy=new JSONObject(data.toString());
            worker.execute(()->{
                android.util.Log.i("DahoamCommand", "worker_wait_ms="+(SystemClock.elapsedRealtime()-queued));
                if (action.equals("navimower.mow")) validateMow(entity, copy, test, gen);
                else commandChecked(entity, action, copy, test, gen);
            });
        } catch (Exception e) {
            message("HA-Aktion konnte nicht vorbereitet werden");
        }
    }

    private void validateMow(String entity, JSONObject data, boolean test, int gen) {
        if (gen!=generation) return;
        JSONObject state=states.get(entity);
        if (!HaCommands.supported(entity, state, services, "navimower.mow", data)) {
            message("Mähauftrag ist derzeit nicht verfügbar");
            return;
        }
        String path=HaCommands.attrs(state).optString("map_api_path");
        if (!path.startsWith("/api/navimower/")) {
            message("Mähkarte kann nicht geprüft werden");
            return;
        }
        readJson(path, response->MowerGeometry.mowMapMatches(response, data), (result, error)->{
            if (!error.isEmpty()||!Boolean.TRUE.equals(result)) {
                message("Mähkarte hat sich geändert oder ist nicht verfügbar. Zonen erneut auswählen.");
                return;
            }
            worker.execute(()->commandChecked(entity, "navimower.mow", data, test, gen));
        });
    }

    private final Set<String> favoriteLoading=ConcurrentHashMap.newKeySet();
    private final Map<String, Set<String>> approvedFavorites=new HashMap<>();
    void favorites(String entity, ReadCallback callback) {
        final int gen=generation;
        JSONObject route;
        try {
            route=currentConfig.get().haEntities().optJSONObject(entity);
        } catch (Exception invalid) {
            ui.post(()->callback.complete(null, "Gerät nicht verfügbar"));
            return;
        }
        if (route==null||route.optBoolean("disabled")||route.optBoolean("removed")||!ready||!route.optString("platform").equals("sonos")
                ||!EntitySync.source(route).equals("ha")
                ||!HaCommands.supported(entity, states.get(entity), services, "browse_favorites", new JSONObject())) {
            ui.post(()->callback.complete(null, "Sonos-Favoriten sind nicht verfügbar"));
            return;
        }
        synchronized (this) {
            if (favoriteLoading.contains(entity)||busy(entity)) {
                ui.post(()->callback.complete(null, "Gerät ist beschäftigt"));
                return;
            }
            favoriteLoading.add(entity);
        }
        Map<String, JSONObject> favorites=new LinkedHashMap<>();
        int[] remaining={SonosFavorites.FOLDERS.size()};
        boolean[] failed={false};
        for (String folder:SonosFavorites.FOLDERS) try {
            readQuery(SonosFavorites.query(entity, folder), (result, error)->{
                if (gen!=generation) {
                    callback.complete(null, "Verbindung wurde geändert");
                    return;
                }
                try {
                    if (!error.isEmpty()) failed[0]=true;
                    else for (Map.Entry<String, JSONObject> item:SonosFavorites.items(result)
                            .entrySet()) favorites.putIfAbsent(item.getKey(), item.getValue()
                            .put("category",
                            folder.equals(SonosFavorites.FOLDERS.get(0))?"Alben":folder.equals(SonosFavorites.FOLDERS.get(1))?"Playlists":"Radio"));
                } catch (Exception invalid) {
                    failed[0]=true;
                }
                if (--remaining[0]!=0) return;
                synchronized (Ha.this) {
                    favoriteLoading.remove(entity);
                    if (!failed[0]) approvedFavorites.put(entity, new HashSet<>(favorites.keySet()));
                }
                JSONArray entries=new JSONArray();
                for (JSONObject item:favorites.values()) entries.put(item);
                callback.complete(entries, failed[0]?"Sonos-Favoriten konnten nicht geladen werden":"");
            });
        } catch (Exception invalid) {
            synchronized (this) {
                favoriteLoading.remove(entity);
            }
            ui.post(()->callback.complete(null, "Favoriten-Abfrage fehlgeschlagen"));
            return;
        }
    }

    private synchronized void commandChecked(String entity, String action, JSONObject data, boolean test, int gen) {
        if (gen!=generation) return;
        try {
            JSONObject route=currentConfig.get().haEntities().optJSONObject(entity);
            if (!canControl(entity)||route==null||route.optBoolean("disabled")||route.optBoolean("removed")||!EntitySync.source(route)
                    .equals("ha")) {
                message("HA-Steuerung ist für dieses Gerät nicht ausgewählt");
                return;
            }
            if (action.equals("play_media")
                    &&(!route.optString("platform").equals("sonos")
                    ||!(approvedFavorites.containsKey(entity)&&approvedFavorites.get(entity).remove(data.optString("media_content_id"))))) {
                message("Nur bestätigte Sonos-Favoriten können gestartet werden");
                return;
            }
            if (!ready||busy(entity)&&!action.equals("stop_cover")
                    ||!HaCommands.supported(entity, states.get(entity), services, action, data)) {
                message("HA-Aktion ist derzeit nicht verfügbar");
                return;
            }
            if (action.equals("play_media")) approvedFavorites.remove(entity);
            int request=++seq;
            JSONObject payload=HaCommands.request(request, entity, action, data, route);
            if (mock||test) {
                new Store(context)
                        .write("mock-ha-actions.json", new JSONObject().put("request", payload).put("physical_transmission", false));
                if (mock) simulate(entity, action, data);
                changed();
                return;
            }
            commandTimes.put(request, SystemClock.elapsedRealtime());
            pending.put(entity, request);
            calls.put(request, entity);
            android.util.Log.i("DahoamCommand", "send request="+request);
            if (socket==null||!socket.send(payload.toString())) {
                pending.remove(entity, request);
                calls.remove(request);
                message("HA-Befehl konnte nicht gesendet werden");
                return;
            }
            changed();
            ui.postDelayed(()->{
                commandTimes.remove(request);
                calls.remove(request);
                if (pending.remove(entity, request)) {
                    message("HA-Status noch nicht bestätigt · kein automatischer Wiederholungsversuch");
                    changed();
                }
            }, 10000);
        } catch (Exception e) {
            message("HA-Befehl konnte nicht verarbeitet werden");
        }
    }

    private void simulate(String entity, String action, JSONObject data) throws JSONException {
        JSONObject state=new JSONObject(states.get(entity).toString()), a=HaCommands.attrs(state);
        state.put("attributes", a);
        switch (action) {
            case "turn_on":
                state.put("state", "on");
                break;
            case "turn_off":
                state.put("state", "off");
                break;
            case "open_cover":
                state.put("state", "open");
                a.put("current_position", 100);
                break;
            case "close_cover":
                state.put("state", "closed");
                a.put("current_position", 0);
                break;
            case "set_cover_position":
                a.put("current_position", data.getInt("position"));
                break;
            case "set_cover_tilt_position":
                a.put("current_tilt_position", data.getInt("tilt_position"));
                break;
            case "set_hvac_mode":
                state.put("state", data.getString("hvac_mode"));
                break;
            case "set_preset_mode":
                a.put("preset_mode", data.getString("preset_mode"));
                break;
            case "set_temperature":
                a.put("temperature", data.getDouble("temperature"));
                break;
            case "select_option":
                state.put("state", data.getString("option"));
                break;
            case "set_value":
                state.put("state", String.valueOf(data.getDouble("value")));
                break;
            case "volume_set":
                a.put("volume_level", data.getDouble("volume_level"));
                break;
            case "set_percentage":
                a.put("percentage", data.getDouble("percentage"));
                break;
            case "play_media":
                state.put("state", "playing");
                a.put("media_content_id", data.getString("media_content_id"));
                break;
            case "media_play":
                state.put("state", "playing");
                break;
            case "media_pause":
                state.put("state", "paused");
                break;
        }
        if (data.has("brightness_pct")) a.put("brightness", Math.round(data.getDouble("brightness_pct")*255/100));
        if (data.has("color_temp_kelvin")) a.put("color_temp_kelvin", data.getInt("color_temp_kelvin"));
        if (data.has("rgb_color")) a.put("rgb_color", data.getJSONArray("rgb_color"));
        states.put(entity, state);
    }

    private interface Decoder {
        Object decode(byte[] bytes) throws Exception;
    }

    void readBytes(String path, ReadCallback callback) {
        readHttp(path, null, null, callback);
    }

    void readJson(String path, ReadCallback callback) {
        readJson(path, null, callback);
    }

    void readJson(String path, java.util.function.Function<Object, Object> transform, ReadCallback callback) {
        readHttp(path, null, bytes->{
            Object value=new JSONTokener(new String(bytes, StandardCharsets.UTF_8)).nextValue();
            return transform==null?value:transform.apply(value);
        }, callback);
    }

    void readImage(String path, int width, int height, ReadCallback callback) {
        readHttp(path, null, bytes->{
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth<=0||bounds.outHeight<=0||bounds.outWidth>16000
                    ||bounds.outHeight>16000) throw new IOException("Invalid image");
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inSampleSize=1;
            while (bounds.outWidth/options.inSampleSize>Math.max(128, width)*1.5
                    ||bounds.outHeight/options.inSampleSize>Math.max(128, height)*1.5) options.inSampleSize*=2;
            android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (image==null) throw new IOException("Decode failed");
            return image;
        }, callback);
    }

    String localPath(String value) {
        try {
            URI base=new URI(server), uri=base.resolve(value);
            int basePort=base.getPort()<0?(base.getScheme().equals("https")?443:80):base.getPort(), port=uri.getPort()<0
                    ?(uri.getScheme().equals("https")?443:80):uri.getPort();
            if (!base.getScheme().equals(uri.getScheme())||!base.getHost().equalsIgnoreCase(uri.getHost())||basePort!=port
                    ||uri.getRawUserInfo()!=null||uri.getFragment()!=null) return "";
            return uri.getRawPath()+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
        } catch (Exception e) {
            return "";
        }
    }

    private void readHttp(String path, String body, Decoder decoder, ReadCallback callback) {
        if (mock) {
            try {
                JSONObject fixture=new Store(context).read("mock-ha-reads.json");
                Object sample=fixture.opt(path.startsWith("/api/calendars/")?"calendar":path.startsWith("/api/history/period/")?"history":"missing");
                if (sample!=null) {
                    readWorker.execute(()->{
                        try {
                            Object result=decoder==null?sample
                                    :decoder.decode((sample instanceof String?(String) sample:sample.toString())
                                    .getBytes(StandardCharsets.UTF_8));
                            ui.post(()->callback.complete(result, ""));
                        } catch (Exception e) {
                            ui.post(()->callback.complete(null, "Simulationsdaten nicht verfügbar"));
                        }
                    });
                    return;
                }
            } catch (Exception ignored) {
                Logs.ignored("Ha.readHttp", ignored);
            }
        }
        if (!ready||mock) {
            ui.post(()->callback.complete(null, mock?"In dieser Simulation nicht verfügbar":"Home Assistant nicht verbunden"));
            return;
        }
        if (path==null||path.contains("..")||path.startsWith("//")||!(body==null&&AmbientForecast.STATE_PATH.equals(path)
                ||path.startsWith("/api/history/period/")||path.startsWith("/api/calendars/")||path.startsWith("/api/camera_proxy/")||path.startsWith("/api/image_proxy/")||path.startsWith("/api/image/serve/")||path.startsWith("/api/media_player_proxy/")||path.startsWith("/api/navimower/")||path.startsWith("/local/"))) {
            ui.post(()->callback.complete(null, "Datenquelle nicht freigegeben"));
            return;
        }
        final int gen=generation;
        final String token=accessToken;
        readWorker.execute(()->{
            Object result=null;
            String error="";
            try {
                byte[] bytes;
                try {
                    bytes=fetch(path, token, body);
                } catch (HttpStatus rejected) {
                    // An expired/revoked access token: refresh once, retry only idempotent reads.
                    if (rejected.code!=401||body!=null) throw rejected;
                    String fresh=refreshAccess(gen, token);
                    if (fresh==null) throw rejected;
                    bytes=fetch(path, fresh, body);
                }
                result=decoder==null?bytes:decoder.decode(bytes);
            } catch (Exception e) {
                error="Daten konnten nicht geladen werden";
            }
            final Object value=result;
            final String failure=error;
            ui.post(()->{
                if (gen==generation) callback.complete(value, failure);
            });
        });
    }

    private static final class HttpStatus extends IOException {
        final int code;
        HttpStatus(int code) {
            super("HTTP "+code);
            this.code=code;
        }
    }

    private byte[] fetch(String path, String token, String body) throws IOException {
        Request.Builder request=new Request.Builder().url(server+path).header("Authorization", "Bearer "+token);
        if (body!=null) request.post(RequestBody.create(MediaType.parse("application/json"), body));
        try (Response response=http.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(request.build())
                .execute()) {
            if (!response.isSuccessful()||response.body()==null) throw new HttpStatus(response.code());
            try (java.io.InputStream in=response.body()
                    .byteStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
                byte[] buffer=new byte[16384];
                int count;
                while ((count=in.read(buffer))!=-1) {
                    if (out.size()+count>8*1024*1024) throw new IOException("Daten zu groß");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            }
        }
    }

    void readQuery(JSONObject payload, java.util.function.Function<Object, Object> transform, ReadCallback callback) {
        int gen=generation;
        readQuery(payload, (value, error)->{
            if (!error.isEmpty()||transform==null) {
                callback.complete(value, error);
                return;
            }
            readWorker.execute(()->{
                Object result=null;
                String failure="";
                try {
                    result=transform.apply(value);
                } catch (Exception e) {
                    failure="Daten konnten nicht ausgewertet werden";
                }
                final Object output=result;
                final String message=failure;
                ui.post(()->{
                    if (gen==generation) callback.complete(output, message);
                });
            });
        });
    }

    synchronized void readQuery(JSONObject payload, ReadCallback callback) {
        String type=payload.optString("type");
        if (mock) {
            try {
                Object sample=new Store(context).read("mock-ha-reads.json").opt(type);
                if (type.equals("media_player/browse_media")&&sample instanceof JSONObject) sample=((JSONObject) sample)
                        .opt(payload.optString("media_content_id"));
                if (sample!=null) {
                    final Object fixtureSample=sample;
                    ui.post(()->callback.complete(fixtureSample, ""));
                    return;
                }
            } catch (Exception ignored) {
                Logs.ignored("Ha.readQuery", ignored);
            }
        }
        if (!ready||mock
                ||!(Arrays.asList("dahoam/cards/action", "dahoam/bell/poll", "dahoam/bell/chunk", "dahoam/profiles", "dahoam/settings/sync",
                "dahoam/birthday/result", "dahoam/sip/result", "dahoam/calendar/events", "dahoam/calendar/create", "dahoam/shopping/items", "dahoam/shopping/add",
                "dahoam/shopping/check", "dahoam/shopping/clear", "dahoam/shopping/watch",
                "recorder/statistics_during_period", "energy/get_prefs", "camera/stream", "media_source/resolve_media").contains(type)
                ||weatherQuery(payload)||SonosFavorites.query(payload))) {
            ui.post(()->callback.complete(null, "Datenquelle nicht verfügbar"));
            return;
        }
        try {
            int id=++seq;
            JSONObject query=new JSONObject(payload.toString()).put("id", id);
            reads.put(id, callback);
            if (socket==null||!socket.send(query.toString())) {
                reads.remove(id);
                throw new IOException("Disconnected");
            }
            ui.postDelayed(()->{
                ReadCallback pending=reads.remove(id);
                if (pending!=null) pending.complete(null, "Zeitüberschreitung beim Laden");
            }, 15000);
        } catch (Exception e) {
            ui.post(()->callback.complete(null, "Datenanfrage fehlgeschlagen"));
        }
    }

    private boolean weatherQuery(JSONObject query) {
        JSONObject target=query.optJSONObject("target"), data=query.optJSONObject("service_data");
        return query.optString("type").equals("call_service")&&query.optString("domain").equals("weather")&&query.optString("service")
                .equals("get_forecasts")&&query.optBoolean("return_response")&&target!=null&&HaCommands.keys(target, "entity_id")
                &&target.optString("entity_id").matches("weather\\.[a-z0-9_]+")&&data!=null&&HaCommands.keys(data, "type")
                &&data.optString("type").equals("daily")
                &&HaCommands.keys(query, "type", "domain", "service", "target", "service_data", "return_response");
    }

    synchronized void disconnect() {
        ui.post(listener::syncReset);
        active=false;
        if (reconnect!=null) {
            ui.removeCallbacks(reconnect);
            reconnect=null;
        }
        generation++;
        if (accessRefresh!=null) {
            ui.removeCallbacks(accessRefresh);
            accessRefresh=null;
        }
        cameraDisconnected();
        ledsReady=false;
        ledsSubscription=0;
        ledReports.clear();
        if (leds!=null) ui.post(leds::disconnected);
        audioReady=false;
        audioSubscription=0;
        audioReports.clear();
        if (audio!=null) ui.post(audio::disconnected);
        temperatureUnit="";
        clockZone=null;
        configRequest=0;
        companion=null;
        profileCurrent=false;
        profileRequest=0;
        subscription=0;
        favoriteLoading.clear();
        approvedFavorites.clear();
        accessToken="";
        for (ReadCallback callback:reads.values()) ui.post(()->callback.complete(null, "Verbindung getrennt"));
        reads.clear();
        ready=false;
        status="idle";
        detail="Nicht mit Home Assistant verbunden.";
        states.clear();
        services=new JSONObject();
        pending.clear();
        calls.clear();
        commandTimes.clear();
        syncStates=false;
        servicesRequest=0;
        syncRequests.clear();
        floors=null;
        areas=null;
        entities=null;
        devices=null;
        if (socket!=null) {
            socket.cancel();
            socket=null;
        }
    }

    synchronized void logout() {
        AudioReceiverService.disable(context);
        final String session=refreshToken;
        refreshToken=null;
        disconnect();
        mock=false;
        status("signedout", "Die lokale Sitzung wird entfernt.");
        worker.execute(()->{
            try {
                String refresh=session==null?tokens.load():session;
                if (refresh!=null) try (Response r=http.newCall(new Request.Builder().url(server+"/auth/revoke")
                        .post(new FormBody.Builder().add("token", refresh).build()).build()).execute()) {
                    if (!r.isSuccessful()) throw new IOException("Revoke failed");
                }
            } catch (Exception e) {
                message("Lokal abgemeldet; Serversitzung bei Bedarf im HA-Profil entfernen");
            } finally {
                tokens.clear();
                status("signedout", "Keine Home-Assistant-Sitzung auf diesem Tablet gespeichert.");
            }
        });
    }

    synchronized void shutdown() {
        closed=true;
        refreshToken=null;
        disconnect();
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        readWorker.shutdownNow();
        http.dispatcher().executorService().shutdown();
    }
}
