package io.github.devm75.sysbarmobile;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * Home-screen widget. The system only re-renders widgets every 30 minutes, so
 * the widget also refreshes itself while {@link MonitorService} is running and
 * whenever it is tapped.
 *
 * A fresh {@link Sampler} on a cold update has no previous counters, so the
 * headline shows the byte totals since boot instead of a made-up rate.
 */
public class SysbarWidget extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "io.github.devm75.sysbarmobile.action.WIDGET_REFRESH";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        update(context, manager, appWidgetIds);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            update(context, manager,
                    manager.getAppWidgetIds(new ComponentName(context, SysbarWidget.class)));
        }
    }

    /** Called by the service every few seconds and on start/stop. */
    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, SysbarWidget.class));
        if (ids.length > 0) {
            update(context, manager, ids);
        }
    }

    private static void update(Context context, AppWidgetManager manager, int[] ids) {
        if (ids == null || ids.length == 0) {
            return;
        }
        Snapshot snapshot = new Sampler(context).sample();
        String label = snapshot.rxBps < 0
                ? "Σ ↓ " + Snapshot.humanBytes(snapshot.rxTotal)
                + "  ↑ " + Snapshot.humanBytes(snapshot.txTotal)
                : snapshot.label();
        String status = context.getString(
                MonitorService.isRunning() ? R.string.status_running : R.string.status_stopped);

        PendingIntent refresh = PendingIntent.getBroadcast(
                context, 0,
                new Intent(context, SysbarWidget.class).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_sysbar);
            views.setTextViewText(R.id.widget_label, label);
            views.setTextViewText(R.id.widget_body, snapshot.widgetBody());
            views.setTextViewText(R.id.widget_status, status);
            views.setOnClickPendingIntent(R.id.widget_title, refresh);
            views.setOnClickPendingIntent(R.id.widget_label, refresh);
            views.setOnClickPendingIntent(R.id.widget_body, refresh);
            manager.updateAppWidget(id, views);
        }
    }
}
