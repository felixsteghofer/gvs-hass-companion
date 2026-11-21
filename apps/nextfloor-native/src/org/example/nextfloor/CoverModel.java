package org.example.nextfloor;

import org.json.*;
import java.util.*;

/** Independent movable cover surfaces; unknown positions never become a fabricated closed state. */
final class CoverModel {
    final Plan.Floor floor;final Plan.Room room;final String entity;final boolean garage;
    final float x,z,width,height,sill,rotation,normalX,normalZ;
    final Motion.Value position=new Motion.Value(0);float tilt=50;boolean known;
    CoverModel(Plan.Floor f,Plan.Room r,JSONObject o){floor=f;room=r;entity=o.optString("cover");garage=o.optString("type").equals("garage");int edge=o.optInt("edge");float[] a=r.points[edge],b=r.points[(edge+1)%r.points.length];float len=(float)Math.hypot(b[0]-a[0],b[1]-a[1]),dx=(b[0]-a[0])/len,dz=(b[1]-a[1])/len;float offset=(float)o.optDouble("offset");x=a[0]+dx*offset;z=a[1]+dz*offset;width=(float)o.optDouble("width",1);height=(float)o.optDouble("height",2.1);sill=(float)o.optDouble("sill",0);rotation=(float)-Math.toDegrees(Math.atan2(dz,dx));float nx=-dz,nz=dx;if((r.x-x)*nx+(r.z-z)*nz<0){nx=-nx;nz=-nz;}normalX=nx;normalZ=nz;}
    static List<CoverModel> list(Plan.Floor f){List<CoverModel> out=new ArrayList<>();for(int i=0;i<f.openings.length();i++){JSONObject o=f.openings.optJSONObject(i);if(o==null||!Plan.entity(o.optString("cover")))continue;Plan.Room r=f.room(o.optString("room_id"));int edge=o.optInt("edge",-1);if(r!=null&&edge>=0&&edge<r.points.length&&Math.hypot(r.points[(edge+1)%r.points.length][0]-r.points[edge][0],r.points[(edge+1)%r.points.length][1]-r.points[edge][1])>.001)out.add(new CoverModel(f,r,o));}return out;}
    static float reportedPosition(JSONObject state){if(state==null)return Float.NaN;String s=state.optString("state");if(s.equals("unknown")||s.equals("unavailable"))return Float.NaN;JSONObject a=state.optJSONObject("attributes");double n=a==null?Double.NaN:a.optDouble("current_position",Double.NaN);if(!Double.isNaN(n)&&!Double.isInfinite(n))return Math.max(0,Math.min(100,(float)n));if(s.equals("closed"))return 0;return Float.NaN;}
    boolean update(JSONObject state,long now,boolean animate){float p=reportedPosition(state);boolean wasKnown=known;known=!Float.isNaN(p);if(known){if(!wasKnown||!animate)position.jump(p);else position.move(p,now,650);}JSONObject attrs=state==null?null:state.optJSONObject("attributes");float next=attrs==null?50:(float)attrs.optDouble("current_tilt_position",50);next=Math.max(0,Math.min(100,next));boolean changed=Math.abs(next-tilt)>.1;tilt=next;return changed;}
    FloorView.Mesh frame(){FloorView.Mesh m=new FloorView.Mesh();int c=0xff37798e;for(float dx:new float[]{-width/2,width/2})m.localBox(x,z,rotation,dx,sill+height/2,0,.045f,height+.06f,.07f,c);for(float y:new float[]{sill,sill+height})m.localBox(x,z,rotation,0,y,0,width,.045f,.07f,c);return m;}
    FloorView.Mesh panel(){FloorView.Mesh m=new FloorView.Mesh();int count=garage?6:16;float slatDepth=garage?.065f:.11f;double angle=Math.toRadians((tilt-50)*1.45);for(int i=0;i<count;i++){float center=garage?(i+.5f)/count*height:-(i+.5f)/count;float h=garage?height/count-.018f:.045f;
            if(garage){m.localBox(x,z,rotation,0,center,0,width-.08f,h,slatDepth,0xff8196a2);}
            else{float[] a=point(-width/2+.035f,center-(float)Math.sin(angle)*.025f,-(float)Math.cos(angle)*slatDepth/2),b=point(width/2-.035f,center-(float)Math.sin(angle)*.025f,-(float)Math.cos(angle)*slatDepth/2),c=point(width/2-.035f,center+(float)Math.sin(angle)*.025f,(float)Math.cos(angle)*slatDepth/2),d=point(-width/2+.035f,center+(float)Math.sin(angle)*.025f,(float)Math.cos(angle)*slatDepth/2);m.quad(a,b,c,d,i%2==0?0xff9ab7bf:0xff7698a5);}
        }return m;}
    float[] point(float dx,float y,float depth){double a=Math.toRadians(rotation);return new float[]{x+(float)(dx*Math.cos(a)+depth*Math.sin(a)),y,z+(float)(-dx*Math.sin(a)+depth*Math.cos(a))};}
}
