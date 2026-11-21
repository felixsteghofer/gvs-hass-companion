package org.example.dahoam;
import org.json.*;
import java.util.*;
final class CardUxTest {
    static JSONObject j(String json) throws Exception {
        return new JSONObject(json);
    }

    static void check(boolean yes, String why) {
        if (!yes) throw new AssertionError(why);
    }

    static void run() throws Exception {
        JSONObject attrs=j("{supported_features:3,min_temp:10,max_temp:30,target_temp_step:0.5,temperature:20,target_temp_low:18,target_temp_high:24}");
        check(ClimateModel.target(attrs, j("{temperature:20.5}"))
                &&ClimateModel.target(attrs, j("{target_temp_low:18.5,target_temp_high:24}")), "Single and paired setpoints accepted");
        for (String bad:Arrays.asList("{target_temp_low:25,target_temp_high:24}", "{target_temp_low:18}",
                "{temperature:20,target_temp_low:18,target_temp_high:24}", "{target_temp_low:18.2,target_temp_high:24}",
                "{temperature:31}", "{temperature:'21'}")) check(!ClimateModel.target(attrs, j(bad)),
                "Malformed/ambiguous target rejected");
        JSONObject rangeState=j("{state:'heat_cool',attributes:{supported_features:3,min_temp:10,max_temp:30,target_temp_step:0.5,temperature:20,target_temp_low:18,target_temp_high:24}}");
        check(ClimateModel.isRange(rangeState)&&RotaryModel.ha("climate.test", rangeState).isEmpty(),
                "Range mode cannot silently use a scalar rotary default");
        check(ClimateModel.adjusted(attrs, "target_temp_low", 1).getDouble("target_temp_high")==24
                &&ClimateModel.adjusted(attrs, "target_temp_low", 1).getDouble("target_temp_low")==18.5,
                "Range adjustment preserves other bound");
        attrs.put("supported_features", 1);
        check(!ClimateModel.target(attrs, j("{target_temp_low:18,target_temp_high:24}")), "Range requires advertised support");
        check(ClimateModel.unit(new JSONObject(), "°F").equals("°F"), "HA unit system fallback preserves Fahrenheit");
        JSONObject services=j("{fan:{oscillate:{},set_direction:{},set_preset_mode:{},set_percentage:{}},climate:{set_temperature:{},set_fan_mode:{}}}"),
                fan=j("{state:'on',attributes:{supported_features:15,preset_modes:['eco'],oscillating:false}}");
        check(HaCommands.supported("fan.test", fan, services, "oscillate", j("{oscillating:true}"))
                &&HaCommands.supported("fan.test", fan, services, "set_direction", j("{direction:'reverse'}"))
                &&HaCommands.supported("fan.test", fan, services, "set_preset_mode", j("{preset_mode:'eco'}")),
                "Fan controls follow advertised features/services");
        check(!HaCommands.supported("fan.test", fan, services, "oscillate", j("{oscillating:1}"))
                &&!HaCommands.supported("fan.test", fan, services, "set_preset_mode", j("{preset_mode:'boost'}")),
                "Fan payload and presets are bounded");
        fan.getJSONObject("attributes").put("supported_features", 1);
        check(!HaCommands.supported("fan.test", fan, services, "set_direction", j("{direction:'forward'}")),
                "Absent direction is not invented");
        check(SensorPresentation.value("binary_sensor.window", j("{state:'on',attributes:{device_class:'window'}}")).equals("Geöffnet")
                &&SensorPresentation.value("binary_sensor.motion", j("{state:'off',attributes:{device_class:'motion'}}"))
                .equals("Keine Bewegung"), "Binary device classes have useful labels");
        check(SensorPresentation.value("sensor.power",
                j("{state:'1234.5678',attributes:{unit_of_measurement:'W',suggested_display_precision:1}}")).equals("1234,6 W"),
                "Measurement precision and units");
        check(SensorPresentation.value("sensor.power", j("{state:'unavailable',attributes:{unit_of_measurement:'W'}}"))
                .equals("Nicht verfügbar"), "Unknown measurement is never zero or unit-only");
        EnergyPrefs.validate(j("{roles:{grid_import:'sensor.grid',solar:'sensor.solar'}}"));
        for (String bad:Arrays.asList("{roles:{grid_import:'light.test'}}", "{roles:{solar:'sensor.a',home:'sensor.a'}}",
                "{roles:{invented:'sensor.a'}}")) {
            boolean rejected=false;
            try {
                EnergyPrefs.validate(j(bad));
            } catch (JSONException expected) {
                rejected=true;
            }
            check(rejected, "Invalid power-role mapping rejected");
        }
        check(EnergyPrefs.power(j("{attributes:{unit_of_measurement:'kW'}}"))
                &&!EnergyPrefs.power(j("{attributes:{unit_of_measurement:'kWh'}}")), "Power roles exclude energy counters");
        JSONObject energySources=j("{energy_sources:[{type:'grid',flow_from:[{stat_energy_from:'sensor.import'}],flow_to:[{stat_energy_from:'sensor.export'}]},{type:'solar',stat_energy_from:'external:solar'},{type:'gas',stat_energy_from:'sensor.gas'}]}");
        check(EnergyPrefs.historySources(energySources, false).toString().equals("[\"sensor.import\"]")
                &&EnergyPrefs.historySources(energySources, true).toString().equals("[\"external:solar\"]"),
                "Energy graphs do not mix grid import/export, solar, or gas quantities");
        Config config=Config.empty();
        config.haEntities().put("camera.test", j("{source:'ha'}")).put("lawn_mower.test", j("{source:'ha'}"));
        JSONArray cards=new JSONArray();
        for (String type:Arrays.asList("area", "grid", "heading",
                "custom:mushroom-template-badge")) cards.put(j("{native_type:'"+type+"',card_config:{}}"));
        cards.put(j("{native_type:'custom:button-card',card_config:{label:'[[[ old JS summary ]]]'}}"));
        cards.put(j("{native_type:'custom:button-card',entity_id:'camera.test',card_config:{primary:'[[[ ignored ]]]'}}"));
        cards.put(j("{native_type:'custom:navimower-map-card',entity_id:'lawn_mower.test',card_config:{}}"));
        cards.put(j("{native_type:'markdown',card_config:{content:'Room note'}}"));
        cards.put(j("{native_type:'custom:button-card',card_config:{tap_action:{action:'call-service',service:'light.turn_on',target:{entity_id:'light.example'}}}}"));
        JSONObject displays=new JSONObject().put("cards", cards);
        String original=displays.toString();
        HomeLayout.Plan plan=HomeLayout.build(displays, config);
        boolean note=false, action=false, mower=false;
        for (int i=0;i<plan.cards.length();i++) {
            JSONObject card=plan.cards.getJSONObject(i);
            String type=card.optString("native_type");
            check(!CardPolicy.wrapper(type)&&!CardPolicy.template(type)&&!type.equals("custom:navimower-map-card"),
                    "Retired runtime types are absent");
            note|=type.equals("native:note");
            action|=type.equals("native:action");
            mower|=card.optString("entity_id").equals("lawn_mower.test")&&!card.has("native_type");
        }
        check(note&&action&&mower&&displays.toString().equals(original),
                "Static notes, explicit actions and basic mower survive without rewriting saved provenance");
        JSONArray cameras=new JSONArray().put(j("{entity_id:'camera.test'}"))
                .put(j("{native_type:'picture-glance',entity_id:'camera.test',card_config:{camera_image:'camera.test',entities:['binary_sensor.door']}}"));
        HomeLayout.Plan cameraPlan=HomeLayout.build(new JSONObject().put("cards", cameras), config);
        boolean extras=false;
        for (int n=0;n<cameraPlan.cards.length();n++) {
            JSONObject camera=cameraPlan.cards.getJSONObject(n);
            if (camera.optString("entity_id").equals("camera.test")) extras=camera.getJSONObject("card_config").getJSONArray("entities")
                    .getString(0).equals("binary_sensor.door");
        }
        check(extras, "Camera canonicalization retains auxiliary glance entities even when a plain card wins");
        Config energy=Config.empty();
        JSONObject prefs=j("{roles:{solar:'sensor.solar'}}");
        PresentationPatch patch=PresentationPatch.preferences("energy", prefs);
        energy.presentation("energy", prefs);
        Config disk=Config.empty();
        patch.apply(disk);
        Config.validate(disk.data);
        check(disk.data.getJSONObject("energy").getJSONObject("roles").getString("solar").equals("sensor.solar"),
                "Energy mappings persist as detached section patches");
    }
}
