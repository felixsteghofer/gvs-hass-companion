package org.example.dahoam;
import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;
/** Local role editor with searchable sensor choices; saving never writes HA energy preferences. */
final class EnergyEditor {
    interface Save {
        boolean save(JSONObject prefs);
    }

    static void show(Activity a, Config config, Map<String, JSONObject> states, List<String> candidates, Save save,
            Runnable close) throws JSONException {
        JSONObject roles=JsonTree.copy(new EnergyPrefs(config.data.optJSONObject("energy")).data.optJSONObject("roles")==null
                ?new JSONObject():config.data.getJSONObject("energy").getJSONObject("roles"));
        LinearLayout form=column(a);
        form.setPadding(dp(a, 24), dp(a, 16), dp(a, 24), dp(a, 16));
        form.addView(text(a, "Momentanleistung zuordnen", 24, TEXT));
        gap(form, 8);
        form.addView(text(a,
                "Leistungssensoren in W, kW oder MW wählen. Ohne Messung leer lassen.",
                14, MUTED));
        if (candidates.isEmpty()) {
            gap(form, 12);
            form.addView(text(a,
                    "In der aktuellen HA-Auswahl sind keine Leistungssensoren mit W / kW / MW vorhanden. Auswahl in Home Assistant ergänzen.",
                    14, MUTED));
        }
        for (int i=0;i<EnergyPrefs.ROLES.size();i++) {
            String role=EnergyPrefs.ROLES.get(i), label=EnergyPrefs.LABELS[i];
            gap(form, 12);
            TextView choice=button(a, "", ()->{});
            Runnable refresh=()->{
                String id=roles.optString(role);
                choice.setText(label+" · "+(id.isEmpty()?"Nicht zugeordnet":config.haEntities().optJSONObject(id)==null?id
                        :config.haEntities().optJSONObject(id).optString("name", id)));
            };
            refresh.run();
            choice.setOnClickListener(v->pick(a, label, config, states, candidates, id->{
                try {
                    roles.put(role, id);
                    refresh.run();
                } catch (JSONException ignored) {
                    Logs.ignored("EnergyEditor.show", ignored);
                }
            }));
            form.addView(choice);
        }
        ScrollView scroll=new ScrollView(a);
        scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setView(scroll).setPositiveButton("Speichern", null)
                .setNeutralButton("Zurücksetzen", null).setNegativeButton("Abbrechen", null).create();
        dialog.setOnDismissListener(d->close.run());
        dialog.show();
        dialog.getWindow().setLayout(dp(a, 720), -2);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            JSONObject next=new JSONObject();
            try {
                next.put("roles", roles);
                EnergyPrefs.validate(next);
                if (save.save(next)) dialog.dismiss();
            } catch (JSONException invalid) {
                new AlertDialog.Builder(a).setMessage("Jeder Sensor darf nur einer Rolle zugeordnet sein.").setPositiveButton("OK", null)
                        .show();
            }
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            try {
                if (save.save(new JSONObject().put("roles", new JSONObject()))) dialog.dismiss();
            } catch (JSONException ignored) {
                Logs.ignored("EnergyEditor.show", ignored);
            }
        });
    }

    private static void pick(Activity a, String title, Config config, Map<String, JSONObject> states, List<String> ids,
            java.util.function.Consumer<String> selected) {
        LinearLayout panel=column(a);
        panel.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), dp(a, 8));
        EditText search=new EditText(a);
        search.setSingleLine(true);
        search.setHint("Leistungssensor suchen …");
        search.setContentDescription("Leistungssensor suchen");
        panel.addView(search, new LinearLayout.LayoutParams(-1, dp(a, 56)));
        ListView list=new ListView(a);
        panel.addView(list, new LinearLayout.LayoutParams(-1, dp(a, 300)));
        List<String> matches=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(a, android.R.layout.simple_list_item_1, new ArrayList<String>()) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                TextView view=(TextView) super.getView(position, convert, parent);
                view.setMinHeight(dp(a, 56));
                view.setTextSize(18);
                return view;
            }
        };
        list.setAdapter(adapter);
        Runnable filter=()->{
            String needle=search.getText().toString().trim().toLowerCase(Locale.GERMAN);
            adapter.setNotifyOnChange(false);
            matches.clear();
            adapter.clear();
            matches.add("");
            adapter.add("Nicht zugeordnet");
            for (String id:ids) {
                String label=config.haEntities().optJSONObject(id).optString("name", id)+" · "+id+" · "+HaCommands.attrs(states.get(id))
                        .optString("unit_of_measurement");
                if (label.toLowerCase(Locale.GERMAN).contains(needle)) {
                    matches.add(id);
                    adapter.add(label);
                }
            }
            adapter.notifyDataSetChanged();
        };
        filter.run();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int after) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) {
                filter.run();
            }
            public void afterTextChanged(Editable e) {}
        });
        AlertDialog picker=new AlertDialog.Builder(a).setTitle(title).setView(panel).setNegativeButton("Abbrechen", null).create();
        list.setOnItemClickListener((parent, view, index, id)->{
            selected.accept(matches.get(index));
            picker.dismiss();
        });
        picker.show();
        picker.getWindow().setLayout(dp(a, 800), -2);
        picker.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
}
