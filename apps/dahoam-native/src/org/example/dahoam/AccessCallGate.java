package org.example.dahoam;

/** Do not queue/replay presses or retry a potentially successful call request. */
final class AccessCallGate {
    private boolean busy;
    private long last=-1;
    synchronized boolean acquire(long now, int seconds) {
        if (busy||last>=0&&now>=last&&now-last<seconds*1000L) return false;
        busy=true;
        last=now;
        return true;
    }

    synchronized void release() {
        busy=false;
    }
}
