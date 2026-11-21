package org.example.nextfloor;

import android.os.*;
import org.json.*;
import okhttp3.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Home Assistant authentication and NextFloor read subscriptions, independent of MCP credentials. */
final class HaClient {
    interface Listener {
        void status(String text,boolean connected);
        void building(JSONObject building);
        void changed();
        void error(String message);
    }
    interface Reply { void accept(JSONObject message) throws Exception; }
    interface ActionResult { void complete(boolean success); }
    static final String CLIENT_ID="http://localhost:55882/";
    static final String REDIRECT=CLIENT_ID+"callback";
    final Map<String,JSONObject> states=new ConcurrentHashMap<>();
    final Map<String,String> areas=new ConcurrentHashMap<>();
    final Map<String,Set<String>> services=new ConcurrentHashMap<>();
    volatile int metadataVersion;
    private final Map<String,String> deviceAreas=new HashMap<>();
    private JSONArray entityRegistry=new JSONArray();
    private final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).pingInterval(25,TimeUnit.SECONDS).build();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Map<Integer,Reply> replies=new ConcurrentHashMap<>();
    private final TokenStore tokens;
    private final Listener listener;
    private WebSocket socket;
    private String server;
    private int sequence,generation,retry;
    private int buildingSubscription=-1,stateSubscription=-1;
    private boolean active,ready;
    HaClient(TokenStore t,Listener l){tokens=t;listener=l;}
    void post(Runnable r){ui.post(r);}
    synchronized boolean ready(){return ready;}
    synchronized void start(String url){stop();server=url;active=true;retry=0;int gen=++generation;refresh(gen);}
    synchronized void stop(){active=false;ready=false;generation++;replies.clear();if(socket!=null)socket.close(1000,"paused");socket=null;}
    synchronized void shutdown(){stop();worker.shutdown();http.dispatcher().executorService().shutdown();}
    private synchronized boolean valid(int gen){return active && gen==generation;}
    private void refresh(int gen){
        post(()->listener.status("Connecting…",false));
        worker.execute(()->{try{String refresh=tokens.load();if(refresh==null){post(()->listener.status("Plan preview · sign in for live data",false));return;}
            JSONObject response=token(new FormBody.Builder().add("grant_type","refresh_token").add("refresh_token",refresh).add("client_id",CLIENT_ID).build());
            if(valid(gen))open(response.getString("access_token"),gen);
        }catch(Exception e){if(valid(gen)){post(()->listener.status("Offline · cached plan",false));schedule(gen);}}});
    }
    void exchange(String url,String code,String verifier){
        synchronized(this){server=url;}
        worker.execute(()->{try{JSONObject response=token(new FormBody.Builder().add("grant_type","authorization_code").add("code",code).add("client_id",CLIENT_ID).add("code_verifier",verifier).build());tokens.save(response.getString("refresh_token"));post(()->start(url));}
            catch(Exception e){post(()->listener.error("Sign-in failed. Please try again."));}});
    }
    private JSONObject token(RequestBody body) throws Exception {
        try(Response r=http.newCall(new Request.Builder().url(server+"/auth/token").post(body).build()).execute()){
            if(!r.isSuccessful()){if(r.code()==400||r.code()==401)tokens.clear();throw new IOException("Authentication response "+r.code());}
            return new JSONObject(r.body().string());
        }
    }
    private void open(String access,int gen){
        socket=http.newWebSocket(new Request.Builder().url(server.replaceFirst("^http","ws")+"/api/websocket").build(),new WebSocketListener(){
            @Override public void onMessage(WebSocket ws,String text){if(!valid(gen))return;try{
                JSONObject m=new JSONObject(text);String type=m.optString("type");
                if(type.equals("auth_required")){ws.send(new JSONObject().put("type","auth").put("access_token",access).toString());return;}
                if(type.equals("auth_ok")){synchronized(HaClient.this){ready=true;retry=0;}post(()->listener.status("Live · Home Assistant",true));initial();return;}
                if(type.equals("auth_invalid")){ws.close(1000,"reauth");post(()->listener.status("Please sign in again",false));return;}
                if(type.equals("result")){Reply callback=replies.remove(m.optInt("id"));if(callback!=null)callback.accept(m);return;}
                if(type.equals("event")){
                    if(m.optInt("id")==buildingSubscription){fetchBuilding();return;}
                    if(m.optInt("id")==stateSubscription){JSONObject d=m.getJSONObject("event").getJSONObject("data");String id=d.optString("entity_id");JSONObject state=d.optJSONObject("new_state");if(state==null)states.remove(id);else states.put(id,state);post(listener::changed);}
                }
            }catch(Exception e){post(()->listener.error("Unexpected Home Assistant response"));}}
            @Override public void onFailure(WebSocket ws,Throwable t,Response r){disconnected(gen);}
            @Override public void onClosed(WebSocket ws,int code,String reason){disconnected(gen);}
        });
    }
    private void disconnected(int gen){if(!valid(gen))return;synchronized(this){ready=false;}post(()->listener.status("Offline · reconnecting…",false));schedule(gen);}
    private void schedule(int gen){int delay=Math.min(30000,3000*(++retry));ui.postDelayed(()->{if(valid(gen)){int next; synchronized(this){next=++generation;replies.clear();}refresh(next);}},delay);}
    private synchronized int send(JSONObject m,Reply callback) throws JSONException {
        int id=++sequence;m.put("id",id);if(callback!=null)replies.put(id,callback);if(socket==null||!socket.send(m.toString())){replies.remove(id);throw new IllegalStateException("Not connected");}return id;
    }
    private int call(String type,Reply callback) throws JSONException{return send(new JSONObject().put("type",type),callback);}
    private void initial() throws Exception {
        fetchBuilding();
        buildingSubscription=call("nextfloor/building/subscribe",null);
        stateSubscription=send(new JSONObject().put("type","subscribe_events").put("event_type","state_changed"),null);
        call("get_states",m->{if(!m.optBoolean("success"))return;JSONArray a=m.getJSONArray("result");states.clear();for(int i=0;i<a.length();i++){JSONObject s=a.getJSONObject(i);states.put(s.getString("entity_id"),s);}post(listener::changed);});
        call("config/device_registry/list",m->{if(!m.optBoolean("success"))return;JSONArray a=m.getJSONArray("result");synchronized(deviceAreas){deviceAreas.clear();for(int i=0;i<a.length();i++){JSONObject d=a.getJSONObject(i);if(!d.isNull("area_id"))deviceAreas.put(d.getString("id"),d.getString("area_id"));}mapAreas();}post(listener::changed);});
        call("config/entity_registry/list",m->{if(!m.optBoolean("success"))return;synchronized(deviceAreas){entityRegistry=m.getJSONArray("result");mapAreas();}post(listener::changed);});
        call("get_services",m->{if(!m.optBoolean("success"))return;JSONObject ds=m.getJSONObject("result");services.clear();Iterator<String> it=ds.keys();while(it.hasNext()){String domain=it.next();Set<String> names=new HashSet<>();ds.getJSONObject(domain).keys().forEachRemaining(names::add);services.put(domain,names);}metadataVersion++;post(listener::changed);});
    }
    private void mapAreas() throws JSONException {areas.clear();for(int i=0;i<entityRegistry.length();i++){JSONObject e=entityRegistry.getJSONObject(i);String a=e.isNull("area_id")?deviceAreas.get(e.optString("device_id")):e.optString("area_id");if(a!=null)areas.put(e.getString("entity_id"),a);}metadataVersion++;}
    private void fetchBuilding() throws JSONException {call("nextfloor/building/get",m->{if(m.optBoolean("success")){JSONObject b=m.getJSONObject("result").getJSONObject("building");post(()->listener.building(b));}else post(()->listener.error("NextFloor plan could not be read"));});}
    boolean supports(String domain,String service){Set<String> s=services.get(domain);return ready() && s!=null && s.contains(service);}
    void action(String entity,String service,JSONObject data){action(entity,service,data,null);}
    void action(String entity,String service,JSONObject data,ActionResult callback){if(!Plan.entity(entity))return;String domain=entity.split("\\.")[0];if(!supports(domain,service)){post(()->{listener.error("Control unavailable while offline or unsupported");if(callback!=null)callback.complete(false);});return;}
        try{send(new JSONObject().put("type","call_service").put("domain",domain).put("service",service).put("target",new JSONObject().put("entity_id",entity)).put("service_data",data),m->{boolean success=m.optBoolean("success");post(()->{if(!success)listener.error("Home Assistant rejected the action");if(callback!=null)callback.complete(success);});});}
        catch(Exception e){post(()->{listener.error("Could not send action");if(callback!=null)callback.complete(false);});}
    }
}
