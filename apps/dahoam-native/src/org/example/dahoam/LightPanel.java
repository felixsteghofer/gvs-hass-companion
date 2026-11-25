package org.example.dahoam;

import android.content.Context;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import static org.example.dahoam.Widgets.*;

/** Light controls shared by HA and KNX lights: an Aus|Ein switch and brightness presets. */
final class LightPanel {
    static final int[] PRESETS={10, 30, 50, 75, 100};

    interface Percent {
        void send(int percent);
    }

    /**
     * Large two-part switch. ``on`` is null while the state is unknown: nothing is highlighted
     * and both halves stay usable, so the light can always be switched.
     */
    static View power(Context c, Boolean on, boolean enabled, Runnable turnOn, Runnable turnOff) {
        return power(c, on, enabled, turnOn, turnOff, true);
    }

    /** ``light`` false: the same switch for sockets, helpers and other on/off devices (power icon, neutral wording). */
    static View power(Context c, Boolean on, boolean enabled, Runnable turnOn, Runnable turnOff, boolean light) {
        LinearLayout box=row(c);
        box.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
        box.setBackground(outline(PANEL, dp(c, 18)));
        String noun=light?"Licht":"Gerät";
        box.addView(half(c, "Aus", "power", Boolean.FALSE.equals(on), MUTED, enabled, turnOff, noun), new LinearLayout.LayoutParams(0, dp(c, 64), 1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0, dp(c, 64), 1);
        right.leftMargin=dp(c, 6);
        box.addView(half(c, "Ein", light?"lamp":"power", Boolean.TRUE.equals(on), light?AMBER:CYAN, enabled, turnOn, noun), right);
        box.setContentDescription(on==null?noun+", Zustand unbekannt":on?noun+" ist an":noun+" ist aus");
        return box;
    }

    private static View half(Context c, String label, String icon, boolean active, int accent, boolean enabled, Runnable action,
            String noun) {
        LinearLayout h=row(c);
        h.setGravity(Gravity.CENTER);
        h.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7),
                bg(active?(accent&0x00ffffff)|(dark?0x55000000:0x33000000):0x00000000, dp(c, 14)), bg(0xffffffff, dp(c, 14))));
        h.addView(Icons.view(c, icon, active?accent:MUTED, 24, false));
        TextView t=text(c, label, 17, active?TEXT:MUTED);
        if (active) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin=dp(c, 10);
        h.addView(t, tp);
        h.setContentDescription(noun+(label.equals("Ein")?" einschalten":" ausschalten"));
        h.setEnabled(enabled);
        h.setAlpha(enabled?1:.4f);
        h.setOnClickListener(v->action.run());
        return h;
    }

    /** Brightness shortcuts; ``current`` (0–100 or NaN) highlights the matching preset. */
    static View presets(Context c, double current, boolean enabled, Percent send) {
        LinearLayout line=row(c);
        for (int p:PRESETS) {
            boolean active=Double.isFinite(current)&&Math.round(current)==p;
            TextView chip=button(c, p+" %", ()->send.send(p));
            chip.setMinHeight(dp(c, 48));
            chip.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
            if (active) {
                chip.setTextColor(AMBER);
                chip.setBackground(bg((AMBER&0x00ffffff)|0x22000000, dp(c, 12)));
            }
            chip.setEnabled(enabled);
            chip.setAlpha(enabled?1:.4f);
            chip.setContentDescription("Helligkeit "+p+" Prozent"+(active?", aktuell":""));
            line.addView(chip);
        }
        return line;
    }
}
