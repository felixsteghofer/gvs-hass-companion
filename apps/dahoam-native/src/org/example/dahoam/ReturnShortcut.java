package org.example.dahoam;
import android.app.*;
import android.content.*;

/** A return path for a panel without physical Android Home/Back buttons. */
final class ReturnShortcut {
    private static final int ID=9041;
    private static final String CHANNEL="system-return";
    static void show(Context context) {
        NotificationManager manager=(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager==null) return;
        NotificationChannel channel=new NotificationChannel(CHANNEL, "Zurück zum Dashboard", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        Intent intent=new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open=PendingIntent.getActivity(context, ID, intent, PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        manager.notify(ID, new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_revert)
                .setContentTitle("Zurück zum Dashboard").setContentText("Tippen, um das Dashboard zu öffnen").setContentIntent(open)
                .setOngoing(true).setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE).build());
    }

    static boolean available(Context context) {
        NotificationManager manager=(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager==null||!manager.areNotificationsEnabled()) return false;
        NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }

    static void hide(Context context) {
        NotificationManager manager=(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager!=null) manager.cancel(ID);
    }
}
