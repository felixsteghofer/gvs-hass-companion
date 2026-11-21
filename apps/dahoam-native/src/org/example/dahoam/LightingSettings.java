package org.example.dahoam;

import android.app.*;
import android.graphics.Color;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;

/** Local lighting editor; drafts do not change hardware before Save. */
final class LightingSettings {
    interface Host {
        LightingPrefs prefs();
        boolean save(JSONObject value);
        void modal(boolean value);
    }

    static void append(Activity activity, LinearLayout target, Host host, int[] preview, String status) {
        LinearLayout box=card(activity);
        box.addView(text(activity, "Tasten-LEDs & Ambientlicht", 22, TEXT));
        box.addView(text(activity, status, 14, MUTED));
        gap(box, 12);
        LinearLayout colors=row(activity);
        for (int i=0;i<6;i++) {
            String label=i<4?physicalButtonLabel(i+1):"Ambient "+(i-3);
            TextView swatch=text(activity, label, 14, TEXT);
            swatch.setGravity(17);
            swatch.setPadding(0, dp(activity, 12), 0, dp(activity, 12));
            swatch.setBackground(outline(0xff000000|preview[i], dp(activity, 8)));
            swatch.setTextColor(Color.WHITE);
            swatch.setContentDescription(label+" · #"+String.format(java.util.Locale.ROOT, "%06X",
                    preview[i]));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0, dp(activity, 56), 1);
            size.rightMargin=dp(activity, 4);
            colors.addView(swatch, size);
        }
        box.addView(colors);
        gap(box, 12);

        box.addView(button(activity, "LED-Beleuchtung einrichten", ()->edit(activity, host)));
        target.addView(box);
        gap(target, 16);
    }

    private static CheckBox check(Activity a, LinearLayout box, String title, boolean value) {
        CheckBox c=new CheckBox(a);
        c.setText(title);
        c.setTextColor(TEXT);
        c.setTextSize(17);
        c.setMinHeight(dp(a, 56));
        c.setChecked(value);
        box.addView(c);
        return c;
    }

    private static EditText number(Activity a, LinearLayout box, String title, int value) {
        box.addView(text(a, title, 13, MUTED));
        EditText field=new EditText(a);
        field.setText(Integer.toString(value));
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        styleSettingsField(field);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setContentDescription(title);
        gap(box, 12);
        return field;
    }

    private static void color(Activity a, LinearLayout box, String title, int initial, java.util.function.IntConsumer save) {
        final int[] value={initial};
        TextView pick=button(a, title+" · #"+String.format(java.util.Locale.ROOT, "%06X", initial), ()->{});
        pick.setOnClickListener(v->{
            ColorPicker wheel=new ColorPicker(a, 0xff000000|value[0]);
            new AlertDialog.Builder(a).setTitle(title).setView(wheel).setPositiveButton("Übernehmen", (d, w)->{
                value[0]=wheel.color()&0xffffff;
                save.accept(value[0]);
                pick.setText(title+" · #"+String.format(java.util.Locale.ROOT, "%06X", value[0]));
            }).setNeutralButton("Schwarz", (d, w)->{
                value[0]=0;
                save.accept(0);
                pick.setText(title+" · #000000");
            }).setNegativeButton("Abbrechen", null).show();
        });
        box.addView(pick);
    }

    private static void edit(Activity a, Host host) {
        LightingPrefs prefs=host.prefs();
        LinearLayout form=column(a);
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        form.setPadding(dp(a, 24), dp(a, 16), dp(a, 24), dp(a, 24));
        CheckBox indicators=check(a, form, "Standardbeleuchtung der Tasten", prefs.indicators),
                ambient=check(a, form, "Standardbeleuchtung des Lichtrings", prefs.ambient);
        form.addView(text(a,
                "Direkte Lichtsteuerung in Home Assistant hat Vorrang.",
                13, MUTED));
        CheckBox follow=check(a, form, "Tastenfarbe folgt dem Gerätezustand", prefs.follow);
        form.addView(text(a,
                "Bei aktiver Standardbeleuchtung zeigt die Tastenfarbe den Zustand des zugeordneten Geräts.",
                13, MUTED));
        gap(form, 12);
        EditText normal=number(a, form, "Helligkeit tagsüber (%)", prefs.brightness),
                standby=number(a, form, "Helligkeit bei dunklem Display (%)", prefs.standbyBrightness);
        CheckBox night=check(a, form, "Nachthelligkeit verwenden", prefs.night);
        EditText dim=number(a, form, "Helligkeit nachts (%)", prefs.nightBrightness),
                start=number(a, form, "Nacht ab Stunde (0–23)", prefs.nightStart),
                end=number(a, form, "Nacht bis Stunde (0–23)", prefs.nightEnd);
        form.addView(text(a,
                "Gleiche Start- und Endstunde: ganztägig Nachthelligkeit. Bei dunklem Display gilt die niedrigere Helligkeit.", 13, MUTED));
        gap(form, 12);
        int[] rgb=new int[7];
        for (int i=0;i<4;i++) {
            final int at=i;
            rgb[i]=prefs.color(i+1);
            color(a, form, physicalButtonLabel(i+1)+" · aktiv / fest", rgb[i], v->rgb[at]=v);
        }
        rgb[4]=prefs.offColor;
        rgb[5]=prefs.unknownColor;
        rgb[6]=prefs.ambientColor;
        color(a, form, "Gerät ausgeschaltet", rgb[4], v->rgb[4]=v);
        color(a, form, "Gerätezustand unbekannt", rgb[5], v->rgb[5]=v);
        color(a, form, "Ambientlicht", rgb[6], v->rgb[6]=v);
        ScrollView scroll=new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("LED-Beleuchtung").setView(scroll).setPositiveButton("Speichern", null)
                .setNegativeButton("Abbrechen", null).create();
        host.modal(true);
        dialog.getWindow()
                .setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(d->host.modal(false));
        dialog.setOnShowListener(d->{
            dialog.getWindow().setLayout(dp(a, 620), -2);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try {
                    JSONObject next=new JSONObject(prefs.data.toString());
                    JSONArray buttons=new JSONArray();
                    for (int i=0;i<4;i++) buttons.put(rgb[i]);
                    next.put("indicators", indicators.isChecked()).put("ambient", ambient.isChecked())
                            .put("follow_state", follow.isChecked()).put("night", night.isChecked())
                            .put("brightness", Integer.parseInt(normal.getText().toString()))
                            .put("standby_brightness", Integer.parseInt(standby.getText().toString()))
                            .put("night_brightness", Integer.parseInt(dim.getText().toString()))
                            .put("night_start", Integer.parseInt(start.getText().toString()))
                            .put("night_end", Integer.parseInt(end.getText().toString())).put("button_colors", buttons)
                            .put("off_color", rgb[4]).put("unknown_color", rgb[5]).put("ambient_color", rgb[6]);
                    LightingPrefs.validate(next);
                    if (host.save(next)) dialog.dismiss();
                } catch (Exception invalid) {
                    Feedback.show(a, "Helligkeit: 0–100, Stunden: 0–23");
                }
            });
        });
        dialog.show();
    }
}
