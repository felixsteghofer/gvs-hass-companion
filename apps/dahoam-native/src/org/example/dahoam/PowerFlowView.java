package org.example.dahoam;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

/** Static, accessible power-flow diagram; every number comes from its configured HA sensor. */
final class PowerFlowView extends View {
    static final class Node {
        final String role, value;
        Node(String r, String v) {
            role=r;
            value=v;
        }
    }

    private final List<Node> nodes;
    private final Paint paint=new Paint(3);
    PowerFlowView(Context c, List<Node> nodes) {
        super(c);
        this.nodes=nodes;
        StringBuilder description=new StringBuilder("Leistungsfluss");
        for (Node node:nodes) description.append(" · ").append(node.role).append(": ").append(node.value);
        setContentDescription(description.toString());
    }

    private String label(String role) {
        return role.equals("grid")?"Netz":role.equals("solar")?"PV":role.equals("battery")?"Batterie":role.equals("home")?"Haus":role;
    }

    private void text(Canvas c, String text, float x, float y, int size, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(Widgets.dp(getContext(), size));
        paint.setTextAlign(Paint.Align.CENTER);
        float width=getWidth()*.42f;
        while (text.length()>2&&paint.measureText(text)>width) text=text.substring(0, text.length()-2)+"…";
        c.drawText(text, x, y, paint);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float cx=getWidth()/2f, cy=getHeight()/2f, r=Widgets.dp(getContext(), 36);
        for (Node node:nodes) {
            float x=node.role.equals("grid")?getWidth()*.16f:node.role.equals("home")?getWidth()*.84f:cx,
                    y=node.role.equals("solar")?getHeight()*.15f:node.role.equals("battery")?getHeight()*.78f:cy;
            int color=node.role.equals("solar")?Widgets.AMBER:node.role.equals("battery")?Widgets.GREEN:Widgets.CYAN;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Widgets.dp(getContext(), 2));
            paint.setColor(Widgets.LINE);
            c.drawLine(cx, cy, x, y, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Widgets.PANEL);
            c.drawCircle(x, y, r+3, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color);
            c.drawCircle(x, y, r, paint);
            text(c, label(node.role), x, y+5, 18, color);
            text(c, node.value, x, y+r+Widgets.dp(getContext(), 26), 17, Widgets.TEXT);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Widgets.CYAN);
        c.drawCircle(cx, cy, Widgets.dp(getContext(), 5), paint);
    }
}
