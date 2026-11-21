package org.example.dahoam;
import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Native hue/saturation wheel; applies one explicit command from the enclosing dialog. */
final class ColorPicker extends View {
    private final Paint paint=new Paint(3);
    private final float[] hsv={30, 1, 1};
    private Shader hues, white;
    private float radius, cx, cy;
    ColorPicker(Context c, int color) {
        super(c);
        Color.colorToHSV(color, hsv);
        hsv[2]=1;
        setMinimumHeight(Widgets.dp(c, 320));
        setContentDescription("Lichtfarbe · Kreis: Farbton, Abstand zur Mitte: Sättigung");
    }

    int color() {
        return Color.HSVToColor(hsv);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        cx=w/2f;
        cy=h/2f;
        radius=Math.min(w, h)/2f-Widgets.dp(getContext(), 20);
        hues=new SweepGradient(cx, cy, new int[]{Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED},
                null);
        white=new RadialGradient(cx, cy, Math.max(1, radius), Color.WHITE, 0x00ffffff, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        if (radius<=0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(hues);
        c.drawCircle(cx, cy, radius, paint);
        paint.setShader(white);
        c.drawCircle(cx, cy, radius, paint);
        paint.setShader(null);
        double angle=Math.toRadians(hsv[0]);
        float x=cx+(float) Math.cos(angle)*radius*hsv[1], y=cy+(float) Math.sin(angle)*radius*hsv[1];
        paint.setColor(color());
        c.drawCircle(x, y, Widgets.dp(getContext(), 13), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(Widgets.dp(getContext(), 4));
        c.drawCircle(x, y, Widgets.dp(getContext(), 13), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE) {
            float dx=event.getX()-cx, dy=event.getY()-cy;
            if (action==MotionEvent.ACTION_DOWN&&Math.hypot(dx, dy)>radius+Widgets.dp(getContext(), 20)) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            hsv[0]=(float)((Math.toDegrees(Math.atan2(dy, dx))+360)%360);
            hsv[1]=Math.min(1, (float) Math.hypot(dx, dy)/Math.max(1, radius));
            setContentDescription("Lichtfarbe · Farbton "+Math.round(hsv[0])+" Grad · Sättigung "+Math.round(hsv[1]*100)+" Prozent");
            invalidate();
            return true;
        }
        if (action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            if (action==MotionEvent.ACTION_UP) performClick();
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
