package org.example.dahoam;

import android.content.Context;
import android.os.Handler;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.lang.reflect.*;
import okhttp3.*;

/** Real loopback HTTP/WebSockets with a deterministic Android main-loop clock. */
public final class HaReconnectTest {
    static void check(boolean value, String text) {
        if (!value) throw new AssertionError(text);
    }

    static void await(BooleanSupplier condition, String text) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        do {
            Handler.drain();
            if (condition.getAsBoolean()) return;
            Thread.sleep(5);
        } while (System.nanoTime()<end);
        throw new AssertionError(text);
    }

    @SuppressWarnings("unchecked")
    static Object field(Object target, String name) throws Exception {
        Field f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    static class Listener implements Ha.Listener {
        volatile int syncs, previews, automatic, manual, failures;
        public void syncStarted(boolean requested) {
            if (requested) manual++;
            else automatic++;
        }
        public void syncFailed(String reason) {
            if (!reason.isEmpty()) failures++;
        }
        public boolean previewAnimation(JSONObject event) {
            previews++;
            if ("holiday_preview".equals(event.optString("kind"))) return "easter".equals(event.optString("holiday"));
            return event.optString("name").equals("Lea")&&event.optString("theme").equals("teddy");
        }
        public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d) {
            syncs++;
        }

        public void changed() {}

        public void message(String s) {}
    }

    static class Server implements AutoCloseable {
        final ServerSocket listener=new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        final ExecutorService workers=Executors.newCachedThreadPool();
        final List<Socket> sockets=new CopyOnWriteArrayList<>();
        final List<String> types=new CopyOnWriteArrayList<>();
        final AtomicInteger refreshes=new AtomicInteger(), connections=new AtomicInteger();
        volatile String profileMode="ok";
        volatile int profileSubscription;
        volatile JSONObject previewResult, settings;
        volatile int tokenStatus=200;
        volatile String validAccess="";
        volatile boolean rejectReads;
        volatile boolean silent, ignoreAudio;
        volatile Socket current;
        volatile int state=1;
        Server() throws Exception {
            workers.execute(()->{
                while (!listener.isClosed()) try {
                    Socket s=listener.accept();
                    sockets.add(s);
                    workers.execute(()->serve(s));
                } catch (IOException done) {
                    return;
                }
            });
        }

        String url() {
            return "http://127.0.0.1:"+listener.getLocalPort();
        }

        void serve(Socket socket) {
            try {
                InputStream in=socket.getInputStream();
                ByteArrayOutputStream header=new ByteArrayOutputStream();
                int value;
                while ((value=in.read())!=-1) {
                    header.write(value);
                    if (header.toString("UTF-8").endsWith("\r\n\r\n")) break;
                }
                String raw=header.toString("UTF-8");
                Map<String, String> headers=new HashMap<>();
                for (String line:raw.split("\r\n")) {
                    int split=line.indexOf(':');
                    if (split>0) headers.put(line.substring(0, split).toLowerCase(Locale.ROOT), line.substring(split+1).trim());
                }
                int length=Integer.parseInt(headers.getOrDefault("content-length", "0"));
                while (length-->0) in.read();
                OutputStream out=socket.getOutputStream();
                if (raw.startsWith("POST /auth/revoke ")) {
                    out.write("HTTP/1.1 200 Test\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    socket.close();
                    return;
                }
                if (raw.startsWith("POST /auth/token ")) {
                    int issued=refreshes.incrementAndGet();
                    if (tokenStatus==200) validAccess="synthetic-access-"+issued;
                    String body=tokenStatus==200?"{\"access_token\":\"synthetic-access-"+issued+"\",\"expires_in\":1800}":"{}";
                    out.write(("HTTP/1.1 "+tokenStatus+" Test\r\nContent-Length: "+body.length()+"\r\nConnection: close\r\n\r\n"+body)
                            .getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    socket.close();
                    return;
                }
                if (raw.startsWith("GET /api/history/period/")) {
                    boolean ok=!rejectReads&&("Bearer "+validAccess).equals(headers.get("authorization"));
                    String reply=ok?"[]":"{}";
                    out.write(("HTTP/1.1 "+(ok?200:401)+" Test\r\nContent-Length: "+reply.length()+"\r\nConnection: close\r\n\r\n"+reply)
                            .getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    socket.close();
                    return;
                }
                check(raw.startsWith("GET /api/websocket "), "Unexpected HTTP path");
                String accept=Base64.getEncoder()
                        .encodeToString(MessageDigest.getInstance("SHA-1")
                        .digest((headers.get("sec-websocket-key")+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                        .getBytes(StandardCharsets.UTF_8)));
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "+accept+"\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
                current=socket;
                connections.incrementAndGet();
                if (!silent) send(socket, new JSONObject().put("type", "auth_required"));
                while (!socket.isClosed()) {
                    int first=in.read();
                    if (first<0) return;
                    int second=in.read(), size=second&127;
                    if (size==126) size=(in.read()<<8)|in.read();
                    if (size==127) throw new IOException("Oversized test frame");
                    byte[] mask=new byte[4];
                    if ((second&128)!=0) read(in, mask);
                    byte[] bytes=new byte[size];
                    read(in, bytes);
                    if ((second&128)!=0) for (int i=0;i<size;i++) bytes[i]^=mask[i%4];
                    if ((first&15)==8) return;
                    if ((first&15)!=1) continue;
                    JSONObject request=new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                    String type=request.getString("type");
                    if (type.equals("dahoam/birthday/result")) previewResult=request;
                    if (type.equals("dahoam/settings/sync")) settings=request;
                    types.add(type);
                    if (type.equals("auth")) {
                        send(socket, new JSONObject().put("type", "auth_ok"));
                        continue;
                    }
                    if (type.equals("call_service")) throw new AssertionError("Actuator request in reconnect test");
                    if (ignoreAudio&&type.equals("dahoam/audio/status")) continue;
                    int id=request.getInt("id");
                    Object result=new JSONArray();
                    if (type.equals("dahoam/subscribe")) {
                        profileSubscription=id;
                        if (profileMode.equals("silent")) continue;
                        if (profileMode.equals("reject")) {
                            send(socket, new JSONObject().put("id", id).put("type", "result").put("success", false)
                                    .put("error", new JSONObject().put("code", "unknown_command")));
                            continue;
                        }
                    }
                    if (type.equals("get_services")||type.equals("get_config")) result=new JSONObject();
                    if (type.equals("get_states")) result=new JSONArray()
                            .put(new JSONObject().put("entity_id", "sensor.test").put("state", ""+state));
                    send(socket, new JSONObject().put("id", id).put("type", "result").put("success", true).put("result", result));
                    if (type.equals("dahoam/subscribe")) {
                        JSONObject snapshot=new JSONObject().put("protocol", 1).put("profile_id", "test").put("name", "Test");
                        for (String key:Arrays.asList("floors", "areas", "devices", "controls", "mappings")) snapshot.put(key,
                                new JSONArray());
                        snapshot.put("entities", new JSONArray().put(new JSONObject().put("entity_id", "sensor.test")));
                        snapshot.put("states", new JSONArray()
                                .put(new JSONObject().put("entity_id", "sensor.test").put("state", ""+state)));
                        if (profileMode.equals("malformed")) snapshot.put("protocol", 99);
                        send(socket, new JSONObject().put("id", id).put("type", "event")
                                .put("event", new JSONObject().put("kind", "snapshot").put("snapshot", snapshot)));
                    }
                }
            } catch (Exception expected) {
                /* Client cancellation closes the real transport. */
            }
        }

        static void read(InputStream in, byte[] bytes) throws IOException {
            for (int i=0;i<bytes.length;) {
                int n=in.read(bytes, i, bytes.length-i);
                if (n<0) throw new EOFException();
                i+=n;
            }
        }

        synchronized void send(Socket socket, JSONObject json) throws IOException {
            frame(socket, 1, json.toString().getBytes(StandardCharsets.UTF_8));
        }

        synchronized void frame(Socket socket, int opcode, byte[] bytes) throws IOException {
            OutputStream out=socket.getOutputStream();
            out.write(128|opcode);
            if (bytes.length<126) out.write(bytes.length);
            else {
                out.write(126);
                out.write(bytes.length>>8);
                out.write(bytes.length&255);
            }
            out.write(bytes);
            out.flush();
        }

        void drop() throws IOException {
            current.setSoLinger(true, 0);
            current.close();
        }

        void graceful() throws IOException {
            frame(current, 8, new byte[]{3, (byte) 233});
        }

        int count(String type) {
            return Collections.frequency(types, type);
        }

        public void close() throws Exception {
            listener.close();
            for (Socket s:sockets) s.close();
            workers.shutdownNow();
        }
    }

    static final AtomicInteger commandChecks=new AtomicInteger();
    static Ha create(Server s, Listener l, boolean profile) {
        Context c=new Context();
        c.getSharedPreferences("ha", 0).edit().putString("server", s.url()).putString("profile_id", profile?"test":"").apply();
        new TokenStore(c).save("synthetic-refresh");
        return new Ha(c, ()->{
            commandChecks.incrementAndGet();
            return null;
        }, JSONObject::new, l);
    }

    static boolean status(Ha ha, String status) {
        synchronized (ha) {
            return ha.status().equals(status);
        }
    }

    static void settle() throws Exception {
        Thread.sleep(60);
        Handler.drain();
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        try (Server server=new Server()) {
            Listener listener=new Listener();
            Ha ha=create(server, listener, false);
            try {
                ha.start();
                await(()->listener.syncs==1&&ha.states.containsKey("sensor.test"), "initial sync");
                WebSocket old=(WebSocket) field(ha, "socket");
                WebSocketListener oldListener=(WebSocketListener) field(old, "listener");
                ha.pending.put("sensor.test", 42);
                AtomicInteger reads=new AtomicInteger();
                ((Map<Integer, Ha.ReadCallback>) field(ha, "reads")).put(999, (v, e)->{
                    check(!e.isEmpty(), "pending read must fail");
                    reads.incrementAndGet();
                });
                server.drop();
                await(()->status(ha, "reconnecting"), "abrupt disconnect schedules retry");
                check(!ha.ready&&ha.states.isEmpty()&&ha.pending.isEmpty(), "clear stale state and commands");
                await(()->reads.get()==1, "pending reads completed");
                server.tokenStatus=503;
                Handler.advance(2999);
                settle();
                check(server.refreshes.get()==1, "retry respects delay");
                Handler.advance(1);
                await(()->server.refreshes.get()==2&&status(ha, "reconnecting"), "refresh failure retries");
                check(ha.hasSession(), "network errors preserve sign-in");
                Handler.advance(5999);
                settle();
                check(server.refreshes.get()==2, "backoff grows");
                server.tokenStatus=200;
                server.state=2;
                Handler.advance(1);
                await(()->listener.syncs==2&&ha.states.get("sensor.test").optString("state").equals("2"), "automatic resync after outage");
                oldListener.onFailure(old, new IOException("late failure"), null);
                oldListener.onMessage(old, "{\"type\":\"auth_invalid\"}");
                oldListener.onClosed(old, 1000, "");
                check(ha.ready&&ha.hasSession(), "obsolete callbacks cannot damage recovered session");
                server.graceful();
                await(()->status(ha, "reconnecting"), "server closing triggers retry");
                Handler.advance(3000);
                await(()->listener.syncs==3, "graceful restart recovers");
                server.drop();
                await(()->status(ha, "reconnecting"), "second loss");
                ha.start();
                await(()->listener.syncs==4, "manual reconnect replaces pending retry");
                int attempts=server.refreshes.get();
                Handler.advance(30000);
                settle();
                check(server.refreshes.get()==attempts, "no duplicate reconnect");
                server.drop();
                await(()->status(ha, "reconnecting"), "stop precondition");
                ExecutorService worker=(ExecutorService) field(ha, "worker");
                CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
                worker.execute(()->{
                    entered.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                check(entered.await(5, TimeUnit.SECONDS), "command queue blocked");
                ha.command("sensor.test", "turn_on", new JSONObject(), false);
                ha.command("sensor.test", "navimower.mow", new JSONObject(), false);
                ha.disconnect();
                release.countDown();
                worker.submit(()->{}).get(5, TimeUnit.SECONDS);
                check(commandChecks.get()==0, "queued commands discarded across disconnect");
                attempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==attempts&&!ha.ready, "explicit disconnect cancels retries");
                server.silent=true;
                int connections=server.connections.get();
                ha.start();
                await(()->server.connections.get()>connections, "silent websocket connected");
                Handler.advance(30000);
                await(()->status(ha, "reconnecting"), "authentication timeout recovers");
                ha.disconnect();
                server.silent=false;
                server.tokenStatus=400;
                ha.start();
                await(()->status(ha, "required"), "invalid refresh requires login");
                check(!ha.hasSession(), "invalid refresh is cleared");
                attempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==attempts, "no retry without sign-in");
            } finally {
                ha.shutdown();
            }
        }
        try (Server server=new Server()) {
            Listener listener=new Listener();
            Ha ha=create(server, listener, true);
            AtomicInteger leds=new AtomicInteger(), camera=new AtomicInteger();
            ha.leds(new Ha.LedListener() {
                public void command(JSONObject e, BooleanSupplier c) {}
                public void disconnected() {
                    leds.incrementAndGet();
                }
            });
            ha.camera(new Ha.CameraListener() {
                public void command(JSONObject e, BooleanSupplier c) {}
                public void disconnected() {
                    camera.incrementAndGet();
                }
                public void connected() {}
            });
            try {
                ha.start();
                await(()->listener.syncs==1&&ha.ledsReady()&&ha.cameraReady(), "profile and auxiliary subscriptions ready");
                int led=leds.get(), cam=camera.get();
                server.drop();
                await(()->status(ha, "reconnecting"), "profile connection lost");
                await(()->leds.get()>led&&camera.get()>cam, "notify auxiliary disconnect");
                Handler.advance(3000);
                await(()->listener.syncs==2&&ha.ledsReady()&&ha.cameraReady(), "profile and auxiliary subscriptions recovered");
                check(server.count("dahoam/subscribe")==2&&server.count("dahoam/leds/subscribe")==2
                        &&server.count("dahoam/camera/subscribe")==2, "fresh subscriptions once per socket");
                server.drop();
                await(()->status(ha, "reconnecting"), "shutdown precondition");
                ha.shutdown();
                int attempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==attempts, "shutdown cancels retries");
            } finally {
                ha.shutdown();
            }
        }
        try (Server server=new Server()) {
            Listener listener=new Listener();
            Ha ha=create(server, listener, true);
            try {
                server.profileMode="reject";
                ha.start();
                await(()->status(ha, "reconnecting"), "rejected profile triggers recovery on authenticated socket");
                check(!ha.ready&&!ha.profileReady()&&ha.states.isEmpty()&&ha.hasSession(),
                        "failed profile is unavailable without losing sign-in");
                final int firstAttempts=server.refreshes.get();
                Handler.advance(2999);
                settle();
                check(server.refreshes.get()==firstAttempts, "profile retry waits");
                Handler.advance(1);
                await(()->server.refreshes.get()==firstAttempts+1&&status(ha, "reconnecting"), "repeated profile rejection");
                // Authentication success must not reset profile-failure backoff.
                Handler.advance(5999);
                settle();
                check(server.refreshes.get()==firstAttempts+1, "profile backoff survives auth_ok");
                server.profileMode="ok";
                server.state=7;
                Handler.advance(1);
                await(()->ha.profileReady()&&ha.states.get("sensor.test").optString("state").equals("7"),
                        "profile recovers without app restart");
                WebSocket old=(WebSocket) field(ha, "socket");
                WebSocketListener obsolete=(WebSocketListener) field(old, "listener");
                int subscription=server.profileSubscription;
                ha.settingsSync(new JSONObject(), (result,error)->{});
                await(()->server.settings!=null,"panel advertised settings");
                check(server.settings.getJSONObject("values").getBoolean("birthday_preview"),"preview supported");
                JSONObject preview=new JSONObject().put("kind","birthday_preview").put("request","example")
                        .put("name","Lea").put("theme","teddy").put("profile_id","other");
                server.send(server.current,new JSONObject().put("id",subscription).put("type","event").put("event",preview));
                preview.put("profile_id","test");
                server.send(server.current,new JSONObject().put("id",subscription).put("type","event").put("event",preview));
                await(()->server.previewResult!=null,"preview acknowledged");
                check(listener.previews==1&&server.previewResult.getBoolean("shown")
                        &&server.previewResult.getInt("subscription")==subscription
                        &&server.previewResult.getString("request").equals("example"),"only this profile previews");

                check(server.settings.getJSONObject("values").getBoolean("holiday_preview"),"holiday preview supported");
                server.previewResult=null;
                JSONObject holiday=new JSONObject().put("kind","holiday_preview").put("request","spring")
                        .put("holiday","easter").put("profile_id","test");
                server.send(server.current,new JSONObject().put("id",subscription).put("type","event").put("event",holiday));
                await(()->server.previewResult!=null,"holiday preview acknowledged");
                check(listener.previews==2&&server.previewResult.getBoolean("shown")
                        &&server.previewResult.getString("request").equals("spring"),"holiday preview reaches listener");

                ha.pending.put("sensor.test", 42);
                server.profileMode="silent";
                server.send(server.current, new JSONObject().put("id", subscription).put("type", "event")
                        .put("event", new JSONObject().put("kind", "invalidate")));
                await(()->status(ha, "connecting")&&!ha.profileReady()&&server.count("dahoam/subscribe")==4,
                        "profile invalidation shows loading rather than healthy");
                check(listener.automatic==4&&listener.manual==0, "automatic sync on connect and invalidation");
                Handler.advance(15000);
                await(()->status(ha, "reconnecting"), "missing profile snapshot timeout");
                check(listener.failures==3, "two rejections and a timeout reach sync feedback");
                check(ha.pending.isEmpty()&&ha.states.isEmpty(), "profile recovery drops pending commands and stale states");
                server.profileMode="malformed";
                Handler.advance(3000);
                await(()->status(ha, "reconnecting")&&server.count("dahoam/subscribe")==5, "malformed profile retries");
                server.profileMode="ok";
                Handler.advance(6000);
                await(ha::profileReady, "valid snapshot restores profile after malformed snapshot");
                obsolete.onMessage(old, new JSONObject().put("id", subscription).put("type", "result").put("success", false).toString());
                check(ha.profileReady(), "late rejected profile cannot break recovered generation");
                server.drop();
                await(()->status(ha, "reconnecting"), "post-recovery loss");
                Handler.advance(3000);
                await(ha::profileReady, "successful snapshot resets retry delay");
                int previousSyncs=listener.syncs;
                ha.sync();
                await(()->listener.manual==1&&listener.syncs>previousSyncs, "manual sync reports progress and snapshot");
                server.profileMode="reject";
                ha.start();
                await(()->status(ha, "reconnecting"), "profile stop precondition");
                ha.disconnect();
                int stoppedAttempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==stoppedAttempts, "explicit stop cancels profile retry");
                check(server.count("call_service")==0&&server.count("dahoam/cards/action")==0,
                        "profile recovery never sends device commands");
            } finally {
                ha.shutdown();
            }
        }
        try (Server server=new Server()) {
            Ha ha=create(server, new Listener(), true);
            ha.audio(new Ha.AudioListener() {
                public void command(JSONObject e) {
                    throw new AssertionError("No audio commands");
                }
                public void disconnected() {}
            });
            try {
                ha.start();
                await(ha::audioReady, "audio subscription");
                server.drop();
                await(()->status(ha, "reconnecting"), "audio transport retry");
                Handler.advance(3000);
                await(ha::audioReady, "audio reconnect");
                // A lost application heartbeat ACK uses the same retry path as a lost socket.
                server.ignoreAudio=true;
                ha.audioStatus(new JSONObject().put("state", "idle"));
                await(()->server.count("dahoam/audio/status")==1, "heartbeat sent");
                Handler.advance(15000);
                await(()->status(ha, "reconnecting"), "missing audio ACK triggers shared recovery");
                server.ignoreAudio=false;
                Handler.advance(3000);
                await(ha::audioReady, "audio heartbeat recovery");
                server.send(server.current, new JSONObject().put("type", "auth_invalid"));
                await(()->status(ha, "required"), "rejected websocket authentication");
                int attempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==attempts, "auth rejection stops retries");
                ha.start();
                await(ha::audioReady, "explicit retry after auth rejection");
                server.drop();
                await(()->status(ha, "reconnecting"), "logout precondition");
                ha.logout();
                await(()->status(ha, "signedout")&&!ha.hasSession(), "logout complete");
                attempts=server.refreshes.get();
                Handler.advance(60000);
                settle();
                check(server.refreshes.get()==attempts, "logout cancels retries");
            } finally {
                ha.shutdown();
            }
        }
        try (Server server=new Server()) {
            Listener listener=new Listener();
            Ha ha=create(server, listener, false);
            try {
                ha.start();
                await(()->listener.syncs==1&&ha.ready, "token test initial sync");
                int connections=server.connections.get();
                check(server.refreshes.get()==1, "one refresh at connect");
                // Proactive refresh ahead of the 30 min expiry, without reconnecting the socket.
                Handler.advance(1800000-Ha.ACCESS_REFRESH_MARGIN_MS-1);
                settle();
                check(server.refreshes.get()==1, "no early access refresh");
                Handler.advance(1);
                await(()->server.refreshes.get()==2, "proactive access refresh");
                settle();
                check(ha.ready&&server.connections.get()==connections, "refresh keeps the live socket");
                AtomicInteger okReads=new AtomicInteger();
                ha.readJson("/api/history/period/x", (v, e)->{
                    check(e.isEmpty(), "read with refreshed token");
                    okReads.incrementAndGet();
                });
                await(()->okReads.get()==1, "read succeeds with refreshed token");
                check(server.refreshes.get()==2, "valid token needs no refresh");
                // Server-side expiry/revocation: a 401 triggers one refresh and one retry.
                server.validAccess="revoked";
                ha.readJson("/api/history/period/x", (v, e)->{
                    check(e.isEmpty(), "401 read retried with fresh token");
                    okReads.incrementAndGet();
                });
                await(()->okReads.get()==2, "401 recovered by refresh");
                check(server.refreshes.get()==3&&server.connections.get()==connections, "exactly one refresh, same socket");
                // A read that stays unauthorized fails once; no refresh loop.
                server.rejectReads=true;
                AtomicInteger failed=new AtomicInteger();
                ha.readJson("/api/history/period/x", (v, e)->{
                    check(!e.isEmpty(), "persistent 401 reports an error");
                    failed.incrementAndGet();
                });
                await(()->failed.get()==1, "persistent 401 fails");
                check(server.refreshes.get()==4, "single refresh attempt for persistent 401");
                server.rejectReads=false;
                // Disconnect cancels the scheduled refresh.
                ha.disconnect();
                int before=server.refreshes.get();
                Handler.advance(3600000);
                settle();
                check(server.refreshes.get()==before, "disconnect cancels scheduled access refresh");
            } finally {
                ha.shutdown();
            }
        }
        System.out.println("Passed HA access-token refresh (proactive, 401 retry, no loop, cancel). ");
        System.out.println("Passed HA transport/profile recovery, rejected/missing/malformed snapshots, backoff, fresh states/subscriptions, stale callbacks, timeout, sign-in preservation and stop/shutdown checks; no actuator requests.");
    }
}
