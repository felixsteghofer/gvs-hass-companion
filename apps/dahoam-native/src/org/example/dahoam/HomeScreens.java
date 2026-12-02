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

/** Home, rooms, floors, device lists and the KNX inventory. */
abstract class HomeScreens extends DashboardState {
    void home() {
        pageBadges(FavoriteBadges.HOME, layoutEditScope.equals("locations"));
        if (config.rooms().length()==0) {
            addHomeClock(content);
            empty("Dein Zuhause einrichten", "Etagen und Räume am Tablet anlegen oder aus Home Assistant übernehmen.");
            content.addView(button(this, "Einrichtung öffnen", ()->go("settings")));
            return;
        }
        boolean editing=layoutEditScope.equals("locations");
        LocationOrder ordering=locationOrdering();
        LinearLayout layout=row(this);
        layout.setGravity(Gravity.TOP);
        content.addView(layout, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout overview=column(this);
        LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(dp(this, 250), -2);
        op.rightMargin=dp(this, 28);
        layout.addView(overview, op);
        addHomeClock(overview);
        TextView hello=text(this, "Dein Zuhause im Blick", 19, TEXT);
        if (!homeClockShown()&&!layoutEditScope.equals("locations")) {
            overview.addView(hello);
            gap(overview, 18);
        }
        summary(overview, "Beleuchtung", lightSummary(), "lamp", AMBER, ()->{
            page="devices";
            if (homeCards().has("active")) openHomeTopic("active");
            else {
                filter="Licht";
                render();
            }
        });
        summary(overview, "Beschattung", coverSummary(), "blinds", BLUE, ()->{
            page="devices";
            filter="Beschattung";
            render();
        });
        summary(overview, "Raumklima", climateSummary(), "climate", GREEN, ()->{
            page="devices";
            filter="Raumklima";
            render();
        });
        if (energyRoles()||homeCards().has("energy")) summary(overview, "Energie", energySummary(), "energy", GREEN,
                ()->openHomeTopic("energy"));

        if (editing) for (int i=0;i<overview.getChildCount();i++) if (!(overview.getChildAt(i) instanceof ClockCard)) overview.getChildAt(i)
                .setOnClickListener(null);
        LinearLayout floors=column(this);
        layout.addView(floors, new LinearLayout.LayoutParams(0, -2, 1));
        // Floors side by side only while each still fits two readable room tiles; at larger scales they stack.
        float floorsWidth=getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density
                -(sidebarVisible?244:0)-52-278;
        int floorsPerRow=floorsWidth>=2*(2*170+18)?2:1, roomColumns=floorsPerRow==2?2:Math.max(2, Math.min(4, (int) (floorsWidth/170)));
        boolean statsReady=homeStatsConfig!=null;
        homeHiddenRooms=hiddenRoomSignature();
        LinearLayout floorRow=null;
        int group=0, shownRooms=0;
        List<JSONObject> ordered=new ArrayList<>();
        for (int f=0;f<config.floors().length();f++) ordered.add(config.floors().optJSONObject(f));
        ordered.add(null);
        for (JSONObject floor:ordered) {
            String fid=floor==null?"":floor.optString("id"), floorKey=PanelLayout.location(true, fid);
            boolean floorShown=floor==null||panelLayout().shown(floorKey);
            if (!editing&&!floorShown) continue;
            List<JSONObject> rooms=new ArrayList<>();
            for (int i=0;i<config.rooms().length();i++) {
                JSONObject r=config.rooms().optJSONObject(i);
                if (r.optString("floor").equals(fid)&&(editing||panelLayout().shown(PanelLayout.location(false, r.optString("id")))
                        &&!(statsReady&&roomEmpty(r.optString("id"))))) rooms.add(r);
            }
            if (rooms.isEmpty()) continue;
            if (group++%floorsPerRow==0) {
                floorRow=row(this);
                floorRow.setGravity(Gravity.TOP);
                floors.addView(floorRow, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout fc=column(this);
            fc.setAlpha(floorShown?1:.4f);
            LinearLayout heading=row(this);
            heading.addView(text(this, floor==null?"Weitere Räume":floor.optString("name"), 19, TEXT),
                    new LinearLayout.LayoutParams(0, -2, 1));
            fc.addView(heading, new LinearLayout.LayoutParams(-1, dp(this, 56)));
            gap(fc, 16);
            if (floor!=null) {
                fc.setContentDescription("Etage: "+fid);
                ordering.attachLongPress(true, fid, "", floor.optString("name"), fc, ()->enterLayoutEdit("locations"));
                if (editing) {
                    fc.setTag(R.id.layout_visibility, floorShown);
                    fc.setOnClickListener(v->togglePresentation(floorKey));
                    heading.addView(ordering.attach(true, fid, "", floor.optString("name"), fc, heading));
                }
            }
            LinearLayout rr=null;
            for (int i=0;i<rooms.size();i++) {
                if (i%roomColumns==0) {
                    rr=row(this);
                    fc.addView(rr, new LinearLayout.LayoutParams(-1, -2));
                }
                JSONObject r=rooms.get(i);
                String id=r.optString("id"), key=PanelLayout.location(false, id);
                boolean shown=panelLayout().shown(key);
                if (shown&&floorShown) shownRooms++;
                FrameLayout tile=new FrameLayout(this);
                tile.setBackground(outline(PANEL, dp(this, 16)));
                tile.setContentDescription("Raum: "+id);
                tile.setAlpha(shown?1:.4f);
                tile.setMinimumHeight(dp(this, 152));
                LinearLayout c=column(this);
                c.setGravity(Gravity.CENTER);
                c.setMinimumHeight(dp(this, 152));
                c.setPadding(dp(this, 10), dp(this, 16), dp(this, 10), dp(this, 16));
                tile.addView(c, new FrameLayout.LayoutParams(-1, -2));
                ordering.attachLongPress(false, id, fid, r.optString("name"), tile, ()->enterLayoutEdit("locations"));
                if (editing) {
                    tile.setTag(R.id.layout_visibility, shown);
                    View grip=ordering.attach(false, id, fid, r.optString("name"), tile, tile);
                    FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(dp(this, 48), dp(this, 48), Gravity.TOP|Gravity.RIGHT);
                    pos.topMargin=pos.rightMargin=dp(this, 8);
                    tile.addView(grip, pos);
                }
                c.addView(Icons.view(this, Icons.room(r.optString("icon"), r.optString("name")), BLUE, 32, false));
                gap(c, 12);
                TextView title=text(this, r.optString("name"), 14, TEXT);
                title.setGravity(Gravity.CENTER);
                Widgets.fitLongestWord(title);
                c.addView(title);
                gap(c, 7);
                TextView subtitle=text(this, roomStatus(id), 11, MUTED);
                homeRoomLabels.put(id, subtitle);
                subtitle.setGravity(Gravity.CENTER);
                c.addView(subtitle);
                TextView activity=text(this, roomActivity(id), 11, AMBER);
                activity.setGravity(Gravity.CENTER);
                activity.setPadding(0, dp(this, 4), 0, 0);
                activity.setVisibility(activity.getText().length()==0?View.GONE:View.VISIBLE);
                homeRoomActivity.put(id, activity);
                c.addView(activity);
                tile.setOnClickListener(v->{
                    if (editing) togglePresentation(key);
                    else {
                        layoutEditScope="";
                        room=id;
                        page="room";
                        displayOffset=0;
                        render();
                    }
                });
                addCard(rr, tile);
            }
            if (rr!=null) completeRow(rr, roomColumns);
            LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0, -2, 1);
            fp.rightMargin=dp(this, 18);
            fp.bottomMargin=dp(this, 24);
            floorRow.addView(fc, fp);
        }
        if (floorRow!=null) completeRow(floorRow, floorsPerRow);
        if (shownRooms==0&&!editing) {
            content.addView(button(this, "Räume bearbeiten", ()->enterLayoutEdit("locations")));
        }
        int unassigned=homeCards().in("unassigned").size();
        for (String uid:roomIds("")) if (mappedOwner(uid).isEmpty()) unassigned++;
        if (unassigned>0) {
            gap(content, 20);
            content.addView(button(this, "Geräte ohne Raum · "+unassigned, ()->openHomeTopic("unassigned")));
        }
    }

    int floorRoomCount(String fid) {
        int n=0;
        for (int i=0;i<config.rooms().length();i++) if (config.rooms().optJSONObject(i).optString("floor").equals(fid)) n++;
        return n;
    }

    private void summary(LinearLayout parent, String title, String value, String icon, int color, Runnable action) {
        LinearLayout c=card(this);
        c.setContentDescription("Zuhause: "+title);
        c.setPadding(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 16));
        LinearLayout line=row(this);
        line.addView(Icons.view(this, icon, color, 42, true));
        LinearLayout labels=column(this);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin=dp(this, 14);
        line.addView(labels, lp);
        labels.addView(text(this, title, 15, TEXT));
        gap(labels, 6);
        TextView valueLabel=text(this, value, 13, MUTED);
        labels.addView(valueLabel);
        homeSummaryLabels.put(icon, valueLabel);
        c.addView(line);
        c.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin=dp(this, 12);
        parent.addView(c, p);
    }

    private void setLabel(TextView view, String value) {
        if (view!=null&&!value.contentEquals(view.getText())) view.setText(value);
    }

    private String hiddenRoomSignature() {
        if (homeStatsConfig==null) return "";
        StringBuilder out=new StringBuilder("ready");
        for (int i=0;i<config.rooms().length();i++) {
            String id=config.rooms().optJSONObject(i).optString("id");
            if (roomEmpty(id)) out.append('|').append(id);
        }
        return out.toString();
    }

    void refreshHomeLabels() {
        if (!layoutEditScope.equals("locations")&&!hiddenRoomSignature().equals(homeHiddenRooms)) {
            render();
            return;
        }
        long started=SystemClock.elapsedRealtime();
        renderVisible=null;
        renderOwners=null;
        renderRoomCounts=null;
        renderRoomStatus=null;
        for (Map.Entry<String, TextView> e:homeRoomLabels.entrySet()) setLabel(e.getValue(), roomStatus(e.getKey()));
        for (Map.Entry<String, TextView> e:homeRoomActivity.entrySet()) {
            String value=roomActivity(e.getKey());
            setLabel(e.getValue(), value);
            e.getValue().setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
        }
        setLabel(homeSummaryLabels.get("lamp"), lightSummary());
        setLabel(homeSummaryLabels.get("blinds"), coverSummary());
        setLabel(homeSummaryLabels.get("climate"), climateSummary());
        setLabel(homeSummaryLabels.get("energy"), energySummary());
        setLabel(badge, (knx.mock?(knx.live()?"KNX · SIMULATION · online":"KNX · SIMULATION · offline")
                :(knx.live()?"● KNX verbunden":"○ KNX offline"))+(knx.interactionTest?" · Testmodus":"")+(ha.ready
                ?(ha.mock?"   HA · SIMULATION":"   HA live"):"   HA offline"));
        badge.setTextColor(knx.live()?CYAN:MUTED);
        if (getIntent().getBooleanExtra("profile_ui", false)) android.util.Log.i("DahoamUi",
                "home_refresh_ms="+(SystemClock.elapsedRealtime()-started));
    }

    private String roomStatus(String rid) {
        requestHomeStats();
        int devices=homeStats.rooms.getOrDefault(rid, 0);
        if (homeStatsConfig==null&&!homeStats.status.containsKey(rid)) return "…";
        return homeStats.status.containsKey(rid)?homeStats.status.get(rid):devices+(devices==1?" Gerät":" Geräte");
    }

    /** What is going on in a room right now: lights on and open windows or doors; empty when all is quiet. */
    private String roomActivity(String rid) {
        int lights=homeStats.lightsOn.getOrDefault(rid, 0), open=homeStats.openings.getOrDefault(rid, 0);
        List<String> parts=new ArrayList<>();
        if (lights>0) parts.add(lights==1?"1 Licht an":lights+" Lichter an");
        if (open>0) parts.add(open==1?"1 offen":open+" offen");
        return String.join(" · ", parts);
    }

    /** No device, card or panel card would be shown in this room (hidden only once the counts are known). */
    private boolean roomEmpty(String rid) {
        return homeStats.rooms.getOrDefault(rid, 0)==0&&homeCards().in("room:"+rid).isEmpty()
                &&RoomLighting.in(config, rid, false).isEmpty()&&!PanelCards.room(config, rid);
    }

    private String lightSummary() {
        if (!knx.live()&&!ha.ready) return "Status unbekannt";
        if (homeStatsConfig==null) return "…";
        int on=countOn();
        return on==0?"Alle aus":on==1?"1 eingeschaltet":on+" eingeschaltet";
    }

    private String coverSummary() {
        requestHomeStats();
        if (homeStatsConfig==null) return "…";
        if (homeStats.coversKnown==0) return homeStats.covers==1?"1 Gerät":homeStats.covers+" Geräte";
        return homeStats.coversOpen==0?"Alle geschlossen":homeStats.coversOpen+" offen · "+(homeStats.coversKnown-homeStats.coversOpen)+" zu";
    }

    private String climateSummary() {
        requestHomeStats();
        if (homeStatsConfig==null) return "…";
        double average=homeStats.averageTemperature();
        if (!Double.isFinite(average)) return homeStats.climate==1?"1 Gerät":homeStats.climate+" Geräte";
        String value="Ø "+SensorPresentation.decimal(average, 1)+" °C";
        return homeStats.heating==0?value:value+" · "+homeStats.heating+(homeStats.heating==1?" heizt":" heizen");
    }

    private boolean energyRoles() {
        EnergyPrefs prefs=new EnergyPrefs(config.data.optJSONObject("energy"));
        for (String role:EnergyPrefs.ROLES) if (!prefs.entity(role).isEmpty()) return true;
        return false;
    }

    /** The first assigned power role with a reading: solar, then grid import, then house consumption. */
    private String energySummary() {
        EnergyPrefs prefs=new EnergyPrefs(config.data.optJSONObject("energy"));
        String[][] roles={{"solar", "PV"}, {"grid_import", "Netz"}, {"home", "Haus"}};
        if (ha.ready) for (String[] role:roles) {
            String id=prefs.entity(role[0]);
            JSONObject state=id.isEmpty()?null:ha.states.get(id);
            if (state!=null&&SensorPresentation.available(state)&&EnergyPrefs.power(state)) {
                displayedHaEntities.add(id);
                return role[1]+" "+EnergyPrefs.reading(id, state);
            }
        }
        return "Verbrauch & Erzeugung";
    }

    String mappedOwner(String uid) {
        if (renderOwners==null) {
            renderOwners=new HashMap<>();
            Iterator<String> keys=config.haEntities().keys();
            while (keys.hasNext()) {
                String entity=keys.next(), object=entityModel(entity).optString("knx_uid");
                if (!object.isEmpty()) renderOwners.put(object, entity);
            }
        }
        String entity=renderOwners.get(uid);
        return entity==null?"":entity;
    }

    List<String> visibleKnxIds() {
        if (renderVisible==null) {
            renderVisible=new ArrayList<>();
            Set<String> shown=KnxSlots.shownNames(config);
            for (String id:knx.ids()) {
                JSONObject display=KnxChannels.display(config, knx.metadata(id), id), binding=config.binding(id);
                boolean mapped=!mappedOwner(id).isEmpty();
                if (KnxSlots.visible(display, binding, mapped, config.data.optBoolean("show_unnamed_knx"))
                        &&!KnxSlots.shadowed(display, binding, mapped, shown)) renderVisible.add(id);
            }
        }
        return renderVisible;
    }

    int unnamedKnxCount() {
        int count=0;
        for (String id:knx.ids()) if (!KnxSlots.visible(KnxChannels.display(config, knx.metadata(id), id), config.binding(id),
                !mappedOwner(id).isEmpty(), false)) count++;
        return count;
    }

    void toggleUnnamedKnx() {
        try {
            config.data.put("show_unnamed_knx", !config.data.optBoolean("show_unnamed_knx"));
            save();
            render();
        } catch (Exception e) {
            message("Ansicht konnte nicht gespeichert werden");
        }
    }

    private int countOn() {
        requestHomeStats();
        return homeStats.on;
    }

    private int countCategory(String c) {
        requestHomeStats();
        return c.equals("Beschattung")?homeStats.covers:homeStats.climate;
    }

    List<String> roomIds(String room) {
        List<String> ids=new ArrayList<>();
        for (String id:visibleKnxIds()) if (config.binding(id).optString("room").equals(room)&&panelLayout()
                .shown(panelKnxKey(id))) ids.add(id);
        return ids;
    }

    boolean editingDevices(String scope) {
        return layoutEditScope.equals("devices:"+scope);
    }

    void finishLayoutEdit() {
        long began=SystemClock.elapsedRealtime();
        handler.removeCallbacks(refreshPage);
        refreshQueued=false;
        layoutEditScope="";
        render();
        android.util.Log.i("DahoamOrder", "stage=finish ui_ms="+(SystemClock.elapsedRealtime()-began));
    }

    void enterLayoutEdit(String scope) {
        handler.removeCallbacks(refreshPage);
        refreshQueued=false;
        layoutEditScope=scope;
        modal=false;
        render();
    }

    void togglePresentation(String key) {
        try {
            if (savePanelLayout(panelLayout().visibility(key, !panelLayout().shown(key)))) render();
        } catch (Exception error) {
            message("Sichtbarkeit konnte nicht gespeichert werden");
        }
    }

    LocationOrder locationOrdering() {
        if (layoutOrdering!=null) layoutOrdering.close();
        LocationOrder result=new LocationOrder(scrollView, new LocationOrder.Host() {
            public boolean move(boolean floor, String source, String target, boolean after) {
                try {
                    long began=SystemClock.elapsedRealtime();
                    if (!config.moveLocation(floor, source, target, after)) return false;
                    modelRevision++;
                    PresentationPatch patch=PresentationPatch.order(floor, config.data.getJSONArray(floor?"floors":"rooms"));
                    persistPresentation(patch, config.data.opt(patch.section));
                    android.util.Log.i("DahoamOrder", "stage=apply kind="+patch.section+" ui_ms="+(SystemClock.elapsedRealtime()-began));
                    return true;
                } catch (Exception error) {
                    message("Reihenfolge konnte nicht gespeichert werden");
                    return false;
                }
            }
            public void busy(boolean active) {
                modal=active;
            }
            public void refresh() {
                render();
            }
        });
        layoutOrdering=result;
        return result;
    }

    PanelLayout panelLayout() {
        JSONObject prefs=config.data.optJSONObject("panel_layout");
        if (cachedPanelLayout==null||cachedPanelPrefs!=prefs) {
            cachedPanelPrefs=prefs;
            cachedPanelLayout=new PanelLayout(prefs);
        }
        return cachedPanelLayout;
    }

    private String panelKey(JSONObject card) {
        return card.has("knx_only")?panelKnxKey(card.optString("knx_only")):card.optString("entity_id")
                .isEmpty()?PanelLayout.card(card):PanelLayout.entity(card.optString("entity_id"));
    }

    String panelKnxKey(String uid) {
        String owner=mappedOwner(uid);
        return owner.isEmpty()?PanelLayout.knx(uid):PanelLayout.entity(owner);
    }

    boolean panelShown(JSONObject card) {
        String entity=card.optString("entity_id");
        return (entity.isEmpty()||!entityModel(entity).optBoolean("hidden"))&&panelLayout().shown(panelKey(card));
    }

    boolean savePanelLayout(JSONObject prefs) {
        long began=SystemClock.elapsedRealtime();
        try {
            PresentationPatch patch=PresentationPatch.layout(prefs);
            config.presentation("panel_layout", prefs);
            modelRevision++;
            persistPresentation(patch, prefs);
            android.util.Log.i("DahoamOrder", "stage=apply kind=panel_layout ui_ms="+(SystemClock.elapsedRealtime()-began));
            return true;
        } catch (Exception error) {
            message("Touchpanel-Ansicht konnte nicht gespeichert werden");
            return false;
        }
    }

    void persistPresentation(PresentationPatch patch, Object expected) {
        modelWorker.execute(()->{
            long began=SystemClock.elapsedRealtime();
            try {
                synchronized (store) {
                    if (patch.current(config)!=expected) return;
                    JSONObject latest;
                    try {
                        latest=store.read("config.json");
                    } catch (FileNotFoundException missing) {
                        latest=Config.empty().data;
                    }
                    patch.apply(latest);
                    Config.validate(latest);
                    store.write("config.json", latest);
                }
                android.util.Log.i("DahoamOrder", "stage=persist kind="+patch.section+" worker_ms="+(SystemClock.elapsedRealtime()-began));
            } catch (Exception error) {
                android.util.Log.w("DahoamOrder", "Presentation save failed: "+error.getClass().getSimpleName());
                handler.post(()->{
                    if (!isDestroyed()) message("Änderung konnte nicht gespeichert werden. Bitte erneut speichern.");
                });
            }
        });
    }

    /**
     * A room: a back arrow before the room name returns to Zuhause, like the sidebar's Zuhause entry. Room settings and the
     * badge editor appear only while the room is arranged (long-press a device).
     */
    void roomView() {
        FrameLayout back=headerButton(this, "chevron-left", "Zurück zu Zuhause", ()->go("home"));
        LinearLayout.LayoutParams backSize=new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56));
        backSize.rightMargin=dp(this, 12);
        headerStart.addView(back, backSize);
        boolean editing=editingDevices(room);
        if (editing) headerEnd.addView(button(this, "Raum bearbeiten", ()->editRoom(room)));
        pageBadges(FavoriteBadges.room(room), editing);
        renderRoomDevices();
    }

    private void renderRoomDevices() {
        boolean editing=editingDevices(room);
        List<JSONObject> cards=new ArrayList<>();
        if (PanelCards.room(config, room)&&(editing||panelShown(PanelCards.card()))) cards.add(PanelCards.card());
        for (JSONObject custom:RoomLighting.in(config, room, false)) if (editing||panelShown(custom)) cards.add(custom);
        for (String uid:visibleKnxIds()) if (config.binding(uid).optString("room").equals(room)
                &&(editing||panelLayout().shown(panelKnxKey(uid)))&&mappedOwner(uid).isEmpty()) cards.add(data("knx_only", uid));
        for (JSONObject card:homeCards().in("room:"+room)) {
            conditionEntities.addAll(DashboardImport.dependencies(card));
            if ((editing||panelShown(card))&&(editing||DashboardImport.visible(card, ha.states))) cards.add(card);
        }
        List<String> sections=Arrays.asList("Beleuchtung", "Beschattung", "Raumklima", "Medien", "Roboter", "Kameras", "Schalter",
                "Aktionen", "Einstellungen", "Informationen", "Verläufe");
        cards.sort(Comparator.comparingInt(card->{
            String category=card.has("knx_only")?Capabilities.category(knx.metadata(card.optString("knx_only"))
                    .optString("ofun")):homeSection(card);
            if (category.equals("Licht")) category="Beleuchtung";
            if (category.equals("Szenen")) category="Aktionen";
            int index=sections.indexOf(category);
            return index<0?sections.size():index;
        }));
        // Scenes have no state worth a tile: they keep their own order and the room chooses how to show them (RoomScenes).
        List<JSONObject> scenes=new ArrayList<>();
        for (Iterator<JSONObject> it=cards.iterator();it.hasNext();) {
            JSONObject card=it.next();
            if (sceneCard(card)) {
                scenes.add(card);
                it.remove();
            }
        }
        String mode=panelLayout().sceneMode(room);
        if (!scenes.isEmpty()) {
            List<String> keys=new ArrayList<>();
            for (JSONObject card:scenes) keys.add(panelKey(card));
            List<String> sceneKeys=new ArrayList<>(new LinkedHashSet<>(keys));
            List<String> order=RoomScenes.order(panelLayout(), room, sceneKeys);
            scenes.sort(Comparator.comparingInt(card->order.indexOf(panelKey(card))));
            if (editing) {
                content.addView(sceneEditor(scenes, sceneKeys, room, mode));
                gap(content, 16);
            } else if (mode.equals(RoomScenes.BAR)) {
                content.addView(sceneRow(scenes, room));
                gap(content, 16);
            }
        }
        boolean sceneTiles=!editing&&!scenes.isEmpty()&&mode.equals(RoomScenes.TILES);
        if (!cards.isEmpty()||editing||scenes.isEmpty()||!mode.equals(RoomScenes.BAR)&&!sceneTiles) renderOrderedDevices(cards, room);
        if (sceneTiles) sceneTiles(scenes);
    }

    /** Scene tiles after the devices, in the scenes' own order; arranging happens in the scene section of edit mode. */
    private void sceneTiles(List<JSONObject> scenes) {
        if (content.getChildCount()>0) gap(content, 4);
        int columns=deviceColumns();
        LinearLayout line=null;
        for (int i=0;i<scenes.size();i++) {
            if (i%columns==0) {
                line=row(this);
                line.setGravity(Gravity.TOP);
                content.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            JSONObject card=scenes.get(i);
            LinearLayout tile=card.has("knx_only")?knxCard(card.optString("knx_only")):haCard(card);
            tile.setOnLongClickListener(v->{
                enterLayoutEdit("devices:"+room);
                return true;
            });
            addCard(line, tile);
        }
        if (line!=null) completeRow(line, columns);
    }

    /**
     * Edit mode: the room's scenes in a section of their own. Choose bar, tiles or hidden; tap a scene to show or hide it, drag
     * its grip to sort. Its own LocationOrder runs alongside the devices' one (separate drop targets, separate order scope).
     */
    private View sceneEditor(List<JSONObject> scenes, List<String> keys, String roomId, String mode) {
        LinearLayout block=card(this);
        LinearLayout head=row(this);
        TextView title=text(this, "Szenen", 18, TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        for (int i=0;i<RoomScenes.MODES.size();i++) {
            String option=RoomScenes.MODES.get(i);
            boolean selected=option.equals(mode);
            TextView choice=button(this, RoomScenes.MODE_NAMES.get(i), ()->{
                try {
                    if (!option.equals(panelLayout().sceneMode(roomId))&&savePanelLayout(panelLayout().sceneMode(roomId, option))) render();
                } catch (Exception error) {
                    message("Szenen-Anzeige konnte nicht gespeichert werden");
                }
            });
            choice.setSelected(selected);
            choice.setContentDescription("Szenen als "+RoomScenes.MODE_NAMES.get(i)+(selected?" (gewählt)":""));
            if (selected) {
                choice.setTextColor(CYAN);
                choice.setBackground(bg(NAV, dp(this, 12)));
            }
            head.addView(choice);
        }
        block.addView(head);
        gap(block, 6);
        block.addView(text(this, mode.equals(RoomScenes.HIDDEN)?"In diesem Raum werden keine Szenen angezeigt."
                :mode.equals(RoomScenes.TILES)?"Szenen erscheinen als Kacheln nach den Geräten."
                :"Szenen erscheinen als Leiste über den Geräten, bei vielen Szenen seitlich wischen.", 13, MUTED));
        block.addView(text(this, "Antippen zum Ein- oder Ausblenden, am Griff ziehen zum Sortieren.", 13, MUTED));
        gap(block, 12);
        if (sceneOrdering!=null) sceneOrdering.close();
        String scope=RoomScenes.scope(roomId);
        sceneOrdering=new LocationOrder(scrollView, new LocationOrder.Host() {
            public boolean move(boolean unused, String source, String target, boolean after) {
                try {
                    JSONObject next=panelLayout().move(scope, source, target, after, RoomScenes.order(panelLayout(), roomId, keys));
                    return next!=null&&savePanelLayout(next);
                } catch (Exception error) {
                    message("Reihenfolge konnte nicht gespeichert werden");
                    return false;
                }
            }
            public void busy(boolean active) {
                modal=active;
            }
            public void refresh() {
                render();
            }
        }, "Szene");
        String roomName=config.roomName(roomId);
        LinearLayout line=null;
        for (int i=0;i<scenes.size();i++) {
            if (i%4==0) {
                line=row(this);
                if (i>0) gap(block, 8);
                block.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            JSONObject card=scenes.get(i);
            String key=panelKey(card), label=sceneLabel(card, roomName);
            boolean shown=panelShown(card);
            LinearLayout chip=row(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(this, 12), 0, dp(this, 4), 0);
            chip.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7),
                    bg(NAV, dp(this, 14)), null));
            chip.addView(Icons.view(this, shown?"play":"eye-off", shown?CYAN:MUTED, 22, false));
            TextView t=text(this, label, 15, shown?TEXT:MUTED);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0, -2, 1);
            tp.leftMargin=dp(this, 10);
            chip.addView(t, tp);
            chip.setAlpha(shown?1:.5f);
            chip.setContentDescription(label+(shown?" ausblenden":" einblenden"));
            chip.setOnClickListener(v->{
                String entity=card.optString("entity_id");
                if (!shown&&!entity.isEmpty()&&entityModel(entity).optBoolean("hidden")) entityModel(entity).remove("hidden");
                try {
                    if (savePanelLayout(panelLayout().visibility(key, !shown))) render();
                } catch (Exception error) {
                    message("Sichtbarkeit konnte nicht gespeichert werden");
                }
            });
            View grip=sceneOrdering.attach(false, key, "scenes", label, chip, chip);
            LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48));
            gp.leftMargin=dp(this, 4);
            chip.addView(grip, gp);
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0, dp(this, 64), 1);
            if (i%4>0) size.leftMargin=dp(this, 10);
            line.addView(chip, size);
        }
        if (line!=null) for (int i=scenes.size()%4;i>0&&i<4;i++) {
            LinearLayout.LayoutParams filler=new LinearLayout.LayoutParams(0, 1, 1);
            filler.leftMargin=dp(this, 10);
            line.addView(new View(this), filler);
        }
        if (mode.equals(RoomScenes.HIDDEN)) for (int i=4;i<block.getChildCount();i++) block.getChildAt(i).setAlpha(.6f);
        return block;
    }

    private void renderOrderedDevices(List<JSONObject> cards, String scope) {
        boolean editing=editingDevices(scope);
        Set<String> unique=new LinkedHashSet<>();
        for (JSONObject card:cards) unique.add(panelKey(card));
        List<String> defaults=new ArrayList<>(unique);
        List<String> ordered=panelLayout().order(scope, defaults);
        Map<String, Integer> ranks=new HashMap<>();
        for (int i=0;i<ordered.size();i++) ranks.put(ordered.get(i), i);
        cards.sort(Comparator.comparingInt(card->ranks.get(panelKey(card))));
        if (cards.isEmpty()) {
            empty("Keine Geräte in dieser Ansicht", "Unter Einstellungen → Geräte kannst du Geräte anzeigen und als Favoriten markieren.");
            content.addView(button(this, "Geräte bearbeiten", ()->enterLayoutEdit("devices:"+scope)));
            return;
        }
        boolean horizontal=scope.equals(PanelLayout.FAVORITES);
        LinearLayout strip=null;
        if (horizontal) {
            favoritesScroll=new HorizontalScrollView(this);
            favoritesWidth=favoritesHeight=-1;
            favoritesScroll.setPadding(0, 0, 0, dp(this, 8));
            favoritesScroll.setContentDescription("Favoriten horizontal scrollen");
            favoritesScroll.setHorizontalScrollBarEnabled(true);
            strip=row(this);
            strip.setGravity(Gravity.TOP);
            favoritesScroll.addView(strip, new FrameLayout.LayoutParams(-2, -2));
            content.addView(favoritesScroll, new LinearLayout.LayoutParams(-1, -2));
        }
        LocationOrder ordering=new LocationOrder(horizontal?favoritesScroll:scrollView, new LocationOrder.Host() {
            public boolean move(boolean unused, String source, String target, boolean after) {
                try {
                    JSONObject next=panelLayout().move(scope, source, target, after, defaults);
                    return next!=null&&savePanelLayout(next);
                } catch (Exception error) {
                    message("Reihenfolge konnte nicht gespeichert werden");
                    return false;
                }
            }
            public void busy(boolean active) {
                modal=active;
            }
            public void refresh() {
                render();
            }
        }, "Gerät", horizontal);
        layoutOrdering=ordering;
        int columns=deviceColumns(), start=scope.equals(PanelLayout.DEVICES)?Math.min(displayOffset, Math.max(0, cards.size()-1)):0,
                end=scope.equals(PanelLayout.DEVICES)?Math.min(cards.size(), start+24):cards.size();
        LinearLayout line=null;
        for (int i=start;i<end;i++) {
            if (horizontal) {
                if ((i-start)%2==0) {
                    line=column(this);
                    strip.addView(line, new LinearLayout.LayoutParams(-2, -2));
                }
            } else if ((i-start)%columns==0) {
                line=row(this);
                line.setGravity(Gravity.TOP);
                content.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            JSONObject card=cards.get(i);
            LinearLayout tile=card.has("knx_only")?knxCard(card.optString("knx_only")):haCard(card);
            String key=panelKey(card), name=card.has("knx_only")?config.binding(card.optString("knx_only"))
                    .optString("name", knx.title(card.optString("knx_only"))):entityModel(card.optString("entity_id"))
                    .optString("name", card.optString("name", card.optString("entity_id")));
            boolean shown=panelShown(card);
            tile.setAlpha(shown?1:.35f);
            ordering.attachLongPress(true, key, scope, name, tile, ()->enterLayoutEdit("devices:"+scope));
            if (editing) {
                if (tile instanceof ClockCard)((ClockCard) tile).visibilityEditing(shown, ()->togglePresentation(key));
                tile.setTag(R.id.layout_visibility, shown);
                tile.setOnClickListener(v->{
                    String entity=card.optString("entity_id");
                    if (!shown&&!entity.isEmpty()&&entityModel(entity).optBoolean("hidden")) entityModel(entity).remove("hidden");
                    try {
                        if (savePanelLayout(panelLayout().visibility(key, !shown))) render();
                    } catch (Exception error) {
                        message("Sichtbarkeit konnte nicht gespeichert werden");
                    }
                });
                View grip=ordering.attach(true, key, scope, name, tile, tile);
                grip.getLayoutParams().height=dp(this, 48);
                if (tile instanceof CompactDeviceCard) {
                    CompactDeviceCard compact=(CompactDeviceCard) tile;
                    compact.editSlot.setVisibility(View.VISIBLE);
                    compact.editSlot.addView(grip, new FrameLayout.LayoutParams(dp(this, 48), dp(this, 48), Gravity.CENTER));
                    compact.actions.setVisibility(View.INVISIBLE);
                } else tile.addView(grip, 0);
            }

            if (horizontal) {
                float available=getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics()
                        .density-(sidebarVisible?244:0)-52;
                int height=Math.max(dp(this, 200), (Math.max(scrollView.getHeight(), dp(this, 424))-dp(this, 24))/2);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(this, (available-columns*16)/columns), height);
                if (tile instanceof ClockCard) {
                    tile.measure(View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    size.height=Math.max(size.height, tile.getMeasuredHeight());
                }
                size.rightMargin=dp(this, 16);
                size.bottomMargin=(i-start)%2==0?dp(this, 16):0;
                line.addView(tile, size);
            } else addCard(line, tile);
        }
        if (line!=null&&!horizontal) completeRow(line, columns);
        if (scope.equals(PanelLayout.DEVICES)&&cards.size()>24) {
            LinearLayout pages=row(this);
            pages.addView(button(this, "‹ Zurück", ()->{
                displayOffset=Math.max(0, start-24);
                render();
            }));
            pages.addView(text(this, (start+1)+"–"+end+" / "+cards.size(), 12, MUTED));
            pages.addView(button(this, "Weiter ›", ()->{
                displayOffset=end<cards.size()?end:0;
                render();
            }));
            content.addView(pages);
        }
    }

    void deviceView(boolean favorites) {
        if (favorites) {
            filter="Alle";
            inventoryDomain="";
            focusDevice="";
            favoriteBadges();
            renderDeviceSelection(true);
            return;
        }
        LinearLayout toolbar=row(this);
        for (String f:Arrays.asList("Alle", "Licht", "Beschattung", "Raumklima", "Szenen", "Weitere")) {
            TextView b=button(this, f, ()->{
                filter=f;
                inventoryDomain="";
                focusDevice="";
                displayOffset=0;
                render();
            });
            if (filter.equals(f)) {
                b.setTextColor(CYAN);
                b.setBackground(bg(NAV, dp(this, 12)));
            }
            toolbar.addView(b);
        }
        HorizontalScrollView hs=new HorizontalScrollView(this);
        hs.addView(toolbar);
        content.addView(hs);
        gap(content, 16);
        renderDeviceSelection(favorites);
    }

    private boolean deviceFilter(String id) {
        String domain=EntitySync.domain(id);
        return filter.equals("Alle")||filter.equals("Licht")&&domain.equals("light")||filter.equals("Beschattung")&&domain.equals("cover")
                ||filter.equals("Raumklima")&&Arrays.asList("climate", "fan").contains(domain)||filter.equals("Szenen")
                &&Arrays.asList("scene", "button", "input_button").contains(domain)||filter.equals("Weitere")
                &&!Arrays.asList("light", "cover", "climate", "fan", "scene", "button", "input_button").contains(domain);
    }

    private void renderDeviceSelection(boolean favorites) {
        String scope=favorites?PanelLayout.FAVORITES:PanelLayout.DEVICES;
        boolean editing=editingDevices(scope);
        List<JSONObject> cards=new ArrayList<>();
        if (favorites&&PanelCards.favorite(config)&&(editing||panelShown(PanelCards.card()))) cards.add(PanelCards.card());
        if (favorites) for (JSONObject custom:RoomLighting.in(config, "", true)) if (editing||panelShown(custom)) cards.add(custom);
        for (String uid:visibleKnxIds()) if (mappedOwner(uid).isEmpty()&&(editing||panelLayout().shown(panelKnxKey(uid)))
                &&(!favorites||config.binding(uid).optBoolean("favorite"))
                &&(filter.equals("Alle")||Capabilities.category(knx.metadata(uid).optString("ofun")).equals(filter)
                ||filter.equals("Weitere")&&KnxTypes.supported(knx.metadata(uid).optString("ofun")))&&inventoryDomain.isEmpty()
                &&focusDevice.isEmpty()) cards.add(data("knx_only", uid));
        List<String> entities=new ArrayList<>();
        Iterator<String> candidates=config.haEntities().keys();
        while (candidates.hasNext()) {
            String id=candidates.next();
            if (!favorites||entityModel(id).optBoolean("favorite")) entities.add(id);
        }
        Collections.sort(entities);
        // Like rooms: HA-hidden and diagnostic entities stay out of the list unless one device or maintenance is shown.
        boolean technical=!focusDevice.isEmpty()||inventoryDomain.equals("maintenance");
        for (String id:entities) {
            JSONObject model=entityModel(id);
            if (!favorites&&!technical&&!EntitySync.source(model).equals("knx")
                    &&(model.optBoolean("registry_hidden")||model.optBoolean("diagnostic"))) continue;
            if (deviceFilter(id)&&(editing||!model.optBoolean("hidden")&&panelLayout().shown(PanelLayout.entity(id)))
                    &&(!model.optBoolean("disabled")&&!model.optBoolean("removed")||EntitySync.source(model).equals("knx"))
                    &&(focusDevice.isEmpty()||focusDevice.equals(model.optString("device_id")))
                    &&(inventoryDomain.isEmpty()||inventoryMatches(id, model))) cards.add(data("entity_id", id));
        }
        renderOrderedDevices(cards, scope);
    }

    private void renderKnx(List<String> ids) {
        if (ids.isEmpty()) {
            empty("Keine KNX-Geräte in dieser Ansicht", "Geräte in den Einstellungen einem Raum zuordnen.");
            return;
        }
        for (String category:Arrays.asList("Licht", "Beschattung", "Raumklima", "Szenen", "Medien", "Energie", "Sensoren", "Aktionen",
                "Weitere")) {
            List<String> subset=new ArrayList<>();
            for (String id:ids) if (Capabilities.category(knx.metadata(id).optString("ofun")).equals(category)) subset.add(id);
            if (subset.isEmpty()) continue;
            section(category);
            int columns=deviceColumns();
            LinearLayout row=null;
            for (int i=0;i<subset.size();i++) {
                if (i%columns==0) {
                    row=row(this);
                    content.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                addCard(row, knxCard(subset.get(i)));
            }
            if (row!=null) completeRow(row, columns);
            gap(content, 14);
        }
    }

    double knxOpening(String id, String key) {
        try {
            return CoverCommands.opening(Double.parseDouble(knx.state(id, key)));
        } catch (Exception unknown) {
            return Double.NaN;
        }
    }

    private void sendTypedKnx(String uid, KnxTypes.Action action) {
        Runnable send=()->{
            if (buttonKnxAllowed(uid, action.key, action.value)) knx.command(uid, action.key, action.value);
        };
        if (action.confirm) {
            modal=true;
            new AlertDialog.Builder(this).setTitle(action.label+"?").setMessage(knx.title(uid))
                    .setPositiveButton("Ausführen", (d, w)->send.run()).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
                modal=false;
                changed();
            }).show();
        } else send.run();
    }

    String knxSummary(String uid) {
        List<KnxTypes.Reading> readings=KnxTypes.readings(knx.metadata(uid), hardwareKnxState(uid));
        String fun=knx.metadata(uid).optString("ofun");
        if (KnxTypes.valueSender(fun)) return "Aktion";
        if (KnxTypes.sensor(fun)) {
            String line=KnxTypes.summary(readings);
            return line.isEmpty()?"Noch kein Messwert":line;
        }
        StringBuilder out=new StringBuilder();
        int count=0;
        for (KnxTypes.Reading reading:readings) {
            if (count++>=2) break;
            if (out.length()>0) out.append(" · ");
            out.append(reading.label).append(" ").append(reading.display());
        }
        return out.length()==0?KnxTypes.category(knx.metadata(uid).optString("ofun")):out.toString();
    }

    LinearLayout knxCard(String id) {
        return knxCard(id, "");
    }

    LinearLayout knxCard(String id, String mappedEntity) {
        displayedKnx.add(id);
        if (!page.equals("detail")) return compactDeviceCard(mappedEntity.isEmpty()?data("knx_only", id):data("entity_id", mappedEntity));
        JSONObject meta=knx.metadata(id), binding=config.binding(id);
        String fun=meta.optString("ofun"),
                name=mappedEntity.isEmpty()?binding.optString("name", knx.title(id)):EntityNames.name(config, mappedEntity,
                ha.states.get(mappedEntity), knx.title(id));
        LinearLayout c=card(this);
        c.setContentDescription("KNX-Gerät: "+id);
        LinearLayout top=row(this);
        String category=Capabilities.category(fun);
        // Same fallback as the tile: an ETS placeholder such as "..." becomes "Licht 1.8".
        name=EntityNames.readable(name, (category.equals("Licht")?"Licht":category.equals("Beschattung")?"Beschattung":"Gerät")+" "+id);
        int tint=category.equals("Licht")?AMBER:category.equals("Raumklima")||KnxTypes.energy(fun)?GREEN:BLUE;
        View icon=Icons.view(this,
                category.equals("Licht")?"lamp":category.equals("Beschattung")?"blinds":category.equals("Raumklima")?"climate":category.equals("Szenen")?"scene":KnxTypes.icon(fun, name),
                tint, 42, true);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(this, 50), dp(this, 50));
        ip.rightMargin=dp(this, 12);
        top.addView(icon, ip);
        TextView label=text(this, name, 17, TEXT);
        label.setTag(DETAIL_TITLE);
        top.setTag(DETAIL_HEADER);
        top.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        sourceIndicator(top, "knx");
        c.addView(top);
        gap(c, 8);
        String power=knx.state(id, "a01");
        String state=!knx.live()?"Offline · Status unbekannt":power==null?"Status noch nicht gemeldet"
                :power.equals("1")?"Ein":power.equals("0")?"Aus":power;
        if (Capabilities.cover(fun)&&knx.live()) {
            double opening=knxOpening(id, "a02");
            state=Double.isFinite(opening)?"Öffnung · "+Math.round(opening)+" %":"Position unbekannt";
        }
        if (KnxTypes.supported(fun)) state=knx.live()?KnxTypes.category(fun):"Offline · Status unbekannt";
        // Covers show their state in the panel below; a second line would repeat it.
        // Covers, lights and scenes show their state in their own controls; a status line would repeat it.
        boolean unsupported=knx.live()&&power==null&&!Capabilities.light(fun)&&!Capabilities.cover(fun)&&!Capabilities.climate(fun)
                &&!fun.equals("44")&&!KnxTypes.supported(fun);
        if (!knx.live()||!(Capabilities.cover(fun)||Capabilities.light(fun)||fun.equals("44")||KnxTypes.music(fun)||Capabilities.climate(fun)
                ||KnxTypes.supported(fun)||unsupported))
            c.addView(text(this, state, 14, "1".equals(power)?CYAN:MUTED));
        gap(c, 8);
        if (Capabilities.light(fun)) {
            Boolean on="1".equals(power)?Boolean.TRUE:"0".equals(power)?Boolean.FALSE:null;
            gap(c, 4);
            c.addView(LightPanel.power(this, on, knx.live()&&!knx.busy(id), ()->knx.command(id, "c01", "1"), ()->knx.command(id, "c01", "0")));
        } else if (Capabilities.cover(fun)) {
            gap(c, 8);
            c.addView(knxCoverPanel(id, fun));
            gap(c, 8);
            c.addView(text(this, "Richtung und Stopp vor Ort prüfen", 11, MUTED));
        }
        if (Capabilities.relativeBrightness(fun)) {
            LinearLayout dim=row(this);
            for (boolean brighter:new boolean[]{false, true}) {
                TextView step=button(this, brighter?"Heller":"Dunkler", ()->{
                    knx.relativeStep(id, brighter);
                });
                step.setEnabled(knx.live()&&!knx.busy(id));
                dim.addView(step);
            }
            c.addView(dim);
        }
        if (Capabilities.brightness(fun)) {
            slider(c, id, "Helligkeit", "c03", "a02", 1);
            c.addView(LightPanel.presets(this, knxPercent(id, "c03", "a02"), knx.live()&&!knx.busy(id), p->knxPercentCommand(id, "c03", p)));
        }
        if (fun.equals("9")) slider(c, id, "Farbtemperatur", "c04", "a04", Math.max(1, Capabilities.number(meta, "ocfg", 100)));
        if (fun.equals("44")) {
            TextView run=primary(this, "▶  Szene ausführen", ()->knx.command(id, "c02", "1"));
            run.setMinHeight(dp(this, 72));
            run.setEnabled(buttonKnxAllowed(id, "c02", "1"));
            run.setAlpha(run.isEnabled()?1:.5f);
            gap(c, 8);
            c.addView(run, new LinearLayout.LayoutParams(-1, -2));
        }
        if (Capabilities.climate(fun)&&knx.live()) knxClimatePanel(c, id, meta);
        if (KnxTypes.music(fun)) {
            gap(c, 4);
            knxMediaPanel(c, id, meta, hardwareKnxState(id));
        } else if (KnxTypes.supported(fun)) {
            Map<String, String> values=hardwareKnxState(id);
            if (knx.live()) knxReadings(c, KnxTypes.readings(meta, values));
            List<KnxTypes.Action> actions=KnxTypes.actions(meta, values);
            if (!actions.isEmpty()) {
                gap(c, 4);
                LinearLayout line=row(this);
                for (int i=0;i<actions.size();i++) {
                    KnxTypes.Action command=actions.get(i);
                    TextView button=i==0?primary(this, "▶  "+command.label, ()->sendTypedKnx(id, command))
                            :button(this, command.label, ()->sendTypedKnx(id, command));
                    button.setEnabled(buttonKnxAllowed(id, command.key, command.value));
                    button.setAlpha(button.isEnabled()?1:.5f);
                    button.setMinHeight(dp(this, 72));
                    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, i==0?2:1);
                    if (i>0) p.leftMargin=dp(this, 8);
                    line.addView(button, p);
                }
                c.addView(line);
            }
        } else if (unsupported) {
            c.addView(text(this, "Dieser KNX-Objekttyp ("+(fun.isEmpty()?"unbekannt":fun)+") wird vom Panel noch nicht dargestellt.", 14, MUTED));
        }
        gap(c, 8);
        c.addView(text(this, config.roomName(binding.optString("room")), 11, MUTED));
        return c;
    }

    /** Room temperature, a setpoint stepper and the mode/profile choices the object's configuration offers. */
    private void knxClimatePanel(LinearLayout c, String id, JSONObject meta) {
        KnxClimate k=KnxClimate.of(meta, hardwareKnxState(id));
        LinearLayout top=row(this);
        top.setGravity(Gravity.TOP);
        LinearLayout now=column(this);
        now.addView(text(this, "Raumtemperatur", 13, MUTED));
        gap(now, 4);
        TextView current=text(this, KnxClimate.temperature(k.current), 46, Double.isFinite(k.current)?TEXT:MUTED);
        current.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        now.addView(current);
        LinearLayout badges=row(this);
        // Choices shown below already highlight the active mode/profile; badges only for read-only values.
        if (k.modeLabel()!=null&&!k.hasModes()) badges.addView(mediaBadge(k.modeLabel(), "1".equals(k.mode)?AMBER:BLUE));
        if (k.profileLabel()!=null&&!k.hasProfiles()) badges.addView(mediaBadge(k.profileLabel(), MUTED));
        if (badges.getChildCount()>0) {
            gap(now, 10);
            now.addView(badges);
        }
        top.addView(now, new LinearLayout.LayoutParams(0, -2, 1));
        if (k.hasSetpoint()) {
            LinearLayout target=column(this);
            target.addView(text(this, "Solltemperatur", 13, MUTED));
            gap(target, 6);
            LinearLayout line=row(this);
            line.setBackground(outline(BG, dp(this, 18)));
            line.setPadding(dp(this, 6), dp(this, 6), dp(this, 6), dp(this, 6));
            for (int direction:new int[]{-1, 0, 1}) {
                if (direction==0) {
                    TextView value=text(this, KnxClimate.temperature(k.setpoint), 32, TEXT);
                    value.setGravity(Gravity.CENTER);
                    value.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                    line.addView(value, new LinearLayout.LayoutParams(0, dp(this, 72), 1));
                    continue;
                }
                double next=k.next(direction);
                String wire=Double.isFinite(next)?KnxClimate.wire(next):"";
                TextView b=button(this, direction<0?"−":"+", ()->{
                    if (!wire.isEmpty()&&buttonKnxAllowed(id, "c03", wire)) knx.command(id, "c03", wire);
                });
                b.setContentDescription("Solltemperatur "+(direction<0?"senken":"erhöhen"));
                boolean enabled=!wire.isEmpty()&&buttonKnxAllowed(id, "c03", wire);
                b.setEnabled(enabled);
                b.setAlpha(enabled?1:.35f);
                b.setTextSize(readableSize(24));
                b.setBackground(bg(NAV, dp(this, 14)));
                b.setTextColor(CYAN);
                line.addView(b, new LinearLayout.LayoutParams(dp(this, 72), dp(this, 72)));
            }
            target.addView(line);
            String note=!k.protectionKnown?"Schutzstatus unbekannt · Temperaturbefehle gesperrt":k.setpointLocked()?"Vor Ort gesperrt"
                    :!Double.isFinite(k.setpoint)?"Sollwert noch nicht gemeldet":"";
            if (!note.isEmpty()) {
                gap(target, 6);
                target.addView(text(this, note, 12, MUTED));
            }
            top.addView(target, new LinearLayout.LayoutParams(dp(this, 360), -2));
        }
        c.addView(top);
        if (k.hasModes()) knxChoices(c, id, "Betriebsart", "c04", k.modes(), k.mode, k.modesLocked());
        if (k.hasProfiles()) knxChoices(c, id, "Profil", "c05", Arrays.asList(KnxClimate.PROFILES), k.profile, k.profilesLocked());
    }

    /** Measured values as large tiles, three per row; a limit state becomes a coloured badge below. */
    private void knxReadings(LinearLayout c, List<KnxTypes.Reading> readings) {
        LinearLayout line=null;
        int count=0;
        KnxTypes.Reading alarm=null;
        for (KnxTypes.Reading r:readings) {
            if (r.key.equals("a05")) {
                alarm=r;
                continue;
            }
            if (count%3==0) {
                line=row(this);
                if (count>0) gap(c, 8);
                c.addView(line);
            }
            String[] value=KnxTypes.pretty(r);
            LinearLayout tile=column(this);
            tile.setBackground(outline(BG, dp(this, 18)));
            tile.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
            tile.addView(text(this, r.label, 13, MUTED));
            LinearLayout figure=row(this);
            figure.setGravity(Gravity.BOTTOM);
            TextView number=text(this, value[0], 40, r.value==null?MUTED:TEXT);
            number.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
            number.setMaxLines(1);
            figure.addView(number);
            if (!value[1].isEmpty()) {
                TextView unit=text(this, value[1], 18, MUTED);
                unit.setPadding(dp(this, 6), 0, 0, dp(this, 7));
                figure.addView(unit);
            }
            tile.addView(figure);
            tile.setContentDescription(r.label+": "+value[0]+" "+value[1]);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, 1);
            if (count%3>0) p.leftMargin=dp(this, 10);
            line.addView(tile, p);
            count++;
        }
        if (line!=null) for (int i=count%3;i>0&&i<3;i++) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        int level=KnxTypes.alarmLevel(alarm);
        if (level>=0) {
            gap(c, 12);
            LinearLayout badges=row(this);
            badges.addView(mediaBadge(level==0?"● Grenzwert normal":level==1?"● Grenzwert überschritten":"● Hoher Alarm",
                    level==0?GREEN:level==1?AMBER:CalendarModel.color("rose", dark)));
            c.addView(badges);
        }
        gap(c, 4);
    }

    private void knxChoices(LinearLayout c, String id, String label, String key, List<String[]> choices, String current, boolean locked) {
        settingsLabel(c, label+(locked?" · vor Ort gesperrt":""));
        LinearLayout line=row(this);
        for (String[] choice:choices) {
            boolean active=choice[0].equals(current);
            TextView chip=button(this, choice[1], ()->{
                if (!active&&buttonKnxAllowed(id, key, choice[0])) knx.command(id, key, choice[0]);
            });
            chip.setMinHeight(dp(this, 52));
            chip.setPadding(dp(this, 20), dp(this, 6), dp(this, 20), dp(this, 6));
            if (active) {
                chip.setTextColor(CYAN);
                chip.setBackground(bg(NAV, dp(this, 12)));
            }
            chip.setEnabled(active||buttonKnxAllowed(id, key, choice[0]));
            chip.setAlpha(chip.isEnabled()?1:.4f);
            chip.setContentDescription(label+": "+choice[1]+(active?", aktiv":""));
            line.addView(chip);
        }
        c.addView(line);
    }

    /** Now playing, a large transport row, volume and secondary choices for KNX media objects. */
    private void knxMediaPanel(LinearLayout c, String id, JSONObject meta, Map<String, String> values) {
        List<KnxTypes.Action> actions=KnxTypes.actions(meta, values);
        String title=KnxTypes.feature(meta, 256)?KnxTypes.mediaTitle(KnxTypes.decode(values.get("a07"))):null;
        String artist=KnxTypes.feature(meta, 1024)?KnxTypes.decode(values.get("a09")):null;
        String album=KnxTypes.feature(meta, 512)?KnxTypes.decode(values.get("a08")):null;
        String playlist=KnxTypes.feature(meta, 2048)?KnxTypes.decode(values.get("a06")):null;
        TextView heading=text(this, title==null||title.isEmpty()?"Kein Titel gemeldet":title, 24, title==null||title.isEmpty()?MUTED:TEXT);
        heading.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        heading.setMaxLines(2);
        // Title and state badges share one line so transport, volume and playlist fit without scrolling.
        LinearLayout top=row(this);
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(top);
        String sub=String.join(" · ", Arrays.asList(artist, album).stream().filter(v->v!=null&&!v.isEmpty())
                .collect(java.util.stream.Collectors.toList()));
        if (!sub.isEmpty()) {
            gap(c, 4);
            c.addView(text(this, sub, 15, MUTED));
        }
        LinearLayout badges=row(this);
        String playing=values.get("a02"), muted=values.get("a04");
        if ("1".equals(playing)||"0".equals(playing)) badges.addView(mediaBadge("1".equals(playing)?"Spielt":"Pausiert", "1".equals(playing)?CYAN:MUTED));
        if ("1".equals(muted)) badges.addView(mediaBadge("Stumm", AMBER));
        if (playlist!=null&&!playlist.isEmpty()) badges.addView(mediaBadge(playlist, MUTED));
        if (badges.getChildCount()>0) top.addView(badges);
        gap(c, 14);
        LinearLayout transport=row(this);
        mediaButton(transport, id, actions, "c03", "0", "previous", "Zurück");
        if ("1".equals(playing)) mediaButton(transport, id, actions, "c02", "0", "pause", "Pause");
        else mediaButton(transport, id, actions, "c02", "1", "play", "Abspielen");
        mediaButton(transport, id, actions, "c03", "1", "next", "Weiter");
        if (transport.getChildCount()>0) c.addView(transport);
        LinearLayout volume=row(this);
        mediaButton(volume, id, actions, "c04", "0", "minus", "Leiser");
        mediaButton(volume, id, actions, "c06", "1".equals(muted)?"0":"1", "music", "1".equals(muted)?"Ton an":"Stumm");
        mediaButton(volume, id, actions, "c04", "1", "plus", "Lauter");
        if (volume.getChildCount()>0) {
            gap(c, 8);
            c.addView(volume);
        }
        if (KnxTypes.feature(meta, 16)&&KnxTypes.volumeBounds(meta)) slider(c, id, "Lautstärke", "c05", "a05", 1);
        LinearLayout extra=row(this);
        for (KnxTypes.Action a:actions) {
            if (!a.key.equals("c07")&&!a.key.equals("c08")) continue;
            boolean active=a.key.equals("c07")&&a.value.equals(values.get("a03"));
            String label=a.key.equals("c08")?(a.value.equals("0")?"‹ Wiedergabeliste":"Wiedergabeliste ›"):a.label;
            TextView chip=button(this, label, ()->sendTypedKnx(id, a));
            chip.setMinHeight(dp(this, 48));
            if (active) {
                chip.setTextColor(CYAN);
                chip.setBackground(bg(NAV, dp(this, 12)));
            }
            chip.setEnabled(buttonKnxAllowed(id, a.key, a.value));
            chip.setAlpha(chip.isEnabled()?1:.4f);
            extra.addView(chip);
        }
        if (extra.getChildCount()>0) {
            gap(c, 10);
            c.addView(extra);
        }
    }

    private TextView mediaBadge(String label, int color) {
        TextView b=text(this, label, 14, color==MUTED?TEXT:color);
        b.setPadding(dp(this, 12), dp(this, 6), dp(this, 12), dp(this, 6));
        b.setBackground(bg((color&0x00ffffff)|0x22000000, dp(this, 14)));
        b.setMaxLines(1);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin=dp(this, 8);
        b.setLayoutParams(p);
        return b;
    }

    /** Large icon button for an action the object offers; absent actions add nothing. */
    private void mediaButton(LinearLayout row, String id, List<KnxTypes.Action> actions, String key, String value, String icon, String label) {
        KnxTypes.Action match=null;
        for (KnxTypes.Action a:actions) if (a.key.equals(key)&&a.value.equals(value)) match=a;
        if (match==null) return;
        final KnxTypes.Action action=match;
        LinearLayout b=column(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7),
                bg(NAV, dp(this, 14)), null));
        View i=Icons.view(this, icon, CYAN, 28, false);
        ((LinearLayout.LayoutParams) i.getLayoutParams()).gravity=Gravity.CENTER_HORIZONTAL;
        b.addView(i);
        TextView t=text(this, label, 13, TEXT);
        b.addView(t, new LinearLayout.LayoutParams(-2, -2));
        b.setContentDescription(label);
        b.setEnabled(buttonKnxAllowed(id, key, value));
        b.setAlpha(b.isEnabled()?1:.35f);
        b.setOnClickListener(v->sendTypedKnx(id, action));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(this, 76), 1);
        if (row.getChildCount()>0) p.leftMargin=dp(this, 8);
        row.addView(b, p);
    }

    private CoverPanel knxCoverPanel(String id, String fun) {
        return new CoverPanel(this, knxPercent(id, "c03", "a02"), fun.equals("14")?knxPercent(id, "c04", "a03"):Double.NaN, "",
                false, new CoverPanel.Host() {
            public boolean enabled() {
                return knx.live()&&!knx.busy(id);
            }
            public boolean stopEnabled() {
                return knx.live();
            }
            public void open() {
                knx.command(id, CoverCommands.key(fun, "open"), CoverCommands.value(fun, "open"));
            }
            public void stop() {
                knx.command(id, "c02", "33");
            }
            public void close() {
                knx.command(id, CoverCommands.key(fun, "close"), CoverCommands.value(fun, "close"));
            }
            public boolean canPosition() {
                return CoverCommands.position(fun)&&Double.isFinite(knxPercent(id, "c03", "a02"));
            }
            public void position(int opening) {
                knxPercentCommand(id, "c03", opening);
            }
            public boolean canTilt() {
                return fun.equals("14")&&Double.isFinite(knxPercent(id, "c04", "a03"));
            }
            public void tilt(int opening) {
                knxPercentCommand(id, "c04", opening);
            }
        });
    }

    /** Reported value as the slider shows it (cover positions as % open), or NaN. */
    private double knxPercent(String id, String command, String feedback) {
        JSONObject o=knx.metadata(id);
        double lo=Capabilities.min(o, command), hi=Capabilities.max(o, command);
        try {
            double n=Double.parseDouble(knx.state(id, feedback));
            if (hi>lo&&Double.isFinite(n)&&n>=lo&&n<=hi) return CoverCommands.percentage(o.optString("ofun"), command)?CoverCommands.opening(n):n;
        } catch (Exception unknown) {
            Logs.ignored("HomeScreens.knxPercent", unknown);
        }
        return Double.NaN;
    }

    /** Same conversion as the slider's release: % open → the object's own value and range. */
    private void knxPercentCommand(String id, String command, double value) {
        JSONObject o=knx.metadata(id);
        double lo=Capabilities.min(o, command), hi=Capabilities.max(o, command);
        if (hi<=lo||!knx.live()||knx.busy(id)) return;
        double v=Math.max(lo, Math.min(hi, value));
        if (CoverCommands.percentage(o.optString("ofun"), command)) v=100-v;
        knx.command(id, command, String.valueOf(Math.round(v)));
    }

    /** Colour temperature in whole Kelvin; other values keep one decimal. */
    private static String kelvinOr(double value, JSONObject o, String command) {
        if (o.optString("ofun").equals("9")&&command.equals("c04")) return Math.round(value)+" K";
        if (KnxTypes.music(o.optString("ofun"))&&command.equals("c05")) return String.valueOf(Math.round(value));
        return String.format(Locale.GERMANY, "%.1f", value);
    }

    private void slider(LinearLayout c, String id, String label, String command, String feedback, double step) {
        JSONObject o=knx.metadata(id);
        double lo=Capabilities.min(o, command), hi=Capabilities.max(o, command);
        if (hi<=lo||step<=0) return;
        String reported=knx.state(id, feedback);
        Double current=null;
        try {
            double n=Double.parseDouble(reported);
            if (Double.isFinite(n)&&n>=lo&&n<=hi
                    &&!(o.optString("ofun").equals("19")&&n==100)) current=CoverCommands.percentage(o.optString("ofun"),
                    command)?CoverCommands.opening(n):n;
        } catch (Exception ignored) {
            Logs.ignored("HomeScreens.slider", ignored);
        }
        gap(c, 10);
        TextView text=text(this, label+" · "+(current==null?"unbekannt":kelvinOr(current, o, command)), 12, MUTED);
        c.addView(text);
        boolean kelvin=o.optString("ofun").equals("9")&&command.equals("c04");
        String unit=kelvin?" K":" %";
        SeekBar slider=Capabilities.brightness(o.optString("ofun"))&&command.equals("c03")||kelvin?new LightStrip(this, kelvin):new SeekBar(this);
        int steps=(int) Math.min(10000, Math.round((hi-lo)/step));
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(CYAN));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(CYAN));
        slider.setMax(steps);
        if (current!=null) slider.setProgress((int) Math.round((current-lo)/step));
        if (slider instanceof LightStrip)((LightStrip) slider).value(current==null?"Unbekannt":Math.round(current)+unit);
        slider.setEnabled(knx.live()&&!knx.busy(id)&&current!=null&&(!o.optString("ofun").equals("19")||knx.state(id, "a08")!=null));
        slider.setAlpha(slider.isEnabled()?1:.35f);
        c.addView(slider, new LinearLayout.LayoutParams(-1, dp(this, slider instanceof LightStrip?88:64)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar s) {
                modal=true;
            }
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) {
                    text.setText(label+" · "+kelvinOr(lo+p*step, o, command));
                    if (slider instanceof LightStrip) {
                        ((LightStrip) slider).value(Math.round(lo+p*step)+unit);
                        if (!modal) onStopTrackingTouch(s);
                    }
                }
            }
            public void onStopTrackingTouch(SeekBar s) {
                modal=false;
                if (s instanceof LightStrip&&((LightStrip) s).cancelled()) {
                    changed();
                    return;
                }
                double v=lo+s.getProgress()*step;
                if (CoverCommands.percentage(o.optString("ofun"), command)) v=100-v;
                String value=o.optString("ofun").equals("19")?String.format(Locale.ROOT, "%.1f", v):String.valueOf(Math.round(v));
                knx.command(id, command, value);
            }
        });
    }

    private TextView action(String label, String id, String key, String value) {
        TextView b=button(this, label, ()->{
            knx.command(id, key, value);
        });
        b.setEnabled(knx.live()&&(!knx.busy(id)||Capabilities.stop(knx.metadata(id), key, value)));
        b.setAlpha(b.isEnabled()?1:.35f);
        return b;
    }

    private void renderHaInventory(boolean favorites) {
        List<String> ids=new ArrayList<>();
        Iterator<String> keys=config.haEntities().keys();
        while (keys.hasNext()) {
            String id=keys.next();
            JSONObject m=entityModel(id);
            String d=EntitySync.domain(id);
            boolean match=filter.equals("Alle")||filter.equals("Licht")&&d.equals("light")||filter.equals("Beschattung")&&d.equals("cover")
                    ||filter.equals("Raumklima")&&Arrays.asList("climate", "fan").contains(d)||filter.equals("Szenen")
                    &&Arrays.asList("scene", "button", "input_button").contains(d)||filter.equals("Weitere")
                    &&!Arrays.asList("light", "cover", "climate", "fan", "scene", "button", "input_button").contains(d);
            if (!focusDevice.isEmpty()) match&=m.optString("device_id").equals(focusDevice);
            if (!inventoryDomain.isEmpty()) match&=inventoryMatches(id, m);
            if (panelLayout().shown(PanelLayout.entity(id))&&match
                    &&(!m.optBoolean("disabled")&&!m.optBoolean("removed")||EntitySync.source(m).equals("knx"))&&!m.optBoolean("hidden")
                    &&(!favorites||m.optBoolean("favorite"))) ids.add(id);
        }
        Collections.sort(ids);
        if (ids.isEmpty()) {
            if (!inventoryDomain.isEmpty()||!focusDevice.isEmpty()) empty("Keine passenden Entitäten",
                    "Die Geräteliste wird mit Home Assistant synchronisiert.");
            return;
        }
        if (displayOffset>=ids.size()) displayOffset=0;
        section("Weitere Geräte");
        int columns=deviceColumns();
        LinearLayout line=null;
        int end=Math.min(ids.size(), displayOffset+24);
        for (int i=displayOffset;i<end;i++) {
            if ((i-displayOffset)%columns==0) {
                line=row(this);
                content.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            String id=ids.get(i);
            addCard(line, haCard(data("entity_id", id)));
        }
        if (line!=null) completeRow(line, columns);
        if (ids.size()>24) {
            LinearLayout controls=row(this);
            controls.addView(button(this, "‹ Zurück", ()->{
                displayOffset=Math.max(0, displayOffset-24);
                render();
            }));
            controls.addView(text(this, (displayOffset+1)+"–"+end+" / "+ids.size(), 12, MUTED));
            controls.addView(button(this, "Weiter ›", ()->{
                if (displayOffset+24<ids.size()) displayOffset+=24;
                render();
            }));
            content.addView(controls);
        }
    }

    boolean stateAffectsPage(String id) {
        if (displayedHaEntities.contains(id)||conditionEntities.contains(id)) return true;
        if (page.equals("home")) {
            String domain=EntitySync.domain(id);
            if (domain.equals("light")||domain.equals("cover")||domain.equals("climate")) return true;
            return !entityModel(id).optString("room").isEmpty()&&(domain.equals("sensor")||domain.equals("binary_sensor"));
        }
        return page.equals("settings")&&settingsTab.equals("ha")&&ha.states.size()!=displayedStateCount;
    }

    JSONObject entityModel(String id) {
        JSONObject m=config.haEntities().optJSONObject(id);
        return m==null?new JSONObject():m;
    }

    String effectiveRoom(JSONObject card) {
        return EntitySync.roomFor(config, card);
    }

    int roomDeviceCount(String rid) {
        requestHomeStats();
        return homeStats.rooms.getOrDefault(rid, 0);
    }

    private void requestHomeStats() {
        long now=SystemClock.elapsedRealtime();
        if (homeStatsBuilding||homeStatsConfig==config&&now-homeStatsAt<2000) return;
        homeStatsBuilding=true;
        final Config captured=config;
        final long revision=modelRevision;
        new Thread(()->{
            HomeStats built;
            try {
                built=HomeStats.build(new Config(captured.data), new HashMap<>(ha.states), knx);
            } catch (Exception error) {
                built=null;
            }
            final HomeStats result=built;
            handler.post(()->{
                homeStatsBuilding=false;
                if (isFinishing()||isDestroyed()) return;
                if (captured==config&&revision==modelRevision&&result!=null) {
                    homeStats=result;
                    homeStatsConfig=captured;
                    homeStatsAt=SystemClock.elapsedRealtime();
                    changed();
                }
            });
        }, "dahoam-home-stats").start();
    }

    HomeLayout.Plan homeCards() {
        if (homePlan!=null&&homePlanConfig==config&&homePlanDisplays==displays) return homePlan;
        if (!homePlanBuilding) {
            homePlanBuilding=true;
            final Config sourceConfig=config;
            final JSONObject sourceDisplays=displays;
            final long revision=modelRevision;
            new Thread(()->{
                HomeLayout.Plan built;
                try {
                    built=HomeLayout.build(JsonTree.copy(sourceDisplays), new Config(sourceConfig.data), false);
                } catch (Exception error) {
                    built=null;
                }
                final HomeLayout.Plan result=built;
                handler.post(()->{
                    homePlanBuilding=false;
                    if (isFinishing()||isDestroyed()) return;
                    if (sourceConfig!=config||sourceDisplays!=displays||revision!=modelRevision) {
                        changed();
                        return;
                    }
                    homePlan=result==null?new HomeLayout.Plan():result;
                    homePlanConfig=config;
                    homePlanDisplays=displays;
                    homeRoomLabels.clear();
                    if (result==null) message("Karten konnten nicht für Zuhause zusammengestellt werden");
                    changed();
                });
            }, "dahoam-home-plan").start();
        }
        return homePlan==null?new HomeLayout.Plan():homePlan;
    }

    JSONObject homeState(String entity) {
        JSONObject model=entityModel(entity);
        if (!EntitySync.source(model).equals("knx")) return ha.ready?ha.states.get(entity):null;
        String uid=model.optString("knx_uid"), fun=knx.metadata(uid).optString("ofun"),
                power=Capabilities.light(fun)?knx.state(uid, "a01"):null;
        try {
            return new JSONObject().put("state", "1".equals(power)?"on":"0".equals(power)?"off":"unknown")
                    .put("attributes", new JSONObject().put("friendly_name", model.optString("name", knx.title(uid))));
        } catch (Exception ignored) {
            return null;
        }
    }

    void openHomeTopic(String topic) {
        homeTopic=topic;
        displayOffset=0;
        page="home_topic";
        render();
    }

    void homeTopicView() {
        content.addView(button(this, "‹ Zuhause", ()->go("home")));
        gap(content, 12);
        if (homeTopic.equals("energy")) energyOverview();
        if (homeTopic.equals("unassigned")) {
            List<String> ids=new ArrayList<>();
            for (String uid:roomIds("")) if (mappedOwner(uid).isEmpty()) ids.add(uid);
            if (!ids.isEmpty()) renderKnx(ids);
        }
        renderHomeCards(homeTopic);
    }

    private void energyOverview() {
        LinearLayout power=card(this);
        power.addView(text(this, "Leistung jetzt", 26, TEXT));
        gap(power, 8);
        power.addView(text(this,
                "Momentanwerte · Historische Energie steht in den weiteren Ansichten. Nicht zugeordnete Rollen werden nicht berechnet.",
                14, MUTED));
        EnergyPrefs prefs=new EnergyPrefs(config.data.optJSONObject("energy"));
        for (int i=0;i<EnergyPrefs.ROLES.size();i++) {
            String role=EnergyPrefs.ROLES.get(i), id=prefs.entity(role);
            gap(power, 12);
            LinearLayout line=row(this);
            line.addView(text(this, EnergyPrefs.LABELS[i], 17, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
            if (id.isEmpty()) line.addView(text(this, "Nicht zugeordnet", 16, MUTED));
            else {
                displayedHaEntities.add(id);
                String reading=ha.ready?EnergyPrefs.reading(id, ha.states.get(id)):"Nicht verbunden";
                TextView value=button(this, reading, ()->openDetails(data("entity_id", id)));
                line.addView(value);
            }
            power.addView(line);
        }
        gap(power, 18);
        power.addView(button(this, "Leistungssensoren zuordnen", this::editEnergy));
        appendPanel(power);
        gap(content, 18);
        content.addView(text(this, "Diagramme & weitere Energieansichten", 22, TEXT));
        gap(content, 12);
    }

    private void editEnergy() {
        modal=true;
        AlertDialog loading=new AlertDialog.Builder(this).setMessage("Leistungssensoren werden geladen …")
                .setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
            modal=false;
            changed();
        }).create();
        loading.show();
        final Config captured=config;
        final Map<String, JSONObject> states=new HashMap<>(ha.states);
        modelWorker.execute(()->{
            List<String> ids=EnergyPrefs.candidates(captured, states);
            handler.post(()->{
                if (isDestroyed()||!loading.isShowing()) return;
                loading.setOnDismissListener(null);
                loading.dismiss();
                if (config!=captured) {
                    modal=false;
                    message("Geräteliste geändert. Bitte erneut öffnen.");
                    return;
                }
                try {
                    EnergyEditor.show(this, captured, states, ids, prefs->{
                        try {
                            for (String role:EnergyPrefs.ROLES) {
                                String id=new EnergyPrefs(prefs).entity(role);
                                if (!id.isEmpty()&&(!EnergyPrefs.power(ha.states.get(id))||!HomeLayout.eligible(entityModel(id)))) {
                                    message("Leistungssensor nicht mehr verfügbar. Bitte Auswahl prüfen.");
                                    return false;
                                }
                            }
                            savePreferences("energy", prefs);
                            render();
                            return true;
                        } catch (Exception invalid) {
                            message("Energiezuordnung konnte nicht gespeichert werden");
                            return false;
                        }
                    }, ()->{
                        modal=false;
                        changed();
                    });
                } catch (Exception invalid) {
                    modal=false;
                    message("Energiezuordnung konnte nicht geöffnet werden");
                }
            });
        });
    }

    private String homeSection(JSONObject card) {
        String type=card.optString("native_type");
        if (RoomLighting.is(card)) return "Beleuchtung";
        if (type.startsWith("picture-")) return "Kameras";
        if (type.contains("vacuum")||type.contains("dreame")||type.contains("mower")) return "Roboter";
        if (type.contains("graph")||type.equals("statistic")) return "Verläufe";
        return EntitySync.category(card.optString("entity_id"));
    }

    private void renderHomeCards(String destination) {
        List<JSONObject> list=new ArrayList<>();
        for (JSONObject card:homeCards().in(destination)) {
            conditionEntities.addAll(DashboardImport.dependencies(card));
            if (panelShown(card)&&DashboardImport.visible(card, ha.states)) list.add(card);
        }
        if (destination.startsWith("room:")) {
            List<String> order=Arrays.asList("Beleuchtung", "Beschattung", "Raumklima", "Medien", "Roboter", "Kameras", "Schalter",
                    "Aktionen", "Einstellungen", "Informationen", "Verläufe");
            list.sort(Comparator.comparingInt(card->{
                int index=order.indexOf(homeSection(card));
                return index<0?order.size():index;
            }));
        }
        if (list.isEmpty()) {
            if (!destination.startsWith("room:")) empty("Gerade keine Einträge",
                    "Die Karten folgen den verfügbaren Daten und ihren Anzeigebedingungen.");
            return;
        }
        if (displayOffset>=list.size()) displayOffset=0;
        int end=Math.min(list.size(), displayOffset+24);
        String previous="";
        int columns=deviceColumns();
        LinearLayout line=null;
        int count=0;
        for (int i=displayOffset;i<end;i++) {
            JSONObject card=list.get(i);
            String section=destination.startsWith("room:")?homeSection(card):card.optString("section", HomeLayout.title(destination));
            if (!section.equals(previous)) {
                if (line!=null) completeRow(line, columns);
                section(section);
                previous=section;
                count=0;
                line=null;
            }
            if (count++%columns==0) {
                line=row(this);
                content.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            addCard(line, haCard(card));
        }
        if (line!=null) completeRow(line, columns);
        if (list.size()>24) {
            LinearLayout pages=row(this);
            pages.addView(button(this, "‹ Zurück", ()->{
                displayOffset=Math.max(0, displayOffset-24);
                render();
            }));
            pages.addView(text(this, (displayOffset+1)+"–"+end+" / "+list.size(), 12, MUTED));
            pages.addView(button(this, "Weiter ›", ()->{
                if (displayOffset+24<list.size()) displayOffset+=24;
                render();
            }));
            content.addView(pages);
        }
    }

    void openImportedHomeView(String id) {
        JSONArray views=displays.optJSONArray("views");
        if (views!=null) for (int i=0;i<views.length();i++) {
            JSONObject view=views.optJSONObject(i);
            if (view!=null&&view.optString("id").equals(id)&&Config.find(config.rooms(), view.optString("room"))!=null) {
                room=view.optString("room");
                page="room";
                displayOffset=0;
                render();
                return;
            }
        }
        Set<String> destinations=new LinkedHashSet<>();
        for (int i=0;i<homeCards().cards.length();i++) {
            JSONObject card=homeCards().cards.optJSONObject(i);
            if (card.optString("view").equals(id)) destinations.add(card.optString("home_destination"));
        }
        if (destinations.size()==1) {
            String destination=destinations.iterator().next();
            if (destination.startsWith("room:")) {
                room=destination.substring(5);
                page="room";
                displayOffset=0;
                render();
            } else openHomeTopic(destination);
        } else go("home");
    }

    private void renderDisplays(String rid) {
        renderHomeCards("room:"+rid);
    }

    void nativeInventory(String filter, String domain, String device) {
        page="devices";
        this.filter=filter;
        inventoryDomain=domain;
        focusDevice=device;
        displayOffset=0;
        render();
    }

    private boolean inventoryMatches(String id, JSONObject model) {
        if (inventoryDomain.equals("security")) return Arrays.asList("binary_sensor", "device_tracker", "alarm_control_panel", "lock")
                .contains(EntitySync.domain(id));
        if (inventoryDomain.equals("maintenance")) {
            JSONObject attributes=HaCommands.attrs(ha.states.get(id));
            return attributes.optString("device_class").equals("battery")||attributes.optString("device_class").equals("problem")
                    ||model.optBoolean("diagnostic");
        }
        return EntitySync.domain(id).equals(inventoryDomain);
    }
}
