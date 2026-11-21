package org.example.dahoam;

import android.app.*;
import android.content.Intent;

/** Keep SDK audio-focus/call lifecycle behavior with an app-owned notification. */
public final class SipMediaService extends org.linphone.core.tools.service.CoreService {
    // Android 8 requires foreground promotion even if a restarted SDK has no call
    // yet. Do not leave its call-only service sticky after the owning process dies.
    @Override public void onCreate() {
        super.onCreate();
        startForeground(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(false);
        super.onStartCommand(intent, flags, startId);
        return START_NOT_STICKY;
    }

    private static final String CHANNEL="dahoam_sip_media";
    @Override public void createServiceNotificationChannel() {
        NotificationManager manager=(NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "SIP-Gespräch", NotificationManager.IMPORTANCE_LOW));
    }

    @Override public void createServiceNotification() {
        PendingIntent open=PendingIntent.getActivity(this, 75, new Intent(this, MainActivity.class).putExtra("setup_page", "sip"),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        mServiceNotification=new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("SIP-Gespräch").setContentText("Gesprächsdienst aktiv").setContentIntent(open).setOngoing(true)
                .build();
    }
}
