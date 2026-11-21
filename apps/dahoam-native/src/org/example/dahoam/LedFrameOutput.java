package org.example.dahoam;
import java.util.*;
/** One in-flight complete group frame. ACK confirms protocol acceptance, not optical readback. */
final class LedFrameOutput {
    private final String[] confirmed=new String[6];
    private final long[] accepted=new long[6];
    private String pendingFrame;
    private int pending=-1, id, cursor;
    private long sentAt, pendingRevision;
    private boolean blocked;
    private final int[] actual=new int[34];
    private final boolean[] known=new boolean[34];
    int sent, acks;
    synchronized void reset() {
        invalidate();
        blocked=false;
        sent=acks=0;
        cursor=0;
    }

    synchronized void invalidate() {
        Arrays.fill(confirmed, null);
        Arrays.fill(known, false);
        Arrays.fill(accepted, -1);
        pending=-1;
    }

    synchronized boolean blocked() {
        return blocked;
    }

    synchronized int[] actual() {
        return actual.clone();
    }

    synchronized boolean[] known() {
        return known.clone();
    }

    synchronized int next(String[] desired, long[] revisions, boolean allowed, long now) {
        if (!allowed) {
            invalidate();
            return -1;
        }
        if (blocked) return -1;
        if (pending>=0) {
            if (now-sentAt>=1200) {
                blocked=true;
                invalidate();
            }
            return -1;
        }
        for (int n=0;n<6;n++) {
            int g=(cursor+n)%6;
            if (desired[g]!=null&&(!desired[g].equals(confirmed[g])||accepted[g]<revisions[g])) return g;
        }
        return -1;
    }

    synchronized void sent(int g, String frame, int sequence, long revision, long now) {
        pending=g;
        pendingFrame=frame;
        id=sequence;
        pendingRevision=revision;
        sentAt=now;
        sent++;
        cursor=(g+1)%6;
    }

    synchronized void ack(int sequence, boolean ok) {
        if (pending<0||sequence!=id) return;
        if (!ok) {
            blocked=true;
            invalidate();
            return;
        }
        confirmed[pending]=pendingFrame;
        accepted[pending]=pendingRevision;
        String raw=pendingFrame.substring(pendingFrame.indexOf("c03=")+4).split(",c04=")[0];
        String[] colors=raw.split(",");
        if (pending<4) {
            actual[pending]=Integer.parseInt(colors[0]);
            known[pending]=true;
        } else for (int i=0;i<15;i++) {
            int channel=4+(pending-4)*15+i;
            actual[channel]=Integer.parseInt(colors[i]);
            known[channel]=true;
        }
        acks++;
        pending=-1;
    }

    synchronized boolean accepted(boolean[] groups, long[] revisions) {
        for (int g=0;g<6;g++) if (groups[g]&&accepted[g]<revisions[g]) return false;
        return true;
    }

    synchronized void failed() {
        blocked=true;
        invalidate();
    }
}
