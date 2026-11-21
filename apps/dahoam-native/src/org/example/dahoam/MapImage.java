package org.example.dahoam;
import android.content.Context;
import android.graphics.*;
import android.view.*;

/** GPU-rendered map/image with bounded pinch zoom and drag, without allocating scaled bitmaps. */
final class MapImage extends View {
    static final class Label {
        final String text;
        final float x, y;
        Label(String t, float x, float y) {
            text=t;
            this.x=x;
            this.y=y;
        }
    }

    private java.util.List<Label> labels=java.util.Collections.emptyList();
    void labels(java.util.List<Label> labels) {
        this.labels=labels;
        invalidate();
    }

    private Bitmap bitmap;
    private float zoom=1, offsetX, offsetY, lastX, lastY;
    private final Paint paint=new Paint(3);
    private final ScaleGestureDetector scale;
    MapImage(Context context) {
        super(context);
        setMinimumHeight(Widgets.dp(context, 280));
        setContentDescription("Karte · mit zwei Fingern zoomen, zum Verschieben ziehen");
        scale=new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom=Math.max(1, Math.min(5, zoom*d.getScaleFactor()));
                bound();
                invalidate();
                return true;
            }
        });
    }

    void image(Bitmap image) {
        bitmap=image;
        invalidate();
    }

    private void bound() {
        offsetX=Math.max(-getWidth()*(zoom-1)/2, Math.min(getWidth()*(zoom-1)/2, offsetX));
        offsetY=Math.max(-getHeight()*(zoom-1)/2, Math.min(getHeight()*(zoom-1)/2, offsetY));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (bitmap==null) return;
        float fit=Math.min((float) getWidth()/bitmap.getWidth(), (float) getHeight()/bitmap.getHeight());
        c.save();
        c.translate(getWidth()/2f+offsetX, getHeight()/2f+offsetY);
        c.scale(fit*zoom, fit*zoom);
        c.drawBitmap(bitmap, -bitmap.getWidth()/2f, -bitmap.getHeight()/2f, paint);
        c.restore();
        for (Label label:labels) {
            float x=getWidth()/2f+offsetX+(label.x-.5f)*bitmap.getWidth()*fit*zoom,
                    y=getHeight()/2f+offsetY+(label.y-.5f)*bitmap.getHeight()*fit*zoom;
            paint.setTextSize(Widgets.dp(getContext(), 16));
            paint.setTextAlign(Paint.Align.CENTER);
            float width=paint.measureText(label.text);
            paint.setColor(Widgets.PANEL);
            c.drawRoundRect(x-width/2-6, y-20, x+width/2+6, y+6, 5, 5, paint);
            paint.setColor(Widgets.TEXT);
            c.drawText(label.text, x, y, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scale.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX=event.getX();
                lastY=event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (zoom>1&&!scale.isInProgress()&&event.getPointerCount()==1) {
                offsetX+=event.getX()-lastX;
                offsetY+=event.getY()-lastY;
                bound();
                invalidate();
                }
                if (zoom>1||event.getPointerCount()>1) getParent().requestDisallowInterceptTouchEvent(true);
                lastX=event.getX();
                lastY=event.getY();
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
