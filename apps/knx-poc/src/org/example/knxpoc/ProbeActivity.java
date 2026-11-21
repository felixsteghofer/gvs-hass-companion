package org.example.knxpoc;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Bounded laboratory probe. It never sends HA requests or reprograms ETS. */
public final class ProbeActivity extends Activity {
    private TextView status;private Session session;
    @Override public void onCreate(Bundle b){super.onCreate(b);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(32,24,32,24);root.setBackgroundColor(0xff14202d);status=new TextView(this);status.setTextColor(Color.WHITE);status.setTextSize(18);root.addView(status);Button back=new Button(this);back.setText("Return to GVS");back.setOnClickListener(v->{if(session!=null)session.finish();Intent i=getPackageManager().getLaunchIntentForPackage("com.gvs.touchpanel");if(i!=null)startActivity(i);});root.addView(back);setContentView(root);
        String mode=getIntent().getStringExtra("mode");if(mode==null)mode="inspect";session=new Session(mode);new Thread(session,"knx-probe").start();}
    @Override protected void onDestroy(){if(session!=null)session.finish();super.onDestroy();}
    private void show(String text){runOnUiThread(()->status.setText(text));}
    private final class Session implements Runnable {
        final String mode;final Protocol protocol=new Protocol();final SerialTransport serial=new SerialTransport();final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
        final JSONObject report=new JSONObject(),objects=new JSONObject();volatile boolean running=true;boolean fullRequested;int received,bad,sent,acknowledgements,rxBytes,rxChunks;String lastAck="";PrintWriter capture;
        Session(String m){mode=m;}
        synchronized void put(String k,Object v){try{report.put(k,v);}catch(JSONException ignored){}}
        synchronized void save(){try(FileOutputStream f=openFileOutput("report.json",MODE_PRIVATE)){put("rx_frames",received);put("rx_bytes",rxBytes);put("rx_chunks",rxChunks);put("bad_frames",bad);put("tx_frames",sent);put("ack_frames",acknowledgements);put("last_ack",lastAck);put("objects",objects);f.write(report.toString(2).getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}}
        void event(String name){put("status",name);save();show("S7 KNX Probe · "+mode+"\n"+name+"\nRX "+received+" · TX "+sent+" · CRC errors "+bad+"\nConfigured objects "+objects.length()+"\n\nRaw captures stay in this app's private storage.");}
        synchronized void send(int id,String command,String params) throws Exception {if(!running)return;String f=Protocol.frame(id,command,params);serial.write(f);sent++;if(capture!=null){capture.println("TX "+f);capture.flush();}}
        void control(String params) throws Exception {send(protocol.next(),"octrl",params);}
        void heartbeat(){try{Calendar c=Calendar.getInstance();int day=(c.get(Calendar.DAY_OF_WEEK)+5)%7+1;String t=new SimpleDateFormat("yyyyMMdd",Locale.ROOT).format(c.getTime())+"0"+day+new SimpleDateFormat("HHmmss",Locale.ROOT).format(c.getTime());control("uid=0.1,ofun=0,c01="+t);}catch(Exception e){put("heartbeat_error",e.toString());save();}}
        synchronized void receive(String raw){if(!running)return;try{
            capture.println("RX "+raw);capture.flush();Protocol.Frame f=Protocol.parse(raw);received++;
            if(mode.equals("listen")){event("Listening without transmitting");return;}
            if(Arrays.asList("init","gset","oset","pset","octrl").contains(f.command))send(f.id,"ack","result=0");
            if(f.command.equals("ack")){acknowledgements++;lastAck=f.params;}
            if(f.command.equals("init")){
                String config=f.values.get("config");
                if("0".equals(config)&&!fullRequested){fullRequested=true;control("uid=0.1,ofun=0,c02=1");}
                if("1".equals(config)||"2".equals(config)){put("configuration_complete",true);saveObjects();}
            }
            if(f.command.equals("oset")){String uid=f.values.get("uid");if(uid!=null){JSONObject o=objects.optJSONObject(uid);if(o==null){o=new JSONObject();objects.put(uid,o);}for(Map.Entry<String,String> p:f.values.entrySet())o.put(p.getKey(),p.getValue());String title=o.optString("otitle");if(!title.isEmpty()){try{o.put("title",new String(android.util.Base64.decode(title,android.util.Base64.DEFAULT),StandardCharsets.UTF_8));}catch(Exception ignored){}}saveObjects();}}
            event("Receiving module data");
        }catch(IllegalArgumentException e){bad++;event("Rejected malformed frame");}catch(Exception e){put("receive_error",e.toString());save();}}
        synchronized void saveObjects(){if(objects.length()==0)return;try(FileOutputStream f=openFileOutput("objects.json",MODE_PRIVATE)){f.write(objects.toString(2).getBytes(StandardCharsets.UTF_8));}catch(Exception e){put("object_save_error",e.toString());}}
        void loadObjects() throws Exception {try(FileInputStream f=openFileInput("objects.json")){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=f.read(b))>0)out.write(b,0,n);JSONObject data=new JSONObject(out.toString("UTF-8"));Iterator<String> keys=data.keys();while(keys.hasNext()){String k=keys.next();objects.put(k,data.get(k));}}}
        public void run(){try{
            put("mode",mode);put("uid",android.os.Process.myUid());put("transport","android.hardware.SerialPort");put("interaction_test",getIntent().getBooleanExtra("interaction_test",true));
            if(!Arrays.asList("inspect","open","listen","discover","control").contains(mode))throw new IllegalArgumentException("Unsupported mode");
            put("serial_readable",new File("/dev/ttyS0").canRead());put("serial_writable",new File("/dev/ttyS0").canWrite());
            Class.forName("android.hardware.SerialPort");
            if(mode.equals("inspect")){event("Framework class and permission checks completed; UART not opened");return;}
            if(mode.equals("control")){loadObjects();String uid=getIntent().getStringExtra("target_uid"),ofun=getIntent().getStringExtra("target_ofun"),value=getIntent().getStringExtra("value");JSONObject o=objects.optJSONObject(uid==null?"":uid);if(o==null||!o.optString("ofun").equals(ofun)||!Arrays.asList("1","2","3","4","5","6","7","8","9").contains(ofun)||!Arrays.asList("0","1").contains(value))throw new IllegalArgumentException("Target must be an enumerated light/switch object with matching function and binary value");if(!getIntent().getBooleanExtra("physical_test",false)||getIntent().getBooleanExtra("interaction_test",true))throw new IllegalArgumentException("Physical control requires physical_test=true and interaction_test=false");}
            capture=new PrintWriter(new OutputStreamWriter(openFileOutput("capture.txt",MODE_PRIVATE),StandardCharsets.UTF_8));serial.open();put("opened",true);event("UART opened with Android framework; no vendor code");
            if(mode.equals("open"))return;
            int duration=Math.max(1,Math.min(60,getIntent().getIntExtra("duration",20)));timer.schedule(this::finish,duration,TimeUnit.SECONDS);
            new Thread(()->{byte[] b=new byte[8192];Protocol.Decoder decoder=new Protocol.Decoder();while(running){try{int n=serial.read(b);if(n>0){rxBytes+=n;rxChunks++;decoder.feed(new String(b,0,n,StandardCharsets.UTF_8),this::receive);}}catch(Exception e){if(running){put("read_error",e.toString());event("Read failed");}break;}}},"knx-reader").start();
            if(mode.equals("discover")){timer.scheduleAtFixedRate(this::heartbeat,3,3,TimeUnit.SECONDS);control("uid=0.1,ofun=0,c02=0");}
            if(mode.equals("control")){control("uid="+getIntent().getStringExtra("target_uid")+",ofun="+getIntent().getStringExtra("target_ofun")+",c01="+getIntent().getStringExtra("value"));put("physical_command_sent",true);event("Single allowlisted object command sent; no retry");}
        }catch(Throwable e){put("error",e.toString());if(e.getCause()!=null)put("cause",e.getCause().toString());event("Probe failed");finish();}finally{if(mode.equals("inspect")||mode.equals("open"))finish();}}
        synchronized void finish(){if(!running)return;running=false;timer.shutdownNow();try{serial.close();}catch(Exception e){put("close_error",e.toString());}if(capture!=null)capture.close();put("finished",true);event("Session closed");}
    }
}
