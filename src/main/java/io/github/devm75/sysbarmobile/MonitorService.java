package io.github.devm75.sysbarmobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * The Android equivalent of the always-on top-bar label: a foreground service
 * whose notification is updated with the live metrics, and which also refreshes
 * the home-screen widget. Sampling runs once per second; the notification text
 * is refreshed every 2 s and the widget every 5 s to keep the battery cost low.
 */
public class MonitorService extends Service {

    public static final String PREF_START_ON_BOOT = "start_on_boot";
    public static final String ACTION_STOP = "io.github.devm75.sysbarmobile.action.STOP";

    private static final String CHANNEL_ID = "monitor";
    private static final int NOTIFICATION_ID = 4242;
    private static final long TICK_MS = 1000L;

    private static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Sampler sampler;
    private int ticks;

    public static boolean isRunning() {
        return running;
    }

    public static void start(Context context) {
        Intent intent = new Intent(context, MonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, MonitorService.class));
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            Snapshot snapshot = sampler.sample();
            ticks++;
            if (ticks % 2 == 0) {
                NotificationManager manager =
                        (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) {
                    manager.notify(NOTIFICATION_ID, buildNotification(snapshot));
                }
            }
            if (ticks % 5 == 0) {
                SysbarWidget.updateAll(MonitorService.this);
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sampler = new Sampler(this);
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification(sampler.sample()));
        running = true;
        handler.post(ticker);
        SysbarWidget.updateAll(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        SysbarWidget.updateAll(this);
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notif_channel_description));
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(Snapshot snapshot) {
        PendingIntent content = PendingIntent.getActivity(
                this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent stop = PendingIntent.getService(
                this, 1,
                new Intent(this, MonitorService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setSmallIcon(R.drawable.ic_sysbar)
                .setContentTitle(snapshot.label())
                .setContentText(snapshot.widgetBody().replace('\n', ' '))
                .setStyle(new Notification.BigTextStyle().bigText(snapshot.summary()))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(content)
                .addAction(0, getString(R.string.notif_action_stop), stop);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setPriority(Notification.PRIORITY_LOW);
        }
        return builder.build();
    }
}
