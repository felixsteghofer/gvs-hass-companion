package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static org.example.dahoam.Widgets.*;

/**
 * Blind/shutter controls shared by HA and KNX covers: a drawn window that shows position and
 * slat angle and can be dragged to a position, large open/stop/close buttons and quick
 * positions. Values are "% open" (100 = fully open); each source converts them for itself.
 */
final class CoverPanel extends LinearLayout {
    interface Host {
        boolean enabled();
        boolean stopEnabled();
        void open();
        void stop();
        void close();
        boolean canPosition();
        void position(int opening);
        boolean canTilt();
        void tilt(int opening);
    }

    private final Host host;
    private final Window window;
    private final TextView status;

    CoverPanel(Context c, double opening, double tilt, String motion, boolean garage, Host host) {
        super(c);
        this.host=host;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.TOP);
        window=new Window(c, opening, tilt, garage);
        LayoutParams wp=new LayoutParams(dp(c, 240), dp(c, 300));
        addView(window, wp);
        LinearLayout side=column(c);
        LayoutParams sp=new LayoutParams(0, -2, 1);
        sp.leftMargin=dp(c, 24);
        addView(side, sp);
        status=text(c, CoverCommands.status(opening, motion), 28, TEXT);
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        side.addView(status);
        if (host.canPosition()) {
            gap(side, 4);
            side.addView(text(c, "Fenster antippen oder ziehen, um die Position zu wählen", 12, MUTED));
        }
        gap(side, 16);
        LinearLayout buttons=row(c);
        buttons.addView(big(c, "up", "Öffnen", host.enabled(), host::open), weight(c, 0));
        buttons.addView(big(c, "stop", "Stopp", host.stopEnabled(), host::stop), weight(c, 8));
        buttons.addView(big(c, "down", "Schließen", host.enabled(), host::close), weight(c, 8));
        side.addView(buttons);
        if (host.canPosition()) {
            settingsLabel(side, "Position");
            LinearLayout presets=row(c);
            int[][] values={{100, 0}, {75, 0}, {50, 0}, {25, 0}, {0, 0}};
            for (int[] v:values) presets.addView(chip(c, v[0]==100?"Offen":v[0]==0?"Zu":v[0]+" %",
                    Double.isFinite(opening)&&Math.round(opening)==v[0], ()->host.position(v[0])));
            side.addView(presets);
        }
        if (host.canTilt()) {
            settingsLabel(side, "Lamellen"+(Double.isFinite(tilt)?" · "+Math.round(tilt)+" % offen":""));
            LinearLayout presets=row(c);
            int[] values={100, 50, 0};
            String[] labels={"Waagrecht", "Halb", "Geschlossen"};
            for (int i=0;i<values.length;i++) {
                int v=values[i];
                presets.addView(chip(c, labels[i], Double.isFinite(tilt)&&Math.round(tilt)==v, ()->host.tilt(v)));
            }
            side.addView(presets);
        }
        window.setEnabled(host.canPosition()&&host.enabled());
    }

    private static LayoutParams weight(Context c, int left) {
        LayoutParams p=new LayoutParams(0, dp(c, 72), 1);
        p.leftMargin=dp(c, left);
        return p;
    }

    private static View big(Context c, String icon, String label, boolean enabled, Runnable action) {
        LinearLayout b=column(c);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7),
                bg(NAV, dp(c, 14)), null));
        View i=Icons.view(c, icon, CYAN, 28, false);
        ((LinearLayout.LayoutParams) i.getLayoutParams()).gravity=Gravity.CENTER_HORIZONTAL;
        b.addView(i);
        TextView t=text(c, label, 13, TEXT);
        t.setGravity(Gravity.CENTER);
        b.addView(t, new LinearLayout.LayoutParams(-2, -2));
        b.setContentDescription(label);
        b.setEnabled(enabled);
        b.setAlpha(enabled?1:.35f);
        b.setOnClickListener(v->action.run());
        return b;
    }

    private static TextView chip(Context c, String label, boolean active, Runnable action) {
        TextView chip=button(c, label, action);
        chip.setMinHeight(dp(c, 48));
        chip.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        if (active) {
            chip.setTextColor(CYAN);
            chip.setBackground(bg(NAV, dp(c, 12)));
        }
        chip.setContentDescription(label+(active?", aktuell":""));
        return chip;
    }

    /** Window with headbox and slats; a drag previews the position and sends it on release. */
    private final class Window extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean garage;
        private final double tilt;
        private double opening, preview=Double.NaN;

        Window(Context c, double opening, double tilt, boolean garage) {
            super(c);
            this.opening=opening;
            this.tilt=tilt;
            this.garage=garage;
            setContentDescription("Beschattung: "+CoverCommands.status(opening, ""));
        }

        private float top() {
            return dp(getContext(), 22);
        }

        private float bottom() {
            return getHeight()-dp(getContext(), 30);
        }

        private double openingAt(float y) {
            float t=top(), b=bottom();
            double closed=(y-t)/(b-t);
            return Math.round(Math.max(0, Math.min(1, 1-closed))*20)*5; // 5 % steps
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                case MotionEvent.ACTION_MOVE:
                    preview=openingAt(e.getY());
                    status.setText(CoverCommands.status(preview, ""));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    double target=openingAt(e.getY());
                    preview=Double.NaN;
                    opening=target;
                    invalidate();
                    host.position((int) target);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    preview=Double.NaN;
                    invalidate();
                    return true;
            }
            return false;
        }

        @Override protected void onDraw(Canvas c) {
            float w=getWidth(), left=dp(getContext(), 18), right=w-dp(getContext(), 18), t=top(), b=bottom();
            float radius=dp(getContext(), 10);
            // Glass and frame.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark?0xff22384a:0xffe6f2f8);
            c.drawRoundRect(left, t, right, b, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 3));
            paint.setColor(LINE);
            if (!garage) c.drawLine((left+right)/2, t, (left+right)/2, b, paint);
            double shown=Double.isFinite(preview)?preview:opening;
            if (Double.isFinite(shown)) {
                float edge=t+(b-t)*(float)(1-Math.max(0, Math.min(100, shown))/100);
                float pitch=dp(getContext(), garage?22:12);
                // Slats look thinner the more they are tilted open (100 = horizontal, light passes).
                double angle=Double.isFinite(tilt)?tilt:0;
                float thickness=garage?pitch-dp(getContext(), 3):Math.max(dp(getContext(), 2.5f), pitch*(float)(1-angle/100*.75));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Double.isFinite(preview)?CYAN:BLUE);
                for (float y=t;y<edge-1;y+=pitch) {
                    float h=Math.min(thickness, edge-y);
                    c.drawRoundRect(left+dp(getContext(), 4), y, right-dp(getContext(), 4), y+h, dp(getContext(), 2), dp(getContext(), 2), paint);
                }
                if (edge>t) {
                    paint.setColor(Double.isFinite(preview)?CYAN:TEXT);
                    c.drawRect(left+dp(getContext(), 2), edge-dp(getContext(), 3), right-dp(getContext(), 2), edge, paint);
                }
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 3));
            paint.setColor(MUTED);
            c.drawRoundRect(left, t, right, b, radius, radius, paint);
            // Headbox.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(MUTED);
            c.drawRoundRect(left-dp(getContext(), 6), t-dp(getContext(), 14), right+dp(getContext(), 6), t+dp(getContext(), 2),
                    dp(getContext(), 6), dp(getContext(), 6), paint);
            // Sill label.
            paint.setColor(MUTED);
            paint.setTextSize(dp(getContext(), 14));
            paint.setTextAlign(Paint.Align.CENTER);
            String label=Double.isFinite(shown)?String.format(Locale.GERMANY, "%d %% offen", Math.round(shown)):"unbekannt";
            c.drawText(label, w/2, getHeight()-dp(getContext(), 6), paint);
        }
    }
}
