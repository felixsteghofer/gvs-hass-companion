package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.widget.SeekBar;

/** Large light-specific touch surface, retaining native keyboard/accessibility range actions. */
final class LightStrip extends SeekBar {
    private final Paint paint=new Paint(3);
    private final boolean temperature;
    private String value="Wählen";
    private boolean cancelled;
    LightStrip(Context context, boolean temperature) {
        super(context);
        this.temperature=temperature;
        setThumb(null);
        setSplitTrack(false);
        setPadding(Widgets.dp(context, 16), 0, Widgets.dp(context, 16), 0);
        setBackground(null);
        setProgressDrawable(null);
    }

    void value(String label) {
        value=label;
        setContentDescription((temperature?"Weißton":"Helligkeit")+" · "+label);
        invalidate();
    }

    boolean cancelled() {
        boolean result=cancelled;
        cancelled=false;
        return result;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN) cancelled=false;
        if (event.getActionMasked()==MotionEvent.ACTION_CANCEL) cancelled=true;
        return super.onTouchEvent(event);
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        float d=getResources().getDisplayMetrics().density, l=getPaddingLeft(), r=getWidth()-getPaddingRight();
        float top=8*d, bottom=getHeight()-8*d, round=16*d;
        float fraction=getMax()==0?0:(float) getProgress()/getMax();
        RectF track=new RectF(l, top, r, bottom);
        paint.setColor(Widgets.dark?0xff39414a:0xfff2eee6);
        paint.setShader(null);
        if (temperature) paint.setShader(new LinearGradient(l, 0, r, 0, new int[]{0xffffb45e, 0xffffe9b5, 0xfff6f5ec, 0xffb9d9ff}, null,
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(track, round, round, paint);
        paint.setShader(null);
        if (temperature) {
            float x=l+fraction*(r-l);
            x=Math.max(l+8*d, Math.min(r-8*d, x));
            paint.setColor(0xff253140);
            canvas.drawRoundRect(new RectF(x-5*d, top+7*d, x+5*d, bottom-7*d), 5*d, 5*d, paint);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(x-2*d, top+9*d, x+2*d, bottom-9*d), 2*d, 2*d, paint);
        } else {
            int save=canvas.save();
            Path clip=new Path();
            clip.addRoundRect(track, round, round, Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setShader(new LinearGradient(l, 0, r, 0, 0xffffd58a, 0xffffb648, Shader.TileMode.CLAMP));
            canvas.drawRect(l, top, l+fraction*(r-l), bottom, paint);
            paint.setShader(null);
            canvas.restoreToCount(save);
            paint.setColor(Widgets.dark&&fraction<.16f?Color.WHITE:0xff43331b);
            float sx=l+30*d, sy=(top+bottom)/2;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2*d);
            canvas.drawCircle(sx, sy, 7*d, paint);
            for (int i=0;i<8;i++) {
                double angle=i*Math.PI/4;
                canvas.drawLine(sx+(float) Math.cos(angle)*11*d, sy+(float) Math.sin(angle)*11*d, sx+(float) Math.cos(angle)*15*d,
                        sy+(float) Math.sin(angle)*15*d, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Widgets.dark&&fraction<.9f?Color.WHITE:0xff43331b);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            paint.setTextSize(23*d);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(value, r-18*d, (top+bottom)/2+8*d, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
        if (isFocused()) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2*d);
            paint.setColor(Widgets.CYAN);
            canvas.drawRoundRect(track, round, round, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
