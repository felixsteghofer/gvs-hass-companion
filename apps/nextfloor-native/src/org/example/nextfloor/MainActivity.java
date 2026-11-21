package org.example.nextfloor;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.util.*;

/** A native, read-only NextFloor viewer with explicit user-operated HA controls. */
public final class MainActivity extends Activity implements HaClient.Listener {
    private static final int BG=Ui.BG,TEXT=Ui.TEXT,MUTED=Ui.MUTED,ACCENT=Ui.CYAN;
    private static final String DEFAULT_SERVER="";
    private Plan plan;private int floorIndex=-1;private Plan.Room selected;
    private FloorView view;private LinearLayout rail,railItems,sideContent,body;private ScrollView inspector;private TextView status,heading,subtitle,modeButton;private HaClient client;
    private final Map<Integer,Ui.FloorCard> floorCards=new HashMap<>();private TextView allFloors;
    private boolean collapsed,exploded=true,roomLabels=true,diagnostics,interactionTest,showRoof=true,animations=true,focusRequested;
    private String focusedEntity;
    private String connectionText="Planvorschau";
    private final Map<String,String> pendingLights=new HashMap<>();
    private final Map<String,Long> pendingLightRequests=new HashMap<>(),lastLightTaps=new HashMap<>();private long lightRequestSequence;
    private TokenStore tokens;private boolean top,live,resumed;private String server;private Dialog loginDialog;
    private final Handler handler=new Handler(Looper.getMainLooper());private boolean pendingUpdate,controlTracking;
    private Map<String,JSONObject> visibleStates=new HashMap<>();private int metadataVersion;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,WindowManager.LayoutParams.FLAG_FULLSCREEN);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN);
        server=getPreferences(0).getString("server",DEFAULT_SERVER);tokens=new TokenStore(this);client=new HaClient(tokens,this);
        try{File cached=new File(getFilesDir(),"building.json");InputStream input=cached.exists()?new FileInputStream(cached):getAssets().open("building.json");plan=new Plan(new JSONObject(read(input)));}
        catch(Exception e){fatal("No valid NextFloor plan was bundled. Rebuild with a plan export.");return;}
        collapsed=getPreferences(0).getBoolean("rail_collapsed",false);exploded=getPreferences(0).getBoolean("exploded",true);roomLabels=getPreferences(0).getBoolean("room_labels",true);diagnostics=getPreferences(0).getBoolean("diagnostics",false);showRoof=getPreferences(0).getBoolean("show_roof",true);animations=getPreferences(0).getBoolean("animations",true);interactionTest=getIntent().getBooleanExtra("interaction_test",false);
        makeUI();setFloor(-1);
        if(getIntent().getBooleanExtra("benchmark",false))handler.postDelayed(()->view.benchmark(),1500);
    }
    private void makeUI(){
        body=new LinearLayout(this);body.setBackgroundColor(BG);setContentView(body);
        rail=new LinearLayout(this);rail.setOrientation(1);rail.setPadding(14,14,14,12);rail.setBackgroundColor(0xff0c121c);body.addView(rail,new LinearLayout.LayoutParams(collapsed?72:236,-1));buildRail();
        FrameLayout stage=new FrameLayout(this);body.addView(stage,new LinearLayout.LayoutParams(0,-1,1));
        view=new FloorView(this,new FloorView.Listener(){public void selected(Plan.Floor f,Plan.Room r){if(floorIndex<0&&f!=null)setFloor(plan.floors.indexOf(f));else select(r);}public void lightTapped(String id){toggleLight(id);}public void coverTapped(String id){openCover(id);}});stage.addView(view,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout title=new LinearLayout(this);title.setOrientation(1);heading=text("Dein Zuhause",25,TEXT);heading.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));title.addView(heading);subtitle=text("Alle Etagen",13,MUTED);subtitle.setPadding(0,5,0,0);title.addView(subtitle);FrameLayout.LayoutParams tp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT);tp.setMargins(28,24,0,0);stage.addView(title,tp);
        LinearLayout tools=new LinearLayout(this);View reset=Ui.iconButton(this,"reset","Ansicht zentrieren",()->view.reset());tools.addView(reset,new LinearLayout.LayoutParams(46,46));View settings=Ui.iconButton(this,"settings","Einstellungen",this::settings);LinearLayout.LayoutParams si=new LinearLayout.LayoutParams(46,46);si.leftMargin=10;tools.addView(settings,si);FrameLayout.LayoutParams tl=new FrameLayout.LayoutParams(-2,-2,Gravity.RIGHT|Gravity.TOP);tl.setMargins(0,22,24,0);stage.addView(tools,tl);
        status=text("○  Planvorschau",12,MUTED);status.setPadding(14,9,14,9);status.setBackground(Ui.background(0xe8111d29,16,0));FrameLayout.LayoutParams sl=new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT|Gravity.BOTTOM);sl.setMargins(24,0,0,20);stage.addView(status,sl);
        modeButton=button("3D  /  2D",()->{top=!top;view.top(top);modeButton.setText(top?"2D  /  3D":"3D  /  2D");});FrameLayout.LayoutParams ml=new FrameLayout.LayoutParams(102,42,Gravity.RIGHT|Gravity.BOTTOM);ml.setMargins(0,0,24,20);stage.addView(modeButton,ml);
        inspector=new ScrollView(this);inspector.setFillViewport(true);inspector.setBackgroundColor(Ui.PANEL);inspector.setVisibility(View.GONE);body.addView(inspector,new LinearLayout.LayoutParams(302,-1));
        sideContent=new LinearLayout(this);sideContent.setPadding(18,20,18,18);sideContent.setOrientation(1);inspector.addView(sideContent);
        view.options(roomLabels,diagnostics,exploded);
        view.effects(showRoof,animations);
    }
    private TextView text(String s,int size,int color){return Ui.text(this,s,size,color);}
    private TextView button(String s,Runnable r){return Ui.button(this,s,r);}
    private void buildRail(){
        rail.removeAllViews();floorCards.clear();LinearLayout brand=new LinearLayout(this);brand.setGravity(Gravity.CENTER_VERTICAL);if(!collapsed){TextView logo=text("NextFloor",20,TEXT);logo.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));brand.addView(logo,new LinearLayout.LayoutParams(0,-2,1));}View collapse=Ui.iconButton(this,collapsed?"expand":"collapse",collapsed?"Etagen einblenden":"Etagen einklappen",()->{collapsed=!collapsed;getPreferences(0).edit().putBoolean("rail_collapsed",collapsed).apply();rail.getLayoutParams().width=collapsed?72:236;rail.requestLayout();buildRail();});brand.addView(collapse,new LinearLayout.LayoutParams(40,40));rail.addView(brand,new LinearLayout.LayoutParams(-1,56));
        allFloors=button(collapsed?"⌂":"⌂   Alle Etagen",()->setFloor(-1));allFloors.setTextSize(collapsed?25:16);allFloors.setContentDescription("Alle Etagen");LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,54);ap.setMargins(0,12,0,12);rail.addView(allFloors,ap);
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);rail.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));railItems=new LinearLayout(this);railItems.setOrientation(1);scroll.addView(railItems);
        List<Integer> order=new ArrayList<>();for(int i=0;i<plan.floors.size();i++)order.add(i);order.sort((a,b)->Float.compare(plan.floors.get(b).elevation,plan.floors.get(a).elevation));
        for(int ix:order){Ui.FloorCard card=new Ui.FloorCard(this,plan.floors.get(ix),collapsed,()->setFloor(ix));floorCards.put(ix,card);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,collapsed?60:145);lp.bottomMargin=12;railItems.addView(card,lp);}
        if(!collapsed){TextView hint=text("Dein Zuhause · live verbunden",11,MUTED);hint.setText("Etage wählen oder Gebäude antippen");hint.setPadding(2,12,2,3);rail.addView(hint,new LinearLayout.LayoutParams(-1,-2));}updateRail();
    }
    private void updateRail(){if(allFloors==null)return;allFloors.setBackground(Ui.background(floorIndex<0?0xff173848:0xff162330,18,floorIndex<0?ACCENT:0xff263747));allFloors.setTextColor(floorIndex<0?0xffbbf3fb:TEXT);for(Map.Entry<Integer,Ui.FloorCard> e:floorCards.entrySet())e.getValue().chosen(e.getKey()==floorIndex);}
    private void setFloor(int ix){if(view==null)return;floorIndex=ix;selected=null;focusedEntity=null;top=false;view.setPlan(plan,ix);modeButton.setText("3D  /  2D");heading.setText(ix<0?"Dein Zuhause":plan.floors.get(ix).name);subtitle.setText(ix<0?plan.floors.size()+" Etagen · Gebäudeübersicht":"Leuchte: schalten · Raffstore / Tor: steuern");updateRail();visibleStates.clear();updateVisible();renderSide();}
    private void select(Plan.Room room){focusedEntity=null;selected=room;view.setSelected(room);renderSide();}
    private void openCover(String id){if(floorIndex<0)return;Plan.Floor f=plan.floors.get(floorIndex);for(CoverModel c:CoverModel.list(f))if(c.entity.equals(id)){selected=c.room;focusedEntity=id;focusRequested=true;view.setSelected(selected);renderSide();return;}}
    private void gvs(){Intent intent=getPackageManager().getLaunchIntentForPackage("com.gvs.touchpanel");if(intent==null){error("GVS app not found");return;}startActivity(intent);}
    private Set<String> entities(Plan.Room r){
        LinkedHashSet<String> ids=new LinkedHashSet<>();JSONArray panel=Plan.array(r.json,"panel");for(int i=0;i<panel.length();i++)add(ids,panel.optString(i));add(ids,r.json.optString("climate"));
        Plan.Floor f=floorFor(r);for(int i=0;i<f.furniture.length();i++){JSONObject o=f.furniture.optJSONObject(i);if(o==null)continue;if(r.contains((float)o.optDouble("x"),(float)o.optDouble("z"))){for(String k:new String[]{"entity","state_entity","state_entity2","room_sensor","power","fan_entity"})add(ids,o.optString(k));}}
        for(int i=0;i<f.openings.length();i++){JSONObject o=f.openings.optJSONObject(i);if(o!=null&&r.id.equals(o.optString("room_id")))for(String k:new String[]{"cover","contact","contact2","sensor","sensor2","tilt"})add(ids,o.optString(k));}
        for(Map.Entry<String,String> e:client.areas.entrySet())if(!r.area.isEmpty()&&r.area.equals(e.getValue()) && primary(e.getKey()))ids.add(e.getKey());
        JSONArray hidden=Plan.array(r.json,"hidden");for(int i=0;i<hidden.length();i++)ids.remove(hidden.optString(i));return ids;
    }
    private static void add(Set<String> ids,String s){if(Plan.entity(s))ids.add(s);}
    private Plan.Floor floorFor(Plan.Room room){for(Plan.Floor f:plan.floors)if(f.rooms.contains(room))return f;return plan.floors.get(0);}
    private static boolean primary(String id){return id.startsWith("light.")||id.startsWith("climate.")||id.startsWith("cover.")||id.startsWith("sensor.")||id.startsWith("binary_sensor.")||id.startsWith("switch.")||id.startsWith("fan.")||id.startsWith("media_player.");}
    private void updateVisible(){
        Map<String,JSONObject> next=new HashMap<>();for(Plan.Floor f:floorIndex<0?plan.floors:Collections.singletonList(plan.floors.get(floorIndex)))for(Plan.Room r:f.rooms)for(String id:entities(r)){JSONObject s=client.states.get(id);if(s!=null)next.put(id,s);}
        Iterator<Map.Entry<String,String>> pending=pendingLights.entrySet().iterator();while(pending.hasNext()){Map.Entry<String,String> e=pending.next();JSONObject s=client.states.get(e.getKey());if(s!=null&&e.getValue().equals(s.optString("state"))){pendingLightRequests.remove(e.getKey());pending.remove();}}view.setPending(pendingLights.keySet());
        boolean metadataChanged=metadataVersion!=client.metadataVersion;metadataVersion=client.metadataVersion;
        if(!next.equals(visibleStates)){visibleStates=next;view.setStates(next);if(selected!=null)renderSide();}
        else if(metadataChanged)renderSide();
    }
    private void renderSide(){
        if(sideContent==null||controlTracking)return;
        if(selected==null){inspector.setVisibility(View.GONE);return;}boolean opening=inspector.getVisibility()!=View.VISIBLE;inspector.setVisibility(View.VISIBLE);if(opening){inspector.setTranslationX(30);inspector.setAlpha(0);inspector.animate().translationX(0).alpha(1).setDuration(160).start();}
        int scrollY=inspector.getScrollY();sideContent.removeAllViews();
        LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(Gravity.CENTER_VERTICAL);TextView title=text(selected.name,23,TEXT);titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));titleRow.addView(Ui.iconButton(this,"close","Raum schließen",()->select(null)),new LinearLayout.LayoutParams(40,40));sideContent.addView(titleRow);
        TextView sub=text(live?"Geräte und Raumklima":"Vorschau · Status nicht live",13,MUTED);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(0,6,0,20);sideContent.addView(sub,sp);
        List<String> ids=new ArrayList<>(entities(selected));if(focusedEntity!=null&&!ids.contains(focusedEntity))ids.add(focusedEntity);ids.sort((a,b)->{int pa=priority(a),pb=priority(b);return pa==pb?a.compareTo(b):Integer.compare(pa,pb);});
        if(ids.isEmpty())sideContent.addView(text("Keine zugeordneten Geräte.",14,MUTED));
        for(String id:ids){
            JSONObject s=client.states.get(id);JSONObject attrs=s==null?new JSONObject():s.optJSONObject("attributes");if(attrs==null)attrs=new JSONObject();String state=s==null?"—":s.optString("state");
            boolean available=live&&s!=null&&!state.equals("unavailable")&&!state.equals("unknown");
            LinearLayout card=new LinearLayout(this);card.setTag(id);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(14,15,14,12);card.setBackground(Ui.background(Ui.CARD,16,id.equals(focusedEntity)?ACCENT:0xff243442));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.bottomMargin=12;sideContent.addView(card,cp);
            card.addView(text(attrs.optString("friendly_name",id.substring(id.indexOf('.')+1).replace('_',' ')),15,TEXT));
            String detail=live?(state.equals("on")?"Eingeschaltet":state.equals("off")?"Ausgeschaltet":state.equals("closed")?"Geschlossen":state.equals("open")?"Geöffnet":state.equals("unavailable")?"Nicht verfügbar":state):"Anmeldung erforderlich";
            if(id.startsWith("climate.")&&!attrs.isNull("current_temperature"))detail=attrs.optString("current_temperature")+" °C  ·  Soll "+attrs.optString("temperature","—")+" °C";
            else if(id.startsWith("cover.")&&!attrs.isNull("current_position"))detail=detail+" · "+attrs.optInt("current_position")+" %";
            else if(id.startsWith("sensor."))detail+=attrs.optString("unit_of_measurement","");
            TextView st=text(detail,13,available?ACCENT:MUTED);st.setPadding(0,5,0,5);card.addView(st);
            final JSONObject at=attrs;
            if(id.startsWith("light.")||id.startsWith("switch.")||id.startsWith("fan.")){
                String domain=id.split("\\.")[0];boolean isOn=state.equals("on");String svc=isOn?"turn_off":"turn_on";TextView b=button(pendingLights.containsKey(id)?"Wird aktualisiert…":isOn?"Ausschalten":"Einschalten",()->{if(domain.equals("light"))toggleLight(id);else command(id,svc,new JSONObject());});b.setEnabled(available&&!pendingLights.containsKey(id)&&client.supports(domain,svc));card.addView(b,new LinearLayout.LayoutParams(-1,43));
                if(id.startsWith("light.")&&dims(attrs))slider(card,attrs.optInt("brightness",0)*100/255,available,value->{try{command(id,"turn_on",new JSONObject().put("brightness_pct",value));}catch(Exception ignored){}});
            }else if(id.startsWith("cover.")){
                int features=attrs.optInt("supported_features",0);LinearLayout row=new LinearLayout(this);card.addView(row);String[] sv={"open_cover","stop_cover","close_cover"},names={"Auf","Stop","Zu"};int[] bits={1,8,2};
                for(int j=0;j<3;j++){final String svc=sv[j];TextView b=button(names[j],()->command(id,svc,new JSONObject()));b.setEnabled(available&&(features&bits[j])!=0&&client.supports("cover",svc));LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,43,1);bp.setMargins(j==0?0:4,0,0,0);row.addView(b,bp);}
                if((features&4)!=0&&client.supports("cover","set_cover_position")){TextView label=text("Position · "+(attrs.isNull("current_position")?"—":attrs.optInt("current_position")+" %"),12,MUTED);label.setPadding(0,12,0,0);card.addView(label);slider(card,attrs.optInt("current_position",0),available,value->{try{command(id,"set_cover_position",new JSONObject().put("position",value));}catch(Exception ignored){}});}
                if((features&128)!=0&&client.supports("cover","set_cover_tilt_position")){TextView label=text("Lamellen · "+(attrs.isNull("current_tilt_position")?"Position wählen":attrs.optInt("current_tilt_position")+" %"),12,MUTED);label.setPadding(0,10,0,0);card.addView(label);slider(card,attrs.optInt("current_tilt_position",50),available,value->{try{command(id,"set_cover_tilt_position",new JSONObject().put("tilt_position",value));}catch(Exception ignored){}});}
            }else if(id.startsWith("climate.")&&(attrs.optInt("supported_features")&1)!=0 && !attrs.isNull("temperature")){
                LinearLayout row=new LinearLayout(this);card.addView(row);for(int sign:new int[]{-1,1}){TextView b=button(sign<0?"− 0,5°":"+ 0,5°",()->{try{double target=at.optDouble("temperature")+sign*at.optDouble("target_temp_step",.5);target=Math.max(at.optDouble("min_temp",7),Math.min(at.optDouble("max_temp",35),target));command(id,"set_temperature",new JSONObject().put("temperature",target));}catch(Exception ignored){}});b.setEnabled(available&&client.supports("climate","set_temperature"));row.addView(b,new LinearLayout.LayoutParams(0,43,1));}
            }
        }
        if(focusRequested&&focusedEntity!=null){String target=focusedEntity;focusRequested=false;inspector.postDelayed(()->{View card=sideContent.findViewWithTag(target);if(card!=null)inspector.smoothScrollTo(0,Math.max(0,card.getTop()-12));},160);}else inspector.post(()->inspector.scrollTo(0,opening?0:scrollY));
    }
    private static int priority(String id){return id.startsWith("light.")?0:id.startsWith("climate.")?1:id.startsWith("cover.")?2:id.startsWith("switch.")?3:4;}
    private static boolean dims(JSONObject attrs){JSONArray a=attrs.optJSONArray("supported_color_modes");if(a==null)return false;for(int i=0;i<a.length();i++)if(!a.optString(i).equals("onoff")&&!a.optString(i).equals("unknown"))return true;return false;}
    interface ValueAction{void set(int value);}
    private void slider(LinearLayout parent,int value,boolean enabled,ValueAction action){SeekBar seek=new SeekBar(this);seek.setMax(100);seek.setProgress(value);seek.setEnabled(enabled);seek.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));seek.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff344a5d));parent.addView(seek,new LinearLayout.LayoutParams(-1,42));seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){controlTracking=true;}public void onProgressChanged(SeekBar s,int p,boolean user){}public void onStopTrackingTouch(SeekBar s){controlTracking=false;action.set(s.getProgress());}});}
    @Override public void status(String text,boolean connected){live=connected;connectionText=connected?"Mit Home Assistant verbunden":text.contains("Connecting")?"Verbindung wird hergestellt…":text.contains("preview")?"Anmelden für Live-Daten":text.contains("sign in")?"Erneut anmelden":"Offline · gespeicherter Grundriss";status.setText(interactionTest?"Interaktionstest · keine Befehle":connected?"●  Live":"○  "+connectionText);status.setTextColor(connected?0xff6ed8bd:MUTED);renderSide();}
    @Override public void building(JSONObject building){try{Plan next=new Plan(building);String id=floorIndex<0?null:plan.floors.get(floorIndex).id;plan=next;int ix=-1;if(id!=null)for(int i=0;i<plan.floors.size();i++)if(plan.floors.get(i).id.equals(id))ix=i;try(FileOutputStream out=openFileOutput("building.json",MODE_PRIVATE)){out.write(building.toString().getBytes("UTF-8"));}buildRail();setFloor(ix);}catch(Exception e){error("NextFloor plan is not compatible with this prototype");}}
    @Override public void changed(){if(pendingUpdate)return;pendingUpdate=true;handler.postDelayed(()->{pendingUpdate=false;if(resumed)updateVisible();},300);}
    @Override public void error(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private void toggleLight(String id){
        if(pendingLights.containsKey(id))return;
        long now=SystemClock.uptimeMillis();Long last=lastLightTaps.get(id);if(last!=null&&now-last<400)return;
        JSONObject s=client.states.get(id);String service=Plan.lightService(s);
        if(!live||!client.ready()||service==null||!client.supports("light",service)){error("Diese Leuchte ist gerade nicht erreichbar.");return;}
        lastLightTaps.put(id,now);
        if(interactionTest){android.util.Log.i("NextFloorInteraction","light_hit "+id+" "+service);error("Test: Leuchte erkannt");return;}
        String expected=service.equals("turn_on")?"on":"off";long request=++lightRequestSequence;pendingLights.put(id,expected);pendingLightRequests.put(id,request);view.setPending(pendingLights.keySet());renderSide();
        client.action(id,service,new JSONObject(),success->{if(!success&&Objects.equals(pendingLightRequests.get(id),request)){pendingLights.remove(id);pendingLightRequests.remove(id);view.setPending(pendingLights.keySet());renderSide();}});
        handler.postDelayed(()->{if(Objects.equals(pendingLightRequests.get(id),request)){pendingLights.remove(id);pendingLightRequests.remove(id);view.setPending(pendingLights.keySet());renderSide();error("Noch keine Zustandsbestätigung für diese Leuchte erhalten.");}},7000);
    }
    private void command(String id,String service,JSONObject data){if(interactionTest){android.util.Log.i("NextFloorInteraction","control_hit "+id+" "+service);error("Test: Steuerung erkannt");return;}client.action(id,service,data);}
    private void settings(){
        Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);d.setOnDismissListener(w->view.modal(false));LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(28,24,28,26);content.setBackground(Ui.background(Ui.PANEL,24,0xff293d4c));
        LinearLayout title=new LinearLayout(this);title.setGravity(Gravity.CENTER_VERTICAL);TextView name=text("Einstellungen",25,TEXT);title.addView(name,new LinearLayout.LayoutParams(0,-2,1));title.addView(Ui.iconButton(this,"close","Einstellungen schließen",d::dismiss),new LinearLayout.LayoutParams(42,42));content.addView(title);
        TextView connection=text(connectionText,14,live?0xff6ed8bd:MUTED);connection.setPadding(0,14,0,8);content.addView(connection);
        TextView endpoint=text(server,12,MUTED);endpoint.setPadding(0,0,0,20);content.addView(endpoint);
        settingRow(content,"Etagen auseinanderziehen",exploded,()->{exploded=!exploded;getPreferences(0).edit().putBoolean("exploded",exploded).apply();view.options(roomLabels,diagnostics,exploded);d.dismiss();settings();});
        settingRow(content,"Dach anzeigen",showRoof,()->{showRoof=!showRoof;getPreferences(0).edit().putBoolean("show_roof",showRoof).apply();view.effects(showRoof,animations);d.dismiss();settings();});
        settingRow(content,"Animationen",animations,()->{animations=!animations;getPreferences(0).edit().putBoolean("animations",animations).apply();view.effects(showRoof,animations);d.dismiss();settings();});
        settingRow(content,"Raumnamen anzeigen",roomLabels,()->{roomLabels=!roomLabels;getPreferences(0).edit().putBoolean("room_labels",roomLabels).apply();view.options(roomLabels,diagnostics,exploded);d.dismiss();settings();});
        settingRow(content,"Diagnosewerte anzeigen",diagnostics,()->{diagnostics=!diagnostics;getPreferences(0).edit().putBoolean("diagnostics",diagnostics).apply();view.options(roomLabels,diagnostics,exploded);d.dismiss();settings();});
        TextView info=text("Der Grundriss wird mit NextFloor synchronisiert.\nLeuchte antippen: schalten · Raum antippen: Geräte",13,MUTED);info.setLineSpacing(5,1);info.setPadding(0,18,0,18);content.addView(info);
        TextView connect=button(live?"Home Assistant · Verbindung ändern":"Bei Home Assistant anmelden",()->{d.dismiss();signIn();});content.addView(connect,new LinearLayout.LayoutParams(-1,48));
        TextView back=button("Zur GVS-Oberfläche wechseln  ↗",()->{d.dismiss();gvs();});LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,48);bp.topMargin=10;content.addView(back,bp);
        d.setContentView(content);view.modal(true);d.show();d.getWindow().setLayout(530,-2);d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);d.getWindow().setDimAmount(.62f);
    }
    private void settingRow(LinearLayout parent,String label,boolean enabled,Runnable action){LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,8,0,8);TextView name=text(label,15,TEXT);row.addView(name,new LinearLayout.LayoutParams(0,-2,1));TextView toggle=button(enabled?"Ein":"Aus",action);toggle.setTextColor(enabled?ACCENT:MUTED);row.addView(toggle,new LinearLayout.LayoutParams(68,40));parent.addView(row,new LinearLayout.LayoutParams(-1,57));}
    private void signIn(){
        view.modal(true);
        EditText address=new EditText(this);address.setSingleLine(true);address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);address.setText(server);address.setHint("https://ha.example.invalid");address.setPadding(24,20,24,20);
        new AlertDialog.Builder(this).setTitle("Home Assistant verbinden").setMessage("Anmeldung direkt bei deinem Home Assistant. Der Grundriss bleibt in NextFloor editierbar.").setView(address).setNegativeButton("Abbrechen",null).setPositiveButton("Anmelden",(d,w)->{
            String url=address.getText().toString().trim().replaceAll("/+$","");Uri u=Uri.parse(url);if((!"https".equals(u.getScheme())&&!"http".equals(u.getScheme()))||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null){error("Bitte eine gültige Home-Assistant-Adresse eingeben");return;}
            server=url;getPreferences(0).edit().putString("server",server).apply();handler.post(this::authorize);
        }).setOnDismissListener(d->view.modal(false)).show();
    }
    @SuppressWarnings("deprecation") private void authorize(){
        try{
            view.modal(true);
            byte[] random=new byte[32];new SecureRandom().nextBytes(random);String verifier=Base64.encodeToString(random,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);String challenge=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")),Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);String state=UUID.randomUUID().toString();
            WebView web=new WebView(this);web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
            loginDialog=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.addView(button("‹ Zurück zur nativen Ansicht",()->loginDialog.dismiss()),new LinearLayout.LayoutParams(-1,48));root.addView(web,new LinearLayout.LayoutParams(-1,0,1));loginDialog.setContentView(root);loginDialog.getWindow().setLayout(-1,-1);loginDialog.setOnDismissListener(d->{web.stopLoading();web.destroy();loginDialog=null;view.modal(false);});
            web.setWebViewClient(new WebViewClient(){
                private boolean navigate(String url){Uri u=Uri.parse(url);if(url.startsWith(HaClient.REDIRECT+"?")){
                    if(state.equals(u.getQueryParameter("state"))&&u.getQueryParameter("code")!=null){String code=u.getQueryParameter("code");loginDialog.dismiss();client.exchange(server,code,verifier);}else error("Sign-in callback rejected");return true;
                }Uri base=Uri.parse(server);return !Objects.equals(u.getScheme(),base.getScheme())||!Objects.equals(u.getHost(),base.getHost())||u.getPort()!=base.getPort();}
                @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return navigate(url);}
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return navigate(req.getUrl().toString());}
            });
            String url=server+"/auth/authorize?response_type=code&client_id="+Uri.encode(HaClient.CLIENT_ID)+"&redirect_uri="+Uri.encode(HaClient.REDIRECT)+"&state="+Uri.encode(state)+"&code_challenge="+Uri.encode(challenge)+"&code_challenge_method=S256";
            loginDialog.show();loginDialog.getWindow().setLayout(-1,-1);web.loadUrl(url);
        }catch(Exception e){error("Could not open sign-in");}
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(view!=null){view.resume();client.start(server);}}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);if(view!=null&&intent.getBooleanExtra("stats",false))view.logStats();}
    @Override protected void onPause(){resumed=false;if(view!=null)view.pause();if(client!=null)client.stop();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);if(client!=null)client.shutdown();super.onDestroy();}
    @Override public void onBackPressed(){if(selected!=null)select(null);else if(floorIndex>=0)setFloor(-1);else gvs();}
    private void fatal(String s){TextView t=text(s,20,TEXT);t.setPadding(30,30,30,30);setContentView(t);}
    private static String read(InputStream input) throws IOException {try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");}}
}
