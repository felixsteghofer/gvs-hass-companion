package org.example.nextfloor;

import org.json.*;
import java.util.*;

/** NextFloor's JSON model is consumed directly; it remains owned by the integration. */
public final class Plan {
    public final JSONObject building;
    public final List<Floor> floors = new ArrayList<>();
    public Plan(JSONObject json) throws JSONException {
        building = json.has("data") ? json.getJSONObject("data").getJSONObject("building") : json.optJSONObject("building") != null ? json.getJSONObject("building") : json;
        JSONArray fs = building.optJSONArray("floors");
        if (fs == null) throw new JSONException("NextFloor plan has no floors");
        for(int i=0;i<fs.length();i++) floors.add(new Floor(fs.getJSONObject(i)));
        if(floors.isEmpty()) throw new JSONException("NextFloor plan is empty");
    }
    public static boolean entity(String s) { return s != null && !s.equals("none") && s.matches("[a-z_]+\\.[a-z0-9_]+"); }
    public static String lightService(JSONObject state){if(state==null)return null;String s=state.optString("state");return s.equals("on")?"turn_off":s.equals("off")?"turn_on":null;}
    public static JSONArray array(JSONObject o,String k) { JSONArray a=o.optJSONArray(k); return a==null ? new JSONArray():a; }
    /** Floors within half a metre share one storey, including adjacent garages. */
    public static float displayElevation(List<Floor> floors,Floor floor,boolean exploded) {
        if(!exploded)return floor.elevation;
        List<Float> levels=new ArrayList<>();
        for(Floor f:floors){boolean found=false;for(float y:levels)if(Math.abs(y-f.elevation)<.5f)found=true;if(!found)levels.add(f.elevation);}
        int below=0;for(float y:levels)if(y<floor.elevation-.5f)below++;
        return floor.elevation+below*4.2f;
    }
    public static class Room {
        public final JSONObject json;
        public final String id,name,area;
        public final float[][] points;
        public final float x,z;
        Room(JSONObject o) throws JSONException {
            json=o;id=o.optString("id");name=o.optString("name",id);area=o.optString("area_id","");
            JSONArray ps=o.getJSONArray("points");points=new float[ps.length()][2];float sx=0,sz=0;
            for(int i=0;i<ps.length();i++){points[i][0]=(float)ps.getJSONArray(i).getDouble(0);points[i][1]=(float)ps.getJSONArray(i).getDouble(1);sx+=points[i][0];sz+=points[i][1];}
            x=sx/points.length;z=sz/points.length;
        }
        public boolean contains(float px,float pz) {
            boolean inside=false;
            for(int i=0,j=points.length-1;i<points.length;j=i++) {
                float[] a=points[i],b=points[j];
                if((a[1]>pz)!=(b[1]>pz) && px<(b[0]-a[0])*(pz-a[1])/(b[1]-a[1])+a[0]) inside=!inside;
            }return inside;
        }
    }
    public static class Floor {
        public final JSONObject json;
        public final String id,name;
        public final float elevation,height;
        public final List<Room> rooms=new ArrayList<>();
        public final JSONArray furniture,openings;
        public float minX=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
        Floor(JSONObject o) throws JSONException {
            json=o;id=o.optString("id");name=o.optString("name",id);elevation=(float)o.optDouble("elevation",0);height=(float)o.optDouble("height",2.5);
            JSONArray rs=array(o,"rooms");for(int i=0;i<rs.length();i++){Room r=new Room(rs.getJSONObject(i));rooms.add(r);for(float[] p:r.points){minX=Math.min(minX,p[0]);maxX=Math.max(maxX,p[0]);minZ=Math.min(minZ,p[1]);maxZ=Math.max(maxZ,p[1]);}}
            furniture=array(o,"furniture");openings=array(o,"openings");
            if(rooms.isEmpty()){minX=minZ=0;maxX=maxZ=10;}
        }
        public Room room(String id){for(Room r:rooms)if(r.id.equals(id))return r;return null;}
    }
}
