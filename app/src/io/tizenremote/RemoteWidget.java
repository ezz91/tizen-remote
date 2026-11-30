package io.tizenremote;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;

/** The home-screen widget (4 x 2): the TV, Home and the remote; Back, volume, play, mute; the first three tiles. */
public class RemoteWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = views(c);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    /** 1.19: the TV's name (opens the remote), Home and the remote; Back, volume, play, mute; the sources below. */
    static RemoteViews views(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        int white = 0xFFF2F2F7;
        v.setTextViewText(R.id.name, Tv.get(c).tvName());
        v.setImageViewBitmap(R.id.headi, Controls.icon(Icons.MONITOR, 0xFF8E8E93, false));
        v.setOnClickPendingIntent(R.id.head, Controls.openApp(c));
        Controls.controls(c, v, white, 0xFFFFFFFF, true, true);
        v.setImageViewBitmap(R.id.openi, Controls.icon(Icons.REMOTE, white, false));
        v.setOnClickPendingIntent(R.id.open, Controls.openApp(c));
        v.setContentDescription(R.id.open, "Open the remote");
        Controls.sources(c, v, white);
        return v;
    }

    /** After the tiles change: the widgets show the new first three. */
    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, RemoteWidget.class));
        if (ids.length > 0) new RemoteWidget().onUpdate(c, m, ids);
    }
}
