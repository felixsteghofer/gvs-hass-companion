package org.example.dahoam;

/** Each live 1 indication rings; identical UART retransmissions are not new presses. */
final class BellTrigger {
    private int lastFrame=-1;
    private long lastAt=-1000;
    private String lastValue="";
    void reset() {
        lastFrame=-1;
        lastAt=-1000;
        lastValue="";
    }

    boolean accept(int frame, String value, boolean initialSync, boolean live, long now) {
        if (initialSync||!live) return false;
        boolean retry=frame==lastFrame&&value.equals(lastValue)&&now-lastAt>=0&&now-lastAt<1000;
        lastFrame=frame;
        lastValue=value;
        lastAt=now;
        return "1".equals(value)&&!retry;
    }
}
