package io.github.devm75.sysbarmobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dashboard. Phone portrait shows one column of cards, tablets (w600dp) two and
 * big tablets (w840dp) three - pure resource qualifiers, no extra layouts.
 * The activity samples once per second while it is visible; the optional
 * foreground service keeps sampling with the screen off.
 */
public class MainActivity extends Activity {

    private static final int REQUEST_DETAILS = 41;
    private static final long TICK_MS = 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private Sampler sampler;
    private TextView labelView;
    private TextView statusView;
    private TextView footnoteView;
    private Button serviceButton;
    private Button iconButton;
    private Button overlayButton;
    private CheckBox bootCheck;

    private Card networkCard;
    private Card memoryCard;
    private Card cpuCard;
    private Card powerCard;
    private Card signalCard;
    private Card storageCard;
    private Card deviceCard;

    private Snapshot last;
    private boolean ticking;

    /** A card plus the value views of its rows, in declaration order. */
    private static final class Card {
        private final TextView[] values;

        Card(int rows) {
            values = new TextView[rows];
        }

        void text(int row, String text) {
            if (row >= 0 && row < values.length && values[row] != null) {
                values[row].setText(text);
            }
        }

        void color(int row, int color) {
            if (row >= 0 && row < values.length && values[row] != null) {
                values[row].setTextColor(color);
            }
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!ticking) {
                return;
            }
            render(sampler.sample());
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("sysbar", MODE_PRIVATE);
        sampler = new Sampler(this);

        labelView = (TextView) findViewById(R.id.label_line);
        statusView = (TextView) findViewById(R.id.status);
        footnoteView = (TextView) findViewById(R.id.footnote);
        serviceButton = (Button) findViewById(R.id.btn_service);
        bootCheck = (CheckBox) findViewById(R.id.chk_boot);

        GridLayout grid = (GridLayout) findViewById(R.id.grid);
        networkCard = addCard(grid, R.string.card_network,
                R.string.row_download, R.string.row_upload, R.string.row_link, R.string.row_ip);
        memoryCard = addCard(grid, R.string.card_memory,
                R.string.row_used, R.string.row_available, R.string.row_total);
        cpuCard = addCard(grid, R.string.card_cpu,
                R.string.row_load, R.string.row_temperature, R.string.row_frequency, R.string.row_gpu);
        powerCard = addCard(grid, R.string.card_power,
                R.string.row_level, R.string.row_draw, R.string.row_temperature,
                R.string.row_capacity, R.string.row_state);
        signalCard = addCard(grid, R.string.card_signal,
                R.string.row_mobile, R.string.row_technology, R.string.row_carrier,
                R.string.row_wifi, R.string.row_wifi_link);
        storageCard = addCard(grid, R.string.card_storage,
                R.string.row_data_used, R.string.row_data_free, R.string.row_shared_used);
        deviceCard = addCard(grid, R.string.card_device,
                R.string.row_uptime, R.string.row_model, R.string.row_android);

        serviceButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MonitorService.isRunning()) {
                    MonitorService.stop(MainActivity.this);
                } else {
                    startMonitor();
                }
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        updateServiceUi();
                    }
                }, 300);
            }
        });

        findViewById(R.id.btn_details).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestDetails();
            }
        });

        // HyperOS / OxygenOS kill background services unless the app is exempt.
        findViewById(R.id.btn_battery).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBatterySettings();
            }
        });

        findViewById(R.id.btn_copy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyReport();
            }
        });

        iconButton = (Button) findViewById(R.id.btn_icon);
        overlayButton = (Button) findViewById(R.id.btn_overlay);

        iconButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cycleIconMode();
            }
        });

        overlayButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOverlay();
            }
        });

        bootCheck.setChecked(prefs.getBoolean(MonitorService.PREF_START_ON_BOOT, false));
        bootCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prefs.edit().putBoolean(MonitorService.PREF_START_ON_BOOT, isChecked).apply();
            }
        });

        if (!prefs.getBoolean("asked_permissions", false)) {
            prefs.edit().putBoolean("asked_permissions", true).apply();
            new AlertDialog.Builder(this)
                    .setTitle(R.string.perm_dialog_title)
                    .setMessage(R.string.perm_dialog_message)
                    .setPositiveButton(R.string.perm_dialog_ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            requestDetails();
                        }
                    })
                    .setNegativeButton(R.string.perm_dialog_later, null)
                    .show();
        }
    }

    /** Inflates one card, wires up its rows and adds it to the responsive grid. */
    private Card addCard(GridLayout grid, int titleRes, int... rowTitles) {
        View cardView = getLayoutInflater().inflate(R.layout.card_metric, grid, false);
        ((TextView) cardView.findViewById(R.id.card_title)).setText(titleRes);
        LinearLayout body = (LinearLayout) cardView.findViewById(R.id.card_body);

        Card card = new Card(rowTitles.length);
        for (int i = 0; i < rowTitles.length; i++) {
            View rowView = getLayoutInflater().inflate(R.layout.row_metric, body, false);
            ((TextView) rowView.findViewById(R.id.row_label)).setText(rowTitles[i]);
            body.addView(rowView);
            card.values[i] = (TextView) rowView.findViewById(R.id.row_value);
        }

        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = 0;                                   // share the row evenly
        params.height = GridLayout.LayoutParams.WRAP_CONTENT;
        params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        int gap = (int) getResources().getDimension(R.dimen.card_gap);
        params.setMargins(gap, gap, gap, gap);
        grid.addView(cardView, params);
        return card;
    }

    private void render(Snapshot s) {
        last = s;
        labelView.setText(s.label());
        updateServiceUi();

        int text = getColor(R.color.text);
        int warn = getColor(R.color.warn);
        int danger = getColor(R.color.danger);

        // Network
        networkCard.text(0, Snapshot.rate(s.rxBps));
        networkCard.text(1, Snapshot.rate(s.txBps));
        networkCard.text(2, s.transport);
        networkCard.text(3, s.ip);

        // Memory
        memoryCard.text(0, s.memUsed < 0 ? "N/A"
                : Snapshot.humanBytes(s.memUsed) + "  (" + Snapshot.pctOf(s.memUsed, s.memTotal) + ")");
        memoryCard.color(0, s.memTotal > 0 && s.memUsed * 100 / s.memTotal > 90 ? warn : text);
        memoryCard.text(1, s.memUsed < 0 ? "N/A" : Snapshot.humanBytes(s.memTotal - s.memUsed));
        memoryCard.text(2, Snapshot.humanBytes(s.memTotal));

        // CPU / GPU
        cpuCard.text(0, Snapshot.pct(s.cpuPercent));
        cpuCard.color(0, s.cpuPercent >= 90 ? warn : text);
        cpuCard.text(1, Snapshot.celsius(s.cpuTempC));
        cpuCard.color(1, !Double.isNaN(s.cpuTempC) && s.cpuTempC >= 75 ? warn : text);
        cpuCard.text(2, s.cpuMhz > 0
                ? String.format(Locale.US, "%.2f / %.2f GHz", s.cpuMhz / 1000.0, s.cpuMaxMhz / 1000.0)
                : "N/A");
        cpuCard.text(3, Double.isNaN(s.gpuPercent) ? "N/A" : Math.round(s.gpuPercent) + "%");

        // Power
        powerCard.text(0, Snapshot.pct(s.batteryLevel));
        powerCard.color(0, s.batteryLevel >= 0 && s.batteryLevel < 15 ? danger : text);
        powerCard.text(1, Snapshot.watts(s.batteryWatts));
        powerCard.text(2, Snapshot.celsius(s.batteryTempC));
        powerCard.text(3, s.batteryMah > 0 ? s.batteryMah + " mAh" : "N/A");
        powerCard.text(4, s.batteryState);

        // Signal
        signalCard.text(0, !s.cellKnown ? "N/A"
                : (s.cellDbmKnown ? Snapshot.dbm(s.cellDbm) + "  " : "") + Snapshot.bars(s.cellLevel));
        signalCard.text(1, s.cellTech);
        signalCard.text(2, s.carrier);
        signalCard.text(3, s.wifiKnown
                ? Snapshot.dbm(s.wifiRssi) + "  " + Snapshot.bars(s.wifiLevel) : "N/A");
        signalCard.text(4, s.wifiKnown ? wifiLink(s) : "N/A");

        // Storage
        storageCard.text(0, s.diskUsed < 0 ? "N/A"
                : Snapshot.humanBytes(s.diskUsed) + " / " + Snapshot.humanBytes(s.diskTotal)
                + "  (" + Snapshot.pctOf(s.diskUsed, s.diskTotal) + ")");
        storageCard.color(0, s.diskTotal > 0 && s.diskUsed * 100 / s.diskTotal > 90 ? warn : text);
        storageCard.text(1, s.diskUsed < 0 ? "N/A" : Snapshot.humanBytes(s.diskTotal - s.diskUsed));
        storageCard.text(2, s.sharedUsed < 0 ? "N/A"
                : Snapshot.humanBytes(s.sharedUsed) + " / " + Snapshot.humanBytes(s.sharedTotal));

        // Device
        deviceCard.text(0, Snapshot.uptime(s.uptimeSec));
        deviceCard.text(1, s.model);
        deviceCard.text(2, s.android);

        footnoteView.setText(s.hints == null || s.hints.length() == 0
                ? getString(R.string.footnote)
                : getString(R.string.footnote) + "\n\n" + s.hints.trim());
    }

    private String wifiLink(Snapshot s) {
        StringBuilder b = new StringBuilder();
        if (s.wifiMbps > 0) {
            b.append(s.wifiMbps).append(" Mbps");
        }
        if (s.wifiMhz > 0) {
            if (b.length() > 0) {
                b.append(" · ");
            }
            b.append(s.wifiMhz).append(" MHz");
        }
        if (s.wifiSsid != null && s.wifiSsid.length() > 0 && !"—".equals(s.wifiSsid)) {
            if (b.length() > 0) {
                b.append(" · ");
            }
            b.append(s.wifiSsid);
        }
        return b.length() == 0 ? "connected" : b.toString();
    }

    /**
     * Opens the ROM's "unrestricted battery usage" screen for this app. On
     * HyperOS / MIUI the extra *Autostart* toggle lives in the same area - that
     * is what decides whether BootReceiver may start the monitor after a reboot.
     */
    private void openBatterySettings() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null && power.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, R.string.toast_battery_ok, Toast.LENGTH_SHORT).show();
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            return;
        } catch (Throwable ignored) {
            // fall through to the list of apps
        }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // fall through to the app info screen
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) {
            Toast.makeText(this, R.string.toast_no_settings, Toast.LENGTH_SHORT).show();
        }
    }

    /** Copies the full reading plus device and permission state to the clipboard. */
    private void copyReport() {
        Snapshot s = last != null ? last : sampler.sample();
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        boolean unrestricted = power != null && power.isIgnoringBatteryOptimizations(getPackageName());

        StringBuilder report = new StringBuilder(700);
        report.append("Sysbar Mobile 1.3.0 report\n");
        report.append(s.model).append(" · Android ").append(s.android).append('\n');
        report.append("label: ").append(s.label()).append('\n');
        report.append("monitor: ").append(MonitorService.isRunning() ? "running" : "stopped").append('\n');
        report.append("battery mode: ").append(unrestricted ? "unrestricted" : "optimised").append('\n');
        report.append("status icon: ")
                .append(prefs.getInt(MonitorService.PREF_ICON_MODE, MonitorService.DEFAULT_ICON_MODE))
                .append(" (0=off 1=ram 2=cpu 3=both)").append('\n');
        report.append("notifications enabled: ")
                .append(MonitorService.notificationsEnabled(this)).append('\n');
        report.append("overlay allowed: ").append(OverlayText.canDraw(this)).append('\n');
        report.append("permissions: phone-state=").append(granted(Manifest.permission.READ_PHONE_STATE))
                .append(" location=").append(granted(Manifest.permission.ACCESS_FINE_LOCATION))
                .append(" notifications=")
                .append(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                        || granted(Manifest.permission.POST_NOTIFICATIONS))
                .append('\n');
        report.append('\n').append(s.summary());

        ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("Sysbar report", report.toString()));
            Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
        }
    }

    /** Cycles the status-bar icon: off -> RAM -> CPU -> RAM+CPU -> off. */
    private void cycleIconMode() {
        int current = prefs.getInt(MonitorService.PREF_ICON_MODE, MonitorService.DEFAULT_ICON_MODE);
        prefs.edit().putInt(MonitorService.PREF_ICON_MODE, StatusIcon.next(current)).apply();
        updateDisplayButtons();
        MonitorService.refresh(this);
    }

    /** Shows/hides the floating text pill, asking for the overlay grant once. */
    private void toggleOverlay() {
        boolean wanted = !prefs.getBoolean(MonitorService.PREF_OVERLAY, false);

        if (wanted && !OverlayText.canDraw(this)) {
            prefs.edit().putBoolean(MonitorService.PREF_OVERLAY, true).apply();
            updateDisplayButtons();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
                // some ROMs hide that screen; the toast below still explains it
            }
            Toast.makeText(this, R.string.toast_grant_overlay, Toast.LENGTH_LONG).show();
            return;
        }

        prefs.edit().putBoolean(MonitorService.PREF_OVERLAY, wanted).apply();
        updateDisplayButtons();

        if (!MonitorService.isRunning()) {
            Toast.makeText(this, R.string.toast_start_monitor, Toast.LENGTH_LONG).show();
        } else {
            MonitorService.refresh(this);
        }
    }

    private void updateDisplayButtons() {
        if (iconButton == null || overlayButton == null) {
            return;
        }

        int mode = StatusIcon.clamp(
                prefs.getInt(MonitorService.PREF_ICON_MODE, MonitorService.DEFAULT_ICON_MODE));
        String modeLabel;
        if (mode == StatusIcon.MODE_RAM) {
            modeLabel = getString(R.string.icon_mode_ram);
        } else if (mode == StatusIcon.MODE_CPU) {
            modeLabel = getString(R.string.icon_mode_cpu);
        } else if (mode == StatusIcon.MODE_BOTH) {
            modeLabel = getString(R.string.icon_mode_both);
        } else {
            modeLabel = getString(R.string.icon_mode_off);
        }
        iconButton.setText(getString(R.string.action_icon) + ": " + modeLabel);

        boolean overlay = prefs.getBoolean(MonitorService.PREF_OVERLAY, false)
                && OverlayText.canDraw(this);
        overlayButton.setText(getString(R.string.action_overlay) + ": "
                + getString(overlay ? R.string.overlay_on : R.string.overlay_off));
    }

    private void updateServiceUi() {
        boolean running = MonitorService.isRunning();
        serviceButton.setText(running ? R.string.action_stop : R.string.action_start);

        if (!running) {
            statusView.setText(R.string.status_stopped);
            statusView.setTextColor(getColor(R.color.muted));
            return;
        }

        /* Without the notification there is no status-bar icon at all, so say so
         * instead of pretending everything is fine. */
        boolean visible = MonitorService.notificationsEnabled(this);
        statusView.setText(visible ? R.string.status_running : R.string.status_blocked);
        statusView.setTextColor(getColor(visible ? R.color.accent : R.color.danger));
    }

    /** Starts the monitor, making sure the notification (and its icon) can show. */
    private void startMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            Toast.makeText(this, R.string.toast_notifications_needed, Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_DETAILS);
        } else if (!MonitorService.notificationsEnabled(this)) {
            Toast.makeText(this, R.string.toast_notifications_blocked, Toast.LENGTH_LONG).show();
            openNotificationSettings();
        }
        MonitorService.start(this);
    }

    private void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Throwable ignored) {
            // ROM without that screen
        }
    }

    /** Asks for the optional permissions; every metric degrades to N/A without them. */
    private void requestDetails() {
        List<String> wanted = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!granted(Manifest.permission.READ_PHONE_STATE)) {
            wanted.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            wanted.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (wanted.isEmpty()) {
            Toast.makeText(this, R.string.status_running, Toast.LENGTH_SHORT).show();
            render(sampler.sample());
            return;
        }
        requestPermissions(wanted.toArray(new String[0]), REQUEST_DETAILS);
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_DETAILS) {
            int granted = 0;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    granted++;
                }
            }
            String message = granted + "/" + grantResults.length + " permissions granted";
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            render(sampler.sample());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateDisplayButtons();
        if (prefs.getBoolean(MonitorService.PREF_OVERLAY, false)
                && OverlayText.canDraw(this) && MonitorService.isRunning()) {
            MonitorService.refresh(this);      /* permission may have just been granted */
        }
        ticking = true;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        ticking = false;
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
