package org.example.dahoam;

import android.os.ParcelFileDescriptor;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;

/** Uses the panel's Android framework, with no vendor JNI or vendor classes. */
final class SerialTransport implements AutoCloseable {
    private Object port;
    private Method read, write, close;
    void open() throws Exception {
        Class<?> c=Class.forName("android.hardware.SerialPort");
        port=c.getConstructor(String.class).newInstance("/dev/ttyS0");
        ParcelFileDescriptor fd=ParcelFileDescriptor.open(new File("/dev/ttyS0"), ParcelFileDescriptor.MODE_READ_WRITE);
        try {
            c.getMethod("open", ParcelFileDescriptor.class, int.class).invoke(port, fd, 115200);
        } catch (Exception e) {
            fd.close();
            throw e;
        }
        read=c.getMethod("read", ByteBuffer.class);
        write=c.getMethod("write", ByteBuffer.class, int.class);
        close=c.getMethod("close");
    }

    int read(byte[] b) throws Exception {
        return (Integer) read.invoke(port, ByteBuffer.wrap(b));
    }

    synchronized void write(String text) throws Exception {
        byte[] b=text.getBytes(StandardCharsets.UTF_8);
        write.invoke(port, ByteBuffer.wrap(b), b.length);
    }

    public void close() throws Exception {
        if (port!=null&&close!=null) {
            close.invoke(port);
            port=null;
        }
    }
}
