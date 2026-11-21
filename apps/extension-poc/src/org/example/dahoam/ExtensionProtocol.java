package org.example.dahoam;
import java.util.*;

/** Extension-only namespace. No KNX object control or firmware commands. */
final class ExtensionProtocol {
 static final String INIT="uid=0.1,ofun=0,c02=0",HEARTBEAT="uid=0.1,ofun=0,c01=0";
 static void color(int rgb){if(rgb<0||rgb>0xffffff||((rgb>>16)&255)>51||((rgb>>8)&255)>51||(rgb&255)>51)throw new IllegalArgumentException("PoC brightness limit is 20 percent");}
 static String indicator(int index,int rgb){color(rgb);if(index<1||index>4)throw new IllegalArgumentException("Button index");return "uid=2."+index+",ofun=2,c03="+rgb+",c04=0";}
 static String ambient(int half,int rgb){color(rgb);if(half!=1&&half!=2)throw new IllegalArgumentException("Ambient half");StringBuilder b=new StringBuilder("uid=3."+half+",ofun=3,c03=");for(int i=0;i<15;i++){if(i>0)b.append(',');b.append(rgb);}return b.toString();}
 static final class Model {
  final boolean[] down=new boolean[4],longHeld=new boolean[4];final long[] since=new long[4];final int[] shortCount=new int[4],longCount=new int[4];long clockwise,counterclockwise;int lastButton;String last="Noch keine Eingabe";final ArrayDeque<String> events=new ArrayDeque<>();
  void log(String s){last=s;events.addFirst(s);while(events.size()>16)events.removeLast();}
  void advance(long now){for(int i=0;i<4;i++)if(down[i]&&!longHeld[i]&&now-since[i]>=500)promote(i);}
  void promote(int index){if(!longHeld[index]){longHeld[index]=true;longCount[index]++;log("Taste "+(index+1)+" · lang gedrückt");}}
  boolean accept(Protocol.Frame frame,long now){if(!frame.command.equals("octrl"))return false;String fun=frame.values.get("ofun");if("1".equals(fun)){String uid=frame.values.get("uid");if(uid==null||!uid.matches("1\\.[1-4]"))return false;int index=uid.charAt(2)-'1';String raw=frame.values.get("a01");lastButton=index+1;advance(now);if("1".equals(raw)){if(!down[index]){down[index]=true;longHeld[index]=false;since[index]=now;log("Taste "+(index+1)+" · gedrückt");}}else if("3".equals(raw)){/* App timer owns long-press classification, as in GVS. */}else if("2".equals(raw)||"4".equals(raw)){if(down[index]){if(!longHeld[index])shortCount[index]++;log("Taste "+(index+1)+(longHeld[index]?" · lang losgelassen":" · kurz losgelassen"));down[index]=false;longHeld[index]=false;}}else return false;return true;}if("4".equals(fun)){boolean accepted=false;for(String key:new String[]{"a01","a02"}){String raw=frame.values.get(key);if(raw==null)continue;try{int n=Integer.parseInt(raw);if(n<1||n>10000)continue;if(key.equals("a01")){clockwise+=n;log("Drehrad · im Uhrzeigersinn +"+n);}else{counterclockwise+=n;log("Drehrad · gegen Uhrzeigersinn +"+n);}accepted=true;}catch(NumberFormatException ignored){}}return accepted;}return false;}
 }
}
