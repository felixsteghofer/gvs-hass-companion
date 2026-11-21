package org.example.dahoam;

import okhttp3.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** One bounded HTTPS request; no redirects, request retries or credential logging. */
final class AccessCallClient {
    private final AccessCallPrefs prefs;
    private final OkHttpClient http;
    AccessCallClient(AccessCallPrefs p) throws Exception {
        this(p, client(p));
    }

    AccessCallClient(AccessCallPrefs p, OkHttpClient transport) {
        prefs=p;
        http=transport;
    }

    private static OkHttpClient client(AccessCallPrefs p) throws Exception {
        OkHttpClient.Builder b=new OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false);
        if (!p.certificate.isEmpty()) {
            X509TrustManager trust=new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
                public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                    throw new CertificateException();
                }
                public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                    if (chain==null||chain.length==0) throw new CertificateException();
                    chain[0].checkValidity();
                    if (!matches(chain[0], p.certificate)) throw new CertificateException("Pinned certificate mismatch");
                }
            };
            SSLContext tls=SSLContext.getInstance("TLS");
            tls.init(null, new TrustManager[]{trust}, null);
            b.sslSocketFactory(tls.getSocketFactory(), trust);
            final String host=new URI(p.server).getHost();
            b.hostnameVerifier((hostname, session)->{
                try {
                    return host.equalsIgnoreCase(hostname)&&matches((X509Certificate) session.getPeerCertificates()[0], p.certificate);
                } catch (Exception failure) {
                    return false;
                }
            });
        }
        return b.build();
    }

    private static boolean matches(X509Certificate cert, String expected) {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            StringBuilder hex=new StringBuilder();
            for (byte part:hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", part&255));
            return MessageDigest.isEqual(hex.toString().getBytes("US-ASCII"), expected.getBytes("US-ASCII"));
        } catch (Exception failure) {
            return false;
        }
    }

    String execute(boolean ring, BooleanSupplier permitted) throws Exception {
        return execute(ring?1:0, permitted);
    }

    String cancel(BooleanSupplier permitted) throws Exception {
        return execute(2, permitted);
    }

    private String execute(int operation, BooleanSupplier permitted) throws Exception {
        boolean ring=operation!=0;
        if (!prefs.configured()) return "Access-Verbindung nicht eingerichtet";
        if (!permitted.getAsBoolean()) return "Anruf unterdrückt";
        Request.Builder request=new Request.Builder().url(prefs.server+(ring?prefs.path():"/api/v1/developer/devices"))
                .header("Authorization", "Bearer "+prefs.token).header("Accept", "application/json");
        if (ring) request.post(RequestBody.create(MediaType.parse("application/json"), operation==2?"{\"cancel\":true}":"{}"));
        if (!permitted.getAsBoolean()) return "Anruf unterdrückt";
        Call call=http.newCall(request.build());
        call.timeout().timeout(operation==2?2:10, TimeUnit.SECONDS);
        try (Response response=call.execute()) {
            if (response.code()==401||response.code()==403) return "Access-Berechtigung fehlt (API-Token prüfen)";
            if (!response.isSuccessful()) return "Access-Anfrage fehlgeschlagen (HTTP "+response.code()+")";
            if (response.body()==null) return "Access-Antwort fehlt";
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try (InputStream in=response.body().byteStream()) {
                byte[] buffer=new byte[4096];
                int n;
                while ((n=in.read(buffer))!=-1) {
                    if (bytes.size()+n>131072) throw new IOException();
                    bytes.write(buffer, 0, n);
                }
            }
            JSONObject result=new JSONObject(new String(bytes.toByteArray(), "UTF-8"));
            if (!"SUCCESS".equals(result.optString("code"))) return "Access hat die Anfrage abgelehnt";
            return operation==2?"G3-Klingeln beendet":ring?"G3-Türanruf angefordert"
                    :contains(result.opt("data"),
                    prefs.reader)?"Access erreichbar · Reader gefunden":"Access erreichbar · Reader-ID nicht gefunden";
        } finally {
            http.connectionPool().evictAll();
            http.dispatcher().executorService().shutdown();
        }
    }

    private static boolean contains(Object value, String id) throws JSONException {
        if (value instanceof JSONObject) {
            JSONObject o=(JSONObject) value;
            if (id.equals(o.optString("id"))) return true;
            java.util.Iterator<String> keys=o.keys();
            while (keys.hasNext()) if (contains(o.opt(keys.next()), id)) return true;
        } else if (value instanceof JSONArray) {
            JSONArray a=(JSONArray) value;
            for (int i=0;i<a.length();i++) if (contains(a.opt(i), id)) return true;
        }
        return false;
    }
}
