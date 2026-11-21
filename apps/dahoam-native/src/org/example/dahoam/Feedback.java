package org.example.dahoam;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

/** One transient message at a time across the dashboard and its settings dialogs. */
final class Feedback {
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static Toast current;
    private static String last="";
    private static long until;
    static boolean active() {
        return current!=null&&SystemClock.elapsedRealtime()<until;
    }

    static void show(Context context, CharSequence message) {
        ui.post(()->{
            if (message==null||message.length()==0) return;
            if (context instanceof Activity&&(((Activity) context).isDestroyed()||((Activity) context).isFinishing())) return;
            String text=message.toString();
            if (active()&&last.equals(text)) return;
            cancel();
            if (context instanceof MainActivity)((MainActivity) context).clearTransientHint();
            last=text;
            until=SystemClock.elapsedRealtime()+3500;
            current=Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_LONG);
            current.show();
        });
    }

    static void cancel() {
        if (current!=null) current.cancel();
        current=null;
        last="";
        until=0;
    }
}
