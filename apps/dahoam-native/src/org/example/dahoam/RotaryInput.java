package org.example.dahoam;
import android.os.*;
import android.content.Context;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.*;

/** Fixed S7 extension UART. Input plus opt-in lighting; supervised ownership required for lighting. */
final class RotaryInput {
    interface Listener {
        void turn(int count);
        default void button(Protocol.Frame frame) {}

        default void stopped() {}
    }

    private final Context context;
    private final Listener listener;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Protocol sequence=new Protocol();
    private volatile RotarySerial serial;
    private volatile ScheduledExecutorService timer;
    private volatile long generation, deadline, lastRx;
    private volatile boolean initialized;
    private volatile long turnEvents, buttonMask;
    long turnEvents() {
        return turnEvents;
    }

    long buttonMask() {
        return buttonMask;
    }

    private boolean supervised;
    private java.util.function.BooleanSupplier ownership=()->false;
    private final Map<String, String> init=new HashMap<>();
    private String lastFrame="";
    private long lastFrameAt;
    private int initAttempts;
    private long lastHeartbeat;
    private final LedFrameOutput lighting=new LedFrameOutput();
    private HaLightingModel remoteLighting;
    private static final class LightingRequest {
        final int[] colors;
        final boolean managed;
        LightingRequest(int[] colors, boolean managed) {
            this.colors=colors.clone();
            this.managed=managed;
        }
    }

    private volatile LightingRequest lightingRequest=new LightingRequest(new int[6], false);
    private java.util.function.BooleanSupplier lightingAllowed=()->false;
    void lightingPermission(java.util.function.BooleanSupplier gate) {
        lightingAllowed=gate;
    }

    synchronized void lighting(int[] colors, boolean enabled) {
        if (colors.length!=6) throw new IllegalArgumentException();
        lightingRequest=new LightingRequest(colors, enabled);
    }

    String lightingStatus() {
        return lighting.blocked()?"LED-Ausgabe gesperrt · Modul neu verbinden":lightingRequest.managed?"LED-Farben vorbereitet"
                :"Keine eigene LED-Beleuchtung";
    }

    synchronized void remoteLighting(HaLightingModel value) {
        remoteLighting=value;
    }

    private int[] baseline() {
        int[] out=new int[34];
        int[] colors=lightingRequest.colors;
        System.arraycopy(colors, 0, out, 0, 4);
        Arrays.fill(out, 4, 19, colors[4]);
        Arrays.fill(out, 19, 34, colors[5]);
        return out;
    }

    synchronized int[] lightingBaseline() {
        return baseline();
    }

    synchronized JSONArray ledStates() {
        try {
            return remoteLighting==null?new JSONArray():remoteLighting.status(lighting.actual(), lighting.known());
        } catch (Exception invalid) {
            return new JSONArray();
        }
    }

    synchronized boolean ledReady() {
        return supervised&&active()&&!lighting.blocked();
    }

    synchronized boolean ledAccepted(boolean[] groups, long[] revisions) {
        return lighting.accepted(groups, revisions);
    }

    synchronized JSONObject lightingReport() {
        JSONObject out=new JSONObject();
        try {
            out.put("managed", lightingRequest.managed).put("blocked", lighting.blocked()).put("sent", lighting.sent)
                    .put("acks", lighting.acks).put("colors", new JSONArray(lightingRequest.colors))
                    .put("suppressed", !lightingAllowed.getAsBoolean());
        } catch (Exception ignored) {
            Logs.ignored("RotaryInput.lightingReport", ignored);
        }
        return out;
    }

    private volatile String status="Nicht verbunden";
    RotaryInput(Context context, Listener listener) {
        this.context=context;
        this.listener=listener;
    }

    String status() {
        return status;
    }

    boolean active() {
        return initialized&&valid(generation);
    }

    void ownership(java.util.function.BooleanSupplier gate) {
        ownership=gate;
    }

    boolean running() {
        return timer!=null;
    }

    synchronized void startOwned() {
        start(true);
    }

    synchronized void start() {
        start(false);
    }

    private synchronized void start(boolean owned) {
        stop();
        if (HardwarePolicy.disabled(context.getFilesDir())) {
            status="Hardware-Übernahme ausgeschaltet";
            return;
        }
        supervised=owned;
        try {
            if (owned) {
                if (!ownership.getAsBoolean()) throw new IllegalStateException();
                deadline=Long.MAX_VALUE;
            } else {
                JSONObject lease=new Store(context).read("extension-lease.json");
                deadline=lease.getLong("expires_elapsed");
                long remaining=deadline-SystemClock.elapsedRealtime();
                if (!lease.optBoolean("exclusive")||remaining<1000||remaining>180000) throw new IllegalStateException();
            }
        } catch (Exception error) {
            status="Exklusive Testsitzung erforderlich";
            return;
        }
        final long gen=++generation;
        status="Verbindung wird aufgebaut …";
        initialized=false;
        init.clear();
        lastFrame="";
        lastFrameAt=0;
        initAttempts=0;
        lastHeartbeat=0;
        lighting.reset();
        lastRx=SystemClock.elapsedRealtime();
        ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
        timer=worker;
        worker.execute(()->{
            RotarySerial candidate=new RotarySerial();
            try {
                synchronized (RotaryInput.this) {
                    if (!valid(gen)) return;
                    candidate.open();
                    serial=candidate;
                }
                send(gen, sequence.next(), "octrl", "uid=0.1,ofun=0,c02=0");
                Thread reader=new Thread(()->read(candidate, gen), "dahoam-rotary-read");
                reader.setDaemon(true);
                reader.start();
                worker.scheduleAtFixedRate(()->tick(gen), 50, 50, TimeUnit.MILLISECONDS);
            } catch (Exception error) {
                candidate.close();
                if (valid(gen)) fail(gen, "Drehrad nicht erreichbar");
            }
        });
    }

    private boolean valid(long gen) {
        return (!supervised||ownership.getAsBoolean())&&gen==generation&&timer!=null&&SystemClock.elapsedRealtime()<deadline;
    }

    private void send(long gen, int id, String command, String params) throws Exception {
        if (valid(gen)) {
            RotarySerial port=serial;
            if (port!=null) port.write(Protocol.frame(id, command, params));
        }
    }

    private void read(RotarySerial port, long gen) {
        byte[] bytes=new byte[1024];
        Protocol.Decoder decoder=new Protocol.Decoder();
        try {
            while (valid(gen)) {
                int n=port.read(bytes);
                if (n<0) break;
                if (n==0) {
                    Thread.sleep(10);
                    continue;
                }
                if (n>0) decoder.feed(new String(bytes, 0, n, StandardCharsets.US_ASCII), frame->receive(frame, gen));
            }
            if (valid(gen)) fail(gen, "Drehrad getrennt");
        } catch (Exception error) {
            if (valid(gen)) fail(gen, "Drehrad getrennt");
        }
    }

    private synchronized void receive(String raw, long gen) {
        if (!valid(gen)||raw.length()>2048) return;
        Protocol.Frame frame;
        try {
            frame=Protocol.parse(raw);
        } catch (Exception ignored) {
            return;
        }
        lastRx=SystemClock.elapsedRealtime();
        try {
            if (frame.command.equals("ack")) lighting.ack(frame.id, "0".equals(frame.values.get("result")));
            if (frame.command.equals("init")||frame.command.equals("octrl")) send(gen, frame.id, "ack", "result=0");
            if (frame.command.equals("init")) {
                if (initialized) init.clear();
                init.putAll(frame.values);
                initialized="1".equals(init.get("devtype"))&&"0".equals(init.get("config"));
                lighting.invalidate();
                status=initialized?"Verbunden":"Warte auf unterstütztes Drehreglermodul";
            }
            if (!initialized) return;
            if (frame.command.equals("octrl")&&"1".equals(frame.values.get("ofun"))) {
                String uid=frame.values.get("uid");
                if ("1".equals(frame.values.get("a01"))&&uid!=null
                        &&uid.matches("1\\.[1-4]")) buttonMask|=1L<<(Integer.parseInt(uid.substring(2))-1);
                ui.post(()->{
                    if (valid(gen)&&initialized) listener.button(frame);
                });
            }
            int delta=RotaryModel.delta(frame);
            if (delta!=0) {
                long now=SystemClock.elapsedRealtime();
                if (raw.equals(lastFrame)&&now-lastFrameAt<500) return;
                lastFrame=raw;
                lastFrameAt=now;
                turnEvents+=Math.abs(delta);
                ui.post(()->{
                    if (valid(gen)&&initialized) listener.turn(delta);
                });
            }
        } catch (Exception error) {
            if (valid(gen)) fail(gen, "Drehrad getrennt");
        }
    }

    private synchronized void tick(long gen) {
        if (gen!=generation) return;
        long now=SystemClock.elapsedRealtime();
        if (!valid(gen)) {
            fail(gen, "Testsitzung beendet");
            return;
        }
        if (now-lastRx>15000) {
            fail(gen, "Drehrad antwortet nicht");
            return;
        }
        try {
            if (!initialized) {
                if (now-lastHeartbeat<1000) return;
                lastHeartbeat=now;
                if (++initAttempts>4) {
                    fail(gen, "Drehreglermodul nicht bestätigt");
                    return;
                }
                send(gen, sequence.next(), "octrl", "uid=0.1,ofun=0,c02=0");
                return;
            }
            if (now-lastHeartbeat>=5000) {
                lastHeartbeat=now;
                send(gen, sequence.next(), "octrl", "uid=0.1,ofun=0,c01=0");
            }
            LightingRequest desired=lightingRequest;
            boolean allowed=supervised&&lightingAllowed.getAsBoolean();
            String[] frames;
            long[] revisions;
            if (remoteLighting!=null) {
                frames=remoteLighting.frames(baseline(), desired.managed, now);
                revisions=remoteLighting.revisions();
            } else {
                frames=new String[6];
                revisions=new long[6];
                if (desired.managed) for (int i=0;i<6;i++) frames[i]=LightingPrefs.command(i, desired.colors[i]);
            }
            int index=lighting.next(frames, revisions, allowed, now);
            if (index>=0&&valid(gen)&&lightingAllowed.getAsBoolean()) {
                int id=sequence.next();
                lighting.sent(index, frames[index], id, revisions[index], now);
                try {
                    send(gen, id, "octrl", frames[index]);
                } catch (Exception error) {
                    lighting.failed();
                }
            }

        } catch (Exception error) {
            fail(gen, "Drehrad getrennt");
        }
    }

    private synchronized void fail(long gen, String message) {
        if (gen!=generation) return;
        stop();
        status=message;
    }

    synchronized void stop() {
        generation++;
        ScheduledExecutorService worker=timer;
        timer=null;
        if (worker!=null) worker.shutdownNow();
        RotarySerial port=serial;
        serial=null;
        if (port!=null) port.close();
        initialized=false;
        lighting.invalidate();
        status="Nicht verbunden";
        long gen=generation;
        ui.post(()->{
            if (gen==generation) listener.stopped();
        });
    }
}
