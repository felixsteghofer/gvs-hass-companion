package org.example.dahoam;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/** Presentation for HA-owned lighting cards; commands remain with the host. */
final class RoomLightingViews {
    interface Host {
        void send(String action, Double value);
        void repeat(View view, String action);
        void interacting(boolean active);
        void refresh();
        String room(String area);
    }

    /** Offline state when the card runs on local KNX routes; null while HA serves the card. */
    static final class Local {
        final String power;
        final boolean on, off, dim;
        Local(String power, boolean on, boolean off, boolean dim) {
            this.power=power;
            this.on=on;
            this.off=off;
            this.dim=dim;
        }
    }

    static LinearLayout section(Context c, String title) {
        LinearLayout result=column(c);
        result.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        result.setBackground(bg(BG, dp(c, 18)));
        TextView label=text(c, title, 16, TEXT);
        label.setTypeface(Typeface.create("sans-serif-medium", 0));
        result.addView(label);
        gap(result, 8);
        return result;
    }

    static View control(Context c, String icon, String label, boolean filled, boolean enabled, Runnable action) {
        LinearLayout b=column(c);
        b.setGravity(Gravity.CENTER);
        LinearLayout inner=row(c);
        int ink=filled?0xffffffff:TEXT;
        inner.addView(Icons.view(c, icon, filled?ink:CYAN, 24, false), new LinearLayout.LayoutParams(dp(c, 28), dp(c, 28)));
        TextView text=text(c, label, 16, ink);
        LinearLayout.LayoutParams word=new LinearLayout.LayoutParams(-2, -2);
        word.leftMargin=dp(c, 10);
        inner.addView(text, word);
        b.addView(inner, new LinearLayout.LayoutParams(-2, -2));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22ffffff), filled?bg(CYAN, dp(c, 14)):outline(PANEL, dp(c, 14)), null));
        b.setMinimumHeight(dp(c, 56));
        b.setContentDescription(label);
        b.setEnabled(enabled);
        b.setAlpha(enabled?1:.35f);
        b.setOnClickListener(v->action.run());
        return b;
    }

    static void pair(Context c, LinearLayout parent, View first, View second) {
        LinearLayout line=row(c);
        LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(0, dp(c, 56), 1);
        a.rightMargin=dp(c, 10);
        line.addView(first, a);
        line.addView(second, new LinearLayout.LayoutParams(0, dp(c, 56), 1));
        parent.addView(line);
    }

    static LinearLayout details(Context c, JSONObject card, Map<String, JSONObject> states, boolean ready, Local local, Host host) {
        String power=local!=null?local.power:RoomLighting.power(card, states);
        boolean on=power.equals("on");
        LinearLayout outer=card(c);
        outer.setPadding(dp(c, 22), dp(c, 18), dp(c, 22), dp(c, 18));
        LinearLayout hero=row(c);
        FrameLayout emblem=new FrameLayout(c);
        emblem.setBackground(bg(NAV, dp(c, 18)));
        emblem.addView(Icons.view(c, "lamp", CYAN, 36, false), new FrameLayout.LayoutParams(dp(c, 36), dp(c, 36), Gravity.CENTER));
        hero.addView(emblem, new LinearLayout.LayoutParams(dp(c, 64), dp(c, 64)));
        LinearLayout titles=column(c);
        TextView title=text(c, card.optString("name"), 23, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", 0));
        titles.addView(title);
        gap(titles, 7);
        JSONArray areas=card.optJSONArray("areas");
        List<String> names=new ArrayList<>();
        for (int i=0;areas!=null&&i<areas.length();i++) names.add(host.room(areas.optString(i)));
        titles.addView(text(c, android.text.TextUtils.join(" · ", names), 13, MUTED));
        LinearLayout.LayoutParams titleSpace=new LinearLayout.LayoutParams(0, -2, 1);
        titleSpace.leftMargin=dp(c, 16);
        hero.addView(titles, titleSpace);
        outer.addView(hero);
        gap(outer, 20);
        LinearLayout controls=column(c);
        LinearLayout section=section(c, "Ein / Aus");
        if (local!=null&&power.equals("unknown")) {
            // Incomplete local feedback: offer both scenes instead of guessing a toggle direction.
            pair(c, section, control(c, "power", "Ein", false, local.on, ()->host.send("on", null)),
                    control(c, "power", "Aus", false, local.off, ()->host.send("off", null)));
        } else {
            Switch toggle=new Switch(c);
            toggle.setText(on?"Licht an":"Licht aus");
            toggle.setTextColor(TEXT);
            toggle.setTextSize(16);
            toggle.setTextOn("Ein");
            toggle.setTextOff("Aus");
            toggle.setShowText(false);
            toggle.setSwitchMinWidth(dp(c, 64));
            toggle.setSwitchPadding(dp(c, 16));
            toggle.setChecked(on);
            toggle.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}
            }, new int[]{CYAN, MUTED}));
            toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}
            }, new int[]{NAV, LINE}));
            toggle.setEnabled(local!=null?(on?local.off:local.on):ready&&!power.equals("unknown")
                    &&card.optBoolean(on?"scene_off_allowed":"scene_on_allowed"));
            toggle.setAlpha(toggle.isEnabled()?1:.35f);
            toggle.setContentDescription(on?"Licht ausschalten":"Licht einschalten");
            toggle.setOnCheckedChangeListener((button, checked)->{
                toggle.setEnabled(false);
                host.send(checked?"on":"off", null);
            });
            section.addView(toggle, new LinearLayout.LayoutParams(-1, dp(c, 56)));
        }
        controls.addView(section);
        gap(controls, 12);
        LinearLayout dim=section(c, "Helligkeit");
        boolean dimming=local!=null?local.dim&&!power.equals("off"):ready&&on;
        View darker=control(c, "down", "Dunkler", false, dimming, ()->host.send("darker", null)),
                brighter=control(c, "up", "Heller", false, dimming, ()->host.send("brighter", null));
        host.repeat(darker, "darker");
        host.repeat(brighter, "brighter");
        pair(c, dim, darker, brighter);
        gap(dim, 6);
        dim.addView(text(c, "Gedrückt halten · nur eingeschaltete Leuchten", 12, MUTED));
        controls.addView(dim);
        double[] bounds=local!=null?null:RoomLighting.temperatures(card, states);
        if (bounds!=null) {
            gap(controls, 12);
            LinearLayout temperature=section(c, "Farbtemperatur");
            double current=RoomLighting.temperature(card, states);
            TextView value=text(c, Double.isFinite(current)?Math.round(current)+" K":"Farbtemperatur wählen", 14, MUTED);
            temperature.addView(value);
            FrameLayout rail=new FrameLayout(c);
            SeekBar slider=new SeekBar(c);
            slider.setMax((int)(bounds[1]-bounds[0]));
            slider.setProgress(Double.isFinite(current)?(int) Math.max(0, Math.min(slider.getMax(), current-bounds[0])):slider.getMax()/2);
            slider.setProgressTintList(ColorStateList.valueOf(CYAN));
            slider.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
            slider.setThumbTintList(ColorStateList.valueOf(CYAN));
            slider.setEnabled(ready);
            rail.addView(slider, new FrameLayout.LayoutParams(-1, dp(c, 48)));
            temperature.addView(rail);
            LinearLayout labels=row(c);
            labels.addView(text(c, "Warm", 12, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
            TextView cool=text(c, "Kühl", 12, MUTED);
            cool.setGravity(Gravity.RIGHT);
            labels.addView(cool);
            temperature.addView(labels);
            final boolean[] cancelled={false}, changed={false};
            slider.setOnTouchListener((v, event)->{
                if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    cancelled[0]=false;
                    changed[0]=false;
                } else if (event.getActionMasked()==MotionEvent.ACTION_CANCEL) cancelled[0]=true;
                return false;
            });
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onStartTrackingTouch(SeekBar s) {
                    host.interacting(true);
                }
                public void onProgressChanged(SeekBar s, int n, boolean user) {
                    if (user) {
                        changed[0]=true;
                        value.setText((int)(bounds[0]+n)+" K");
                    }
                }
                public void onStopTrackingTouch(SeekBar s) {
                    host.interacting(false);
                    if (!cancelled[0]&&changed[0]) host.send("temperature", bounds[0]+s.getProgress());
                    else host.refresh();
                }
            });
            controls.addView(temperature);
        }
        outer.addView(controls);
        return outer;
    }
}
