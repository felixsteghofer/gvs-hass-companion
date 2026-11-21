package org.example.nextfloor;

import android.content.Context;
import android.graphics.*;
import android.opengl.*;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.json.*;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Batched native OpenGL ES geometry; no browser, JavaScript, or continuous idle loop. */
public final class FloorView extends FrameLayout {
    public interface Listener { void selected(Plan.Floor floor,Plan.Room room); void lightTapped(String entity); void coverTapped(String entity); }
    private final GLSurfaceView gl;
    private final Labels labels;
    private final ImageView frozen;
    private volatile boolean modalShown;
    private int modalGeneration;
    private final Scene scene=new Scene();
    private final Listener listener;
    private float lastX,lastY,downX,downY,travel,lastDist;
    private long lastTap;
    private int oldPointers;
    private boolean showLabels=true,diagnostics;
    private Set<String> pending=Collections.emptySet();
    private boolean frameScheduled,pumpWasActive;
    private volatile boolean resumed=true;
    private final Runnable framePump=new Runnable(){public void run(){frameScheduled=false;if(!resumed||modalShown){pumpWasActive=false;return;}boolean active;synchronized(scene){long now=SystemClock.uptimeMillis();active=scene.pendingTransition||scene.modelChanged||scene.moving(now)||scene.benchEnd>now;}if(active||pumpWasActive)gl.requestRender();pumpWasActive=active;if(active)scheduleFrames();}};
    private void scheduleFrames(){if(!frameScheduled&&resumed&&!modalShown){frameScheduled=true;postOnAnimation(framePump);}}
    public FloorView(Context ctx,Listener l) {
        super(ctx);listener=l;setBackgroundColor(0xff080d15);
        gl=new GLSurfaceView(ctx);gl.setEGLContextClientVersion(2);gl.setPreserveEGLContextOnPause(true);
        gl.setEGLConfigChooser(8,8,8,0,16,0);gl.setRenderer(scene);gl.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        addView(gl,new LayoutParams(-1,-1));frozen=new ImageView(ctx);frozen.setScaleType(ImageView.ScaleType.FIT_XY);frozen.setVisibility(View.GONE);addView(frozen,new LayoutParams(-1,-1));labels=new Labels(ctx);addView(labels,new LayoutParams(-1,-1));
    }
    public void setPlan(Plan plan,int index){synchronized(scene){scene.setPlan(plan,index);}draw();}
    public void options(boolean roomLabels,boolean debug,boolean exploded){showLabels=roomLabels;diagnostics=debug;synchronized(scene){if(scene.exploded!=exploded){scene.exploded=exploded;scene.pendingTransition=true;}}draw();}
    public void effects(boolean roof,boolean animations){synchronized(scene){if(scene.showRoof!=roof||scene.animate!=animations){scene.showRoof=roof;scene.animate=animations;scene.pendingTransition=true;}}draw();}
    public void setPending(Set<String> ids){pending=new HashSet<>(ids);labels.invalidate();}
    /** Android 8 SurfaceView layers otherwise bleed through a floating dialog. */
    public void modal(boolean open){
        modalShown=open;int request=++modalGeneration;
        if(!open){gl.setVisibility(View.VISIBLE);draw();return;}
        if(gl.getWidth()==0||gl.getHeight()==0)return;
        Bitmap bitmap=Bitmap.createBitmap(gl.getWidth(),gl.getHeight(),Bitmap.Config.ARGB_8888);
        try{PixelCopy.request(gl,bitmap,result->{if(request!=modalGeneration||!modalShown){bitmap.recycle();return;}if(result==PixelCopy.SUCCESS){frozen.setImageBitmap(bitmap);frozen.setVisibility(View.VISIBLE);}else bitmap.recycle();gl.setVisibility(View.INVISIBLE);},new android.os.Handler(android.os.Looper.getMainLooper()));}catch(IllegalArgumentException e){bitmap.recycle();}
    }
    public void setStates(Map<String,JSONObject> states){boolean changed;synchronized(scene){int before=scene.visualSignature(scene.states);scene.states=new HashMap<>(states);changed=before!=scene.visualSignature(scene.states);scene.geometryDirty=scene.stateDirty=true;}if(changed)draw();}
    public void setSelected(Plan.Room room){synchronized(scene){scene.selected=room;scene.geometryDirty=true;long now=SystemClock.uptimeMillis();scene.fit(now,scene.duration(550),scene.camera[4].at(now),scene.camera[5].at(now));}draw();}
    public void reset(){synchronized(scene){scene.reset();}draw();}
    public void top(boolean top){synchronized(scene){scene.fit(SystemClock.uptimeMillis(),scene.duration(550),top?0:-22,top?89:48);}draw();}
    public void resume(){resumed=true;gl.onResume();draw();}
    public void pause(){resumed=false;removeCallbacks(framePump);frameScheduled=false;pumpWasActive=false;gl.onPause();}
    public void benchmark(){synchronized(scene){scene.benchEnd=SystemClock.uptimeMillis()+5000;scene.benchStart=SystemClock.uptimeMillis();scene.benchFrames=0;scene.benchMs=0;scene.benchBuilds=scene.builds;scene.benchUploads=scene.uploads;}draw();}
    public void logStats(){gl.queueEvent(()->{synchronized(scene){Log.i("NextFloorStats","frames="+scene.renderedFrames+" uploads="+scene.uploads+" floor_builds="+scene.builds+" cache_floors="+scene.layers.size());}});}
    private void draw(){gl.requestRender();labels.invalidate();scheduleFrames();}
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action=e.getActionMasked(),n=e.getPointerCount();float x=e.getX(),y=e.getY();
        if(action==MotionEvent.ACTION_DOWN){lastX=downX=x;lastY=downY=y;travel=0;oldPointers=1;lastDist=0;return true;}
        if(action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_POINTER_UP){oldPointers=0;travel=100;return true;}
        if(action==MotionEvent.ACTION_MOVE) {
            synchronized(scene){
                if(n>=2){float mx=(x+e.getX(1))/2,my=(y+e.getY(1))/2;float dist=(float)Math.hypot(x-e.getX(1),y-e.getY(1));
                    if(oldPointers==n && lastDist>0){scene.zoom(lastDist/Math.max(1,dist));scene.pan(mx-lastX,my-lastY);}
                    lastX=mx;lastY=my;lastDist=dist;travel=100;
                }else{if(oldPointers==n){float dx=x-lastX,dy=y-lastY;travel+=Math.abs(dx)+Math.abs(dy);scene.rotate(dx,dy);}lastX=x;lastY=y;}
                oldPointers=n;
            }draw();return true;
        }
        if(action==MotionEvent.ACTION_UP){
            if(travel<14 && Math.hypot(x-downX,y-downY)<14){
                String light=scene.lightAt(x,y);
                if(light!=null){listener.lightTapped(light);lastTap=0;return true;}
                String cover=scene.coverAt(x,y);if(cover!=null){listener.coverTapped(cover);lastTap=0;return true;}
                long now=SystemClock.uptimeMillis();if(now-lastTap<300){reset();}else{Pick hit=scene.pick(x,y);if(hit!=null)listener.selected(hit.floor,scene.floor==null?null:hit.room);else listener.selected(scene.floor,null);}lastTap=now;
            }return true;
        }return true;
    }
    private class Labels extends View {
        final Paint p=new Paint(3);final RectF rect=new RectF();
        Labels(Context c){super(c);setLayerType(View.LAYER_TYPE_HARDWARE,null);}
        @Override protected void onDraw(Canvas c){
            synchronized(scene){if(scene.floors.isEmpty())return;
                p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextSize(15);p.setTextAlign(Paint.Align.CENTER);
                if(scene.floor==null){
                    for(Plan.Floor f:scene.floors){float y=scene.base(f);float[] v=scene.project((f.minX+f.maxX)/2,y+.12f,(f.minZ+f.maxZ)/2);if(v==null)continue;
                        p.setTextSize(17);float tw=p.measureText(f.name);rect.set(v[0]-tw/2-15,v[1]-19,v[0]+tw/2+15,v[1]+15);p.setColor(0xf0141f2e);c.drawRoundRect(rect,13,13,p);p.setColor(0xffb8edf3);c.drawText(f.name,v[0],v[1]+5,p);
                    }
                }else{
                if(showLabels)for(Plan.Room r:scene.floor.rooms){float[] v=scene.project(r.x,scene.base(scene.floor)+.07f,r.z);if(v==null)continue;float tw=p.measureText(r.name);v[1]+=24;
                    for(int pass=0;pass<3;pass++){boolean overlap=false;for(Scene.Marker light:scene.lightMarkers){if(Math.abs(light.sx-v[0])<tw/2+25&&Math.abs(light.sy-v[1])<25){overlap=true;break;}}if(!overlap)break;v[1]+=26;}
                    rect.set(v[0]-tw/2-9,v[1]-13,v[0]+tw/2+9,v[1]+9);p.setColor(r==scene.selected?0xee244d60:0xdd142433);c.drawRoundRect(rect,6,6,p);p.setColor(0xffedf3f7);c.drawText(r.name,v[0],v[1]+3,p);
                }
                for(Scene.Marker light:scene.lightMarkers){String id=light.entity;float[] v={light.sx,light.sy};
                    boolean on=scene.on(id),waiting=pending.contains(id);p.setStyle(Paint.Style.FILL);p.setColor(on?0x32ffd470:0x2200b9d7);c.drawCircle(v[0],v[1],19,p);p.setColor(on?0xfff4ca77:0xff172b3d);c.drawCircle(v[0],v[1],12,p);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(waiting?2.5f:1.4f);p.setColor(waiting?0xff4ee3f2:on?0xffffdda0:0xff7fbbc9);c.drawCircle(v[0],v[1],12,p);
                    p.setColor(on?0xff493918:0xffb0dce5);p.setStrokeWidth(1.5f);c.drawCircle(v[0],v[1]-2,4,p);c.drawLine(v[0]-2,v[1]+3,v[0]+2,v[1]+3,p);c.drawLine(v[0]-2,v[1]+6,v[0]+2,v[1]+6,p);p.setStyle(Paint.Style.FILL);
                }
                p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextSize(11);p.setTextAlign(Paint.Align.CENTER);
                for(Scene.Marker m:scene.coverMarkers){float pos=CoverModel.reportedPosition(scene.states.get(m.entity));String value=Float.isNaN(pos)?"—":Math.round(pos)+"%";rect.set(m.sx-23,m.sy-12,m.sx+23,m.sy+12);p.setColor(0xf0183546);c.drawRoundRect(rect,8,8,p);p.setColor(Float.isNaN(pos)?0xff7d91a0:0xffb3e7ef);c.drawText(value,m.sx,m.sy+4,p);}
                }
                p.setTextAlign(Paint.Align.LEFT);p.setTypeface(Typeface.create("sans-serif",0));p.setTextSize(12);p.setColor(0xff91a6b5);
                if(diagnostics)c.drawText("OPENGL ES  ·  "+scene.vertices/3+" triangles  ·  "+String.format(Locale.US,"%.1f ms",scene.lastMs)+"  ·  "+scene.builds+" builds",24,getHeight()-52,p);
            }
        }
    }
    private final class Scene implements GLSurfaceView.Renderer {
        Plan plan;Plan.Floor floor;List<Plan.Floor> floors=Collections.emptyList();Plan.Room selected;
        Map<String,JSONObject> states=Collections.emptyMap();boolean exploded=true,showRoof=true,animate=true;
        final Map<String,Layer> layers=new LinkedHashMap<>();final List<RoofLayer> roofLayers=new ArrayList<>();
        final List<Marker> lightMarkers=new ArrayList<>(),coverMarkers=new ArrayList<>();
        final Motion.Value[] camera={new Motion.Value(0),new Motion.Value(0),new Motion.Value(0),new Motion.Value(15),new Motion.Value(-22),new Motion.Value(48)};
        final Motion.Value roofOpacity=new Motion.Value(.72f),roofLift=new Motion.Value(1.2f);
        final float[] pose=new float[6],mvp=new float[16],view=new float[16],proj=new float[16],projectIn=new float[4],projectOut=new float[4];
        int program,pos,color,matrix,offset,opacity,scaleY,doorTravel,doorHeight,doorNormal,vertices,width=1,height=1;
        boolean modelChanged=true,geometryDirty=true,stateDirty=true,pendingTransition=true,initialized;
        long renderedFrames;
        final List<Layer> fading=new ArrayList<>();
        float lastMs;long lastLabelFrame;
        long benchEnd,benchStart;int benchFrames,uploads,builds,benchUploads,benchBuilds;double benchMs;
        final class Batch {
            int vbo,count;
            void set(Mesh mesh){float[] a=mesh.array();count=a.length/7;if(vbo==0){int[] id=new int[1];GLES20.glGenBuffers(1,id,0);vbo=id[0];}FloatBuffer data=ByteBuffer.allocateDirect(a.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();data.put(a).position(0);GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,a.length*4,data,GLES20.GL_STATIC_DRAW);uploads++;}
            void dispose(){if(vbo!=0){int[] id={vbo};GLES20.glDeleteBuffers(1,id,0);vbo=0;}}
        }
        final class CoverLayer {final CoverModel model;final Batch panel=new Batch();CoverLayer(CoverModel c){model=c;}}
        final class Layer {
            final Plan.Floor floor;final Batch mesh=new Batch(),frames=new Batch();final List<CoverLayer> covers=new ArrayList<>();
            final Motion.Value y=new Motion.Value(0),alpha=new Motion.Value(1);int signature=Integer.MIN_VALUE;
            Layer(Plan.Floor f){floor=f;for(CoverModel c:CoverModel.list(f))covers.add(new CoverLayer(c));}
            void dispose(){mesh.dispose();frames.dispose();for(CoverLayer c:covers)c.panel.dispose();}
        }
        final class RoofLayer {final Roof.Part part;final Batch mesh=new Batch();RoofLayer(Roof.Part p){part=p;}}
        final class Marker {final String entity;final float x,y,z;final CoverModel cover;float sx,sy;Marker(String e,float x,float y,float z,CoverModel c){entity=e;this.x=x;this.y=y;this.z=z;cover=c;}}
        void setPlan(Plan p,int index){boolean changed=plan!=p;plan=p;floors=p.floors;floor=index<0?null:p.floors.get(index);selected=null;modelChanged|=changed;geometryDirty=true;pendingTransition=true;markers();}
        void markers(){lightMarkers.clear();coverMarkers.clear();if(floor==null)return;for(int i=0;i<floor.furniture.length();i++){JSONObject f=floor.furniture.optJSONObject(i);if(f!=null&&isLight(f))lightMarkers.add(new Marker(f.optString("entity"),(float)f.optDouble("x"),.22f,(float)f.optDouble("z"),null));}for(CoverModel c:CoverModel.list(floor))coverMarkers.add(new Marker(c.entity,c.x,c.sill+c.height/2,c.z,c));}
        long duration(long ms){return animate?ms:0;}
        void reset(){fit(SystemClock.uptimeMillis(),duration(650),-22,48);}
        void fit(long now,long ms,float yaw,float pitch){float[] b=targetBounds();float cx=(b[0]+b[3])/2,cy=(b[1]+b[4])/2,cz=(b[2]+b[5])/2;float span=fitSpan(b,yaw,pitch);float[] target={cx,cy,cz,span,Motion.angle(camera[4].at(now),yaw),pitch};for(int i=0;i<6;i++)camera[i].move(target[i],now,ms);}
        float fitSpan(float[] b,float yaw,float pitch){double a=Math.toRadians(yaw),p=Math.toRadians(pitch);float dx=b[3]-b[0]+.8f,dz=b[5]-b[2]+.8f;float horizontal=(float)(Math.abs(Math.cos(a))*dx+Math.abs(Math.sin(a))*dz),vertical=(float)(Math.sin(p)*(Math.abs(Math.sin(a))*dx+Math.abs(Math.cos(a))*dz)+Math.cos(p)*(b[4]-b[1]));return Math.max(vertical,horizontal/(width/(float)height))*(floor==null?1.16f:1.10f)+.4f;}
        float targetY(Plan.Floor f){if(floor==null)return Plan.displayElevation(floors,f,exploded);if(f==floor)return 0;return f.elevation-floor.elevation+(f.elevation>floor.elevation?6:-3);}
        float base(Plan.Floor f){Layer l=layers.get(f.id);return l==null?targetY(f):l.y.value;}
        float roofOffset(Roof.Part part){return base(part.owner)-part.owner.elevation+roofLift.value;}
        float[] targetBounds(){float[] b={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
            for(Plan.Floor f:floor==null?floors:Collections.singletonList(floor)){float y=targetY(f);b[0]=Math.min(b[0],f.minX);b[1]=Math.min(b[1],y-.2f);b[2]=Math.min(b[2],f.minZ);b[3]=Math.max(b[3],f.maxX);b[4]=Math.max(b[4],y+Math.max(2.4f,f.height));b[5]=Math.max(b[5],f.maxZ);}
            if(selected!=null&&floor!=null){b[0]=b[2]=Float.MAX_VALUE;b[3]=b[5]=-Float.MAX_VALUE;for(float[] point:selected.points){b[0]=Math.min(b[0],point[0]);b[2]=Math.min(b[2],point[1]);b[3]=Math.max(b[3],point[0]);b[5]=Math.max(b[5],point[1]);}}
            if(floor==null&&showRoof&&plan!=null)for(Roof.Part r:Roof.parts(plan)){b[0]=Math.min(b[0],r.x0-r.overhang);b[2]=Math.min(b[2],r.z0-r.overhang);b[3]=Math.max(b[3],r.x1+r.overhang);b[5]=Math.max(b[5],r.z1+r.overhang);b[4]=Math.max(b[4],r.maxHeight()+targetY(r.owner)-r.owner.elevation+(exploded?1.2f:0)+.25f);}
            return b;
        }
        void transition(long now,boolean jump){long ms=jump?0:duration(700);for(Layer l:layers.values()){l.y.move(targetY(l.floor),now,ms);l.alpha.move(floor==null||floor==l.floor?1:0,now,ms);}roofOpacity.move(showRoof&&floor==null?.72f:0,now,ms);roofLift.move((exploded?1.2f:0)+(floor==null?0:2.2f),now,ms);fit(now,ms,camera[4].at(now),48);pendingTransition=false;}
        void sample(long now){for(int i=0;i<6;i++)pose[i]=camera[i].at(now);for(Layer l:layers.values()){l.y.at(now);l.alpha.at(now);for(CoverLayer c:l.covers)c.model.position.at(now);}roofOpacity.at(now);roofLift.at(now);}
        boolean moving(long now){for(Motion.Value v:camera)if(v.active(now))return true;for(Layer l:layers.values()){if(l.y.active(now)||l.alpha.active(now))return true;if(l.alpha.value>.015f)for(CoverLayer c:l.covers)if(c.model.position.active(now))return true;}return roofOpacity.active(now)||roofLift.active(now);}
        int visualSignature(Map<String,JSONObject> data){int hash=1;for(Plan.Floor f:floor==null?floors:Collections.singletonList(floor)){for(int i=0;i<f.furniture.length();i++){JSONObject o=f.furniture.optJSONObject(i);if(o!=null){JSONObject s=data.get(o.optString("entity"));hash=31*hash+(s==null?0:s.optString("state").hashCode());}}for(int i=0;i<f.openings.length();i++){JSONObject o=f.openings.optJSONObject(i);if(o==null)continue;for(String key:new String[]{"contact","cover"}){JSONObject s=data.get(o.optString(key));if(s!=null){hash=31*hash+s.optString("state").hashCode();JSONObject a=s.optJSONObject("attributes");if(a!=null){hash=31*hash+a.optString("current_position").hashCode();hash=31*hash+a.optString("current_tilt_position").hashCode();}}}}}return hash;}
        boolean navigating(long now){for(Motion.Value v:camera)if(v.active(now))return true;for(Layer l:layers.values())if(l.y.active(now)||l.alpha.active(now))return true;return false;}
        void pan(float dx,float dz){long now=SystemClock.uptimeMillis();sample(now);float unit=pose[3]/Math.max(1,FloorView.this.getHeight());double a=Math.toRadians(pose[4]);camera[0].jump(pose[0]-(float)(dx*unit*Math.cos(a)+dz*unit*Math.sin(a)));camera[2].jump(pose[2]-(float)(-dx*unit*Math.sin(a)+dz*unit*Math.cos(a)));}
        void zoom(float ratio){long now=SystemClock.uptimeMillis();float span=camera[3].at(now);camera[3].jump(Math.max(2,Math.min(120,span*ratio)));}
        void rotate(float dx,float dy){long now=SystemClock.uptimeMillis();sample(now);camera[4].jump(pose[4]-dx*.22f);camera[5].jump(Math.max(22,Math.min(89,pose[5]+dy*.18f)));}
        void prepare(){
            if(modelChanged){for(Layer l:layers.values())l.dispose();for(RoofLayer r:roofLayers)r.mesh.dispose();layers.clear();roofLayers.clear();for(Plan.Floor f:floors){Layer l=new Layer(f);layers.put(f.id,l);Mesh frames=new Mesh();for(CoverLayer c:l.covers){frames.append(c.model.frame());c.panel.set(c.model.panel());}l.frames.set(frames);}JSONObject settings=plan.building.optJSONObject("settings"),roof=settings==null?new JSONObject():settings.optJSONObject("roof");if(roof==null)roof=new JSONObject();for(Roof.Part p:Roof.parts(plan)){RoofLayer r=new RoofLayer(p);r.mesh.set(p.mesh(roof));roofLayers.add(r);}modelChanged=false;geometryDirty=stateDirty=true;transition(SystemClock.uptimeMillis(),true);initialized=true;}
            if(geometryDirty){for(Layer l:layers.values()){int signature=selected!=null&&l.floor.rooms.contains(selected)?selected.id.hashCode():0;for(int i=0;i<l.floor.furniture.length();i++){JSONObject f=l.floor.furniture.optJSONObject(i);if(f!=null)signature=31*signature+(on(f.optString("entity"))?1:0);}for(int i=0;i<l.floor.openings.length();i++){JSONObject o=l.floor.openings.optJSONObject(i);if(o!=null)signature=31*signature+(on(o.optString("contact"))?1:0);}if(signature!=l.signature){Mesh m=new Mesh();buildFloor(m,l.floor);l.mesh.set(m);l.signature=signature;builds++;}}geometryDirty=false;}
            if(stateDirty){long now=SystemClock.uptimeMillis();for(Layer l:layers.values())for(CoverLayer c:l.covers)if(c.model.update(states.get(c.model.entity),now,animate))c.panel.set(c.model.panel());stateDirty=false;}
        }
        public void onSurfaceCreated(GL10 unused,EGLConfig cfg){
            program=GLES20.glCreateProgram();String vs="uniform mat4 uM; uniform float uY,uScaleY,uDoorTravel,uDoorHeight; uniform vec2 uDoorNormal; attribute vec3 aP; attribute vec4 aC; varying vec4 vC; void main(){vec3 p=aP;p.y*=uScaleY;if(uDoorTravel>=0.0){p.y+=uDoorTravel;float extra=max(0.0,p.y-uDoorHeight);p.y=min(p.y,uDoorHeight);p.xz+=uDoorNormal*extra;}p.y+=uY;gl_Position=uM*vec4(p,1.0);vC=aC;}";
            int v=shader(GLES20.GL_VERTEX_SHADER,vs),f=shader(GLES20.GL_FRAGMENT_SHADER,"precision mediump float; uniform float uOpacity; varying vec4 vC; void main(){gl_FragColor=vec4(vC.rgb,vC.a*uOpacity);}");GLES20.glAttachShader(program,v);GLES20.glAttachShader(program,f);GLES20.glLinkProgram(program);int[] ok=new int[1];GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);
            pos=GLES20.glGetAttribLocation(program,"aP");color=GLES20.glGetAttribLocation(program,"aC");matrix=GLES20.glGetUniformLocation(program,"uM");offset=GLES20.glGetUniformLocation(program,"uY");opacity=GLES20.glGetUniformLocation(program,"uOpacity");scaleY=GLES20.glGetUniformLocation(program,"uScaleY");doorTravel=GLES20.glGetUniformLocation(program,"uDoorTravel");doorHeight=GLES20.glGetUniformLocation(program,"uDoorHeight");doorNormal=GLES20.glGetUniformLocation(program,"uDoorNormal");
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);GLES20.glDisable(GLES20.GL_CULL_FACE);GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);GLES20.glClearColor(.031f,.051f,.082f,1);layers.clear();roofLayers.clear();modelChanged=true;
        }
        int shader(int type,String code){int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,code);GLES20.glCompileShader(s);int[] ok=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(s));return s;}
        public synchronized void onSurfaceChanged(GL10 unused,int w,int h){width=w;height=h;GLES20.glViewport(0,0,w,h);if(initialized)fit(SystemClock.uptimeMillis(),duration(260),camera[4].value,camera[5].value);}
        void paint(Batch b,float y,float alpha,float scale,float travel,float maxHeight,float nx,float nz){if(b.vbo==0||b.count==0||alpha<.015f)return;GLES20.glDepthMask(alpha>.94f);GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,b.vbo);GLES20.glUniform1f(offset,y);GLES20.glUniform1f(opacity,alpha);GLES20.glUniform1f(scaleY,scale);GLES20.glUniform1f(doorTravel,travel);GLES20.glUniform1f(doorHeight,maxHeight);GLES20.glUniform2f(doorNormal,nx,nz);GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,28,0);GLES20.glVertexAttribPointer(color,4,GLES20.GL_FLOAT,false,28,12);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,b.count);vertices+=b.count;}
        void paintFloor(Layer l){float alpha=l.alpha.value,y=l.y.value;if(alpha<.015f)return;paint(l.mesh,y,alpha,1,-1,1000,0,0);paint(l.frames,y,alpha,1,-1,1000,0,0);for(CoverLayer c:l.covers){CoverModel m=c.model;if(!m.known)continue;float position=m.position.value;if(m.garage)paint(c.panel,y,alpha,1,position/100*m.height,m.height,m.normalX,m.normalZ);else paint(c.panel,y+m.sill+m.height,alpha,Math.max(.025f,m.height*(1-position/100)),-1,1000,0,0);}}
        public void onDrawFrame(GL10 unused){long start=System.nanoTime(),now=SystemClock.uptimeMillis();boolean active=false;
            synchronized(this){GLES20.glDepthMask(true);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);if(floors.isEmpty())return;renderedFrames++;prepare();if(pendingTransition)transition(now,false);sample(now);
                double a=Math.toRadians(pose[4]),p=Math.toRadians(pose[5]);float distance=55;Matrix.setLookAtM(view,0,pose[0]+(float)(Math.sin(a)*Math.cos(p)*distance),pose[1]+(float)(Math.sin(p)*distance),pose[2]+(float)(Math.cos(a)*Math.cos(p)*distance),pose[0],pose[1],pose[2],0,1,0);float half=pose[3]/2,aspect=width/(float)height;Matrix.orthoM(proj,0,-half*aspect,half*aspect,-half,half,.1f,150);Matrix.multiplyMM(mvp,0,proj,0,view,0);
                GLES20.glUseProgram(program);GLES20.glUniformMatrix4fv(matrix,1,false,mvp,0);GLES20.glEnableVertexAttribArray(pos);GLES20.glEnableVertexAttribArray(color);vertices=0;
                for(Layer l:layers.values())if(l.alpha.value>.94f)paintFloor(l);
                // Fading layers draw back-to-front and do not write depth.
                fading.clear();for(Layer l:layers.values())if(l.alpha.value<=.94f&&l.alpha.value>.015f)fading.add(l);fading.sort((u,v)->Float.compare(u.y.value,v.y.value));for(Layer l:fading)paintFloor(l);
                if(showRoof&&roofOpacity.value>.015f)for(RoofLayer r:roofLayers)paint(r.mesh,roofOffset(r.part),roofOpacity.value,1,-1,1000,0,0);
                GLES20.glDepthMask(true);GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,0);updateMarkers();
                if(benchEnd>0)GLES20.glFinish();lastMs=(System.nanoTime()-start)/1000000f;active=moving(now);
                if(benchEnd>0){benchFrames++;benchMs+=lastMs;if(now<benchEnd){camera[4].jump(camera[4].value+.18f);active=true;}else{Log.i("NextFloorPerf",String.format(Locale.US,"frames=%d elapsed_ms=%d fps=%.1f mean_gpu_frame_ms=%.2f triangles=%d uploads=%d rebuilds=%d",benchFrames,now-benchStart,benchFrames*1000.0/Math.max(1,now-benchStart),benchMs/benchFrames,vertices/3,uploads-benchUploads,builds-benchBuilds));benchEnd=0;}}
                if(now-lastLabelFrame>=32||!active){labels.postInvalidateOnAnimation();lastLabelFrame=now;}
            }
            if(active&&!modalShown)FloorView.this.post(FloorView.this::scheduleFrames);if(!modalShown&&frozen.getVisibility()==View.VISIBLE)frozen.post(()->{if(!modalShown)frozen.setVisibility(View.GONE);});
        }
        void projectTo(float x,float y,float z,float[] out){projectIn[0]=x;projectIn[1]=y;projectIn[2]=z;projectIn[3]=1;Matrix.multiplyMV(projectOut,0,mvp,0,projectIn,0);float w=projectOut[3];out[0]=(projectOut[0]/w+1)*width/2;out[1]=(1-projectOut[1]/w)*height/2;}
        float[] project(float x,float y,float z){float[] out=new float[2];projectTo(x,y,z,out);return out;}
        void updateMarkers(){if(floor==null)return;float y=base(floor);float[] out=new float[2];for(Marker m:lightMarkers){projectTo(m.x,m.y+y,m.z,out);m.sx=out[0];m.sy=out[1];}for(Marker m:coverMarkers){projectTo(m.x,m.y+y,m.z,out);m.sx=out[0];m.sy=out[1];}}
        synchronized Pick pick(float sx,float sy){if(floors.isEmpty()||navigating(SystemClock.uptimeMillis()))return null;float[] inv=new float[16];if(!Matrix.invertM(inv,0,mvp,0))return null;float nx=2*sx/width-1,ny=1-2*sy/height;float[] a=new float[4],b=new float[4];Matrix.multiplyMV(a,0,inv,0,new float[]{nx,ny,-1,1},0);Matrix.multiplyMV(b,0,inv,0,new float[]{nx,ny,1,1},0);for(int i=0;i<3;i++){a[i]/=a[3];b[i]/=b[3];}float dy=b[1]-a[1];if(Math.abs(dy)<1e-6)return null;Pick hit=null;float nearest=Float.MAX_VALUE;
            for(Plan.Floor f:floor==null?floors:Collections.singletonList(floor)){float t=(base(f)-a[1])/dy;if(t<0||t>=nearest)continue;float x=a[0]+t*(b[0]-a[0]),z=a[2]+t*(b[2]-a[2]);for(Plan.Room r:f.rooms)if(r.contains(x,z)){hit=new Pick(f,r);nearest=t;break;}}return hit;}
        synchronized String lightAt(float sx,float sy){if(floor==null||navigating(SystemClock.uptimeMillis()))return null;String hit=null;float nearest=24*24;for(Marker m:lightMarkers){float d=(sx-m.sx)*(sx-m.sx)+(sy-m.sy)*(sy-m.sy);if(d<nearest){nearest=d;hit=m.entity;}}return hit;}
        synchronized String coverAt(float sx,float sy){if(floor==null||navigating(SystemClock.uptimeMillis()))return null;String hit=null;float nearest=22*22;for(Marker m:coverMarkers){float d=(sx-m.sx)*(sx-m.sx)+(sy-m.sy)*(sy-m.sy);if(d<nearest){nearest=d;hit=m.entity;}}return hit;}
        boolean on(String id){JSONObject s=states.get(id);return s!=null&&(s.optString("state").equals("on")||s.optString("state").equals("open")||s.optString("state").equals("playing"));}
        void buildFloor(Mesh m,Plan.Floor floor){
            float pad=.55f;m.box((floor.minX+floor.maxX)/2,-.13f,(floor.minZ+floor.maxZ)/2,floor.maxX-floor.minX+pad*2,.12f,floor.maxZ-floor.minZ+pad*2,0,0xff1a2c3b);
            for(Plan.Room r:floor.rooms){
                String mat=r.json.optString("floor_material");int c=mat.equals("wood")||mat.equals("oak")?0xff8b835c:mat.equals("tile")||mat.equals("tiles")?0xff4e7f87:mat.equals("carpet")?0xff556b80:0xff4c6b77;
                if(r==selected)c=0xff517b7e;m.polygon(r.points,.005f,c);
                // Fine floor seams give scale without costly textures.
                float minx=Float.MAX_VALUE,maxx=-minx,minz=minx,maxz=-minx;for(float[] pt:r.points){minx=Math.min(minx,pt[0]);maxx=Math.max(maxx,pt[0]);minz=Math.min(minz,pt[1]);maxz=Math.max(maxz,pt[1]);}
                if(r.points.length==4){for(float x=minx+.45f;x<maxx;x+=.45f)m.box(x,.008f,(minz+maxz)/2,.009f,.004f,maxz-minz,0,m.shade(c,.89f));}
                for(int i=0;i<r.points.length;i++){
                    float[] a=r.points[i],b=r.points[(i+1)%r.points.length];float len=(float)Math.hypot(b[0]-a[0],b[1]-a[1]);if(len<.01)continue;
                    JSONArray heights=r.json.optJSONArray("wall_heights");float h=heights!=null && !heights.isNull(i)?(float)heights.optDouble(i,.58):.58f;h=Math.min(.58f,h);if(h<=0)continue;
                    List<float[]> gaps=new ArrayList<>();for(int j=0;j<floor.openings.length();j++){JSONObject o=floor.openings.optJSONObject(j);if(o==null || !r.id.equals(o.optString("room_id")) || o.optInt("edge")!=i)continue;float off=(float)o.optDouble("offset"),w=(float)o.optDouble("width",.9);gaps.add(new float[]{Math.max(0,off-w/2),Math.min(len,off+w/2)});}
                    gaps.sort((u,v)->Float.compare(u[0],v[0]));float start=0;for(float[] gap:gaps){if(gap[0]>start)m.wall(a,b,start,gap[0],h,0xff24465a);start=Math.max(start,gap[1]);}if(start<len)m.wall(a,b,start,len,h,0xff24465a);
                }
            }
            for(int i=0;i<floor.openings.length();i++){
                JSONObject o=floor.openings.optJSONObject(i);if(o==null)continue;Plan.Room r=floor.room(o.optString("room_id"));if(r==null)continue;int edge=o.optInt("edge");if(edge<0||edge>=r.points.length)continue;float[] a=r.points[edge],b=r.points[(edge+1)%r.points.length];float off=(float)o.optDouble("offset"),w=(float)o.optDouble("width",.9);boolean contact=on(o.optString("contact"));int c=contact?0xffffad66:0xff72c5d5;m.wall(a,b,Math.max(0,off-w/2),Math.min((float)Math.hypot(b[0]-a[0],b[1]-a[1]),off+w/2),.12f,c);
            }
            for(int i=0;i<floor.furniture.length();i++){JSONObject f=floor.furniture.optJSONObject(i);if(f!=null)furniture(m,f);}
        }
        void furniture(Mesh m,JSONObject f){
            String type=f.optString("type"),entity=f.optString("entity");float x=(float)f.optDouble("x"),z=(float)f.optDouble("z"),w=(float)f.optDouble("w",.6),d=(float)f.optDouble("d",.6),h=(float)f.optDouble("h",.6),rot=(float)f.optDouble("rotation");
            if(type.equals("grid_point"))return;
            w=Math.max(.07f,w);d=Math.max(.07f,d);h=Math.max(.04f,Math.min(1.9f,h));
            int c=type.contains("sofa")?0xff355c72:type.contains("bed")?0xff9eafb7:type.contains("table")?0xff7e8062:type.contains("chair")?0xff385369:type.contains("plant")?0xff67a184:0xff34546c;
            if(isLight(f)||type.contains("lamp")||type.contains("light")){m.box(x,.11f,z,Math.max(.19f,w),.12f,Math.max(.19f,d),rot,on(entity)?0xffffd075:0xff355266);return;}
            if(type.contains("stair")){for(int k=0;k<9;k++)m.localBox(x,z,rot,0,.04f+k*.025f,-d/2+(k+.5f)*d/9,w,.06f,d/9,0xffa9bec5);return;}
            if(type.contains("table") || type.contains("chair")){
                m.box(x,h-.06f,z,w,.1f,d,rot,c);for(float dx:new float[]{-w*.38f,w*.38f})for(float dz:new float[]{-d*.38f,d*.38f})m.localBox(x,z,rot,dx,(h-.1f)/2,dz,.065f,h-.1f,.065f,0xff485660);
                if(type.contains("chair"))m.localBox(x,z,rot,0,h+.2f,-d*.42f,w,.45f,.07f,c);return;
            }
            if(type.contains("bed")){m.box(x,.2f,z,w,.32f,d,rot,0xff607582);m.box(x,.43f,z,w*.96f,.2f,d*.96f,rot,c);for(int k=-1;k<=1;k+=2)m.localBox(x,z,rot,k*w*.23f,.57f,-d*.3f,w*.39f,.12f,d*.22f,0xffedf0e6);return;}
            if(type.contains("sofa")){m.box(x,.26f,z,w,.42f,d,rot,c);m.localBox(x,z,rot,0,.6f,-d*.4f,w,.5f,d*.18f,m.shade(c,.83f));m.localBox(x,z,rot,-w*.44f,.48f,0,w*.12f,.4f,d,c);m.localBox(x,z,rot,w*.44f,.48f,0,w*.12f,.4f,d,c);return;}
            m.box(x,h/2,z,w,h,d,rot,c);
        }
    }
    static boolean isLight(JSONObject f){return Plan.entity(f.optString("entity"))&&f.optString("entity").startsWith("light.");}
    static final class Pick {final Plan.Floor floor;final Plan.Room room;Pick(Plan.Floor f,Plan.Room r){floor=f;room=r;}}
    /** Interleaved position/color mesh, built only when geometry or visible state changes. */
    static final class Mesh {
        float[] data=new float[32768];int used;float offsetY;
        int shade(int c,float f){return Color.rgb(Math.min(255,(int)(Color.red(c)*f)),Math.min(255,(int)(Color.green(c)*f)),Math.min(255,(int)(Color.blue(c)*f)));}
        void v(float x,float y,float z,int c){if(used+7>data.length)data=Arrays.copyOf(data,data.length*2);data[used++]=x;data[used++]=y+offsetY;data[used++]=z;data[used++]=Color.red(c)/255f;data[used++]=Color.green(c)/255f;data[used++]=Color.blue(c)/255f;data[used++]=1;}
        void tri(float[] a,float[] b,float[] c,int col){v(a[0],a[1],a[2],col);v(b[0],b[1],b[2],col);v(c[0],c[1],c[2],col);}
        void quad(float[] a,float[] b,float[] c,float[] d,int col){tri(a,b,c,col);tri(a,c,d,col);}
        void localBox(float ox,float oz,float rot,float x,float y,float z,float w,float h,float d,int c){double a=Math.toRadians(rot);box(ox+(float)(x*Math.cos(a)+z*Math.sin(a)),y,oz+(float)(-x*Math.sin(a)+z*Math.cos(a)),w,h,d,rot,c);}
        void box(float x,float y,float z,float w,float h,float d,float rot,int col){if(h<=0)return;float[][] p=new float[8][3];double a=Math.toRadians(rot);for(int i=0;i<8;i++){float dx=((i&1)==0?-1:1)*w/2,dz=((i&2)==0?-1:1)*d/2;p[i]=new float[]{x+(float)(dx*Math.cos(a)+dz*Math.sin(a)),y+((i&4)==0?-1:1)*h/2,z+(float)(-dx*Math.sin(a)+dz*Math.cos(a))};}
            quad(p[4],p[5],p[7],p[6],col);quad(p[0],p[1],p[5],p[4],shade(col,.65f));quad(p[2],p[3],p[7],p[6],shade(col,.78f));quad(p[0],p[2],p[6],p[4],shade(col,.72f));quad(p[1],p[3],p[7],p[5],shade(col,.85f));}
        void wall(float[] a,float[] b,float from,float to,float h,int col){if(to<=from)return;float len=(float)Math.hypot(b[0]-a[0],b[1]-a[1]),mid=(from+to)/2,x=a[0]+(b[0]-a[0])*mid/len,z=a[1]+(b[1]-a[1])*mid/len,rot=(float)-Math.toDegrees(Math.atan2(b[1]-a[1],b[0]-a[0]));box(x,h/2,z,to-from,h,.10f,rot,col);if(h>.2f)box(x,h+.008f,z,to-from,.018f,.11f,rot,0xff419ab2);}
        void polygon(float[][] p,float y,int col){
            List<Integer> ids=new ArrayList<>();float area=0;for(int i=0;i<p.length;i++){ids.add(i);float[] a=p[i],b=p[(i+1)%p.length];area+=a[0]*b[1]-b[0]*a[1];}float sign=area>=0?1:-1;int guard=p.length*p.length;
            while(ids.size()>2 && guard-->0){boolean ear=false;for(int j=0;j<ids.size();j++){int ia=ids.get((j+ids.size()-1)%ids.size()),ib=ids.get(j),ic=ids.get((j+1)%ids.size());float[] a=p[ia],b=p[ib],c=p[ic];if(cross(a,b,c)*sign<=.000001)continue;boolean contains=false;for(int k:ids){if(k==ia||k==ib||k==ic)continue;float[] q=p[k];if(cross(a,b,q)*sign>=0&&cross(b,c,q)*sign>=0&&cross(c,a,q)*sign>=0){contains=true;break;}}if(contains)continue;tri(new float[]{a[0],y,a[1]},new float[]{b[0],y,b[1]},new float[]{c[0],y,c[1]},col);ids.remove(j);ear=true;break;}if(!ear)break;}
        }
        float cross(float[] a,float[] b,float[] c){return(b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);}
        float[] array(){return Arrays.copyOf(data,used);}
        void append(Mesh other){if(used+other.used>data.length)data=Arrays.copyOf(data,Math.max(data.length*2,used+other.used));System.arraycopy(other.data,0,data,used,other.used);used+=other.used;}
    }
}
