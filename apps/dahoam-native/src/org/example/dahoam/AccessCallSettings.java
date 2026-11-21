package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;

/** Optional KNX-to-Access action, separate from the local chime and SIP credentials. */
final class AccessCallSettings {
    static void append(Activity a, LinearLayout content, Runnable saved) {
        LinearLayout panel=card(a);
        panel.addView(text(a, "G3-Anruf durch KNX-Klingel", 20, TEXT));
        appendSettingsCard(content, panel);
        gap(panel, 12);
        AccessCallPrefs prefs;
        try {
            prefs=new AccessCallStore(a).load();
        } catch (Exception error) {
            panel.addView(text(a, "Access-Einstellungen können nicht entschlüsselt werden", 14, AMBER));
            return;
        }
        BellPrefs bell=AudioReceiverService.bell(a);
        panel.addView(text(a, prefs.enabled?"KNX-Anruf aktiviert":"KNX-Anruf ausgeschaltet", 16, TEXT));
        panel.addView(text(a,
                bell.uid.isEmpty()?"Klingeleingang unter KNX & Sicherung → KNX-Klingel zuordnen":bell.name+" · "+BellPrefs.address(bell.address),
                14, MUTED));
        panel.addView(text(a,
                "Beim Klingeln werden die in UniFi Access eingestellten Empfänger angerufen.",
                13, MUTED));
        TextView status=text(a, AccessCallController.status, 14, CYAN);
        panel.addView(status);
        Handler poll=new Handler(Looper.getMainLooper());
        status.post(new Runnable() {
            public void run() {
                if (a.isDestroyed()||!status.isAttachedToWindow()) return;
                if (!status.getText().toString().equals(AccessCallController.status)) status.setText(AccessCallController.status);
                poll.postDelayed(this, 1000);
            }
        });
        if (SipService.test(a)) panel.addView(text(a, "Testmodus · Access-Anrufe gesperrt", 14, AMBER));
        panel.addView(button(a, "Access-Verbindung einrichten", ()->edit(a, prefs, saved)));
        LinearLayout buttons=row(a);
        TextView check=button(a, "Verbindung prüfen", ()->request(a, prefs, false, saved));
        check.setEnabled(prefs.configured());
        buttons.addView(check);
        TextView ring=button(a, "Testanruf starten", ()->new AlertDialog.Builder(a).setTitle("G3-Türanruf starten?")
                .setMessage("Der G3 ruft seine konfigurierten Empfänger an, einschließlich eventuell eingerichteter Telefone.")
                .setNegativeButton("Abbrechen", null).setPositiveButton("Anruf starten", (d, w)->request(a, prefs, true, saved)).show());
        ring.setEnabled(prefs.configured()&&!SipService.test(a));
        buttons.addView(ring);
        panel.addView(buttons);
    }

    private static EditText field(Activity a, LinearLayout form, String label, String value, boolean secret) {
        settingsLabel(form, label);
        EditText e=new EditText(a);
        e.setSingleLine(true);
        e.setTextSize(19);
        e.setMinHeight(dp(a, 56));
        e.setContentDescription(label);
        e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_URI));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setText(value);
        styleSettingsField(e);
        form.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private static void edit(Activity a, AccessCallPrefs previous, Runnable saved) {
        LinearLayout form=column(a);
        form.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12));
        CheckBox enabled=new CheckBox(a);
        enabled.setText("G3 bei KNX-Klingel anrufen");
        enabled.setTextSize(19);
        enabled.setMinHeight(dp(a, 56));
        enabled.setChecked(previous.enabled);
        form.addView(enabled);
        EditText server=field(a, form, "Access-API-Adresse (https://host:12445)", previous.server, false);
        EditText reader=field(a, form, "Reader-ID", previous.reader, false);
        EditText token=field(a, form, "API-Token (leer = behalten)", "", true);
        form.addView(text(a,
                "Erforderliche Token-Berechtigungen: view:device und edit:device.",
                13, MUTED));
        CheckBox remove=new CheckBox(a);
        remove.setText("Gespeicherten API-Token entfernen");
        form.addView(remove);
        CheckBox sync=new CheckBox(a);
        sync.setText("Ablehnen am Panel beendet das G3-Klingeln überall");
        sync.setTextSize(18);
        sync.setMinHeight(dp(a, 56));
        sync.setChecked(previous.syncDecline);
        form.addView(sync);
        EditText sipPeer=field(a, form, "G3 SIP-Absender (sip:benutzer@host)", previous.sipPeer, false);
        form.addView(text(a,
                "Nur das ausdrückliche Ablehnen dieses SIP-Absenders beendet den G3-Türanruf. Annehmen und entfernte Anrufenden werden weiterhin von UniFi Access synchronisiert.",
                13, MUTED));
        EditText certificate=field(a, form, "TLS-Zertifikat SHA-256 (optional)", previous.certificate, false);
        form.addView(text(a,
                "Ohne Fingerabdruck gilt die normale Zertifikatsprüfung. Bei einem eigenen Zertifikat nur dessen vertrauenswürdig geprüften SHA-256-Fingerabdruck eintragen.",
                13, MUTED));
        EditText cooldown=field(a, form, "Anrufpause nach Tastendruck (Sekunden)", String.valueOf(previous.cooldown), false);
        cooldown.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(text(a,
                "3–120 Sekunden.", 13,
                MUTED));
        ScrollView scroll=new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("UniFi Access · KNX-Türanruf").setView(scroll)
                .setNegativeButton("Abbrechen", null).setPositiveButton("Speichern", null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getWindow()
                .setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels-dp(a, 48), dp(a, 1000)), a.getResources()
                .getDisplayMetrics().heightPixels-dp(a, 48));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String origin=AccessCallPrefs.origin(server.getText().toString().trim()), entered=token.getText().toString().trim();
                if (!origin.equals(previous.server)&&!previous.token.isEmpty()&&entered.isEmpty()
                        &&!remove.isChecked()) throw new JSONException("Bei geänderter Access-Adresse den API-Token neu eingeben");
                String secret=remove.isChecked()?"":entered.isEmpty()?previous.token:entered;
                AccessCallPrefs next=new AccessCallPrefs(new JSONObject().put("enabled", enabled.isChecked())
                        .put("sync_decline", sync.isChecked()).put("sip_peer", sipPeer.getText().toString().trim()).put("server", origin)
                        .put("reader", reader.getText().toString().trim()).put("token", secret)
                        .put("certificate", certificate.getText().toString().trim())
                        .put("cooldown", Integer.parseInt(cooldown.getText().toString().trim())));
                BellPrefs route=AudioReceiverService.bell(a);
                if (next.enabled
                        &&(route.uid.isEmpty()||route.address<0
                        ||route.fingerprint.isEmpty())) throw new JSONException("Zuerst den KNX-Klingeleingang zuordnen");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                new Thread(()->{
                    boolean ok=false;
                    try {
                        new AccessCallStore(a).save(next);
                        ok=true;
                    } catch (Exception ignored) {
                        Logs.ignored("AccessCallSettings.edit", ignored);
                    }
                    boolean done=ok;
                    a.runOnUiThread(()->{
                        if (a.isDestroyed()) return;
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        if (done) {
                            token.setText("");
                            dialog.dismiss();
                            saved.run();
                        }
                        if (!done) Feedback.show(a, "Access-Einstellungen konnten nicht gespeichert werden");
                    });
                }, "dahoam-access-save").start();
            } catch (Exception invalid) {
                Feedback.show(a, invalid instanceof JSONException?invalid.getMessage():"Anrufpause als ganze Zahl eingeben");
            }
        });
    }

    private static synchronized boolean begin() {
        if (checking) return false;
        checking=true;
        return true;
    }

    private static boolean checking;
    private static void request(Activity a, AccessCallPrefs prefs, boolean ring, Runnable saved) {
        if (!begin()) return;
        if (ring&&(SipService.test(a)||SipService.instance!=null&&!SipService.instance.key().isEmpty())) {
            checking=false;
            Feedback.show(a, "Testmodus oder SIP-Anruf aktiv");
            return;
        }
        new Thread(()->{
            String result;
            try {
                result=new AccessCallClient(prefs).execute(ring, ()->!a.isDestroyed()&&(!ring||!SipService.test(a))&&current(a, prefs));
            } catch (javax.net.ssl.SSLException failure) {
                result="TLS-Zertifikat nicht bestätigt (Fingerabdruck prüfen)";
            } catch (Exception failure) {
                result="Access nicht erreichbar · kein automatischer Wiederholungsversuch";
            }
            String message=result;
            AccessCallController.status=result;
            synchronized (AccessCallSettings.class) {
                checking=false;
            }
            a.runOnUiThread(()->{
                if (!a.isDestroyed()) {
                    Feedback.show(a, message);
                    saved.run();
                }
            });
        }, "dahoam-access-check").start();
    }

    private static boolean current(Activity a, AccessCallPrefs expected) {
        try {
            return new AccessCallStore(a).load().json().toString().equals(expected.json().toString());
        } catch (Exception error) {
            return false;
        }
    }
}
