package org.example.dahoam;

import android.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** The dashboard remains an ordinary app; root stays in the bounded external helper. */
final class BacklightClient {
    boolean ready() {
        return "READY".equals(command("status"));
    }

    boolean off() {
        return "OFF".equals(command("off"));
    }

    boolean hold() {
        return "OFF".equals(command("hold"));
    }

    boolean on() {
        return "ON".equals(command("on"));
    }

    private String command(String command) {
        String owned=HardwareClient.command(command.equals("status")?"light-status":command.equals("hold")?"light-hold":command);
        if (!owned.equals("UNAVAILABLE")) return owned;
        try (LocalSocket socket=new LocalSocket()) {
            socket.connect(new LocalSocketAddress(BacklightHelper.SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            socket.setSoTimeout(300);
            if (socket.getPeerCredentials().getUid()!=0) return "UNTRUSTED";
            socket.getOutputStream().write((command+"\n").getBytes(StandardCharsets.US_ASCII));
            return BacklightHelper.line(socket.getInputStream());
        } catch (IOException|SecurityException e) {
            return "UNAVAILABLE";
        }
    }
}
