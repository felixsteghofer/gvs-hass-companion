package org.example.dahoam;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Locale;

/** Small code-native icon set: consistent 24-unit geometry, no font/emoji dependency. */
final class Icons extends View {
    private final String kind;
    private int color;
    private final boolean badge;
    private final Paint p=new Paint(3);
    private Canvas c;
    Icons(Context context, String name, int tint, boolean circle) {
        super(context);
        kind=name;
        color=tint;
        badge=circle;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void tint(int value) {
        if (color!=value) {
            color=value;
            invalidate();
        }
    }

    static View view(Context context, String kind, int color, int size, boolean badge) {
        Icons i=new Icons(context, kind, color, badge);
        i.setLayoutParams(new android.widget.LinearLayout.LayoutParams(Widgets.dp(context, size<32?30:size<44?size+8:size),
                Widgets.dp(context, size<32?30:size<44?size+8:size)));
        return i;
    }

    static String room(String icon, String title) {
        if (java.util.Arrays.asList("home", "kitchen", "sofa", "dining", "bed", "bath", "desk", "wash", "garage", "garden", "food", "door",
                "floor", "server", "tools", "person").contains(icon)) return icon;
        String s=(icon+" "+title).toLowerCase(Locale.ROOT);
        if (s.contains("kitchen")||s.contains("küch")||s.contains("toaster")) return "kitchen";
        if (s.contains("sofa")||s.contains("wohn")) return "sofa";
        if (s.contains("bed")||s.contains("schlaf")) return "bed";
        if (s.contains("shower")||s.contains("bath")||s.contains("bad")) return "bath";
        if (s.contains("toilet")||s.contains("wc")) return "bath";
        if (s.contains("laptop")||s.contains("monitor")||s.contains("büro")) return "desk";
        if (s.contains("wash")||s.contains("wirtschaft")) return "wash";
        if (s.contains("garage")) return "garage";
        if (s.contains("flower")||s.contains("garten")) return "garden";
        if (s.contains("food")||s.contains("speis")) return "food";
        if (s.contains("silverware")||s.contains("ess")) return "dining";
        if (s.contains("door")||s.contains("haust")) return "door";
        if (s.contains("floor-plan")||s.contains("gang")) return "floor";
        if (s.contains("server")||s.contains("technik")) return "server";
        if (s.contains("tools")||s.contains("werkstatt")) return "tools";
        if (s.contains("face")||s.contains("baby")) return "person";
        return "home";
    }

    static String feature(String value) {
        String s=value.toLowerCase(Locale.ROOT);
        if (s.contains("battery")) return "battery";
        if (s.contains("calendar")) return "calendar";
        if (s.contains("camera")||s.contains("picture")) return "camera";
        if (s.contains("navimow")||s.contains("lawn_mower")) return "mower";
        if (s.contains("vacuum")||s.contains("dreame")) return "robot";
        if (s.contains("solar")) return "solar";
        if (s.contains("energy")||s.contains("power-flow")||s.contains("flash")) return "energy";
        if (s.contains("graph")||s.contains("chart")||s.contains("statistic")) return "chart";
        if (s.contains("music")||s.contains("media_player")||s.contains("speaker")) return "music";
        if (s.contains("shield")||s.contains("security")) return "shield";
        if (s.contains("light")) return "lamp";
        if (s.contains("thermo")||s.contains("climate")) return "climate";
        if (s.contains("weather")||s.contains("sun")) return "sun";
        return "";
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        c=canvas;
        float size=Math.min(getWidth(), getHeight());
        c.save();
        c.translate((getWidth()-size)/2, (getHeight()-size)/2);
        c.scale(size/24, size/24);
        if (badge) {
            p.setStyle(Paint.Style.FILL);
            p.setColor((color&0x00ffffff)|0x18000000);
            c.drawCircle(12, 12, 12, p);
            c.translate(4, 4);
            c.scale(16f/24, 16f/24);
        }
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (kind) {
            case "eye":
            case "eye-off":
                path(2, 12, 6, 7, 12, 5, 18, 7, 22, 12, 18, 17, 12, 19, 6, 17, 2, 12);
                circle(12, 12, 3);
                if (kind.equals("eye-off")) line(3, 3, 21, 21);
                break;
            case "minus":
                line(5, 12, 19, 12);
                break;
            case "plus":
                line(5, 12, 19, 12);
                line(12, 5, 12, 19);
                break;
            case "power":
                arc(4, 4, 20, 21, -45, 270);
                line(12, 2, 12, 12);
                break;
            case "up":
                path(5, 15, 12, 8, 19, 15);
                break;
            case "down":
                path(5, 9, 12, 16, 19, 9);
                break;
            case "chevron-right":
                path(9, 5, 16, 12, 9, 19);
                break;
            case "chevron-left":
                path(15, 5, 8, 12, 15, 19);
                break;
            case "stop":
                rect(6, 6, 18, 18);
                break;
            case "play":
                path(8, 4, 20, 12, 8, 20, 8, 4);
                break;
            case "pause":
                line(8, 5, 8, 19);
                line(16, 5, 16, 19);
                break;
            case "previous":
                line(5, 5, 5, 19);
                path(18, 5, 7, 12, 18, 19, 18, 5);
                break;
            case "next":
                line(19, 5, 19, 19);
                path(6, 5, 17, 12, 6, 19, 6, 5);
                break;
            case "shuffle":
                path(3, 6, 6, 6, 18, 18, 21, 18);
                path(17, 14, 21, 18, 17, 22);
                path(3, 18, 6, 18, 18, 6, 21, 6);
                path(17, 2, 21, 6, 17, 10);
                break;
            case "repeat":
            case "repeat-one":
                path(3, 11, 3, 5, 21, 5);
                path(17, 1, 21, 5, 17, 9);
                path(21, 13, 21, 19, 3, 19);
                path(7, 15, 3, 19, 7, 23);
                if (kind.equals("repeat-one")) path(10.5f, 10.5f, 12.5f, 9, 12.5f, 15);
                break;
            case "knob":
                circle(12, 12, 7);
                line(12, 5, 12, 10);
                arc(2, 2, 22, 22, 210, 120);
                line(2, 6, 2, 10);
                line(2, 10, 6, 10);
                break;
            case "drag":
                for (int y=5;y<=19;y+=7) {
                circle(8, y, .8f);
                circle(16, y, .8f);
                }
                break;
            case "source-knx":
                rect(5, 5, 19, 19);
                for (int n=8;n<=16;n+=4) {
                line(n, 2, n, 5);
                line(n, 19, n, 22);
                line(2, n, 5, n);
                line(19, n, 22, n);
                }
                line(9, 9, 15, 15);
                line(15, 9, 9, 15);
                break;
            case "source-ha":
                path(3, 11, 12, 3, 21, 11);
                path(5, 10, 5, 21, 19, 21, 19, 10);
                circle(12, 13, 2);
                line(12, 15, 12, 19);
                line(8, 17, 12, 17);
                break;
            case "source-display":
                rect(3, 4, 21, 18);
                line(12, 18, 12, 22);
                line(8, 22, 16, 22);
                break;
            case "cart":
                path(2, 4, 5, 4, 7.5f, 15, 18.5f, 15, 21, 7, 6, 7);
                circle(9, 19.5f, 1.5f);
                circle(17, 19.5f, 1.5f);
                break;
            case "calendar":
                rect(3, 5, 21, 21);
                line(3, 10, 21, 10);
                line(8, 3, 8, 7);
                line(16, 3, 16, 7);
                for (int x=7;x<=17;x+=5) {
                line(x, 14, x+.2f, 14);
                line(x, 18, x+.2f, 18);
                }
                break;
            case "camera":
                path(3, 7, 7, 7, 9, 4, 15, 4, 17, 7, 21, 7, 21, 20, 3, 20, 3, 7);
                circle(12, 13, 4);
                break;
            case "album":
                rect(3, 3, 21, 21);
                circle(12, 12, 7);
                circle(12, 12, 2);
                break;
            case "playlist":
                line(3, 5, 15, 5);
                line(3, 10, 15, 10);
                line(3, 15, 10, 15);
                path(17, 19, 17, 10, 22, 9);
                circle(14, 20, 3);
                break;
            case "radio":
                round(3, 7, 21, 21, 2);
                line(6, 7, 18, 2);
                circle(9, 14, 3);
                line(15, 11, 18, 11);
                line(15, 15, 18, 15);
                break;
            case "heart":
                heart();
                break;
            case "speaker":
            case "speaker-off":
                path(3, 9, 7, 9, 12, 5, 12, 19, 7, 15, 3, 15, 3, 9);
                if (kind.equals("speaker")) {
                    arc(11, 8.5f, 18, 15.5f, -50, 100);
                    arc(11, 5, 22, 19, -50, 100);
                } else {
                    line(16, 9.5f, 21, 14.5f);
                    line(21, 9.5f, 16, 14.5f);
                }
                break;
            case "music":
                path(8, 18, 8, 5, 20, 3, 20, 16);
                line(8, 9, 20, 7);
                circle(5, 19, 3);
                circle(17, 17, 3);
                break;
            case "battery":
                rect(4, 7, 20, 19);
                line(8, 4, 16, 4);
                line(8, 11, 8, 15);
                line(12, 11, 12, 15);
                line(16, 11, 16, 15);
                break;
            case "solar":
                path(5, 8, 19, 8, 22, 18, 2, 18, 5, 8);
                line(4, 13, 20, 13);
                line(9, 8, 8, 18);
                line(15, 8, 16, 18);
                line(12, 18, 12, 22);
                line(7, 22, 17, 22);
                circle(18, 3, 2);
                break;
            case "energy":
                path(13, 2, 5, 13, 11, 13, 10, 22, 20, 9, 14, 9, 13, 2);
                break;
            case "chart":
                path(3, 3, 3, 21, 22, 21);
                path(6, 16, 10, 11, 14, 14, 20, 5);
                break;
            case "robot":
                circle(12, 13, 9);
                rect(8, 7, 16, 10);
                line(7, 17, 17, 17);
                circle(6, 12, 1);
                circle(18, 12, 1);
                break;
            case "mower":
                path(4, 15, 6, 8, 18, 8, 20, 15, 20, 18, 4, 18, 4, 15);
                line(7, 8, 9, 4);
                line(9, 4, 15, 4);
                circle(7, 20, 2);
                circle(17, 20, 2);
                line(9, 12, 15, 12);
                break;
            case "menu":
                line(4, 6, 20, 6);
                line(4, 12, 20, 12);
                line(4, 18, 20, 18);
                break;
            case "lamp":
                circle(12, 9, 5);
                path(8, 13, 9, 16, 15, 16, 16, 13);
                line(9, 19, 15, 19);
                line(10, 22, 14, 22);
                break;
            case "blinds":
                rect(4, 3, 20, 20);
                for (int y=7;y<=17;y+=4) line(5, y, 19, y);
                line(22, 4, 22, 16);
                circle(22, 18, 1);
                break;
            case "climate":
                path(10, 14, 10, 5, 12, 3, 14, 5, 14, 14);
                arc(8, 12, 16, 22, 210, 300);
                line(12, 8, 12, 17);
                circle(12, 18, 1);
                line(18, 6, 21, 6);
                line(19.5f, 4.5f, 19.5f, 7.5f);
                break;
            case "home":
                path(3, 11, 12, 3, 21, 11);
                path(5, 10, 5, 21, 19, 21, 19, 10);
                path(10, 21, 10, 15, 14, 15, 14, 21);
                break;
            case "devices":
                for (int x=4;x<17;x+=10) for (int y=4;y<17;y+=10) rect(x, y, x+6, y+6);
                break;
            case "star":
                star();
                break;
            case "star-filled":
                p.setStyle(Paint.Style.FILL);
                star();
                break;
            case "settings":
                circle(12, 12, 4);
                for (int n=0;n<8;n++) {
                double a=n*Math.PI/4;
                line(12+(float) Math.cos(a)*7, 12+(float) Math.sin(a)*7, 12+(float) Math.cos(a)*10, 12+(float) Math.sin(a)*10);
                }
                circle(12, 12, 8);
                break;
            case "ha":
                path(3, 11, 12, 3, 21, 11);
                path(5, 10, 5, 21, 19, 21, 19, 10);
                line(9, 15, 15, 15);
                line(12, 12, 12, 18);
                break;
            case "scene":
                path(14, 2, 5, 14, 11, 14, 10, 22, 20, 9, 14, 9, 14, 2);
                break;
            case "sensor":
                circle(12, 13, 8);
                arc(3, 3, 21, 21, 210, 120);
                line(12, 13, 16, 9);
                circle(12, 13, 1);
                break;
            case "shield":
                path(12, 3, 20, 6, 19, 15, 12, 22, 5, 15, 4, 6, 12, 3);
                path(8, 12, 11, 15, 16, 9);
                break;
            case "wind":
                line(3, 8, 14, 8);
                arc(11, 2, 17, 8, 90, -270);
                line(3, 16, 18, 16);
                arc(15, 16, 21, 22, -90, 270);
                line(3, 12, 10, 12);
                break;
            case "sun":
                circle(12, 12, 4);
                for (int n=0;n<8;n++) {
                double a=n*Math.PI/4;
                line(12+(float) Math.cos(a)*7, 12+(float) Math.sin(a)*7, 12+(float) Math.cos(a)*10, 12+(float) Math.sin(a)*10);
                }
                break;
            case "kitchen":
                round(3, 4, 21, 19, 2);
                rect(6, 9, 14, 16);
                circle(18, 8, 1);
                circle(18, 13, 1);
                line(5, 22, 7, 22);
                line(17, 22, 19, 22);
                break;
            case "sofa":
                round(3, 10, 21, 19, 2);
                round(6, 5, 18, 13, 2);
                line(6, 19, 6, 22);
                line(18, 19, 18, 22);
                line(5, 14, 19, 14);
                break;
            case "bed":
                path(3, 20, 3, 6, 5, 6, 5, 13, 21, 13, 21, 20);
                round(6, 8, 12, 13, 1);
                line(3, 17, 21, 17);
                line(21, 13, 21, 9);
                break;
            case "bath":
                path(3, 12, 21, 12, 19, 19, 6, 19, 3, 12);
                path(6, 11, 6, 5, 8, 3, 11, 3, 13, 5);
                line(7, 19, 7, 22);
                line(18, 19, 18, 22);
                break;
            case "desk":
                rect(5, 3, 19, 13);
                line(12, 13, 12, 17);
                line(8, 17, 16, 17);
                line(2, 20, 22, 20);
                line(4, 20, 4, 23);
                line(20, 20, 20, 23);
                break;
            case "wash":
                round(4, 2, 20, 22, 2);
                line(4, 7, 20, 7);
                circle(12, 14, 5);
                path(8, 14, 11, 12, 15, 15);
                circle(7, 4.5f, .5f);
                break;
            case "garage":
                path(2, 9, 12, 3, 22, 9);
                rect(4, 9, 20, 22);
                for (int y=13;y<22;y+=4) line(5, y, 19, y);
                break;
            case "garden":
                line(12, 22, 12, 10);
                path(12, 17, 6, 16, 3, 11, 9, 11, 12, 15);
                path(12, 13, 14, 7, 21, 5, 20, 11, 12, 15);
                circle(12, 5, 3);
                break;
            case "food":
                path(5, 7, 19, 7, 17, 21, 7, 21, 5, 7);
                line(3, 7, 21, 7);
                path(8, 5, 8, 2);
                path(15, 5, 15, 2);
                break;
            case "dining":
                line(6, 2, 6, 22);
                line(3, 2, 3, 8);
                line(9, 2, 9, 8);
                path(3, 8, 6, 11, 9, 8);
                path(19, 2, 15, 7, 15, 12, 19, 12, 19, 22);
                break;
            case "door":
                path(5, 22, 5, 3, 19, 3, 19, 22);
                path(5, 3, 15, 6, 15, 22);
                circle(12, 14, .5f);
                line(3, 22, 21, 22);
                break;
            case "floor":
                rect(3, 3, 21, 21);
                path(3, 11, 11, 11, 11, 3);
                path(11, 11, 11, 21);
                line(15, 11, 21, 11);
                line(16, 15, 16, 21);
                break;
            case "server":
                for (int y=3;y<20;y+=7) {
                round(4, y, 20, y+5, 1);
                circle(7, y+2.5f, .4f);
                line(12, y+2.5f, 17, y+2.5f);
                }
                break;
            case "tools":
                path(5, 3, 9, 7, 7, 10, 3, 7, 3, 11, 8, 14, 18, 22, 22, 18, 13, 9, 13, 4, 9, 2);
                break;
            case "sync-error":
                path(12, 3, 22, 21, 2, 21, 12, 3);
                line(12, 9, 12, 14);
                line(12, 17, 12, 17.3f);
                break;
            case "sync-ok":
                path(4, 12, 9, 17, 20, 6);
                break;
            case "app-update":
                line(12, 3, 12, 15);
                path(7, 10, 12, 15, 17, 10);
                path(4, 16, 4, 20, 20, 20, 20, 16);
                break;
            case "refresh":
                arc(4, 4, 20, 20, -60, 300);
                path(20, 3, 20, 8.5f, 14.5f, 8.5f);
                break;
            case "trash":
                line(4, 6, 20, 6);
                path(9, 6, 9, 3, 15, 3, 15, 6);
                path(6, 6, 7, 21, 17, 21, 18, 6);
                line(10, 10, 10, 17);
                line(14, 10, 14, 17);
                break;
            case "grip":
                p.setStyle(Paint.Style.FILL);
                for (int x=9;x<16;x+=6) for (int y=6;y<19;y+=6) circle(x, y, 1.6f);
                break;
            case "locate":
                circle(12, 12, 7);
                circle(12, 12, 2.5f);
                line(12, 2, 12, 5);
                line(12, 19, 12, 22);
                line(2, 12, 5, 12);
                line(19, 12, 22, 12);
                break;
            case "person":
                circle(12, 7, 4);
                arc(4, 12, 20, 27, 180, 180);
                break;
            default:
                circle(12, 12, 8);
                circle(12, 12, 2);
        }
        c.restore();
    }

    private void line(float x, float y, float a, float b) {
        c.drawLine(x, y, a, b, p);
    }

    private void rect(float a, float b, float d, float e) {
        c.drawRect(a, b, d, e, p);
    }

    private void round(float a, float b, float d, float e, float r) {
        c.drawRoundRect(a, b, d, e, r, r, p);
    }

    private void circle(float x, float y, float r) {
        c.drawCircle(x, y, r, p);
    }

    private void arc(float a, float b, float d, float e, float start, float sweep) {
        c.drawArc(a, b, d, e, start, sweep, false, p);
    }

    private void path(float...a) {
        Path path=new Path();
        path.moveTo(a[0], a[1]);
        for (int n=2;n<a.length;n+=2) path.lineTo(a[n], a[n+1]);
        c.drawPath(path, p);
    }

    private void heart() {
        Path path=new Path();
        path.moveTo(12, 20.5f);
        path.cubicTo(5, 15.5f, 2.5f, 12, 2.5f, 8.5f);
        path.cubicTo(2.5f, 5.5f, 4.8f, 3.5f, 7.5f, 3.5f);
        path.cubicTo(9.5f, 3.5f, 11, 4.7f, 12, 6.5f);
        path.cubicTo(13, 4.7f, 14.5f, 3.5f, 16.5f, 3.5f);
        path.cubicTo(19.2f, 3.5f, 21.5f, 5.5f, 21.5f, 8.5f);
        path.cubicTo(21.5f, 12, 19, 15.5f, 12, 20.5f);
        path.close();
        c.drawPath(path, p);
    }

    private void star() {
        Path path=new Path();
        for (int i=0;i<10;i++) {
            double a=-Math.PI/2+i*Math.PI/5;
            float r=i%2==0?10:4.5f, x=12+(float) Math.cos(a)*r, y=12+(float) Math.sin(a)*r;
            if (i==0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        c.drawPath(path, p);
    }
}
