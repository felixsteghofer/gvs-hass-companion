package org.example.dahoam;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/** Native display cards. Reads are bounded, asynchronous and cached; actions use the normal route guard. */
final class NativeCards {
    interface Host {
        boolean test();
        Config config();
        JSONObject effectiveState(String entity);
        void details(String entity);
        void navigate(String path);
        void controls(LinearLayout target, String entity);
        void source(LinearLayout target, String entity);
        void depend(String entity);
        boolean can(String entity, String action, JSONObject data);
        void send(String entity, String action, JSONObject data);
    }

    private final Activity activity;
    private final Ha ha;
    private final Host host;
    private final CardCache cache=new CardCache();
    private CameraDialog cameraDialog;
    private String sensorHistory="";
    void resetSensorHistory() {
        sensorHistory="";
    }

    void closeMedia() {
        if (cameraDialog!=null) cameraDialog.close();
        cameraDialog=null;
    }

    private LocalDate date=LocalDate.now();
    private int compareYears=1;
    private String comparisonKey="", datePeriod="Tag";
    NativeCards(Activity activity, Ha ha, Host host) {
        this.activity=activity;
        this.ha=ha;
        this.host=host;
    }

    private void bind() {
        cache.bind(ha.server()+":"+ha.connectedAt+":"+ha.ready);
    }

    private JSONObject state(String id) {
        host.depend(id);
        return host.effectiveState(id);
    }

    private String value(String id, String attribute) {
        JSONObject s=state(id);
        if (s==null) return "Nicht verfügbar";
        JSONObject a=HaCommands.attrs(s);
        Object v=attribute.isEmpty()?s.opt("state"):a.opt(attribute);
        return v==null||v==JSONObject.NULL?"—"
                :(attribute.isEmpty()?StateLabels.display(String.valueOf(v)):String.valueOf(v))+(attribute.isEmpty()
                &&!a.optString("unit_of_measurement").isEmpty()?" "+a.optString("unit_of_measurement"):"");
    }

    private String name(String id) {
        JSONObject s=state(id);
        return EntityNames.name(host.config(), id, s, id);
    }

    private void note(LinearLayout c, String s) {
        gap(c, 8);
        c.addView(text(activity, s, 13, MUTED));
    }

    private JSONObject object(Object value) {
        return value instanceof JSONObject?(JSONObject) value:new JSONObject();
    }

    private JSONObject json(String key, Object value) {
        JSONObject o=new JSONObject();
        try {
            o.put(key, value);
        } catch (Exception ignored) {
            Logs.ignored("NativeCards.json", ignored);
        }
        return o;
    }

    private List<String> entities(JSONObject spec) {
        List<String> ids=new ArrayList<>();
        JSONArray list=spec.optJSONArray("entities");
        if (list!=null) for (int i=0;i<list.length()&&ids.size()<32;i++) {
            Object item=list.opt(i);
            String id=item instanceof String?(String) item:object(item).optString("entity");
            if (id.matches("[a-z_]+\\.[a-z0-9_]+")) ids.add(id);
        }
        if (ids.isEmpty()&&!spec.optString("entity").isEmpty()) ids.add(spec.optString("entity"));
        PanelLayout layout=new PanelLayout(host.config().data.optJSONObject("panel_layout"));
        ids.removeIf(id->!layout.shown(PanelLayout.entity(id)));
        return ids;
    }

    private List<String> statisticIds(JSONObject spec) {
        List<String> ids=new ArrayList<>();
        JSONArray list=spec.optJSONArray("entities");
        if (list==null) return entities(spec);
        for (int i=0;i<list.length()&&ids.size()<32;i++) {
            Object item=list.opt(i);
            String id=item instanceof String?(String) item:object(item).optString("entity");
            if (id.length()<=255&&id.matches("[a-zA-Z0-9_:.\\-]+")&&!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    LinearLayout create(JSONObject card, boolean expanded) {
        bind();
        JSONObject spec=card.optJSONObject("card_config");
        if (spec==null) spec=new JSONObject();
        String type=card.optString("native_type"), entity=card.optString("entity_id");
        if (type.equals("custom:energy-year-offset-selector")) comparisonKey=spec.optString("collection_key");
        LinearLayout c=card(activity);
        String title=DashboardImport.cleanName(spec.opt("title"));
        if (title.isEmpty()) title=DashboardImport.cleanName(spec.opt("name"));
        if (title.isEmpty()) title=title(type, entity);
        LinearLayout heading=row(activity);
        String icon=spec.optString("icon");
        String featureIcon=Icons.feature(icon+" "+type);
        int iconTint=Arrays.asList("lamp", "solar", "battery")
                .contains(featureIcon)?AMBER:Arrays.asList("mower", "climate", "shield", "robot").contains(featureIcon)?GREEN:CYAN;
        heading.addView(Icons.view(activity,
                featureIcon.isEmpty()?(type.equals("custom:button-card")?"scene":Icons.room(icon, title)):featureIcon, iconTint, 40, true));
        JSONObject titleModel=host.config().haEntities().optJSONObject(entity);
        if (titleModel!=null&&titleModel.optBoolean("name_override")&&!titleModel.optString("name").trim().isEmpty()) title=name(entity);
        TextView titleView=text(activity, title, 21, TEXT);
        titleView.setTag(DETAIL_TITLE);
        heading.setTag(DETAIL_HEADER);
        LinearLayout.LayoutParams titleParams=new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin=dp(activity, 12);
        heading.addView(titleView, titleParams);
        if (expanded&&!entity.isEmpty()) host.source(heading, entity);
        c.addView(heading);
        gap(c, 12);
        if (!comparisonKey.isEmpty()&&spec.optString("collection_key").equals(comparisonKey)&&compareYears==0
                &&!type.equals("custom:energy-year-offset-selector")) {
            note(c, "Jahresvergleich ausgeschaltet");
            return c;
        }
        if (type.equals("history-graph")||type.equals("statistics-graph")) {
            chart(c, spec, type, false);
        }
        else if (type.equals("statistic")) {
            statistic(c, spec);
        }
        else if (type.equals("calendar")||type.equals("custom:calendar-card-pro")) {
            calendar(c, spec);
        }
        else if (type.startsWith("picture-")) {
            picture(c, spec);
        }
        else if (type.contains("vacuum-card")||type.contains("dreame-card")) {
            robot(c, spec, entity, expanded);
        }
        else if (type.equals("entities")) {
            entityRows(c, spec);
        }
        else if (type.equals("custom:auto-entities")) {
            autoEntities(c, spec);
        }
        else if (type.equals("energy-date-selection")||type.equals("custom:energy-year-offset-selector")) {
            dateSelection(c, type);
        }
        else if (type.startsWith("energy-")||type.equals("custom:power-flow-card-plus")) {
            energy(c, spec, type);
        }
        else if (type.equals("native:action")) {
            action(c, spec);
        }
        else if (type.equals("native:note")) {
            note(c, CardPolicy.note(spec));
        }
        else {
            note(c, "Diese importierte Darstellung ist nicht mehr aktiv. Geräte und native Übersichten bleiben verfügbar.");
        }
        return c;
    }

    private String title(String type, String entity) {
        if (!entity.isEmpty()) return name(entity);
        if (type.equals("native:action")) return "Aktion";
        if (type.equals("native:note")) return "Notiz";
        if (type.contains("calendar")) return "Kalender";
        if (type.contains("energy")||type.contains("power-flow")) return "Energie";
        if (type.contains("graph")) return "Verlauf";
        if (type.equals("custom:auto-entities")) return "Eingeschaltete Geräte";
        return "Übersicht";
    }

    /** Loads the player's proxied cover into ``art``; the view stays hidden while there is none. */
    void artworkInto(ImageView art, String entity) {
        bind();
        String path=ha.localPath(HaCommands.attrs(state(entity)).optString("entity_picture"));
        art.setVisibility(View.GONE);
        if (!path.startsWith("/api/media_player_proxy/")) return;
        cache.get(art, "art:"+path, 60000, cb->ha.readImage(path, 320, 320, cb), (result, error)->{
            if (result instanceof Bitmap) {
                art.setImageBitmap((Bitmap) result);
                art.setVisibility(View.VISIBLE);
            }
        });
    }

    void artwork(LinearLayout c, String entity) {
        bind();
        String path=ha.localPath(HaCommands.attrs(state(entity)).optString("entity_picture"));
        if (!path.startsWith("/api/media_player_proxy/")) return;
        ImageView art=new ImageView(activity);
        art.setContentDescription("Albumcover");
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        c.addView(art, new LinearLayout.LayoutParams(-1, dp(activity, 160)));
        cache.get(art, "art:"+path, 60000, cb->ha.readImage(path, 640, 320, cb), (result, error)->{
            if (result instanceof Bitmap) art.setImageBitmap((Bitmap) result);
            else art.setVisibility(View.GONE);
        });
    }

    void weather(LinearLayout c, String entity) {
        bind();
        JSONObject attributes=HaCommands.attrs(state(entity));
        String unit=attributes.optString("temperature_unit", "°C");
        c.addView(text(activity, attributes.optString("temperature", "—")+" "+unit, 32, CYAN));
        note(c, "Luftfeuchte · "+attributes.optString("humidity", "—")+" %   Wind · "+attributes.optString("wind_speed",
                "—")+" "+attributes.optString("wind_speed_unit"));
        TextView status=text(activity, "Vorhersage wird geladen …", 13, MUTED);
        c.addView(status);
        LinearLayout forecasts=column(activity);
        c.addView(forecasts);
        try {
            JSONObject query=new JSONObject().put("type", "call_service").put("domain", "weather").put("service", "get_forecasts")
                    .put("target", json("entity_id", entity)).put("service_data", json("type", "daily")).put("return_response", true);
            cache.get(status, "forecast:"+entity, 900000, cb->ha.readQuery(query, cb), (result, error)->{
                if (!error.isEmpty()) {
                    status.setText("Vorhersage nicht verfügbar");
                    return;
                }
                JSONObject response=object(result).optJSONObject("response"), forecast=response==null?null:response.optJSONObject(entity);
                JSONArray days=forecast==null?null:forecast.optJSONArray("forecast");
                status.setText(days==null?"Keine Vorhersagedaten":"Nächste Tage");
                forecasts.removeAllViews();
                if (days!=null) for (int i=0;i<days.length()&&i<5;i++) {
                    JSONObject day=days.optJSONObject(i);
                    if (day==null) continue;
                    String when=day.optString("datetime");
                    try {
                        when=OffsetDateTime.parse(when).format(DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.GERMAN));
                    } catch (Exception ignored) {
                        Logs.ignored("NativeCards.weather", ignored);
                    }
                    forecasts.addView(text(activity,
                            when+" · "+StateLabels.display(day.optString("condition"))+" · "+day.optString("temperature",
                            "—")+" / "+day.optString("templow", "—")+" "+unit, 16, TEXT));
                    gap(forecasts, 8);
                }
            });
        } catch (Exception e) {
            status.setText("Vorhersage nicht verfügbar");
        }
    }

    void trend(LinearLayout c, String entity, boolean expanded) {
        bind();
        JSONObject spec=json("entities", new JSONArray().put(entity));
        try {
            spec.put("hours_to_show", 24).put("compact", !expanded);
        } catch (Exception ignored) {
            Logs.ignored("NativeCards.trend", ignored);
        }
        chart(c, spec, "history-graph", false);
    }

    private void chart(LinearLayout c, JSONObject spec, String type, boolean energy) {
        chart(c, spec, type, energy, date);
    }

    private void chart(LinearLayout c, JSONObject spec, String type, boolean energy, LocalDate chartDate) {
        List<String> ids=type.equals("history-graph")?entities(spec):statisticIds(spec);
        if (ids.size()>8) ids=new ArrayList<>(ids.subList(0, 8));
        if (ids.isEmpty()) {
            note(c, "Keine Messreihen konfiguriert");
            return;
        }
        final List<String> selected=ids;
        for (String id:ids) state(id);
        boolean stats=!type.equals("history-graph");
        boolean bars=spec.optString("chart_type").equals("bar")||energy;
        ChartView view=new ChartView(activity, bars);
        c.addView(view, new LinearLayout.LayoutParams(-1, dp(activity, spec.optBoolean("compact")?160:260)));
        TextView status=text(activity, "Verlauf wird geladen …", 12, MUTED);
        c.addView(status);
        StringBuilder legend=new StringBuilder();
        for (String id:ids) {
            if (legend.length()>0) legend.append("  ·  ");
            legend.append(name(id));
        }
        note(c, legend.toString());
        Instant end=energy?rangeEnd(chartDate).atStartOfDay(ZoneId.systemDefault()).toInstant():Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        int hours=Math.max(1, Math.min(24*366, spec.optInt("hours_to_show", spec.optInt("days_to_show", 1)*24)));
        Instant start=energy?rangeStart(chartDate).atStartOfDay(ZoneId.systemDefault()).toInstant():end.minusSeconds(hours*3600L);
        Ha.ReadCallback callback=(result, error)->{
            if (!error.isEmpty()) {
                status.setText(error);
                return;
            }
            if (!(result instanceof ChartData)) {
                status.setText("Keine auswertbaren Daten");
                return;
            }
            ChartData data=(ChartData) result;
            view.data(data);
            status.setText(data.hasValues()?"Berühren: Zeitpunkt und Messwert anzeigen":"Keine Messwerte im gewählten Zeitraum");
        };
        if (stats) {
            JSONArray statTypes=spec.optJSONArray("stat_types");
            if (statTypes==null) statTypes=new JSONArray().put(energy?"change":"mean");
            List<String> types=new ArrayList<>();
            for (int i=0;i<statTypes.length();i++) if (Arrays.asList("mean", "min", "max", "sum", "state", "change")
                    .contains(statTypes.optString(i))) types.add(statTypes.optString(i));
            if (types.isEmpty()) types.add("mean");
            String period=spec.optString("period", "hour");
            if (!Arrays.asList("5minute", "hour", "day", "week", "month").contains(period)) period="hour";
            try {
                JSONObject query=new JSONObject().put("type", "recorder/statistics_during_period").put("start_time", start.toString())
                        .put("end_time", end.toString()).put("statistic_ids", new JSONArray(ids)).put("period", period)
                        .put("types", new JSONArray(types));
                String key="stats:"+query.toString();
                cache.get(view, key, 60000, cb->ha.readQuery(query, response->ChartData.statistics(response, selected, types), cb),
                        callback);
            } catch (Exception e) {
                status.setText("Diagrammkonfiguration ungültig");
            }
        }
        else {
            String path="/api/history/period/"+Uri.encode(start.toString())+"?end_time="+Uri.encode(end.toString())+"&filter_entity_id="+Uri.encode(String.join(",",
                    ids))+"&minimal_response&no_attributes";
            String key="history:"+String.join(",", ids)+":"+hours+":"+(System.currentTimeMillis()/60000);
            cache.get(view, key, 60000, cb->ha.readJson(path, response->ChartData.history(response, selected), cb), callback);
        }
    }

    private void statistic(LinearLayout c, JSONObject spec) {
        String id=spec.optString("entity"), kind=spec.optString("stat_type", "change");
        TextView number=text(activity, "…", 32, CYAN);
        c.addView(number);
        TextView status=text(activity, "Messwert wird geladen …", 12, MUTED);
        c.addView(status);
        JSONObject period=spec.optJSONObject("period");
        String calendar=period==null?"day":period.optJSONObject("calendar")==null?"day":period.optJSONObject("calendar")
                .optString("period", "day");
        LocalDate selected=selectionDate(spec);
        boolean selection=spec.optString("period").equals("energy_date_selection");
        LocalDate begin=selection?rangeStart(selected)
                :calendar.equals("year")?selected.withDayOfYear(1):calendar.equals("month")?selected.withDayOfMonth(1):selected,
                endDate=selection?rangeEnd(selected)
                :calendar.equals("year")?begin.plusYears(1):calendar.equals("month")?begin.plusMonths(1):begin.plusDays(1);
        try {
            JSONObject query=new JSONObject().put("type", "recorder/statistics_during_period")
                    .put("start_time", begin.atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
                    .put("end_time", endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
                    .put("statistic_ids", new JSONArray().put(id)).put("period", "day").put("types", new JSONArray().put(kind));
            cache.get(number, "stat:"+query, 60000,
                    cb->ha.readQuery(query, response->ChartData.statistics(response, Arrays.asList(id), Arrays.asList(kind)), cb), (result,
                    error)->{
                if (!error.isEmpty()) {
                    number.setText("—");
                    status.setText(error);
                    return;
                }
                ChartData data=(ChartData) result;
                double total=kind.equals("min")?Double.POSITIVE_INFINITY:kind.equals("max")?Double.NEGATIVE_INFINITY:0;
                int count=0;
                for (ChartData.Series series:data.series) for (ChartData.Point p:series.points) if (Double.isFinite(p.value)) {
                    count++;
                    total=kind.equals("min")?Math.min(total, p.value):kind.equals("max")?Math.max(total, p.value):kind.equals("sum")
                            ||kind.equals("state")?p.value:total+p.value;
                }
                if (kind.equals("mean")&&count>0) total/=count;
                String unit=HaCommands.attrs(state(id)).optString("unit_of_measurement");
                number.setText(count==0?"—":String.format(Locale.GERMANY, "%.2f %s", total, unit));
                status.setText(count==0?"Keine Messwerte":"Ab "+begin+" · "+kind);
            });
        } catch (Exception e) {
            status.setText("Statistik nicht verfügbar");
        }
    }

    private void entityRows(LinearLayout c, JSONObject spec) {
        JSONArray rows=spec.optJSONArray("entities");
        if (rows==null) return;
        int count=0;
        for (int i=0;i<rows.length()&&count<24;i++) {
            Object item=rows.opt(i);
            JSONObject row=object(item);
            String id=item instanceof String?(String) item:row.optString("entity");
            if (id.isEmpty()) continue;
            count++;
            String attribute=row.optString("attribute"), label=row.optString("name", name(id));
            TextView button=button(activity, label+"  ·  "+value(id, attribute), ()->host.details(id));
            c.addView(button);
            gap(c, 5);
        }
        if (rows.length()>24) note(c, "Weitere Einträge in der Geräteübersicht");
    }

    private void autoEntities(LinearLayout c, JSONObject spec) {
        JSONObject filter=spec.optJSONObject("filter");
        JSONArray includes=filter==null?null:filter.optJSONArray("include"), excludes=filter==null?null:filter.optJSONArray("exclude");
        List<String> ids=new ArrayList<>();
        PanelLayout layout=new PanelLayout(host.config().data.optJSONObject("panel_layout"));
        Iterator<String> keys=host.config().haEntities().keys();
        while (keys.hasNext()) {
            String id=keys.next();
            JSONObject model=host.config().haEntities().optJSONObject(id);
            if (!HomeLayout.eligible(model)||!layout.shown(PanelLayout.entity(id))) continue;
            JSONObject state=host.effectiveState(id);
            boolean match=false, potential=false;
            if (includes!=null) for (int i=0;i<includes.length();i++) {
                match|=filterMatch(id, state, model, includes.optJSONObject(i));
                potential|=filterMatch(id, state, model, includes.optJSONObject(i), true);
            }
            if (excludes!=null) for (int i=0;i<excludes.length();i++) if (filterMatch(id, state, model,
                    excludes.optJSONObject(i))) match=false;
            if (match) ids.add(id);
            if (potential) host.depend(id);
        }
        ids.sort(Comparator.comparing(id->host.config().roomName(EntitySync.roomFor(host.config(), json("entity_id", id)))+name(id)));
        if (ids.isEmpty()) note(c, "Keine passenden Geräte");
        for (int i=0;i<ids.size()&&i<24;i++) {
            String id=ids.get(i);
            c.addView(button(activity, name(id)+" · "+value(id, ""), ()->host.details(id)));
            gap(c, 5);
        }
        if (ids.size()>24) note(c, (ids.size()-24)+" weitere Geräte in der Geräteübersicht");
    }

    private boolean filterMatch(String id, JSONObject state, JSONObject model, JSONObject filter) {
        return filterMatch(id, state, model, filter, false);
    }

    private boolean filterMatch(String id, JSONObject state, JSONObject model, JSONObject filter, boolean ignoreState) {
        if (filter==null) return false;
        Iterator<String> keys=filter.keys();
        while (keys.hasNext()) {
            String key=keys.next(), expected=filter.optString(key);
            switch (key) {
                case "domain":
                    if (!EntitySync.domain(id).equals(expected)) return false;
                    break;
                case "entity_id":
                    if (!id.equals(expected)) return false;
                    break;
                case "state":
                    if (!ignoreState&&(state==null||!state.optString("state").equals(expected))) return false;
                    break;
                case "label":
                    JSONArray labels=model.optJSONArray("labels");
                    boolean found=false;
                    if (labels!=null) for (int i=0;i<labels.length();i++) found|=labels.optString(i).equals(expected);
                    if (!found) return false;
                    break;
                default:
                    return false;
            }
        }
        return true;
    }

    private void calendar(LinearLayout c, JSONObject spec) {
        List<String> ids=entities(spec);
        if (ids.isEmpty()) {
            note(c, "Kein Kalender konfiguriert");
            return;
        }
        LinearLayout agenda=column(activity);
        c.addView(agenda);
        TextView info=text(activity, "Termine werden geladen …", 13, MUTED);
        agenda.addView(info);
        List<JSONObject> events=new ArrayList<>();
        int[] pending={ids.size()};
        int[] failures={0};
        Instant begin=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant(), end=LocalDate.now().plusDays(7)
                .atStartOfDay(ZoneId.systemDefault()).toInstant();
        for (String id:ids) {
            state(id);
            TextView holder=new TextView(activity);
            agenda.addView(holder, new LinearLayout.LayoutParams(0, 0));
            String path="/api/calendars/"+Uri.encode(id)+"?start="+Uri.encode(begin.toString())+"&end="+Uri.encode(end.toString());
            cache.get(holder, path, 60000, cb->ha.readJson(path, cb), (result, error)->{
                if (!error.isEmpty()) failures[0]++;
                if (result instanceof JSONArray) {
                    JSONArray list=(JSONArray) result;
                    for (int i=0;i<list.length()&&i<256;i++) {
                        JSONObject event=list.optJSONObject(i);
                        if (event!=null) events.add(event);
                    }
                }
                if (--pending[0]>0) return;
                events.sort(Comparator.comparing(e->eventDate(e.optJSONObject("start"))));
                agenda.removeAllViews();
                if (events.isEmpty()) {
                    agenda.addView(text(activity, failures[0]>0?"Kalenderdaten konnten nicht geladen werden"
                            :"Keine Termine in den nächsten 7 Tagen", 14, MUTED));
                    return;
                }
                for (int i=0;i<events.size()&&i<16;i++) {
                    JSONObject event=events.get(i);
                    agenda.addView(text(activity, eventLabel(event.optJSONObject("start")), 12, CYAN));
                    agenda.addView(text(activity, event.optString("summary", "Termin"), 19, TEXT));
                    if (!event.optString("location").isEmpty()) agenda.addView(text(activity, event.optString("location"), 12, MUTED));
                    gap(agenda, 14);
                }
                if (failures[0]>0) note(agenda, "Einige Kalender konnten nicht geladen werden");
            });
        }
    }

    private String eventDate(JSONObject date) {
        return date==null?"":date.optString("dateTime", date.optString("date"));
    }

    private String eventLabel(JSONObject date) {
        String raw=eventDate(date);
        try {
            if (raw.length()==10) return LocalDate.parse(raw)
                    .format(DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.GERMAN))+" · Ganztägig";
            return OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("EEE, d. MMM · HH:mm", Locale.GERMAN));
        } catch (Exception e) {
            return raw;
        }
    }

    private void picture(LinearLayout c, JSONObject spec) {
        String entity=spec.optString("camera_image", spec.optString("image_entity", spec.optString("entity")));
        String path=picturePath(entity, spec.optString("image"));
        MapImage image=new MapImage(activity);
        c.addView(image, new LinearLayout.LayoutParams(-1, dp(activity, 320)));
        TextView status=text(activity, "Bild wird geladen …", 12, MUTED);
        c.addView(status);
        loadPicture(image, status, spec, entity, false);
        c.addView(button(activity, "Aktualisieren", ()->loadPicture(image, status, spec, entity, true)));
        JSONArray elements=spec.optJSONArray("elements");
        if (elements!=null) {
            List<MapImage.Label> labels=new ArrayList<>();
            for (int i=0;i<elements.length()&&i<64;i++) {
                JSONObject element=elements.optJSONObject(i);
                if (element==null||!element.optString("type").equals("state-label")) continue;
                JSONObject style=element.optJSONObject("style");
                if (style==null) continue;
                try {
                    float x=Float.parseFloat(style.optString("left").replace("%", ""))/100,
                            y=Float.parseFloat(style.optString("top").replace("%", ""))/100;
                    if (x>=0&&x<=1&&y>=0
                            &&y<=1) labels.add(new MapImage.Label(element.optString("prefix")+value(element.optString("entity"),
                            element.optString("attribute"))+element.optString("suffix"), x, y));
                } catch (Exception ignored) {
                    Logs.ignored("NativeCards.picture", ignored);
                }
            }
            image.labels(labels);
            JSONObject rows=json("entities", elements);
            entityRows(c, rows);
        } else if (spec.has("entities")) entityRows(c, spec);
        if (EntitySync.domain(entity).equals("camera")) {
            final String camera=entity;
            c.addView(button(activity, "Livebild öffnen", ()->liveCamera(camera)));
        }
    }

    private void loadPicture(MapImage image, TextView status, JSONObject spec, String entity, boolean force) {
        JSONObject source=spec.optJSONObject("image");
        String content=source==null?"":source.optString("media_content_id");
        if (!content.startsWith("media-source://image_upload/")) {
            loadImage(image, status, picturePath(entity, spec.optString("image")), force);
            return;
        }
        try {
            JSONObject query=new JSONObject().put("type", "media_source/resolve_media").put("media_content_id", content);
            ha.readQuery(query, (result, error)->{
                String path=result instanceof JSONObject?ha.localPath(((JSONObject) result).optString("url")):"";
                if (!error.isEmpty()||!path.startsWith("/api/image/serve/")) {
                    status.setText("Bild konnte nicht geladen werden");
                    return;
                }
                loadImage(image, status, path, force);
            });
        } catch (Exception e) {
            status.setText("Bildquelle nicht verfügbar");
        }
    }

    private String picturePath(String entity, String fallback) {
        if (EntitySync.domain(entity).equals("camera")) {
            state(entity);
            return "/api/camera_proxy/"+entity;
        }
        if (EntitySync.domain(entity).equals("image")) {
            state(entity);
            return "/api/image_proxy/"+entity;
        }
        return fallback.startsWith("/local/")?fallback:"";
    }

    private void loadImage(MapImage image, TextView status, String path, boolean force) {
        if (path.isEmpty()) {
            status.setText("Keine unterstützte Bildquelle konfiguriert");
            return;
        }
        status.setText("Bild wird geladen …");
        cache.get(image, "image:"+path, force?0:15000, cb->ha.readImage(path, 1024, 640, cb), (value, error)->{
            if (value instanceof Bitmap) {
                image.image((Bitmap) value);
                status.setText("Standbild · "+DateTimeFormatter.ofPattern("HH:mm:ss").format(LocalTime.now()));
            } else status.setText(error.isEmpty()?"Bild nicht verfügbar":error);
        });
    }

    private void liveCamera(String entity) {
        closeMedia();
        cameraDialog=new CameraDialog(activity, ha, entity, host);
        cameraDialog.show();
    }

    private void robot(LinearLayout c, JSONObject spec, String entity, boolean expanded) {
        LinearLayout info=c, mapPanel=c;
        if (expanded) {
            LinearLayout body=row(activity);
            body.setGravity(Gravity.TOP);
            c.addView(body);
            mapPanel=column(activity);
            info=column(activity);
            LinearLayout.LayoutParams mapSize=new LinearLayout.LayoutParams(0, -2, 1.7f);
            mapSize.rightMargin=dp(activity, 24);
            body.addView(mapPanel, mapSize);
            body.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        }
        JSONObject robot=state(entity), a=HaCommands.attrs(robot);
        info.addView(text(activity, value(entity, ""), 25, CYAN));
        LinearLayout metrics=row(activity);
        for (String key:Arrays.asList("battery_level", "cleaned_area", "cleaning_time",
                "error")) if (a.has(key)) metrics.addView(text(activity, key.replace('_', ' ')+" · "+a.optString(key)+"  ", 13, MUTED));
        info.addView(metrics);
        String map=spec.optString("map_entity");
        if (!map.isEmpty()) {
            MapImage image=new MapImage(activity);
            mapPanel.addView(image, new LinearLayout.LayoutParams(-1, dp(activity, 320)));
            TextView status=text(activity, "Karte wird geladen …", 12, MUTED);
            mapPanel.addView(status);
            String path=picturePath(map, "");
            loadImage(image, status, path, false);
            mapPanel.addView(button(activity, "Karte aktualisieren", ()->loadImage(image, status, path, true)));
        }
        host.controls(info, entity);
        if (spec.optString("type").equals("custom:dahoam-dreame-card")) roomCleaning(info, entity, a);
        for (String key:Arrays.asList("cleaning_mode_entity", "water_level_entity", "wash_entity", "dry_entity", "empty_entity",
                "carpet_mode_entity")) {
            String id=spec.optString(key);
            if (id.isEmpty()) continue;
            info.addView(text(activity, name(id)+" · "+value(id, ""), 14, MUTED));
            host.controls(info, id);
        }
        JSONObject rows=new JSONObject();
        JSONArray ids=new JSONArray();
        for (String key:Arrays.asList("battery_entity", "area_entity", "time_entity", "error_entity", "main_brush_entity",
                "side_brush_entity", "filter_entity", "sensor_cleaning_entity")) if (!spec.optString(key)
                .isEmpty()) ids.put(spec.optString(key));
        try {
            rows.put("entities", ids);
        } catch (Exception ignored) {
            Logs.ignored("NativeCards.robot", ignored);
        }
        entityRows(info, rows);
        String camera=spec.optString("live_camera_entity");
        if (!camera.isEmpty()) info.addView(button(activity, "Kamera öffnen", ()->liveCamera(camera)));

    }

    private void roomCleaning(LinearLayout c, String entity, JSONObject attributes) {
        JSONObject maps=attributes.optJSONObject("rooms");
        String mapId=attributes.optString("selected_map");
        JSONArray rooms=maps==null?null:maps.optJSONArray(mapId);
        if (rooms==null||rooms.length()==0||attributes.optBoolean("customized_cleaning")) return;
        List<Integer> ids=new ArrayList<>();
        List<String> names=new ArrayList<>();
        for (int i=0;i<rooms.length()&&i<64;i++) {
            JSONObject room=rooms.optJSONObject(i);
            if (room!=null&&room.optInt("id")>0) {
                ids.add(room.optInt("id"));
                names.add(room.optString("name", "Raum "+room.optInt("id")));
            }
        }
        if (ids.isEmpty()) return;
        JSONObject probe=json("segments", new JSONArray().put(ids.get(0)));
        try {
            probe.put("repeats", 1).put("expected_map", mapId);
        } catch (Exception ignored) {
            Logs.ignored("NativeCards.roomCleaning", ignored);
        }
        if (!host.can(entity, "dreame_vacuum.vacuum_clean_segment", probe)) return;
        c.addView(button(activity, "Räume reinigen …", ()->{
            boolean[] checked=new boolean[ids.size()];
            int[] repeats={1};
            LinearLayout title=column(activity);
            title.setPadding(dp(activity, 24), dp(activity, 16), dp(activity, 24), 0);
            title.addView(text(activity, "Räume auswählen", 23, TEXT));
            TextView repeatButton=button(activity, "1 Durchgang", ()->{});
            repeatButton.setOnClickListener(v->{
                repeats[0]=repeats[0]%3+1;
                repeatButton.setText(repeats[0]+(repeats[0]==1?" Durchgang":" Durchgänge"));
            });
            title.addView(repeatButton);
            AlertDialog dialog=new AlertDialog.Builder(activity).setCustomTitle(title)
                    .setMultiChoiceItems(names.toArray(new String[0]), checked, (d, index, selected)->checked[index]=selected)
                    .setPositiveButton("Reinigung starten", null).setNegativeButton("Abbrechen", null).create();
            dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                JSONArray selected=new JSONArray();
                for (int i=0;i<checked.length;i++) if (checked[i]) selected.put(ids.get(i));
                if (selected.length()==0) return;
                JSONObject command=json("segments", selected);
                try {
                    command.put("repeats", repeats[0]).put("expected_map", mapId);
                } catch (Exception ignored) {
                    Logs.ignored("NativeCards.roomCleaning", ignored);
                }
                host.send(entity, "dreame_vacuum.vacuum_clean_segment", command);
                dialog.dismiss();
            }));
            dialog.show();
        }));
    }

    private JSONObject configuredAction(JSONObject spec) {
        JSONObject tap=spec.optJSONObject("tap_action");
        if (tap==null||!Arrays.asList("call-service", "perform-action").contains(tap.optString("action"))) return null;
        String service=tap.optString("service", tap.optString("perform_action"));
        if (!service.matches("[a-z_]+\\.[a-z_]+")) return null;
        JSONObject target=tap.optJSONObject("target"), data=tap.optJSONObject("service_data");
        if (data==null) data=tap.optJSONObject("data");
        if (data==null) data=new JSONObject();
        try {
            JSONObject payload=new JSONObject(data.toString());
            String id=target==null?payload.optString("entity_id"):target.optString("entity_id");
            payload.remove("entity_id");
            if (!id.matches("[a-z_]+\\.[a-z0-9_]+")||!service.startsWith(EntitySync.domain(id)+".")) return null;
            return new JSONObject().put("entity", id).put("action", service.substring(service.indexOf('.')+1)).put("data", payload);
        } catch (Exception e) {
            return null;
        }
    }

    private void action(LinearLayout c, JSONObject spec) {
        JSONObject configured=configuredAction(spec);
        if (configured==null) {
            note(c, "Aktion nicht verfügbar");
            return;
        }
        String target=configured.optString("entity"), service=configured.optString("action");
        JSONObject payload=configured.optJSONObject("data");
        note(c, name(target)+" · "+value(target, ""));
        if (host.can(target, service, payload)) c.addView(button(activity, "Ausführen", ()->new AlertDialog.Builder(activity)
                .setTitle("Aktion ausführen?").setMessage(name(target))
                .setPositiveButton("Ausführen", (d, w)->host.send(target, service, payload)).setNegativeButton("Abbrechen", null).show()));
        else c.addView(button(activity, "Gerät öffnen", ()->host.details(target)));
    }

    void camera(LinearLayout c, String entity, JSONObject original) {
        bind();
        JSONObject reported=state(entity);
        MapImage image=new MapImage(activity);
        image.setContentDescription("Kamera-Standbild");
        c.addView(image, new LinearLayout.LayoutParams(-1, dp(activity, 300)));
        TextView status=text(activity, "Standbild", 13, MUTED);
        c.addView(status);
        Runnable refresh=()->{
            JSONObject current=state(entity);
            if (!ha.ready||!SensorPresentation.available(current)||current.optString("state").equals("off")) {
                status.setText("Kamera · "+(ha.ready?SensorPresentation.value(entity, current):"Nicht verbunden"));
                return;
            }
            loadImage(image, status, "/api/camera_proxy/"+entity, true);
        };
        if (ha.ready&&SensorPresentation.available(reported)&&!reported.optString("state").equals("off")) loadImage(image, status,
                "/api/camera_proxy/"+entity, false);
        else status.setText("Kamera · "+(ha.ready?SensorPresentation.value(entity, reported):"Nicht verbunden"));
        gap(c, 12);
        LinearLayout actions=row(activity);
        actions.addView(button(activity, "Standbild aktualisieren", refresh));
        if (HaCommands.feature(HaCommands.attrs(reported), 2)) actions.addView(button(activity, "Live öffnen", ()->liveCamera(entity)));
        c.addView(actions);
        note(c, "Standbild auf Abruf · Livevideo startet erst beim Öffnen");
        if (original!=null&&original.has("entities")) entityRows(c, original);
    }

    /**
     * Sensor detail: the value large with its age, then the last 24 hours. Numbers get a chart
     * with min/max/mean; binary sensors a timeline of their "on" periods and how often they changed.
     */
    void sensor(LinearLayout c, String entity) {
        bind();
        JSONObject reported=state(entity), attrs=HaCommands.attrs(reported);
        boolean binary=EntitySync.domain(entity).equals("binary_sensor"), available=SensorPresentation.available(reported);
        String raw=reported==null?"":reported.optString("state"), kind=attrs.optString("device_class"),
                unit=attrs.optString("unit_of_measurement");
        String value=ha.ready?SensorPresentation.value(entity, reported):"Nicht verbunden";
        Instant now=Instant.now();
        if (binary) {
            boolean on=raw.equals("on"), alert=SensorHistory.alerting(kind);
            int tone=!available||!ha.ready?MUTED:on?(alert?AMBER:CYAN):(alert?GREEN:MUTED);
            LinearLayout line=row(activity);
            line.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout badge=new FrameLayout(activity);
            badge.setBackground(bg((tone&0x00ffffff)|0x26000000, dp(activity, 32)));
            String icon=EntityNames.sensorIcon(kind);
            badge.addView(Icons.view(activity, icon.isEmpty()?"sensor":icon, tone, 30, false),
                    new FrameLayout.LayoutParams(dp(activity, 30), dp(activity, 30), Gravity.CENTER));
            line.addView(badge, new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 64)));
            TextView big=text(activity, value, 40, available?TEXT:MUTED);
            big.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2, -2);
            bp.leftMargin=dp(activity, 18);
            line.addView(big, bp);
            c.addView(line);
            Instant changed=reported==null?null:SensorHistory.instant(reported.optString("last_changed"));
            gap(c, 6);
            TextView age=text(activity, changed==null?SensorPresentation.updated(reported)
                    :SensorHistory.since(changed, now, ZoneId.systemDefault())+" · "+SensorHistory.ago(changed, now), 15, MUTED);
            c.addView(age);
            if (available) binaryHistory(c, entity, kind, now, age);
            return;
        }
        String[] event=available?SensorPresentation.event(reported):null;
        if (event!=null) {
            // An upcoming event: its name and when, not the raw countdown number and its chart.
            TextView name=text(activity, event[0], 44, TEXT);
            name.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            name.setMaxLines(2);
            c.addView(name);
            gap(c, 6);
            c.addView(text(activity, event[1], 26, CYAN));
            String day=SensorPresentation.eventDay(reported);
            if (!day.isEmpty()) {
                gap(c, 6);
                c.addView(text(activity, day, 16, MUTED));
            }
            return;
        }
        LinearLayout figure=row(activity);
        figure.setGravity(Gravity.BOTTOM);
        String number=value, suffix="";
        if (!unit.isEmpty()&&value.endsWith(" "+unit)) {
            number=value.substring(0, value.length()-unit.length()-1);
            suffix=unit;
        }
        TextView big=text(activity, number, 56, available?TEXT:MUTED);
        big.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        big.setMaxLines(2);
        figure.addView(big, new LinearLayout.LayoutParams(-2, -2));
        if (!suffix.isEmpty()) {
            TextView u=text(activity, suffix, 24, MUTED);
            u.setPadding(dp(activity, 8), 0, 0, dp(activity, 10));
            figure.addView(u);
        }
        c.addView(figure);
        Instant updated=reported==null?null:SensorHistory.instant(reported.optString("last_updated"));
        c.addView(text(activity, updated==null?SensorPresentation.updated(reported):"Aktualisiert "+SensorHistory.ago(updated, now), 14, MUTED));
        if (EntitySync.domain(entity).equals("sensor")&&available&&Double.isFinite(ChartData.numeric(raw))) numericHistory(c, entity, unit, now);
    }

    private void numericHistory(LinearLayout c, String entity, String unit, Instant now) {
        LinearLayout stats=row(activity);
        gap(c, 14);
        c.addView(stats);
        ChartView view=new ChartView(activity, false);
        gap(c, 8);
        // 150 dp keeps value, statistics, chart, caption and room on one screen at the 125 % control size.
        c.addView(view, new LinearLayout.LayoutParams(-1, dp(activity, 150)));
        TextView status=text(activity, "Verlauf der letzten 24 Stunden wird geladen …", 12, MUTED);
        c.addView(status);
        Instant end=now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES), start=end.minusMillis(SensorHistory.DAY);
        List<String> ids=Collections.singletonList(entity);
        String path="/api/history/period/"+Uri.encode(start.toString())+"?end_time="+Uri.encode(end.toString())+"&filter_entity_id="
                +Uri.encode(entity)+"&minimal_response&no_attributes";
        cache.get(view, "sensor24:"+entity+":"+(System.currentTimeMillis()/60000), 60000,
                cb->ha.readJson(path, response->ChartData.history(response, ids), cb), (result, error)->{
            if (!error.isEmpty()||!(result instanceof ChartData)||!((ChartData) result).hasValues()) {
                status.setText(error.isEmpty()?"Keine Messwerte in den letzten 24 Stunden":error);
                return;
            }
            ChartData data=(ChartData) result;
            view.data(data);
            status.setText("24 Stunden · Berühren zeigt Zeitpunkt und Messwert");
            SensorHistory.Stats s=SensorHistory.stats(data.series.get(0).points, start.toEpochMilli(), end.toEpochMilli());
            if (!s.known()) return;
            String u=unit.isEmpty()?"":" "+unit;
            stats.addView(stat("Minimum", SensorPresentation.decimal(s.min, 1)+u));
            stats.addView(stat("Durchschnitt", SensorPresentation.decimal(s.mean, 1)+u));
            stats.addView(stat("Maximum", SensorPresentation.decimal(s.max, 1)+u));
        });
    }

    private View stat(String label, String value) {
        LinearLayout tile=column(activity);
        tile.setBackground(outline(BG, dp(activity, 14)));
        tile.setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 16), dp(activity, 10));
        tile.addView(text(activity, label, 12, MUTED));
        tile.addView(text(activity, value, 20, TEXT));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -2, 1);
        p.rightMargin=dp(activity, 10);
        tile.setLayoutParams(p);
        tile.setContentDescription(label+" 24 Stunden: "+value);
        return tile;
    }

    private void binaryHistory(LinearLayout c, String entity, String kind, Instant now, TextView age) {
        gap(c, 20);
        c.addView(text(activity, "Letzte 24 Stunden", 13, MUTED));
        gap(c, 8);
        long end=now.toEpochMilli(), start=end-SensorHistory.DAY;
        TimelineView timeline=new TimelineView(activity, SensorHistory.alerting(kind)?AMBER:CYAN);
        c.addView(timeline, new LinearLayout.LayoutParams(-1, dp(activity, 64)));
        TextView summary=text(activity, "Verlauf wird geladen …", 17, TEXT);
        gap(c, 10);
        c.addView(summary);
        String path="/api/history/period/"+Uri.encode(Instant.ofEpochMilli(start).toString())+"?end_time="+Uri.encode(Instant.ofEpochMilli(end).toString())
                +"&filter_entity_id="+Uri.encode(entity)+"&minimal_response&no_attributes";
        cache.get(timeline, "binary24:"+entity+":"+(end/60000), 60000,
                cb->ha.readJson(path, response->SensorHistory.binary(response, start, end), cb), (result, error)->{
            if (!error.isEmpty()||!(result instanceof SensorHistory.Timeline)) {
                summary.setText(error.isEmpty()?"Verlauf nicht verfügbar":error);
                summary.setTextColor(MUTED);
                return;
            }
            SensorHistory.Timeline t=(SensorHistory.Timeline) result;
            timeline.data(t);
            summary.setText(SensorHistory.summary(t, kind));
            // HA resets last_changed on restart; the history knows when the state really changed.
            if (t.lastChange>0) {
                Instant real=Instant.ofEpochMilli(t.lastChange);
                age.setText(SensorHistory.since(real, now, ZoneId.systemDefault())+" · "+SensorHistory.ago(real, now));
            } else if (t.known) age.setText("Seit über 24 Stunden unverändert");
        });
    }

    /** 24-hour strip: "on" periods filled, ticks every six hours, labels for −24 h, −12 h and now. */
    private static final class TimelineView extends View {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int accent;
        private SensorHistory.Timeline data;

        TimelineView(Context c, int accent) {
            super(c);
            this.accent=accent;
        }

        void data(SensorHistory.Timeline t) {
            data=t;
            setContentDescription(t.on.size()+" aktive Zeiträume in 24 Stunden");
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float d=getResources().getDisplayMetrics().density, w=getWidth(), top=2*d, bottom=getHeight()-22*d, r=8*d;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(LINE);
            canvas.drawRoundRect(0, top, w, bottom, r, r, paint);
            if (data!=null) {
                paint.setColor(accent);
                float span=Math.max(1, data.end-data.start);
                for (SensorHistory.Segment s:data.on) {
                    float x1=w*(s.start-data.start)/span, x2=Math.max(x1+3*d, w*(s.end-data.start)/span);
                    canvas.drawRoundRect(x1, top, Math.min(w, x2), bottom, 3*d, 3*d, paint);
                }
            }
            paint.setColor(MUTED);
            paint.setTextSize(12*d);
            String[] labels={"vor 24 Std", "vor 18 Std", "vor 12 Std", "vor 6 Std", "jetzt"};
            for (int i=0;i<labels.length;i++) {
                float x=w*i/4;
                paint.setTextAlign(i==0?android.graphics.Paint.Align.LEFT:i==4?android.graphics.Paint.Align.RIGHT:android.graphics.Paint.Align.CENTER);
                canvas.drawText(labels[i], x, getHeight()-4*d, paint);
                if (i>0&&i<4) canvas.drawRect(x-d/2, bottom, x+d/2, bottom+4*d, paint);
            }
        }
    }

    private LocalDate selectionDate(JSONObject spec) {
        return !comparisonKey.isEmpty()&&spec.optString("collection_key").equals(comparisonKey)?date.minusYears(compareYears):date;
    }

    private LocalDate rangeStart(LocalDate value) {
        return datePeriod.equals("Jahr")?value.withDayOfYear(1):datePeriod.equals("Monat")?value.withDayOfMonth(1):datePeriod.equals("Woche")?value.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)):value;
    }

    private LocalDate rangeEnd(LocalDate value) {
        LocalDate start=rangeStart(value);
        return datePeriod.equals("Jahr")?start.plusYears(1):datePeriod.equals("Monat")?start.plusMonths(1):datePeriod.equals("Woche")?start.plusWeeks(1):start.plusDays(1);
    }

    private void moveDate(int direction) {
        date=datePeriod.equals("Jahr")?date.plusYears(direction):datePeriod.equals("Monat")?date.plusMonths(direction):datePeriod.equals("Woche")?date.plusWeeks(direction):date.plusDays(direction);
        host.navigate("refresh");
    }

    private void dateSelection(LinearLayout c, String type) {
        if (type.contains("year-offset")) {
            c.addView(button(activity,
                    "Vergleichsjahr · "+(compareYears==0?"aus":date.getYear()-compareYears), ()->new AlertDialog.Builder(activity)
                    .setTitle("Vergleichsjahr").setItems(new String[]{"Aus", "Vorjahr", "Vor 2 Jahren", "Vor 3 Jahren"}, (d, index)->{
                compareYears=index;
                host.navigate("refresh");
            }).show()));
            return;
        }
        TextView selected=text(activity, rangeStart(date)+" – "+rangeEnd(date).minusDays(1), 23, CYAN);
        c.addView(selected);
        LinearLayout buttons=row(activity);
        buttons.addView(button(activity, "‹", ()->moveDate(-1)));
        buttons.addView(button(activity, "Heute", ()->{
            date=LocalDate.now();
            host.navigate("refresh");
        }));
        buttons.addView(button(activity, "›", ()->moveDate(1)));
        c.addView(buttons);
        c.addView(button(activity, "Zeitraum · "+datePeriod, ()->new AlertDialog.Builder(activity).setTitle("Zeitraum")
                .setItems(new String[]{"Tag", "Woche", "Monat", "Jahr"}, (d, index)->{
            datePeriod=new String[]{"Tag", "Woche", "Monat", "Jahr"}[index];
            host.navigate("refresh");
        }).show()));
        c.addView(button(activity, "Datum wählen", ()->new DatePickerDialog(activity, (picker, year, month, day)->{
            date=LocalDate.of(year, month+1, day);
            host.navigate("refresh");
        }, date.getYear(), date.getMonthValue()-1, date.getDayOfMonth()).show()));
    }

    private void energy(LinearLayout c, JSONObject spec, String type) {
        if (type.contains("power-flow")) {
            JSONObject configured=spec.optJSONObject("entities");
            List<PowerFlowView.Node> nodes=new ArrayList<>();
            JSONArray references=new JSONArray();
            if (configured!=null) for (String role:Arrays.asList("grid", "solar", "battery", "home")) {
                JSONObject node=configured.optJSONObject(role);
                if (node==null) continue;
                Object source=node.opt("entity");
                String reading="";
                if (source instanceof String) {
                    reading=value((String) source, "");
                    references.put((String) source);
                } else if (source instanceof JSONObject) {
                    JSONObject flow=(JSONObject) source;
                    for (String direction:Arrays.asList("consumption", "production")) {
                        String id=flow.optString(direction);
                        if (id.isEmpty()) continue;
                        if (!reading.isEmpty()) reading+=" · ";
                        reading+=(direction.equals("consumption")?"↓ ":"↑ ")+value(id, "");
                        references.put(id);
                    }
                }
                if (!reading.isEmpty()) nodes.add(new PowerFlowView.Node(role, reading));
                JSONObject secondary=node.optJSONObject("secondary_info");
                if (secondary!=null&&!secondary.optString("entity").isEmpty()) references.put(secondary.optString("entity"));
            }
            if (!nodes.isEmpty()) c.addView(new PowerFlowView(activity, nodes), new LinearLayout.LayoutParams(-1, dp(activity, 380)));
            if (configured!=null) {
                JSONObject battery=configured.optJSONObject("battery");
                if (battery!=null&&!battery.optString("state_of_charge").isEmpty()) note(c,
                        "Batterieladung · "+value(battery.optString("state_of_charge"), ""));
                JSONArray individual=configured.optJSONArray("individual");
                if (individual!=null) for (int i=0;i<individual.length();i++) {
                    JSONObject device=individual.optJSONObject(i);
                    if (device!=null&&!device.optString("entity").isEmpty()) references.put(device.optString("entity"));
                }
            }
            entityRows(c, json("entities", references));
            return;
        }
        TextView status=text(activity, "Energiequellen werden geladen …", 13, MUTED);
        c.addView(status);
        cache.get(status, "energy-prefs", 300000, cb->ha.readQuery(json("type", "energy/get_prefs"), cb), (result, error)->{
            if (!error.isEmpty()) {
                status.setText(error);
                return;
            }
            JSONObject prefs=object(result);
            JSONArray ids=EnergyPrefs.historySources(prefs, type.contains("solar"));
            note(c, type.contains("solar")?"Solarerzeugung":"Netzbezug");
            if (ids.length()==0) {
                status.setText("Keine Energiequellen für dieses Diagramm");
                return;
            }
            LocalDate selectedDate=selectionDate(spec);
            status.setText(rangeStart(selectedDate)+" – "+rangeEnd(selectedDate).minusDays(1));
            JSONObject chart=json("entities", ids);
            try {
                chart.put("stat_types", new JSONArray().put("change")).put("chart_type", "bar")
                        .put("period", datePeriod.equals("Jahr")?"month":datePeriod.equals("Tag")?"hour":"day");
            } catch (Exception ignored) {
                Logs.ignored("NativeCards.energy", ignored);
            }
            chart(c, chart, "statistics-graph", true, selectedDate);
        });
    }
}
