package org.example.dahoam;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Independent implementation of the S7 module's observed object protocol. */
public final class Protocol {
    private int sequence;
    public synchronized int next() {
        sequence=sequence%100+1;
        return sequence;
    }

    public static String crc(String data) {
        int c=0;
        for (byte b:data.getBytes(StandardCharsets.UTF_8)) {
            c^=b&255;
            for (int j=0;j<8;j++) c=(c&1)!=0?(c>>>1)^0x8c:c>>>1;
        }
        return String.format(Locale.ROOT, "%02x", c^255);
    }

    public static String frame(int id, String command, String params) {
        if (id<0||id>100||!command.matches("[a-z]+")||params.indexOf(';')>=0||params.indexOf('#')>=0||params.indexOf('*')>=0
                ||params.indexOf('\n')>=0||params.indexOf('\r')>=0) throw new IllegalArgumentException("Invalid frame fields");
        String body=id+";"+command+";"+params+";";
        return "#"+body+crc(body)+"*";
    }

    public static final class Frame {
        public final int id;
        public final String command, params;
        public final Map<String, String> values=new LinkedHashMap<>();
        Frame(int i, String c, String p) {
            id=i;
            command=c;
            params=p;
            for (String x:p.split(",")) {
                int n=x.indexOf('=');
                if (n>0) values.put(x.substring(0, n), x.substring(n+1));
            }
        }
    }

    public static Frame parse(String text) {
        if (!text.startsWith("#")||!text.endsWith("*")) throw new IllegalArgumentException("Missing delimiters");
        String[] p=text.substring(1, text.length()-1).split(";", -1);
        if (p.length!=4) throw new IllegalArgumentException("Invalid field count");
        int id=Integer.parseInt(p[0]);
        if (id<0||id>100||!p[1].matches("[a-z]+")) throw new IllegalArgumentException("Invalid header");
        if (!crc(p[0]+";"+p[1]+";"+p[2]+";").equals(p[3])) throw new IllegalArgumentException("CRC mismatch");
        return new Frame(id, p[1], p[2]);
    }

    public interface Receiver {
        void receive(String frame);
    }

    public static final class Decoder {
        private final StringBuilder pending=new StringBuilder();
        public void feed(String text, Receiver r) {
            for (int i=0;i<text.length();i++) {
                char c=text.charAt(i);
                if (c=='#') {
                    pending.setLength(0);
                    pending.append(c);
                } else if (pending.length()>0) {
                    pending.append(c);
                    if (c=='*') {
                        r.receive(pending.toString());
                        pending.setLength(0);
                    } else if (pending.length()>65536) pending.setLength(0);
                }
            }
        }
    }
}
