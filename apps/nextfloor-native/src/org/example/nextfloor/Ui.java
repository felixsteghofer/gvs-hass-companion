package org.example.nextfloor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Lightweight native components matching the dark NextFloor navigation. */
final class Ui {
    static final int BG=0xff080d15,PANEL=0xff101822,CARD=0xff162330,TEXT=0xffedf4fa,MUTED=0xff899aaa,CYAN=0xff22c6e5;
    static GradientDrawable background(int color,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);if(border!=0)d.setStroke(1,border);return d;}
    static RippleDrawable ripple(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(0x304acfea),background(color,radius,0),background(Color.WHITE,radius,0));}
    static TextView text(Context c,String s,int size,int color){TextView t=new TextView(c);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setFontFeatureSettings("kern");t.setTypeface(Typeface.create("sans-serif",0));return t;}
    static TextView button(Context c,String label,Runnable action){TextView b=new TextView(c){@Override public void setEnabled(boolean value){super.setEnabled(value);setAlpha(value?1:.35f);}};b.setText(label);b.setTextColor(TEXT);b.setTextSize(14);b.setTypeface(Typeface.create("sans-serif-medium",0));b.setGravity(Gravity.CENTER);b.setPadding(12,0,12,0);b.setBackground(ripple(0xff203442,12));b.setClickable(true);b.setFocusable(true);b.setOnClickListener(v->action.run());return b;}
    static View iconButton(Context c,String icon,String description,Runnable action){Icon v=new Icon(c,icon);v.setContentDescription(description);v.setBackground(ripple(0xff14212d,14));v.setClickable(true);v.setFocusable(true);v.setOnClickListener(w->action.run());return v;}
    static final class Icon extends View {
        final String kind;final Paint p=new Paint(3);
        Icon(Context c,String k){super(c);kind=k;}
        @Override protected void onDraw(Canvas c){super.onDraw(c);c.save();c.translate((getWidth()-24)/2f,(getHeight()-24)/2f);p.setColor(TEXT);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);Path path=new Path();
            switch(kind){
                case "home":path.moveTo(3,10);path.lineTo(12,3);path.lineTo(21,10);path.moveTo(6,9);path.lineTo(6,21);path.lineTo(18,21);path.lineTo(18,9);break;
                case "settings":c.drawCircle(12,12,5,p);c.drawCircle(12,12,1.7f,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;c.drawLine(12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*10,12+(float)Math.sin(a)*10,p);}break;
                case "collapse":path.moveTo(14,6);path.lineTo(8,12);path.lineTo(14,18);break;
                case "expand":path.moveTo(10,6);path.lineTo(16,12);path.lineTo(10,18);break;
                case "close":path.moveTo(6,6);path.lineTo(18,18);path.moveTo(18,6);path.lineTo(6,18);break;
                case "reset":c.drawArc(5,5,20,20,40,285,false,p);path.moveTo(4,4);path.lineTo(4,10);path.lineTo(10,10);break;
                default:path.moveTo(3,9);path.lineTo(12,4);path.lineTo(21,9);path.lineTo(12,14);path.close();path.moveTo(3,14);path.lineTo(12,19);path.lineTo(21,14);break;
            }c.drawPath(path,p);c.restore();
        }
    }
    /** Real plan geometry, projected in Canvas for cheap, always-current navigation previews. */
    static final class FloorCard extends View {
        final Plan.Floor floor;final boolean compact;final Paint p=new Paint(3);boolean chosen;
        final List<float[][]> polygons=new ArrayList<>();float minU,maxU,minV,maxV;
        FloorCard(Context c,Plan.Floor f,boolean small,Runnable click){super(c);floor=f;compact=small;setContentDescription(f.name);setClickable(true);setFocusable(true);setOnClickListener(v->click.run());setForeground(new RippleDrawable(ColorStateList.valueOf(0x3038d4f2),null,background(Color.WHITE,18,0)));
            minU=minV=Float.MAX_VALUE;maxU=maxV=-Float.MAX_VALUE;
            for(Plan.Room r:f.rooms){float[][] q=new float[r.points.length][];for(int i=0;i<q.length;i++){q[i]=iso(r.points[i][0],r.points[i][1],0);minU=Math.min(minU,q[i][0]);maxU=Math.max(maxU,q[i][0]);minV=Math.min(minV,q[i][1]);maxV=Math.max(maxV,q[i][1]);}polygons.add(q);}
        }
        void chosen(boolean selected){chosen=selected;invalidate();}
        static float[] iso(float x,float z,float y){return new float[]{x*.866f-z*.50f,x*.28f+z*.485f-y*.75f};}
        private float[] point(float x,float z,float y,float scale,float ox,float oy){float[] a=iso(x,z,y);return new float[]{ox+a[0]*scale,oy+a[1]*scale};}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();RectF outer=new RectF(1,1,w-1,h-1);p.setStyle(Paint.Style.FILL);p.setShader(new LinearGradient(0,0,w,h,chosen?0xff193544:0xff14202e,0xff0d151f,Shader.TileMode.CLAMP));c.drawRoundRect(outer,18,18,p);p.setShader(null);
            if(compact){p.setColor(chosen?CYAN:MUTED);p.setTextSize(15);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(Paint.Align.CENTER);String name=floor.name.toLowerCase(Locale.ROOT);String shortName=name.contains("ober")?"OG":name.contains("erd")?"EG":name.contains("garage")?"GT":floor.name.substring(0,Math.min(2,floor.name.length()));c.drawText(shortName,w/2,h/2+5,p);}
            else{
                Path clip=new Path();clip.addRoundRect(outer,18,18,Path.Direction.CW);c.save();c.clipPath(clip);
                float scale=Math.min((w-24)/Math.max(1,maxU-minU),(h-42)/Math.max(1,maxV-minV));float ox=(w-(maxU-minU)*scale)/2-minU*scale,oy=12-minV*scale;
                p.setColor(0xff203341);p.setStrokeWidth(.6f);for(int i=-4;i<14;i++){c.drawLine(i*30,0,i*30+w*.6f,h,p);c.drawLine(0,i*27,w,i*27-w*.3f,p);}
                for(int j=0;j<polygons.size();j++){float[][] q=polygons.get(j);Path path=new Path();for(int i=0;i<q.length;i++){float x=ox+q[i][0]*scale,y=oy+q[i][1]*scale;if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();String mat=floor.rooms.get(j).json.optString("floor_material");p.setColor(mat.equals("wood")||mat.equals("oak")?0xff766e4d:0xff497b80);p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setColor(0xff61b4c4);p.setStrokeWidth(1.3f);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);}
                for(int i=0;i<floor.furniture.length();i++){JSONObject f=floor.furniture.optJSONObject(i);if(f==null)continue;float x=(float)f.optDouble("x"),z=(float)f.optDouble("z"),fw=(float)f.optDouble("w",.4),fd=(float)f.optDouble("d",.4);if(!inside(x,z))continue;float[] a=point(x-fw/2,z-fd/2,.2f,scale,ox,oy),b=point(x+fw/2,z-fd/2,.2f,scale,ox,oy),d=point(x-fw/2,z+fd/2,.2f,scale,ox,oy),e=point(x+fw/2,z+fd/2,.2f,scale,ox,oy);Path path=new Path();path.moveTo(a[0],a[1]);path.lineTo(b[0],b[1]);path.lineTo(e[0],e[1]);path.lineTo(d[0],d[1]);path.close();p.setColor(FloorView.isLight(f)?0xffb8d6ae:0xff263d54);c.drawPath(path,p);}
                p.setShader(new LinearGradient(0,h-44,0,h,0x000a111a,0xf00a111a,Shader.TileMode.CLAMP));c.drawRect(0,h-46,w,h,p);p.setShader(null);c.restore();
                p.setColor(TEXT);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(Paint.Align.CENTER);p.setTextSize(16);c.drawText(floor.name,w/2,h-15,p);
            }
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(chosen?2:1);p.setColor(chosen?CYAN:0xff2b3947);c.drawRoundRect(outer,18,18,p);p.setStyle(Paint.Style.FILL);
        }
        boolean inside(float x,float z){for(Plan.Room r:floor.rooms)if(r.contains(x,z))return true;return false;}
    }
}
