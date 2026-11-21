package org.example.dahoam;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;

/** Fixed extension UART only; never changes device-node permissions. */
final class RotarySerial implements AutoCloseable {
    private Object port;
    private Method read, write, close;
    void open() throws Exception {
        Class<?> c=Class.forName("android.hardware.SerialPort");
        Object candidate=c.getConstructor(String.class).newInstance("/dev/ttyS5");
        ParcelFileDescriptor fd=ParcelFileDescriptor.open(new File("/dev/ttyS5"), ParcelFileDescriptor.MODE_READ_WRITE);
        try {
            c.getMethod("open", ParcelFileDescriptor.class, int.class).invoke(candidate, fd, 115200);
            port=candidate;
            read=c.getMethod("read", ByteBuffer.class);
            write=c.getMethod("write", ByteBuffer.class, int.class);
            close=c.getMethod("close");
        } catch (Exception e) {
            fd.close();
            throw e;
        }
    }

    int read(byte[] b) throws Exception {
        Object p=port;
        if (p==null) return -1;
        return (Integer) read.invoke(p, ByteBuffer.wrap(b));
    }

    synchronized void write(String text) throws Exception {
        if (port==null) throw new IOException("Closed");
        byte[] b=text.getBytes(StandardCharsets.US_ASCII);
        write.invoke(port, ByteBuffer.wrap(b), b.length);
    }

    public synchronized void close() {
        Object p=port;
        port=null;
        if (p!=null) try {
            close.invoke(p);
        } catch (Exception ignored) {
            Logs.ignored("RotarySerial.close", ignored);
        }
    }
}
