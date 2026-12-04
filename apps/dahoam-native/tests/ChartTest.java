package org.example.dahoam;
import java.util.*;
import org.json.*;
final class ChartTest {
    static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }

    static void run() throws Exception {
        List<ChartData.Point> points=new ArrayList<>();
        for (int i=0;i<10000;i++) points.add(new ChartData.Point(1700000000000L+i*1000, i==4000?9000:i==4001?Double.NaN:20));
        List<ChartData.Point> result=ChartData.bounded(points, 512);
        check(result.size()<=512, "Bound chart size");
        check(result.get(0)==points.get(0)&&result.get(result.size()-1)==points.get(points.size()-1), "Preserve range endpoints");
        check(result.stream().anyMatch(p->p.value==9000), "Retain isolated peak");
        check(result.stream().anyMatch(p->Double.isNaN(p.value)), "Retain missing-data gap");
        JSONArray response=new JSONArray("[[{entity_id:'sensor.test',state:'10',last_changed:'2026-11-03T10:00:00Z'},{state:'unavailable',last_changed:'2026-11-03T11:00:00Z'},{state:'20',last_changed:'2026-11-03T12:00:00Z'}]]");
        ChartData history=ChartData.history(response, Arrays.asList("sensor.test"));
        check(history.series.size()==1&&history.series.get(0).points.size()==3, "Decode compact history");
        check(Double.isNaN(history.series.get(0).points.get(1).value), "Do not invent unavailable readings");
        ChartData compact=ChartData.history(new JSONArray("[[{entity_id:'sensor.test',state:'10',last_changed:'2026-11-03T10:00:00Z'},{state:'12',last_changed:'2026-11-03T11:00:00Z'}]]"),
                Arrays.asList("sensor.test"));
        check(compact.hasValues()&&compact.series.get(0).points.size()==2, "Real minimal REST history keeps all samples");
        ChartData single=ChartData.history(new JSONArray("[[{entity_id:'sensor.test',state:'10',last_changed:'2026-11-03T10:00:00Z'}]]"),
                Arrays.asList("sensor.test"));
        check(single.hasValues()&&single.series.get(0).points.size()==1, "Constant sensor's single recorder value is usable");
        check(!ChartData.history(new JSONArray("[[]]"), Arrays.asList("sensor.test")).hasValues(),
                "Empty rows are not successful numeric history");
        check(!ChartData.history(new JSONArray("[[{state:'unavailable',last_changed:'2026-11-03T10:00:00Z'}]]"),
                Arrays.asList("sensor.test")).hasValues(), "Unavailable-only history reports no numeric recordings");
        JSONObject stats=new JSONObject("{'sensor.test':[{start:1793700000,change:2},{start:1793703600,change:null}]} ");
        ChartData values=ChartData.statistics(stats, Arrays.asList("sensor.test"), Arrays.asList("change"));
        check(values.series.get(0).points.get(0).time==1793700000000L, "HA statistic timestamp seconds");
        check(Double.isNaN(values.series.get(0).points.get(1).value), "Null statistic stays missing");
        JSONObject services=new JSONObject("{vacuum:{start:{},clean_spot:{},return_to_base:{}},lawn_mower:{start_mowing:{},dock:{}},media_player:{select_source:{},volume_mute:{}}}");
        JSONObject vacuum=new JSONObject("{state:'idle',attributes:{supported_features:8192}}");
        check(HaCommands.supported("vacuum.test", vacuum, services, "start", new JSONObject()), "Vacuum start bit");
        check(!HaCommands.supported("vacuum.test", vacuum, services, "clean_spot", new JSONObject()), "Reject unadvertised spot cleaning");
        vacuum.getJSONObject("attributes").put("supported_features", 1024);
        check(HaCommands.supported("vacuum.test", vacuum, services, "clean_spot", new JSONObject()), "Official spot-clean feature bit");
        JSONObject mower=new JSONObject("{state:'docked',attributes:{supported_features:1}}");
        check(HaCommands.supported("lawn_mower.test", mower, services, "start_mowing", new JSONObject()), "Mower start feature");
        check(!HaCommands.supported("lawn_mower.test", mower, services, "dock", new JSONObject()), "Mower dock requires own feature");
        JSONObject player=new JSONObject("{state:'playing',attributes:{supported_features:2056,source_list:['Radio']}}");
        check(HaCommands.supported("media_player.test", player, services, "select_source", new JSONObject("{source:'Radio'}")),
                "Advertised media source");
        check(!HaCommands.supported("media_player.test", player, services, "select_source", new JSONObject("{source:'Injected'}")),
                "Reject arbitrary media source");
        check(!HaCommands.supported("media_player.test", player, services, "volume_mute", new JSONObject("{is_volume_muted:'true'}")),
                "Mute requires boolean");
        services.put("dreame_vacuum", new JSONObject("{vacuum_clean_segment:{}}"));
        JSONObject dreame=new JSONObject("{state:'idle',attributes:{selected_map:'map-a',rooms:{'map-a':[{id:1,name:'Room'}]}}}"),
                segment=new JSONObject("{segments:[1],repeats:1,expected_map:'map-a'}");
        check(HaCommands.supported("vacuum.test", dreame, services, "dreame_vacuum.vacuum_clean_segment", segment),
                "Segment must belong to selected map");
        segment.put("expected_map", "map-b");
        check(!HaCommands.supported("vacuum.test", dreame, services, "dreame_vacuum.vacuum_clean_segment", segment),
                "Changing maps invalidates room selection");
        segment.put("expected_map", "map-a").put("segments", new JSONArray("[1,1]"));
        check(!HaCommands.supported("vacuum.test", dreame, services, "dreame_vacuum.vacuum_clean_segment", segment),
                "Duplicate room selection rejected");
        segment.put("segments", new JSONArray("[1]"));
        dreame.getJSONObject("attributes").put("customized_cleaning", true);
        check(HaCommands.supported("vacuum.test", dreame, services, "dreame_vacuum.vacuum_clean_segment", segment),
                "Per-room settings allow room cleaning with one pass");
        segment.put("repeats", 2);
        check(!HaCommands.supported("vacuum.test", dreame, services, "dreame_vacuum.vacuum_clean_segment", segment),
                "Per-room settings reject an overriding pass count");
        segment.put("repeats", 1);
        dreame.getJSONObject("attributes").remove("customized_cleaning");
        services.getJSONObject("dreame_vacuum").put("vacuum_set_cleaning_sequence", new JSONObject()).put("vacuum_set_custom_cleaning", new JSONObject());
        JSONObject two=new JSONObject("{state:'docked',attributes:{selected_map:'map-a',rooms:{'map-a':[{id:1},{id:2}]}}}");
        JSONObject order=new JSONObject("{cleaning_sequence:[2,1],expected_map:'map-a'}");
        check(HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_cleaning_sequence", order),
                "Room order covering every room accepted");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_cleaning_sequence",
                new JSONObject("{cleaning_sequence:[2],expected_map:'map-a'}")), "Room order must list every room");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_cleaning_sequence",
                new JSONObject("{cleaning_sequence:[2,2],expected_map:'map-a'}")), "Room order rejects duplicates");
        JSONObject room=new JSONObject("{segment_id:[2],suction_level:[3],repeats:[2],cleaning_mode:[2],wetness_level:[20],expected_map:'map-a'}");
        check(HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_custom_cleaning", room),
                "Per-room settings for one room accepted");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_custom_cleaning",
                new JSONObject(room.toString()).put("suction_level", new JSONArray("[4]"))), "Suction above Turbo rejected");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_custom_cleaning",
                new JSONObject(room.toString()).put("segment_id", new JSONArray("[1,2]"))), "Per-room settings change one room per call");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_custom_cleaning",
                new JSONObject(room.toString()).put("segment_id", new JSONArray("[9]"))), "Unknown room rejected");
        two.put("state", "cleaning");
        check(!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_custom_cleaning", room)
                &&!HaCommands.supported("vacuum.test", two, services, "dreame_vacuum.vacuum_set_cleaning_sequence", order),
                "Room settings and order locked while cleaning");
        JSONObject sent=HaCommands.request(2, "vacuum.test", "dreame_vacuum.vacuum_set_custom_cleaning", room);
        check(sent.optString("service").equals("vacuum_set_custom_cleaning")&&!sent.getJSONObject("service_data").has("expected_map"),
                "Per-room settings sent to the Dreame service without the map guard");
        JSONObject command=HaCommands.request(1, "vacuum.test", "dreame_vacuum.vacuum_clean_segment", segment);
        check(command.optString("domain").equals("dreame_vacuum")&&!command.getJSONObject("service_data").has("expected_map"),
                "Only permitted Dreame service and public payload transmitted");

    }
}
