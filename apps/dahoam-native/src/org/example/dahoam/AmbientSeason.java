package org.example.dahoam;

import android.graphics.*;

/** Seasonal illustrations stay above the two-row date and below the calendar status. */
final class AmbientSeason extends AmbientCelebration {
    private static final int MINT=0xff93dfc5, PINK=0xffffa7ac, SNOW=0xffe6f7f5;
    private final AmbientHoliday holiday;
    private final String greeting, year;
    private final Path fir=new Path(), egg=new Path();

    AmbientSeason(AmbientHoliday holiday,int currentYear) {
        this.holiday=holiday;
        boolean eve=holiday==AmbientHoliday.NEW_YEAR_EVE;
        year=String.valueOf(currentYear+(eve?1:0));
        greeting=holiday==AmbientHoliday.CHRISTMAS?"Frohe Weihnachten!":
                holiday==AmbientHoliday.EASTER?"Frohe Ostern!":
                eve?"Guten Rutsch ins Jahr":"Frohes neues Jahr";
        ink.setTypeface(Typeface.create("serif",Typeface.ITALIC));
        ink.setTextAlign(Paint.Align.CENTER);
        fir.moveTo(0,-39);
        fir.quadTo(10,-16,26,0);
        fir.quadTo(0,7,-26,0);
        fir.quadTo(-10,-16,0,-39);
        egg.moveTo(0,-35);
        egg.cubicTo(24,-35,46,33,0,33);
        egg.cubicTo(-46,33,-24,-35,0,-35);
    }

    @Override void draw(Canvas c,long millis) {
        double cycle=(millis%PERIOD_MS)/(double)PERIOD_MS;
        double phase=cycle*TAU;
        boolean winter=holiday==AmbientHoliday.CHRISTMAS;
        boolean spring=holiday==AmbientHoliday.EASTER;
        for (int side=0;side<2;side++) {
            c.save();
            if (side==1) {
                c.translate(AmbientLayout.WIDTH,0);
                c.scale(-1,1);
            }
            double t=phase+side*2;
            if (winter) {
                tree(c,83,147,.76f,t);
                tree(c,245,143,.62f,t+1);
                tree(c,161,146,1.15f,t+2);
                for (int i=0;i<seeds.length;i++) {
                    float u=(float)((cycle*(1+i%3)+seeds[i])%1);
                    float x=12+i*6+14*wave(t*2+i);
                    ink.setColor(SNOW);
                    ink.setAlpha((int)(210*Math.sin(Math.PI*u)));
                    c.drawCircle(x,u*155,1+i%3,ink);
                }
            } else if (spring) {
                garden(c,t);
            } else ribbon(c,cycle+side*.37,false);
            c.translate(0,AmbientLayout.HEIGHT);
            c.scale(1,-1);
            if (!spring) ribbon(c,cycle+side*.23+.5,true);
            else for (int i=0;i<12;i++)
                flower(c,34+39*i,22+16*wave(i*4+t),t+i,1-i*.05f);
            c.restore();
        }
        ink.setColor(IVORY);
        ink.setTextSize(58);
        if (spring) {
            c.drawText(greeting,770,105,ink);
            bunny(c,phase);
        } else if (winter) {
            c.drawText(greeting,720,105,ink);
            sparkle(c,425,84,15+4*wave(phase*3));
            sparkle(c,1015,84,15-4*wave(phase*3));
        } else {
            fireworks(c,millis);
            ink.setColor(IVORY);
            ink.setTextSize(39);
            c.drawText(greeting,720,58,ink);
            ink.setColor(GOLD);
            ink.setTextSize(94);
            c.drawText(year,720,142,ink);
            sparkle(c,574,109,13+5*wave(phase*3));
            sparkle(c,866,109,13-5*wave(phase*3));
        }
    }

    private static float wave(double phase) {
        return (float)Math.sin(phase);
    }

    private void sparkle(Canvas c,float x,float y,float size) {
        glow(c,x,y,size*2,145);
        c.save();
        c.translate(x,y);
        c.scale(size,size);
        ink.setColor(IVORY);
        c.drawPath(star,ink);
        c.restore();
    }

    private void tree(Canvas c,float x,float y,float size,double t) {
        c.save();
        c.translate(x,y);
        c.scale(size,size);
        for (int i=0;i<3;i++) {
            c.save();
            c.translate(0,-i*25);
            c.scale(1.6f-i*.3f,1);
            ink.setColor(i==0?0xff217061:i==1?0xff32957b:0xff56b698);
            c.drawPath(fir,ink);
            c.restore();
            for (int j=-1;j<=1;j++) {
                float px=j*(23-5*i), py=-25*i-6-4*Math.abs(j);
                glow(c,px,py,12,120+(int)(100*wave(4*t+i+j)));
                ink.setColor((j+i)%2==0?IVORY:CORAL);
                c.drawCircle(px,py,3,ink);
            }
        }
        sparkle(c,0,-93,13+3*wave(3*t));
        c.restore();
    }

    private void garden(Canvas c,double t) {
        for (int i=0;i<9;i++) {
            float x=53+36*i, y=54+22*wave(i*5)+6*wave(t*2+i);
            ink.setColor(0xff529e81);
            ink.setStrokeWidth(3);
            c.drawLine(x,131,x+7*wave(t+i),y,ink);
            flower(c,x+7*wave(t+i),y,t+i,1);
        }
        for (int i=0;i<5;i++) {
            c.save();
            c.translate(74+i*60,106+7*wave(i*4));
            c.rotate(13*wave(t*2+i*3));
            ink.setColor(i%3==0?MINT:i%3==1?PINK:LILAC);
            c.drawPath(egg,ink);
            ink.setColor(IVORY);
            ink.setStrokeWidth(4);
            for (int j=-2;j<2;j++)
                c.drawLine(j*11,5+6*(j&1),(j+1)*11,11-6*(j&1),ink);
            for (int j=-1;j<=1;j++) c.drawCircle(j*13,-7,3,ink);
            c.restore();
        }
    }

    private void flower(Canvas c,float x,float y,double t,float size) {
        c.save();
        c.translate(x,y);
        c.rotate(22*wave(2*t));
        c.scale(size,size);
        ink.setColor(SNOW);
        for (int i=0;i<5;i++) {
            c.drawCircle(0,-8,5,ink);
            c.rotate(72);
        }
        ink.setColor(GOLD);
        c.drawCircle(0,0,5,ink);
        c.restore();
    }

    private void bunny(Canvas c,double t) {
        c.save();
        float hop=Math.max(0,wave(3*t));
        c.translate(535,106-16*hop);
        c.rotate(6*wave(t*2));
        for (int side=-1;side<=1;side+=2) {
            c.save();
            c.translate(side*13,-17);
            c.rotate(side*(16+10*wave(4*t+side)));
            c.scale(1,2.6f);
            ink.setColor(SNOW);
            c.drawCircle(0,-8,11,ink);
            ink.setColor(PINK);
            c.drawCircle(0,-8,6,ink);
            c.restore();
        }
        ink.setColor(SNOW);
        c.drawCircle(0,0,33,ink);
        for (int side=-1;side<=1;side+=2) {
            ink.setColor(PINK);
            c.drawCircle(side*21,8,5,ink);
            ink.setColor(0xff323243);
            ink.setStrokeWidth(5);
            float eye=Math.min(3,30*Math.abs(wave(t*3)));
            c.drawLine(side*12,-4-eye,side*12,-4+eye,ink);
        }
        ink.setColor(0xffd67580);
        c.drawCircle(0,5,4,ink);
        c.restore();
    }
}
