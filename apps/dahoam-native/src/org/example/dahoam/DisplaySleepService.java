package org.example.dahoam;

import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.hardware.*;
import android.os.*;
import android.util.Log;

/** Owns the wake-up sensor while the Activity is paused by real display sleep. */
public final class DisplaySleepService extends Service implements SensorEventListener {
    static final String AWAKE="org.example.dahoam.DISPLAY_AWAKE";
    static boolean sleeping;
    private SensorManager sensors;
    private Sensor proximity;
    private boolean near, finishing, sawScreenOff;
    private long delay;
    private long deadline;
    private PendingIntent recovery;
    private PowerManager.WakeLock confirmationLock;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable confirmed=()->{
        try {
            if (near) finishSleep("proximity");
        } finally {
            releaseConfirmation();
        }
    };
    private final BroadcastReceiver screenOn=new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                sawScreenOff=true;
                return;
            }
            PowerManager power=(PowerManager) getSystemService(POWER_SERVICE);
            if (sawScreenOff&&power.isInteractive()) finishSleep("screen-on");
        }
    };
    static ComponentName admin(Context c) {
        return new ComponentName(c, DisplayAdmin.class);
    }

    static boolean adminActive(Context c) {
        DevicePolicyManager policy=(DevicePolicyManager) c.getSystemService(DEVICE_POLICY_SERVICE);
        return policy!=null&&policy.isAdminActive(admin(c));
    }

    static boolean available(Context c) {
        DevicePolicyManager policy=(DevicePolicyManager) c.getSystemService(DEVICE_POLICY_SERVICE);
        KeyguardManager keyguard=(KeyguardManager) c.getSystemService(KEYGUARD_SERVICE);
        SensorManager sm=(SensorManager) c.getSystemService(SENSOR_SERVICE);
        Sensor s=sm==null?null:sm.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        return policy!=null&&policy.isAdminActive(admin(c))&&keyguard!=null&&!keyguard.isKeyguardSecure()&&s!=null&&s.isWakeUpSensor();
    }

    static void request(Context c, long delay, long deadline) {
        sleeping=true;
        Intent i=new Intent(c, DisplaySleepService.class).putExtra("delay", delay).putExtra("deadline", deadline);
        try {
            c.startForegroundService(i);
        } catch (RuntimeException e) {
            sleeping=false;
            throw e;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        confirmationLock=((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dahoam:proximity-confirm");
        sensors=(SensorManager) getSystemService(SENSOR_SERVICE);
        proximity=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        IntentFilter screenEvents=new IntentFilter(Intent.ACTION_SCREEN_ON);
        screenEvents.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screenOn, screenEvents);
        NotificationManager nm=(NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("display-wake", "Display & Aufwecken", NotificationManager.IMPORTANCE_LOW));
        Notification n=new Notification.Builder(this, "display-wake").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Annäherung aktiv").setContentText("Bildschirm wird bei Annäherung aufgeweckt").setOngoing(true)
                .build();
        startForeground(47, n);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent!=null&&"recover".equals(intent.getAction())) {
            if (sleeping&&deadline==0) {
                armRecovery();
                return START_NOT_STICKY;
            }
            finishSleep("recovery-alarm");
            return START_NOT_STICKY;
        }
        if (intent==null) {
            finishSleep("missing-session");
            return START_NOT_STICKY;
        }
        deadline=intent.getLongExtra("deadline", 0);
        long remaining=deadline-SystemClock.elapsedRealtime();
        delay=Math.max(100, Math.min(800, intent.getLongExtra("delay", 350)));
        if (!available(this)||deadline!=0&&(remaining<100||remaining>300000)
                ||!sensors.registerListener(this, proximity, SensorManager.SENSOR_DELAY_NORMAL)) {
            finishSleep("unavailable");
            return START_NOT_STICKY;
        }
        if (deadline!=0) handler.postDelayed(()->finishSleep("lease-expired"), remaining);
        armRecovery();
        try {
            sleeping=true;
            ((DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).lockNow();
            Log.i("DahoamDisplay", "system sleep requested sensor=wakeup");
        } catch (RuntimeException e) {
            finishSleep("lock-denied");
        }
        return START_NOT_STICKY;
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.values.length==0) return;
        float value=e.values[0];
        boolean next=Float.isFinite(value)&&value>=0&&value<proximity.getMaximumRange();
        Log.i("DahoamDisplay", "sleep proximity="+value+" near="+next);
        if (next==near) return;
        near=next;
        handler.removeCallbacks(confirmed);
        releaseConfirmation();
        if (near) {
            confirmationLock.acquire(delay+1000);
            handler.postDelayed(confirmed, delay);
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}

    private void releaseConfirmation() {
        if (confirmationLock!=null&&confirmationLock.isHeld()) confirmationLock.release();
    }

    private void armRecovery() {
        AlarmManager alarms=(AlarmManager) getSystemService(ALARM_SERVICE);
        Intent i=new Intent(this, DisplaySleepService.class).setAction("recover");
        recovery=PendingIntent.getForegroundService(this, 48, i, PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline>0?deadline:SystemClock.elapsedRealtime()+300000,
                recovery);
    }

    private void finishSleep(String reason) {
        if (finishing) return;
        finishing=true;
        releaseConfirmation();
        if (recovery!=null)((AlarmManager) getSystemService(ALARM_SERVICE)).cancel(recovery);
        handler.removeCallbacksAndMessages(null);
        if (sensors!=null) sensors.unregisterListener(this);
        try {
            PowerManager power=(PowerManager) getSystemService(POWER_SERVICE);
            PowerManager.WakeLock wake=power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK|PowerManager.ACQUIRE_CAUSES_WAKEUP|PowerManager.ON_AFTER_RELEASE,
                    "Dahoam:display-wake");
            wake.acquire(3000);
            handler.postDelayed(()->{
                if (wake.isHeld()) wake.release();
            }, 1000);
        } catch (RuntimeException e) {
            Log.e("DahoamDisplay", "public wake failed: "+e.getClass().getSimpleName());
        }
        sleeping=false;
        Log.i("DahoamDisplay", "system wake reason="+reason);
        sendBroadcast(new Intent(AWAKE).setPackage(getPackageName()));
        stopForeground(true);
        stopSelf();
    }

    @Override public void onTaskRemoved(Intent root) {
        finishSleep("task-removed");
    }

    @Override public void onDestroy() {
        if (!finishing) finishSleep("service-stopped");
        if (sensors!=null) sensors.unregisterListener(this);
        try {
            unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
            Logs.ignored("DisplaySleepService.onDestroy", ignored);
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
