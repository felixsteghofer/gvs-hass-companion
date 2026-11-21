package org.example.dahoam;
import org.json.*;
import okhttp3.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.example.dahoam.ModelTest.check;

final class AccessCallTest {
    static AccessCallPrefs prefs() throws Exception {
        return new AccessCallPrefs(new JSONObject().put("enabled", true).put("server", "https://console.example.invalid:12445/").put("reader", "reader_123").put("token", "test-credential-only"));
    }

    static void rejected(String key, Object value) throws Exception {
        boolean bad=false;
        try {
            new AccessCallPrefs(prefs().json().put(key, value));
        } catch (JSONException expected) {
            bad=true;
        }
        check(bad, "Access invalid "+key+" rejected");
    }

    static void run() throws Exception {
        check(!new AccessCallPrefs(null).enabled, "Access opt-in default");
        check(prefs().server.equals("https://console.example.invalid:12445"), "Access origin normalized");
        for (String bad:new String[]{"http://console.example.invalid", "https://name:secret@console.example.invalid", "https://console.example.invalid/other", "https://console.example.invalid?leak=yes", "https://console.example.invalid#fragment", "https://console.example.invalid:0"}) rejected("server", bad);
        rejected("reader", "../doors/unlock");
        rejected("reader", "reader?cancel=true");
        rejected("token", "bad\r\nheader");
        rejected("certificate", "not-a-pin");
        rejected("cooldown", 0);
        rejected("cooldown", 3.5);
        AccessCallGate gate=new AccessCallGate();
        check(gate.acquire(100, 10), "First bell call allowed");
        check(!gate.acquire(20000, 10), "In-flight bell press never queued");
        gate.release();
        check(!gate.acquire(200, 10), "Repeated bell press suppressed");
        check(gate.acquire(10100, 10), "New press allowed after cooldown");
        gate.release();
        AccessCallPrefs sync=new AccessCallPrefs(prefs().json().put("sync_decline", true).put("sip_peer", "sip:door@pbx.example.invalid"));
        check(sync.syncDeclineFor("sip:door@pbx.example.invalid"), "Matched reader rejection synchronizes");
        check(!sync.syncDeclineFor("sip:other@pbx.example.invalid")&&!prefs().syncDeclineFor("sip:door@pbx.example.invalid"),
                "Other callers and disabled synchronization excluded");
        AtomicInteger requests=new AtomicInteger();
        OkHttpClient transport=new OkHttpClient.Builder().addInterceptor(chain->{
            requests.incrementAndGet();
            Request r=chain.request();
            check(r.method().equals("POST"), "Bell API uses POST");
            check(r.url().encodedPath().equals("/api/v1/developer/devices/reader_123/doorbell"), "Only reader doorbell endpoint");
            check(r.header("Authorization").equals("Bearer test-credential-only"), "API Bearer credential");
            okio.Buffer body=new okio.Buffer();
            r.body().writeTo(body);
            String content=body.readUtf8();
            check(content.equals(requests.get()==1?"{}":"{\"cancel\":true}"), "Distinct trigger and cancel bodies");
            return new Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ResponseBody.create(MediaType.parse("application/json"), "{\"code\":\"SUCCESS\"}")).build();
        }).build();
        AccessCallClient c=new AccessCallClient(prefs(), transport);
        check(c.execute(true, ()->false).equals("Anruf unterdrückt")&&requests.get()==0, "Suppressed call never enters transport");
        AtomicInteger checks=new AtomicInteger();
        check(c.execute(true, ()->checks.incrementAndGet()==1).equals("Anruf unterdrückt")&&requests.get()==0,
                "Revoked permission rechecked immediately before dispatch");
        check(c.execute(true, ()->true).equals("G3-Türanruf angefordert")&&requests.get()==1, "One permitted press sends one request");
        check(c.cancel(()->false).equals("Anruf unterdrückt")&&requests.get()==1, "Suppressed cancellation never sent");
        check(c.cancel(()->true).equals("G3-Klingeln beendet")&&requests.get()==2, "Explicit cancellation is one POST with cancel flag");
    }
}
