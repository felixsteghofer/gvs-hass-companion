package org.example.dahoam;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/**
 * Vacuum card for the panel, built from the dahoam vacuum/Dreame card config. Left: map and room
 * selection ("where"). Right: status, one primary action, suction, station and maintenance ("how").
 * Global Dreame settings (cleaning mode, water level), carpet mode, spot cleaning, the live camera and raw entity rows
 * are left to HA/the robot's app: they are rarely changed at the wall and conflict with per-room settings.
 */
final class RobotCard {
    interface Host {
        /** State the panel profile knows, or null. */
        JSONObject state(String entity);
        boolean can(String entity, String action, JSONObject data);
        void send(String entity, String action, JSONObject data);
        boolean busy(String entity);
        void map(MapImage image, TextView status, String camera, boolean force);
    }

    static final String SEGMENT="dreame_vacuum.vacuum_clean_segment";
    /** Room selection survives the re-render that every robot state update causes. */
    private static final Map<String, Set<Integer>> SELECTED=new HashMap<>();
    private static final Map<String, Integer> REPEATS=new HashMap<>();

    private final Context c;
    private final Host host;
    private final JSONObject spec, a;
    private final String entity, raw;
    private final boolean online, busy, expanded;
    private final LinearLayout body;

    private RobotCard(Context context, JSONObject spec, String entity, Host host, LinearLayout body, boolean expanded) {
        c=context;
        this.body=body;
        this.expanded=expanded;
        this.host=host;
        this.spec=spec;
        this.entity=entity;
        JSONObject state=host.state(entity);
        a=HaCommands.attrs(state);
        raw=state==null?"unavailable":state.optString("state");
        online=state!=null&&!raw.equals("unavailable")&&!raw.equals("unknown");
        busy=host.busy(entity);
    }

    static void build(Context context, LinearLayout target, JSONObject spec, String entity, boolean expanded, Host host) {
        LinearLayout body=column(context);
        target.addView(body, new LinearLayout.LayoutParams(-1, -2));
        new RobotCard(context, spec, entity, host, body, expanded).render();
    }

    private void render() {
        LinearLayout target=body, where=target, how=target;
        if (expanded) {
            LinearLayout body=row(c);
            body.setGravity(Gravity.TOP);
            target.addView(body);
            where=column(c);
            how=column(c);
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0, -2, 1.25f);
            left.rightMargin=dp(c, 28);
            body.addView(where, left);
            body.addView(how, new LinearLayout.LayoutParams(0, -2, 1));
        }
        status(how);
        controls(how);
        rooms(expanded?where:how, expanded);
        if (!expanded) gap(how, 14);
        map(where, expanded);
        suction(how);
        station(how);
        maintenance(how);
    }

    // --- status --------------------------------------------------------------------------------

    private void status(LinearLayout target) {
        LinearLayout top=row(c);
        String label=online?StateLabels.display(raw):"Nicht verfügbar";
        String activity=activity();
        TextView state=text(c, label+(activity.isEmpty()?"":" · "+activity), 25, online?CYAN:MUTED);
        state.setMaxLines(2);
        top.addView(state, new LinearLayout.LayoutParams(0, -2, 1));
        double battery=battery();
        if (Double.isFinite(battery)) {
            LinearLayout b=row(c);
            int tint=battery<=20?AMBER:MUTED;
            b.addView(Icons.view(c, "battery", tint, 22, false));
            TextView pct=text(c, Math.round(battery)+" %"+(a.optBoolean("charging")?" · lädt":""), 16, tint==MUTED?TEXT:tint);
            b.addView(pct);
            b.setContentDescription("Akku "+Math.round(battery)+" Prozent"+(a.optBoolean("charging")?", lädt":""));
            top.addView(b);
        }
        target.addView(top);
        String error=error();
        if (!error.isEmpty()) notice(target, error, true);
        if (a.optBoolean("low_water")||"Low water".equals(a.optString("clean_water_tank_status"))) notice(target, "Frischwassertank auffüllen", false);
        double area=metric("area_entity", "cleaned_area", "area"), time=metric("time_entity", "cleaning_time", "time");
        double progress=a.optDouble("cleaning_progress", Double.NaN);
        boolean running=raw.equals("cleaning")||raw.equals("paused");
        List<String> parts=new ArrayList<>();
        if (running&&Double.isFinite(progress)&&progress>0) parts.add(Math.round(progress)+" %");
        if (Double.isFinite(area)) parts.add(SensorPresentation.decimal(area, area<10?1:0)+" m²");
        if (Double.isFinite(time)) parts.add(Math.round(time)+" min");
        if (!parts.isEmpty()) {
            gap(target, 4);
            target.addView(text(c, (running?"Aktuell":"Zuletzt")+" · "+String.join(" · ", parts), 15, MUTED));
        }
        if (running&&Double.isFinite(progress)) {
            gap(target, 8);
            target.addView(new Bar(c, progress/100, CYAN), new LinearLayout.LayoutParams(-1, dp(c, 6)));
        }
        gap(target, 16);
    }

    private String activity() {
        if (a.optBoolean("washing")) return "Moppwäsche";
        if (a.optBoolean("drying")) {
            int left=a.optInt("drying_left");
            return "Trocknet"+(left>0?" · noch "+left+" min":"");
        }
        String empty=a.optString("auto_empty_status");
        if (!empty.isEmpty()&&!empty.equals("Idle")) return "Entleert";
        return "";
    }

    private double battery() {
        JSONObject helper=helper("battery_entity");
        if (helper!=null) return number(helper.optString("state"));
        if (a.has("battery")) return a.optDouble("battery", Double.NaN);
        return a.optDouble("battery_level", Double.NaN);
    }

    private String error() {
        JSONObject helper=helper("error_entity");
        if (helper!=null) {
            String value=helper.optString("state");
            if (!Arrays.asList("No error", "none", "ok", "0", "", "unknown", "unavailable").contains(value)) {
                String message=HaCommands.attrs(helper).optString("message");
                return message.isEmpty()?value:message;
            }
        }
        String value=a.optString("error");
        if (a.optBoolean("has_error")||raw.equals("error")) return value.isEmpty()||value.equals("No error")?"Gerätefehler":value;
        return "";
    }

    private double metric(String key, String attribute, String kind) {
        JSONObject helper=helper(key);
        double value;
        String unit="";
        if (helper!=null) {
            value=number(helper.optString("state"));
            unit=HaCommands.attrs(helper).optString("unit_of_measurement");
        } else value=a.optDouble(attribute, Double.NaN);
        if (!Double.isFinite(value)) return Double.NaN;
        if (kind.equals("area")&&unit.equals("cm²")) value/=10000;
        if (kind.equals("area")&&unit.equals("mm²")) value/=1000000;
        if (kind.equals("time")&&(unit.equals("s")||unit.equals("seconds"))) value/=60;
        if (kind.equals("time")&&(unit.equals("h")||unit.equals("hours"))) value*=60;
        return value;
    }

    private void notice(LinearLayout target, String message, boolean error) {
        gap(target, 8);
        TextView n=text(c, message, 15, error?0xffc62828:TEXT);
        n.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        n.setBackground(bg(((error?0xffc62828:AMBER)&0x00ffffff)|0x22000000, dp(c, 10)));
        target.addView(n, new LinearLayout.LayoutParams(-1, -2));
    }

    // --- primary controls ------------------------------------------------------------------------

    private void controls(LinearLayout target) {
        LinearLayout controls=row(c);
        boolean cleaning=raw.equals("cleaning"), paused=raw.equals("paused"), active=cleaning||paused||raw.equals("returning");
        Set<Integer> selected=selected();
        TextView main;
        if (cleaning&&host.can(entity, "pause", new JSONObject())) main=action("Pause", "pause", new JSONObject());
        else if (paused&&host.can(entity, "start", new JSONObject())) main=action("Fortsetzen", "start", new JSONObject());
        else if (!selected.isEmpty()&&!active) {
            JSONObject command=segmentCommand(selected);
            main=primary(c, selected.size()==1?"1 Raum reinigen":selected.size()+" Räume reinigen", ()->{
                host.send(entity, SEGMENT, command);
                SELECTED.remove(key());
            });
            boolean allowed=online&&!busy&&host.can(entity, SEGMENT, command);
            main.setEnabled(allowed);
            main.setAlpha(allowed?1:.4f);
        } else if (host.can(entity, "start", new JSONObject())) main=action("Alles reinigen", "start", new JSONObject());
        else main=null;
        if (main!=null) {
            main.setMinHeight(dp(c, 64));
            main.setTextSize(readableSize(17));
            controls.addView(main, new LinearLayout.LayoutParams(0, dp(c, 64), 1));
        }
        icon(controls, "home", "Zur Station", "return_to_base", raw.equals("docked")||raw.equals("returning"));
        if (active) icon(controls, "stop", "Stoppen", "stop", false);
        icon(controls, "locate", "Roboter finden", "locate", false);
        if (controls.getChildCount()>0) target.addView(controls);
    }

    private TextView action(String label, String service, JSONObject data) {
        TextView b=primary(c, label, ()->host.send(entity, service, data));
        boolean allowed=online&&!busy;
        b.setEnabled(allowed);
        b.setAlpha(allowed?1:.4f);
        return b;
    }

    private void icon(LinearLayout row, String kind, String label, String service, boolean current) {
        if (!host.can(entity, service, new JSONObject())) return;
        FrameLayout b=new FrameLayout(c);
        b.addView(Icons.view(c, kind, current?MUTED:CYAN, 26, false), new FrameLayout.LayoutParams(dp(c, 26), dp(c, 26), Gravity.CENTER));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), bg(NAV, dp(c, 14)), null));
        b.setContentDescription(label);
        b.setTooltipText(label);
        boolean allowed=online&&!busy&&!current;
        b.setEnabled(allowed);
        b.setAlpha(allowed?1:.45f);
        b.setOnClickListener(v->host.send(entity, service, new JSONObject()));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(c, 64), dp(c, 64));
        p.leftMargin=dp(c, row.getChildCount()==0?0:10);
        row.addView(b, p);
    }

    // --- rooms -----------------------------------------------------------------------------------

    private String mapName() {
        return a.optString("selected_map");
    }

    private String key() {
        return entity+"|"+a.optString("selected_map_id")+"|"+mapName();
    }

    private List<JSONObject> roomList() {
        List<JSONObject> out=new ArrayList<>();
        JSONObject maps=a.optJSONObject("rooms");
        JSONArray rooms=maps==null?null:maps.optJSONArray(mapName());
        for (int i=0;rooms!=null&&i<rooms.length()&&out.size()<64;i++) {
            JSONObject room=rooms.optJSONObject(i);
            if (room!=null&&room.optInt("id")>0) out.add(room);
        }
        // Show rooms in the robot's cleaning order; rooms missing from it keep their place at the end.
        List<Integer> order=sequence();
        out.sort(Comparator.comparingInt(room->{
            int at=order.indexOf(room.optInt("id"));
            return at<0?1000+room.optInt("id"):at;
        }));
        return out;
    }

    private List<Integer> sequence() {
        List<Integer> order=new ArrayList<>();
        JSONArray raw=a.optJSONArray("cleaning_sequence");
        for (int i=0;raw!=null&&i<raw.length();i++) order.add(raw.optInt(i));
        return order;
    }

    private Set<Integer> selected() {
        Set<Integer> set=SELECTED.get(key());
        if (set==null) return Collections.emptySet();
        Set<Integer> valid=new HashSet<>();
        for (JSONObject room:roomList()) valid.add(room.optInt("id"));
        set.retainAll(valid);
        return set;
    }

    private int repeats() {
        Integer value=REPEATS.get(entity);
        return a.optBoolean("customized_cleaning")||value==null?1:value;
    }

    private JSONObject segmentCommand(Set<Integer> ids) {
        JSONArray segments=new JSONArray();
        // Keep the robot's own room order rather than the tap order.
        for (JSONObject room:roomList()) if (ids.contains(room.optInt("id"))) segments.put(room.optInt("id"));
        JSONObject command=new JSONObject();
        try {
            command.put("segments", segments).put("repeats", repeats()).put("expected_map", mapName());
        } catch (JSONException ignored) {
            Logs.ignored("RobotCard.segmentCommand", ignored);
        }
        return command;
    }

    private void rooms(LinearLayout target, boolean expanded) {
        if (!spec.optString("type").equals("custom:dahoam-dreame-card")) return;
        List<JSONObject> rooms=roomList();
        if (rooms.isEmpty()) return;
        JSONObject probe=segmentCommand(Collections.singleton(rooms.get(0).optInt("id")));
        if (!host.can(entity, SEGMENT, probe)&&online) return;
        boolean locked=!online||busy||Arrays.asList("cleaning", "paused", "returning").contains(raw);
        if (!expanded) gap(target, 18);
        if (EDITING.contains(key())&&!locked) {
            editor(target, rooms);
            return;
        }
        EDITING.remove(key());
        LinearLayout head=row(c);
        Set<Integer> selected=selected();
        head.addView(text(c, selected.isEmpty()?"Räume":selected.size()+" von "+rooms.size()+" Räumen", 14, MUTED),
                new LinearLayout.LayoutParams(0, -2, 1));
        if (!selected.isEmpty()) head.addView(small("Leeren", ()->{
            SELECTED.remove(key());
            refresh(target);
        }));
        else if (!locked) head.addView(small("Alle", ()->{
            Set<Integer> all=new HashSet<>();
            for (JSONObject room:rooms) all.add(room.optInt("id"));
            SELECTED.put(key(), all);
            refresh(target);
        }));
        if (!locked&&(canOrder(rooms)||roomSettings()!=null)) {
            TextView edit=small("Bearbeiten", ()->{
                EDITING.add(key());
                DRAFT.remove(key());
                refresh(target);
            });
            edit.setContentDescription("Reihenfolge und Raumeinstellungen bearbeiten");
            LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-2, -2);
            ep.leftMargin=dp(c, 8);
            head.addView(edit, ep);
        }
        target.addView(head);
        gap(target, 6);
        Flow grid=new Flow(c, dp(c, 8));
        for (JSONObject room:rooms) {
            int id=room.optInt("id");
            boolean on=selected.contains(id);
            String name=room.optString("name", "Raum "+id);
            LinearLayout chip=row(c);
            chip.setPadding(dp(c, 12), 0, dp(c, 16), 0);
            chip.setMinimumHeight(dp(c, 52));
            chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), on?bg(CYAN, dp(c, 12)):outline(PANEL, dp(c, 12)), null));
            chip.addView(Icons.view(c, Icons.room(room.optString("icon").replace("mdi:", "").replace("-outline", ""), name),
                    on?0xffffffff:MUTED, 20, false));
            TextView label=text(c, name, 15, on?0xffffffff:TEXT);
            label.setMaxLines(1);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin=dp(c, 4);
            chip.addView(label, lp);
            chip.setContentDescription(name+(on?", ausgewählt":""));
            chip.setEnabled(!locked);
            chip.setAlpha(locked?.5f:1);
            chip.setOnClickListener(v->{
                Set<Integer> set=SELECTED.computeIfAbsent(key(), k->new HashSet<>());
                if (!set.remove(id)) set.add(id);
                refresh(target);
            });
            grid.addView(chip);
        }
        target.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        if (a.optBoolean("customized_cleaning")) {
            gap(target, 6);
            target.addView(text(c, "Pro Raum gespeicherte Einstellungen werden verwendet.", 13, MUTED));
        } else {
            gap(target, 10);
            LinearLayout passes=row(c);
            passes.addView(text(c, "Durchgänge", 14, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
            for (int n=1;n<=3;n++) {
                int count=n;
                passes.addView(choice(n+"×", repeats()==n, !locked, ()->{
                    REPEATS.put(entity, count);
                    refresh(target);
                }));
            }
            target.addView(passes);
        }
    }

    // --- room order and per-room settings ----------------------------------------------------------

    static final String ORDER="dreame_vacuum.vacuum_set_cleaning_sequence", CUSTOM="dreame_vacuum.vacuum_set_custom_cleaning";
    private static final Set<String> EDITING=new HashSet<>();
    private static final Map<String, List<Integer>> DRAFT=new HashMap<>();
    private static final String[] MODES={"Saugen", "Wischen", "Saugen & Wischen"}, SUCTION={"Leise", "Normal", "Stark", "Turbo"};

    private JSONObject orderCommand(List<Integer> order) {
        JSONObject command=new JSONObject();
        try {
            command.put("cleaning_sequence", new JSONArray(order)).put("expected_map", mapName());
        } catch (JSONException ignored) {
            Logs.ignored("RobotCard.orderCommand", ignored);
        }
        return command;
    }

    private boolean canOrder(List<JSONObject> rooms) {
        List<Integer> ids=new ArrayList<>();
        for (JSONObject room:rooms) ids.add(room.optInt("id"));
        return host.can(entity, ORDER, orderCommand(ids));
    }

    /** Per-room settings from the map camera (Dreame keeps them there), or null when the panel cannot see it. */
    private JSONObject roomSettings() {
        String map=spec.optString("map_entity");
        JSONObject state=map.isEmpty()?null:host.state(map);
        JSONObject rooms=state==null?null:HaCommands.attrs(state).optJSONObject("rooms");
        return rooms==null||rooms.length()==0?null:rooms;
    }

    private String summary(JSONObject room) {
        if (room==null) return "";
        List<String> parts=new ArrayList<>();
        int mode=room.optInt("cleaning_mode", -1), suction=room.optInt("suction_level", -1), times=room.optInt("cleaning_times", 0);
        if (mode>=0&&mode<MODES.length) parts.add(MODES[mode]);
        if (suction>=0&&suction<SUCTION.length&&mode!=1) parts.add(SUCTION[suction]);
        if (times>0) parts.add(times+"×");
        if (mode>=1&&room.has("wetness_level")) parts.add("Feuchte "+room.optInt("wetness_level"));
        return String.join(" · ", parts);
    }

    private void editor(LinearLayout target, List<JSONObject> rooms) {
        Map<Integer, JSONObject> byId=new HashMap<>();
        for (JSONObject room:rooms) byId.put(room.optInt("id"), room);
        List<Integer> current=new ArrayList<>();
        for (JSONObject room:rooms) current.add(room.optInt("id"));
        List<Integer> order=DRAFT.containsKey(key())?DRAFT.get(key()):current;
        boolean sortable=canOrder(rooms), changed=!order.equals(current);
        JSONObject settings=roomSettings();
        LinearLayout head=row(c);
        head.addView(text(c, settings==null?"Ziehen zum Sortieren":sortable?"Ziehen sortiert · Antippen öffnet Einstellungen":"Raum antippen für Einstellungen", 14, MUTED),
                new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(small("Fertig", ()->{
            EDITING.remove(key());
            DRAFT.remove(key());
            refresh(target);
        }));
        target.addView(head);
        gap(target, 6);
        LinearLayout list=column(c);
        target.addView(list);
        for (int i=0;i<order.size();i++) {
            int id=order.get(i), index=i;
            JSONObject room=byId.get(id);
            if (room==null) continue;
            String name=room.optString("name", "Raum "+id);
            JSONObject roomSetting=settings==null?null:settings.optJSONObject(String.valueOf(id));
            LinearLayout line=row(c);
            line.setMinimumHeight(dp(c, 60));
            line.setPadding(dp(c, 12), dp(c, 4), dp(c, 4), dp(c, 4));
            line.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), outline(PANEL, dp(c, 12)), null));
            TextView number=text(c, String.valueOf(i+1), 16, CYAN);
            number.setMinWidth(dp(c, 26));
            line.addView(number);
            LinearLayout labels=column(c);
            TextView label=text(c, name, 16, TEXT);
            label.setMaxLines(1);
            labels.addView(label);
            String detail=summary(roomSetting);
            if (!detail.isEmpty()) labels.addView(text(c, detail, 13, MUTED));
            line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            if (roomSetting!=null) {
                line.setContentDescription(name+", "+detail+". Einstellungen öffnen");
                line.setOnClickListener(v->roomDialog(target, id, name, roomSetting));
            }
            if (sortable) {
                FrameLayout grip=new FrameLayout(c);
                grip.addView(Icons.view(c, "grip", MUTED, 24, false), new FrameLayout.LayoutParams(dp(c, 24), dp(c, 24), Gravity.CENTER));
                grip.setContentDescription(name+" verschieben");
                grip.setOnTouchListener(new Drag(target, list, line, order, index));
                line.addView(grip, new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56)));
                line.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(v, info);
                        if (index>0) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R_UP, name+" früher reinigen"));
                        if (index<order.size()-1) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R_DOWN, name+" später reinigen"));
                    }
                    @Override public boolean performAccessibilityAction(View v, int action, android.os.Bundle args) {
                        if (action!=R_UP&&action!=R_DOWN) return super.performAccessibilityAction(v, action, args);
                        move(target, order, index, index+(action==R_UP?-1:1));
                        return true;
                    }
                });
            }
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin=dp(c, 6);
            list.addView(line, lp);
        }
        if (settings==null) {
            gap(target, 2);
            target.addView(text(c, "Raumeinstellungen brauchen die Kartenentität ("+spec.optString("map_entity")+") im Panel-Profil.", 13, MUTED));
        }
        if (sortable) {
            gap(target, 8);
            JSONObject command=orderCommand(order);
            TextView save=primary(c, "Reihenfolge speichern", ()->{
                host.send(entity, ORDER, command);
                DRAFT.remove(key());
                refresh(target);
            });
            boolean allowed=changed&&!busy&&host.can(entity, ORDER, command);
            save.setEnabled(allowed);
            save.setAlpha(allowed?1:.4f);
            target.addView(save, new LinearLayout.LayoutParams(-1, dp(c, 56)));
        }
    }

    private static final int R_UP=0x7f0a0001, R_DOWN=0x7f0a0002;

    private void move(LinearLayout target, List<Integer> order, int from, int to) {
        if (to<0||to>=order.size()||to==from) return;
        List<Integer> next=new ArrayList<>(order);
        next.add(to, next.remove(from));
        DRAFT.put(key(), next);
        refresh(target);
    }

    /** Drags a room row by its handle; the other rows slide aside and the drop commits the draft order. */
    private final class Drag implements View.OnTouchListener {
        final LinearLayout target, list;
        final View row;
        final List<Integer> order;
        final int from;
        float start;
        int to;

        Drag(LinearLayout target, LinearLayout list, View row, List<Integer> order, int from) {
            this.target=target;
            this.list=list;
            this.row=row;
            this.order=order;
            this.from=from;
            to=from;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            int step=row.getHeight()+dp(c, 6), count=list.getChildCount();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    start=e.getRawY();
                    to=from;
                    row.setElevation(dp(c, 8));
                    row.animate().scaleX(1.02f).scaleY(1.02f).setDuration(100);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dy=e.getRawY()-start;
                    dy=Math.max(-from*step, Math.min((count-1-from)*step, dy));
                    row.setTranslationY(dy);
                    int next=Math.max(0, Math.min(count-1, from+Math.round(dy/step)));
                    if (next!=to) {
                        to=next;
                        for (int k=0;k<count;k++) {
                            View other=list.getChildAt(k);
                            if (other==row) continue;
                            float shift=from<to&&k>from&&k<=to?-step:to<from&&k>=to&&k<from?step:0;
                            other.animate().translationY(shift).setDuration(120);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    if (to!=from&&e.getActionMasked()==MotionEvent.ACTION_UP) {
                        move(target, order, from, to);
                        return true;
                    }
                    for (int k=0;k<count;k++) list.getChildAt(k).animate().translationY(0).setDuration(120);
                    row.setElevation(0);
                    row.animate().scaleX(1).scaleY(1).setDuration(100);
                    return true;
            }
            return false;
        }
    }

    private void roomDialog(LinearLayout target, int id, String name, JSONObject room) {
        int[] mode={room.optInt("cleaning_mode", -1)}, suction={Math.max(0, Math.min(3, room.optInt("suction_level", 1)))},
                times={Math.max(1, Math.min(3, room.optInt("cleaning_times", 1)))},
                wetness={Math.max(1, Math.min(32, room.optInt("wetness_level", 16)))};
        boolean hasMode=mode[0]>=0&&mode[0]<=2, hasWetness=room.has("wetness_level");
        LinearLayout form=column(c);
        form.setPadding(dp(c, 24), dp(c, 8), dp(c, 24), dp(c, 8));
        Runnable[] redraw=new Runnable[1];
        redraw[0]=()->{
            form.removeAllViews();
            if (hasMode) segmented(form, "Modus", MODES, mode[0], v->{
                mode[0]=v;
                redraw[0].run();
            });
            if (!hasMode||mode[0]!=1) segmented(form, "Saugkraft", SUCTION, suction[0], v->{
                suction[0]=v;
                redraw[0].run();
            });
            segmented(form, "Durchgänge", new String[]{"1×", "2×", "3×"}, times[0]-1, v->{
                times[0]=v+1;
                redraw[0].run();
            });
            if (hasWetness&&(!hasMode||mode[0]>=1)) {
                gap(form, 14);
                LinearLayout top=row(c);
                top.addView(text(c, "Feuchtigkeit", 14, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
                TextView value=text(c, String.valueOf(wetness[0]), 18, TEXT);
                top.addView(value);
                form.addView(top);
                SeekBar slider=new SeekBar(c);
                slider.setMax(31);
                slider.setProgress(wetness[0]-1);
                slider.setContentDescription("Feuchtigkeit 1 bis 32");
                slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                        wetness[0]=progress+1;
                        value.setText(String.valueOf(wetness[0]));
                    }
                    public void onStartTrackingTouch(SeekBar bar) {}
                    public void onStopTrackingTouch(SeekBar bar) {}
                });
                form.addView(slider, new LinearLayout.LayoutParams(-1, dp(c, 56)));
            }
        };
        redraw[0].run();
        ScrollView scroll=new ScrollView(c);
        scroll.addView(form);
        android.app.AlertDialog dialog=settingsDialog(c).setTitle(name).setView(scroll)
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            JSONObject command=new JSONObject();
            try {
                command.put("segment_id", new JSONArray().put(id)).put("suction_level", new JSONArray().put(suction[0]))
                        .put("repeats", new JSONArray().put(times[0])).put("expected_map", mapName());
                if (hasMode) command.put("cleaning_mode", new JSONArray().put(mode[0]));
                if (hasWetness) command.put("wetness_level", new JSONArray().put(wetness[0]));
            } catch (JSONException ignored) {
                Logs.ignored("RobotCard.roomDialog", ignored);
            }
            if (!host.can(entity, CUSTOM, command)) {
                Toast.makeText(c, "Raumeinstellungen sind gerade nicht änderbar", Toast.LENGTH_SHORT).show();
                return;
            }
            host.send(entity, CUSTOM, command);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private interface Pick {
        void picked(int index);
    }

    private void segmented(LinearLayout form, String title, String[] labels, int current, Pick pick) {
        gap(form, 14);
        form.addView(text(c, title, 14, MUTED));
        gap(form, 6);
        LinearLayout row=row(c);
        for (int i=0;i<labels.length;i++) {
            int index=i;
            TextView b=choice(labels[i], i==current, true, ()->pick.picked(index));
            b.setMaxLines(1);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(c, 52), 1);
            p.leftMargin=dp(c, i==0?0:6);
            row.addView(b, p);
        }
        form.addView(row);
    }

    /** Rebuilds the card body so the room chips and the primary button stay in step. */
    private void refresh(View ignored) {
        body.removeAllViews();
        new RobotCard(c, spec, entity, host, body, expanded).render();
    }

    // --- map -------------------------------------------------------------------------------------

    private void map(LinearLayout target, boolean expanded) {
        String camera=spec.optString("map_entity");
        if (camera.isEmpty()||spec.optBoolean("show_map", true)==false) return;
        if (target.getChildCount()>0) gap(target, 18);
        FrameLayout frame=new FrameLayout(c);
        frame.setBackground(bg(dark?0xff1d2228:0xffeef2f5, dp(c, 14)));
        frame.setClipToOutline(true);
        MapImage image=new MapImage(c);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        TextView status=text(c, "Karte wird geladen …", 12, MUTED);
        FrameLayout reload=iconButton(c, "refresh", TEXT, 22, "Karte aktualisieren", ()->host.map(image, status, camera, true));
        reload.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), bg((PANEL&0x00ffffff)|0xdd000000, dp(c, 12)), null));
        FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(dp(c, 52), dp(c, 52), Gravity.TOP|Gravity.END);
        rp.setMargins(0, dp(c, 8), dp(c, 8), 0);
        frame.addView(reload, rp);
        target.addView(frame, new LinearLayout.LayoutParams(-1, dp(c, expanded?300:240)));
        gap(target, 4);
        target.addView(status);
        host.map(image, status, camera, false);
    }

    // --- settings, station, maintenance ----------------------------------------------------------

    private void suction(LinearLayout target) {
        JSONArray speeds=a.optJSONArray("fan_speed_list");
        if (speeds==null||speeds.length()==0||speeds.length()>6) return;
        String current=a.optString("fan_speed");
        LinearLayout row=row(c);
        for (int i=0;i<speeds.length();i++) {
            String speed=speeds.optString(i);
            JSONObject data=new JSONObject();
            try {
                data.put("fan_speed", speed);
            } catch (JSONException ignored) {
                Logs.ignored("RobotCard.suction", ignored);
            }
            if (!host.can(entity, "set_fan_speed", data)) continue;
            TextView b=choice(fanLabel(speed), speed.equals(current), online&&!busy, ()->host.send(entity, "set_fan_speed", data));
            b.setMaxLines(1);
            b.setPadding(dp(c, 4), 0, dp(c, 4), 0);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(c, 52), 1);
            p.leftMargin=dp(c, row.getChildCount()==0?0:6);
            b.setLayoutParams(p);
            row.addView(b);
        }
        if (row.getChildCount()<2) return;
        gap(target, 20);
        target.addView(text(c, "Saugkraft", 14, MUTED));
        gap(target, 6);
        target.addView(row);
    }

    static String fanLabel(String speed) {
        switch (speed.toLowerCase(Locale.ROOT)) {
            case "min": return "Min";
            case "low": case "silent": case "quiet": return "Leise";
            case "medium": return "Mittel";
            case "standard": return "Normal";
            case "high": case "strong": return "Stark";
            case "max": case "turbo": return speed.equalsIgnoreCase("max")?"Max":"Turbo";
            default: return StateLabels.display(speed);
        }
    }

    private void station(LinearLayout target) {
        LinearLayout row=row(c);
        stationButton(row, "wash_entity", "wash", "Mopp waschen");
        stationButton(row, "dry_entity", "sun", "Trocknen");
        stationButton(row, "empty_entity", "trash", "Entleeren");
        if (row.getChildCount()==0) return;
        gap(target, 20);
        target.addView(text(c, "Station", 14, MUTED));
        gap(target, 6);
        target.addView(row);
    }

    private void stationButton(LinearLayout row, String key, String icon, String label) {
        String id=spec.optString(key);
        JSONObject state=id.isEmpty()?null:host.state(id);
        if (state==null||!host.can(id, "press", new JSONObject())) return;
        add(row, iconLabel(icon, label, online&&!host.busy(id), ()->host.send(id, "press", new JSONObject())));
    }

    private void add(LinearLayout row, View b) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(c, 72), 1);
        p.leftMargin=dp(c, row.getChildCount()==0?0:8);
        row.addView(b, p);
    }

    private View iconLabel(String icon, String label, boolean enabled, Runnable action) {
        LinearLayout b=column(c);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x18009fc7), outline(PANEL, dp(c, 12)), null));
        b.addView(Icons.view(c, icon, CYAN, 24, false));
        TextView t=text(c, label, 13, TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        b.addView(t);
        b.setContentDescription(label);
        b.setClickable(true);
        b.setOnClickListener(v->action.run());
        b.setEnabled(enabled);
        b.setAlpha(enabled?1:.4f);
        return b;
    }

    private void maintenance(LinearLayout target) {
        String[][] parts={{"main_brush_entity", "main_brush_left", "Hauptbürste"}, {"side_brush_entity", "side_brush_left", "Seitenbürste"},
                {"filter_entity", "filter_left", "Filter"}, {"sensor_cleaning_entity", "sensor_dirty_left", "Sensoren"}};
        List<View> rows=new ArrayList<>();
        for (String[] part:parts) {
            JSONObject helper=helper(part[0]);
            double value;
            String unit="%";
            if (helper!=null) {
                value=number(helper.optString("state"));
                unit=HaCommands.attrs(helper).optString("unit_of_measurement", "%");
            } else value=a.optDouble(part[1], Double.NaN);
            if (!Double.isFinite(value)) continue;
            boolean percent=unit.equals("%");
            double hours=unit.equals("min")||unit.equals("minutes")?value/60:unit.equals("h")?value:Double.NaN;
            boolean due=percent?value<=10:Double.isFinite(hours)&&hours<=5;
            String shown=percent?Math.round(value)+" %":Double.isFinite(hours)?(hours<=0?"fällig":Math.round(hours)+" h"):SensorPresentation.decimal(value, 0)+" "+unit;
            LinearLayout line=row(c);
            line.addView(text(c, part[2], 14, TEXT), new LinearLayout.LayoutParams(dp(c, 110), -2));
            if (percent) {
                LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(0, dp(c, 6), 1);
                bar.rightMargin=dp(c, 10);
                line.addView(new Bar(c, value/100, due?AMBER:GREEN), bar);
            } else line.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            line.addView(text(c, shown, 14, due?AMBER:MUTED));
            line.setMinimumHeight(dp(c, 30));
            rows.add(line);
        }
        if (rows.isEmpty()) return;
        gap(target, 20);
        target.addView(text(c, "Wartung"+(spec.optString("type").equals("custom:dahoam-dreame-card")?" · verbleibend":" · Restlaufzeit"), 14, MUTED));
        gap(target, 4);
        for (View v:rows) target.addView(v);
    }

    // --- small helpers ---------------------------------------------------------------------------

    private JSONObject helper(String key) {
        String id=spec.optString(key);
        if (id.isEmpty()) return null;
        JSONObject state=host.state(id);
        if (state==null) return null;
        String value=state.optString("state");
        return value.equals("unavailable")||value.equals("unknown")?null:state;
    }

    private static double number(String value) {
        try {
            return Double.parseDouble(value);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private TextView small(String label, Runnable action) {
        TextView b=button(c, label, action);
        b.setMinHeight(dp(c, 44));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        return b;
    }

    private TextView choice(String label, boolean on, boolean enabled, Runnable action) {
        TextView b=button(c, label, ()->{
            if (!on) action.run();
        });
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 10), 0, dp(c, 10), 0);
        if (on) {
            b.setTextColor(CYAN);
            b.setBackground(bg(NAV, dp(c, 12)));
        }
        b.setContentDescription(label+(on?", aktiv":""));
        b.setEnabled(enabled);
        b.setAlpha(enabled||on?1:.4f);
        return b;
    }

    /** Thin rounded progress bar. */
    private static final class Bar extends View {
        private final double value;
        private final int color;
        private final android.graphics.Paint paint=new android.graphics.Paint(1);
        Bar(Context c, double value, int color) {
            super(c);
            this.value=Math.max(0, Math.min(1, value));
            this.color=color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float h=getHeight(), w=getWidth();
            paint.setColor(LINE);
            canvas.drawRoundRect(0, 0, w, h, h/2, h/2, paint);
            paint.setColor(color);
            canvas.drawRoundRect(0, 0, (float) (w*value), h, h/2, h/2, paint);
        }
    }

    /** Wraps children onto as many rows as needed. */
    private static final class Flow extends ViewGroup {
        private final int gap;
        Flow(Context c, int gap) {
            super(c);
            this.gap=gap;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width=MeasureSpec.getSize(widthSpec), x=0, y=0, line=0;
            for (int i=0;i<getChildCount();i++) {
                View child=getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
                if (x>0&&x+child.getMeasuredWidth()>width) {
                    x=0;
                    y+=line+gap;
                    line=0;
                }
                x+=child.getMeasuredWidth()+gap;
                line=Math.max(line, child.getMeasuredHeight());
            }
            setMeasuredDimension(width, y+line);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width=r-l, x=0, y=0, line=0;
            for (int i=0;i<getChildCount();i++) {
                View child=getChildAt(i);
                if (x>0&&x+child.getMeasuredWidth()>width) {
                    x=0;
                    y+=line+gap;
                    line=0;
                }
                child.layout(x, y, x+child.getMeasuredWidth(), y+child.getMeasuredHeight());
                x+=child.getMeasuredWidth()+gap;
                line=Math.max(line, child.getMeasuredHeight());
            }
        }
    }
}
