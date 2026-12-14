package org.example.dahoam;

import android.graphics.Canvas;
import android.graphics.Paint;
import static org.example.dahoam.AmbientElements.*;

/** Fixed composition in 1440 × 720 design coordinates. All elements share the same pixel shift. */
final class AmbientLayout {
    static final int WIDTH=1440, HEIGHT=720;

    /** Each element draws relative to its own origin, with isolated canvas and paint state. */
    interface Element {
        void draw(Canvas canvas, AmbientElements.Style style, AmbientFrame frame);
    }

    private static final class Placement {
        final Element element;
        final int x, y;
        final Paint.Align align;

        Placement(Element element, int x, int y) {
            this(element,x,y,Paint.Align.LEFT);
        }

        Placement(Element element, int x, int y, Paint.Align align) {
            this.element=element;
            this.x=x;
            this.y=y;
            this.align=align;
        }

        void draw(Canvas canvas, Style style, AmbientFrame frame) {
            int save=canvas.save();
            try {
                int shift=0;
                if (frame.twoWeatherRows()&&(element==DATE||element==CLOCK||element==CURRENT_WEATHER)) shift=-56;
                canvas.translate(x,y+shift);
                style.reset(align);
                element.draw(canvas,style,frame);
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }

    private static final Placement[] WITH_AGENDA={
        new Placement(DATE,86,264),
        new Placement(CLOCK,73,481),
        new Placement(CURRENT_WEATHER,86,566),
        new Placement(TOMORROW,86,566),
        new Placement(divider(2,414),719,153),
        new Placement(NEXT_EVENT,781,220),
        new Placement(LATER_EVENTS,781,377),
        new Placement(CALENDAR_STATUS,781,625)
    };

    private static final Placement[] CLOCK_ONLY={
        new Placement(DATE,720,264,Paint.Align.CENTER),
        new Placement(CLOCK,720,481,Paint.Align.CENTER),
        new Placement(CURRENT_WEATHER,720,566,Paint.Align.CENTER),
        new Placement(TOMORROW,720,566,Paint.Align.CENTER),
        new Placement(CALENDAR_STATUS,720,565,Paint.Align.CENTER)
    };

    private final Style style=new Style();

    void draw(Canvas canvas, AmbientFrame frame) {
        Placement[] layout=frame.events.isEmpty()?CLOCK_ONLY:WITH_AGENDA;
        for (Placement placement:layout) placement.draw(canvas,style,frame);
    }
}
