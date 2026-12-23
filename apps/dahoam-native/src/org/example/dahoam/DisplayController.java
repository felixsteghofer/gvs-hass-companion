package org.example.dahoam;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.hardware.*;
import android.os.*;
import android.view.*;
import android.widget.FrameLayout;

/** Foreground idle controller; actual sleep uses a granted Android device-admin policy. */
final class DisplayController implements SensorEventListener {
    interface Host {
        DisplayPrefs displayPrefs();
        boolean occupied();
        float ambientBrightness();
        View ambientView(CalendarModel.Birthday preview);
        boolean mayBlank();
        boolean keepButtonInput();
        void displayAwoke();
    }

    private final Activity activity;
    private final Host host;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final SensorManager manager;
    private final Sensor sensor;
    private FrameLayout overlay;
    private View underlay;
    private boolean automaticIdle, ambient;
    private CalendarModel.Birthday preview;
    private boolean returnToIdle, returnToAutomatic;
    private final Runnable previewEnd=this::endPreview;
    private final Runnable idleCheck=this::updateIdle;
    private boolean resumed, blank, near, confirmedNear, listening, wakeTouch, wakeKey;
    private long lastActivity;
    private float previousBrightness=-1;
    private int previousAccessibility;
    private final BacklightClient backlight=new BacklightClient();
    private boolean helperAvailable, helperBlank;
    private final Runnable helperHeartbeat=new Runnable() {
        public void run() {
            if (!helperBlank||!blank) return;
            if (!backlight.hold()) {
                helperAvailable=false;
                android.util.Log.e("DahoamDisplay", "helper heartbeat failed");
                wake();
                return;
            }
            handler.postDelayed(this, 2000);
        }
    };
    private final long hardwareDeadline;
    private final BroadcastReceiver screenAwake=new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (blank) restore(resumed);
        }
    };
    private final Runnable hardwareExpiry=()->{
        if (blank) wake();
    };
    private final Runnable timeout=this::checkTimeout;
    private final Runnable nearConfirmed=this::confirmStableNear;
    private void confirmStableNear() {
        if (preview==null&&resumed&&near&&host.displayPrefs().approach) {
            confirmedNear=true;
            wake();
        }
    }

    DisplayController(Activity activity, Host host) {
        this.activity=activity;
        this.host=host;
        manager=(SensorManager) activity.getSystemService(Activity.SENSOR_SERVICE);
        sensor=manager==null?null:manager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        lastActivity=SystemClock.elapsedRealtime();
        long deadline=activity.getIntent().getLongExtra("display_hardware_until", 0);
        activity.registerReceiver(screenAwake, new IntentFilter(DisplaySleepService.AWAKE));
        hardwareDeadline=Build.MODEL.equals("rk3326_32bit_GE2218")&&deadline>lastActivity&&deadline-lastActivity<=300000?deadline:0;
    }

    boolean isBlank() {
        return blank;
    }

    boolean helperReady() {
        return helperAvailable;
    }

    String backlightStatus() {
        if (helperAvailable) return "Backlight-Helfer verbunden · schnelles Aufwecken ohne Android-Schlaf";
        if (host.keepButtonInput()) return "Schwarzblende · Hardware-Tasten bleiben aktiv";
        return DisplaySleepService.available(activity)?"Android-Bildschirm-Aus verfügbar · Aufwecken per Näherungssensor":"Schwarzblende · Bildschirm-Aus benötigt Freigabe und Wake-up-Sensor";
    }

    private boolean hardwareAllowed() {
        return Build.MODEL.equals("rk3326_32bit_GE2218")&&"OWNED".equals(HardwareClient.command("status"))
                ||hardwareDeadline>SystemClock.elapsedRealtime();
    }

    String sensorStatus() {
        return sensor==null?"Kein Näherungssensor erkannt":listening?"Näherungssensor aktiv":"Näherungssensor pausiert";
    }

    View wrap(View content) {
        if (underlay!=content) previousAccessibility=content.getImportantForAccessibility();
        underlay=content;
        FrameLayout frame=new FrameLayout(activity);
        frame.addView(content, new FrameLayout.LayoutParams(-1, -1));
        overlay=new FrameLayout(activity);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setContentDescription("Bildschirm abgedunkelt · Berühren zum Aufwecken");
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        overlay.setFocusable(true);
        overlay.setClickable(true);
        frame.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setVisibility(blank&&!helperBlank?View.VISIBLE:View.GONE);
        if (ambient) showAgenda();
        content.setImportantForAccessibility(blank?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:previousAccessibility);
        return frame;
    }

    void resume() {
        resumed=true;
        if (!DisplaySleepService.sleeping) settingsChanged();
    }

    void pause() {
        resumed=false;
        handler.removeCallbacksAndMessages(null);
        unregister();
        if (blank&&!DisplaySleepService.sleeping) restore(false);
        wakeTouch=false;
        wakeKey=false;
    }

    void close() {
        pause();
        activity.stopService(new Intent(activity, DisplaySleepService.class));
        activity.unregisterReceiver(screenAwake);
    }

    void settingsChanged() {
        if (blank&&!DisplaySleepService.sleeping) restore(false);
        handler.removeCallbacksAndMessages(null);
        unregister();
        register();
        helperAvailable=backlight.ready();
        activity();
        if (hardwareAllowed()) {
            android.util.Log.i("DahoamDisplay",
                    "sensor registered="+listening+" type="+(sensor==null?"none":sensor.getStringType())+" wakeup="+(sensor!=null
                    &&sensor.isWakeUpSensor()));
            if (hardwareDeadline>SystemClock.elapsedRealtime()) handler.postDelayed(hardwareExpiry,
                    hardwareDeadline-SystemClock.elapsedRealtime());
        }
    }

    private void register() {
        if (!listening&&resumed&&host.displayPrefs().approach&&sensor!=null) listening=manager.registerListener(this, sensor,
                SensorManager.SENSOR_DELAY_NORMAL);
    }

    private void unregister() {
        if (manager!=null) manager.unregisterListener(this);
        listening=false;
        near=false;
        confirmedNear=false;
    }

    void activity() {
        lastActivity=SystemClock.elapsedRealtime();
        schedule();
    }

    private void schedule() {
        handler.removeCallbacks(timeout);
        if (resumed&&!blank&&host.displayPrefs().idleSeconds()>0) {
            long remaining=host.displayPrefs().idleSeconds()*1000L-(SystemClock.elapsedRealtime()-lastActivity);
            handler.postDelayed(timeout, Math.max(1, remaining));
        }
    }

    private void checkTimeout() {
        if (!resumed||blank) return;
        DisplayPrefs prefs=host.displayPrefs();
        if (!prefs.expired(SystemClock.elapsedRealtime(), lastActivity)) {
            schedule();
            return;
        }
        if (!host.mayBlank()||confirmedNear&&prefs.approach) {
            activity();
            return;
        }
        enterIdle(prefs.screensaver);
    }

    void blankNow() {
        enterIdle(false);
    }

    boolean previewBirthday(CalendarModel.Birthday birthday) {
        if (!resumed||overlay==null||DisplaySleepService.sleeping||!host.mayBlank()) return false;
        // Repeated previews replace the animation but preserve the original return state.
        if (preview==null) {
            returnToIdle=blank;
            returnToAutomatic=automaticIdle;
        }
        if (blank) restore(false);
        beginOverlay();
        preview=birthday;
        ambient=true;
        showAgenda();
        handler.postDelayed(previewEnd,AmbientCelebration.PERIOD_MS);
        return true;
    }

    private void endPreview() {
        if (preview==null) return;
        restore(!returnToIdle);
        if (returnToIdle) enterIdle(returnToAutomatic);
    }

    private void beginOverlay() {
        handler.removeCallbacks(timeout);
        blank=true;
        previousBrightness=activity.getWindow().getAttributes().screenBrightness;
        if (underlay!=null) underlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private void enterIdle(boolean automatic) {
        if (blank||!resumed||!host.mayBlank()) return;
        beginOverlay();
        automaticIdle=automatic;
        if (automaticIdle) {
            handler.postDelayed(idleCheck, 15000);
            if (host.occupied()) {
                ambient=true;
                showAgenda();
                return;
            }
        }
        // Leave both brightness and the last rendered dashboard frame untouched for hardware blanking.
        if (helperAvailable&&backlight.off()) {
            helperBlank=true;
            handler.postDelayed(helperHeartbeat, 2000);
            android.util.Log.i("DahoamDisplay", "helper backlight off; dashboard frame retained");
            if (near&&host.displayPrefs().approach) confirmNear();
            return;
        }
        WindowManager.LayoutParams params=activity.getWindow().getAttributes();
        params.screenBrightness=0f;
        activity.getWindow().setAttributes(params);
        if (overlay!=null) {
            overlay.setVisibility(View.VISIBLE);
            overlay.requestFocus();
        }
        if (!automaticIdle&&!host.keepButtonInput()&&host.displayPrefs().approach&&DisplaySleepService.available(activity)) {
            try {
                DisplaySleepService.request(activity, host.displayPrefs().nearDelayMs(), hardwareAllowed()?hardwareDeadline:0);
                unregister();
                return;
            }
            catch (RuntimeException e) {
                android.util.Log.w("DahoamDisplay", "system sleep start failed");
            }
        }
        if (near&&host.displayPrefs().approach) confirmNear();
    }

    private void showAgenda() {
        if (overlay==null) return;
        overlay.setVisibility(View.VISIBLE);
        overlay.setContentDescription("Uhr und Kalender · Berühren zum Aufwecken");
        overlay.addView(host.ambientView(preview), new FrameLayout.LayoutParams(-1,-1));
        overlay.requestFocus();
        dimAgenda();
    }

    private void dimAgenda() {
        WindowManager.LayoutParams params=activity.getWindow().getAttributes();
        float brightness=host.ambientBrightness();
        if (params.screenBrightness!=brightness) {
            params.screenBrightness=brightness;
            activity.getWindow().setAttributes(params);
        }
    }

    void presenceChanged() {
        if (automaticIdle&&host.occupied()!=ambient) updateIdle();
    }

    private void updateIdle() {
        if (!automaticIdle||!resumed) return;
        if (host.occupied()!=ambient) {
            // Release the previous backlight lease and restore window attributes before switching.
            restore(false);
            if (host.mayBlank()) enterIdle(host.displayPrefs().screensaver);
            else host.displayAwoke();
            return;
        }
        if (ambient) dimAgenda();
        handler.removeCallbacks(idleCheck);
        handler.postDelayed(idleCheck, 15000);
    }

    private void confirmNear() {
        handler.removeCallbacks(nearConfirmed);
        handler.postDelayed(nearConfirmed, host.displayPrefs().nearDelayMs());
    }

    void simulateApproach() {
        if (!(Build.HARDWARE.equals("ranchu")||Build.HARDWARE.equals("goldfish"))) return;
        handler.postDelayed(()->{
            if (resumed&&host.mayBlank()) enterIdle(host.displayPrefs().screensaver);
        }, 500);
        handler.postDelayed(()->{
            if (resumed&&blank) proximity(0, 1);
        }, 2000);
        handler.postDelayed(()->proximity(1, 1), 3000+host.displayPrefs().nearDelayMs());
    }

    void wake() {
        if (DisplaySleepService.sleeping) activity.stopService(new Intent(activity, DisplaySleepService.class));
        if (blank) restore(true);
        else {
            // A handoff can leave the physical backlight off while our dashboard is logically visible.
            if (helperAvailable&&hardwareAllowed()&&!backlight.on()) {
                helperAvailable=false;
                android.util.Log.e("DahoamDisplay", "backlight reconciliation failed");
            }
            activity();
        }
    }

    private void restore(boolean notify) {
        handler.removeCallbacks(previewEnd);
        preview=null;
        handler.removeCallbacks(idleCheck);
        automaticIdle=false;
        ambient=false;
        if (overlay!=null) {
            overlay.removeAllViews();
            overlay.setContentDescription("Bildschirm abgedunkelt · Berühren zum Aufwecken");
        }
        handler.removeCallbacks(helperHeartbeat);
        boolean hardware=helperBlank;
        helperBlank=false;
        blank=false;
        if (!hardware) {
            WindowManager.LayoutParams params=activity.getWindow().getAttributes();
            params.screenBrightness=previousBrightness;
            activity.getWindow().setAttributes(params);
        }
        if (overlay!=null) overlay.setVisibility(View.GONE);
        if (underlay!=null) {
            underlay.setImportantForAccessibility(previousAccessibility);
            underlay.requestFocus();
        }
        register();
        activity();
        if (hardware) {
            long started=SystemClock.elapsedRealtime();
            boolean on=backlight.on();
            if (!on) helperAvailable=false;
            android.util.Log.i("DahoamDisplay", "helper backlight on="+on+" elapsed_ms="+(SystemClock.elapsedRealtime()-started));
            // Show the retained frame immediately; refresh live values on the next UI turn.
            if (notify) handler.post(()->{
                if (resumed&&!blank) host.displayAwoke();
            });
        } else if (notify) host.displayAwoke();
        android.util.Log.i("DahoamDisplay", "dashboard restored");
    }

    boolean touch(MotionEvent event) {
        if (blank||wakeTouch) {
            if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                wakeTouch=true;
                wake();
            }
            if (event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL) wakeTouch=false;
            return true;
        }
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN) activity();
        return false;
    }

    boolean key(KeyEvent event) {
        if (blank||wakeKey) {
            if (event.getAction()==KeyEvent.ACTION_DOWN) {
                wakeKey=true;
                wake();
            }
            if (event.getAction()==KeyEvent.ACTION_UP) wakeKey=false;
            return true;
        }
        if (event.getAction()==KeyEvent.ACTION_DOWN) activity();
        return false;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.values.length>0) proximity(event.values[0], sensor.getMaximumRange());
    }

    private void proximity(float value, float max) {
        if (hardwareAllowed()) android.util.Log.i("DahoamDisplay", "proximity value="+value+" max="+max+" blank="+blank);
        boolean now=Float.isFinite(value)&&value>=0&&value<max;
        if (now==near) return;
        boolean wasConfirmed=confirmedNear;
        near=now;
        handler.removeCallbacks(nearConfirmed);
        if (now&&host.displayPrefs().approach) confirmNear();
        else {
            confirmedNear=false;
            if (wasConfirmed&&!blank) activity();
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
