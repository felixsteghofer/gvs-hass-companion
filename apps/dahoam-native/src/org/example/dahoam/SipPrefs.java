package org.example.dahoam;

import org.json.*;
import java.util.*;

/** SIP configuration is deliberately separate from dashboard import/export. */
final class SipPrefs {
    final JSONObject data;
    SipPrefs(JSONObject value) throws JSONException {
        data=new JSONObject(value==null?"{}":value.toString());
        validate(data);
    }

    static void validate(JSONObject p) throws JSONException {
        number(p, "local_port", 5060, 1024, 65535);
        number(p, "local_tls_port", 5061, 1024, 65535);
        number(p, "ring_seconds", 30, 10, 120);
        number(p, "ring_volume", 60, 0, 100);
        number(p, "call_volume", 70, 0, 100);
        choice(p, "encryption", "none", "none", "srtp");
        choice(p, "codec", "PCMA", "PCMA", "PCMU", "opus", "G722");
        String stun=p.optString("stun", "");
        if (!stun.isEmpty()&&!hostPort(stun)) throw new JSONException("STUN-Server ungültig");
        JSONArray accounts=p.optJSONArray("accounts");
        if (accounts==null) accounts=new JSONArray();
        if (accounts.length()>2) throw new JSONException("Maximal zwei SIP-Konten");
        boolean tcp=false, tls=false;
        for (int i=0;i<accounts.length();i++) {
            JSONObject a=accounts.getJSONObject(i);
            number(a, "port", 5060, 1, 65535);
            number(a, "expires", 600, 60, 86400);
            choice(a, "transport", "UDP", "UDP", "TCP", "TLS");
            if (a.optBoolean("enabled")) {
                tcp|="TCP".equals(a.optString("transport", "UDP"));
                tls|="TLS".equals(a.optString("transport", "UDP"));
                if (!host(a.optString("domain"))
                        ||!user(a.optString("username"))) throw new JSONException("SIP-Domain und Benutzer erforderlich");
            }
            String proxy=a.optString("proxy", "");
            if (!proxy.isEmpty()&&!hostPort(proxy)) throw new JSONException("Proxy ungültig");
            if (a.optString("password").length()>512||!safeText(a.optString("auth_user"), 128)||!safeText(a.optString("realm"), 253)
                    ||!safeText(a.optString("name"), 80)) throw new JSONException("SIP-Feld zu lang");
        }
        if (tcp&&tls
                &&p.optInt("local_port", 5060)==p.optInt("local_tls_port",
                5061)) throw new JSONException("TCP und TLS benötigen verschiedene lokale Ports");
        String dtmf=p.optString("door_dtmf", "");
        if (!dtmf.matches("[0-9A-D*#]{0,16}")) throw new JSONException("DTMF: 0–9, A–D, * und # (max. 16)");
        String peers=p.optString("trusted_peers", "");
        if (peers.length()>1024) throw new JSONException("Zu viele Gegenstellen");
        for (String peer:peers.split("[\\n,]")) if (!peer.trim().isEmpty()
                &&!target(peer.trim())) throw new JSONException("Gegenstelle als sip:benutzer@host eingeben");
        if (p.optBoolean("auto_answer")&&peers.trim()
                .isEmpty()) throw new JSONException("Automatische Annahme benötigt erlaubte Gegenstellen");
    }

    static void number(JSONObject p, String k, int d, int min, int max) throws JSONException {
        if (p.has(k)) {
            Object raw=p.get(k);
            if (!(raw instanceof Number)||((Number) raw).doubleValue()!=((Number) raw)
                    .intValue()) throw new JSONException(k+": ganze Zahl erforderlich");
        }
        int n=p.optInt(k, d);
        if (n<min||n>max) throw new JSONException(k+": "+min+"–"+max);
    }

    static void choice(JSONObject p, String k, String d, String... allowed) throws JSONException {
        if (!Arrays.asList(allowed).contains(p.optString(k, d))) throw new JSONException(k+": ungültige Auswahl");
    }

    static boolean safeText(String s, int max) {
        return s.length()<=max&&!s.matches("(?s).*[\\p{Cntrl}].*");
    }

    static boolean host(String s) {
        return s!=null&&s.length()<=253&&s.matches("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?");
    }

    static boolean hostPort(String s) {
        String[] parts=s.split(":", -1);
        if (parts.length>2||!host(parts[0])) return false;
        if (parts.length==1) return true;
        try {
            int n=Integer.parseInt(parts[1]);
            return n>0&&n<65536;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean user(String s) {
        return s!=null&&s.matches("[A-Za-z0-9_.!~*'()+%-]{1,128}");
    }

    static boolean target(String s) {
        if (s==null||s.length()>384||!s.matches("sips?:[^@]+@[^@]+")) return false;
        String value=s.substring(s.indexOf(':')+1);
        int at=value.indexOf('@');
        return user(value.substring(0, at))&&hostPort(value.substring(at+1));
    }

    boolean enabled() {
        return data.optBoolean("enabled");
    }

    JSONArray accounts() {
        JSONArray a=data.optJSONArray("accounts");
        return a==null?new JSONArray():a;
    }

    boolean trusted(String uri) {
        for (String peer:data.optString("trusted_peers").split("[\\n,]")) if (peer.trim().equals(uri)) return true;
        return false;
    }
}
