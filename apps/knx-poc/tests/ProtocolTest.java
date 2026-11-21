package org.example.knxpoc;
import java.util.*;
public final class ProtocolTest {
    static void equal(Object a,Object b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
    static void reject(String s){try{Protocol.parse(s);}catch(IllegalArgumentException ok){return;}throw new AssertionError("Accepted damaged frame");}
    public static void main(String[] args){
        equal(Protocol.crc("123456789"),"5e");
        String init="#1;octrl;uid=0.1,ofun=0,c02=0;46*";
        equal(Protocol.frame(1,"octrl","uid=0.1,ofun=0,c02=0"),init);
        equal(Protocol.frame(2,"octrl","uid=0.1,ofun=0,c02=1"),"#2;octrl;uid=0.1,ofun=0,c02=1;fa*");
        equal(Protocol.frame(1,"ack","result=0"),"#1;ack;result=0;58*");
        equal(Protocol.parse(init).values.get("uid"),"0.1");
        equal(Protocol.parse(Protocol.frame(0,"ack","result=0")).id,0);
        reject(init.replace("c02=0","c02=1"));reject(init.substring(1));reject(init.replace(";46",";46;00"));
        List<String> frames=new ArrayList<>();Protocol.Decoder d=new Protocol.Decoder();
        d.feed("noise#broken"+init.substring(0,14),frames::add);d.feed(init.substring(14)+init,frames::add);equal(frames,Arrays.asList(init,init));
        Protocol seq=new Protocol();for(int i=1;i<=100;i++)equal(seq.next(),i);equal(seq.next(),1);
        System.out.println("Passed vendor CRC vectors, corrupt-frame rejection, stream fragmentation/resync and sequence-wrap checks.");
    }
}
