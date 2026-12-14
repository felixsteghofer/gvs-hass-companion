package org.example.dahoam;

import static org.example.dahoam.ModelTest.check;

final class KnxProximityTest {
    private static Protocol.Frame frame(String fields) {
        return Protocol.parse(Protocol.frame(1, "octrl", fields));
    }

    static void run() {
        KnxProximity input=new KnxProximity();
        Protocol.Frame on=frame("uid=0.1,ofun=0,a08=1");
        check(!input.occupied(true), "No proximity sample");
        check(!input.receive(frame("uid=1.24,ofun=2,a01=1,a08=1")), "Room objects cannot enable proximity");
        check(!input.receive(frame("uid=0.1,ofun=0,a06=1")), "Enable flag alone is not presence");
        check(!input.receive(frame("uid=0.1,ofun=2,a08=1")), "Wrong system function");
        check(input.receive(on)&&input.occupied(true)&&!input.occupied(false), "Live input gates presence");
        check(!input.receive(on), "Repeated ON does not restart idle");
        check(!input.receive(frame("uid=0.1,ofun=0,a01=2026121401160000"))&&input.occupied(true), "Clock preserves presence");
        check(input.receive(frame("uid=0.1,ofun=0,a08=0"))&&!input.occupied(true), "OFF clears immediately");
        input.receive(on);
        check(input.receive(frame("uid=0.1,ofun=0,a08=2"))&&!input.occupied(true), "Invalid sample fails dark");
        input.receive(on);
        input.reset();
        check(!input.occupied(true), "A new session needs a new sample");
    }
}
