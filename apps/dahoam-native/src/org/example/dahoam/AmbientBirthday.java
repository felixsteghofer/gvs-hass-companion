package org.example.dahoam;

import android.graphics.*;
import java.util.Random;

/** Opt-in birthday layer in AmbientLayout coordinates. One seamless, time-based loop. */
final class AmbientBirthday {
    enum Theme { FIREWORKS, TEDDY }
    private final String greeting;
    private final float iconX;
    private final boolean teddy;
    private final Path balloon=new Path(), string=new Path(), hat=new Path(), smile=new Path(), heart=new Path();
    static final int PERIOD_MS=16000;
    private static final double TAU=2*Math.PI;
    private static final int GOLD=0xffffca84, IVORY=0xffffe8be, ROSE=0xffee996c;
    private static final int CORAL=0xffff698c, AQUA=0xff4cebdc, LILAC=0xffbc92ff;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint light=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cake=new Path(), flame=new Path(), star=new Path();
    private final float[] seeds=new float[64];

    AmbientBirthday(String firstName, Theme theme) {
        String name=firstName==null?"":firstName.trim().replaceAll("\\s+"," ");
        greeting=name.isEmpty()?"Alles Gute zum Geburtstag!":name+" hat Geburtstag!";
        teddy=theme==Theme.TEDDY;
        ink.setTypeface(teddy?Typeface.create("sans-serif-medium",Typeface.NORMAL)
                :Typeface.create("serif",Typeface.ITALIC));
        ink.setTextSize(48);
        float width=ink.measureText(greeting);
        if (width>490) ink.setTextSize(48*490/width);
        iconX=-Math.min(490,width)/2-(teddy?20:12);
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setStrokeCap(Paint.Cap.ROUND);
        light.setShader(new RadialGradient(0,0,1,new int[]{0xffffcc83,0x55ffac53,0x00ff9933},
                new float[]{0,.32f,1}, Shader.TileMode.CLAMP));
        Random random=new Random(42);
        for (int i=0;i<seeds.length;i++) seeds[i]=random.nextFloat();

        balloon.moveTo(0,30);
        balloon.cubicTo(-32,12,-32,-29,0,-29);
        balloon.cubicTo(32,-29,32,12,0,30);
        balloon.lineTo(4,35);
        balloon.lineTo(-4,35);
        balloon.lineTo(0,30);
        string.moveTo(0,32);
        string.cubicTo(-9,44,9,54,-3,69);
        hat.moveTo(-18,-16);
        hat.lineTo(3,-51);
        hat.lineTo(14,-15);
        heart.moveTo(0,9);
        heart.cubicTo(-22,-7,-6,-15,0,-6);
        heart.cubicTo(6,-15,22,-7,0,9);
        smile.moveTo(-6,13);
        smile.quadTo(0,20,6,13);

        cake.moveTo(-32,24);
        cake.lineTo(32,24);
        cake.moveTo(-26,24);
        cake.lineTo(-26,3);
        cake.quadTo(-26,-2,-21,-2);
        cake.lineTo(21,-2);
        cake.quadTo(26,-2,26,3);
        cake.lineTo(26,24);
        cake.moveTo(-26,6);
        for (int i=-26;i<26;i+=13) cake.quadTo(i+6.5f,17,i+13,6);
        for (int i=-14;i<=14;i+=14) {
            cake.moveTo(i,-2);
            cake.lineTo(i,i==0?-19:-13);
        }
        flame.moveTo(0,0);
        flame.cubicTo(-7,-1,-2,-8,1,-13);
        flame.cubicTo(1,-8,7,-2,0,0);
        star.moveTo(0,-1);
        star.quadTo(.06f,-.08f,.75f,0);
        star.quadTo(.06f,.08f,0,1);
        star.quadTo(-.06f,.08f,-.75f,0);
        star.quadTo(-.06f,-.08f,0,-1);
    }

    private void glow(Canvas c,float x,float y,float radius,int alpha) {
        c.save();
        c.translate(x,y);
        c.scale(radius,radius);
        light.setAlpha(alpha);
        c.drawCircle(0,0,1,light);
        c.restore();
    }

    void draw(Canvas c,long millis) {
        double cycle=(millis%PERIOD_MS)/(double)PERIOD_MS;
        double phase=cycle*TAU;
        ink.setStyle(Paint.Style.FILL);
        for (int side=0;side<2;side++) {
            c.save();
            if (side==1) {
                c.translate(AmbientLayout.WIDTH,0);
                c.scale(-1,1);
            }
            if (teddy) balloons(c,phase+side*2);
            else ribbon(c,cycle+side*.37,false);
            c.translate(0,AmbientLayout.HEIGHT);
            c.scale(1,-1);
            ribbon(c,cycle+side*.23+.5,true);
            c.restore();
        }
        if (!teddy) fireworks(c,millis);
        c.save();
        c.translate(720,85+(float)Math.sin(phase*2)*2);
        ink.setColor(IVORY);
        c.drawText(greeting,44,14,ink);
        c.translate(iconX,0);
        if (teddy) bear(c,phase);
        else candles(c,phase);
        c.restore();
    }

    private void fireworks(Canvas c,long millis) {
        // Offset the opening pair across the seam so the loop starts mid-celebration.
        int now=(int)(millis%PERIOD_MS);
        burst(c,now,15440,154,75,92,CORAL);
        burst(c,now,15680,1230,82,82,AQUA);
        burst(c,now,480,1328,58,51,GOLD);
        burst(c,now,2910,303,85,69,LILAC);
        burst(c,now,4540,1331,75,95,CORAL);
        burst(c,now,5110,1164,62,60,GOLD);
        burst(c,now,7350,107,79,80,AQUA);
        burst(c,now,7840,257,69,67,CORAL);
        burst(c,now,10000,1211,78,91,LILAC);
        burst(c,now,11900,212,77,90,GOLD);
        burst(c,now,12450,1312,78,86,AQUA);
    }

    private void candles(Canvas c,double phase) {
        ink.setColor(GOLD);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(2.4f);
        c.drawPath(cake,ink);
        ink.setStyle(Paint.Style.FILL);
        for (int x=-14;x<=14;x+=14) {
            double t=phase*11+x;
            float pulse=(float)(.12*Math.sin(t)+.07*Math.sin(phase*23-x));
            int y=x==0?-23:-17;
            glow(c,x,y-6,29+20*pulse,105+(int)(160*pulse));
            c.save();
            c.translate(x,y);
            c.rotate((float)(8*Math.sin(t)+5*Math.cos(phase*17+x)));
            c.scale(1,1+pulse);
            ink.setColor(IVORY);
            c.drawPath(flame,ink);
            c.restore();
        }
    }

    private void balloons(Canvas c,double phase) {
        for (int i=0;i<9;i++) {
            float size=3+(float)Math.sin(phase*2+i)*2;
            c.save();
            c.translate(35+41*i,30+seeds[i]*98);
            c.scale(size,size);
            ink.setColor(IVORY);
            c.drawPath(star,ink);
            c.restore();
        }
        balloon(c,102,77,.86f,phase,0xffa4ded9);
        balloon(c,213,72,.92f,phase+2,0xffffda8b);
        balloon(c,156,52,1.12f,phase+4,0xffff9eab);
        balloon(c,308,90,.63f,phase+1,0xffc9b2f3);
    }

    private void balloon(Canvas c,int x,int y,float scale,double phase,int color) {
        c.save();
        c.translate(x+9*(float)Math.sin(phase),y+9*(float)Math.cos(phase*2));
        c.scale(scale,scale);
        c.rotate(10*(float)Math.sin(phase*2));
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.6f);
        ink.setColor(0x99ffe8be);
        c.drawPath(string,ink);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        c.drawPath(balloon,ink);
        ink.setColor(0xaaffffff);
        c.drawCircle(-10,-15,4,ink);
        c.drawCircle(-15,-8,1.8f,ink);
        c.restore();
    }

    private static float ease(double t) {
        float u=(float)Math.max(0,Math.min(1,t));
        return u*u*(3-2*u);
    }

    private static float hop(double t) {
        return (float)Math.max(0,4*t*(1-t));
    }

    private void bear(Canvas c,double phase) {
        // Eight-second routine: wave, double hop, peekaboo and a heart.
        double t=(phase/TAU*16+.7)%8;
        float wave=ease(t/.3)*ease((2.1-t)/.3);
        float hide=ease((t-3.85)/.38)*ease((5.05-t)/.24);
        float jump=hop((t-2.22)/.54)+.65f*hop((t-2.8)/.43)+hop((t-4.95)/.6);
        float sway=(float)Math.sin(phase*8);
        float tilt=9*sway-9*wave+6*jump;
        int fur=0xffe6ae76, cocoa=0xff492b29;
        c.translate(4*sway,1+3*(float)Math.sin(phase*16)-16*jump+4*hide);
        ink.setColor(0xffc68b56);
        c.drawCircle(0,38,23,ink);
        ink.setColor(IVORY);
        c.drawCircle(0,43,14,ink);
        c.save();
        c.rotate(tilt);
        for (int x=-23;x<=23;x+=46) {
            ink.setColor(fur);
            c.drawCircle(x,-16,13,ink);
            ink.setColor(0xffbb7657);
            c.drawCircle(x,-16,8,ink);
        }
        ink.setColor(fur);
        c.drawCircle(0,0,29,ink);
        ink.setColor(IVORY);
        c.drawCircle(0,10,12,ink);
        ink.setColor(cocoa);
        c.drawCircle(0,6,4,ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(2);
        c.drawPath(smile,ink);
        ink.setStyle(Paint.Style.FILL);
        float laugh=Math.max(jump,ease((t-5)/.2)*ease((6.2-t)/.3));
        if (laugh>0) {
            c.save();
            c.translate(0,14);
            c.scale(1,laugh);
            c.drawCircle(0,0,6,ink);
            ink.setColor(0xffff9187);
            c.drawCircle(0,3,3,ink);
            c.restore();
        }
        float blink=Math.min(1,10*Math.abs((float)Math.cos(phase*4)));
        float wink=ease((t-6.15)/.12)*ease((6.65-t)/.12);
        for (int x=-12;x<=12;x+=24) {
            ink.setColor(0xffff9187);
            c.drawCircle(x*1.5f,7,5,ink);
            ink.setColor(cocoa);
            c.save();
            c.translate(x,-3);
            c.scale(1,.2f+.8f*blink*(x<0?1-wink:1));
            c.drawCircle(0,0,3.3f,ink);
            c.restore();
        }
        c.translate(0,-16);
        c.rotate(6*(float)Math.sin(phase*16)-tilt*.4f);
        c.translate(0,16);
        ink.setColor(0xff94dacf);
        c.drawPath(hat,ink);
        ink.setColor(IVORY);
        c.drawCircle(3,-51,5,ink);
        c.drawCircle(-2,-33,2.5f,ink);
        c.drawCircle(5,-23,2.5f,ink);
        c.drawCircle(-9,-22,2.5f,ink);
        c.restore();

        float wag=(float)Math.sin(TAU*2*t);
        for (int side=-1;side<=1;side+=2) {
            float lift=side<0?wave:0;
            float x=side*(25+lift*(18+7*wag)+jump*8-12*hide);
            float y=35-lift*(37+5*(float)Math.cos(TAU*2*t))-38*hide-14*jump;
            ink.setColor(0xffc68b56);
            ink.setStrokeWidth(18);
            c.drawLine(side*15,36,x,y,ink);
            c.save();
            c.translate(x,y);
            c.rotate(side*15+lift*28*wag);
            ink.setColor(fur);
            c.drawCircle(0,0,13,ink);
            if (hide<1) {
                ink.setColor(0xffb56c54);
                ink.setAlpha((int)(255*(1-hide)));
                c.drawCircle(0,3,5,ink);
                for (int i=-1;i<=1;i++) c.drawCircle(i*6,-6+Math.abs(i)*2,2.2f,ink);
            }
            c.restore();
        }
        float love=ease((t-6.16)/.22)*ease((7.65-t)/.42);
        if (love>0) {
            c.save();
            c.translate(-42-10*love,3-36*(float)(t-6.16));
            c.rotate(-14);
            c.scale(love,love);
            ink.setColor(0xffff8199);
            c.drawPath(heart,ink);
            c.restore();
        }
    }

    private void burst(Canvas c,int now,int start,int cx,int cy,int radius,int color) {
        int age=(now-start+PERIOD_MS)%PERIOD_MS;
        if (age>=2400) return;
        float t=age/2400f;
        float flash=Math.max(0,1-6*t);
        glow(c,cx,cy,radius*(.4f+t),(int)(165*flash));
        // Fast expansion slows into a shower of embers. Short history samples
        // draw tapered, curved trails without retaining particles between frames.
        for (int i=0;i<48;i++) {
            float seed=seeds[(i+cx)%seeds.length];
            float life=t/(.68f+.32f*seed);
            if (life>=1) continue;
            double angle=TAU*(i+seed*.55)/48+cx;
            float length=radius*(.78f+.24f*seed)*(i%3==0?.58f:1);
            float dx=length*(float)Math.cos(angle);
            float dy=length*(float)Math.sin(angle)*.84f;
            // Dissolve before reaching the date and first appointment.
            float bottom=cy+dy*(1-(float)Math.exp(-5*t))+radius*.67f*t*t;
            if (bottom>=164) continue;
            float fade=Math.min(Math.min(1,(1-life)*1.8f),(164-bottom)/22);
            float sparkle=(float)(.8+.2*Math.cos(37*life+seed*TAU));
            float x=0,y=0;
            ink.setColor(i%3==0?GOLD:color);
            for (int j=4;j>=0;j--) {
                float u=Math.max(0,t-j*.044f);
                float spread=1-(float)Math.exp(-5*u);
                float px=cx+dx*spread;
                float py=cy+dy*spread+radius*.67f*u*u;
                if (j<4) {
                    ink.setStrokeWidth(2.2f-j*.45f);
                    ink.setAlpha((int)((185-48*j)*fade));
                    c.drawLine(x,y,px,py,ink);
                }
                x=px;
                y=py;
            }
            ink.setAlpha((int)(248*fade*sparkle));
            c.drawCircle(x,y,2.4f*fade,ink);
            ink.setColor(IVORY);
            ink.setAlpha((int)(240*fade*sparkle));
            c.drawCircle(x,y,1.15f*fade,ink);
        }
    }

    // A pair of fine strands with a travelling highlight and loose sparks.
    private void ribbon(Canvas c,double cycle,boolean lower) {
        double phase=TAU*cycle;
        float width=lower?570:416;
        for (int strand=0;strand<2;strand++) {
            float lastX=0,lastY=0;
            ink.setStrokeWidth(1.2f);
            for (int i=0;i<=64;i++) {
                float u=i/64f;
                float x=u*width;
                float y=height(u,phase,strand,lower);
                ink.setColor(strand==0?GOLD:ROSE);
                double wave=.5+.5*Math.cos(TAU*u-phase);
                ink.setAlpha((int)((1-u*u)*(28+128*wave*wave)));
                if (i>0) c.drawLine(lastX,lastY,x,y,ink);
                lastX=x;
                lastY=y;
            }
        }
        for (int i=0;i<seeds.length;i++) {
            double t=cycle+i/(double)seeds.length;
            float u=(float)(t-Math.floor(t));
            float x=u*width;
            float y=height(u,phase,i%2,lower)+(seeds[i]-.5f)*(lower?36:76);
            double shimmer=.5+.5*Math.cos(phase*4+31*seeds[i]);
            float intensity=(float)(Math.sin(Math.PI*u)*(.4+.6*shimmer));
            float r=(.8f+seeds[i]*1.8f)*intensity;
            ink.setColor(i%3==0?IVORY:GOLD);
            ink.setAlpha((int)(255*intensity));
            if (intensity<.01f) continue;
            if (i%9==0) {
                glow(c,x,y,26*intensity+1,(int)(115*intensity));
                c.save();
                c.translate(x,y);
                c.scale(6*r,6*r);
                c.drawPath(star,ink);
                c.restore();
            } else c.drawCircle(x,y,r,ink);
        }
    }

    private static float height(float u,double phase,int strand,boolean lower) {
        float arc=(lower?28:90)*(1-u)*(1-u);
        return 32+arc+(float)((lower?12:23)*Math.sin(7*u+phase+strand*1.6));
    }
}
