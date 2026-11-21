package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.JSONObject;
import java.util.Locale;

/** Lightweight native illustrations: no bitmap allocations, animations or WebViews. */
final class DeviceVisuals extends View {
    private final String domain;
    private final JSONObject attributes;
    private final String state;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    DeviceVisuals(Context c, String domain, JSONObject attributes, String state) {
        super(c);
        this.domain=domain;
        this.attributes=attributes;
        this.state=state;
        setMinimumHeight(Widgets.dp(c, 240));
        setContentDescription(description());
    }

    private String description() {
        if (domain.equals("cover")) return "Öffnung: "+number(attributes.optDouble("current_position",
                Double.NaN))+" Prozent · Lamellen: "+number(attributes.optDouble("current_tilt_position", Double.NaN))+" Prozent";
        return "Ist: "+number(attributes.optDouble("current_temperature",
                Double.NaN))+" Grad · Soll: "+number(attributes.optDouble("temperature", Double.NaN))+" Grad";
    }

    private String number(double n) {
        return Double.isFinite(n)?String.format(Locale.GERMANY, "%.1f", n):"unbekannt";
    }

    private void line(Canvas c, float x, float y, float xx, float yy, int color, float width) {
        paint.setColor(color);
        paint.setStrokeWidth(width);
        paint.setStyle(Paint.Style.STROKE);
        c.drawLine(x, y, xx, yy, paint);
    }

    private void label(Canvas c, String value, float x, float y, float size, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(Widgets.dp(getContext(), size));
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(value, x, y, paint);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w=getWidth(), h=getHeight(), cx=w/2;
        if (domain.equals("cover")) {
            float left=w*.22f, right=w*.78f, top=Widgets.dp(getContext(), 16), bottom=h-Widgets.dp(getContext(), 56);
            double position=attributes.optDouble("current_position", Double.NaN), tilt=attributes.optDouble("current_tilt_position", 50);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((Widgets.BLUE&0xffffff)|0x10000000);
            c.drawRect(left, top, right, bottom, paint);
            paint.setColor(Widgets.BLUE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Widgets.dp(getContext(), 3));
            c.drawRoundRect(left, top, right, bottom, 8, 8, paint);
            if (Double.isFinite(position)) {
                float covered=top+(bottom-top)*(1-(float) Math.max(0, Math.min(100, position))/100);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((Widgets.BLUE&0xffffff)|0x50000000);
                c.drawRect(left+3, top+3, right-3, covered, paint);
                float step=Widgets.dp(getContext(), 15), slant=Widgets.dp(getContext(), 4)*(float)(Math.max(0, Math.min(100, tilt))/50-1);
                for (float y=top+step;y<covered;y+=step) line(c, left+4, y-slant, right-4, y+slant, Widgets.BLUE,
                        Widgets.dp(getContext(), 2));
                label(c, Math.round(position)+" % geöffnet", cx, h-Widgets.dp(getContext(), 16), 22, Widgets.TEXT);
            } else label(c, "Position unbekannt", cx, h-Widgets.dp(getContext(), 16), 20, Widgets.MUTED);
        } else if (domain.equals("climate")) {
            float radius=Math.min(w*.36f, h*.35f), cy=h*.47f;
            RectF arc=new RectF(cx-radius, cy-radius, cx+radius, cy+radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Widgets.dp(getContext(), 12));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Widgets.LINE);
            c.drawArc(arc, 135, 270, false, paint);
            double target=attributes.optDouble("temperature", Double.NaN), min=attributes.optDouble("min_temp", 7),
                    max=attributes.optDouble("max_temp", 35);
            if (Double.isFinite(target)&&max>min) {
                paint.setColor(state.equals("heat")?Widgets.AMBER:Widgets.CYAN);
                c.drawArc(arc, 135, (float)(270*Math.max(0, Math.min(1, (target-min)/(max-min)))), false, paint);
            }
            label(c, Double.isFinite(target)?String.format(Locale.GERMANY, "%.1f°", target):"—", cx, cy+Widgets.dp(getContext(), 18), 48,
                    Widgets.TEXT);
            label(c, "Solltemperatur", cx, cy-Widgets.dp(getContext(), 34), 17, Widgets.MUTED);
            label(c, "Ist: "+number(attributes.optDouble("current_temperature", Double.NaN))+" °C", cx, h-Widgets.dp(getContext(), 12), 20,
                    Widgets.MUTED);
        }
    }
}
