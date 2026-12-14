package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/** Full-screen idle surface. No calendar data is written to storage. */
final class AmbientView extends View {
    private final Ha ha;
    private final Supplier<LocalDateTime> panelTime;
    private final TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface light=Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface medium=Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private CalendarModel model;
    private String source="";
    private long nextRead, expires;
    private LocalDateTime now;
    private boolean loading, failed;
    private final Runnable tick=this::refresh;

    AmbientView(Context context, Ha ha, Supplier<LocalDateTime> panelTime) {
        super(context);
        this.ha=ha;
        this.panelTime=panelTime;
        setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BL_TR,
                new int[]{0xff173339,0xff0b1115,0xff0b1115}));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private void refresh() {
        removeCallbacks(tick);
        if (!isAttachedToWindow()) return;
        long elapsed=SystemClock.elapsedRealtime();
        ZoneId zone=ha.clockZone();
        now=LocalDateTime.now(zone==null?ZoneId.systemDefault():zone).withSecond(0).withNano(0);
        String current=CalendarScreen.available(ha)?ha.profileId()+ha.calendars().toString():"";
        if (!current.equals(source)||elapsed>=expires) model=null;
        if (!current.equals(source)) {
            source=current;
            failed=false;
            nextRead=0;
        }
        if (!current.isEmpty()&&!loading&&elapsed>=nextRead) {
            loading=true;
            ha.calendarEvents(now.toLocalDate().toString(), 7, (result,error)->{
                loading=false;
                if (!isAttachedToWindow()) return;
                if (current.equals(source)) {
                    failed=true;
                    if (error.isEmpty()) try {
                        model=CalendarModel.parse(result);
                        expires=SystemClock.elapsedRealtime()+900000;
                        failed=false;
                        for (CalendarModel.Source calendar:model.sources.values()) {
                            if (calendar.failed) failed=true;
                        }
                    } catch (Exception invalid) {
                        Logs.ignored("AmbientView.calendar", invalid);
                    }
                    nextRead=SystemClock.elapsedRealtime()+(failed?60000:300000);
                }
                refresh();
            });
        }
        if (model==null) now=panelTime.get();
        else now=LocalDateTime.now(model.zone).withSecond(0).withNano(0);
        invalidate();
        postDelayed(tick, Math.min(15000,60000-System.currentTimeMillis()%60000));
    }

    private void line(Canvas canvas, String text, float x, float y, float size, int color, Typeface font, float width) {
        paint.setTypeface(font);
        paint.setTextSize(size);
        paint.setColor(color);
        canvas.drawText(TextUtils.ellipsize(text.replace('\n',' '), paint, width,
                TextUtils.TruncateAt.END).toString(), x, y, paint);
    }

    @Override protected void onDraw(Canvas c) {
        if (now==null) return;
        float scale=Math.min(getWidth()/1440f,getHeight()/720f);
        c.translate((getWidth()-1440*scale)/2,(getHeight()-720*scale)/2);
        c.scale(scale,scale);
        c.translate((now.getMinute()/5%3-1)*5,(now.getMinute()/15%3-1)*4);
        int white=0xfff4f3ec, muted=0xffbfced0, gold=0xffffca84;
        List<CalendarModel.Event> rows=model==null?Collections.emptyList():AmbientAgenda.select(model,now);
        boolean solo=rows.isEmpty();
        paint.setTextAlign(solo?Paint.Align.CENTER:Paint.Align.LEFT);
        line(c,AmbientAgenda.DATE.format(now),solo?720:86,264,42,muted,Typeface.DEFAULT,640);
        line(c,AmbientAgenda.TIME.format(now),solo?720:73,481,223,white,light,660);
        if (solo) {
            if (failed||model!=null) line(c,failed?"Kalender nicht verfügbar":"Keine Termine in den nächsten 7 Tagen",
                    720,565,32,muted,Typeface.DEFAULT,1100);
            return;
        }
        paint.setColor(0x33ffffff);
        c.drawRect(719,153,721,567,paint);
        paint.setTextSize(35);
        paint.setTypeface(Typeface.DEFAULT);
        float offset=0;
        for (int i=1;i<rows.size();i++) {
            String label=AmbientAgenda.label(rows.get(i), now, false);
            offset=Math.max(offset,paint.measureText(label)+30);
        }
        offset=Math.min(300,offset);
        for (int i=0;i<rows.size();i++) {
            CalendarModel.Event event=rows.get(i);
            String title=event.title.isEmpty()?"Termin":event.title;
            String label=AmbientAgenda.label(event, now, i==0);
            if (i==0) {
                int y=rows.size()==1?332:220;
                line(c,label,781,y,39,gold,Typeface.DEFAULT,590);
                line(c,title,779,y+95,72,white,medium,590);
                if (rows.size()>1) {
                    paint.setColor(0x33ffffff);
                    c.drawRect(781,377,1360,379,paint);
                }
            } else {
                int y=365+i*90;
                line(c,label,781,y,35,muted,Typeface.DEFAULT,offset-20);
                line(c,title,781+offset,y,39,white,Typeface.DEFAULT,590-offset);
            }
        }
        if (failed) line(c,"Kalenderdaten unvollständig",781,625,27,muted,Typeface.DEFAULT,590);
    }
}
