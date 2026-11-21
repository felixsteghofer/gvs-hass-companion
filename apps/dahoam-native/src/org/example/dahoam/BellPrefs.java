package org.example.dahoam;
import org.json.*;

/** Saved local receive route; no Home Assistant entity or outbound KNX action. */
final class BellPrefs {
    final String uid, name, file, fingerprint, revision, profile, assetSha, assetName;
    final int address;
    final boolean enabled;
    final double volume;
    BellPrefs(JSONObject value) throws JSONException {
        JSONObject v=value==null?new JSONObject():value;
        uid=v.optString("uid");
        name=v.optString("name", "Klingel");
        file=v.optString("file");
        fingerprint=v.optString("fingerprint");
        address=v.optInt("address", -1);
        enabled=v.optBoolean("enabled");
        volume=v.optDouble("volume", .5);
        revision=v.optString("revision");
        profile=v.optString("profile");
        assetSha=v.optString("asset_sha256");
        assetName=v.optString("asset_name");
        if (!revision.matches("[a-f0-9]{64}|")||!assetSha.matches("[a-f0-9]{64}|")||profile.length()>128
                ||assetName.length()>160) throw new JSONException("Invalid remote bell metadata");
        if (!uid.isEmpty()&&!uid.matches("1\\.\\d{1,3}")||address < -1||address>65535||!Double.isFinite(volume)||volume<0||volume>1
                ||!file.isEmpty()&&!file.matches("bell-[a-f0-9]{32}\\.audio")||!fingerprint.isEmpty()
                &&!fingerprint.matches("[a-f0-9]{64}")) throw new JSONException("Invalid bell preferences");
        if (enabled&&(uid.isEmpty()||address<0||file.isEmpty()||fingerprint.isEmpty())) throw new JSONException("Incomplete bell route");
    }

    boolean matches(JSONObject channels, JSONObject object) {
        JSONObject c=channels==null?null:channels.optJSONObject(uid);
        if (c==null||object==null||!"2".equals(object.optString("ofun"))||!fingerprint.equals(c.optString("fingerprint"))) return false;
        JSONArray addresses=c.optJSONArray("receive_addresses");
        if (addresses!=null) for (int i=0;i<addresses.length();i++) if (addresses.optInt(i, -1)==address) return true;
        return false;
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("uid", uid).put("name", name).put("file", file).put("fingerprint", fingerprint).put("address", address)
                .put("enabled", enabled).put("volume", volume).put("revision", revision).put("profile", profile)
                .put("asset_sha256", assetSha).put("asset_name", assetName);
    }

    static String address(int value) {
        return value<0?"Nicht zugeordnet":(value>>11)+"/"+((value>>8)&7)+"/"+(value&255);
    }
}
