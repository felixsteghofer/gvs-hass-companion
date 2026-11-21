package org.example.dahoam;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/** SIP settings use separate encrypted persistence, never the dashboard Store. */
final class SipSettings {
    static final int MICROPHONE=80;
    static void append(Activity a, LinearLayout content, Runnable refreshed) {
        LinearLayout panel=card(a);
        panel.addView(text(a, "SIP & Türsprechanlage", 24, TEXT));
        appendSettingsCard(content, panel);
        gap(panel, 12);
        TextView status=text(a, SipService.state(), 16, CYAN);
        panel.addView(status);
        SipPrefs prefs;
        try {
            prefs=new SipStore(a).load();
        } catch (Exception error) {
            panel.addView(text(a, "Gespeicherte SIP-Einstellungen können nicht entschlüsselt werden.", 16, TEXT));
            return;
        }
        gap(panel, 12);
        if (SipService.test(a)) panel.addView(text(a, "Testmodus · Registrierung, Anrufe, Mikrofon und DTMF sind gesperrt.", 14, AMBER));
        CheckBox enabled=check(a, panel, "SIP aktivieren", prefs.enabled());
        TextView permission=button(a,
                "Mikrofonberechtigung erteilen", ()->a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE));
        permission.setVisibility(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED?View.GONE
                :View.VISIBLE);
        panel.addView(permission);
        settingsSection(panel, "SIP-Konten");
        LinearLayout accounts=column(a);
        TextView[] accountStates=new TextView[2];
        String[] accountNames=new String[2];
        for (int i=0;i<2;i++) {
            final int index=i;
            JSONObject account=prefs.accounts().optJSONObject(i);
            accountNames[i]=account==null?"Nicht eingerichtet":account.optString("name", "Konto "+(i+1));
            LinearLayout line=row(a);
            TextView state=text(a, "Konto "+(i+1)+" · "+accountNames[i]+" · "+SipService.registrations[i], 15, TEXT);
            accountStates[i]=state;
            line.addView(state, new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(button(a, "Konto "+(i+1)+" einrichten", ()->editAccount(a, index, refreshed)));
            accounts.addView(line);
            gap(accounts, 8);
        }
        panel.addView(accounts);
        LinearLayout options=column(a);
        panel.addView(options);
        settingsSection(options, "Verbindung & Klingeln");
        LinearLayout ports=row(a);
        ports.setGravity(Gravity.TOP);
        LinearLayout[] fields=new LinearLayout[3];
        for (int i=0;i<fields.length;i++) {
            fields[i]=column(a);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin=dp(a, i==2?0:16);
            ports.addView(fields[i], lp);
        }
        options.addView(ports);
        EditText local=number(a, fields[0], "Lokaler SIP-Port", prefs.data.optInt("local_port", 5060));
        EditText tlsLocal=number(a, fields[1], "Lokaler TLS-Port", prefs.data.optInt("local_tls_port", 5061));
        EditText timeout=number(a, fields[2], "Klingeldauer (Sekunden)", prefs.data.optInt("ring_seconds", 30));
        SeekBar ringing=volume(a, options, "SIP-Klingellautstärke", prefs.data.optInt("ring_volume", 60));
        SeekBar speech=volume(a, options, "Gesprächslautstärke", prefs.data.optInt("call_volume", 70));
        settingsSection(options, "Audio & Video");
        CheckBox echo=check(a, options, "Echounterdrückung", prefs.data.optBoolean("echo_cancel", true));
        CheckBox video=check(a, options, "Video der Gegenstelle empfangen", prefs.data.optBoolean("video", true));
        options.addView(text(a, "Die eigene Kamera bleibt ausgeschaltet.", 13,
                MUTED));
        CheckBox early=check(a, options, "Kameravorschau vor dem Annehmen (Early Media)", prefs.data.optBoolean("early_media"));
        options.addView(text(a,
                "Das Mikrofon bleibt bis zum Annehmen ausgeschaltet.",
                13, MUTED));
        Spinner codec=select(a, options, "Bevorzugter Audiocodec", Arrays.asList("PCMA", "PCMU", "opus", "G722"),
                prefs.data.optString("codec", "PCMA"));
        Spinner encryption=select(a, options, "Medienverschlüsselung", Arrays.asList("none", "srtp"),
                prefs.data.optString("encryption", "none"));
        options.addView(text(a,
                "none = unverschlüsseltes RTP; srtp = SRTP erforderlich. TLS für SIP wird pro Konto eingestellt; Zertifikate werden geprüft.",
                13, MUTED));
        settingsSection(options, "Netzwerk & Sicherheit");
        EditText stun=field(a, options, "STUN-Server (optional, host:port)", prefs.data.optString("stun", ""), false);
        CheckBox ice=check(a, options, "ICE für NAT-Durchquerung", prefs.data.optBoolean("ice"));
        settingsSection(options, "Annahme & Türöffner");
        CheckBox only=check(a, options, "Nur Anrufe erlaubter Gegenstellen annehmen", prefs.data.optBoolean("trusted_only"));
        EditText peers=field(a, options, "Erlaubte SIP-Adressen (eine pro Zeile)", prefs.data.optString("trusted_peers", ""), false);
        peers.setSingleLine(false);
        peers.setMinLines(2);
        CheckBox auto=check(a, options, "Anrufe erlaubter Gegenstellen automatisch annehmen", prefs.data.optBoolean("auto_answer"));
        options.addView(text(a,
                "Automatische Annahme schaltet das Mikrofon nach einer Sekunde ein. SIP-Absenderadressen im lokalen Netz sind kein Identitätsnachweis.",
                13, MUTED));
        CheckBox info=check(a, options, "DTMF über SIP INFO (sonst RFC 4733 / RTP)", prefs.data.optBoolean("dtmf_info"));
        EditText door=field(a, options, "DTMF-Folge für Türöffner (optional)", prefs.data.optString("door_dtmf", ""), false);
        gap(panel, 20);
        panel.addView(primary(a, "SIP-Einstellungen speichern", ()->{
            try {
                JSONObject value=new JSONObject(prefs.data.toString());
                value.put("enabled", enabled.isChecked()).put("local_port", integer(local)).put("local_tls_port", integer(tlsLocal))
                        .put("ring_seconds", integer(timeout)).put("ring_volume", ringing.getProgress())
                        .put("call_volume", speech.getProgress()).put("echo_cancel", echo.isChecked()).put("video", video.isChecked())
                        .put("early_media", early.isChecked()).put("codec", codec.getSelectedItem().toString())
                        .put("encryption", encryption.getSelectedItem().toString()).put("stun", value(stun)).put("ice", ice.isChecked())
                        .put("trusted_only", only.isChecked()).put("trusted_peers", value(peers)).put("auto_answer", auto.isChecked())
                        .put("dtmf_info", info.isChecked()).put("door_dtmf", value(door));
                SipPrefs next=new SipPrefs(value);
                if (next.enabled()) {
                    boolean has=false;
                    for (int i=0;i<next.accounts().length();i++) has|=next.accounts().getJSONObject(i).optBoolean("enabled");
                    if (!has) throw new JSONException("Mindestens ein SIP-Konto aktivieren");
                    if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                        a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
                        return;
                    }
                }
                save(a, next, refreshed);
            } catch (Exception invalid) {
                Feedback.show(a, invalid instanceof JSONException?invalid.getMessage()
                        :"SIP-Einstellungen konnten nicht gespeichert werden");
            }
        }));
        panel.addView(text(a,
                "Speichern beendet ein laufendes Gespräch.",
                13, MUTED));
        panel.addView(button(a, "Neu verbinden", ()->{
            SipService.sync(a);
            refreshed.run();
        }));
        panel.addView(button(a, "Anruf starten", ()->dial(a, prefs)));
        AccessCallSettings.append(a, content, refreshed);
        final android.os.Handler handler=new android.os.Handler();
        Runnable poll=new Runnable() {
            public void run() {
                if (a.isDestroyed()||!status.isAttachedToWindow()) return;
                update(status, SipService.state());
                permission.setVisibility(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
                        ?View.GONE:View.VISIBLE);
                for (int i=0;i<2;i++) update(accountStates[i], "Konto "+(i+1)+" · "+accountNames[i]+" · "+SipService.registrations[i]);
                handler.postDelayed(this, 1000);
            }
        };
        status.post(poll);
    }

    private static void editAccount(Activity a, int index, Runnable refreshed) {
        try {
            SipPrefs old=new SipStore(a).load();
            JSONObject previous=old.accounts().optJSONObject(index);
            final JSONObject before=previous==null?new JSONObject():previous;
            LinearLayout form=column(a);
            form.setPadding(dp(a, 16), 0, dp(a, 16), 0);
            CheckBox enabled=check(a, form, "Konto aktivieren", before.optBoolean("enabled"));
            EditText name=field(a, form, "Kontoname / Anzeigename", before.optString("name", "Panel "+(index+1)), false);
            EditText domain=field(a, form, "SIP-Domain / Registrar", before.optString("domain", ""), false);
            EditText user=field(a, form, "SIP-Benutzer / Rufnummer", before.optString("username", ""), false);
            EditText auth=field(a, form, "Authentifizierungsname (optional)", before.optString("auth_user", ""), false);
            EditText password=field(a, form, before.optString("password", "").isEmpty()?"Passwort":"Passwort (leer = beibehalten)", "",
                    true);
            CheckBox clear=check(a, form, "Gespeichertes Passwort entfernen", false);
            EditText realm=field(a, form, "Authentifizierungsrealm (optional)", before.optString("realm", ""), false);
            Spinner transport=select(a, form, "Transport", Arrays.asList("UDP", "TCP", "TLS"), before.optString("transport", "UDP"));
            EditText port=number(a, form, "Registrar-Port (UDP/TCP meist 5060, TLS meist 5061)", before.optInt("port", 5060));
            EditText proxy=field(a, form, "Outbound-Proxy (optional, host:port)", before.optString("proxy", ""), false);
            CheckBox register=check(a, form, "Beim Registrar anmelden", before.optBoolean("register", true));

            EditText expires=number(a, form, "Registrierungsintervall (Sekunden)", before.optInt("expires", 600));
            ScrollView scroll=new ScrollView(a);
            scroll.addView(form);
            AlertDialog d=new AlertDialog.Builder(a).setTitle("SIP-Konto "+(index+1)).setView(scroll).setNegativeButton("Abbrechen", null)
                    .setPositiveButton("Speichern", null).create();
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            d.show();
            d.getWindow().setLayout(dp(a, 720), -1);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try {
                    SipPrefs latest=new SipStore(a).load();
                    JSONArray list=new JSONArray(latest.accounts().toString());
                    while (list.length()<=index) list.put(new JSONObject());
                    String pass=clear.isChecked()?"":password.getText().length()==0?before.optString("password", ""):password.getText()
                            .toString();
                    JSONObject account=new JSONObject().put("enabled", enabled.isChecked()).put("name", value(name))
                            .put("domain", value(domain)).put("username", value(user)).put("auth_user", value(auth)).put("password", pass)
                            .put("realm", value(realm)).put("transport", transport.getSelectedItem().toString()).put("port", integer(port))
                            .put("proxy", value(proxy)).put("register", register.isChecked()).put("expires", integer(expires));
                    list.put(index, account);
                    SipPrefs next=new SipPrefs(new JSONObject(latest.data.toString()).put("accounts", list));
                    d.dismiss();
                    save(a, next, refreshed);
                } catch (Exception invalid) {
                    Feedback.show(a, invalid instanceof JSONException?invalid.getMessage():"SIP-Konto konnte nicht gespeichert werden");
                }
            });
        } catch (Exception invalid) {
            android.util.Log.w("DahoamSip", "account_editor_failed="+invalid.getClass().getSimpleName());
            Feedback.show(a, "SIP-Konto konnte nicht geöffnet werden");
        }
    }

    private static void save(Activity a, SipPrefs prefs, Runnable refreshed) {
        new Thread(()->{
            boolean ok=false;
            try {
                new SipStore(a).save(prefs);
                ok=true;
            } catch (Exception ignored) {
                Logs.ignored("SipSettings.save", ignored);
            }
            final boolean result=ok;
            a.runOnUiThread(()->{
                if (a.isDestroyed()) return;
                if (result) {
                    SipService.sync(a);
                    refreshed.run();
                }
                if (!result) Feedback.show(a, "SIP-Einstellungen konnten nicht gespeichert werden");
            });
        }, "dahoam-sip-save").start();
    }

    private static void dial(Activity a, SipPrefs prefs) {
        LinearLayout form=column(a);
        EditText uri=field(a, form, "Zieladresse (sip:benutzer@host)", "", false);
        Spinner account=select(a, form, "Konto", Arrays.asList("Konto 1", "Konto 2"), "Konto 1");
        AlertDialog d=new AlertDialog.Builder(a).setTitle("SIP-Anruf").setView(form).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Anrufen", null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            SipService s=SipService.instance;
            if (s!=null&&s.dial(value(uri), account.getSelectedItemPosition())) d.dismiss();
            else Feedback.show(a, "SIP nicht bereit, Testmodus aktiv oder Zieladresse ungültig");
        });
    }

    private static void update(TextView view, String value) {
        if (!view.getText().toString().equals(value)) view.setText(value);
    }

    private static String value(EditText e) {
        return e.getText().toString().trim();
    }

    private static int integer(EditText e) throws JSONException {
        try {
            return Integer.parseInt(value(e));
        } catch (Exception invalid) {
            throw new JSONException("Gültige ganze Zahl eingeben");
        }
    }

    private static EditText field(Activity a, LinearLayout panel, String title, String value, boolean password) {
        settingsLabel(panel, title);
        EditText e=new EditText(a);
        e.setTextSize(20);
        e.setText(value);
        e.setSingleLine(true);
        e.setMinHeight(dp(a, 56));
        e.setContentDescription(title);
        e.setInputType(password?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD
                :InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        styleSettingsField(e);
        panel.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private static EditText number(Activity a, LinearLayout p, String title, int n) {
        EditText e=field(a, p, title, String.valueOf(n), false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    private static CheckBox check(Activity a, LinearLayout p, String title, boolean on) {
        CheckBox b=new CheckBox(a);
        b.setText(title);
        b.setTextColor(TEXT);
        b.setTextSize(19);
        b.setMinHeight(dp(a, 56));
        b.setChecked(on);
        p.addView(b);
        return b;
    }

    private static SeekBar volume(Activity a, LinearLayout p, String title, int value) {
        settingsLabel(p, title);
        SeekBar b=new SeekBar(a);
        b.setContentDescription(title);
        b.setMax(100);
        b.setProgress(value);
        b.setMinimumHeight(dp(a, 56));
        p.addView(b);
        return b;
    }

    private static Spinner select(Activity a, LinearLayout p, String title, List<String> choices, String value) {
        settingsLabel(p, title);
        Spinner s=new Spinner(a);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(a, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter);
        s.setSelection(Math.max(0, choices.indexOf(value)));
        s.setMinimumHeight(dp(a, 56));
        s.setContentDescription(title);
        p.addView(s, new LinearLayout.LayoutParams(-1, dp(a, 64)));
        return s;
    }
}
