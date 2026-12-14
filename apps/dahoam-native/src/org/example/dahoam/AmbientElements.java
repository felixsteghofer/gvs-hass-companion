package org.example.dahoam;

import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.example.dahoam.AmbientLayout.Element;

/** Stateless screensaver elements. Text origins are baselines in local design coordinates. */
final class AmbientElements {
    private static final int WHITE=0xfff4f3ec, MUTED=0xffbfced0, GOLD=0xffffca84, RULE=0x33ffffff;
    private static final Typeface LIGHT=Typeface.create("sans-serif-light", Typeface.NORMAL);
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final DateTimeFormatter FULL_DATE=DateTimeFormatter.ofPattern("EEEE, d. MMMM",Locale.GERMAN);
    private static final DateTimeFormatter HOURS=DateTimeFormatter.ofPattern("HH:mm",Locale.GERMAN);

    static final class Style {
        private final TextPaint paint=new TextPaint();

        void reset(Paint.Align align) {
            paint.reset();
            paint.setAntiAlias(true);
            paint.setTextAlign(align);
        }

        void line(Canvas canvas, String text, float x, float y, float size, int color, Typeface font, float width) {
            paint.setTypeface(font);
            paint.setTextSize(size);
            paint.setColor(color);
            canvas.drawText(TextUtils.ellipsize(text.replace('\n',' '),paint,width,
                    TextUtils.TruncateAt.END).toString(),x,y,paint);
        }

        void rule(Canvas canvas, int width, int height) {
            paint.setColor(RULE);
            canvas.drawRect(0,0,width,height,paint);
        }
    }

    static Element divider(int width, int height) {
        return (canvas,style,frame)->style.rule(canvas,width,height);
    }

    static final Element DATE=(c,s,f)->s.line(c,FULL_DATE.format(f.now),0,0,42,MUTED,Typeface.DEFAULT,640);
    static final Element CLOCK=(c,s,f)->s.line(c,HOURS.format(f.now),0,0,223,WHITE,LIGHT,660);

    static final Element CURRENT_WEATHER=(c,s,f)->{
        if (!f.currentWeather.isEmpty()) weatherRow(c,s,f,"Jetzt",f.currentWeather,WHITE);
    };

    static final Element TOMORROW=(c,s,f)->{
        if (!f.tomorrow.isEmpty()) weatherRow(c,s,f,"Morgen",f.tomorrow,MUTED);
    };

    private static void weatherRow(Canvas c, Style s, AmbientFrame f, String label, String value, int color) {
        boolean centered=f.events.isEmpty();
        float width=centered?1080:600;
        float offset=0;
        if (centered) value=label+"  ·  "+value;
        else {
            s.line(c,label,0,0,35,MUTED,Typeface.DEFAULT,136);
            offset=154;
        }
        s.paint.setTypeface(Typeface.DEFAULT);
        s.paint.setTextSize(36);
        float available=width-offset;
        float size=Math.max(26,36*available/Math.max(available,s.paint.measureText(value)));
        s.line(c,value,offset,0,size,color,Typeface.DEFAULT,available);
    }

    private static String title(CalendarModel.Event event) {
        return event.title.isEmpty()?"Termin":event.title;
    }

    static final Element NEXT_EVENT=(c,s,f)->{
        if (f.events.isEmpty()) return;
        CalendarModel.Event event=f.events.get(0);
        int y=f.events.size()==1?112:0;
        s.line(c,AmbientAgenda.label(event,f.now,true),0,y,39,GOLD,Typeface.DEFAULT,590);
        s.line(c,title(event),-2,y+95,72,WHITE,MEDIUM,590);
    };

    static final Element LATER_EVENTS=(c,s,f)->{
        if (f.events.size()<2) return;
        s.rule(c,579,2);
        s.paint.setTextSize(35);
        s.paint.setTypeface(Typeface.DEFAULT);
        float offset=0;
        for (int i=1;i<f.events.size();i++) {
            String label=AmbientAgenda.label(f.events.get(i),f.now,false);
            offset=Math.max(offset,s.paint.measureText(label)+30);
        }
        offset=Math.min(300,offset);
        for (int i=1;i<f.events.size();i++) {
            CalendarModel.Event event=f.events.get(i);
            int y=78+(i-1)*90;
            s.line(c,AmbientAgenda.label(event,f.now,false),0,y,35,MUTED,Typeface.DEFAULT,offset-20);
            s.line(c,title(event),offset,y,39,WHITE,Typeface.DEFAULT,590-offset);
        }
    };

    static final Element CALENDAR_STATUS=(c,s,f)->{
        if (f.calendarStatus.isEmpty()) return;
        boolean solo=f.events.isEmpty();
        s.line(c,f.calendarStatus,0,solo&&f.hasWeather()?66:0,solo?32:27,MUTED,Typeface.DEFAULT,solo?1100:590);
    };
}
