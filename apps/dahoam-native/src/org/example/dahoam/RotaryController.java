package org.example.dahoam;
import android.os.*;

/** One bounded burst per 180 ms; always re-resolve context and permission before sending. */
final class RotaryController {
    static final class Binding {
        final String target, route, scope;
        final RotaryModel.Control control;
        Binding(String target, String route, String scope, RotaryModel.Control control) {
            this.target=target;
            this.route=route;
            this.scope=scope;
            this.control=control;
        }

        String token() {
            return scope+":"+target+":"+route+":"+control.signature();
        }
    }

    interface Host {
        Binding binding();
        RotaryPrefs prefs();
        boolean allowed();
        boolean send(Binding binding, double value);
        void feedback(String target, RotaryModel.Control control, double value, String error);
    }

    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Host host;
    private Binding pending;
    private final RotaryModel.Accumulator accumulator=new RotaryModel.Accumulator();
    private String context="";
    private long lastError;
    private final Runnable flush=this::flush;
    RotaryController(Host host) {
        this.host=host;
    }

    void cancel() {
        handler.removeCallbacks(flush);
        pending=null;
        accumulator.clear();
        context="";
    }

    void input(int delta) {
        if (delta==0||!host.allowed()) {
            cancel();
            return;
        }
        Binding binding=host.binding();
        if (binding==null) {
            cancel();
            error("Drehrad noch nicht belegt");
            return;
        }
        RotaryPrefs prefs=host.prefs();
        String token=binding.token()+":"+prefs.counts()+":"+prefs.multiplier()+":"+prefs.reverse();
        if (!context.equals(token)) {
            cancel();
            context=token;
        }
        if (!binding.control.known()) {
            cancel();
            error("Noch kein gültiger Gerätewert gemeldet");
            return;
        }
        if (!accumulator.add(delta, prefs.counts(), prefs.reverse())) return;
        if (pending==null) {
            pending=binding;
            handler.postDelayed(flush, 180);
        }
    }

    private void flush() {
        Binding old=pending;
        int steps=accumulator.drain();
        pending=null;
        if (old==null||steps==0||!host.allowed()) return;
        Binding current=host.binding();
        RotaryPrefs prefs=host.prefs();
        if (current==null||!old.token().equals(current.token())
                ||!context.equals(current.token()+":"+prefs.counts()+":"+prefs.multiplier()+":"+prefs.reverse())) {
            cancel();
            return;
        }
        if (!current.control.known()||Math.abs(current.control.value-old.control.value)>.000001) {
            cancel();
            error("Gerätewert hat sich geändert · erneut drehen");
            return;
        }
        double value=old.control.adjusted(steps, prefs.multiplier());
        if (!Double.isFinite(value)||Math.abs(value-old.control.value)<.000001) return;
        if (host.send(current, value)) host.feedback(current.target, current.control, value, "");
        else {
            cancel();
            error("Gerät gerade nicht steuerbar");
        }
    }

    private void error(String error) {
        long now=SystemClock.elapsedRealtime();
        if (now-lastError<2000) return;
        lastError=now;
        host.feedback("", null, 0, error);
    }
}
