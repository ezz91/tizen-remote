package io.tizenremote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The sleep timer's alarm: turns the TV off (if it's still on), then forgets the timer. */
public class SleepReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        PendingResult r = goAsync();
        new Thread(() -> {
            try {
                Tv.sendOnce(c, "KEY_POWER");
                new Prefs(c).sleepAt(0);
            } finally {
                r.finish();
            }
        }).start();
    }
}
