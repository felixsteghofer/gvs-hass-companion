package org.example.dahoam;
import org.json.*;
final class MowerTest {
    static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }

    static void run() throws Exception {
        JSONObject data=new JSONObject("{schema_version:1,scope:'static_map_render_model',coordinate_space:'map_xy_m',geometry_summary:{parity_ok:true},layers:{zones:[{id:1,name:'Test',path_d:'M -1 -2 L 3 -2 L 3 4 L -1 4 Z',centroid:[1,1]}]},station:{x:0,y:0}}");
        MowerGeometry map=MowerGeometry.decode(data);
        check(map.shapes.size()==1&&map.minX==-1&&map.maxY==4, "Decode prepared XY map");
        data.getJSONObject("geometry_summary").put("parity_ok", false);
        boolean rejected=false;
        try {
            MowerGeometry.decode(data);
        } catch (IllegalArgumentException e) {
            rejected=true;
        }
        check(rejected, "Reject map failing geometry parity");
        rejected=false;
        try {
            MowerGeometry.path("M 0 0 C 1 2 3 4 5 6");
        } catch (IllegalArgumentException e) {
            rejected=true;
        }
        check(rejected, "Reject unsupported SVG commands instead of misdrawing");
        JSONObject trail=new JSONObject("{trail_segments:[[[0,0],[1,1]],[[8,8],[9,9]]]}");
        float[] xy=MowerGeometry.trail(trail);
        check(xy.length==12&&Float.isNaN(xy[0])&&Float.isNaN(xy[6]), "Keep disconnected trail segments separate");
        JSONObject payload=new JSONObject("{map:{revision:'v1',zones:[{id:1}]}}"),
                command=new JSONObject("{zones:[1],reset:false,expected_revision:'v1'}");
        check(MowerGeometry.mowMapMatches(payload, command), "Fresh zone selection matches map");
        command.put("expected_revision", "v2");
        check(!MowerGeometry.mowMapMatches(payload, command), "Reject changed mowing map");
        JSONObject services=new JSONObject("{navimower:{mow:{},continue_task:{}}}"), mower=new JSONObject("{state:'paused',attributes:{}}");
        command.put("expected_revision", "v1");
        check(HaCommands.supported("lawn_mower.test", mower, services, "navimower.mow", command), "Bounded zone mowing request");
        JSONObject request=HaCommands.request(1, "lawn_mower.test", "navimower.mow", command,
                new JSONObject("{device_id:'registered-device'}"));
        check(!request.has("target")&&request.getJSONObject("service_data").optString("device_id").equals("registered-device")
                &&!request.getJSONObject("service_data").has("expected_revision"),
                "Mower custom service targets the registered device only");
    }

    public static void main(String[] args) throws Exception {
        run();
        if (args.length==1) {
            JSONObject captured=new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0])),
                    java.nio.charset.StandardCharsets.UTF_8));
            MowerGeometry map=MowerGeometry.decode(captured.getJSONObject("result"));
            System.out.println("Captured prepared map decoded: "+map.shapes.size()+" shapes");
        }
    }
}
