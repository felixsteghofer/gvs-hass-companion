package org.example.dahoam;
import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;
/** Shared detail controls. All callbacks pass through the activity's normal route guard. */
final class DeviceControls {
    interface Host {
        boolean can(String service, JSONObject data);
        void send(String service, JSONObject data);
        boolean busy();
        void modal(boolean active);
    }

    static JSONObject data(String key, Object value) {
        JSONObject d=new JSONObject();
        try {
            d.put(key, value);
        } catch (JSONException ignored) {
            Logs.ignored("DeviceControls.data", ignored);
        }
        return d;
    }

    static void action(LinearLayout target, String title, String service, JSONObject payload, Host host) {
        if (!host.can(service, payload)) return;
        TextView b=button(target.getContext(), title, ()->host.send(service, payload));
        b.setEnabled(!host.busy());
        b.setAlpha(b.isEnabled()?1:.4f);
        target.addView(b);
    }

    static void options(Activity activity, LinearLayout target, String label, String service, String key, JSONArray choices,
            String selected, Host host) {
        if (choices==null||choices.length()==0||!host.can(service, data(key, choices.optString(0)))) return;
        gap(target, 12);
        TextView b=button(activity, label+" · "+(selected.isEmpty()?"Auswählen":StateLabels.display(selected)), ()->{
            String[] values=new String[choices.length()], labels=new String[choices.length()];
            int checked=-1;
            for (int i=0;i<values.length;i++) {
                values[i]=choices.optString(i);
                labels[i]=StateLabels.display(values[i]);
                if (values[i].equals(selected)) checked=i;
            }
            host.modal(true);
            new AlertDialog.Builder(activity).setTitle(label).setSingleChoiceItems(labels, checked, (d, i)->{
                d.dismiss();
                host.send(service, data(key, values[i]));
            }).setNegativeButton("Abbrechen", null).setOnDismissListener(d->host.modal(false)).show();
        });
        b.setEnabled(!host.busy());
        target.addView(b);
    }

    static void climate(Activity activity, LinearLayout target, JSONObject state, String unit, Host host) {
        if (state==null) state=new JSONObject();
        JSONObject a=HaCommands.attrs(state);
        LinearLayout top=row(activity);
        top.addView(text(activity,
                "Ist · "+SensorPresentation.decimal(a.optDouble("current_temperature", Double.NaN), 1)+(unit.isEmpty()?"":" "+unit), 30,
                TEXT));
        target.addView(top);
        String activityLabel=a.optString("hvac_action");
        if (!activityLabel.isEmpty()) {
            gap(target, 8);
            target.addView(text(activity, "Aktivität · "+StateLabels.display(activityLabel), 15, MUTED));
        }
        gap(target, 18);
        boolean range=ClimateModel.isRange(state);
        if (range) {
            stepper(activity, target, a, "target_temp_low", "Untere Zieltemperatur", unit, host);
            gap(target, 16);
            stepper(activity, target, a, "target_temp_high", "Obere Zieltemperatur", unit, host);
        } else if (HaCommands.feature(a, 1)) stepper(activity, target, a, "temperature", "Zieltemperatur", unit, host);
        options(activity, target, "Betriebsart", "set_hvac_mode", "hvac_mode", a.optJSONArray("hvac_modes"), state.optString("state"),
                host);
        options(activity, target, "Komfortprofil", "set_preset_mode", "preset_mode", a.optJSONArray("preset_modes"),
                a.optString("preset_mode"), host);
        options(activity, target, "Lüftermodus", "set_fan_mode", "fan_mode", a.optJSONArray("fan_modes"), a.optString("fan_mode"), host);
    }

    private static void stepper(Activity activity, LinearLayout target, JSONObject a, String key, String label, String unit, Host host) {
        target.addView(text(activity, label, 14, MUTED));
        gap(target, 8);
        LinearLayout line=row(activity);
        for (int direction:new int[]{-1, 0, 1}) {
            if (direction==0) {
                TextView value=text(activity, SensorPresentation.decimal(a.optDouble(key, Double.NaN), 2)+(unit.isEmpty()?"":" "+unit), 34,
                        TEXT);
                value.setGravity(Gravity.CENTER);
                line.addView(value, new LinearLayout.LayoutParams(0, dp(activity, 80), 1));
            } else {
                JSONObject payload=ClimateModel.adjusted(a, key, direction);
                TextView b=button(activity, direction<0?"−":"+", ()->host.send("set_temperature", payload));
                b.setContentDescription(label+(direction<0?" senken":" erhöhen"));
                boolean enabled=ClimateModel.target(a, payload)&&host.can("set_temperature", payload)&&!host.busy();
                b.setEnabled(enabled);
                b.setAlpha(enabled?1:.35f);
                line.addView(b, new LinearLayout.LayoutParams(dp(activity, 80), dp(activity, 80)));
            }
        }
        target.addView(line);
        if (!Double.isFinite(a.optDouble(key, Double.NaN))) target.addView(text(activity, "Zielwert noch nicht gemeldet", 13, MUTED));
    }

    static void fan(Activity activity, LinearLayout target, JSONObject state, Host host) {
        JSONObject a=HaCommands.attrs(state);
        LinearLayout power=row(activity);
        action(power, "Einschalten", "turn_on", new JSONObject(), host);
        action(power, "Ausschalten", "turn_off", new JSONObject(), host);
        target.addView(power);
        if (HaCommands.feature(a, 1)) {
            gap(target, 18);
            double value=a.optDouble("percentage", Double.NaN), step=a.optDouble("percentage_step", 1);
            TextView speedLabel=text(activity,
                    "Geschwindigkeit · "+(Double.isFinite(value)?SensorPresentation.decimal(value, 1)+" %":"Unbekannt"), 25, TEXT);
            target.addView(speedLabel);
            if (Double.isFinite(step)&&step>0&&step<=100) {
                SeekBar slider=new SeekBar(activity);
                slider.setMax((int) Math.ceil(100/step));
                slider.setProgress(Double.isFinite(value)?(int) Math.round(value/step):0);
                slider.setContentDescription("Lüftergeschwindigkeit");
                slider.setEnabled(Double.isFinite(value)&&!host.busy()&&host.can("set_percentage", data("percentage", value)));
                target.addView(slider, new LinearLayout.LayoutParams(-1, dp(activity, 72)));
                final boolean[] cancelled={false};
                slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    public void onStartTrackingTouch(SeekBar b) {
                        host.modal(true);
                    }
                    public void onProgressChanged(SeekBar b, int n, boolean user) {
                        if (user) speedLabel.setText("Geschwindigkeit · "+SensorPresentation.decimal(Math.min(100, n*step), 1)+" %");
                    }
                    public void onStopTrackingTouch(SeekBar b) {
                        host.modal(false);
                        if (!cancelled[0]) host.send("set_percentage", data("percentage", Math.min(100, b.getProgress()*step)));
                    }
                });
                slider.setOnTouchListener((v, e)->{
                    if (e.getActionMasked()==android.view.MotionEvent.ACTION_DOWN) cancelled[0]=false;
                    if (e.getActionMasked()==android.view.MotionEvent.ACTION_CANCEL) {
                        cancelled[0]=true;
                        host.modal(false);
                    }
                    return false;
                });
            }
        }
        options(activity, target, "Komfortprofil", "set_preset_mode", "preset_mode", a.optJSONArray("preset_modes"),
                a.optString("preset_mode"), host);
        if (a.opt("oscillating") instanceof Boolean) action(target, a.optBoolean("oscillating")?"Schwenken stoppen":"Schwenken starten",
                "oscillate", data("oscillating", !a.optBoolean("oscillating")), host);
        options(activity, target, "Drehrichtung", "set_direction", "direction", new JSONArray().put("forward").put("reverse"),
                a.optString("direction"), host);
    }
}
