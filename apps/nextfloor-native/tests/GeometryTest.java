package org.example.nextfloor;

import java.nio.file.*;
import org.json.JSONObject;

/** Checks polygon triangulation for concavity, reversed winding, and the supplied real plan. */
public final class GeometryTest {
    static int tests;
    static void check(float[][] polygon){
        FloorView.Mesh mesh=new FloorView.Mesh();mesh.polygon(polygon,0,0xffffff);
        double area=0;for(int i=0;i<polygon.length;i++){float[] a=polygon[i],b=polygon[(i+1)%polygon.length];area+=a[0]*b[1]-b[0]*a[1];}area=Math.abs(area/2);
        double triangles=0;float[] data=mesh.array();
        for(int i=0;i<data.length;i+=21){double ax=data[i],az=data[i+2],bx=data[i+7],bz=data[i+9],cx=data[i+14],cz=data[i+16];triangles+=Math.abs((bx-ax)*(cz-az)-(bz-az)*(cx-ax))/2;}
        if(Math.abs(triangles-area)>Math.max(.0001,area*.00001))throw new AssertionError("Triangulation coverage: expected "+area+", got "+triangles);
        if(data.length/21!=polygon.length-2)throw new AssertionError("Expected n-2 triangles");tests++;
    }
    public static void main(String[] args) throws Exception {
        float[][] concave={{0,0},{4,0},{4,2},{2,2},{2,4},{0,4}};check(concave);
        float[][] reverse=new float[concave.length][];for(int i=0;i<concave.length;i++)reverse[i]=concave[concave.length-1-i];check(reverse);
        check(new float[][]{{0,0},{2,0},{0,2}});
        Plan plan=new Plan(new JSONObject(new String(Files.readAllBytes(Paths.get(args[0])),"UTF-8")));
        int rooms=0;for(Plan.Floor f:plan.floors)for(Plan.Room r:f.rooms){check(r.points);rooms++;}
        if(!Plan.entity("light.living_room")||Plan.entity("none")||Plan.entity("https://example.com"))throw new AssertionError("Entity validation");
        if(!"turn_off".equals(Plan.lightService(new JSONObject().put("state","on")))||!"turn_on".equals(Plan.lightService(new JSONObject().put("state","off")))||Plan.lightService(null)!=null||Plan.lightService(new JSONObject().put("state","unavailable"))!=null||Plan.lightService(new JSONObject().put("state","unknown"))!=null)throw new AssertionError("Light commands must require a known state");
        if(!FloorView.isLight(new JSONObject().put("entity","light.test").put("type","led_strip"))||FloorView.isLight(new JSONObject().put("entity","none").put("type","lamp")))throw new AssertionError("Direct light targets must use real entity IDs");
        FloorView.Mesh lifted=new FloorView.Mesh();lifted.offsetY=7;lifted.polygon(new float[][]{{0,0},{1,0},{0,1}},.25f,0xffffff);float[] data=lifted.array();for(int i=1;i<data.length;i+=7)if(data[i]!=7.25f)throw new AssertionError("Overview elevation transform");
        java.util.List<Plan.Floor> stack=new java.util.ArrayList<>();for(double y:new double[]{0,3,-.05})stack.add(new Plan.Floor(new JSONObject().put("elevation",y)));
        if(Math.abs(Plan.displayElevation(stack,stack.get(0),true))>.01||Math.abs(Plan.displayElevation(stack,stack.get(1),true)-7.2f)>.01||Math.abs(Plan.displayElevation(stack,stack.get(2),true)+.05f)>.01||Plan.displayElevation(stack,stack.get(1),false)!=3)throw new AssertionError("Sibling floors and exploded storeys");
        System.out.println("Passed "+tests+" polygon tests ("+rooms+" actual rooms, "+plan.floors.size()+" floors), direct-light command/target checks and whole-building elevation checks.");
        AnimationGeometryTest.run(plan);
    }
}
