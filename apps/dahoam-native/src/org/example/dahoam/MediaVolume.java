package org.example.dahoam;

/** Integer percent arithmetic avoids float drift and emphasises the everyday quiet range. */
final class MediaVolume {
    static int percent(double value) {
        return Double.isFinite(value)&&value>=0&&value<=1?(int) Math.round(value*100):-1;
    }

    // Three quarters of the track cover 0–20%; the final quarter reaches 100%.
    static int position(int percent) {
        int n=Math.max(0, Math.min(100, percent));
        return n<=20?(int) Math.round(n*37.5):750+(int) Math.round((n-20)*250./80);
    }

    static int at(int position) {
        int n=Math.max(0, Math.min(1000, position));
        return n<=750?(int) Math.round(n/37.5):20+(int) Math.round((n-750)*80./250);
    }

    static double step(double value, int direction) {
        return step(value, direction, 1);
    }

    /** ``amount`` percent quieter or louder, clamped to 0–100; NaN while the level is unknown. */
    static double step(double value, int direction, int amount) {
        int pct=percent(value);
        return pct<0?Double.NaN:Math.max(0, Math.min(100, pct+(direction<0?-amount:amount)))/100.;
    }
}
