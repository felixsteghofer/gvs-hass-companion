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

/** Entity settings, device search and entity editing. */
abstract class EntitySettingsScreens extends DeviceCardScreens {
    void entitySettings() {
        deviceSearchVisit++;
        EditText search=new EditText(this);
        deviceSearchInput=search;
        search.setSingleLine(true);
        search.setTextSize(18);
        search.setHint("Name, Raum oder Geräte-ID suchen …");
        search.setContentDescription("Geräte suchen");
        search.setText(entitySettingsQuery);
        search.setOnFocusChangeListener((view, focused)->{
            if (focused) alignDeviceSearch(search);
        });
        search.setOnTouchListener((view, event)->{
            if (event.getActionMasked()==MotionEvent.ACTION_UP) alignDeviceSearch(search);
            return false;
        });
        content.addView(search, new LinearLayout.LayoutParams(-1, dp(this, 56)));
        gap(content, 12);
        LinearLayout listing=column(this);
        deviceSearchListing=listing;
        listing.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob)->{
            if (deviceSearchInput!=null&&deviceSearchInput.hasFocus()) alignDeviceSearch(deviceSearchInput);
        });
        content.addView(listing);
        listing.addView(text(this, "Geräte werden geladen …", 16, MUTED));
        entitySettingsList(listing);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int f) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                entitySettingsQuery=s.toString();
                entitySettingsOffset=0;
                deviceSearchGeneration++;
                handler.removeCallbacks(deviceSearchUpdate);
                handler.postDelayed(deviceSearchUpdate, 140);
            }
            public void afterTextChanged(android.text.Editable e) {}
        });
    }

    /** Resize existing Favorites views after viewport/sidebar changes; never rebuild cards from layout. */
    void layoutViewport() {
        deviceSearchKeyboardLayout();
        sizeFavorites();
    }

    private void sizeFavorites() {
        if (favoritesScroll==null||favoritesScroll.getChildCount()==0) return;
        int width=favoritesScroll.getWidth(), height=scrollView.getHeight()-scrollView.getPaddingTop()-scrollView.getPaddingBottom();
        if (width<=0||height<=0||width==favoritesWidth&&height==favoritesHeight) return;
        favoritesWidth=width;
        favoritesHeight=height;
        int columns=width/getResources().getDisplayMetrics().density>=1040?4:3, gap=dp(this, 16), tileWidth=(width-columns*gap)/columns,
                tileHeight=Math.max(dp(this, 240), (height-gap-dp(this, 8))/2);
        LinearLayout strip=(LinearLayout) favoritesScroll.getChildAt(0);
        for (int c=0;c<strip.getChildCount();c++) {
            LinearLayout column=(LinearLayout) strip.getChildAt(c);
            for (int r=0;r<column.getChildCount();r++) {
                View tile=column.getChildAt(r);
                LinearLayout.LayoutParams size=(LinearLayout.LayoutParams) tile.getLayoutParams();
                if (size.width!=tileWidth||size.height!=tileHeight) {
                    size.width=tileWidth;
                    size.height=tileHeight;
                    tile.setLayoutParams(size);
                }
            }
        }
    }

    private void deviceSearchKeyboardLayout() {
        if (scrollView==null) return;
        int inset=0;
        if (deviceSearchFocused()) {
            android.graphics.Rect visible=new android.graphics.Rect();
            View decor=getWindow().getDecorView();
            decor.getWindowVisibleDisplayFrame(visible);
            int covered=Math.max(0, decor.getRootView().getHeight()-visible.bottom);
            if (covered>dp(this, 120)) inset=covered;
        }
        if (scrollView.getPaddingBottom()!=inset) {
            scrollView.setPadding(scrollView.getPaddingLeft(), scrollView.getPaddingTop(), scrollView.getPaddingRight(), inset);
            if (deviceSearchFocused()) alignDeviceSearch(deviceSearchInput);
        }
    }

    private void alignDeviceSearch(EditText input) {
        scrollView.post(()->{
            if (deviceSearchInput==input&&input.isAttachedToWindow()&&input.hasFocus()) scrollView.scrollTo(0, input.getTop());
        });
    }

    boolean deviceSearchFocused() {
        return page.equals("settings")&&settingsTab.equals("entities")&&deviceSearchInput!=null&&deviceSearchInput.hasFocus();
    }

    void entitySettingsList(LinearLayout listing) {
        final int generation=++deviceSearchGeneration;
        final JSONObject rootSnapshot=config.data;
        final long revision=modelRevision;
        final String query=entitySettingsQuery;
        final int visit=deviceSearchVisit;
        final int objectCount=knx.objects.length();
        deviceSearchWorker.execute(()->{
            try {
                long began=SystemClock.elapsedRealtime();
                if (deviceSearchIndex==null||deviceSearchIndexVisit!=visit||deviceSearchRoot!=rootSnapshot
                        ||deviceSearchObjectCount!=objectCount) {
                    JSONObject objects;
                    synchronized (knx) {
                        objects=JsonTree.copy(knx.objects);
                    }
                    deviceSearchIndex=new DeviceSearchIndex(new Config(rootSnapshot), objects, new HashMap<>(ha.states));
                    deviceSearchRoot=rootSnapshot;
                    deviceSearchObjectCount=objectCount;
                    deviceSearchIndexVisit=visit;
                }
                List<String> ids=deviceSearchIndex.find(query);
                android.util.Log.i("DahoamSearch", "worker_ms="+(SystemClock.elapsedRealtime()-began)+" matches="+ids.size());
                handler.post(()->{
                    if (isDestroyed()||deviceSearchListing!=listing||generation!=deviceSearchGeneration) return;
                    if (config.data!=rootSnapshot||modelRevision!=revision) {
                        entitySettingsList(listing);
                        return;
                    }
                    long uiBegan=SystemClock.elapsedRealtime();
                    renderEntitySettingsList(listing, ids);
                    android.util.Log.i("DahoamSearch", "apply_ms="+(SystemClock.elapsedRealtime()-uiBegan));
                });
            } catch (Exception error) {
                handler.post(()->{
                    if (deviceSearchListing!=listing||generation!=deviceSearchGeneration||isDestroyed()) return;
                    listing.removeAllViews();
                    listing.addView(text(this, "Geräteliste konnte nicht geladen werden", 16, MUTED));
                });
            }
        });
    }

    private void renderEntitySettingsList(LinearLayout listing, List<String> ids) {
        listing.removeAllViews();
        if (ids.isEmpty()) {
            listing.addView(text(this, "Keine passenden Geräte", 16, MUTED));
            return;
        }
        int haMatches=0;
        for (String key:ids) if (key.startsWith("ha:")) haMatches++;
        listing.addView(text(this, ids.size()+" Geräte gefunden · "+haMatches+" HA · "+(ids.size()-haMatches)+" KNX", 12, MUTED));
        gap(listing, 8);
        if (entitySettingsOffset>=ids.size()) entitySettingsOffset=0;
        int end=Math.min(ids.size(), entitySettingsOffset+12);
        for (int i=entitySettingsOffset;i<end;i++) {
            String key=ids.get(i);
            boolean local=key.startsWith("knx:");
            String id=key.substring(local?4:3);
            JSONObject model=local?config.binding(id):entityModel(id);
            String name=model.optString("name", local?knx.title(id):HaCommands.attrs(ha.states.get(id)).optString("friendly_name", id));
            LinearLayout line=row(this), labels=column(this);
            line.setPadding(0, dp(this, 2), 0, dp(this, 2));
            labels.addView(text(this, name, 17, TEXT));
            gap(labels, 6);
            String source=local?"KNX lokal":EntitySync.source(model).equals("knx")?"KNX lokal":EntitySync.source(model)
                    .equals("ha")?"Home Assistant":"Nur Anzeige";
            labels.addView(text(this, config.roomName(model.optString("room"))+" · "+source, 12, MUTED));
            line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            String presentationKey=local?panelKnxKey(id):PanelLayout.entity(id);
            CheckBox shown=new CheckBox(this);
            shown.setText("Anzeigen");
            shown.setTextSize(18);
            shown.setMinHeight(dp(this, 56));
            shown.setContentDescription("Auf Touchpanel anzeigen: "+id);
            shown.setChecked(panelLayout().shown(presentationKey)&&!model.optBoolean("hidden"));
            shown.setOnCheckedChangeListener((button, checked)->{
                try {
                    if (!savePanelLayout(panelLayout().visibility(presentationKey, checked))) return;
                    if (!local&&checked&&model.optBoolean("hidden")) {
                        entityModel(id).remove("hidden");
                        save();
                    }
                    entitySettingsList(listing);
                } catch (Exception error) {
                    message("Sichtbarkeit konnte nicht gespeichert werden");
                }
            });
            line.addView(shown);
            FrameLayout star=favoriteButton(local, id);
            star.setTag("Favorit umschalten: "+id);
            star.setContentDescription("Favorit umschalten: "+id);
            line.addView(star);
            TextView edit=button(this, "Bearbeiten", ()->{
                if (local) editBinding(id);
                else editEntity(id);
            });
            edit.setContentDescription("Gerät einrichten: "+id);
            line.addView(edit);
            listing.addView(line);
            gap(listing, 12);
        }
        if (ids.size()>12) {
            LinearLayout pages=row(this);
            TextView previous=button(this, "‹ Zurück", ()->{
                entitySettingsOffset=Math.max(0, entitySettingsOffset-12);
                entitySettingsList(listing);
            });
            previous.setEnabled(entitySettingsOffset>0);
            pages.addView(previous);
            pages.addView(text(this, (entitySettingsOffset+1)+"–"+end+" / "+ids.size(), 12, MUTED));
            TextView next=button(this, "Weiter ›", ()->{
                entitySettingsOffset+=12;
                entitySettingsList(listing);
            });
            next.setEnabled(end<ids.size());
            pages.addView(next);
            listing.addView(pages);
        }
    }

    private void editEntity(String entity) {
        JSONObject model=entityModel(entity);
        LinearLayout form=form();
        EditText name=labeledField(form, "ANZEIGENAME", "Name", model.optString("name", entity));
        form.addView(text(this, "RAUM", 12, MUTED));
        Spinner room=roomsSpinner(form, model.optString("room"));
        gap(form, 12);
        form.addView(text(this, "STEUERUNGSQUELLE", 12, MUTED));
        List<String> sources=Arrays.asList("Home Assistant", "KNX lokal (bevorzugt)", "Nur Anzeige");
        String source=EntitySync.source(model);
        Spinner transport=spinner(form, sources, source.equals("knx")?1:source.equals("display")?2:0);
        transport.setContentDescription("Steuerungsquelle");
        List<String> labels=new ArrayList<>(), uids=new ArrayList<>();
        labels.add("KNX-Objekt auswählen");
        uids.add("");
        int selected=0;
        for (String uid:visibleKnxIds()) {
            String owner=mappedOwner(uid);
            if (!EntitySync.compatible(entity, knx.metadata(uid))||!owner.isEmpty()&&!owner.equals(entity)) continue;
            String slotName=KnxSlots.name(KnxChannels.display(config, knx.metadata(uid), uid), config.binding(uid));
            labels.add((slotName.isEmpty()?knx.title(uid):slotName)+" · "+uid);
            uids.add(uid);
            if (uid.equals(model.optString("knx_uid"))) selected=uids.size()-1;
        }
        form.addView(text(this, "KNX-ZUORDNUNG", 12, MUTED));
        Spinner object=spinner(form, labels, selected);
        object.setContentDescription("Lokales KNX-Objekt");
        object.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long itemId) {
                String selectedUid=uids.get(position);
                if (!selectedUid.isEmpty()) transport.setSelection(1);
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        CheckBox favorite=new CheckBox(this);
        favorite.setTextSize(19);
        favorite.setMinHeight(dp(this, 56));
        favorite.setText("In Favoriten anzeigen");
        favorite.setChecked(model.optBoolean("favorite"));
        form.addView(favorite);
        gap(form, 8);

        TextView hardware=button(this, "Tasten & Drehrad", ()->{});
        form.addView(hardware);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Gerät & Steuerung").setView(scrollForm(form))
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        hardware.setOnClickListener(v->{
            dialog.dismiss();
            hardwareContext="ha:"+entity;
            settingsTab="rotary";
            go("settings");
        });
        showForm(dialog, ()->{
            if (name.getText().toString().trim().isEmpty()) {
                name.setError("Bitte einen Anzeigenamen eingeben");
                return;
            }
            try {
                int choice=transport.getSelectedItemPosition();
                String uid=uids.get(object.getSelectedItemPosition());
                if (choice==1&&uid.isEmpty()) {
                    message("Bitte ein passendes KNX-Objekt auswählen");
                    return;
                }
                Config next=new Config(config.data);
                JSONObject m=next.haEntities().optJSONObject(entity);
                if (m==null) {
                    m=new JSONObject().put("entity_id", entity);
                    next.haEntities().put(entity, m);
                }
                m.put("name", name.getText().toString().trim()).put("favorite", favorite.isChecked())
                        .put("name_override", model.optBoolean("name_override")||!name.getText().toString().trim()
                        .equals(model.optString("name", entity))).put("room", roomId(room.getSelectedItemPosition()))
                        .put("room_override", true);
                EntitySync.mapKnx(next, entity, choice==1?uid:"");
                if (choice==2) m.put("source", "display");
                store.save(next);
                config=next;
                dialog.dismiss();
                render();
            } catch (Exception e) {
                message("Gerätezuordnung konnte nicht gespeichert werden");
            }
        });
    }

    void saveDisplays() {
        modelRevision++;
        homePlan=null;
        try {
            store.write("displays.json", displays);
        } catch (Exception e) {
            message("Anzeigen konnten nicht gespeichert werden");
        }
    }
}
