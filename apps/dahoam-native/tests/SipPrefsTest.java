package org.example.dahoam;
import org.json.*;
final class SipPrefsTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void rejected(JSONObject value, String message) throws Exception {
        boolean rejected=false;
        try {
            new SipPrefs(value);
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, message);
    }

    static void run() throws Exception {
        SipPrefs defaults=new SipPrefs(null);
        check(!defaults.enabled()&&defaults.accounts().length()==0, "SIP opt-in");
        JSONObject account=new JSONObject().put("enabled", true).put("domain", "sip.example.invalid").put("username", "panel")
                .put("password", "example-only").put("transport", "TLS").put("port", 5061);
        JSONObject value=new JSONObject().put("enabled", true).put("accounts", new JSONArray().put(account))
                .put("trusted_peers", "sip:door@192.0.2.10\nsip:gate@example.invalid:5060").put("auto_answer", true)
                .put("encryption", "srtp").put("door_dtmf", "*12#");
        SipPrefs prefs=new SipPrefs(value);
        JSONObject edit=SipEditor.view(prefs,"revision");
        check(!edit.toString().contains("example-only")&&!edit.has("door_dtmf")&&!edit.has("trusted_peers"),"Private fields omitted");
        for (int i=0;i<2;i++) edit.getJSONArray("accounts").getJSONObject(i).put("password","").put("clear_password",false);
        JSONObject row=edit.getJSONArray("accounts").getJSONObject(0);
        row.put("name","Hall");
        SipPrefs saved=SipEditor.apply(prefs,edit);
        check(saved.accounts().getJSONObject(0).getString("password").equals("example-only")
                &&saved.data.getString("door_dtmf").equals("*12#"),"Retain secrets on edit");
        row.put("domain","other.example.invalid");
        try {
            SipEditor.apply(prefs,edit);
            throw new AssertionError("Never redirect a stored password");
        } catch (JSONException expected) { check("password".equals(expected.getMessage()),"Require new credentials"); }
        row.put("clear_password",true);
        check(SipEditor.apply(prefs,edit).accounts().getJSONObject(0).getString("password").isEmpty(),"Clear password");
        value.put("enabled", false);
        check(prefs.enabled(), "Detached configuration");
        check(prefs.trusted("sip:door@192.0.2.10")&&!prefs.trusted("sip:door@192.0.2.10.attacker.invalid"), "Exact caller allowlist");
        check(!prefs.trusted("sip:other@192.0.2.10"), "No host-only caller match");
        check(SipPrefs.target("sip:100@192.0.2.10:5060")&&SipPrefs.target("sips:door@example.invalid:5061"), "Bounded SIP targets");
        for (String invalid:new String[]{"tel:100", "sip:a@host;method=BYE", "sip:a@host\r\nInjected:x", "sip:a:b@host", "sip:a@host:0", "sip:a@host:65536", "http://example.invalid", "sip:a@host?header=value"}) check(!SipPrefs.target(invalid), "Reject malformed / injected target");
        rejected(new JSONObject().put("auto_answer", true), "Automatic answer requires explicit peers");
        rejected(new JSONObject().put("local_port", 80), "Privileged local ports rejected");
        rejected(new JSONObject().put("local_port", 5060.5), "Fractional ports rejected");
        rejected(new JSONObject().put("ring_seconds", 121), "Bounded ring timeout");
        rejected(new JSONObject().put("stun", "host:bad"), "Bounded STUN endpoint");
        rejected(new JSONObject().put("door_dtmf", "123,456"), "No DTMF escape sequences");
        rejected(new JSONObject().put("accounts", new JSONArray().put(account).put(account).put(account)), "At most two accounts");
        rejected(new JSONObject().put("accounts", new JSONArray().put(new JSONObject(account.toString()).put("domain", "host\nInjected"))),
                "Registrar injection rejected");
    }
}
