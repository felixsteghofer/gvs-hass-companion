package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import android.util.Base64;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import okhttp3.*;

/** Native HA login-flow client. Password and MFA values never enter storage/logs. */
final class NativeLogin {
    private final Activity activity;
    private final Ha ha;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .build();
    private Dialog dialog;
    private LinearLayout body;
    private String flow, verifier, challenge;
    private volatile boolean cancelled;
    private final List<EditText> secretFields=new ArrayList<>();
    NativeLogin(Activity a, Ha h) {
        activity=a;
        ha=h;
    }

    void start() {
        try {
            byte[] b=new byte[32];
            new SecureRandom().nextBytes(b);
            verifier=Base64.encodeToString(b, Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
            challenge=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")),
                    Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
        } catch (Exception e) {
            ha.message("Anmeldung konnte nicht gestartet werden");
            return;
        }
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog=new Dialog(activity);
        body=new LinearLayout(activity);
        body.setOrientation(1);
        int pad=Widgets.dp(activity, 28);
        body.setPadding(pad, pad, pad, pad);
        body.setBackgroundColor(Widgets.PANEL);
        ScrollView scroll=new ScrollView(activity);
        scroll.addView(body);
        dialog.setContentView(scroll);
        dialog.setTitle("Home Assistant · Anmelden");
        dialog.setOnDismissListener(d->cancel());
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setLayout(Widgets.dp(activity, 680), -2);
        waiting("Anmeldeanbieter werden geladen …");
        worker.execute(()->{
            try {
                Object result=request("/auth/providers", null);
                JSONArray providers=result instanceof JSONArray?(JSONArray) result:((JSONObject) result).getJSONArray("providers");
                ui.post(()->providers(providers));
            } catch (Exception e) {
                fail("Home Assistant konnte nicht erreicht werden");
            }
        });
    }

    private Object request(String path, JSONObject payload) throws Exception {
        Request.Builder b=new Request.Builder().url(ha.server()+path);
        if (payload!=null) b.post(RequestBody.create(MediaType.parse("application/json"), payload.toString()));
        try (Response r=http.newCall(b.build()).execute()) {
            if (!r.isSuccessful()) throw new IOException("Login HTTP "+r.code());
            String text=r.body().string();
            return text.trim().startsWith("[")?new JSONArray(text):new JSONObject(text);
        }
    }

    private void header(String title) {
        body.removeAllViews();
        LinearLayout row=Widgets.row(activity);
        row.addView(Icons.view(activity, "ha", Widgets.CYAN, 44, true));
        LinearLayout labels=Widgets.column(activity);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin=Widgets.dp(activity, 14);
        row.addView(labels, p);
        labels.addView(Widgets.text(activity, title, 20, Widgets.TEXT));
        Widgets.gap(labels, 7);
        labels.addView(Widgets.text(activity, ha.server(), 12, Widgets.MUTED));
        body.addView(row);
        Widgets.gap(body, 24);
    }

    private void waiting(String text) {
        header("Home Assistant");
        body.addView(Widgets.text(activity, text, 16, Widgets.TEXT));
        body.addView(new ProgressBar(activity));
    }

    private void providers(JSONArray providers) {
        if (cancelled) return;
        header("Anbieter auswählen");
        body.addView(Widgets.text(activity, "Wähle die Anmeldung deines Home-Assistant-Servers.", 13, Widgets.MUTED));
        Widgets.gap(body, 16);
        boolean supported=false;
        for (int i=0;i<providers.length();i++) {
            JSONObject p=providers.optJSONObject(i);
            String type=p.optString("type");
            if (!Arrays.asList("homeassistant", "command_line").contains(type)) continue;
            supported=true;
            TextView b=Widgets.button(activity, p.optString("name", type), ()->begin(p));
            body.addView(b);
        }
        if (!supported) body.addView(Widgets.text(activity, "Für diesen HA-Anbieter ist noch kein nativer Anmeldedialog implementiert.",
                15, Widgets.MUTED));
        body.addView(Widgets.button(activity, "Abbrechen", ()->dialog.dismiss()));
    }

    private void begin(JSONObject provider) {
        waiting("Anmeldung wird vorbereitet …");
        worker.execute(()->{
            try {
                JSONObject data=new JSONObject().put("client_id", Ha.CLIENT).put("redirect_uri", Ha.REDIRECT)
                        .put("handler", new JSONArray().put(provider.getString("type"))
                        .put(provider.isNull("id")?JSONObject.NULL:provider.get("id"))).put("code_challenge", challenge)
                        .put("code_challenge_method", "S256");
                JSONObject step=(JSONObject) request("/auth/login_flow", data);
                ui.post(()->step(step));
            } catch (Exception e) {
                fail("Anmeldevorgang konnte nicht gestartet werden");
            }
        });
    }

    private void step(JSONObject step) {
        if (cancelled) return;
        String type=step.optString("type");
        if (type.equals("create_entry")) {
            String code=step.optString("result");
            if (code.isEmpty()) {
                fail("Anmeldecode fehlt");
                return;
            }
            String proof=verifier;
            ha.completeLogin(code, proof);
            flow=null;
            dialog.dismiss();
            return;
        }
        if (!type.equals("form")) {
            fail("Dieser Anmeldeschritt wird noch nicht unterstützt: "+type);
            return;
        }
        flow=step.optString("flow_id");
        secretFields.clear();
        header(step.optString("step_id").equals("mfa")?"Zwei-Faktor-Anmeldung":"Bei Home Assistant anmelden");
        body.addView(Widgets.text(activity, "Zugangsdaten werden nur an deinen angegebenen HA-Server gesendet und nicht gespeichert.", 12,
                Widgets.MUTED));
        JSONObject errors=step.optJSONObject("errors");
        if (errors!=null
                &&errors.length()>0) body.addView(Widgets.text(activity, "Anmeldung nicht akzeptiert. Bitte Eingaben prüfen.", 14,
                0xffb34f31));
        JSONArray schema=step.optJSONArray("data_schema");
        if (schema==null) {
            fail("Anmeldeschema fehlt");
            return;
        }
        Widgets.gap(body, 20);
        final Map<String, View> inputs=new LinkedHashMap<>();
        final Map<String, JSONArray> choices=new HashMap<>();
        for (int i=0;i<schema.length();i++) {
            JSONObject field=schema.optJSONObject(i);
            String name=field.optString("name");
            String kind=field.optString("type");
            String title=name.equals("username")?"Benutzername":name.equals("password")?"Passwort":name.equals("code")?"Bestätigungscode":name;
            body.addView(Widgets.text(activity, title, 13, Widgets.MUTED));
            if (kind.equals("string")||kind.equals("integer")) {
                EditText e=new EditText(activity);
                e.setSingleLine(true);
                e.setTextSize(20);
                e.setTextColor(Widgets.TEXT);
                e.setPadding(Widgets.dp(activity, 14), Widgets.dp(activity, 12), Widgets.dp(activity, 14), Widgets.dp(activity, 12));
                e.setBackground(Widgets.outline(Widgets.BG, Widgets.dp(activity, 10)));
                boolean secret=name.toLowerCase(Locale.ROOT).contains("password")||name.equals("code");
                e.setInputType(secret?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD
                        :InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
                if (secret) secretFields.add(e);
                Widgets.gap(body, 6);
                body.addView(e, new LinearLayout.LayoutParams(-1, Widgets.dp(activity, 50)));
                Widgets.gap(body, 18);
                inputs.put(name, e);
            }
            else if (kind.equals("select")) {
                JSONArray options=field.optJSONArray("options");
                if (options==null) {
                    fail("Anmeldeauswahl nicht unterstützt");
                    return;
                }
                Spinner spinner=new Spinner(activity);
                List<String> labels=new ArrayList<>();
                for (int j=0;j<options.length();j++) {
                    Object option=options.opt(j);
                    labels.add(option instanceof JSONArray?((JSONArray) option).optString(1):String.valueOf(option));
                }
                spinner.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, labels));
                body.addView(spinner);
                inputs.put(name, spinner);
                choices.put(name, options);
            }
            else {
                fail("Anmeldefeld benötigt eine Erweiterung: "+name);
                return;
            }
        }
        body.addView(Widgets.primary(activity, "Anmelden", ()->{
            JSONObject data=new JSONObject();
            try {
                data.put("client_id", Ha.CLIENT);
                for (Map.Entry<String, View> e:inputs.entrySet()) {
                    if (e.getValue() instanceof EditText) data.put(e.getKey(), ((EditText) e.getValue()).getText().toString());
                    else {
                        Object option=choices.get(e.getKey()).get(((Spinner) e.getValue()).getSelectedItemPosition());
                        data.put(e.getKey(), option instanceof JSONArray?((JSONArray) option).get(0):option);
                    }
                }
                for (EditText e:secretFields) e.setText("");
                String currentFlow=flow;
                waiting("Anmeldung wird geprüft …");
                worker.execute(()->{
                    try {
                        JSONObject next=(JSONObject) request("/auth/login_flow/"+currentFlow, data);
                        ui.post(()->step(next));
                    } catch (Exception ex) {
                        fail("Anmeldung fehlgeschlagen; bitte neu starten");
                    } finally {
                        Iterator<String> keys=data.keys();
                        while (keys.hasNext()) {
                            keys.next();
                            keys.remove();
                        }
                    }
                });
            } catch (Exception e) {
                fail("Eingaben konnten nicht verarbeitet werden");
            }
        }));
        body.addView(Widgets.button(activity, "Abbrechen", ()->dialog.dismiss()));
    }

    private void fail(String text) {
        ui.post(()->{
            if (cancelled) return;
            header("Anmeldung nicht möglich");
            ha.status("error", text);
            for (EditText e:secretFields) e.setText("");
            secretFields.clear();
            body.addView(Widgets.text(activity, text, 16, Widgets.TEXT));
            body.addView(Widgets.button(activity, "Schließen", ()->dialog.dismiss()));
        });
    }

    private void cancel() {
        if (cancelled) return;
        cancelled=true;
        ha.loginCancelled();
        for (EditText e:secretFields) e.setText("");
        secretFields.clear();
        verifier=null;
        challenge=null;
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String current=flow;
        flow=null;
        if (current!=null) worker.execute(()->{
            try (Response r=http.newCall(new Request.Builder().url(ha.server()+"/auth/login_flow/"+current).delete().build())
                    .execute()) {} catch (Exception ignored) {
                Logs.ignored("NativeLogin.cancel", ignored);
            }
        });
        worker.shutdown();
    }
}
