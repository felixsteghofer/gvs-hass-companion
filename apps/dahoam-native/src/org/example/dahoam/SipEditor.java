package org.example.dahoam;

import org.json.*;

/** Server settings only. Caller rules, door codes and media preferences stay local. */
final class SipEditor {
    private static final String[] TEXT={"name","domain","username","auth_user","realm","proxy"};
    private static final String[] IDENTITY={"domain","port","proxy","transport","username","auth_user","realm"};

    static JSONObject view(SipPrefs prefs, String revision) throws JSONException {
        JSONObject p=prefs.data;
        JSONArray accounts=new JSONArray();
        for (int i=0;i<2;i++) {
            JSONObject a=prefs.accounts().optJSONObject(i);
            if (a==null) a=new JSONObject();
            JSONObject row=new JSONObject().put("enabled",a.optBoolean("enabled")).put("register",a.optBoolean("register",true))
                    .put("port",a.optInt("port",5060)).put("expires",a.optInt("expires",600))
                    .put("transport",a.optString("transport","UDP")).put("has_password",!a.optString("password").isEmpty());
            for (String key:TEXT) row.put(key,a.optString(key));
            accounts.put(row);
        }
        return new JSONObject().put("revision",revision).put("enabled",prefs.enabled()).put("accounts",accounts)
                .put("local_port",p.optInt("local_port",5060)).put("local_tls_port",p.optInt("local_tls_port",5061))
                .put("ice",p.optBoolean("ice")).put("stun",p.optString("stun"));
    }

    static SipPrefs apply(SipPrefs prefs, JSONObject config) throws JSONException {
        JSONObject p=new JSONObject(prefs.data.toString());
        JSONObject current=view(prefs,config.getString("revision"));
        JSONArray rows=config.getJSONArray("accounts"), accounts=new JSONArray();
        if (rows.length()!=2) throw new JSONException("invalid");
        boolean active=false;
        for (int i=0;i<2;i++) {
            JSONObject row=rows.getJSONObject(i), old=current.getJSONArray("accounts").getJSONObject(i);
            String password=row.getString("password");
            if (row.getBoolean("clear_password")) {
                if (!password.isEmpty()) throw new JSONException("invalid");
            } else if (password.isEmpty()&&old.getBoolean("has_password")) {
                for (String key:IDENTITY) if (!old.get(key).equals(row.get(key))) throw new JSONException("password");
                password=prefs.accounts().getJSONObject(i).getString("password");
            }
            JSONObject a=new JSONObject().put("enabled",row.getBoolean("enabled")).put("register",row.getBoolean("register"))
                    .put("port",row.get("port")).put("expires",row.get("expires"))
                    .put("transport",row.getString("transport")).put("password",password);
            for (String key:TEXT) a.put(key,row.getString(key));
            accounts.put(a);
            active|=a.getBoolean("enabled");
        }
        if (config.getBoolean("enabled")&&!active) throw new JSONException("account");
        return new SipPrefs(p.put("accounts",accounts).put("enabled",config.getBoolean("enabled"))
                .put("local_port",config.get("local_port")).put("local_tls_port",config.get("local_tls_port"))
                .put("ice",config.getBoolean("ice")).put("stun",config.getString("stun")));
    }
}
