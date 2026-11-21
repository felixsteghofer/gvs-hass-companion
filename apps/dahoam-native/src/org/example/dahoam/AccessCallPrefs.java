package org.example.dahoam;

import java.net.URI;
import org.json.*;

/** Private Access API configuration; never part of dashboard exports. */
final class AccessCallPrefs {
    final boolean enabled, syncDecline;
    final String server, reader, token, certificate, sipPeer;
    final int cooldown;
    AccessCallPrefs(JSONObject data) throws JSONException {
        JSONObject v=data==null?new JSONObject():data;
        enabled=v.optBoolean("enabled");
        syncDecline=v.optBoolean("sync_decline");
        sipPeer=v.optString("sip_peer").trim();
        server=origin(v.optString("server").trim());
        reader=v.optString("reader").trim();
        token=v.optString("token");
        certificate=v.optString("certificate").replace(":", "").replace(" ", "").toLowerCase(java.util.Locale.ROOT);
        cooldown=v.optInt("cooldown", 10);
        if (!reader.isEmpty()&&!reader.matches("[A-Za-z0-9_-]{1,80}")) throw new JSONException("Reader-ID ungültig");
        if (!token.isEmpty()&&!token.matches("[\\x21-\\x7e]{8,4096}")) throw new JSONException("API-Token ungültig");
        if (!certificate.isEmpty()
                &&!certificate.matches("[a-f0-9]{64}")) throw new JSONException("TLS-Fingerabdruck: 64 SHA-256-Hexzeichen erforderlich");
        SipPrefs.number(v, "cooldown", 10, 3, 120);
        if (!sipPeer.isEmpty()
                &&!SipPrefs.target(sipPeer)) throw new JSONException("G3 SIP-Absender als vollständige sip:benutzer@host-Adresse eingeben");
        if (syncDecline
                &&(!configured()
                ||sipPeer.isEmpty())) throw new JSONException("Ablehn-Synchronisierung benötigt Access-Verbindung und G3 SIP-Absender");
        if (enabled&&!configured()) throw new JSONException("Access-Adresse, Reader-ID und API-Token erforderlich");
    }

    static String origin(String value) throws JSONException {
        if (value.isEmpty()) return "";
        try {
            URI u=new URI(value);
            if (!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getRawUserInfo()!=null||u.getRawQuery()!=null
                    ||u.getRawFragment()!=null||!(u.getRawPath()==null||u.getRawPath().isEmpty()||u.getRawPath().equals("/"))
                    ||u.getPort()==0||u.getPort()>65535) throw new Exception();
            return new URI("https", null, u.getHost().toLowerCase(java.util.Locale.ROOT), u.getPort(), null, null, null).toASCIIString();
        } catch (Exception invalid) {
            throw new JSONException("Access-Adresse als https://host:12445 ohne Pfad eingeben");
        }
    }

    boolean configured() {
        return !server.isEmpty()&&!reader.isEmpty()&&!token.isEmpty();
    }

    boolean syncDeclineFor(String peer) {
        return syncDecline&&configured()&&sipPeer.equals(peer);
    }

    String path() {
        return "/api/v1/developer/devices/"+reader+"/doorbell";
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("enabled", enabled).put("sync_decline", syncDecline).put("sip_peer", sipPeer).put("server", server)
                .put("reader", reader).put("token", token).put("certificate", certificate).put("cooldown", cooldown);
    }
}
