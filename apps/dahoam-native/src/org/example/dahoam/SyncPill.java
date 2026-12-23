package org.example.dahoam;

import android.os.Handler;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import static org.example.dahoam.Widgets.*;

/** Main-thread status, independent of dashboard redraws and shell/theme changes. */
final class SyncPill {
    private enum State { IDLE, WAITING, SYNCING, SUCCESS, ERROR }
    private State state=State.IDLE;
    private String update="", error="";
    private final MainActivity owner;
    private final Handler ui;
    private LinearLayout pill, details;
    private final Runnable reveal=()->show(State.SYNCING);
    private final Runnable hide=()->show(State.IDLE);

    SyncPill(MainActivity owner, Handler ui) {
        this.owner=owner;
        this.ui=ui;
    }

    void attach(LinearLayout header, LinearLayout body) {
        pill=row(owner);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(owner, 14), 0, dp(owner, 16), 0);
        pill.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        pill.setOnClickListener(v->{
            boolean open=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(open?View.VISIBLE:View.GONE);
            if (state==State.SUCCESS) {
                ui.removeCallbacks(hide);
                if (!open) hide.run();
            }
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2, dp(owner, 48));
        size.leftMargin=dp(owner, 10);
        header.addView(pill, size);
        details=row(owner);
        details.setBackground(bg(PANEL, dp(owner, 14)));
        details.setPadding(dp(owner, 16), dp(owner, 6), dp(owner, 6), dp(owner, 6));
        body.addView(details, new LinearLayout.LayoutParams(-1, -2));
        render();
    }

    void start(boolean manual) {
        boolean visible=manual||state==State.SYNCING||state==State.ERROR;
        show(visible?State.SYNCING:State.WAITING);
        if (!visible) ui.postDelayed(reveal, 2000);
    }

    void snapshot(CompanionProfile profile) {
        update=profile==null?"":profile.data.optString("app_update");
        if (state==State.WAITING) render();
    }

    void complete() {
        if (state==State.SYNCING) {
            show(State.SUCCESS);
            ui.postDelayed(hide, 2200);
        } else show(State.IDLE);
    }

    void fail(String reason) {
        error=reason;
        show(State.ERROR);
    }

    void reset() {
        update="";
        show(State.IDLE);
    }

    private void show(State next) {
        ui.removeCallbacks(reveal);
        ui.removeCallbacks(hide);
        state=next;
        render();
    }

    private void render() {
        if (pill==null) return;
        details.setVisibility(View.GONE);
        details.removeAllViews();
        if (pill.getChildCount()>0) pill.getChildAt(0).clearAnimation();
        pill.removeAllViews();
        int tone=dark?CYAN:0xff086a86;
        String label, icon, description;
        switch (state) {
            case ERROR:
                tone=dark?AMBER:0xff914d00;
                label="Sync-Fehler";
                icon="sync-error";
                description=error;
                break;
            case SUCCESS:
                tone=dark?GREEN:0xff226c49;
                label="Aktuell";
                icon="sync-ok";
                description="Räume und Geräte sind aktuell.";
                break;
            case SYNCING:
                label="Synchronisiere";
                icon="refresh";
                description="Räume und Geräte werden mit Home Assistant abgeglichen.";
                break;
            default:
                if (update.isEmpty()) {
                    pill.setVisibility(View.GONE);
                    return;
                }
                label="Update bereit";
                icon="app-update";
                description="Panel-App "+update+" ist in Home Assistant verfügbar.";
        }
        pill.setVisibility(View.VISIBLE);
        pill.setBackground(bg((tone&0xffffff)|(dark?0x30000000:0x19000000), dp(owner, 24)));
        View symbol=new Icons(owner, icon, tone, false);
        pill.addView(symbol, dp(owner, 26), dp(owner, 26));
        if (state==State.SYNCING) {
            RotateAnimation spin=new RotateAnimation(0, 360, Animation.RELATIVE_TO_SELF, .5f, Animation.RELATIVE_TO_SELF, .5f);
            spin.setInterpolator(new LinearInterpolator());
            spin.setDuration(3000);
            spin.setRepeatCount(Animation.INFINITE);
            symbol.startAnimation(spin);
        }
        TextView title=text(owner, label, 15, tone);
        title.setSingleLine();
        title.setPadding(dp(owner, 7), 0, 0, 0);
        pill.addView(title);
        details.addView(text(owner, description, 15, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        if (state==State.ERROR) details.addView(button(owner, "Erneut versuchen", ()->{
            if (owner.ha.ready) owner.ha.sync();
            else owner.ha.start();
        }));
        details.addView(button(owner, "OK", ()->pill.performClick()));
    }
}
