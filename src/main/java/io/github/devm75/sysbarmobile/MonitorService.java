package io.github.devm75.sysbarmobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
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
    public static final String PREF_ICON_MODE = "status_icon_mode";
    public static final String PREF_OVERLAY = "overlay_text";
    public static final String ACTION_STOP = "io.github.devm75.sysbarmobile.action.STOP";
    public static final String ACTION_REFRESH = "io.github.devm75.sysbarmobile.action.REFRESH";

    private static final String CHANNEL_ID = "monitor";
    private static final int NOTIFICATION_ID = 4242;
    private static final long TICK_MS = 1000L;

    /** Digits, not gauges: at ~18 dp the gauges read as two meaningless bars. */
    public static final int DEFAULT_ICON_MODE = StatusIcon.MODE_RAM;

    private static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Sampler sampler;
    private OverlayText overlay;
    private int iconMode = DEFAULT_ICON_MODE;
    private boolean overlayWanted;
    private Snapshot latest;
    private int ticks;

    public static boolean isRunning() {
        return running;
    }

    /**
     * TRUE when this app may actually show its notification - and therefore its
     * status-bar icon. On Android 13+ a denied POST_NOTIFICATIONS permission
     * hides the whole foreground notification, which is invisible from inside
     * the service, so the dashboard checks this explicitly.
     */
    public static boolean notificationsEnabled(Context context) {
        try {
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null || !manager.areNotificationsEnabled()) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
                if (channel != null
                        && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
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

    /** Re-read the display preferences after the dashboard changed them. */
    public static void refresh(Context context) {
        if (!running) {
            return;
        }
        Intent intent = new Intent(context, MonitorService.class);
        intent.setAction(ACTION_REFRESH);
        context.startService(intent);
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            Snapshot snapshot = sampler.sample();
            latest = snapshot;
            ticks++;
            if (overlay != null && overlay.isShown()) {
                overlay.update(snapshot.label());
            }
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
        overlay = new OverlayText(this);
        readPrefs();
        createChannel();

        latest = sampler.sample();
        startForeground(NOTIFICATION_ID, buildNotification(latest));
        running = true;

        applyOverlay();
        handler.post(ticker);
        SysbarWidget.updateAll(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_REFRESH.equals(action)) {
            readPrefs();
            applyOverlay();
            if (latest != null) {
                NotificationManager manager =
                        (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) {
                    manager.notify(NOTIFICATION_ID, buildNotification(latest));
                }
            }
        }

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (overlay != null) {
            overlay.hide();
        }
        SysbarWidget.updateAll(this);
        super.onDestroy();
    }

    /** Display preferences live in the same SharedPreferences as the dashboard. */
    private void readPrefs() {
        SharedPreferences prefs = getSharedPreferences("sysbar", MODE_PRIVATE);
        iconMode = StatusIcon.clamp(prefs.getInt(PREF_ICON_MODE, DEFAULT_ICON_MODE));
        overlayWanted = prefs.getBoolean(PREF_OVERLAY, false);
    }

    private void applyOverlay() {
        if (overlay == null) {
            return;
        }
        if (!overlayWanted || !OverlayText.canDraw(this)) {
            overlay.hide();
            return;
        }
        if (!overlay.show(latest != null ? latest.label() : "")) {
            overlayWanted = false;      /* ROM refused the window */
        }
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

        /* The status bar only has room for this icon: RAM/CPU digits or gauges,
         * rendered at run time (Android does not allow text up there). */
        Icon statusIcon = StatusIcon.build(this, iconMode,
                snapshot.memoryPercent(), snapshot.cpuPercent);
        if (statusIcon != null) {
            builder.setSmallIcon(statusIcon);
        } else {
            builder.setSmallIcon(R.drawable.ic_sysbar);
        }

        builder.setContentTitle(snapshot.headline())
                .setContentText(snapshot.secondary())
                .setSubText(getString(R.string.notif_title))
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
