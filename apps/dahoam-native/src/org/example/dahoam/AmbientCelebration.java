package org.example.dahoam;

import android.graphics.*;
import java.util.Random;

/** Shared drawing state and effects for 16-second ambient loops. */
abstract class AmbientCelebration {
    static final int PERIOD_MS=16000;
    static final double TAU=2*Math.PI;
    static final int GOLD=0xffffca84, IVORY=0xffffe8be, ROSE=0xffee996c;
    static final int CORAL=0xffff698c, AQUA=0xff4cebdc, LILAC=0xffbc92ff;
    final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint light=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path star=new Path();
    final float[] seeds=new float[64];

    abstract void draw(Canvas canvas,long millis);

    AmbientCelebration() {
        ink.setStrokeCap(Paint.Cap.ROUND);
        light.setShader(new RadialGradient(0,0,1,new int[]{0xffffcc83,0x55ffac53,0x00ff9933},
                new float[]{0,.32f,1}, Shader.TileMode.CLAMP));
        Random random=new Random(42);
        for (int i=0;i<seeds.length;i++) seeds[i]=random.nextFloat();

        star.moveTo(0,-1);
        star.quadTo(.06f,-.08f,.75f,0);
        star.quadTo(.06f,.08f,0,1);
        star.quadTo(-.06f,.08f,-.75f,0);
        star.quadTo(-.06f,-.08f,0,-1);
    }

    final void glow(Canvas c,float x,float y,float radius,int alpha) {
        c.save();
        c.translate(x,y);
        c.scale(radius,radius);
        light.setAlpha(alpha);
        c.drawCircle(0,0,1,light);
        c.restore();
    }

    final void fireworks(Canvas c,long millis) {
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
    final void ribbon(Canvas c,double cycle,boolean lower) {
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
