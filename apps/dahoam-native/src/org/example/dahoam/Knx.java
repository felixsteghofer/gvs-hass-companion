package org.example.dahoam;

import android.os.*;
import android.util.Base64;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** One serial owner; cached metadata never masquerades as live KNX state. */
final class Knx {
    interface Listener {
        void changed();
        /** A KNX change; objects() reports which values changed, null when it may affect anything (connection, acks). */
        default void knxChanged() {
            changed();
        }
        void message(String text);
        default void feedback(String uid, int frame, String value, boolean initialSync) {}

        default void resetFeedback() {}
    }

    private final KnxProximity proximity=new KnxProximity();
    final ClockModel clock=new ClockModel();
    private volatile java.util.function.BooleanSupplier automaticClock=()->true;
    void clockPolicy(java.util.function.BooleanSupplier policy) {
        automaticClock=policy;
    }

    final JSONObject objects=new JSONObject();
    final Map<String, Map<String, String>> states=new ConcurrentHashMap<>();
    final Map<String, Long> seen=new ConcurrentHashMap<>();
    private final Map<Integer, Pending> pending=new ConcurrentHashMap<>();
    private final Listener listener;
    private final Store store;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Protocol protocol=new Protocol();
    private SerialTransport serial;
    private ScheduledExecutorService timer;
    private volatile boolean connected, complete;
    private boolean feedbackReady;
    private volatile JSONObject channelNames=new JSONObject();
    private volatile java.util.function.Supplier<Map<String, Set<String>>> blocked=Collections::emptyMap;
    /** Keys excluded by approvals with exceptions; never read or sent for that object. */
    void blocked(java.util.function.Supplier<Map<String, Set<String>>> supplier) {
        blocked=supplier;
    }

    boolean excluded(String uid, String key) {
        Set<String> keys=blocked.get().get(uid);
        return keys!=null&&keys.contains(key);
    }

    void channels(JSONObject channels) {
        channelNames=channels==null?new JSONObject():channels;
    }

    private volatile long lastRx;
    private volatile int generation;
    private boolean fullRequested;
    private volatile boolean connecting, supervised;
    private java.util.function.BooleanSupplier ownership=()->false;
    volatile boolean interactionTest=true;
    boolean mock;
    private boolean mockOnline;
    private int mockCommands;
    private static final class Pending {
        final String uid;
        final long time;
        Pending(String u) {
            uid=u;
            time=SystemClock.elapsedRealtime();
        }
    }

    private final RelativeDimming relative;
    private final ExecutorService commandQueue=Executors.newSingleThreadExecutor();
    void close() {
        disconnect();
        commandQueue.shutdownNow();
    }

    Knx(Store s, Listener l) {
        store=s;
        listener=l;
        relative=new RelativeDimming((uid, value)->{
            if (mock) {
                simulate(uid, "c02", value);
                return;
            }
            if (!value.equals("1")&&!live()) throw new IllegalStateException("Offline");
            request("uid="+uid+",ofun="+metadata(uid).optString("ofun")+",c02="+value, uid);
        }, (ms, action)->ui.postDelayed(()->{
            synchronized (Knx.this) {
                action.run();
            }
        }, ms));
        try {
            JSONObject d=s.read("knx-objects.json");
            Iterator<String> it=d.keys();
            while (it.hasNext()) {
                String k=it.next();
                objects.put(k, d.get(k));
            }
        } catch (Exception ignored) {
            Logs.ignored("Knx.Knx", ignored);
        }
    }

    synchronized void relativeStep(String uid, boolean brighter) {
        if (excluded(uid, "c02")) {
            message("Dimmen ist für dieses Gerät von der Zuordnung ausgenommen");
            return;
        }
        if (!Capabilities.relativeBrightness(metadata(uid).optString("ofun"))||!live()||busy(uid)||relative.busy(uid)) {
            message("Relatives Dimmen ist derzeit nicht verfügbar");
            return;
        }
        if (interactionTest) return;
        if (!relative.pulse(uid, brighter)) message("Dimm-Schritt konnte nicht gesendet werden");
    }

    synchronized void stopRelative() {
        relative.cancel();
    }

    synchronized JSONObject metadata(String uid) {
        JSONObject x=objects.optJSONObject(uid);
        return x==null?new JSONObject():x;
    }

    synchronized List<String> ids() {
        List<String> a=new ArrayList<>();
        objects.keys().forEachRemaining(a::add);
        a.sort((x, y)->title(x).compareToIgnoreCase(title(y)));
        return a;
    }

    String title(String uid) {
        JSONObject o=metadata(uid);
        JSONObject c=channelNames.optJSONObject(uid);
        String t=c==null?o.optString("title").trim():c.optString("name", o.optString("title")).trim();
        return t.isEmpty()?"KNX-Gerät "+uid:t;
    }

    boolean live() {
        if (supervised&&!ownership.getAsBoolean()) return false;
        if (mock) return mockOnline;
        return connected&&complete&&SystemClock.elapsedRealtime()-lastRx<10000;
    }

    boolean busy(String uid) {
        for (Pending p:pending.values()) if (p.uid.equals(uid)) return true;
        return false;
    }

    String state(String uid, String key) {
        if (excluded(uid, key)) return null;
        Map<String, String> s=states.get(uid);
        return live()&&seen.containsKey(uid)&&s!=null?s.get(key):null;
    }

    String decoded(String uid, String key) {
        String value=state(uid, key);
        if (value==null) return null;
        try {
            return new String(Base64.decode(value, Base64.DEFAULT), StandardCharsets.UTF_8).replace('\n', ' ').trim();
        } catch (Exception e) {
            return null;
        }
    }

    private final Set<String> changedObjects=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private volatile boolean changedAll;

    void changed() {
        changedAll=true;
        ui.post(listener::knxChanged);
    }

    private void changed(Set<String> uids) {
        changedObjects.addAll(uids);
        ui.post(listener::knxChanged);
    }

    /** Objects whose values changed since the last call, or null if a general change (status, ack) happened. */
    Set<String> takeChanges() {
        boolean all=changedAll;
        changedAll=false;
        Set<String> result=new HashSet<>(changedObjects);
        changedObjects.removeAll(result);
        return all?null:result;
    }

    void message(String s) {
        ui.post(()->listener.message(s));
    }

    void ownership(java.util.function.BooleanSupplier gate) {
        ownership=gate;
    }

    boolean running() {
        return connected||connecting;
    }

    synchronized void connectOwned() {
        connect(true);
    }

    synchronized void connect() {
        connect(false);
    }

    private synchronized void connect(boolean owned) {
        if (mock) {
            mockOnline=true;
            changed();
            return;
        }
        disconnect();
        if (HardwarePolicy.disabled(store.context.getFilesDir())) {
            message("Automatische Hardware-Übernahme ist ausgeschaltet");
            return;
        }
        supervised=owned;
        long lease;
        try {
            if (owned) {
                if (!ownership.getAsBoolean()) throw new IllegalStateException("No hardware owner");
                lease=Long.MAX_VALUE;
            } else {
                lease=store.read("exclusive-lease.json").getLong("expires_elapsed");
                long remaining=lease-SystemClock.elapsedRealtime();
                if (remaining<1000||remaining>315000) throw new IllegalStateException("No bounded lease");
            }
        } catch (Exception e) {
            message("KNX-Test über den lokalen Runner starten");
            return;
        }
        final long deadline=lease;
        final int gen=++generation;
        connecting=true;
        new Thread(()->{
            try {
                SerialTransport t=new SerialTransport();
                synchronized (Knx.this) {
                    if (gen!=generation||owned&&!ownership.getAsBoolean()) return;
                    serial=t;
                    t.open();
                    connected=true;
                    lastRx=SystemClock.elapsedRealtime();
                    timer=Executors.newSingleThreadScheduledExecutor();
                    timer.scheduleAtFixedRate(()->tick(gen), 3, 3, TimeUnit.SECONDS);
                    if (!owned) timer.schedule(()->{
                        if (gen==generation) {
                            message("Exklusive Testsitzung beendet");
                            disconnect();
                        }
                    }, Math.max(1, deadline-SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
                }
                new Thread(()->read(t, gen), "dahoam-knx-read").start();
                request("uid=0.1,ofun=0,c02=0", null);
                changed();
            } catch (Exception e) {
                if (gen==generation) {
                    message("KNX-Verbindung fehlgeschlagen: "+e.getClass().getSimpleName());
                    disconnect();
                }
            } finally {
                if (gen==generation) connecting=false;
            }
        }, "dahoam-knx-connect").start();
    }

    synchronized void disconnect() {
        proximity.reset();
        clock.reset();
        relative.cancel();
        feedbackReady=false;
        listener.resetFeedback();
        mockOnline=false;
        generation++;
        connecting=false;
        connected=false;
        complete=false;
        fullRequested=false;
        states.clear();
        seen.clear();
        pending.clear();
        if (timer!=null) {
            timer.shutdownNow();
            timer=null;
        }
        if (serial!=null) {
            try {
                serial.close();
            } catch (Exception ignored) {
                Logs.ignored("Knx.disconnect", ignored);
            }
            serial=null;
        }
        changed();
    }

    private void read(SerialTransport t, int gen) {
        byte[] bytes=new byte[8192];
        Protocol.Decoder decoder=new Protocol.Decoder();
        try {
            while (gen==generation&&connected) {
                int n=t.read(bytes);
                if (n>0) decoder.feed(new String(bytes, 0, n, StandardCharsets.UTF_8), raw->{
                    synchronized (Knx.this) {
                        if (gen==generation) receive(raw);
                    }
                });
            }
        } catch (Exception e) {
            if (gen==generation) {
                message("KNX-Verbindung unterbrochen");
                disconnect();
            }
        }
    }

    private synchronized void send(int id, String cmd, String params) throws Exception {
        if (supervised&&!ownership.getAsBoolean()||!connected||serial==null) throw new IllegalStateException("Offline");
        serial.write(Protocol.frame(id, cmd, params));
    }

    private synchronized void request(String params, String target) throws Exception {
        int id=protocol.next();
        if (pending.containsKey(id)) throw new IllegalStateException("Command sequence still pending");
        if (target!=null) pending.put(id, new Pending(target));
        try {
            send(id, "octrl", params);
        } catch (Exception e) {
            pending.remove(id);
            throw e;
        }
    }

    private synchronized void receive(String raw) {
        try {
            Protocol.Frame f=Protocol.parse(raw);
            boolean update=false;
            Set<String> valueUids=new HashSet<>();
            lastRx=SystemClock.elapsedRealtime();
            if (Arrays.asList("init", "gset", "oset", "pset", "octrl").contains(f.command)) send(f.id, "ack", "result=0");
            if (f.command.equals("init")) {
                update=true;
                String c=f.values.get("config");
                if ("0".equals(c)) {
                    clock.reset();
                    proximity.reset();
                }
                if ("0".equals(c)||"1".equals(c)) {
                    clock.clear();
                    feedbackReady=false;
                    listener.resetFeedback();
                }
                if ("2".equals(c)) feedbackReady=true;
                if ("0".equals(c)&&!fullRequested) {
                    fullRequested=true;
                    complete=false;
                    states.clear();
                    seen.clear();
                    Iterator<String> oldKeys=objects.keys();
                    while (oldKeys.hasNext()) {
                        oldKeys.next();
                        oldKeys.remove();
                    }
                    request("uid=0.1,ofun=0,c02=1", null);
                }
                if ("1".equals(c)) {
                    complete=true;
                    store.write("knx-objects.json", objects);
                }
            }
            if (f.command.equals("gset")) update=clock.configure(f.values)||update;
            if (f.command.equals("oset")) {
                update=true;
                String uid=f.values.get("uid");
                if (uid!=null&&uid.matches("[0-9]+\\.[0-9]+")) {
                    JSONObject o=objects.optJSONObject(uid);
                    if (o==null) {
                        o=new JSONObject();
                        objects.put(uid, o);
                    }
                    for (Map.Entry<String, String> e:f.values.entrySet()) o.put(e.getKey(), e.getValue());
                    String title=o.optString("otitle");
                    if (!title.isEmpty()) try {
                        o.put("title", new String(Base64.decode(title, Base64.DEFAULT), StandardCharsets.UTF_8));
                    } catch (Exception ignored) {
                        Logs.ignored("Knx.receive", ignored);
                    }
                }
            }
            if (f.command.equals("octrl")) {
                clock.receive(f.values, lastRx);
                if (proximity.receive(f)) valueUids.add(KnxProximity.UID);
                String uid=f.values.get("uid");
                if (uid!=null&&!uid.equals("0.1")&&objects.has(uid)) {
                    valueUids.add(uid);
                    Map<String, String> values=states.get(uid);
                    if (values==null) {
                        values=new ConcurrentHashMap<>();
                        states.put(uid, values);
                    }
                    values.putAll(f.values);
                    seen.put(uid, lastRx);
                    String value=f.values.get("a01");
                    if (value!=null) listener.feedback(uid, f.id, value, !feedbackReady);
                }
            }
            if (f.command.equals("ack")) {
                Pending p=pending.remove(f.id);
                if (p!=null) update=true;
                if (p!=null&&!"0".equals(f.values.get("result"))) message("KNX hat den Befehl abgelehnt");
            }
            if (update) changed();
            else if (!valueUids.isEmpty()) changed(valueUids);
        } catch (Exception e) {
            message("Ungültige KNX-Antwort verworfen");
        }
    }

    private void tick(int gen) {
        if (gen!=generation||!connected) return;
        if (supervised&&!ownership.getAsBoolean()) {
            disconnect();
            return;
        }
        try {
            for (Map.Entry<Integer, Pending> e:pending.entrySet()) if (SystemClock.elapsedRealtime()-e.getValue().time>5000) {
                pending.remove(e.getKey());
                changed();
                message("Keine KNX-Bestätigung; Befehl wird nicht wiederholt");
            }
            if (SystemClock.elapsedRealtime()-lastRx>10000) {
                message("KNX antwortet nicht; Verbindung beendet");
                disconnect();
                return;
            }
            String time=clock.syncPayload(System.currentTimeMillis(), live(), automaticClock.getAsBoolean());
            request("uid=0.1,ofun=0,c01="+time, null);
        } catch (Exception e) {
            message("KNX-Senden fehlgeschlagen");
            disconnect();
        }
    }

    synchronized void loadMock() {
        disconnect();
        mock=true;
        try {
            JSONObject fixture=store.read("mock-knx.json");
            JSONObject os=fixture.getJSONObject("objects"), ss=fixture.getJSONObject("states");
            JSONObject globals=fixture.optJSONObject("clock_config");
            if (globals!=null) {
                Map<String, String> values=new HashMap<>();
                for (String key:new String[]{"utc", "summer", "ustarttime", "uendtime"}) if (globals.has(key)) values.put(key,
                        globals.optString(key));
                clock.configure(values);
            }
            String sample=fixture.optString("clock_time");
            if (!sample.isEmpty()) {
                Map<String, String> values=new HashMap<>();
                values.put("uid", "0.1");
                values.put("ofun", "0");
                values.put("a01", sample);
                clock.receive(values, SystemClock.elapsedRealtime());
            }
            Iterator<String> old=objects.keys();
            while (old.hasNext()) {
                old.next();
                old.remove();
            }
            Iterator<String> keys=os.keys();
            while (keys.hasNext()) {
                String k=keys.next();
                objects.put(k, os.get(k));
            }
            keys=ss.keys();
            while (keys.hasNext()) {
                String k=keys.next();
                JSONObject values=ss.getJSONObject(k);
                Map<String, String> m=new ConcurrentHashMap<>();
                Iterator<String> names=values.keys();
                while (names.hasNext()) {
                    String name=names.next();
                    m.put(name, values.getString(name));
                }
                states.put(k, m);
                seen.put(k, SystemClock.elapsedRealtime());
            }
            mockOnline=true;
        } catch (Exception e) {
            mockOnline=false;
            message("Mockdatei fehlt oder ist ungültig");
        }
        changed();
    }

    boolean occupied() {
        return proximity.occupied(live());
    }

    synchronized void mockPresence(boolean occupied) {
        if (!mock||!mockOnline) return;
        Protocol.Frame frame=new Protocol.Frame(1, "octrl", "uid=0.1,ofun=0,a08="+(occupied?"1":"0"));
        if (proximity.receive(frame)) changed(Collections.singleton(KnxProximity.UID));
    }

    synchronized void mockFeedback(String uid, int frame, String value, boolean initialSync) {
        if (!mock||!mockOnline||!objects.has(uid)||!(value.equals("0")||value.equals("1"))) return;
        listener.feedback(uid, frame, value, initialSync);
    }

    void mockOffline(boolean offline) {
        if (mock) {
            if (offline) proximity.reset();
            mockOnline=!offline;
            changed();
        }
    }

    private synchronized void simulate(String uid, String key, String value) {
        if (!mockOnline) {
            message("Simulation offline");
            return;
        }
        int protection=0;
        try {
            protection=Integer.parseInt(state(uid, "a08"));
        } catch (Exception ignored) {
            Logs.ignored("Knx.simulate", ignored);
        }
        if (!Capabilities.allowed(metadata(uid), key, value, protection)) {
            message("Simulierter Befehl durch Bereich/Schutzprüfung abgelehnt");
            return;
        }
        Map<String, String> s=states.get(uid);
        if (s==null) {
            s=new ConcurrentHashMap<>();
            states.put(uid, s);
        }
        String f=metadata(uid).optString("ofun");
        String feedback=KnxTypes.music(f)?(key.equals("c02")?"a02":key.equals("c05")?"a05":key.equals("c06")?"a04":key.equals("c07")?"a03":null):KnxTypes.valueSender(f)?null:key.equals("c01")?"a01":key.equals("c03")?"a02":key.equals("c04")?(f.equals("9")
                ||f.equals("19")?"a04":"a03"):key.equals("c05")?"a05":null;
        if (feedback!=null) s.put(feedback, value);
        seen.put(uid, SystemClock.elapsedRealtime());
        try {
            store.write("mock-actions.json", new JSONObject().put("count", ++mockCommands).put("uid", uid).put("key", key)
                    .put("value", value).put("physical_transmission", false));
        } catch (Exception ignored) {
            Logs.ignored("Knx.simulate", ignored);
        }
        changed();
    }

    private int protectionFor(String uid) {
        if (!metadata(uid).optString("ofun").equals("19")) return 0;
        try {
            return Integer.parseInt(state(uid, "a08"));
        } catch (Exception ignored) {
            return 31;
        }
    }

    void command(String uid, String key, String value) {
        if (excluded(uid, key)) {
            message("Diese Funktion ist für dieses Gerät von der Zuordnung ausgenommen");
            return;
        }
        if (Capabilities.relativeBrightness(metadata(uid).optString("ofun"))&&key.equals("c02")) {
            if (value.equals("0")||value.equals("2")) relativeStep(uid, value.equals("0"));
            else if (value.equals("1")) stopRelative();
            return;
        }
        if (mock) {
            simulate(uid, key, value);
            return;
        }
        if (!live()||busy(uid)&&!Capabilities.stop(metadata(uid), key, value)) {
            message("KNX offline oder Befehl ausstehend");
            return;
        }
        String ofun=metadata(uid).optString("ofun");
        int protection=metadata(uid).optString("ofun").equals("19")?31:0;
        try {
            protection=Integer.parseInt(state(uid, "a08"));
        } catch (Exception ignored) {
            Logs.ignored("Knx.command", ignored);
        }
        if (!Capabilities.allowed(metadata(uid), key, value, protection)) {
            message("Dieser KNX-Befehl ist nicht freigegeben");
            return;
        }
        android.util.Log.i("DahoamCommand", "knx request uid="+uid+" key="+key+" interaction_test="+interactionTest);
        if (interactionTest) {
            return;
        }
        final int gen=generation;
        commandQueue.execute(()->{
            try {
                synchronized (Knx.this) {
                    if (gen!=generation||!live()||interactionTest||!ofun.equals(metadata(uid).optString("ofun"))
                            ||!Capabilities.allowed(metadata(uid), key, value, protectionFor(uid))) return;
                    request("uid="+uid+",ofun="+ofun+","+key+"="+value, uid);
                }
                changed();
            } catch (Exception e) {
                message("KNX-Befehl konnte nicht gesendet werden");
            }
        });
    }
}
