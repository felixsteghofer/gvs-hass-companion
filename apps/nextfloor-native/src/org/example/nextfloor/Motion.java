package org.example.nextfloor;

/** Time-based, interruptible tweens: independent of refresh rate, with exact settled endpoints. */
final class Motion {
    static float ease(float t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
    static float angle(float from,float to){float d=(to-from)%360;if(d>180)d-=360;if(d<-180)d+=360;return from+d;}
    static final class Value {
        float from,to,value;long start,duration;
        Value(float initial){jump(initial);}
        float at(long now){if(duration==0||now>=start+duration){value=to;return value;}value=from+(to-from)*ease((now-start)/(float)duration);return value;}
        void jump(float target){from=to=value=target;duration=0;}
        void move(float target,long now,long ms){float current=at(now);if(Math.abs(target-to)<.00001f&&active(now))return;from=current;to=target;start=now;duration=Math.abs(current-target)<.00001f?0:ms;if(ms==0)jump(target);}
        boolean active(long now){return duration>0&&now<start+duration;}
    }
}
