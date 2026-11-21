package org.example.dahoam;
import android.app.*;
import android.content.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.io.*;
import static org.example.dahoam.Widgets.*;

/** Existing local bell assignment and companion setup guidance; no file picker. */
final class BellSettings {
    static void append(Activity activity, LinearLayout content, Config config, Knx knx, Runnable saved) {
        BellPrefs prefs=AudioReceiverService.bell(activity);
        LinearLayout panel=card(activity);
        panel.addView(text(activity, "KNX-Klingel", 20, TEXT));
        gap(panel, 8);
        panel.addView(text(activity,
                prefs.uid.isEmpty()?"Noch nicht zugeordnet":prefs.name+" · "+BellPrefs.address(prefs.address)+" · "+(prefs.enabled
                ?"Ton aktiv":"Ton aus"), 16, TEXT));
        boolean valid=prefs.matches(config.data.optJSONObject("knx_channels"), knx.metadata(prefs.uid));
        if (prefs.enabled&&!valid) panel.addView(text(activity, "ETS-Empfangszuordnung geändert oder fehlt · Klingel gesperrt", 13, MUTED));
        gap(panel, 10);
        panel.addView(text(activity, prefs.file.isEmpty()?"Keine lokale Audiodatei":new File(activity.getFilesDir(), prefs.file)
                .isFile()?"Audiodatei lokal gespeichert":"Audiodatei fehlt auf diesem Panel", 13, MUTED));
        panel.addView(text(activity,
                "Klingelton in Home Assistant auf der Panel-Seite unter Doorbell auswählen.",
                13, MUTED));
        if (!prefs.revision.isEmpty()
                &&prefs.profile.equals(activity.getSharedPreferences("ha", 0).getString("profile_id", ""))) panel.addView(text(activity,
                "Klingel wird über Home Assistant verwaltet · "+prefs.assetName, 13, MUTED));
        else panel.addView(button(activity, "Klingel zuordnen", ()->edit(activity, config, knx, saved)));
        appendSettingsCard(content, panel);
    }

    private static void edit(Activity activity, Config config, Knx knx, Runnable saved) {
        try {
            BellPrefs previous=AudioReceiverService.bell(activity);
            JSONObject channels=config.data.optJSONObject("knx_channels");
            List<String> labels=new ArrayList<>(), uids=new ArrayList<>(), names=new ArrayList<>(), prints=new ArrayList<>();
            List<Integer> addresses=new ArrayList<>();
            labels.add("Nicht zugeordnet");
            uids.add("");
            names.add("Klingel");
            prints.add("");
            addresses.add(-1);
            int chosen=0;
            if (channels!=null) {
                Iterator<String> keys=channels.keys();
                while (keys.hasNext()) {
                    String uid=keys.next();
                    JSONObject c=channels.getJSONObject(uid);
                    if (!"2".equals(knx.metadata(uid).optString("ofun"))) continue;
                    JSONArray receiving=c.getJSONArray("receive_addresses");
                    for (int i=0;i<receiving.length();i++) {
                        int address=receiving.getInt(i);
                        labels.add(c.optString("name", uid)+" · "+BellPrefs.address(address));
                        uids.add(uid);
                        names.add(c.optString("name", "Klingel"));
                        prints.add(c.getString("fingerprint"));
                        addresses.add(address);
                        if (uid.equals(previous.uid)&&address==previous.address) chosen=labels.size()-1;
                    }
                }
            }
            LinearLayout form=column(activity);
            form.setPadding(dp(activity, 24), dp(activity, 12), dp(activity, 24), dp(activity, 12));
            form.addView(text(activity, "ETS-Empfangsobjekt (Switch, status · 1 Bit)", 14, TEXT));
            Spinner route=new Spinner(activity);
            ArrayAdapter<String> adapter=new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            route.setAdapter(adapter);
            route.setSelection(chosen);
            route.setMinimumHeight(dp(activity, 56));
            form.addView(route, new LinearLayout.LayoutParams(-1, dp(activity, 64)));
            gap(form, 12);
            route.setContentDescription("KNX-Klingeleingang");
            CheckBox enable=new CheckBox(activity);
            enable.setText("Lokalen Klingelton aktivieren");
            enable.setMinHeight(dp(activity, 56));
            enable.setTextSize(18);
            enable.setChecked(previous.enabled);
            form.addView(enable);
            form.addView(text(activity, "Klingellautstärke", 14, TEXT));
            SeekBar volume=new SeekBar(activity);
            volume.setMinimumHeight(dp(activity, 56));
            volume.setMax(100);
            volume.setProgress((int) Math.round(previous.volume*100));
            volume.setContentDescription("Klingellautstärke");
            form.addView(volume);
            if (labels.size()==1) form.addView(text(activity,
                    "Keine passende ETS-Empfangszuordnung gefunden. Aktuelles ETS-Projekt in HA importieren und Panel synchronisieren.",
                    13, MUTED));
            ScrollView scroll=new ScrollView(activity);
            scroll.addView(form);
            AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Lokale KNX-Klingel").setView(scroll)
                    .setNegativeButton("Abbrechen", null).setPositiveButton("Speichern", null).create();
            dialog.show();
            dialog.getWindow()
                    .setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels-dp(activity, 48), dp(activity, 720)), -2);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try {
                    int index=route.getSelectedItemPosition();
                    JSONObject value=previous.json().put("uid", uids.get(index)).put("name", names.get(index))
                            .put("address", addresses.get(index)).put("fingerprint", prints.get(index)).put("enabled", enable.isChecked())
                            .put("volume", volume.getProgress()/100.0);
                    BellPrefs next=new BellPrefs(value);
                    if (next.enabled&&!new File(activity.getFilesDir(), next.file).isFile()) throw new IOException();
                    if (!AudioReceiverService.bell(activity).revision.equals(previous.revision)) throw new IOException();
                    AudioReceiverService.saveBell(activity, next);
                    dialog.dismiss();
                    saved.run();
                } catch (Exception invalid) {
                    Feedback.show(activity, "Empfangsobjekt und lokale Audiodatei erforderlich");
                }
            });
        } catch (Exception invalid) {
            Feedback.show(activity, "Klingelzuordnung konnte nicht geöffnet werden");
        }
    }
}
