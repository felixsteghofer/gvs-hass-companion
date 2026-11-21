package org.example.dahoam;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

/** Prepared vector map, bounded trail and live pose. No tile renderer or WebView. */
final class MowerMapView extends View {
    private final List<Path> projected=new ArrayList<>();
    private final Path screenTrail=new Path();
    private final Matrix projection=new Matrix();
    private boolean dirty=true;
    private MowerGeometry geometry;
    private final List<Path> paths=new ArrayList<>();
    private final Path trail=new Path();
    private final Paint paint=new Paint(3);
    private float zoom=1, dx, dy, lastX, lastY, poseX=Float.NaN, poseY=Float.NaN;
    private Runnable refresh;
    private final android.os.Handler handler=new android.os.Handler();
    private final Runnable tick=new Runnable() {
        public void run() {
            if (isAttachedToWindow()) {
                android.graphics.Rect visible=new android.graphics.Rect();
                if (hasWindowFocus()&&getGlobalVisibleRect(visible)&&refresh!=null) refresh.run();
                handler.postDelayed(this, 15000);
            }
        }
    };
    private final ScaleGestureDetector scale;
    MowerMapView(Context c) {
        super(c);
        setContentDescription("Mähkarte · Zwei Finger zum Zoomen, ziehen zum Verschieben");
        scale=new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom=Math.max(1, Math.min(6, zoom*d.getScaleFactor()));
                bound();
                dirty=true;
                invalidate();
                return true;
            }
        });
    }

    void refresh(Runnable action) {
        refresh=action;
    }

    void pose(float x, float y) {
        poseX=x;
        poseY=y;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.postDelayed(tick, 15000);
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    void data(MowerGeometry g, float[] route, float x, float y) {
        geometry=g;
        poseX=x;
        poseY=y;
        paths.clear();
        projected.clear();
        dirty=true;
        for (MowerGeometry.Shape shape:g.shapes) {
            Path p=new Path();
            p.moveTo(shape.xy[0], shape.xy[1]);
            for (int i=2;i<shape.xy.length;i+=2) p.lineTo(shape.xy[i], shape.xy[i+1]);
            if (!shape.layer.equals("channels")) p.close();
            paths.add(p);
            projected.add(new Path());
        }
        trail.reset();
        boolean started=false;
        for (int i=0;i+1<route.length;i+=2) {
            if (!Float.isFinite(route[i])||!Float.isFinite(route[i+1])) {
                started=false;
                continue;
            }
            if (started) trail.lineTo(route[i], route[i+1]);
            else trail.moveTo(route[i], route[i+1]);
            started=true;
        }
        invalidate();
    }

    private void bound() {
        dx=Math.max(-getWidth()*(zoom-1)/2, Math.min(getWidth()*(zoom-1)/2, dx));
        dy=Math.max(-getHeight()*(zoom-1)/2, Math.min(getHeight()*(zoom-1)/2, dy));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        dirty=true;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (geometry==null) return;
        float fit=Math.min((getWidth()-Widgets.dp(getContext(), 56))/(geometry.maxX-geometry.minX),
                (getHeight()-Widgets.dp(getContext(), 56))/(geometry.maxY-geometry.minY))*zoom;
        if (fit<=0) return;
        float midX=(geometry.minX+geometry.maxX)/2, midY=(geometry.minY+geometry.maxY)/2, cx=getWidth()/2f+dx, cy=getHeight()/2f+dy;
        if (dirty) {
            projection.setValues(new float[]{fit, 0, cx-midX*fit, 0, -fit, cy+midY*fit, 0, 0, 1});
            for (int i=0;i<paths.size();i++) paths.get(i).transform(projection, projected.get(i));
            trail.transform(projection, screenTrail);
            dirty=false;
        }
        for (int i=0;i<paths.size();i++) {
            MowerGeometry.Shape shape=geometry.shapes.get(i);
            int color=shape.layer.equals("zones")?Widgets.GREEN:shape.layer.contains("off")?0xffdc7777:Widgets.BLUE;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((color&0xffffff)|0x40000000);
            c.drawPath(projected.get(i), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Widgets.dp(getContext(), 2));
            paint.setColor(color);
            c.drawPath(projected.get(i), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Widgets.CYAN);
        paint.setStrokeWidth(Widgets.dp(getContext(), 2));
        c.drawPath(screenTrail, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Widgets.BLUE);
        if (Float.isFinite(geometry.stationX)&&Float.isFinite(geometry.stationY)) c.drawCircle(cx+(geometry.stationX-midX)*fit,
                cy-(geometry.stationY-midY)*fit, Widgets.dp(getContext(), 9), paint);
        paint.setColor(Widgets.AMBER);
        if (Float.isFinite(poseX)&&Float.isFinite(poseY)) c.drawCircle(cx+(poseX-midX)*fit, cy-(poseY-midY)*fit,
                Widgets.dp(getContext(), 8), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Widgets.dp(getContext(), 16));
        for (MowerGeometry.Shape shape:geometry.shapes) if (shape.layer.equals("zones")&&!shape.name.isEmpty()) {
            paint.setColor(Widgets.TEXT);
            c.drawText(shape.name, cx+(shape.cx-midX)*fit, cy-(shape.cy-midY)*fit, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scale.onTouchEvent(e);
        int a=e.getActionMasked();
        if (a==MotionEvent.ACTION_DOWN) {
            lastX=e.getX();
            lastY=e.getY();
            return true;
        }
        if (a==MotionEvent.ACTION_MOVE) {
            if (zoom>1&&!scale.isInProgress()&&e.getPointerCount()==1) {
                dx+=e.getX()-lastX;
                dy+=e.getY()-lastY;
                bound();
                dirty=true;
                invalidate();
            }
            if (zoom>1||e.getPointerCount()>1) getParent().requestDisallowInterceptTouchEvent(true);
            lastX=e.getX();
            lastY=e.getY();
            return true;
        }
        if (a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            if (a==MotionEvent.ACTION_UP) performClick();
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
