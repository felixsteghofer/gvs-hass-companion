package org.example.dahoam;
import android.view.*;

/** Control gesture belongs to its button, never to the enclosing drag surface. */
final class RepeatButton {
    interface Host {
        boolean allowed();
        void interacting(boolean active);
        void send(PressRepeat.Reply reply);
    }

    static Runnable attach(View view, Host host) {
        PressRepeat repeat=new PressRepeat(new PressRepeat.Scheduler() {
            public void after(int delay, Runnable action) {
                view.postDelayed(action, delay);
            }
            public void remove(Runnable action) {
                view.removeCallbacks(action);
            }
        }, host::send);
        Runnable stop=()->{
            boolean active=repeat.held();
            repeat.stop();
            view.setPressed(false);
            if (view.getParent()!=null) view.getParent().requestDisallowInterceptTouchEvent(false);
            if (active) host.interacting(false);
        };
        view.setOnTouchListener((v, event)->{
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!v.isEnabled()||!host.allowed()) return true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    v.setPressed(true);
                    host.interacting(true);
                    if (!repeat.start()) host.interacting(false);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (event.getX()<0||event.getX()>v.getWidth()||event.getY()<0||event.getY()>v.getHeight()) stop.run();
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    stop.run();
                    return true;
            }
            return repeat.held();
        });
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) {
                stop.run();
            }
        });
        return stop;
    }
}
