package io.tizenremote;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * 0.23-beta.6: while Remote mode is on, the remote runs as a foreground service (the controls notification), so Android
 * keeps its process, the TV connection and the Bluetooth mouse alive when another app is in front. It holds nothing
 * itself: MainActivity lets go after the time set in Settings, when Remote mode goes off, or when the TV turns off.
 * Started only while the app is on screen (Android doesn't let a background app start one).
 */
public final class LinkService extends Service {

    static volatile boolean running;
    /** 0.23-beta.19: what the app last asked for, the one source of truth (on, off, on, off quickly ends off). */
    static volatile boolean wanted;

    static void start(Context c) {
        wanted = true;
        if (running) return;
        try {
            c.startForegroundService(new Intent(c, LinkService.class));
        } catch (RuntimeException e) {
            Tv.get(c).log("stay connected: couldn't start (" + e.getClass().getSimpleName() + ")");
        }
    }

    static void stop(Context c) {
        wanted = false;
        // Always: a start still on its way (running not yet set) is stopped too, and its notification goes.
        try { c.stopService(new Intent(c, LinkService.class)); } catch (RuntimeException ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Notification n = Controls.build(this);
            if (Build.VERSION.SDK_INT >= 34) startForeground(Controls.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(Controls.ID, n);
            running = true;
            if (!wanted) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY; }   // turned off meanwhile
            Tv.get(this).log("stay connected: on (Remote mode)");
        } catch (RuntimeException e) {
            Tv.get(this).log("stay connected: refused (" + e.getClass().getSimpleName() + ")");
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (RuntimeException ignored) {}
        // The notification goes with it unless the lock-screen controls should stay (the app shows them again).
        if (!wanted) try { ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(Controls.ID); } catch (RuntimeException ignored) {}
        Tv.get(this).log("stay connected: off");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
