package org.example.dahoam;

import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import static org.example.dahoam.Widgets.*;

/** Uniform dashboard tile. Only explicit primary actions consume taps. */
final class CompactDeviceCard extends LinearLayout {
    final LinearLayout header, actions;
    private final TextView value;
    final FrameLayout editSlot;
    private final boolean spacious;
    CompactDeviceCard(Context c, String name, String icon, String status, int tint, Runnable details, boolean spacious) {
        super(c);
        this.spacious=spacious;
        setOrientation(VERTICAL);
        int padding=dp(c, spacious?14:12);
        setPadding(padding, padding, padding, padding);
        setBackground(outline(PANEL, dp(c, 16)));
        setMinimumHeight(dp(c, spacious?200:160));
        setOnClickListener(v->details.run());
        header=row(c);
        header.addView(Icons.view(c, icon, tint, spacious?38:26, false),
                new LinearLayout.LayoutParams(dp(c, spacious?44:32), dp(c, spacious?44:32)));
        TextView title=text(c, name, spacious?21:15, TEXT);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(0, -2, 1);
        label.leftMargin=dp(c, spacious?12:6);
        header.addView(title, label);
        editSlot=new FrameLayout(c);
        if (spacious) editSlot.setVisibility(GONE);
        header.addView(editSlot, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        addView(header, new LinearLayout.LayoutParams(-1, dp(c, spacious?56:48)));
        gap(this, spacious?8:4);
        value=text(c, status, spacious?17:14, MUTED);
        value.setMaxLines(spacious?2:1);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setGravity(Gravity.CENTER_VERTICAL);
        addView(value, new LinearLayout.LayoutParams(-1, dp(c, spacious?48:28)));
        gap(this, 8);
        if (spacious) addView(new View(c), new LinearLayout.LayoutParams(1, 0, 1));
        actions=row(c);
        addView(actions, new LinearLayout.LayoutParams(-1, dp(c, spacious?64:48)));
    }

    /** Slim position bar under the status, e.g. how far a blind is open (0–1). */
    void bar(double fraction) {
        if (!Double.isFinite(fraction)) return;
        Context c=getContext();
        FrameLayout track=new FrameLayout(c);
        track.setBackground(bg(LINE, dp(c, 3)));
        View fill=new View(c);
        fill.setBackground(bg(BLUE, dp(c, 3)));
        track.addView(fill, new FrameLayout.LayoutParams(0, -1));
        track.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob)->{
            int width=(int) Math.round((r-l)*Math.max(0, Math.min(1, fraction)));
            if (fill.getLayoutParams().width!=width) {
                fill.getLayoutParams().width=width;
                fill.post(fill::requestLayout);
            }
        });
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1, dp(c, 6));
        p.bottomMargin=dp(c, 6);
        addView(track, indexOfChild(value)+1, p);
    }

    View action(String icon, String label, boolean enabled, boolean active, Runnable send) {
        Context c=getContext();
        FrameLayout touch=new FrameLayout(c);
        if (icon.startsWith("text:")) {
            TextView word=text(c, icon.substring(5), spacious?17:15, active?0xffffffff:CYAN);
            touch.addView(word, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        } else touch.addView(Icons.view(c, icon, active?0xffffffff:CYAN, spacious?32:25, false),
                new FrameLayout.LayoutParams(dp(c, spacious?32:25), dp(c, spacious?32:25), Gravity.CENTER));
        touch.setContentDescription(label);
        touch.setTooltipText(label);
        touch.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), bg(active?CYAN:NAV, dp(c, 12)), null));
        touch.setEnabled(enabled);
        touch.setAlpha(enabled?1:.35f);
        touch.setOnClickListener(v->send.run());
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0, -1, 1);
        if (actions.getChildCount()>0) size.leftMargin=dp(c, 6);
        actions.addView(touch, size);
        return touch;
    }
}
