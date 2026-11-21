package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Native line/bar chart; bounded paths, no per-point View tree or animation. */
final class ChartView extends View {
    private ChartData data;
    private boolean bars;
    private final Paint paint=new Paint(3);
    private final Path path=new Path();
    private float cursor=-1;
    ChartView(Context c, boolean bars) {
        super(c);
        this.bars=bars;
        setMinimumHeight(Widgets.dp(c, 220));
        setContentDescription("Verlaufsdiagramm · Noch keine Daten");
    }

    void data(ChartData data) {
        this.data=data;
        setContentDescription("Verlaufsdiagramm · "+data.series.size()+" Datenreihen. Berühren zeigt einen Zeitpunkt.");
        invalidate();
    }

    private int color(int index) {
        int[] colors={Widgets.CYAN, Widgets.AMBER, Widgets.GREEN, Widgets.BLUE, 0xffbe83dd, 0xffed8585};
        return colors[index%colors.length];
    }

    private void text(Canvas c, String s, float x, float y, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(Widgets.dp(getContext(), 16));
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(s, x, y, paint);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (data==null||!data.hasValues()) {
            text(canvas, "Noch keine historischen Daten", 16, getHeight()/2, Widgets.MUTED);
            return;
        }
        double min=Double.POSITIVE_INFINITY, max=Double.NEGATIVE_INFINITY;
        long first=Long.MAX_VALUE, last=0;
        for (ChartData.Series series:data.series) for (ChartData.Point p:series.points) {
            first=Math.min(first, p.time);
            last=Math.max(last, p.time);
            if (Double.isFinite(p.value)) {
                min=Math.min(min, p.value);
                max=Math.max(max, p.value);
            }
        }
        if (!Double.isFinite(min)) {
            text(canvas, "Keine gültigen Messwerte", 16, getHeight()/2, Widgets.MUTED);
            return;
        }
        if (bars) min=Math.min(0, min);
        if (max==min) {
            max+=1;
            min-=1;
        }
        if (last==first) last+=1;
        float left=Widgets.dp(getContext(), 72), right=getWidth()-Widgets.dp(getContext(), 18), top=Widgets.dp(getContext(), 20),
                bottom=getHeight()-Widgets.dp(getContext(), 42);
        double range=max-min;
        for (int n=0;n<4;n++) {
            float y=top+(bottom-top)*n/3;
            paint.setColor(Widgets.LINE);
            paint.setStrokeWidth(1);
            canvas.drawLine(left, y, right, y, paint);
            text(canvas, String.format(Locale.GERMANY, "%.1f", max-range*n/3), 0, y+5, Widgets.MUTED);
        }
        int index=0;
        for (ChartData.Series series:data.series) {
            path.reset();
            boolean started=false;
            paint.setColor(color(index++));
            paint.setStrokeWidth(Widgets.dp(getContext(), 2.5f));
            paint.setStyle(Paint.Style.STROKE);
            float barWidth=Math.max(2, Math.min(20, (right-left)/Math.max(1, series.points.size())*.65f));
            for (ChartData.Point p:series.points) {
                if (!Double.isFinite(p.value)) {
                    started=false;
                    continue;
                }
                float x=left+(float)((double)(p.time-first)/(last-first))*(right-left), y=bottom-(float)((p.value-min)/range)*(bottom-top);
                if (bars) {
                    paint.setStyle(Paint.Style.FILL);
                    float zero=bottom-(float)((0-min)/range)*(bottom-top);
                    canvas.drawRect(x-barWidth/2, Math.min(y, zero), x+barWidth/2, Math.max(y, zero), paint);
                } else {
                    if (!started) {
                        path.moveTo(x, y);
                        paint.setStyle(Paint.Style.FILL);
                        canvas.drawCircle(x, y, Widgets.dp(getContext(), 3), paint);
                        paint.setStyle(Paint.Style.STROKE);
                        started=true;
                    } else path.lineTo(x, y);
                }
            }
            if (!bars) canvas.drawPath(path, paint);
        }
        DateTimeFormatter format=DateTimeFormatter.ofPattern(last-first>86400000?"dd.MM.":"HH:mm").withZone(ZoneId.systemDefault());
        text(canvas, format.format(Instant.ofEpochMilli(first)), left, getHeight()-8, Widgets.MUTED);
        text(canvas, format.format(Instant.ofEpochMilli(last)), Math.max(left, right-65), getHeight()-8, Widgets.MUTED);
        if (cursor>=left&&cursor<=right) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(Widgets.TEXT);
            paint.setStrokeWidth(1);
            canvas.drawLine(cursor, top, cursor, bottom, paint);
            long selected=first+(long)((cursor-left)/(right-left)*(last-first));
            String value=format.format(Instant.ofEpochMilli(selected));
            for (ChartData.Series series:data.series) {
                ChartData.Point nearest=null;
                for (ChartData.Point p:series.points) if (nearest==null
                        ||Math.abs(p.time-selected)<Math.abs(nearest.time-selected)) nearest=p;
                if (nearest!=null&&Double.isFinite(nearest.value)) value+=" · "+String.format(Locale.GERMANY, "%.1f", nearest.value);
                if (value.length()>75) break;
            }
            text(canvas, value, left, 16, Widgets.TEXT);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked()==MotionEvent.ACTION_DOWN||e.getActionMasked()==MotionEvent.ACTION_MOVE) {
            cursor=e.getX();
            invalidate();
            return true;
        }
        if (e.getActionMasked()==MotionEvent.ACTION_UP) {
            performClick();
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
