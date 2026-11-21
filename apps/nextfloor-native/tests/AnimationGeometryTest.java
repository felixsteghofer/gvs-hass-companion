package org.example.nextfloor;

import org.json.*;
import java.util.*;

final class AnimationGeometryTest {
    static void close(float actual,float expected,String label){if(Math.abs(actual-expected)>.001f)throw new AssertionError(label+": "+actual+" != "+expected);}
    static void finite(FloorView.Mesh m){float[] a=m.array();if(a.length==0||a.length%21!=0)throw new AssertionError("Invalid triangle stream");for(float f:a)if(Float.isNaN(f)||Float.isInfinite(f))throw new AssertionError("Non-finite geometry");}
    static void run(Plan plan) throws Exception {
        Motion.Value value=new Motion.Value(0);value.move(100,1000,1000);close(value.at(1000),0,"Tween start");close(value.at(1500),50,"Tween midpoint");float before=value.at(1600);value.move(0,1600,1000);close(value.at(1600),before,"Interrupt continuity");close(value.at(2600),0,"Exact endpoint");if(value.active(2600))throw new AssertionError("Settled tween must stop scheduling frames");
        Motion.Value repeat=new Motion.Value(0);repeat.move(100,0,1000);repeat.at(400);repeat.move(100,400,1000);close(repeat.at(1000),100,"Identical target must not postpone settling");close(Motion.angle(350,10),370,"Short rotation");
        List<Roof.Part> roofs=Roof.parts(plan);JSONObject settings=plan.building.optJSONObject("settings"),roof=settings==null?new JSONObject():settings.optJSONObject("roof");if(roof==null)roof=new JSONObject();int panels=0;
        for(Roof.Part p:roofs){close(p.height(0),p.eaveA,"Roof eave A");if(!p.flat()&&!p.shape.equals("pent")){close(p.height(p.width),p.eaveB,"Roof eave B");close(p.eaveA+p.ridge*p.gradA,p.eaveB+(p.width-p.ridge)*p.gradB,"Continuous gable ridge");}finite(p.mesh(roof));panels+=p.panelsBuilt;if(p.owner==null)throw new AssertionError("Roof has no supporting floor");}
        int expected=0;JSONArray fields=Plan.array(roof,"solar");for(int i=0;i<fields.length();i++){JSONObject f=fields.getJSONObject(i);expected+=f.optInt("rows",1)*f.optInt("cols",1);}if(panels!=expected)throw new AssertionError("Solar layout lost modules: "+panels+" of "+expected);
        int covers=0,garages=0;for(Plan.Floor f:plan.floors)for(CoverModel c:CoverModel.list(f)){covers++;if(c.garage)garages++;close(c.normalX*c.normalX+c.normalZ*c.normalZ,1,"Unit garage track direction");if((c.room.x-c.x)*c.normalX+(c.room.z-c.z)*c.normalZ<0)throw new AssertionError("Door track points outside room");finite(c.frame());finite(c.panel());}
        JSONObject state=new JSONObject().put("state","open").put("attributes",new JSONObject().put("current_position",65));close(CoverModel.reportedPosition(state),65,"Reported position");state.put("state","unavailable");if(!Float.isNaN(CoverModel.reportedPosition(state)))throw new AssertionError("Unavailable must not render a known position");if(!Float.isNaN(CoverModel.reportedPosition(null)))throw new AssertionError("Missing position");
        System.out.println("Passed interruptible/settling motion checks; "+roofs.size()+" finite roof sections, "+panels+" solar modules, "+covers+" cover models ("+garages+" garage), and unknown-state guards.");
    }
}
