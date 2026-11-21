package org.example.nextfloor;

import org.json.*;
import java.util.*;

/** Low-poly roof sections from NextFloor's coordinates, pitches and solar-field configuration. */
final class Roof {
    static final class Part {
        final JSONObject json;final Plan.Floor owner;final String id,shape;final boolean alongX,flip;
        final float x0,x1,z0,z1,u0,u1,width,eaveA,eaveB,gradA,gradB,ridge,overhang;
        int panelsBuilt;
        Part(JSONObject s,Plan p,float defaultOverhang){
            json=s;id=s.optString("id");shape=s.optString("shape","gable");alongX=s.optString("axis","x").equals("x");flip=s.optBoolean("flip");
            x0=(float)Math.min(s.optDouble("x0"),s.optDouble("x1"));x1=(float)Math.max(s.optDouble("x0"),s.optDouble("x1"));z0=(float)Math.min(s.optDouble("z0"),s.optDouble("z1"));z1=(float)Math.max(s.optDouble("z0"),s.optDouble("z1"));
            u0=alongX?x0:z0;u1=alongX?x1:z1;width=alongX?z1-z0:x1-x0;
            eaveA=(float)s.optDouble("eave_a",3);eaveB=(float)s.optDouble("eave_b",eaveA);gradA=gradient((float)s.optDouble("pitch_a",22));gradB=gradient((float)s.optDouble("pitch_b",22));
            ridge=gradA+gradB>.00001f?Math.max(0,Math.min(width,(eaveB-eaveA+width*gradB)/(gradA+gradB))):width/2;
            overhang=Math.max(0,s.isNull("overhang")?defaultOverhang:(float)s.optDouble("overhang",defaultOverhang));
            Plan.Floor best=p.floors.get(0);float score=Float.MAX_VALUE,base=(float)s.optDouble("base");
            for(Plan.Floor f:p.floors){float d=Math.abs(f.elevation-base);if((x0+x1)/2<f.minX-.6||(x0+x1)/2>f.maxX+.6||(z0+z1)/2<f.minZ-.6||(z0+z1)/2>f.maxZ+.6)d+=100;if(d<score){best=f;score=d;}}
            owner=best;
        }
        boolean flat(){return shape.equals("flat")||shape.equals("parapet");}
        float height(float v){if(flat())return eaveA;if(shape.equals("pent"))return eaveA+v*gradA;return v<=ridge?eaveA+v*gradA:eaveB+(width-v)*gradB;}
        float[] at(float u,float v,float lift){float x=alongX?u:(flip?x1-v:x0+v),z=alongX?(flip?z1-v:z0+v):u;
            float rotation=(float)json.optDouble("rotation",0);if(rotation!=0){JSONArray pivot=json.optJSONArray("pivot");float cx=pivot==null?(x0+x1)/2:(float)pivot.optDouble(0),cz=pivot==null?(z0+z1)/2:(float)pivot.optDouble(1);double a=Math.toRadians(rotation);float dx=x-cx,dz=z-cz;x=cx+(float)(dx*Math.cos(a)+dz*Math.sin(a));z=cz+(float)(-dx*Math.sin(a)+dz*Math.cos(a));}
            return new float[]{x,height(v)+lift,z};
        }
        float maxHeight(){return flat()?eaveA:shape.equals("pent")?height(width+overhang):height(ridge);}
        FloorView.Mesh mesh(JSONObject roof){
            panelsBuilt=0;FloorView.Mesh m=new FloorView.Mesh();float a=u0-overhang,b=u1+overhang;
            if(flat()||shape.equals("pent")){face(m,a,b,-overhang,width+overhang,0xff294253);}else{face(m,a,b,-overhang,ridge,0xff29485d);face(m,a,b,ridge,width+overhang,0xff203848);}
            // Fascia edges and ridge retain a crisp outline without textures or shadow passes.
            line(m,at(a,-overhang,.015f),at(b,-overhang,.015f),.035f,0xff5793a7);line(m,at(a,width+overhang,.015f),at(b,width+overhang,.015f),.035f,0xff5793a7);
            if(!flat())line(m,at(a,ridge,.022f),at(b,ridge,.022f),.045f,0xff6297aa);
            for(float u=a;u<b;u+=.65f){if(!flat()){line(m,at(u,-overhang,.012f),at(u,ridge,.012f),.012f,0xff38586b);line(m,at(u,ridge,.012f),at(u,width+overhang,.012f),.012f,0xff38586b);}}
            JSONArray solar=Plan.array(roof,"solar");for(int i=0;i<solar.length();i++){JSONObject s=solar.optJSONObject(i);if(s==null||!s.optString("face").startsWith(id+":"))continue;boolean sideB=s.optString("face").endsWith(":b");int rows=Math.max(1,Math.min(30,s.optInt("rows",1))),cols=Math.max(1,Math.min(60,s.optInt("cols",1)));boolean portrait=s.optBoolean("portrait",true);float mw=(float)s.optDouble("module_w",1.05),mh=(float)s.optDouble("module_h",1.72);if(!portrait){float t=mw;mw=mh;mh=t;}float gradient=sideB?gradB:gradA,run=mh/(float)Math.sqrt(1+gradient*gradient),gap=.045f;
                float centerU=u0+(u1-u0)*(float)s.optDouble("u",.5),lo=sideB?ridge:0,hi=sideB?width:ridge;float centerV=lo+(hi-lo)*(float)s.optDouble("v",.5),halfU=(cols*mw+(cols-1)*gap)/2,halfV=(rows*run+(rows-1)*gap)/2;centerU=Math.max(u0+halfU,Math.min(u1-halfU,centerU));centerV=Math.max(lo+halfV,Math.min(hi-halfV,centerV));
                for(int r=0;r<rows;r++)for(int c=0;c<cols;c++){float u=centerU+(c-(cols-1)/2f)*(mw+gap),v=centerV+(r-(rows-1)/2f)*(run+gap);if(u-mw/2<u0||u+mw/2>u1||v-run/2<lo-.0001f||v+run/2>hi+.0001f)continue;panelsBuilt++;m.quad(at(u-mw/2,v-run/2,.055f),at(u+mw/2,v-run/2,.055f),at(u+mw/2,v+run/2,.055f),at(u-mw/2,v+run/2,.055f),0xff0b1726);line(m,at(u-mw/2,v-run/2,.06f),at(u+mw/2,v-run/2,.06f),.02f,0xff5e7b98);line(m,at(u+mw/2,v-run/2,.06f),at(u+mw/2,v+run/2,.06f),.02f,0xff5e7b98);}
            }return m;
        }
        void face(FloorView.Mesh m,float a,float b,float lo,float hi,int col){if(hi-lo<.0001)return;float[] p=at(a,lo,0),q=at(b,lo,0),r=at(b,hi,0),s=at(a,hi,0);m.quad(p,q,r,s,col);float[] pd=p.clone(),qd=q.clone(),rd=r.clone(),sd=s.clone();pd[1]-=.13f;qd[1]-=.13f;rd[1]-=.13f;sd[1]-=.13f;m.quad(pd,qd,rd,sd,0xff172b3a);m.quad(p,q,qd,pd,0xff162c3d);m.quad(r,s,sd,rd,0xff162c3d);m.quad(p,s,sd,pd,0xff1b3445);m.quad(q,r,rd,qd,0xff1b3445);}
    }
    static float gradient(float degrees){return(float)Math.tan(Math.toRadians(Math.max(0,Math.min(80,degrees))));}
    static List<Part> parts(Plan p){JSONObject settings=p.building.optJSONObject("settings"),roof=settings==null?null:settings.optJSONObject("roof");List<Part> out=new ArrayList<>();if(roof==null)return out;JSONArray sections=Plan.array(roof,"sections");for(int i=0;i<sections.length();i++){JSONObject s=sections.optJSONObject(i);if(s==null)continue;String shape=s.optString("shape","gable");if(!Arrays.asList("gable","flat","parapet","pent").contains(shape))continue;out.add(new Part(s,p,(float)roof.optDouble("overhang",.3)));}return out;}
    static void line(FloorView.Mesh m,float[] a,float[] b,float thick,int c){float dx=b[0]-a[0],dz=b[2]-a[2],len=(float)Math.hypot(dx,dz);if(len<.0001)return;float nx=-dz/len*thick/2,nz=dx/len*thick/2;m.quad(new float[]{a[0]+nx,a[1],a[2]+nz},new float[]{b[0]+nx,b[1],b[2]+nz},new float[]{b[0]-nx,b[1],b[2]-nz},new float[]{a[0]-nx,a[1],a[2]-nz},c);}
}
