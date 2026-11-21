package org.example.dahoam;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import org.json.*;
import java.util.function.BooleanSupplier;

/** One opt-in camera source, leased only while HA has live HTTP viewers. */
final class HaCameraBridge implements Ha.CameraListener, AutoCloseable {
    static final int PERMISSION=48;
    private static final int NOTICE=78;
    private final Context context;
    private final Ha ha;
    private final BooleanSupplier test;
    private final Handler ui=new Handler();
    private final PanelCameraCapture capture;
    private volatile boolean active, error, closed;
    private volatile long frames, bytes;
    HaCameraBridge(Context context, Ha ha, BooleanSupplier test) {
        this.context=context.getApplicationContext();
        this.ha=ha;
        this.test=test;
        capture=new PanelCameraCapture(new PanelCameraCapture.Listener() {
            public boolean canSend() {
                return ready()&&!test.getAsBoolean()&&ha.cameraCanSend();
            }
            public void frame(String stream, long sequence, byte[] jpeg) {
                if (canSend()) {
                    frames++;
                    bytes+=jpeg.length;
                    ha.cameraFrame(stream, sequence, jpeg);
                }
            }
            public void state(boolean running, boolean failure) {
                active=running;
                error=failure;
                ui.post(()->{
                    if (!closed) {
                        notification();
                        report();
                    }
                });
            }
        });
        ha.camera(this);
        ((NotificationManager) this.context.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NOTICE);
        ui.post(heartbeat);
    }

    boolean enabled() {
        return context.getSharedPreferences("ha", 0).getBoolean("camera_share", false);
    }

    boolean permitted() {
        return context.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
    }

    private boolean ready() {
        return !closed&&enabled()&&permitted();
    }

    void enabled(boolean value) {
        context.getSharedPreferences("ha", 0).edit().putBoolean("camera_share", value).apply();
        if (!value) capture.stop();
        error=false;
        report();
    }

    void policyChanged() {
        if (!ready()||test.getAsBoolean()) capture.stop();
        report();
    }

    public void connected() {
        report();
    }

    public void disconnected() {
        capture.stop();
    }

    public void command(JSONObject event, BooleanSupplier current) {
        if (closed||!current.getAsBoolean()||!"camera_stream".equals(event.optString("kind"))) return;
        String action=event.optString("action"), id=event.optString("stream_id");
        if (!id.matches("[a-f0-9]{16}")) return;
        if (action.equals("stop")) {
            capture.command(action, id);
            return;
        }
        if (!ready()||test.getAsBoolean()) {
            capture.stop();
            report();
            return;
        }
        if (action.equals("start")||action.equals("renew")) {
            if (action.equals("start")) error=false;
            capture.command(action, id);
        }
    }

    private final Runnable heartbeat=new Runnable() {
        public void run() {
            if (closed) return;
            if (!ready()||test.getAsBoolean()) capture.stop();
            report();
            ui.postDelayed(this, active?5000:20000);
        }
    };
    private void report() {
        if (closed) return;
        try {
            ha.cameraStatus(new JSONObject().put("ready", ready()).put("test_mode", test.getAsBoolean()).put("active", active)
                    .put("error", error));
        } catch (JSONException ignored) {
            Logs.ignored("HaCameraBridge.report", ignored);
        }
    }

    JSONObject diagnostics() {
        JSONObject result=new JSONObject();
        try {
            result.put("enabled", enabled()).put("permission", permitted()).put("ready", ha.cameraReady()&&ready()).put("active", active)
                    .put("error", error).put("frames", frames).put("jpeg_bytes", bytes);
        } catch (JSONException ignored) {
            Logs.ignored("HaCameraBridge.diagnostics", ignored);
        }
        return result;
    }

    private void notification() {
        NotificationManager manager=(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (!active) {
            manager.cancel(NOTICE);
            return;
        }
        manager.createNotificationChannel(new NotificationChannel("dahoam_camera", "Panel-Kamera", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(context, NOTICE, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        manager.notify(NOTICE, new Notification.Builder(context, "dahoam_camera").setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Panel-Kamera wird live geteilt").setContentText("Home Assistant · nur bei geöffnetem Live-Stream")
                .setContentIntent(open).setOngoing(true).build());
    }

    public void close() {
        closed=true;
        ui.removeCallbacksAndMessages(null);
        capture.close();
        ((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NOTICE);
    }
}
