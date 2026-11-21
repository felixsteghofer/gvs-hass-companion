package org.example.dahoam;

import java.util.*;

/** Latest-value output, one ACK at a time. Timeout/rejection blocks LEDs until reconnect. */
final class LightingOutput {
    private final int[] confirmed={-1, -1, -1, -1, -1, -1};
    private int pending=-1, pendingId, pendingColor;
    private long sentAt;
    private boolean blocked, touched;
    int sent, acks, suppressed;
    synchronized void reset() {
        Arrays.fill(confirmed, -1);
        pending=-1;
        blocked=false;
        touched=false;
        sent=acks=suppressed=0;
    }

    synchronized void invalidate() {
        Arrays.fill(confirmed, -1);
        pending=-1;
    }

    synchronized boolean blocked() {
        return blocked;
    }

    synchronized int next(int[] desired, boolean enabled, boolean allowed, long now) {
        if (!allowed) {
            if (enabled) suppressed++;
            invalidate();
            return -1;
        }
        if (blocked) return -1;
        if (pending>=0) {
            if (now-sentAt>=1200) {
                blocked=true;
                pending=-1;
            }
            return -1;
        }
        if (!enabled&&!touched) return -1;
        for (int i=0;i<6;i++) if (confirmed[i]!=desired[i]) return i;
        return -1;
    }

    synchronized void sent(int index, int rgb, int id, long now) {
        pending=index;
        pendingColor=rgb;
        pendingId=id;
        sentAt=now;
        touched=true;
        sent++;
    }

    synchronized void ack(int id, boolean success) {
        if (pending<0||id!=pendingId) return;
        if (success) {
            confirmed[pending]=pendingColor;
            acks++;
        } else blocked=true;
        pending=-1;
    }

    synchronized void failed() {
        blocked=true;
        pending=-1;
    }
}
