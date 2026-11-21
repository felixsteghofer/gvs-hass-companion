package org.example.dahoam;

import java.io.File;
import java.io.IOException;

/** Durable rollback opt-out, independent of HA/configuration and intent extras. */
final class HardwarePolicy {
    static final String MARKER="hardware-takeover-disabled";
    static final File PANEL_FILES=new File("/data/user/0/org.example.dahoam/files");
    static boolean disabled(File files) {
        return new File(files, MARKER).exists();
    }

    static void disable(File files) throws IOException {
        if (!files.isDirectory()) throw new IOException("App storage unavailable");
        File marker=new File(files, MARKER);
        if (!marker.createNewFile()&&!marker.isFile()) throw new IOException("Could not save hardware policy");
    }

    static void enable(File files) throws IOException {
        File marker=new File(files, MARKER);
        if (marker.exists()&&!marker.delete()) throw new IOException("Could not save hardware policy");
    }
}
