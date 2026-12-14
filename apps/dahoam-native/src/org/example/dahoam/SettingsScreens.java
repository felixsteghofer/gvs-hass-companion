package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

import static org.example.dahoam.Widgets.*;

/** Settings pages, forms, rooms/floors editing and GVS default-app handling. */
abstract class SettingsScreens extends HardwareScreens {
    void applyAppTheme() {
        applyScale();
        Widgets.theme(appearance.dark());
        int style=getResources().getIdentifier(appearance.dark()?"DahoamDark":"DahoamLight", "style", getPackageName());
        if (style!=0) setTheme(style);
    }

    /**
     * Draw with a larger density than the panel reports (160 for a ~224 dpi screen), so dp and sp come out at their
     * intended physical size. Without configChanges every system change recreates the activity, which applies it again.
     */
    @SuppressWarnings("deprecation")
    void applyScale() {
        android.content.res.Resources resources=getResources();
        android.content.res.Configuration next=new android.content.res.Configuration(resources.getConfiguration());
        next.densityDpi=Math.round(android.util.DisplayMetrics.DENSITY_DEVICE_STABLE*appearance.scale()/100f);
        if (next.densityDpi!=resources.getDisplayMetrics().densityDpi) resources.updateConfiguration(next, resources.getDisplayMetrics());
    }

    /** Rebuild the shell after a theme or scale change so every view picks up the new tokens and sizes. */
    void rebuildShell() {
        applyAppTheme();
        root=null;
        navigationItems.clear();
        activeNav="";
        render();
    }

    private void appearanceSettings() {
        content.addView(button(this, "Datum & Uhrzeit", this::editClock));
        gap(content, 16);
        LinearLayout panel=card(this);
        panel.addView(heading("sun", "Darstellung", "", CYAN));
        gap(panel, 18);
        CheckBox mode=new CheckBox(this);
        mode.setText("Dunkles Design");
        mode.setTextSize(20);
        mode.setMinHeight(dp(this, 56));
        mode.setChecked(appearance.dark());
        mode.setOnCheckedChangeListener((button, checked)->{
            if (appearance.dark()==checked) return;
            appearance.dark(checked);
            reportSettingsSoon();
            rebuildShell();
        });
        panel.addView(mode);
        settingsLabel(panel, "Größe der Bedienelemente");
        LinearLayout sizes=row(this);
        for (int scale:PanelSettings.SCALES) {
            boolean active=appearance.scale()==scale;
            TextView chip=button(this, scale+" %"+(scale==PanelSettings.DEFAULT_SCALE?" (Standard)":""), ()->{
                if (appearance.scale()==scale) return;
                appearance.scale(scale);
                reportSettingsSoon();
                rebuildShell();
            });
            if (active) {
                chip.setTextColor(CYAN);
                chip.setBackground(bg(NAV, dp(this, 12)));
            }
            chip.setContentDescription("Größe "+scale+" Prozent"+(active?", aktiv":""));
            sizes.addView(chip);
        }
        panel.addView(sizes);
        gap(panel, 8);
        gap(panel, 20);
        CheckBox navigation=new CheckBox(this);
        navigation.setText("Navigation dauerhaft anzeigen");
        navigation.setTextSize(20);
        navigation.setMinHeight(dp(this, 56));
        navigation.setChecked(sidebarVisible);
        navigation.setOnCheckedChangeListener((button, checked)->setSidebarVisible(checked));
        panel.addView(navigation);
        panel.addView(text(this,
                "Ausgeblendet bleibt eine schmale Symbolleiste. Darauf nach rechts wischen zum Ausklappen, in der Navigation nach links wischen zum Einklappen. Der Menüknopf funktioniert ebenfalls.",
                16, MUTED));
        appendPanel(panel);
    }

    void settings() {
        String[][] choices={{"rooms", "Räume & Etagen"},{"entities", "Geräte"},{"ha", "Home Assistant"},{"display", "Display & Aufwecken"},
                {"rotary", "Tasten & Drehrad"},{"appearance", "Darstellung"},{"system", "KNX & Sicherung"},{"sip",
                "SIP & Türsprechanlage"}};
        for (int line=0;line<2;line++) {
            LinearLayout tabs=row(this);
            for (int i=line*4;i<line*4+4;i++) {
                String[] tab=choices[i];
                TextView b=button(this, tab[1], ()->{
                    if (settingsTab.equals(tab[0])) return;
                    settingsTab=tab[0];
                    scrollView.scrollTo(0, 0);
                    render();
                });
                b.setContentDescription("Einstellungen: "+tab[1]);
                boolean selected=settingsTab.equals(tab[0]);
                b.setSelected(selected);
                if (selected) {
                    b.setTextColor(CYAN);
                    b.setBackground(outline(NAV, dp(this, 12)));
                    b.setTypeface(null, android.graphics.Typeface.BOLD);
                }
                b.setMinHeight(dp(this, 64));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
                lp.rightMargin=dp(this, i%4==3?0:8);
                lp.bottomMargin=dp(this, 8);
                tabs.addView(b, lp);
            }
            content.addView(tabs);
        }
        gap(content, 12);
        if (settingsTab.equals("sip")) SipSettings.append(this, content, ()->{
            bell.reload();
            render();
        });
        else if (settingsTab.equals("appearance")) appearanceSettings();
        else if (settingsTab.equals("rooms")) locationSettings();
        else if (settingsTab.equals("entities")) entitySettings();
        else if (settingsTab.equals("rotary")) rotarySettings();
        else if (settingsTab.equals("ha")) connectionSettings();
        else if (settingsTab.equals("display")) displaySettings();
        else systemSettings();
    }

    LinearLayout heading(String icon, String title, String subtitle, int color) {
        LinearLayout line=row(this);
        line.addView(Icons.view(this, icon, color, 44, true));
        LinearLayout labels=column(this);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin=dp(this, 14);
        line.addView(labels, p);
        labels.addView(text(this, title, 19, TEXT));
        if (!subtitle.isEmpty()) {
            gap(labels, 6);
            labels.addView(text(this, subtitle, 12, MUTED));
        }
        return line;
    }

    private TextView pill(String value, int color) {
        TextView t=text(this, value, 12, color);
        t.setPadding(dp(this, 10), dp(this, 7), dp(this, 10), dp(this, 7));
        t.setBackground(bg((color&0xffffff)|0x12000000, dp(this, 20)));
        return t;
    }

    void appendPanel(LinearLayout panel) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin=dp(this, 16);
        content.addView(panel, p);
    }

    private void locationSettings() {
        LinearLayout intro=card(this);
        LinearLayout title=heading("floor", "Dein Zuhause organisieren", config.floors().length()+" Etagen · "+config.rooms()
                .length()+" Räume · "+visibleKnxIds().size()+" KNX-Geräte", BLUE);
        intro.addView(title);
        gap(intro, 16);
        LinearLayout actions=row(this);
        actions.addView(primary(this, "+ Etage", ()->editFloor(null)));
        actions.addView(button(this, "+ Raum", ()->editRoom(null)));
        TextView sync=button(this, "Räume & Geräte synchronisieren", ()->ha.sync());
        sync.setEnabled(ha.ready);
        sync.setAlpha(sync.isEnabled()?1:.45f);
        actions.addView(sync);
        intro.addView(actions);
        appendPanel(intro);
        LinearLayout search=row(this);
        EditText query=new EditText(this);
        query.setSingleLine(true);
        query.setTextSize(14);
        query.setHint("Räume suchen …");
        query.setContentDescription("Räume suchen");
        query.setText(roomQuery);
        query.setPadding(dp(this, 14), 0, dp(this, 14), 0);
        query.setBackground(outline(PANEL, dp(this, 12)));
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(0, dp(this, 64), 1);
        qp.rightMargin=dp(this, 16);
        search.addView(query, qp);
        List<String> names=new ArrayList<>(), ids=new ArrayList<>();
        names.add("Alle Etagen");
        ids.add("*");
        names.add("Ohne Etage");
        ids.add("");
        for (int i=0;i<config.floors().length();i++) {
            JSONObject f=config.floors().optJSONObject(i);
            names.add(f.optString("name"));
            ids.add(f.optString("id"));
        }
        LinearLayout choice=column(this);
        search.addView(choice, new LinearLayout.LayoutParams(dp(this, 240), dp(this, 64)));
        int selected=Math.max(0, ids.indexOf(floorFilter));
        Spinner floors=spinner(choice, names, selected);
        floors.setContentDescription("Etagen filtern");
        content.addView(search);
        gap(content, 16);
        LinearLayout listing=column(this);
        content.addView(listing);
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int f) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                roomQuery=s.toString();
                locationList(listing);
            }
            public void afterTextChanged(android.text.Editable e) {}
        });
        floors.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p, View v, int index, long id) {
                floorFilter=ids.get(index);
                locationList(listing);
            }
        });
        locationList(listing);
    }

    private void locationList(LinearLayout listing) {
        listing.removeAllViews();
        LocationOrder ordering=locationOrdering();
        boolean editing=layoutEditScope.equals("locations");
        LinearLayout line=null;
        int count=0;
        List<JSONObject> all=new ArrayList<>();
        for (int i=0;i<config.floors().length();i++) all.add(config.floors().optJSONObject(i));
        all.add(null);
        for (JSONObject floor:all) {
            String fid=floor==null?"":floor.optString("id");
            if (!floorFilter.equals("*")&&!floorFilter.equals(fid)) continue;
            List<JSONObject> rooms=new ArrayList<>();
            for (int i=0;i<config.rooms().length();i++) {
                JSONObject r=config.rooms().optJSONObject(i);
                if (r.optString("floor").equals(fid)
                        &&(roomQuery.isEmpty()||r.optString("name").toLowerCase(Locale.GERMAN)
                        .contains(roomQuery.toLowerCase(Locale.GERMAN)))) rooms.add(r);
            }
            if (!roomQuery.isEmpty()&&rooms.isEmpty()) continue;
            if (floor==null&&rooms.isEmpty()) continue;
            if (count++%2==0) {
                line=row(this);
                listing.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout panel=card(this);
            LinearLayout top=row(this);
            LinearLayout label=column(this);
            label.addView(text(this, floor==null?"Ohne Etage":floor.optString("name"), 18, TEXT));
            gap(label, 5);
            label.addView(text(this,
                    rooms.size()+" Räume · "+(floor==null?"Noch nicht zugeordnet":floor.optString("source")
                    .equals("ha")?"Aus Home Assistant":"Lokal angelegt"), 12, MUTED));
            top.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (floor!=null) {
                TextView edit=button(this, "Bearbeiten", ()->editFloor(fid));
                edit.setContentDescription("Etage bearbeiten: "+floor.optString("name"));
                FrameLayout editSlot=new FrameLayout(this);
                editSlot.addView(edit, new FrameLayout.LayoutParams(-1, -1));
                edit.setVisibility(editing?View.INVISIBLE:View.VISIBLE);
                top.addView(editSlot, new LinearLayout.LayoutParams(dp(this, 128), dp(this, 56)));
                panel.setAlpha(panelLayout().shown(PanelLayout.location(true, fid))?1:.4f);
                ordering.attachLongPress(true, fid, "", floor.optString("name"), panel, ()->enterLayoutEdit("locations"));
                if (editing) {
                    panel.setTag(R.id.layout_visibility, panelLayout().shown(PanelLayout.location(true, fid)));
                    panel.setOnClickListener(v->togglePresentation(PanelLayout.location(true, fid)));
                    View grip=ordering.attach(true, fid, "", floor.optString("name"), panel, top);
                    editSlot.addView(grip, new FrameLayout.LayoutParams(dp(this, 48), dp(this, 56), Gravity.RIGHT));
                }
            }
            panel.addView(top);
            gap(panel, 12);
            for (JSONObject r:rooms) {
                View divider=new View(this);
                divider.setBackgroundColor(LINE);
                panel.addView(divider, new LinearLayout.LayoutParams(-1, dp(this, 1)));
                LinearLayout rr=row(this);
                rr.setPadding(0, dp(this, 12), 0, dp(this, 12));
                rr.setMinimumHeight(dp(this, 80));
                rr.addView(Icons.view(this, Icons.room(r.optString("icon"), r.optString("name")), BLUE, 34, true));
                LinearLayout rl=column(this);
                LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0, -2, 1);
                rp.leftMargin=dp(this, 12);
                rr.addView(rl, rp);
                rl.addView(text(this, r.optString("name"), 15, TEXT));
                gap(rl, 5);
                String source=r.optString("source").equals("ha")?"HA-Bereich":"Lokal";
                if (r.optBoolean("name_override")||r.optBoolean("floor_override")||r.optBoolean("icon_override")) source+=" · angepasst";
                rl.addView(text(this, roomDeviceCount(r.optString("id"))+" Geräte · "+source, 11, MUTED));
                FrameLayout roomSlot=new FrameLayout(this);
                TextView arrow=text(this, "›", 24, MUTED);
                arrow.setGravity(Gravity.CENTER);
                arrow.setVisibility(editing?View.INVISIBLE:View.VISIBLE);
                roomSlot.addView(arrow, new FrameLayout.LayoutParams(-1, -1));
                rr.addView(roomSlot, new LinearLayout.LayoutParams(dp(this, 48), dp(this, 56)));
                String roomKey=PanelLayout.location(false, r.optString("id"));
                rr.setAlpha(panelLayout().shown(roomKey)?1:.4f);
                ordering.attachLongPress(false, r.optString("id"), fid, r.optString("name"), rr, ()->enterLayoutEdit("locations"));
                if (editing) {
                    rr.setTag(R.id.layout_visibility, panelLayout().shown(roomKey));
                    View grip=ordering.attach(false, r.optString("id"), fid, r.optString("name"), rr, rr);
                    roomSlot.addView(grip, new FrameLayout.LayoutParams(dp(this, 48), dp(this, 56)));
                }
                rr.setContentDescription("Raum bearbeiten: "+r.optString("name"));
                rr.setOnClickListener(v->{
                    if (editing) togglePresentation(roomKey);
                    else editRoom(r.optString("id"));
                });
                panel.addView(rr);
            }
            if (rooms.isEmpty()) {
                panel.addView(text(this, "Hier sind noch keine Räume angelegt.", 13, MUTED));
                gap(panel, 12);
            }
            TextView add=button(this, "+ Raum in dieser Etage", ()->editRoom(null, fid));
            add.setVisibility(editing?View.INVISIBLE:View.VISIBLE);
            panel.addView(add);
            addCard(line, panel);
        }
        if (line!=null) completeRow(line, 2);
        if (count==0) listing.addView(text(this, "Keine passenden Räume gefunden.", 15, MUTED));
    }

    private void connectionSettings() {
        LinearLayout panel=card(this);
        LinearLayout top=heading("ha", "Home Assistant", ha.mock?"AVD · Beispieldaten":"Räume, Geräte und Live-Zustände", CYAN);
        top.addView(pill(ha.statusLabel(), ha.ready?GREEN:ha.status().equals("error")?0xffbd5d36:MUTED));
        panel.addView(top);
        gap(panel, 20);
        panel.addView(text(this, "SERVER", 11, MUTED));
        gap(panel, 7);
        panel.addView(text(this, ha.mock?"Simulation · kein Server verbunden":ha.server().isEmpty()?"Noch nicht eingerichtet":ha.server(),
                17, TEXT));
        gap(panel, 12);
        panel.addView(text(this, ha.detail(), 14, MUTED));
        if (!localImportStatus.isEmpty()) panel.addView(text(this, localImportStatus, 14, MUTED));
        gap(panel, 18);
        LinearLayout actions=row(this);
        actions.addView(primary(this, ha.ready?"Verbindung einrichten":"Anmelden / Verbinden", this::haDialog));
        if (ha.hasSession()||ha.mock) {
            TextView reconnect=button(this, "Neu verbinden", ()->ha.start());
            reconnect.setEnabled(!ha.status().equals("connecting"));
            actions.addView(reconnect);
        }
        if (ha.hasSession()&&!ha.mock) actions.addView(button(this, "Abmelden", this::logoutHa));
        panel.addView(actions);
        gap(panel, 12);
        panel.addView(button(this, ha.profileId().isEmpty()?"Panel-Profil aus HA auswählen":"Panel-Profil ändern", this::companionDialog));
        gap(panel, 16);
        appendPanel(panel);
        LinearLayout stats=row(this);
        LinearLayout data=card(this);
        data.addView(heading("sensor", "Anzeigen", ha.ready?ha.states.size()+" Zustände geladen":"Warten auf eine Verbindung", BLUE));
        gap(data, 14);
        addCard(stats, data);
        LinearLayout areas=card(this);
        areas.addView(heading("floor", "Räume & Etagen", ha.syncedAt==0?"Noch keine Synchronisierung in dieser Sitzung"
                :"Zuletzt synchronisiert · "+android.text.format.DateFormat.format("HH:mm", ha.syncedAt), GREEN));
        gap(areas, 14);
        TextView sync=button(this, "Räume & Geräte synchronisieren", ()->ha.sync());
        sync.setEnabled(ha.ready);
        sync.setAlpha(sync.isEnabled()?1:.45f);
        areas.addView(sync);
        addCard(stats, areas);
        content.addView(stats);
        LinearLayout cameraPanel=card(this);
        cameraPanel.addView(text(this, "Panel-Kamera · "+(haCamera.enabled()?"freigegeben":"aus"), 16, TEXT));
        cameraPanel.addView(text(this,
                "Kamera in Home Assistant freigeben. Keine Aufzeichnung.",
                13, MUTED));
        TextView cameraToggle=button(this, haCamera.enabled()?"Kamerafreigabe deaktivieren":"Kamerafreigabe aktivieren", ()->{
            if (haCamera.enabled()) haCamera.enabled(false);
            else if (haCamera.permitted()) haCamera.enabled(true);
            else requestPermissions(new String[]{android.Manifest.permission.CAMERA}, HaCameraBridge.PERMISSION);
            render();
        });
        cameraToggle.setEnabled(haCamera.enabled()||!ha.mock&&ha.hasSession()&&!ha.profileId().isEmpty());
        cameraPanel.addView(cameraToggle);
        appendPanel(cameraPanel);
        LinearLayout audio=card(this);
        boolean audioEnabled=AudioReceiverService.enabled(this);
        audio.addView(text(this, "Audioempfänger · "+(audioEnabled?"aktiviert":"aus"), 16, TEXT));
        audio.addView(text(this,
                "Audio aus Home Assistant auf diesem Panel abspielen.",
                13, MUTED));
        TextView audioToggle=button(this, audioEnabled?"Audioempfänger deaktivieren":"Audioempfänger aktivieren", ()->{
            if (AudioReceiverService.enabled(this)) AudioReceiverService.disable(this);
            else {
                getSharedPreferences("ha", 0).edit().putBoolean("audio_receiver", true).apply();
                AudioReceiverService.testMode(this, knx.interactionTest);
            }
            render();
        });
        audioToggle.setEnabled(audioEnabled||!ha.mock&&ha.hasSession()&&!ha.profileId().isEmpty());
        audio.addView(audioToggle);
        if (knx.interactionTest) audio.addView(text(this, "Testmodus · Audiobefehle werden unterdrückt", 12, MUTED));
        appendPanel(audio);
    }

    private void companionDialog() {
        if (!ha.ready) {
            message("Zuerst mit Home Assistant verbinden");
            return;
        }
        ha.readQuery(data("type", "dahoam/profiles"), (result, error)->{
            if (!error.isEmpty()||!(result instanceof JSONArray)) message("GVS Hass Companion in Home Assistant nicht verfügbar");
            JSONArray profiles=result instanceof JSONArray?(JSONArray) result:new JSONArray();
            String[] labels=new String[profiles.length()+1], ids=new String[labels.length];
            labels[0]="Ohne Profil · alle HA-Entitäten";
            ids[0]="";
            for (int i=0;i<profiles.length();i++) {
                JSONObject profile=profiles.optJSONObject(i);
                labels[i+1]=profile.optString("name");
                ids[i+1]=profile.optString("profile_id");
            }
            modal=true;
            settingsDialog(this).setTitle("Panel-Profil aus Home Assistant")
                    .setSingleChoiceItems(labels, Arrays.asList(ids).indexOf(ha.profileId()), (dialog, index)->{
                dialog.dismiss();
                ha.profileId(ids[index]);
            }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
                modal=false;
                changed();
            }).show();
        });
    }

    private void logoutHa() {
        modal=true;
        settingsDialog(this).setTitle("Bei Home Assistant abmelden?")
                .setMessage("HA-Anzeigen sind danach offline. Räume und KNX-Zuordnungen bleiben erhalten.")
                .setPositiveButton("Abmelden", (d, w)->ha.logout()).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
            modal=false;
            changed();
        }).show();
    }

    private void saveDisplay(DisplayPrefs prefs) {
        try {
            savePreferences("display", prefs.json());
            displayController.settingsChanged();
            render();
        } catch (Exception e) {
            message("Display-Einstellungen konnten nicht gespeichert werden");
        }
    }

    void savePreferences(String section, JSONObject prefs) throws JSONException {
        PresentationPatch patch=PresentationPatch.preferences(section, prefs);
        JSONObject detached=JsonTree.copy(prefs);
        config.presentation(section, detached);
        modelRevision++;
        persistPresentation(patch, detached);
        reportSettingsSoon();
    }

    // ---- Panel settings mirrored to Home Assistant -------------------------------------
    private boolean settingsSyncing, settingsAgain;
    private final Runnable settingsPoll=()->{
        syncPanelSettings();
        scheduleSettingsPoll();
    };
    private final Runnable settingsReport=this::syncPanelSettings;

    private void scheduleSettingsPoll() {
        handler.removeCallbacks(settingsPoll);
        handler.postDelayed(settingsPoll, 30000);
    }

    /** After an HA profile sync: report now, then every 30 s while the app runs. */
    void startSettingsSync() {
        syncPanelSettings();
        scheduleSettingsPoll();
    }

    /** Local changes reach HA within a second instead of the next poll. */
    void reportSettingsSoon() {
        handler.removeCallbacks(settingsReport);
        handler.postDelayed(settingsReport, 800);
    }

    void syncPanelSettings() {
        if (ha==null||!ha.ready||config==null) return;
        if (settingsSyncing) {
            settingsAgain=true;
            return;
        }
        JSONObject values;
        try {
            values=PanelSettings.snapshot(config, appearance.dark(), appearance.scale());
        } catch (JSONException invalid) {
            return;
        }
        settingsSyncing=true;
        ha.settingsSync(values, (result, error)->{
            settingsSyncing=false;
            JSONObject desired=result instanceof JSONObject?((JSONObject) result).optJSONObject("desired"):null;
            boolean applied=error.isEmpty()&&desired!=null&&desired.length()>0&&applyMirroredSettings(desired);
            // Report the applied values right away so HA can confirm them.
            if (applied||settingsAgain) {
                settingsAgain=false;
                handler.postDelayed(settingsReport, 200);
            }
        });
    }

    /** Apply HA's requested values through the same validators and side effects as the settings screens. */
    boolean applyMirroredSettings(JSONObject desired) {
        try {
            PanelSettings.Change change=PanelSettings.apply(config, appearance.dark(), appearance.scale(), desired);
            JSONArray applied=new JSONArray();
            for (java.util.Map.Entry<String, JSONObject> entry:change.sections.entrySet()) {
                String section=entry.getKey();
                PresentationPatch patch=PresentationPatch.preferences(section, entry.getValue());
                JSONObject detached=JsonTree.copy(entry.getValue());
                config.presentation(section, detached);
                modelRevision++;
                persistPresentation(patch, detached);
                if (section.equals("display")&&displayController!=null) displayController.settingsChanged();
                if (section.equals("lighting")&&rotaryInput!=null) rotaryInput.lighting(lightingColors(), config.data.has("lighting"));
                if (section.equals("rotary")&&rotary!=null) rotary.cancel();
                applied.put(section);
            }
            if (change.dark!=null||change.scale!=null) {
                if (change.dark!=null) appearance.dark(change.dark);
                if (change.scale!=null) appearance.scale(change.scale);
                applyAppTheme();
                root=null;
                navigationItems.clear();
                activeNav="";
                applied.put("appearance");
            }
            if (applied.length()>0) render();
            writeDiagnostic("panel-settings.json", new JSONObject().put("applied", applied)
                    .put("rejected", new JSONArray(change.rejected)).put("source", "home_assistant"));
            return !change.empty();
        } catch (Exception failed) {
            Logs.ignored("SettingsScreens.applyMirroredSettings", failed);
            return false;
        }
    }

    private void displaySettings() {
        DisplayPrefs prefs=new DisplayPrefs(config.data.optJSONObject("display"));
        LinearLayout intro=card(this);
        LinearLayout title=heading("desk", "Abdunkeln & Aufwecken", "", BLUE);
        title.addView(pill(prefs.idleSeconds()==0?"Automatik aus":"Nach "+prefs.idleSeconds()+" s", prefs.idleSeconds()==0?MUTED:GREEN));
        intro.addView(title);
        gap(intro, 14);
        intro.addView(text(this,
                (displayController.helperReady()?"Annäherung oder Berühren weckt das Display.":"Bei ausgeschaltetem Bildschirm weckt Annäherung das Panel. Die Schwarzblende lässt sich auch durch Berühren schließen."),
                13, MUTED));
        CheckBox saver=new CheckBox(this);
        saver.setTextSize(19);
        saver.setMinHeight(dp(this, 56));
        saver.setText("Bildschirmschoner · Uhr & Kalender bei Präsenz (KNX-Näherungseingang)");
        saver.setChecked(prefs.screensaver);
        saver.setOnCheckedChangeListener((b, on)->{
            try {
                saveDisplay(new DisplayPrefs(prefs.json().put("screensaver", on)));
            } catch (JSONException invalid) {
                message("Ungültige Display-Einstellung");
            }
        });
        intro.addView(saver);
        intro.addView(text(this, "Zeigt Termintitel der Panel-Kalender. Ohne Präsenz bleibt das Display nach Ablauf dunkel.", 13, MUTED));
        appendPanel(intro);
        LinearLayout panels=row(this);
        LinearLayout timer=card(this);
        timer.addView(heading("sun", "Inaktivität", "Wann soll das Display dunkel werden?", AMBER));
        gap(timer, 18);
        List<Integer> seconds=Arrays.asList(0, 15, 30, 60, 120, 300, 600);
        List<String> labels=new ArrayList<>(Arrays.asList(prefs.screensaver?"Standard (30 Sekunden)":"Nie / manuell", "15 Sekunden", "30 Sekunden", "1 Minute", "2 Minuten",
                "5 Minuten", "10 Minuten"));
        int selected=seconds.indexOf(prefs.timeoutSeconds);
        if (selected<0) {
            seconds=new ArrayList<>(seconds);
            seconds.add(prefs.timeoutSeconds);
            labels.add(prefs.timeoutSeconds+" Sekunden");
            selected=seconds.size()-1;
        }
        final List<Integer> values=seconds;
        Spinner timeout=spinner(timer, labels, selected);
        timeout.setContentDescription("Display-Timeout");
        final int initial=selected;
        timeout.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            boolean first=true;
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p, View v, int index, long id) {
                if (first) {
                    first=false;
                    if (index==initial) return;
                }
                updateDisplay(values.get(index), prefs.approach, prefs.sensitivity);
            }
        });
        gap(timer, 18);
        timer.addView(primary(this, "Jetzt abdunkeln", ()->displayController.blankNow()));
        if (isEmulator()&&knx.mock&&prefs.screensaver) {
            CheckBox occupied=new CheckBox(this);
            occupied.setText("Präsenz simulieren (AVD)");
            occupied.setTextSize(17);
            occupied.setMinHeight(dp(this, 56));
            occupied.setChecked(knx.occupied());
            occupied.setOnCheckedChangeListener((b,on)->knx.mockPresence(on));
            timer.addView(occupied);
        }
        addCard(panels, timer);
        LinearLayout approach=card(this);
        approach.addView(heading("sensor", "Annäherung", displayController.sensorStatus(), GREEN));
        gap(approach, 16);
        CheckBox enabled=new CheckBox(this);
        enabled.setTextSize(19);
        enabled.setMinHeight(dp(this, 56));
        enabled.setText("Bei Annäherung aufwecken");
        enabled.setChecked(prefs.approach);
        enabled.setOnCheckedChangeListener((b, on)->updateDisplay(prefs.timeoutSeconds, on, prefs.sensitivity));
        approach.addView(enabled);
        if (isEmulator()) {
            gap(approach, 8);
            TextView simulate=button(this, "Annäherung simulieren (AVD)", ()->displayController.simulateApproach());
            simulate.setEnabled(prefs.approach);
            approach.addView(simulate);
        }
        gap(approach, 14);
        approach.addView(text(this, "EMPFINDLICHKEIT", 11, MUTED));
        List<String> sensitivityIds=Arrays.asList("low", "normal", "high");
        int sensitivityIndex=sensitivityIds.indexOf(prefs.sensitivity);
        Spinner sensitivity=spinner(approach, Arrays.asList("Zurückhaltend", "Normal", "Schnell"),
                Math.max(0, sensitivityIndex));
        sensitivity.setContentDescription("Annäherungs-Empfindlichkeit");
        sensitivity.setEnabled(prefs.approach);
        sensitivity.setAlpha(prefs.approach?1:.4f);
        sensitivity.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            boolean first=true;
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p, View v, int index, long id) {
                if (first) {
                    first=false;
                    if (index==sensitivityIndex) return;
                }
                updateDisplay(prefs.timeoutSeconds, prefs.approach, sensitivityIds.get(index));
            }
        });
        gap(approach, 12);
        addCard(panels, approach);
        content.addView(panels);
        gap(content, 8);
        if (!displayController.helperReady()) {
            content.addView(button(this,
                    DisplaySleepService.adminActive(this)?"Bildschirm-Aus-Freigabe entfernen":"Bildschirm-Aus freigeben",
                    this::displayPermission));
            gap(content, 8);
        }
        if (!displayController.helperReady()) content.addView(text(this,
                "Zum Ausschalten des Bildschirms die Android-Freigabe „Gerät sperren“ erteilen.", 12, MUTED));
    }

    private void displayPermission() {
        android.app.admin.DevicePolicyManager policy=(android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        if (DisplaySleepService.adminActive(this)) {
            policy.removeActiveAdmin(DisplaySleepService.admin(this));
            render();
        } else {
            Intent i=new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            i.putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, DisplaySleepService.admin(this));
            i.putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Die Panel-App darf den Bildschirm ausschalten und bei Annäherung aufwecken. Es wird nur die Richtlinie Gerät sperren angefordert.");
            startActivityForResult(i, 23);
        }
    }

    private void updateDisplay(int seconds, boolean approach, String sensitivity) {
        try {
            JSONObject current=new DisplayPrefs(config.data.optJSONObject("display")).json();
            saveDisplay(new DisplayPrefs(current.put("timeout_seconds", seconds)
                    .put("wake_on_approach", approach).put("sensitivity", sensitivity)));
        } catch (Exception e) {
            message("Ungültige Display-Einstellung");
        }
    }

    private void defaultAppSettings() {
        LinearLayout panel=card(this);
        panel.addView(heading("home", "Standard-App", homeRollbackPending?"Hardware wird an GVS übergeben …"
                :HardwarePolicy.disabled(getFilesDir())?"Automatische Hardware-Übernahme ausgeschaltet":"Panel-App und GVS-App", BLUE));
        gap(panel, 14);
        panel.addView(text(this, "GVS wieder als Start-App verwenden. Anmeldung, Räume und Geräte in der Panel-App bleiben gespeichert.",
                14,
                MUTED));
        gap(panel, 14);
        TextView rollback=button(this, "GVS wieder als Standard verwenden", this::confirmGvsDefault);
        rollback.setEnabled(!homeRollbackPending);
        panel.addView(rollback);
        if (HardwarePolicy.disabled(getFilesDir())&&!homeRollbackPending) {
            gap(panel, 12);
            panel.addView(button(this, "Hardware-Übergabe wieder aktivieren", ()->{
                try {
                    HardwarePolicy.enable(getFilesDir());
                    if (!isEmulator()&&rotaryResumed) hardwareOwner.start();
                    render();
                } catch (IOException e) {
                    message("Hardware-Einstellung konnte nicht gespeichert werden");
                }
            }));
        }
        appendPanel(panel);
    }

    private boolean gvsInstalled() {
        try {
            getPackageManager().getApplicationInfo("com.gvs.touchpanel", android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void confirmGvsDefault() {
        modal=true;
        settingsDialog(this).setTitle("GVS als Standard verwenden?")
                .setMessage("Die Panel-App gibt KNX, Tasten, Drehrad und Display an die GVS-App zurück und schaltet die automatische Hardware-Übernahme aus. Wähle anschließend GVS in den Android-Start-App-Einstellungen.")
                .setNegativeButton("Abbrechen", null).setPositiveButton("Weiter", (d, w)->restoreGvsDefault())
                .setOnDismissListener(d->modal=false).show();
    }

    private void restoreGvsDefault() {
        if (homeRollbackPending) return;
        if (!gvsInstalled()) {
            message("GVS ist auf diesem Gerät nicht installiert");
            return;
        }
        Intent vendorHome=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage("com.gvs.touchpanel");
        if (getPackageManager().queryIntentActivities(vendorHome, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS).isEmpty()) {
            message("GVS bietet keine Start-App an; bitte den ADB-Rollback verwenden");
            return;
        }
        Intent chooser=new Intent(android.provider.Settings.ACTION_HOME_SETTINGS);
        if (chooser.resolveActivity(getPackageManager())==null) {
            message("Android-Start-App-Einstellungen fehlen; bitte den ADB-Rollback verwenden");
            return;
        }
        try {
            HardwarePolicy.disable(getFilesDir());
        } catch (IOException e) {
            message("Hardware-Übernahme konnte nicht ausgeschaltet werden");
            return;
        }
        homeRollbackPending=true;
        getIntent().removeExtra("exclusive_knx");
        getIntent().removeExtra("exclusive_extension");
        releaseHardware(()->{
            homeRollbackPending=false;
            try {
                android.content.pm.ApplicationInfo info=getPackageManager().getApplicationInfo("com.gvs.touchpanel", 0);
                if (!info.enabled) {
                    message("GVS konnte nicht aktiviert werden; bitte den ADB-Rollback verwenden");
                    render();
                    return;
                }
                startActivityForResult(chooser, 24);
            } catch (Exception e) {
                message("Start-App-Einstellungen konnten nicht geöffnet werden; bitte den ADB-Rollback verwenden");
                render();
            }
        }, ()->{
            homeRollbackPending=false;
            message("Hardware-Übergabe fehlgeschlagen; bitte den ADB-Rollback verwenden");
            render();
        });
        render();
    }

    void finishGvsDefault() {
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        android.content.pm.ResolveInfo selected=getPackageManager()
                .resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        if (selected!=null&&selected.activityInfo!=null&&selected.activityInfo.packageName.equals("com.gvs.touchpanel")) {
            home.setPackage("com.gvs.touchpanel");
            try {
                startActivity(home);
                finishAndRemoveTask();
            } catch (Exception e) {
                message("GVS konnte nicht geöffnet werden");
            }
        } else {
            message("GVS wurde nicht als Standard gewählt. Die Hardware-Übernahme bleibt ausgeschaltet.");
            render();
        }
    }

    private void systemSettings() {
        BellSettings.append(this, content, config, knx, ()->{
            bell.reload();
            AudioReceiverService.sync(this);
            render();
        });
        LinearLayout panel=card(this);
        panel.addView(heading("devices", "KNX-Verbindung",
                knx.live()?"Verbunden · "+(knx.interactionTest?"Testmodus":"physische Steuerung"):"Offline", BLUE));
        gap(panel, 14);
        LinearLayout k=row(this);
        k.addView(button(this, hardwareOwner!=null&&hardwareOwner.owned()?"An GVS übergeben":"KNX trennen", ()->{
            if (hardwareOwner!=null&&hardwareOwner.owned()) gvs();
            else {
                knx.disconnect();
                render();
            }
        }));
        k.addView(button(this, knx.interactionTest?"Testmodus aktiv":"Physische Steuerung aktiv", this::testMode));
        panel.addView(k);
        appendPanel(panel);
        LinearLayout backup=card(this);
        backup.addView(heading("shield", "Sichern & Wiederherstellen", "Räume, Gerätezuordnungen und Anzeige-Karten", GREEN));
        gap(backup, 16);
        LinearLayout files=row(this);
        files.addView(button(this, "Konfiguration exportieren", ()->document(EXPORT)));
        files.addView(button(this, "Konfiguration importieren", ()->document(IMPORT)));
        backup.addView(files);
        gap(backup, 8);
        backup.addView(text(this, "Die Sicherung enthält keine Anmeldung oder Tokens.", 12, MUTED));
        appendPanel(backup);
        LinearLayout slots=card(this);
        slots.addView(heading("devices", "KNX-Slots", unnamedKnxCount()+" unbenannte Slots", BLUE));
        gap(slots, 12);
        CheckBox show=new CheckBox(this);
        show.setTextSize(19);
        show.setMinHeight(dp(this, 56));
        show.setText("Unbenannte KNX-Slots anzeigen");
        show.setChecked(config.data.optBoolean("show_unnamed_knx"));
        show.setOnCheckedChangeListener((b, checked)->toggleUnnamedKnx());
        slots.addView(show);
        appendPanel(slots);
        defaultAppSettings();
        LinearLayout androidSettings=card(this);
        androidSettings.addView(heading("settings", "Android",
                ReturnShortcut.available(this)?"Rückkehr zum Dashboard über die Benachrichtigung":"Rückkehr-Benachrichtigung ist ausgeschaltet",
                BLUE));
        androidSettings.addView(button(this, "Benachrichtigungen öffnen", this::openNotifications));
        androidSettings.addView(button(this,
                "Benachrichtigung freigeben", ()->startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()))));
        androidSettings.addView(button(this,
                "Android-Einstellungen öffnen", ()->startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS))));
        gap(androidSettings, 10);
        androidSettings.addView(text(this, "App-Version "+appVersion(), 14, MUTED));
        appendPanel(androidSettings);
        if (knx.mock) {
            LinearLayout mocks=card(this);
            mocks.addView(heading("devices", "Simulation", "Nur auf dem Emulator · keine physische Übertragung", AMBER));
            gap(mocks, 14);
            LinearLayout actions=row(this);
            actions.addView(button(this, "Mockdaten neu laden", ()->knx.loadMock()));
            actions.addView(button(this, knx.live()?"Offline simulieren":"Online simulieren", ()->knx.mockOffline(knx.live())));
            mocks.addView(actions);
            appendPanel(mocks);
        }
    }

    private void testMode() {
        modal=true;
        settingsDialog(this).setTitle(knx.interactionTest?"Physische KNX-Steuerung aktivieren?":"Testmodus aktivieren?")
                .setMessage(knx.interactionTest
                ?"Tasten senden echte KNX- und HA-Befehle. KNX nur bei exklusiver Verbindung verwenden. Auf dem Emulator wird nur KNX simuliert; HA-Befehle werden live gesendet.":"Alle Aktuatorbefehle werden unterdrückt.")
                .setPositiveButton("Übernehmen", (d, w)->{
            knx.interactionTest=!knx.interactionTest;
            AudioReceiverService.testMode(this, knx.interactionTest);
            render();
        }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->modal=false).show();
    }

    LinearLayout form() {
        LinearLayout form=column(this);
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        form.setPadding(dp(this, 24), dp(this, 12), dp(this, 24), dp(this, 12));
        return form;
    }

    EditText labeledField(LinearLayout form, String label, String hint, String value) {
        form.addView(text(this, label, 12, MUTED));
        gap(form, 6);
        EditText e=field(form, hint, value);
        gap(form, 16);
        return e;
    }

    ScrollView scrollForm(LinearLayout form) {
        ScrollView scroll=new ScrollView(this);
        scroll.addView(form);
        return scroll;
    }

    void showForm(AlertDialog dialog, Runnable saveAction) {
        showForm(dialog, saveAction, 590);
    }

    void showForm(AlertDialog dialog, Runnable saveAction, int width) {
        modal=true;
        dialog.getWindow()
                .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(d->{
            modal=false;
            changed();
        });
        dialog.setOnShowListener(d->{
            dialog.getWindow().setLayout(Math.min(dp(this, width), getResources().getDisplayMetrics().widthPixels-dp(this, 48)), -2);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(CYAN);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
            if (dialog.getButton(AlertDialog.BUTTON_NEUTRAL)!=null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(0xffb34f31);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->saveAction.run());
        });
        dialog.show();
    }

    private void editFloor(String id) {
        JSONObject f=id==null?new JSONObject():Config.find(config.floors(), id);
        if (f==null) return;
        LinearLayout form=form();
        EditText name=labeledField(form, "NAME DER ETAGE", "z. B. Erdgeschoss", f.optString("name"));
        form.addView(text(this, id==null?"Lege Räume anschließend direkt in dieser Etage an."
                :floorRoomCount(id)+" Räume · "+(f.optString("source").equals("ha")?"Aus Home Assistant übernommen":"Lokal angelegt"), 13,
                MUTED));
        AlertDialog.Builder builder=settingsDialog(this).setTitle(id==null?"Neue Etage":"Etage bearbeiten")
                .setView(scrollForm(form)).setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null);
        if (id!=null) builder.setNeutralButton("Entfernen", (d, w)->handler.post(()->removeLocation(id, true)));
        AlertDialog dialog=builder.create();
        showForm(dialog, ()->{
            String n=name.getText().toString().trim();
            if (n.isEmpty()) {
                name.setError("Bitte einen Namen eingeben");
                return;
            }
            try {
                if (id==null) {
                    f.put("id", "local:"+UUID.randomUUID()).put("source", "local");
                    config.floors().put(f);
                }
                f.put("name", n).put("name_override", true);
                save();
                dialog.dismiss();
                render();
            } catch (Exception e) {
                message("Etage konnte nicht gespeichert werden");
            }
        });
    }

    void editRoom(String id) {
        editRoom(id, "");
    }

    void editRoom(String id, String initialFloor) {
        JSONObject a=id==null?new JSONObject():Config.find(config.rooms(), id);
        if (a==null) return;
        LinearLayout form=form();
        EditText name=labeledField(form, "RAUMNAME", "z. B. Wohnzimmer", a.optString("name"));
        form.addView(text(this, "ETAGE", 12, MUTED));
        List<String> labels=new ArrayList<>();
        labels.add("Ohne Etage");
        int selected=0;
        String fid=id==null?initialFloor:a.optString("floor");
        for (int i=0;i<config.floors().length();i++) {
            JSONObject f=config.floors().optJSONObject(i);
            labels.add(f.optString("name"));
            if (f.optString("id").equals(fid)) selected=i+1;
        }
        Spinner floor=spinner(form, labels, selected);
        floor.setContentDescription("Raum-Etage");
        gap(form, 12);
        form.addView(text(this, "SYMBOL", 12, MUTED));
        LinearLayout icons=row(this);
        LinearLayout preview=column(this);
        preview.setGravity(Gravity.CENTER);
        preview.addView(Icons.view(this, Icons.room(a.optString("icon"), a.optString("name")), BLUE, 38, true));
        icons.addView(preview, new LinearLayout.LayoutParams(dp(this, 56), dp(this, 54)));
        LinearLayout selection=column(this);
        icons.addView(selection, new LinearLayout.LayoutParams(0, -2, 1));
        int iconIndex=Math.max(0, Arrays.asList(ROOM_ICONS).indexOf(a.optString("icon")));
        Spinner icon=spinner(selection, Arrays.asList(ROOM_ICON_NAMES), iconIndex);
        icon.setContentDescription("Raumsymbol");
        icon.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p, View v, int i, long key) {
                preview.removeAllViews();
                preview.addView(Icons.view(SettingsScreens.this, Icons.room(ROOM_ICONS[i], name.getText().toString()), BLUE, 38, true));
            }
        });
        form.addView(icons);
        gap(form, 12);
        Spinner scenes=null;
        if (id!=null) {
            form.addView(text(this, "SZENEN", 12, MUTED));
            scenes=spinner(form, RoomScenes.MODE_NAMES, RoomScenes.MODES.indexOf(panelLayout().sceneMode(id)));
            scenes.setContentDescription("Szenen-Anzeige im Raum");
            form.addView(text(this, "Leiste über den Geräten, Kacheln nach den Geräten oder ausgeblendet. Einzelne Szenen blendest du "
                    +"im Raum aus und sortierst sie dort: ein Gerät lange drücken.", 12, MUTED));
            gap(form, 12);
        }
        Spinner sceneMode=scenes;
        form.addView(text(this, id==null?"KNX-Geräte kannst du nach dem Anlegen zuordnen.":roomIds(id)
                .size()+" KNX-Geräte · "+(a.optString("source")
                .equals("ha")?"HA-Bereich · Anpassungen gelten lokal":"Lokal angelegter Raum"), 12, MUTED));
        AlertDialog.Builder builder=settingsDialog(this).setTitle(id==null?"Neuer Raum":"Raum bearbeiten")
                .setView(scrollForm(form)).setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null);
        if (id!=null) builder.setNeutralButton("Entfernen", (d, w)->handler.post(()->removeLocation(id, false)));
        AlertDialog dialog=builder.create();
        showForm(dialog, ()->{
            String n=name.getText().toString().trim();
            if (n.isEmpty()) {
                name.setError("Bitte einen Raumnamen eingeben");
                return;
            }
            try {
                if (id==null) {
                    a.put("id", "local:"+UUID.randomUUID()).put("source", "local");
                    config.rooms().put(a);
                }
                int index=floor.getSelectedItemPosition();
                a.put("name", n).put("name_override", true).put("floor_override", true)
                        .put("floor", index==0?"":config.floors().optJSONObject(index-1).optString("id"))
                        .put("icon", ROOM_ICONS[icon.getSelectedItemPosition()]).put("icon_override", true);
                save();
                if (sceneMode!=null) {
                    String chosen=RoomScenes.MODES.get(sceneMode.getSelectedItemPosition());
                    if (!chosen.equals(panelLayout().sceneMode(id))) savePanelLayout(panelLayout().sceneMode(id, chosen));
                }
                dialog.dismiss();
                render();
            } catch (Exception e) {
                message("Raum konnte nicht gespeichert werden");
            }
        });
    }

    private void removeLocation(String id, boolean floor) {
        JSONObject model=Config.find(floor?config.floors():config.rooms(), id);
        if (model==null) return;
        modal=true;
        settingsDialog(this).setTitle(model.optString("name")+" entfernen?")
                .setMessage(floor?"Die "+floorRoomCount(id)+" Räume bleiben erhalten und werden unter „Ohne Etage“ angezeigt."
                :"Geräte und HA-Anzeigen bleiben erhalten. Ihre Zuordnung zu diesem Raum wird aufgehoben.")
                .setPositiveButton("Entfernen", (d, w)->{
            try {
                if (floor) {
                    config.removeFloor(id);
                    if (floorFilter.equals(id)) floorFilter="*";
                } else {
                    config.removeRoom(id);
                    JSONArray cards=displays.optJSONArray("cards");
                    if (cards!=null) for (int j=0;j<cards.length();j++) {
                        JSONObject c=cards.optJSONObject(j);
                        if (c!=null&&c.optString("room").equals(id)) c.put("room", "");
                    }
                    saveDisplays();
                    if (page.equals("room")) {
                        page="home";
                        room="";
                    }
                }
                save();
                render();
            } catch (Exception e) {
                message("Eintrag konnte nicht entfernt werden");
            }
        }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
            modal=false;
            changed();
        }).show();
    }

    void editBinding(String id) {
        JSONObject bind=config.binding(id);
        LinearLayout form=form();
        EditText name=labeledField(form, "ANZEIGENAME", "Anzeigename", bind.optString("name", knx.title(id)));
        form.addView(text(this, "RAUM", 12, MUTED));
        Spinner r=roomsSpinner(form, bind.optString("room"));
        gap(form, 12);
        TextView info=text(this, "KNX-Objekt "+id+" · Funktion "+knx.metadata(id)
                .optString("ofun")+"\nDie ETS-Konfiguration wird nicht verändert.", 12, MUTED);
        form.addView(info);
        gap(form, 12);
        TextView hardware=button(this, "Tasten & Drehrad", ()->{});
        form.addView(hardware);
        AlertDialog dialog=settingsDialog(this).setTitle("KNX-Gerät zuordnen").setView(scrollForm(form))
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        hardware.setOnClickListener(v->{
            dialog.dismiss();
            hardwareContext="knx:"+id;
            settingsTab="rotary";
            go("settings");
        });
        showForm(dialog, ()->{
            try {
                bind.put("name", name.getText().toString().trim()).put("room", roomId(r.getSelectedItemPosition()));
                config.bindings().put(id, bind);
                save();
                dialog.dismiss();
                render();
            } catch (Exception e) {
                message("Zuordnung konnte nicht gespeichert werden");
            }
        });
    }

    Spinner roomsSpinner(LinearLayout form, String id) {
        List<String> labels=new ArrayList<>();
        labels.add("Nicht zugeordnet");
        int index=0;
        for (int i=0;i<config.rooms().length();i++) {
            JSONObject r=config.rooms().optJSONObject(i);
            labels.add(r.optString("name"));
            if (r.optString("id").equals(id)) index=i+1;
        }
        return spinner(form, labels, index);
    }

    String roomId(int pos) {
        return pos==0?"":config.rooms().optJSONObject(pos-1).optString("id");
    }

    Spinner spinner(LinearLayout form, List<String> labels, int selected) {
        Spinner s=new Spinner(this);
        s.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels) {
            private View readable(View v) {
                TextView t=(TextView) v;
                t.setTextSize(19);
                t.setMinHeight(dp(SettingsScreens.this, 56));
                t.setTextColor(TEXT);
                return t;
            }
            @Override public View getView(int position, View convert, ViewGroup parent) {
                return readable(super.getView(position, convert, parent));
            }
            @Override public View getDropDownView(int position, View convert, ViewGroup parent) {
                return readable(super.getDropDownView(position, convert, parent));
            }
        });
        s.setSelection(selected);
        form.addView(s, new LinearLayout.LayoutParams(-1, dp(this, 64)));
        return s;
    }

    private EditText field(LinearLayout parent, String hint, String value) {
        EditText e=new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(20);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setHint(hint);
        e.setText(value);
        e.setBackground(outline(BG, dp(this, 10)));
        e.setPadding(dp(this, 18), dp(this, 12), dp(this, 18), dp(this, 12));
        parent.addView(e, new LinearLayout.LayoutParams(-1, dp(this, 60)));
        return e;
    }

    private void haDialog() {
        LinearLayout f=form();
        f.addView(heading("ha", "Mit Home Assistant verbinden", ha.statusLabel(), CYAN));
        gap(f, 20);
        f.addView(text(this, "Anmeldung direkt in der Panel-App. Deine Zugangsdaten werden nur an den angegebenen Server gesendet.", 13,
                MUTED));
        gap(f, 20);
        EditText url=labeledField(f, "SERVER-ADRESSE", "https://ha.example.invalid", ha.server());
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        AlertDialog dialog=settingsDialog(this).setView(scrollForm(f)).setPositiveButton("Weiter zur Anmeldung", null)
                .setNegativeButton("Abbrechen", null).create();
        showForm(dialog, ()->{
            String address=url.getText().toString().trim();
            if (!Ha.validServer(address)) {
                url.setError("Gültige http:// oder https:// Adresse eingeben");
                return;
            }
            dialog.dismiss();
            ha.login(this, address);
        });
    }

    private void document(int request) {
        Intent i=new Intent(request==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        i.setType("application/json");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if (request==EXPORT) i.putExtra(Intent.EXTRA_TITLE, Brand.SLUG + "-config.json");
        try {
            startActivityForResult(i, request);
        } catch (Exception e) {
            message("Kein Android-Dateidialog verfügbar");
        }
    }

    /** Release version from the APK (matches the integration release that last changed the app). */
    String appVersion() {
        try {
            android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionCode<=1?"Entwicklungsstand":info.versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            return "unbekannt";
        }
    }
}
