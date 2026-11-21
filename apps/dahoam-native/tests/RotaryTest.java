package org.example.dahoam;
import org.json.*;
import java.util.*;

final class RotaryTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static JSONObject json(String value) throws Exception {
        return new JSONObject(value);
    }

    static RotaryModel.Control control(List<RotaryModel.Control> list, String id) {
        for (RotaryModel.Control c:list) if (c.id.equals(id)) return c;
        throw new AssertionError("Missing rotary control "+id);
    }

    static void run() throws Exception {
        check(RotaryModel.delta(Protocol.parse(Protocol.frame(3, "octrl", "uid=4.1,ofun=4,a01=7")))==7, "Clockwise count");
        check(RotaryModel.delta(Protocol.parse(Protocol.frame(4, "octrl", "uid=4.1,ofun=4,a02=8")))==-8, "Counterclockwise count");
        for (String params:Arrays.asList("uid=1.1,ofun=1,a01=1", "uid=4.2,ofun=4,a01=1", "uid=4.1,ofun=4,a01=0", "uid=4.1,ofun=4,a01=-1",
                "uid=4.1,ofun=4,a01=10001", "uid=4.1,ofun=4,a01=x",
                "uid=4.1,ofun=4,a01=1,a02=1")) check(RotaryModel.delta(Protocol.parse(Protocol.frame(2, "octrl", params)))==0,
                "Invalid/ambiguous rotary input ignored");
        RotaryModel.Accumulator burst=new RotaryModel.Accumulator();
        burst.add(1, 1, false);
        burst.add(-1, 1, false);
        check(burst.drain()==0, "Opposite turns cancel inside one burst");
        burst.clear();
        check(!burst.add(3, 4, false)&&burst.drain()==0, "Partial detent waits");
        check(burst.add(1, 4, false)&&burst.drain()==1, "Raw count calibration accumulates");
        burst.add(4, 4, true);
        check(burst.drain()==-1, "Reverse direction");
        burst.add(Integer.MAX_VALUE, 1, false);
        check(burst.drain()==20, "Large event capped");
        burst.add(Integer.MIN_VALUE, 1, false);
        check(burst.drain()==-20, "Negative event capped without overflow");
        burst.add(3, 4, false);
        burst.clear();
        check(!burst.add(1, 4, false), "Cancel discards partial counts");
        JSONObject lamp=json("{state:'on',attributes:{supported_color_modes:['color_temp'],brightness:153,color_temp_kelvin:3000,min_color_temp_kelvin:2200,max_color_temp_kelvin:6500}}");
        RotaryModel.Control brightness=control(RotaryModel.ha("light.demo", lamp), "brightness");
        check(brightness.adjusted(1, 1)==65&&brightness.adjusted(-1, 1)==55, "Brightness relative steps");
        check(brightness.adjusted(100, 1)==100&&brightness.adjusted(-100, 1)==0, "Brightness clamps");
        check(brightness.adjusted(1, 2)==70, "Step multiplier");
        RotaryModel.Control white=control(RotaryModel.ha("light.demo", lamp), "white");
        check(white.adjusted(1, 1)==3100&&white.adjusted(-20, 1)==2200, "White-temperature bounds");
        check(RotaryModel.ha("light.binary", json("{state:'on',attributes:{supported_color_modes:['onoff']}} ")).isEmpty(),
                "No numeric action for binary light");
        lamp.getJSONObject("attributes").remove("brightness");
        check(!control(RotaryModel.ha("light.demo", lamp), "brightness").known(), "Unknown feedback not fabricated");
        lamp.put("state", "off");
        check(control(RotaryModel.ha("light.demo", lamp), "brightness").adjusted(1, 1)==5, "Off dimmer begins at zero");
        RotaryModel.Control temperature=control(RotaryModel.ha("climate.demo",
                json("{state:'heat',attributes:{supported_features:1,temperature:21,min_temp:16,max_temp:26,target_temp_step:0.5}}")),
                "temperature");
        check(temperature.adjusted(1, 1)==21.5&&temperature.adjusted(100, 1)==26, "Temperature native steps/bounds");
        RotaryModel.Control volume=control(RotaryModel.ha("media_player.demo",
                json("{state:'playing',attributes:{supported_features:4,volume_level:0.5}}")), "volume");
        check(Math.abs(volume.adjusted(1, 1)-.51)<.00001&&volume.display(.52).equals("52 %"), "Volume scale/display");
        RotaryModel.Control number=control(RotaryModel.ha("number.demo", json("{state:'0.75',attributes:{min:0.25,max:1.4,step:0.25}}")),
                "value");
        check(number.adjusted(1, 1)==1&&number.adjusted(100, 1)==1.25, "Fractional number grid and nonaligned ceiling");
        Map<String, String> state=new HashMap<>();
        state.put("a02", "50");
        state.put("a04", "3000");
        check(control(RotaryModel.knx(json("{ofun:'9',ocfg:'100',ospmin:'2000',ospmax:'6000'}"), state), "white").adjusted(1, 1)==3100,
                "KNX raw white scale");
        state.put("a02", "100");
        check(!control(RotaryModel.knx(json("{ofun:'19',ocfg:'16384'}"), state), "temperature").known(), "KNX setpoint sentinel ignored");
        RotaryPrefs defaults=new RotaryPrefs(null);
        check(defaults.focused("ha:media_player.any").equals("auto"), "Detail defaults require no entity definitions");
        check(RotaryModel.select(Arrays.asList(white, brightness), "auto")==brightness
                &&RotaryModel.select(Arrays.asList(volume), defaults.focused("ha:media_player.any"))==volume,
                "Automatic dimmer brightness and media volume are stable priorities");
        check(RotaryModel.select(Arrays.asList(temperature), "auto")==temperature
                &&RotaryModel.select(Arrays.asList(number), "auto")==number, "Thermostat and numeric helper defaults");
        for (String domain:Arrays.asList("cover", "fan")) {
            JSONObject feedback=domain.equals("cover")?json("{state:'open',attributes:{supported_features:132,current_position:50,current_tilt_position:25}}"):json("{state:'on',attributes:{supported_features:1,percentage:40,percentage_step:5}}");
            check(RotaryModel.select(RotaryModel.ha(domain+".any", feedback), "auto")
                    .id.equals(domain.equals("cover")?"position":"percentage"), "Cover/fan default");
        }
        check(RotaryModel.select(Arrays.asList(brightness, white), "white")==white&&RotaryModel.select(Arrays.asList(volume), "none")==null
                &&RotaryModel.select(Arrays.asList(volume), "brightness")==null&&RotaryModel.select(Collections.emptyList(), "auto")==null,
                "Explicit mappings, opt-out and unsupported devices never fall back");
        JSONObject prefs=json("{general:{target:'ha:light.demo',action:'brightness'},devices:{'ha:light.demo':'white'},counts_per_step:4,step_multiplier:2,reverse:true}");
        RotaryPrefs.validate(prefs);
        RotaryPrefs restored=new RotaryPrefs(new JSONObject(prefs.toString()));
        check(restored.counts()==4&&restored.multiplier()==2&&restored.reverse()&&restored.focused("ha:light.demo").equals("white")
                &&restored.focused("ha:light.other").equals("auto"), "Mapping persistence/default focus");
        for (String invalid:Arrays.asList("{counts_per_step:0}", "{counts_per_step:'2'}", "{step_multiplier:3}", "{reverse:1}",
                "{general:{target:'ha:light.demo',action:'toggle'}}", "{devices:{'ha:light.demo':'run_shell'}}",
                "{general:{target:'invalid',action:'volume'}}")) {
            boolean rejected=false;
            try {
                RotaryPrefs.validate(json(invalid));
            } catch (JSONException expected) {
                rejected=true;
            }
            check(rejected, "Malformed rotary config rejected");
        }
    }
}
