package io.tizenremote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

/**
 * Pause when the phone rings (a setting, off by default): pauses the TV, then offers to resume in a notification.
 * The same receiver resumes when that notification's button is pressed.
 */
public class CallReceiver extends BroadcastReceiver {
    static final String RESUME = "io.tizenremote.RESUME";
    private static final String CHANNEL = "calls";
    private static final int ID = 2;

    @Override public void onReceive(Context c, Intent i) {
        if (RESUME.equals(i.getAction())) {
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID);
            PendingResult r = goAsync();
            new Thread(() -> { try { Tv.sendOnce(c, "KEY_PLAY"); } finally { r.finish(); } }).start();
            return;
        }
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(i.getAction())) return;
        if (!new Prefs(c).pauseOnCall()) return;
        String state = i.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (!TelephonyManager.EXTRA_STATE_RINGING.equals(state)) return;
        PendingResult r = goAsync();
        new Thread(() -> {
            try {
                if (Tv.sendOnce(c, "KEY_PAUSE")) notifyPaused(c);
            } finally {
                r.finish();
            }
        }).start();
    }

    private static void notifyPaused(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Paused for calls", NotificationManager.IMPORTANCE_DEFAULT));
        Intent resume = new Intent(c, CallReceiver.class).setAction(RESUME);
        PendingIntent pi = PendingIntent.getBroadcast(c, 3, resume, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(c, 4, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("The TV is paused for your call")
                .setContentText("Resume when you're done")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Resume", pi).build())
                .setAutoCancel(true)
                .build();
        try { nm.notify(ID, n); } catch (SecurityException ignored) {}
    }
}
