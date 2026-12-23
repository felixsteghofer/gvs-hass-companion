package org.example.dahoam;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import java.time.*;
import java.util.function.Supplier;

/** Full-screen idle surface. No calendar data is written to storage. */
final class AmbientView extends View {
    private final Ha ha;
    private final Supplier<LocalDateTime> panelTime;
    private final Supplier<DisplayPrefs> displayPrefs;
    private final AmbientLayout layout=new AmbientLayout();
    private final AmbientPreview preview;
    private final long started=SystemClock.uptimeMillis();
    private CalendarModel.Birthday active;
    private AmbientHoliday holiday;
    private AmbientCelebration celebration;
    private AmbientFrame frame;
    private CalendarModel model;
    private String source="";
    private long nextRead, expires;
    private boolean loading, failed;
    private final Runnable tick=this::refresh;

    AmbientView(Context context, Ha ha, Supplier<LocalDateTime> panelTime,
                Supplier<DisplayPrefs> displayPrefs, AmbientPreview preview) {
        super(context);
        this.ha=ha;
        this.preview=preview;
        this.displayPrefs=displayPrefs;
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
        LocalDate today=LocalDate.now(zone==null?ZoneId.systemDefault():zone);
        String current=CalendarScreen.available(ha)?ha.profileId()+ha.calendars().toString():"";
        if (!current.equals(source)||elapsed>=expires) model=null;
        if (!current.equals(source)) {
            source=current;
            failed=false;
            nextRead=0;
        }
        if (!current.isEmpty()&&!loading&&elapsed>=nextRead) {
            loading=true;
            ha.calendarEvents(today.toString(), 7, (result,error)->{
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
        LocalDateTime now=model==null?panelTime.get():LocalDateTime.now(model.zone).withSecond(0).withNano(0);
        CalendarModel.Birthday selected=preview!=null?preview.birthday:model==null?null:model.birthdayAt(now);
        AmbientHoliday seasonal=preview!=null?preview.holiday:selected==null?displayPrefs.get().holidayOn(now.toLocalDate()):null;
        if (selected!=active || seasonal!=holiday) {
            active=selected;
            holiday=seasonal;
            if (active!=null) celebration=new AmbientBirthday(active.name,
                    "teddy".equals(active.theme)?AmbientBirthday.Theme.TEDDY:AmbientBirthday.Theme.FIREWORKS);
            else celebration=holiday==null?null:new AmbientSeason(holiday,
                    preview==null?now.getYear():preview.seasonYear(now.toLocalDate()));
        }
        String tomorrow=ha.ambientForecast.get(ha,today.plusDays(1),zone,elapsed,this::refresh);
        frame=new AmbientFrame(now,model,failed,ha.ambientForecast.current(ha,elapsed,this::refresh),tomorrow);
        invalidate();
        postDelayed(tick, Math.min(15000,60000-System.currentTimeMillis()%60000));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (frame==null) return;
        float scale=Math.min((float)getWidth()/AmbientLayout.WIDTH,(float)getHeight()/AmbientLayout.HEIGHT);
        canvas.translate((getWidth()-AmbientLayout.WIDTH*scale)/2,(getHeight()-AmbientLayout.HEIGHT*scale)/2);
        canvas.scale(scale,scale);
        int minute=frame.now.getMinute();
        canvas.translate((minute/5%3-1)*5,(minute/15%3-1)*4);
        if (celebration!=null) {
            celebration.draw(canvas,SystemClock.uptimeMillis()-started);
            if (isShown()) postInvalidateDelayed(40);
        }
        layout.draw(canvas,frame);
    }
}
