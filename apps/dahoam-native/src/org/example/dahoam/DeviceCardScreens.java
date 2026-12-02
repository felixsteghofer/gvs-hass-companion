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

/** Device cards, detail view and Home Assistant controls. */
abstract class DeviceCardScreens extends HomeScreens {
    void nativeNavigate(String path) {
        if (path.isEmpty()) return;
        path=path.split("\\?", 2)[0];
        if (path.equals("refresh")) {
            render();
            return;
        }
        if (path.startsWith("room:")) {
            room=path.substring(5);
            page="room";
            displayOffset=0;
            render();
            return;
        }
        if (path.equals("/lovelace")) {
            go("home");
            return;
        }
        if (path.equals("/light")) {
            if (homeCards().has("active")) openHomeTopic("active");
            else nativeInventory("Licht", "", "");
            return;
        }
        if (path.equals("/climate")) {
            nativeInventory("Raumklima", "", "");
            return;
        }
        if (path.equals("/home/media-players")) {
            nativeInventory("Alle", "media_player", "");
            return;
        }
        if (path.equals("/security")||path.equals("/maintenance")) {
            nativeInventory("Alle", path.substring(1), "");
            return;
        }
        if (path.equals("/energy")) {
            openHomeTopic("energy");
            return;
        }
        if (path.startsWith("/config/devices/device/")) {
            String device=path.substring("/config/devices/device/".length());
            if (device.matches("[a-zA-Z0-9_-]{1,128}")) nativeInventory("Alle", "", device);
            return;
        }
        String target=path.startsWith("/")?path.substring(1):path;
        JSONArray views=displays.optJSONArray("views");
        if (views!=null) for (int i=0;i<views.length();i++) {
            String id=views.optJSONObject(i).optString("id");
            if (target.equals(id)||target.equals(id.substring(id.lastIndexOf('/')+1))) {
                openImportedHomeView(id);
                return;
            }
        }
        go("home");
    }

    int deviceColumns() {
        float available=getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density-(sidebarVisible?244:0)-52;
        return available>=1040?4:3;
    }

    private void compactHaAction(CompactDeviceCard tile, String entity, String icon, String label, String service, JSONObject payload,
            boolean active) {
        tile.action(icon, label, haCan(entity, service, payload)&&(!ha.busy(entity)||service.equals("stop_cover")),
                active, ()->haSend(entity, service, payload));
    }

    private void compactKnxAction(CompactDeviceCard tile, String uid, String icon, String label, String key, String value, boolean active) {
        tile.action(icon, label, buttonKnxAllowed(uid, key, value), active, ()->{
            if (buttonKnxAllowed(uid, key, value)) knx.command(uid, key, value);
        });
    }

    LinearLayout compactDeviceCard(JSONObject card) {
        String entity=card.optString("entity_id"), uid=card.optString("knx_only");
        JSONObject model=entityModel(entity);
        boolean local=!uid.isEmpty()||EntitySync.source(model).equals("knx");
        if (uid.isEmpty()&&local) uid=model.optString("knx_uid");
        if (!uid.isEmpty()) displayedKnx.add(uid);
        if (!entity.isEmpty()) {
            displayedHaEntities.add(entity);
            ordinaryHaEntities.add(entity);
        }
        String domain=EntitySync.domain(entity), icon=haIcon(entity),
                name=EntityNames.name(config, entity, ha.states.get(entity), card.optString("name", entity));
        JSONObject state=ha.states.get(entity), attrs=HaCommands.attrs(state);
        String raw=state==null?"unknown":state.optString("state");
        String status=!ha.ready?"Nicht verbunden":StateLabels.display(raw);
        int tint=domain.equals("light")?AMBER:domain.equals("climate")?GREEN:BLUE;
        if (local) {
            JSONObject meta=knx.metadata(uid);
            String fun=meta.optString("ofun");
            domain=Capabilities.light(fun)?"light":Capabilities.cover(fun)?"cover":fun.equals("44")?"scene":Capabilities.climate(fun)?"climate":KnxTypes.music(fun)?"media_player":"sensor";
            icon=domain.equals("light")?"lamp":domain.equals("cover")?"blinds":domain.equals("scene")?"scene":domain.equals("climate")?"climate":domain.equals("media_player")?"music":"sensor";
            name=entity.isEmpty()?config.binding(uid)
                    .optString("name", knx.title(uid)):EntityNames.name(config, entity, state, knx.title(uid));
            String power=knx.state(uid, "a01");
            raw="1".equals(power)?"on":"0".equals(power)?"off":"unknown";
            status=!knx.live()?"Nicht verbunden":domain.equals("scene")?"Szene":domain.equals("light")?StateLabels.display(raw):domain.equals("cover")?"Beschattung":domain.equals("climate")?"Raumklima":knx.title(uid);
            tint=domain.equals("light")?AMBER:domain.equals("climate")||KnxTypes.energy(fun)?GREEN:BLUE;
            if (KnxTypes.supported(fun)||domain.equals("sensor")) icon=KnxTypes.icon(fun, name);
            if (domain.equals("climate")&&knx.live()) status=KnxClimate.of(meta, hardwareKnxState(uid)).summary();
            if (domain.equals("sensor")&&!KnxTypes.supported(fun)&&knx.live()) status=power==null?"Nicht unterstützt":StateLabels.display(raw);
            if (domain.equals("cover")&&knx.live()) status=CoverCommands.status(knxOpening(uid, "a02"), "");
            if (domain.equals("cover")&&CoverCommands.garage(name)) icon="garage";
            if (KnxTypes.supported(fun)&&knx.live()) status=knxSummary(uid);
        }
        else if (entity.isEmpty()) {
            JSONObject spec=card.optJSONObject("card_config");
            String type=card.optString("native_type");
            name=spec==null?card.optString("name", "Übersicht")
                    :spec.optString("title", spec.optString("name", card.optString("name", "Übersicht")));
            name=DashboardImport.cleanName(name);
            if (name.isEmpty()) name=type.contains("calendar")?"Kalender":type.contains("graph")?"Verlauf":"Übersicht";
            icon=Icons.feature(type);
            if (icon.isEmpty()) icon="chart";
            status=type.contains("calendar")?"Termine":type.contains("graph")?"Verlauf":type.contains("energy")?"Energie":"Übersicht";
        }
        else {
            if (!attrs.optString("unit_of_measurement").isEmpty()) status+=" "+attrs.optString("unit_of_measurement");
            if (domain.equals("media_player")) status=MediaPresentation.summary(state, ha.ready);
            if (domain.equals("cover")&&ha.ready&&state!=null&&(attrs.has("current_position")||raw.equals("opening")||raw.equals("closing")))
                status=CoverCommands.status(attrs.optDouble("current_position", Double.NaN), raw);
            if (domain.equals("cover")&&Arrays.asList("garage", "gate").contains(attrs.optString("device_class"))) icon="garage";
            if (domain.equals("climate")&&ha.ready&&SensorPresentation.available(state)) {
                String unit=ClimateModel.unit(attrs, ha.temperatureUnit);
                status=SensorPresentation.decimal(attrs.optDouble("current_temperature", Double.NaN),
                        1)+(unit.isEmpty()?"":" "+unit);
                if (attrs.has("temperature")) status+=" · Ziel "+SensorPresentation.decimal(attrs.optDouble("temperature", Double.NaN), 1);
                else if (attrs.has("target_temp_low")
                        &&attrs.has("target_temp_high")) status+=" · Soll "+SensorPresentation.decimal(attrs.optDouble("target_temp_low"),
                        1)+"–"+SensorPresentation.decimal(attrs.optDouble("target_temp_high"), 1);
                String[] act=ClimateModel.activity(attrs.optString("hvac_action"));
                if (act!=null&&!act[1].equals("muted")) status+=" · "+act[0].toLowerCase(java.util.Locale.GERMAN);
            }
            if (domain.equals("sensor")||domain.equals("binary_sensor")) status=ha.ready?SensorPresentation.value(entity, state)
                    :"Nicht verbunden";
        }
        if (!local&&domain.equals("scene")) status="Szene";
        else if (!local&&(domain.equals("button")||domain.equals("input_button"))) status="Aktion";
        if (!local&&!card.optString("attribute").isEmpty()) {
            Object value=attrs.opt(card.optString("attribute"));
            status=value==null||value==JSONObject.NULL?"Nicht verfügbar":String.valueOf(value);
        }
        if ((domain.equals("sensor")||domain.equals("binary_sensor"))&&!local) {
            String byClass=EntityNames.sensorIcon(attrs.optString("device_class"));
            if (!byClass.isEmpty()) icon=byClass;
        }
        name=EntityNames.readable(name, (domain.equals("light")?"Licht":domain.equals("cover")?"Beschattung":"Gerät")
                +(local?" "+uid:""));
        CompactDeviceCard tile=new CompactDeviceCard(this, name, icon, status, tint, ()->openDetails(card), page.equals("favorites"));
        tile.setContentDescription(local?"KNX-Gerät: "+uid:entity.isEmpty()?"Übersicht: "+name:"Entität: "+entity);
        final String object=uid;
        if (local) {
            if (domain.equals("media_player")) {
                String playing=knx.state(object, "a02");
                if ("0".equals(playing)||"1".equals(playing)) compactKnxAction(tile, object, "1".equals(playing)?"pause":"play",
                        "1".equals(playing)?"Pause":"Wiedergabe starten", "c02", "1".equals(playing)?"0":"1", "1".equals(playing));
            } else if (domain.equals("light")&&(raw.equals("on")||raw.equals("off"))) compactKnxAction(tile, object, "power",
                    raw.equals("on")?"Licht ausschalten":"Licht einschalten", "c01", raw.equals("on")?"0":"1", raw.equals("on"));
            else if (domain.equals("light")&&knx.live()) {
                // Unknown state: offer both instead of nothing.
                compactKnxAction(tile, object, "text:Ein", "Licht einschalten", "c01", "1", false);
                compactKnxAction(tile, object, "text:Aus", "Licht ausschalten", "c01", "0", false);
            } else if (domain.equals("cover")) {
                if (knx.live()) tile.bar(knxOpening(object, "a02")/100);
                compactKnxAction(tile, object, "up", "Öffnen", CoverCommands.key(knx.metadata(object).optString("ofun"), "open"),
                        CoverCommands.value(knx.metadata(object).optString("ofun"), "open"), false);
                compactKnxAction(tile, object, "stop", "Stopp", "c02", "33", false);
                compactKnxAction(tile, object, "down", "Schließen", CoverCommands.key(knx.metadata(object).optString("ofun"), "close"),
                        CoverCommands.value(knx.metadata(object).optString("ofun"), "close"), false);
            } else if (domain.equals("scene")) compactKnxAction(tile, object, "play", "Szene ausführen", "c02", "1", false);
            else if (domain.equals("climate")&&knx.live()) {
                KnxClimate k=KnxClimate.of(knx.metadata(object), hardwareKnxState(object));
                if (k.hasSetpoint()&&Double.isFinite(k.setpoint)) for (int direction:new int[]{-1, 1}) {
                    double next=k.next(direction);
                    compactKnxAction(tile, object, direction<0?"minus":"plus", "Solltemperatur "+(direction<0?"senken":"erhöhen"), "c03",
                            Double.isFinite(next)?KnxClimate.wire(next):"", false);
                }
            }
            return tile;
        }
        if (entity.isEmpty()||!card.optString("attribute").isEmpty()||!EntitySync.source(model).equals("ha")) return tile;
        switch (domain) {
            case "light":
            case "switch":
            case "input_boolean":
            case "fan":
                if (raw.equals("on")||raw.equals("off")) compactHaAction(tile, entity, "power",
                        raw.equals("on")?"Ausschalten":"Einschalten", raw.equals("on")?"turn_off":"turn_on", new JSONObject(),
                        raw.equals("on"));
                else if (ha.ready&&state!=null&&!raw.equals("unavailable")) {
                    compactHaAction(tile, entity, "text:Ein", "Einschalten", "turn_on", new JSONObject(), false);
                    compactHaAction(tile, entity, "text:Aus", "Ausschalten", "turn_off", new JSONObject(), false);
                }
                break;
            case "climate":
                if (HaCommands.feature(attrs, 1)&&!ClimateModel.isRange(state)) {
                    for (int direction:new int[]{-1, 1}) {
                        JSONObject payload=ClimateModel.adjusted(attrs, "temperature", direction);
                        tile.action(direction<0?"minus":"plus", direction<0?"Zieltemperatur senken":"Zieltemperatur erhöhen",
                                ClimateModel.target(attrs, payload)&&haCan(entity, "set_temperature", payload)&&!ha.busy(entity), false,
                                ()->haSend(entity, "set_temperature", payload));
                    }
                }
                break;
            case "cover":
                tile.bar(attrs.optDouble("current_position", Double.NaN)/100);
                compactHaAction(tile, entity, "up", "Öffnen", "open_cover", new JSONObject(), false);
                compactHaAction(tile, entity, "stop", "Stopp", "stop_cover", new JSONObject(), false);
                compactHaAction(tile, entity, "down", "Schließen", "close_cover", new JSONObject(), false);
                break;
            case "media_player":
                boolean playing=raw.equals("playing");
                compactHaAction(tile, entity, playing?"pause":"play", playing?"Wiedergabe pausieren":"Wiedergabe starten", playing
                        ?"media_pause":"media_play", new JSONObject(), playing);
                if (haCan(entity, "media_stop", new JSONObject())) compactHaAction(tile, entity, "stop", "Wiedergabe stoppen",
                        "media_stop", new JSONObject(), false);
                break;
            case "vacuum":
            case "lawn_mower":
                boolean running=Arrays.asList("cleaning", "mowing").contains(raw);
                String start=domain.equals("vacuum")?"start":"start_mowing", dock=domain.equals("vacuum")?"return_to_base":"dock";
                compactHaAction(tile, entity, running?"pause":"play", running?"Pause":"Starten", running?"pause":start, new JSONObject(),
                        running);
                compactHaAction(tile, entity, "home", "Zur Station", dock, new JSONObject(), false);
                break;
            case "scene":
            case "button":
            case "input_button":
                String service=domain.equals("scene")?"turn_on":"press";
                tile.action("play", "Ausführen", haCan(entity, service, new JSONObject())&&!ha.busy(entity),
                        false, ()->activateHaAction(entity, service));
                break;
        }
        return tile;
    }

    /** Scenes (HA or KNX, incl. KNX scenes mapped to HA) run with one tap and have no state: a room shows them as chips. */
    boolean sceneCard(JSONObject card) {
        if (card.has("knx_only")) return "44".equals(knx.metadata(card.optString("knx_only")).optString("ofun"));
        return !card.has("native_type")&&card.optString("attribute").isEmpty()&&EntitySync.domain(card.optString("entity_id")).equals("scene");
    }

    String sceneLabel(JSONObject card, String roomName) {
        String entity=card.optString("entity_id"), uid=card.has("knx_only")?card.optString("knx_only"):entityModel(entity).optString("knx_uid");
        String name=card.has("knx_only")?config.binding(uid).optString("name", knx.title(uid))
                :EntityNames.name(config, entity, ha.states.get(entity), card.optString("name", entity));
        return EntityNames.inRoom(EntityNames.readable(name, "Szene"), roomName);
    }

    /**
     * The room's scene bar: one row that scrolls sideways. Four chips fill the width; with more, the fifth peeks in so the row
     * reads as scrollable. The HA scene run last (within RoomScenes.LAST_RUN_MS) is highlighted. Long press arranges the room.
     */
    View sceneRow(List<JSONObject> scenes, String roomId) {
        String room=config.roomName(roomId);
        List<String> haScenes=new ArrayList<>();
        for (JSONObject card:scenes) {
            String entity=card.optString("entity_id");
            if (!card.has("knx_only")&&!EntitySync.source(entityModel(entity)).equals("knx")) {
                haScenes.add(entity);
                conditionEntities.add(entity);
            }
        }
        String last=RoomScenes.lastRun(haScenes, ha.states, System.currentTimeMillis());
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setContentDescription("Szenen, seitlich wischen");
        LinearLayout line=row(this);
        scroll.addView(line, new FrameLayout.LayoutParams(-2, -2));
        float available=getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density-(sidebarVisible?244:0)-52;
        int width=dp(this, scenes.size()>4?(available-30)/4.35f:(available-30)/4);
        for (int i=0;i<scenes.size();i++) {
            JSONObject card=scenes.get(i);
            String entity=card.optString("entity_id"), uid=card.has("knx_only")?card.optString("knx_only"):entityModel(entity).optString("knx_uid");
            boolean local=card.has("knx_only")||EntitySync.source(entityModel(entity)).equals("knx");
            String label=sceneLabel(card, room);
            boolean enabled=local?knx.ids().contains(uid)&&buttonKnxAllowed(uid, "c02", "1"):haCan(entity, "turn_on", new JSONObject())&&!ha.busy(entity);
            boolean recent=!local&&entity.equals(last);
            LinearLayout chip=row(this);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(this, 14), 0, dp(this, 14), 0);
            chip.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(recent?0x33ffffff:0x22009fc7),
                    bg(recent?CYAN:NAV, dp(this, 14)), null));
            chip.addView(Icons.view(this, "play", recent?0xffffffff:CYAN, 22, false));
            TextView t=text(this, label, 15, recent?0xffffffff:TEXT);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin=dp(this, 10);
            chip.addView(t, tp);
            chip.setContentDescription("Szene ausführen: "+label+(recent?" (zuletzt ausgeführt)":""));
            chip.setEnabled(enabled);
            chip.setAlpha(enabled?1:.4f);
            chip.setOnClickListener(v->{
                if (local) {
                    if (buttonKnxAllowed(uid, "c02", "1")) knx.command(uid, "c02", "1");
                } else activateHaAction(entity, "turn_on");
            });
            chip.setOnLongClickListener(v->{
                enterLayoutEdit("devices:"+roomId);
                return true;
            });
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width, dp(this, 64));
            if (i>0) size.leftMargin=dp(this, 10);
            line.addView(chip, size);
        }
        return scroll;
    }

    private String haIcon(String entity) {
        String domain=EntitySync.domain(entity);
        if (domain.equals("sensor")||domain.equals("binary_sensor")) {
            String byClass=EntityNames.sensorIcon(HaCommands.attrs(ha.states.get(entity)).optString("device_class"));
            if (!byClass.isEmpty()) return byClass;
        }
        String feature=Icons.feature(EntitySync.domain(entity));
        if (!feature.isEmpty()) return feature;
        switch (EntitySync.domain(entity)) {
            case "light":
                return "lamp";
            case "cover":
                return "blinds";
            case "climate":
            case "fan":
                return "climate";
            case "weather":
                return "sun";
            case "scene":
            case "button":
            case "input_button":
                return "scene";
            case "switch":
            case "input_boolean":
                return "devices";
            default:
                return "sensor";
        }
    }

    void cancelRoomLighting() {
        for (Runnable stop:new ArrayList<>(roomLightingStops)) stop.run();
        roomLightingStops.clear();
    }

    private boolean roomLightingReady(JSONObject card) {
        return layoutEditScope.isEmpty()&&ha.cardReady(card);
    }

    void roomLightingSend(JSONObject card, String action, Double value) {
        roomLightingSend(card, action, value, null);
    }

    RoomLightingLocal.Bus localKnx() {
        return new RoomLightingLocal.Bus() {
            public boolean live() {
                return knx.live();
            }
            public JSONObject metadata(String uid) {
                return knx.metadata(uid);
            }
            public String state(String uid, String key) {
                return knx.state(uid, key);
            }
        };
    }

    /** Without HA, the cached card may act through approved local KNX routes. */
    boolean roomLightingLocal(JSONObject card) {
        return card!=null&&layoutEditScope.isEmpty()&&!ha.cardReady(card)&&RoomLightingLocal.usable(card, config, localKnx());
    }

    String roomLightingPower(JSONObject card) {
        return ha.cardReady(card)?RoomLighting.power(card, ha.states):RoomLighting.is(card)?RoomLightingLocal.power(card, config, localKnx()):"unknown";
    }

    String roomLightingAction(JSONObject card, String requested) {
        if (card==null) return "";
        if (ha.cardReady(card)) return CardButtons.action(card, ha.states, requested);
        if (!roomLightingLocal(card)) return "";
        if (requested.equals("toggle")) return RoomLightingLocal.toggle(card, config, localKnx());
        return (requested.equals("on")||requested.equals("off"))&&RoomLightingLocal.canPower(card, config, localKnx(), requested.equals("on"))
                ?requested:"";
    }

    boolean roomLightingSend(JSONObject card, String action, Double value, PressRepeat.Reply reply) {
        if (!action.isEmpty()&&!roomLightingPending&&!roomLightingReady(card)&&roomLightingLocal(card))
            return roomLightingSendLocal(card, action, reply);
        if (action.isEmpty()||!roomLightingReady(card)||roomLightingPending||Arrays.asList("on", "off").contains(action)
                &&!action.equals(CardButtons.action(card, ha.states, action))) {
            if (reply!=null) reply.done(false);
            return false;
        }
        roomLightingPending=true;
        ha.cardAction(card, action, value, knx.interactionTest, (result, error)->{
            roomLightingPending=false;
            if (!error.isEmpty()) message(error);
            else if (knx.interactionTest) try {
                writeDiagnostic("room-lighting-test.json", new JSONObject().put("result", result)
                        .put("request_count", ++roomLightingTestRequests).put("physical_transmission", false));
            } catch (Exception ignored) {
                Logs.ignored("DeviceCardScreens.roomLightingSend", ignored);
            }
            if (reply!=null) reply.done(error.isEmpty());
            changed();
        });
        return true;
    }

    /** Same KNX gates as device tiles and hardware buttons; interaction-test mode suppresses sending. */
    private boolean roomLightingSendLocal(JSONObject card, String action, PressRepeat.Reply reply) {
        List<RoomLightingLocal.Command> commands=action.equals("on")||action.equals("off")
                ?(roomLightingAction(card, action).equals(action)?RoomLightingLocal.commands(card, config, localKnx(), action)
                :new ArrayList<>()):RoomLightingLocal.commands(card, config, localKnx(), action);
        JSONArray sent=new JSONArray();
        for (RoomLightingLocal.Command command:commands) {
            if (command.relative) {
                if (!buttonKnxAllowed(command.uid, "c02", command.brighter?"0":"2")) continue;
                knx.relativeStep(command.uid, command.brighter);
            } else {
                if (!buttonKnxAllowed(command.uid, command.key, command.value)) continue;
                knx.command(command.uid, command.key, command.value);
            }
            sent.put(command.toString());
        }
        if (sent.length()==0) message(action.equals("on")||action.equals("off")?"Ohne Home Assistant ist diese Szene lokal nicht verfügbar"
                :"Ohne Home Assistant: keine eingeschaltete, lokal dimmbare Leuchte");
        else if (knx.interactionTest) try {
            writeDiagnostic("room-lighting-local-test.json", new JSONObject().put("card", card.optString("id")).put("action", action)
                    .put("commands", sent).put("request_count", ++roomLightingTestRequests).put("physical_transmission", false));
        } catch (Exception ignored) {
            Logs.ignored("DeviceCardScreens.roomLightingSendLocal", ignored);
        }
        if (reply!=null) reply.done(sent.length()>0);
        changed();
        return sent.length()>0;
    }

    private void roomLightingRepeat(View button, JSONObject card, String action) {
        roomLightingStops.add(RepeatButton.attach(button, new RepeatButton.Host() {
            public boolean allowed() {
                return (roomLightingReady(card)||roomLightingLocal(card))&&!roomLightingPending;
            }
            public void interacting(boolean active) {
                modal=active;
                if (!active) changed();
            }
            public void send(PressRepeat.Reply reply) {
                roomLightingSend(card, action, null, success->{
                    if (!success) {
                        modal=false;
                        changed();
                    }
                    reply.done(success);
                });
            }
        }));
    }

    private LinearLayout roomLightingCard(JSONObject card) {
        JSONArray lights=card.optJSONArray("lights");
        for (int i=0;lights!=null&&i<lights.length();i++) displayedHaEntities.add(lights.optString(i));
        boolean local=roomLightingLocal(card);
        if (local) displaysAllKnx=true;
        String power=roomLightingPower(card);
        boolean ready=roomLightingReady(card), on=power.equals("on");
        RoomLightingViews.Local offline=local?new RoomLightingViews.Local(power,
                RoomLightingLocal.canPower(card, config, localKnx(), true), RoomLightingLocal.canPower(card, config, localKnx(), false),
                RoomLightingLocal.canDim(card, config, localKnx())):null;
        if (!page.equals("detail")) {
            String status=ha.cardReady(card)?(on?"Licht an":power.equals("off")?"Licht aus":"Beleuchtung")
                    :local?"Lokal (KNX) · "+(on?"Licht an":power.equals("off")?"Licht aus":"Status unvollständig"):"Nicht verbunden";
            CompactDeviceCard tile=new CompactDeviceCard(this, card.optString("name"), "lamp", status, AMBER, ()->openDetails(card),
                    page.equals("favorites"));
            if (local&&power.equals("unknown")) {
                // Incomplete local feedback: no guessed toggle; explicit On/Off live in the detail view.
                tile.action("power", "Ein / Aus", offline.on||offline.off, false, ()->openDetails(card));
            } else if (local) {
                tile.action("power", on?"Ausschalten":"Einschalten", on?offline.off:offline.on, on, ()->roomLightingSend(card, on?"off":"on", null));
            } else {
                tile.action("power", on?"Ausschalten":"Einschalten", ready&&!power.equals("unknown")
                        &&card.optBoolean(on?"scene_off_allowed":"scene_on_allowed"), on, ()->roomLightingSend(card, on?"off":"on", null));
            }
            boolean dim=local?offline.dim&&!power.equals("off"):ready&&on;
            View down=tile.action("down", "Dunkler", dim, false, ()->roomLightingSend(card, "darker", null)),
                    up=tile.action("up", "Heller", dim, false, ()->roomLightingSend(card, "brighter", null));
            roomLightingRepeat(down, card, "darker");
            roomLightingRepeat(up, card, "brighter");
            return tile;
        }
        return RoomLightingViews.details(this, card, ha.states, ready, offline, new RoomLightingViews.Host() {
            public void send(String action, Double value) {
                roomLightingSend(card, action, value);
            }
            public void repeat(View view, String action) {
                roomLightingRepeat(view, card, action);
            }
            public void interacting(boolean active) {
                modal=active;
            }
            public void refresh() {
                changed();
            }
            public String room(String area) {
                return config.roomName("ha:"+area);
            }
        });
    }

    LinearLayout haCard(JSONObject card) {
        if (RoomLighting.is(card)) return roomLightingCard(card);
        if (PanelCards.isClock(card)) return clockCard();
        if (!page.equals("detail")) return compactDeviceCard(card);
        if (card.optString("native_type").equals("custom:button-card")&&EntitySync.domain(card.optString("entity_id")).equals("cover")) {
            try {
                JSONObject nativeCover=new JSONObject(card.toString());
                nativeCover.remove("native_type");
                return haCard(nativeCover);
            } catch (Exception ignored) {
                Logs.ignored("DeviceCardScreens.haCard", ignored);
            }
        }
        if (card.has("native_type")&&!MediaPresentation.canonicalCard(card)&&!CardPolicy.camera(card)) return nativeCards.create(card,
                page.equals("detail"));
        String entity=card.optString("entity_id");
        displayedHaEntities.add(entity);
        ordinaryHaEntities.add(entity);
        JSONObject m=entityModel(entity);
        String source=m.length()==0?"display":EntitySync.source(m), uid=m.optString("knx_uid");
        if (source.equals("knx")) {
            if (knx.ids().contains(uid)) return knxCard(uid, entity);
            LinearLayout c=card(this);
            LinearLayout title=row(this);
            title.addView(text(this, m.optString("name", entity), 17, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
            sourceIndicator(title, "knx");
            c.addView(title);
            gap(c, 12);
            c.addView(text(this, "Nicht verfügbar", 22, MUTED));
            return c;
        }
        JSONObject state=ha.states.get(entity), a=HaCommands.attrs(state);
        boolean control=source.equals("ha")&&card.optString("attribute").isEmpty();
        String domain=EntitySync.domain(entity);
        int tint=domain.equals("light")?AMBER:domain.equals("climate")?GREEN:BLUE;
        LinearLayout c=card(this);
        c.setContentDescription("Entität: "+entity);
        LinearLayout top=row(this);
        top.addView(Icons.view(this, haIcon(entity), tint, 40, true));
        String name=m.optBoolean("name_override")?m.optString("name"):card.optBoolean("dashboard_name")
                ||card.optBoolean("name_override")?card.optString("name"):a.optString("friendly_name",
                m.optString("name", card.optString("name", entity)));
        TextView title=text(this, name, 16, TEXT);
        title.setTag(DETAIL_TITLE);
        top.setTag(DETAIL_HEADER);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin=dp(this, 12);
        top.addView(title, np);
        sourceIndicator(top, source);
        c.addView(top);
        gap(c, 14);
        Object value=state==null?"Nicht verfügbar":card.optString("attribute")
                .isEmpty()?state.optString("state"):a.opt(card.optString("attribute"));
        String label=!ha.ready?"Nicht verbunden":value==null||value==JSONObject.NULL?"Nicht verfügbar"
                :(card.optString("attribute").isEmpty()?StateLabels.display(String.valueOf(value)):String.valueOf(value));
        if (!a.optString("unit_of_measurement").isEmpty()) label+=" "+a.optString("unit_of_measurement");
        if (!card.optString("attribute").isEmpty()||domain.equals("climate")&&state==null
                ||!Arrays.asList("sensor", "binary_sensor", "climate", "cover", "light", "scene", "button", "input_button", "media_player", "switch", "input_boolean")
                .contains(domain)||!control&&domain.equals("media_player")||!control&&Arrays.asList("light", "scene", "switch", "input_boolean").contains(domain)) c.addView(text(this, label, 22, ha.ready?TEXT:MUTED));
        if (ha.busy(entity)) {
            gap(c, 8);
            c.addView(text(this, "Warte auf gemeldeten Status …", 12, CYAN));
        }
        if (card.optString("attribute").isEmpty()) {
            if (domain.equals("camera")) nativeCards.camera(c, entity, card.optJSONObject("card_config"));
            if (domain.equals("sensor")||domain.equals("binary_sensor")) nativeCards.sensor(c, entity);
            if (!control&&domain.equals("climate")) {
                c.addView(text(this, label, 15, MUTED));
                DeviceControls.climate(this, c, state, ClimateModel.unit(a, ha.temperatureUnit), deviceControls(entity));
            }
            if (!control&&domain.equals("fan")&&state!=null) DeviceControls.fan(this, c, state, deviceControls(entity));
        }
        if (domain.equals("weather")) nativeCards.weather(c, entity);
        if (domain.equals("media_player")&&!control) nativeCards.artwork(c, entity);
        if (hasCardFeature(card, "trend-graph")) nativeCards.trend(c, entity, page.equals("detail"));
        if (control&&domain.equals("cover")&&page.equals("detail")&&state!=null) {
            gap(c, 8);
            c.addView(haCoverPanel(entity, state, a));
            gap(c, 12);
            c.addView(text(this, config.roomName(effectiveRoom(card)), 11, MUTED));
            return c;
        }
        if (control) {
            gap(c, 12);
            if (!page.equals("detail")
                    &&(domain.equals("cover")||domain.equals("climate"))) c.addView(new DeviceVisuals(this, domain, a, state==null?""
                    :state.optString("state")), new LinearLayout.LayoutParams(-1, dp(this, 230)));
            addHaControls(c, entity, state);
        }
        if (control&&domain.equals("cover")&&hasCardFeature(card, "cover-tilt-favorite")) {
            LinearLayout presets=row(this);
            for (int pct:new int[]{0, 50, 100}) {
                JSONObject valueData=data("tilt_position", pct);
                if (haCan(entity, "set_cover_tilt_position", valueData)) presets.addView(button(this,
                        pct+" % Lamellen", ()->haSend(entity, "set_cover_tilt_position", valueData)));
            }
            c.addView(presets);
        }
        gap(c, 12);
        c.addView(text(this, config.roomName(effectiveRoom(card)), 11, MUTED));
        return c;
    }

    private CoverPanel haCoverPanel(String entity, JSONObject state, JSONObject a) {
        String deviceClass=a.optString("device_class");
        return new CoverPanel(this, a.optDouble("current_position", Double.NaN), a.optDouble("current_tilt_position", Double.NaN),
                state.optString("state"), Arrays.asList("garage", "gate", "door").contains(deviceClass), new CoverPanel.Host() {
            public boolean enabled() {
                return haCan(entity, "open_cover", new JSONObject())&&!ha.busy(entity);
            }
            public boolean stopEnabled() {
                return haCan(entity, "stop_cover", new JSONObject());
            }
            public void open() {
                haSend(entity, "open_cover", new JSONObject());
            }
            public void stop() {
                haSend(entity, "stop_cover", new JSONObject());
            }
            public void close() {
                haSend(entity, "close_cover", new JSONObject());
            }
            public boolean canPosition() {
                return haCan(entity, "set_cover_position", data("position", 50))&&Double.isFinite(a.optDouble("current_position", Double.NaN));
            }
            public void position(int opening) {
                haSend(entity, "set_cover_position", data("position", opening));
            }
            public boolean canTilt() {
                return haCan(entity, "set_cover_tilt_position", data("tilt_position", 50));
            }
            public void tilt(int opening) {
                haSend(entity, "set_cover_tilt_position", data("tilt_position", opening));
            }
        });
    }

    private boolean hasCardFeature(JSONObject card, String type) {
        JSONArray list=card.optJSONArray("features");
        if (list==null) return false;
        for (int i=0;i<list.length();i++) if (list.optJSONObject(i)!=null&&list.optJSONObject(i).optString("type")
                .equals(type)) return true;
        return false;
    }

    void openDetails(JSONObject card) {
        nativeCards.resetSensorHistory();
        detailReturnPage=page;
        detailCard=card;
        if (!card.has("native_type")&&!card.has("knx_only")&&!card.has("attribute")) {
            String entity=card.optString("entity_id");
            for (int i=0;i<homeCards().cards.length();i++) {
                JSONObject widget=homeCards().cards.optJSONObject(i);
                if (entity.equals(widget.optString("entity_id"))&&HomeLayout.deviceWidget(widget)) {
                    detailCard=widget;
                    break;
                }
            }
        }
        page="detail";
        render();
    }

    void closeDetails() {
        page=detailReturnPage;
        detailCard=null;
        render();
    }

    void detailView() {
        if (detailCard==null) {
            go("home");
            return;
        }
        // Back, rotary hint, favorite and settings sit in the page header and the device name is the page title,
        // so the card itself starts right below the header and fits the screen without scrolling.
        TextView back=button(this, "‹ Zurück", this::closeDetails);
        LinearLayout.LayoutParams backSize=new LinearLayout.LayoutParams(-2, dp(this, 56));
        backSize.rightMargin=dp(this, 16);
        headerStart.addView(back, backSize);
        RotaryController.Binding knob=rotaryBinding();
        if (knob!=null) {
            // Knob icon plus the short target, so the device name in the title keeps its room.
            LinearLayout hint=row(this);
            hint.setGravity(Gravity.CENTER_VERTICAL);
            hint.addView(Icons.view(this, "knob", MUTED, 20, false));
            TextView label=text(this, rotaryHintText(knob), 12, MUTED);
            label.setMaxWidth(dp(this, 190));
            label.setMaxLines(2);
            LinearLayout.LayoutParams labelSize=new LinearLayout.LayoutParams(-2, -2);
            labelSize.leftMargin=dp(this, 6);
            hint.addView(label, labelSize);
            hint.setContentDescription("Drehrad: "+rotaryHintText(knob));
            LinearLayout.LayoutParams hintSize=new LinearLayout.LayoutParams(-2, -2);
            hintSize.leftMargin=dp(this, 12);
            hintSize.rightMargin=dp(this, 8);
            headerEnd.addView(hint, hintSize);
        }
        String settingsEntity=detailCard.optString("entity_id"), uid=detailCard.optString("knx_only");
        if (!settingsEntity.isEmpty()||!uid.isEmpty()) {
            String owner=settingsEntity.isEmpty()?mappedOwner(uid):settingsEntity;
            boolean localFavorite=owner.isEmpty();
            String favoriteId=localFavorite?uid:owner;
            headerEnd.addView(favoriteButton(localFavorite, favoriteId));
            FrameLayout settings=iconButton(this, "settings", MUTED, 32, "Geräteeinstellungen öffnen", ()->{
                entitySettingsQuery=owner.isEmpty()?uid:owner;
                entitySettingsOffset=0;
                settingsTab="entities";
                go("settings");
            });
            settings.setTooltipText("Geräteeinstellungen");
            headerEnd.addView(settings);
        }
        LinearLayout card=detailCard.has("knx_only")?knxCard(detailCard.optString("knx_only")):haCard(detailCard);
        View heading=card.findViewWithTag(DETAIL_HEADER);
        if (heading!=null) {
            View name=heading.findViewWithTag(DETAIL_TITLE);
            if (name instanceof TextView&&((TextView) name).getText().length()>0) {
                pageTitle.setText(((TextView) name).getText());
                heading.setVisibility(View.GONE);
            }
        }
        content.addView(card);
    }

    void favoriteBadges() {
        pageBadges(FavoriteBadges.FAVORITES, editingDevices(PanelLayout.FAVORITES));
    }

    /**
     * A page's badges in its header (Favoriten, Zuhause or a room), set up on the panel while the page is arranged. They use
     * the header's free space, so the tiles keep their height. Unavailable entities, and badges set to show only while
     * active, are left out until they apply again.
     */
    void pageBadges(String page, boolean editing) {
        JSONArray badges=FavoriteBadges.list(config, page);
        if (editing) {
            // While the page is being arranged, the header offers the badge editor in place of the badges.
            headerEnd.addView(button(this, badges.length()==0?"Badges hinzufügen":"Badges bearbeiten", ()->editPageBadges(page)));
            return;
        }
        if (badges.length()==0) return;
        LinearLayout line=row(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        for (int i=0;i<badges.length();i++) {
            JSONObject item=badges.optJSONObject(i);
            View chip=item==null?null:favoriteBadge(item);
            if (chip!=null) line.addView(chip);
        }
        if (line.getChildCount()==0) return;
        // The page title keeps its natural width; the badges scroll in the rest of the header.
        pageTitle.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams end=(LinearLayout.LayoutParams) headerEnd.getLayoutParams();
        end.width=0;
        end.weight=1;
        end.leftMargin=dp(this, 12);
        headerEnd.setLayoutParams(end);
        headerEnd.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        // A soft edge shows that more badges wait beyond the visible ones.
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(this, 24));
        scroll.addView(line);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2, -2);
        size.gravity=Gravity.CENTER_VERTICAL;
        headerEnd.addView(scroll, size);
    }

    /** The KNX object a badge reads: a local KNX target, or the mapping of an HA entity whose source is KNX; else "". */
    private String badgeKnx(String target) {
        String uid=target.startsWith("knx:")?target.substring(4)
                :EntitySync.source(entityModel(target.substring(3))).equals("knx")?entityModel(target.substring(3)).optString("knx_uid"):"";
        return !uid.isEmpty()&&knx.ids().contains(uid)?uid:"";
    }

    /** A badge for a saved entry, or null while it has no value to show (unavailable, KNX object unknown, or off and hidden). */
    private View favoriteBadge(JSONObject badge) {
        String target=badge.optString("target"), alias=badge.optString("name").trim();
        if (target.startsWith("ha:")) {
            String id=target.substring(3), uid=badgeKnx(target);
            if (!uid.isEmpty()) {
                displayedKnx.add(uid);
                return knxBadge(badge, uid, alias.isEmpty()?EntityNames.name(config, id, ha.states.get(id), knx.title(uid)):alias,
                        data("entity_id", id));
            }
            if (EntitySync.source(entityModel(id)).equals("knx")) return null;
            displayedHaEntities.add(id);
            JSONObject state=ha.ready?ha.states.get(id):null;
            return SensorPresentation.available(state)?haBadge(badge, id, alias, state):null;
        }
        String uid=badgeKnx(target);
        if (uid.isEmpty()) return null;
        displayedKnx.add(uid);
        return knxBadge(badge, uid, alias.isEmpty()?knxBadgeName(uid):alias, data("knx_only", uid));
    }

    /** By default scenes, scripts and buttons run on tap when allowed and everything else opens details; a badge may choose. */
    private View haBadge(JSONObject badge, String id, String alias, JSONObject state) {
        JSONObject a=HaCommands.attrs(state);
        Boolean active=FavoriteBadges.haActive(id, state);
        if (!FavoriteBadges.visible(badge, active)) return null;
        String domain=EntitySync.domain(id), text=SensorPresentation.badge(id, !alias.isEmpty()?alias
                :entityModel(id).optString("name", a.optString("friendly_name", id)), state);
        boolean alert=domain.equals("binary_sensor")&&state.optString("state").equals("on")
                &&Arrays.asList("problem", "safety", "smoke", "gas", "moisture", "window", "door", "opening", "garage_door")
                .contains(a.optString("device_class"));
        boolean action=Arrays.asList("scene", "script", "button", "input_button").contains(domain);
        String service=domain.equals("button")||domain.equals("input_button")?"press":"turn_on";
        String feature=Icons.feature(entityModel(id).optString("icon", a.optString("icon")));
        String icon=!badge.optString("icon").isEmpty()?badge.optString("icon"):action?"scene":feature.isEmpty()?haIcon(id):feature;
        JSONObject details=data("entity_id", id);
        String tap=badge.optString("tap");
        if (tap.isEmpty()) {
            boolean runnable=action&&haCan(id, service, new JSONObject())&&!ha.busy(id);
            return badgeChip(icon, alert, active, text, runnable?text+" ausführen":text, ()->{
                if (runnable) activateHaAction(id, service);
                else openDetails(details);
            }, details);
        }
        return badgeChip(icon, alert, active, text, badgeTapDescription(text, tap), ()->badgeTap(badge.optString("target"), tap, text,
                details), details);
    }

    /** Local KNX value, read and controlled without Home Assistant; tapping opens the KNX details unless the badge chooses. */
    private View knxBadge(JSONObject badge, String uid, String name, JSONObject details) {
        String fun=knx.metadata(uid).optString("ofun"), category=Capabilities.category(fun);
        Boolean active=FavoriteBadges.knxActive(fun, hardwareKnxState(uid));
        if (!FavoriteBadges.visible(badge, active)) return null;
        // Without a value yet, a KNX summary is only the category; the badge then shows the name alone.
        boolean noValue=!KnxTypes.sensor(fun)&&KnxTypes.readings(knx.metadata(uid), hardwareKnxState(uid)).isEmpty();
        String text=KnxTypes.valueSender(fun)||noValue?name:name+" · "+knxSummary(uid);
        String icon=!badge.optString("icon").isEmpty()?badge.optString("icon"):category.equals("Licht")?"lamp"
                :category.equals("Beschattung")?"blinds":category.equals("Raumklima")?"climate"
                :category.equals("Szenen")?"scene":KnxTypes.icon(fun, name);
        String tap=badge.optString("tap");
        return badgeChip(icon, false, active, text, badgeTapDescription(text, tap),
                tap.isEmpty()?()->openDetails(details):()->badgeTap(badge.optString("target"), tap, text, details), details);
    }

    private String badgeTapDescription(String text, String tap) {
        if (tap.isEmpty()||tap.equals("details")) return text;
        if (tap.equals("none")) return text+" · lange drücken für Details";
        return text+" · "+FavoriteBadges.tapLabel(tap);
    }

    /** A chosen tap: details, nothing, or a direct control through the same commands the hardware buttons use. */
    private void badgeTap(String target, String tap, String name, JSONObject details) {
        if (tap.equals("details")) {
            openDetails(details);
            return;
        }
        if (tap.equals("none")) return;
        try {
            String uid=badgeKnx(target);
            ButtonActions.Command command;
            Runnable send;
            if (!uid.isEmpty()) {
                command=ButtonActions.knxCommand(knx.metadata(uid), hardwareKnxState(uid), tap);
                if (command==null||command.control!=null||!buttonKnxAllowed(uid, command.key, command.value)) {
                    message("Aktion gerade nicht möglich");
                    return;
                }
                send=()->{
                    if (buttonKnxAllowed(uid, command.key, command.value)) knx.command(uid, command.key, command.value);
                };
            } else if (target.startsWith("ha:")) {
                String id=target.substring(3);
                command=ButtonActions.haCommand(id, ha.states.get(id), tap);
                boolean stop=command!=null&&command.service.equals("stop_cover");
                if (command==null||command.control!=null||ha.busy(id)&&!stop||!haCan(id, command.service, command.data)) {
                    message("Aktion gerade nicht möglich");
                    return;
                }
                send=()->{
                    if ((!ha.busy(id)||stop)&&haCan(id, command.service, command.data)) haSend(id, command.service, command.data);
                };
            } else return;
            if (!command.confirm) {
                send.run();
                return;
            }
            modal=true;
            settingsDialog(this).setTitle("Aktion ausführen?").setMessage(name)
                    .setPositiveButton("Ausführen", (dialog, which)->send.run()).setNegativeButton("Abbrechen", null)
                    .setOnDismissListener(dialog->{
                modal=false;
                changed();
            }).show();
        } catch (JSONException invalid) {
            Logs.ignored("FavoriteBadges.tap", invalid);
            message("Aktion gerade nicht möglich");
        }
    }

    /**
     * A small pill: icon and short text. Active targets (a light that is on, an open cover) light up amber, inactive ones
     * dim their icon, and alerts tint the whole pill. A long press always opens details.
     */
    private View badgeChip(String icon, boolean alert, Boolean active, String text, String description, Runnable tap,
            JSONObject details) {
        int tone=alert||Boolean.TRUE.equals(active)?AMBER:Boolean.FALSE.equals(active)?MUTED:CYAN;
        int fill=alert?(AMBER&0x00ffffff)|0x26000000:Boolean.TRUE.equals(active)?(AMBER&0x00ffffff)|0x14000000:PANEL;
        LinearLayout chip=row(this);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(this, 10), 0, dp(this, 12), 0);
        chip.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7),
                bg(fill, dp(this, 18)), null));
        chip.addView(Icons.view(this, icon, tone, 18, false));
        TextView value=text(this, text, 13, TEXT);
        value.setMaxLines(1);
        value.setMaxWidth(dp(this, 220));
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams valueSize=new LinearLayout.LayoutParams(-2, -2);
        valueSize.leftMargin=dp(this, 6);
        chip.addView(value, valueSize);
        chip.setContentDescription(description);
        chip.setOnClickListener(v->tap.run());
        chip.setOnLongClickListener(v->{
            openDetails(details);
            return true;
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2, dp(this, 36));
        size.leftMargin=dp(this, 6);
        chip.setLayoutParams(size);
        return chip;
    }

    /** Name and origin of a badge target for the editor and its picker. */
    private String badgeTargetName(String target) {
        if (target.startsWith("knx:")) return knxBadgeName(target.substring(4));
        String id=target.substring(3);
        return EntityNames.name(config, id, ha.states.get(id), id);
    }

    /** Like the KNX tile: an ETS placeholder such as "..." becomes "Licht 1.8". */
    private String knxBadgeName(String uid) {
        String category=Capabilities.category(knx.metadata(uid).optString("ofun"));
        return EntityNames.readable(config.binding(uid).optString("name", knx.title(uid)),
                (category.equals("Licht")?"Licht":category.equals("Beschattung")?"Beschattung":"Gerät")+" "+uid);
    }

    private String badgeTargetDetail(String target) {
        if (target.startsWith("knx:")) {
            String uid=target.substring(4);
            return config.roomName(config.binding(uid).optString("room"))+" · KNX lokal · "+uid;
        }
        String id=target.substring(3);
        JSONObject model=entityModel(id);
        return config.roomName(model.optString("room"))+" · "+(EntitySync.source(model).equals("knx")?"KNX lokal":"Home Assistant")+" · "+id;
    }

    private String badgeTargetRoom(String target) {
        return target.startsWith("knx:")?config.binding(target.substring(4)).optString("room")
                :entityModel(target.substring(3)).optString("room");
    }

    /** HA entities known to the panel and local KNX objects without an HA entity; on a room page, that room's come first. */
    private List<String> badgeTargets(String page) {
        List<String> targets=new ArrayList<>();
        Iterator<String> ids=config.haEntities().keys();
        while (ids.hasNext()) {
            String id=ids.next();
            JSONObject model=config.haEntities().optJSONObject(id);
            if (EntitySync.inSettings(model)&&!model.optBoolean("disabled")) targets.add("ha:"+id);
        }
        for (String uid:visibleKnxIds()) if (mappedOwner(uid).isEmpty()) targets.add("knx:"+uid);
        targets.sort((a, b)->badgeTargetName(a).compareToIgnoreCase(badgeTargetName(b)));
        if (page.startsWith("room:")) {
            String own=page.substring(5);
            targets.sort(Comparator.comparingInt(t->own.equals(badgeTargetRoom(t))?0:1));
        }
        return targets;
    }

    /** Direct controls a badge target offers: KNX commands for local KNX objects and KNX-sourced entities, else HA ones. */
    private List<String> badgeActions(String target) {
        List<ButtonActions.Option> options;
        String uid=badgeKnx(target);
        if (!uid.isEmpty()) options=ButtonActions.knx(knx.metadata(uid), hardwareKnxState(uid));
        else if (target.startsWith("ha:")) options=ButtonActions.ha(target.substring(3), ha.states.get(target.substring(3)));
        else options=new ArrayList<>();
        List<String> result=new ArrayList<>();
        for (ButtonActions.Option option:options) if (FavoriteBadges.TAPS.contains(option.id)&&!result.contains(option.id))
            result.add(option.id);
        return result;
    }

    /** Whether a badge target has an on/off state, so "show only while active" and its colour apply. */
    private boolean badgeHasActive(String target) {
        String uid=badgeKnx(target);
        if (!uid.isEmpty()) return Capabilities.light(knx.metadata(uid).optString("ofun"));
        return target.startsWith("ha:")&&FavoriteBadges.haActive(target.substring(3), new JSONObject())!=null;
    }

    /** What the automatic tap does for a target, so the editor can say it. */
    private String badgeAutoTap(String target) {
        String domain=target.startsWith("ha:")&&badgeKnx(target).isEmpty()?EntitySync.domain(target.substring(3)):"";
        return Arrays.asList("scene", "script", "button", "input_button").contains(domain)?"Ausführen":"Details öffnen";
    }

    /** The editor's icon for a badge: its chosen icon, else roughly the automatic one. */
    private String badgeEditorIcon(JSONObject badge) {
        if (!badge.optString("icon").isEmpty()) return badge.optString("icon");
        String target=badge.optString("target"), uid=badgeKnx(target);
        if (!uid.isEmpty()) {
            String fun=knx.metadata(uid).optString("ofun"), category=Capabilities.category(fun);
            return category.equals("Licht")?"lamp":category.equals("Beschattung")?"blinds":category.equals("Raumklima")?"climate"
                    :category.equals("Szenen")?"scene":KnxTypes.icon(fun, badgeTargetName(target));
        }
        if (!target.startsWith("ha:")) return "sensor";
        String id=target.substring(3);
        if (Arrays.asList("scene", "script", "button", "input_button").contains(EntitySync.domain(id))) return "scene";
        String feature=Icons.feature(entityModel(id).optString("icon", HaCommands.attrs(ha.states.get(id)).optString("icon")));
        return feature.isEmpty()?haIcon(id):feature;
    }

    private String badgeOptionsSummary(JSONObject badge) {
        List<String> parts=new ArrayList<>();
        if (!badge.optString("name").isEmpty()) parts.add("„"+badge.optString("name")+"“");
        parts.add("Tippen: "+(badge.optString("tap").isEmpty()?badgeAutoTap(badge.optString("target"))
                :FavoriteBadges.tapLabel(badge.optString("tap"))));
        if ("active".equals(badge.optString("show"))) parts.add("nur wenn aktiv");
        return android.text.TextUtils.join(" · ", parts);
    }

    /** One badge's alias, icon, tap and visibility; done updates the draft, which is saved with the whole list. */
    private void editFavoriteBadge(JSONObject badge, java.util.function.Consumer<JSONObject> done) {
        String target=badge.optString("target");
        LinearLayout form=form();
        form.addView(text(this, badgeTargetDetail(target), 12, MUTED));
        gap(form, 12);
        form.addView(text(this, "ALIAS", 12, MUTED));
        EditText alias=new EditText(this);
        alias.setSingleLine(true);
        alias.setTextSize(15);
        alias.setHint(badgeTargetName(target));
        alias.setText(badge.optString("name"));
        alias.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(FavoriteBadges.MAX_ALIAS)});
        alias.setContentDescription("Alias für "+badgeTargetName(target));
        styleSettingsField(alias);
        form.addView(alias, new LinearLayout.LayoutParams(-1, -2));
        gap(form, 12);

        form.addView(text(this, "BEIM ANTIPPEN", 12, MUTED));
        List<String> taps=new ArrayList<>(Arrays.asList("", "details", "none"));
        taps.addAll(badgeActions(target));
        String savedTap=badge.optString("tap");
        if (!taps.contains(savedTap)) taps.add(savedTap);
        List<String> tapLabels=new ArrayList<>();
        for (String tap:taps) tapLabels.add(tap.isEmpty()?"Automatisch · "+badgeAutoTap(target)
                :tap.equals("none")?"Nichts · lange drücken öffnet Details"
                :FavoriteBadges.tapLabel(tap)+(tap.equals(savedTap)&&!badgeActions(target).contains(tap)
                &&!Arrays.asList("details", "none").contains(tap)?" (derzeit nicht verfügbar)":""));
        Spinner tap=spinner(form, tapLabels, taps.indexOf(savedTap));
        tap.setContentDescription("Aktion beim Antippen");
        gap(form, 12);

        form.addView(text(this, "SYMBOL", 12, MUTED));
        final String[] icon={badge.optString("icon")};
        android.widget.GridLayout grid=new android.widget.GridLayout(this);
        grid.setColumnCount(8);
        List<String> icons=new ArrayList<>();
        icons.add("");
        icons.addAll(Arrays.asList(FavoriteBadges.ICONS));
        List<FrameLayout> cells=new ArrayList<>();
        Runnable mark=()->{
            for (int i=0;i<cells.size();i++) {
                boolean selected=icons.get(i).equals(icon[0]);
                android.graphics.drawable.GradientDrawable fill=bg(selected?NAV:0, dp(this, 12));
                if (selected) fill.setStroke(dp(this, 2), CYAN);
                cells.get(i).setBackground(fill);
                cells.get(i).setSelected(selected);
            }
        };
        for (String kind:icons) {
            FrameLayout cell=new FrameLayout(this);
            if (kind.isEmpty()) {
                TextView auto=text(this, "Auto", 12, CYAN);
                auto.setGravity(Gravity.CENTER);
                cell.addView(auto, new FrameLayout.LayoutParams(-1, -1));
            } else cell.addView(Icons.view(this, kind, CYAN, 24, false), new FrameLayout.LayoutParams(dp(this, 24), dp(this, 24),
                    Gravity.CENTER));
            cell.setContentDescription("Symbol: "+FavoriteBadges.iconLabel(kind));
            cell.setTooltipText(FavoriteBadges.iconLabel(kind));
            cell.setOnClickListener(v->{
                icon[0]=kind;
                mark.run();
            });
            android.widget.GridLayout.LayoutParams size=new android.widget.GridLayout.LayoutParams();
            size.width=dp(this, 56);
            size.height=dp(this, 48);
            grid.addView(cell, size);
            cells.add(cell);
        }
        mark.run();
        form.addView(grid);
        gap(form, 12);

        form.addView(text(this, "ANZEIGEN", 12, MUTED));
        Spinner show=null;
        if (badgeHasActive(target)) {
            show=spinner(form, Arrays.asList("Immer", "Nur wenn aktiv · z. B. Licht an, Fenster offen"),
                    "active".equals(badge.optString("show"))?1:0);
            show.setContentDescription("Wann der Badge erscheint");
        } else form.addView(text(this, "Immer · dieses Gerät hat keinen Ein/Aus-Zustand.", 13, MUTED));
        final Spinner showChoice=show;

        AlertDialog dialog=settingsDialog(this).setTitle(badgeTargetName(target)).setView(scrollForm(form))
                .setPositiveButton("Übernehmen", null).setNegativeButton("Abbrechen", null).create();
        showForm(dialog, ()->{
            try {
                JSONObject next=FavoriteBadges.item(target, alias.getText().toString());
                next=FavoriteBadges.with(next, "tap", taps.get(Math.max(0, tap.getSelectedItemPosition())));
                next=FavoriteBadges.with(next, "icon", icon[0]);
                next=FavoriteBadges.with(next, "show", showChoice!=null&&showChoice.getSelectedItemPosition()==1?"active":"");
                done.accept(next);
                dialog.dismiss();
            } catch (JSONException invalid) {
                message("Badge konnte nicht übernommen werden");
            }
        }, 620);
    }

    /**
     * Badges are edited as a whole: add, drag by the handle to sort, open one for alias, icon, tap and visibility, and
     * remove, then saved with the panel's own settings.
     */
    void editPageBadges(String page) {
        String pageName=page.equals(FavoriteBadges.FAVORITES)?"Favoriten":page.equals(FavoriteBadges.HOME)?"Zuhause"
                :config.roomName(page.substring(5));
        List<JSONObject> draft=new ArrayList<>();
        JSONArray saved=FavoriteBadges.list(config, page);
        for (int i=0;i<saved.length();i++) {
            JSONObject b=saved.optJSONObject(i);
            try {
                if (b!=null) draft.add(JsonTree.copy(b));
            } catch (JSONException ignored) {
                Logs.ignored("FavoriteBadges.edit", ignored);
            }
        }
        LinearLayout form=form();
        form.addView(text(this, "Kleine Anzeigen oben auf der Seite "+pageName+". Am Griff ziehen zum Sortieren, antippen für Alias, "
                +"Symbol und Aktion. KNX-Geräte zeigen ihren lokalen KNX-Wert, auch ohne Home Assistant.", 13, MUTED));
        gap(form, 12);
        LinearLayout rows=column(this);
        form.addView(rows);
        ScrollView scroll=scrollForm(form);
        final Runnable[] rebuild={null};
        final LocationOrder[] order={null};
        rebuild[0]=()->{
            if (order[0]!=null) order[0].close();
            order[0]=new LocationOrder(scroll, new LocationOrder.Host() {
                public boolean move(boolean floor, String source, String target, boolean after) {
                    return FavoriteBadges.move(draft, source, target, after);
                }
                public void busy(boolean active) {}
                public void refresh() {
                    rebuild[0].run();
                }
            }, "Badge");
            rows.removeAllViews();
            if (draft.isEmpty()) rows.addView(text(this, "Noch keine Badges.", 14, MUTED));
            for (int i=0;i<draft.size();i++) {
                final int index=i;
                JSONObject badge=draft.get(i);
                String target=badge.optString("target");
                LinearLayout line=row(this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, dp(this, 4), dp(this, 4), dp(this, 4));
                line.setBackground(bg(PANEL, dp(this, 12)));
                FrameLayout preview=new FrameLayout(this);
                preview.addView(Icons.view(this, badgeEditorIcon(badge), CYAN, 22, false), new FrameLayout.LayoutParams(dp(this, 22),
                        dp(this, 22), Gravity.CENTER));
                line.addView(preview, new LinearLayout.LayoutParams(dp(this, 44), dp(this, 44)));
                LinearLayout labels=column(this);
                String shown=badge.optString("name").isEmpty()?badgeTargetName(target):badge.optString("name");
                labels.addView(text(this, shown, 15, TEXT));
                labels.addView(text(this, badgeTargetDetail(target), 11, MUTED));
                labels.addView(text(this, badgeOptionsSummary(badge), 11, CYAN));
                line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                Runnable open=()->editFavoriteBadge(draft.get(index), next->{
                    draft.set(index, next);
                    rebuild[0].run();
                });
                labels.setOnClickListener(v->open.run());
                labels.setContentDescription(shown+" bearbeiten");
                preview.setOnClickListener(v->open.run());
                line.addView(iconButton(this, "chevron-right", CYAN, 24, shown+" bearbeiten", open));
                line.addView(iconButton(this, "minus", MUTED, 24, "Badge entfernen", ()->{
                    draft.remove(index);
                    rebuild[0].run();
                }));
                line.addView(order[0].attach(false, target, "badges", shown, line, line));
                rows.addView(line);
                gap(rows, 8);
            }
            if (draft.size()<FavoriteBadges.MAX) rows.addView(button(this, "+ Badge hinzufügen", ()->{
                List<PickerSearch.Item> items=new ArrayList<>();
                for (String target:badgeTargets(page)) {
                    boolean used=false;
                    for (JSONObject b:draft) used|=b.optString("target").equals(target);
                    if (!used) items.add(new PickerSearch.Item(target, badgeTargetName(target), badgeTargetDetail(target)));
                }
                SearchPicker.show(this, "Badge auswählen", items, "", picked->{
                    try {
                        draft.add(FavoriteBadges.item(picked, ""));
                    } catch (JSONException ignored) {
                        Logs.ignored("FavoriteBadges.add", ignored);
                    }
                    rebuild[0].run();
                }, ()->{});
            }));
            else rows.addView(text(this, "Höchstens "+FavoriteBadges.MAX+" Badges.", 13, MUTED));
        };
        rebuild[0].run();
        AlertDialog dialog=settingsDialog(this).setTitle("Badges · "+pageName).setView(scroll)
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        dialog.setOnDismissListener(d->{
            if (order[0]!=null) order[0].close();
        });
        showForm(dialog, ()->{
            try {
                JSONArray next=new JSONArray();
                for (JSONObject b:draft) next.put(b);
                savePreferences("panel_cards", FavoriteBadges.withBadges(config.data.optJSONObject("panel_cards"), page, next));
                dialog.dismiss();
                render();
            } catch (Exception invalid) {
                message("Badges konnten nicht gespeichert werden");
            }
        }, 760);
    }

    FrameLayout favoriteButton(boolean local, String id) {
        FrameLayout target=iconButton(this, "star", MUTED, 26, "Als Favorit markieren", ()->{});
        updateFavoriteButton(target, local, id);
        target.setOnClickListener(v->{
            try {
                boolean enabled=!(local?config.binding(id):entityModel(id)).optBoolean("favorite");
                PresentationPatch patch=PresentationPatch.favorite(local, id, enabled);
                JSONObject expected=config.favorite(local, id, enabled);
                modelRevision++;
                persistPresentation(patch, expected);
                updateFavoriteButton(target, local, id);
            } catch (Exception error) {
                message("Favorit konnte nicht gespeichert werden");
            }
        });
        return target;
    }

    private void updateFavoriteButton(FrameLayout target, boolean local, String id) {
        boolean favorite=(local?config.binding(id):entityModel(id)).optBoolean("favorite");
        target.removeAllViews();
        target.addView(Icons.view(this, favorite?"star-filled":"star", favorite?AMBER:MUTED, 26, false),
                new FrameLayout.LayoutParams(dp(this, 26), dp(this, 26), Gravity.CENTER));
        target.setSelected(favorite);
        target.setContentDescription(target.getTag() instanceof String?(String) target.getTag():favorite?"Aus Favoriten entfernen"
                :"Als Favorit markieren");
        target.setTooltipText(favorite?"Aus Favoriten entfernen":"Als Favorit markieren");
        target.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCheckable(true);
                info.setChecked(host.isSelected());
            }
        });
    }

    JSONObject data(String key, Object value) {
        JSONObject o=new JSONObject();
        try {
            o.put(key, value);
        } catch (Exception ignored) {
            Logs.ignored("DeviceCardScreens.data", ignored);
        }
        return o;
    }

    boolean haCan(String entity, String service, JSONObject data) {
        if (!layoutEditScope.isEmpty()) return false;
        JSONObject selected=entityModel(entity);
        if (selected.length()==0||selected.optBoolean("disabled")||selected.optBoolean("removed")) return false;
        if (service.startsWith("navimower.")&&entityModel(entity).optString("device_id").isEmpty()) return false;
        return ha.ready&&ha.canControl(entity)&&EntitySync.source(entityModel(entity)).equals("ha")
                &&HaCommands.supported(entity, ha.states.get(entity), ha.services, service, data);
    }

    void haSend(String entity, String action, JSONObject data) {
        android.util.Log.i("DahoamCommand", "tap_to_command_ms="+(SystemClock.uptimeMillis()-lastTouchUp));
        if (!layoutEditScope.isEmpty()) return;
        if (!EntitySync.source(entityModel(entity)).equals("ha")) {
            message("Dieses Gerät verwendet keine HA-Steuerung");
            return;
        }
        ha.command(entity, action, data, knx.interactionTest);
    }

    private void haButton(LinearLayout row, String entity, String label, String service) {
        JSONObject data=new JSONObject();
        if (!haCan(entity, service, data)) return;
        TextView b=button(this, label, ()->haSend(entity, service, data));
        b.setEnabled(!ha.busy(entity)||service.equals("stop_cover"));
        b.setAlpha(b.isEnabled()?1:.4f);
        row.addView(b);
    }

    private DeviceControls.Host deviceControls(String entity) {
        return new DeviceControls.Host() {
            public boolean can(String service, JSONObject payload) {
                return haCan(entity, service, payload);
            }
            public void send(String service, JSONObject payload) {
                haSend(entity, service, payload);
            }
            public boolean busy() {
                return ha.busy(entity);
            }
            public void modal(boolean active) {
                modal=active;
                if (!active) changed();
            }
        };
    }

    void addHaControls(LinearLayout c, String entity, JSONObject state) {
        if (state==null) return;
        JSONObject a=HaCommands.attrs(state);
        String domain=EntitySync.domain(entity);
        if (domain.equals("climate")) {
            if (!ha.ready) c.addView(text(this, "Nicht verbunden", 15, MUTED));
            DeviceControls.climate(this, c, state, ClimateModel.unit(a, ha.temperatureUnit), deviceControls(entity));
            return;
        }
        if (domain.equals("fan")) {
            DeviceControls.fan(this, c, state, deviceControls(entity));
            return;
        }
        LinearLayout actions=row(this);
        switch (domain) {
            case "light":
                lightControls(c, entity, state);
                break;
            case "switch":
            case "input_boolean":
                String raw=state.optString("state");
                c.addView(LightPanel.power(this, raw.equals("on")?Boolean.TRUE:raw.equals("off")?Boolean.FALSE:null,
                        haCan(entity, "turn_on", new JSONObject())&&!ha.busy(entity), ()->haSend(entity, "turn_on", new JSONObject()),
                        ()->haSend(entity, "turn_off", new JSONObject()), false));
                break;
            case "cover":
                haButton(actions, entity, "Öffnen", "open_cover");
                haButton(actions, entity, "Stopp", "stop_cover");
                haButton(actions, entity, "Schließen", "close_cover");
                break;
            case "media_player":
            c.addView(new MediaControls(this, state, ha.busy(entity), entityModel(entity).optString("platform").equals("sonos")
                    &&haCan(entity, "browse_favorites", new JSONObject()), new MediaControls.Host() {
                public boolean can(String action, JSONObject payload) {
                    return haCan(entity, action, payload);
                }
                public void send(String action, JSONObject payload) {
                    haSend(entity, action, payload);
                }
                public void favorites() {
                    chooseSonosFavorite(entity);
                }
                public void interacting(boolean active) {
                    modal=active;
                }
                public void refresh() {
                    changed();
                }
                public void artwork(ImageView target) {
                    nativeCards.artworkInto(target, entity);
                }
                public void options(LinearLayout target, String label, String service, String key, JSONArray choices, String current) {
                    haOptions(target, entity, label, service, key, choices, current);
                }
                }));
                break;
            case "vacuum":
                haButton(actions, entity, "Reinigen", "start");
                haButton(actions, entity, "Pause", "pause");
                haButton(actions, entity, "Stopp", "stop");
                haButton(actions, entity, "Station", "return_to_base");
                haButton(actions, entity, "Finden", "locate");
                break;
            case "lawn_mower":
                haButton(actions, entity, "Mähen", "start_mowing");
                haButton(actions, entity, "Pause", "pause");
                haButton(actions, entity, "Stopp", "stop");
                haButton(actions, entity, "Station", "dock");
                break;
            case "fan":
                haButton(actions, entity, "Ein", "turn_on");
                haButton(actions, entity, "Aus", "turn_off");
                break;
            case "scene":
            case "button":
            case "input_button":
                String service=domain.equals("scene")?"turn_on":"press";
                if (haCan(entity, service, new JSONObject())) {
                    TextView run=primary(this, "▶  "+(domain.equals("scene")?"Szene ausführen":"Ausführen"), ()->activateHaAction(entity, service));
                    run.setMinHeight(dp(this, 72));
                    run.setEnabled(!ha.busy(entity));
                    run.setAlpha(run.isEnabled()?1:.5f);
                    c.addView(run, new LinearLayout.LayoutParams(-1, -2));
                }
                break;
        }
        if (actions.getChildCount()>3) {
            while (actions.getChildCount()>0) {
                LinearLayout chunk=row(this);
                for (int i=0;i<3&&actions.getChildCount()>0;i++) {
                    View child=actions.getChildAt(0);
                    actions.removeViewAt(0);
                    chunk.addView(child);
                }
                c.addView(chunk);
            }
        } else if (actions.getChildCount()>0) c.addView(actions);

        if (domain.equals("cover")) {
            haSlider(c, entity, "Öffnung", "set_cover_position", "position", a.optDouble("current_position", Double.NaN), 0, 100, 1, " %");
            haSlider(c, entity, "Lamellen", "set_cover_tilt_position", "tilt_position", a.optDouble("current_tilt_position", Double.NaN),
                    0, 100, 1, " %");
        }
        if (domain.equals("select")||domain.equals("input_select")) haOptions(c, entity, "Auswahl", "select_option", "option",
                a.optJSONArray("options"), state.optString("state"));
        if (domain.equals("number")||domain.equals("input_number")) haSlider(c, entity, "Wert", "set_value", "value",
                parseNumber(state.optString("state")), a.optDouble("min", 0), a.optDouble("max", 100), a.optDouble("step", 1),
                a.optString("unit_of_measurement"));

        if (domain.equals("vacuum")) haOptions(c, entity, "Saugstärke", "set_fan_speed", "fan_speed", a.optJSONArray("fan_speed_list"),
                a.optString("fan_speed"));
    }

    private void chooseSonosFavorite(String entity) {
        modal=true;
        String scope=rotaryScreen();
        AlertDialog loading=new AlertDialog.Builder(this).setTitle("Sonos-Favoriten").setMessage("Favoriten werden geladen …")
                .setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
            modal=false;
            changed();
        }).create();
        loading.show();
        ha.favorites(entity, (result, error)->{
            if (!loading.isShowing()) return;
            if (!rotaryResumed||!scope.equals(rotaryScreen())) {
                loading.dismiss();
                return;
            }
            if (!error.isEmpty()||!(result instanceof JSONArray)||((JSONArray) result).length()==0) {
                loading.setMessage(error.isEmpty()?"Keine Favoriten in Alben, Playlists oder Radio":error);
                return;
            }
            JSONArray entries=(JSONArray) result;
            loading.setOnDismissListener(null);
            loading.dismiss();
            modal=true;
            SonosFavoritePicker.show(this, ha, entries, item->{
                JSONObject payload=data("media_content_type", "favorite_item_id");
                try {
                    payload.put("media_content_id", item.optString("id"));
                } catch (Exception ignored) {
                    Logs.ignored("DeviceCardScreens.chooseSonosFavorite", ignored);
                }
                haSend(entity, "play_media", payload);
            }, ()->{
                modal=false;
                changed();
            });
        });
    }

    private void lightControls(LinearLayout c, String entity, JSONObject state) {
        JSONObject a=HaCommands.attrs(state);
        String raw=state.optString("state");
        Boolean on=raw.equals("on")?Boolean.TRUE:raw.equals("off")?Boolean.FALSE:null;
        c.addView(LightPanel.power(this, on, haCan(entity, "turn_on", new JSONObject())&&!ha.busy(entity),
                ()->haSend(entity, "turn_on", new JSONObject()), ()->haSend(entity, "turn_off", new JSONObject())));
        if (HaCommands.dimmable(a)) {
            double brightness=raw.equals("off")?0:a.optDouble("brightness", Double.NaN)*100/255;
            lightStrip(c, entity, "brightness_pct", brightness, 0, 100, false);
            c.addView(LightPanel.presets(this, brightness, haCan(entity, "turn_on", data("brightness_pct", 50))&&!ha.busy(entity),
                    p->haSend(entity, "turn_on", data("brightness_pct", p))));
        }
        if (HaCommands.has(a, "supported_color_modes", "color_temp")) lightStrip(c, entity, "color_temp_kelvin",
                a.optDouble("color_temp_kelvin", Double.NaN), a.optDouble("min_color_temp_kelvin", 2000),
                a.optDouble("max_color_temp_kelvin", 6500), true);
        if (haCan(entity, "turn_on", data("rgb_color", new JSONArray().put(255).put(100).put(0)))) {
            gap(c, 8);
            TextView color=button(this, "◉  Lichtfarbe wählen", ()->colorDialog(entity));
            color.setEnabled(!ha.busy(entity));
            c.addView(color);
        }
    }

    private void lightStrip(LinearLayout c, String entity, String key, double value, double min, double max, boolean temperature) {
        if (!Double.isFinite(min)||!Double.isFinite(max)||max<=min||max-min>10000||!haCan(entity, "turn_on", data(key, min))) return;
        boolean known=Double.isFinite(value)&&value>=min&&value<=max;
        gap(c, 12);
        LinearLayout labels=row(this);
        labels.addView(text(this, temperature?"Weißton":"Helligkeit", 13, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        TextView status=text(this, temperature?(known?Math.round(value)+" K":"Wählen"):"Ziehen zum Dimmen", 12, MUTED);
        labels.addView(status);
        c.addView(labels);
        LightStrip strip=new LightStrip(this, temperature);
        strip.setMax((int) Math.round(max-min));
        strip.setProgress(known?(int) Math.round(value-min):0);
        strip.value(known?Math.round(value)+(temperature?" K":" %"):"Wählen");
        strip.setEnabled(!ha.busy(entity));
        strip.setAlpha(strip.isEnabled()?1:.4f);
        c.addView(strip, new LinearLayout.LayoutParams(-1, dp(this, temperature?68:88)));
        if (temperature) {
            LinearLayout ends=row(this);
            ends.addView(text(this, "Warm", 12, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
            ends.addView(text(this, "Kühl", 12, MUTED));
            c.addView(ends);
        }
        strip.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar s) {
                modal=true;
            }
            public void onProgressChanged(SeekBar s, int n, boolean user) {
                if (user) {
                    String preview=Math.round(min+n)+(temperature?" K":" %");
                    strip.value(preview);
                    status.setText(temperature?preview:"Beim Loslassen übernehmen");
                    if (!modal) {
                        haSend(entity, "turn_on", data(key, Math.round(min+n)));
                        changed();
                    }
                }
            }
            public void onStopTrackingTouch(SeekBar s) {
                modal=false;
                if (!strip.cancelled()) haSend(entity, "turn_on", data(key, Math.round(min+s.getProgress())));
                changed();
            }
        });
    }

    private double parseNumber(String value) {
        try {
            return Double.parseDouble(value);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private void haSlider(LinearLayout c, String entity, String label, String service, String key, double value, double min, double max,
            double step, String unit) {
        if (!Double.isFinite(min)||!Double.isFinite(max)||!Double.isFinite(step)||step<=0||max<=min||Double.isFinite(value)
                &&(value<min||value>max)) return;
        double initial=Double.isFinite(value)?min+Math.round((value-min)/step)*step:min;
        initial=Math.min(max, initial);
        if (!haCan(entity, service, data(key, initial))) return;
        gap(c, 12);
        TextView status=text(this, label+" · "+(Double.isFinite(value)?String.format(Locale.GERMANY, "%.1f", value)+unit:"Wert wählen"),
                12, MUTED);
        c.addView(status);
        SeekBar slider=new SeekBar(this);
        slider.setMax((int) Math.min(10000, Math.floor((max-min)/step)));
        slider.setProgress(Double.isFinite(value)?(int) Math.round((value-min)/step):0);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(CYAN));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(CYAN));
        slider.setEnabled(!ha.busy(entity));
        c.addView(slider, new LinearLayout.LayoutParams(-1, dp(this, 64)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar s) {
                modal=true;
            }
            public void onProgressChanged(SeekBar s, int n, boolean user) {
                if (user) status.setText(label+" · "+String.format(Locale.GERMANY, "%.1f", min+n*step)+unit);
            }
            public void onStopTrackingTouch(SeekBar s) {
                modal=false;
                haSend(entity, service, data(key, min+s.getProgress()*step));
                changed();
            }
        });
    }

    private void haOptions(LinearLayout c, String entity, String label, String service, String key, JSONArray options, String current) {
        if (options==null||options.length()==0||!haCan(entity, service, data(key, options.optString(0)))) return;
        gap(c, 10);
        TextView b=button(this, label+" · "+(current.isEmpty()?"Auswählen":StateLabels.display(current)), ()->{
            String[] values=new String[options.length()];
            for (int i=0;i<values.length;i++) values[i]=options.optString(i);
            modal=true;
            new AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(values, Arrays.asList(values).indexOf(current), (d, w)->{
                d.dismiss();
                haSend(entity, service, data(key, values[w]));
            }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
                modal=false;
                changed();
            }).show();
        });
        b.setEnabled(!ha.busy(entity));
        c.addView(b);
    }

    private void colorDialog(String entity) {
        JSONObject attributes=HaCommands.attrs(ha.states.get(entity));
        JSONArray rgb=attributes.optJSONArray("rgb_color");
        int initial=rgb==null?Color.rgb(255, 140, 0):Color.rgb(rgb.optInt(0), rgb.optInt(1), rgb.optInt(2));
        LinearLayout panel=column(this);
        ColorPicker picker=new ColorPicker(this, initial);
        panel.addView(picker, new LinearLayout.LayoutParams(-1, dp(this, 340)));
        TextView hint=text(this, "Farbton und Sättigung wählen · Helligkeit bleibt unverändert", 13, MUTED);
        panel.addView(hint);
        modal=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Lichtfarbe").setView(panel).setPositiveButton("Übernehmen", (d, w)->{
            int color=picker.color();
            haSend(entity, "turn_on",
                    data("rgb_color", new JSONArray().put(Color.red(color)).put(Color.green(color)).put(Color.blue(color))));
        }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->{
            modal=false;
            changed();
        }).create();
        dialog.show();
        dialog.getWindow().setLayout(dp(this, 620), -2);
    }

    private void activateHaAction(String entity, String service) {
        if (EntitySync.domain(entity).equals("scene")&&service.equals("turn_on")) {
            haSend(entity, service, new JSONObject());
            return;
        }
        modal=true;
        new AlertDialog.Builder(this).setTitle("Aktion ausführen?").setMessage(entityModel(entity).optString("name", entity))
                .setPositiveButton("Ausführen", (d, w)->haSend(entity, service, new JSONObject())).setNegativeButton("Abbrechen", null)
                .setOnDismissListener(d->{
            modal=false;
            changed();
        }).show();
    }

    void sourceIndicator(LinearLayout target, String source) {
        if (!page.equals("detail")) return;
        String label=source.equals("knx")?"Quelle: KNX lokal":source.equals("ha")?"Quelle: Home Assistant":"Quelle: Nur Anzeige";
        View icon=Icons.view(this, source.equals("knx")?"source-knx":source.equals("ha")?"source-ha":"source-display", MUTED, 22, false);
        FrameLayout touch=new FrameLayout(this);
        touch.addView(icon, new FrameLayout.LayoutParams(dp(this, 22), dp(this, 22), Gravity.CENTER));
        touch.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)));
        touch.setContentDescription(label);
        touch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        touch.setTooltipText(label);
        touch.setOnClickListener(v->message(label));
        target.addView(touch);
    }
}
