package io.github.devm75.sysbarmobile;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.telephony.CellSignalStrength;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Reads every metric once and returns a {@link Snapshot}.
 *
 * Nothing here is allowed to throw: each source is wrapped so a missing sensor,
 * a denied permission or a locked-down sysfs file simply leaves the field at its
 * "unknown" value. The desktop app behaves the same way (N/A instead of a crash).
 *
 * One Sampler instance keeps the previous network and CPU counters, so rates are
 * deltas between two calls to {@link #sample()} - call it about once per second.
 */
public final class Sampler {

    private final Context ctx;
    private final ActivityManager am;
    private final ConnectivityManager cm;
    private final TelephonyManager tm;
    private final WifiManager wm;
    private final BatteryManager bm;

    private long lastRx = -1;
    private long lastTx = -1;
    private long lastNetAt = 0;
    private long lastCpuBusy = -1;
    private long lastCpuTotal = -1;

    private static final File THERMAL_DIR = new File("/sys/class/thermal");
    private static final File CPU_DIR = new File("/sys/devices/system/cpu");

    public Sampler(Context context) {
        ctx = context.getApplicationContext();
        am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
    }

    /** Take one sample of everything. */
    public Snapshot sample() {
        Snapshot s = new Snapshot();
        StringBuilder hints = new StringBuilder();

        network(s, hints);
        memory(s);
        storage(s);
        cpu(s, hints);
        gpu(s);
        battery(s);
        cell(s, hints);
        wifi(s, hints);
        device(s);

        s.hints = hints.toString();
        return s;
    }

    private void device(Snapshot s) {
        s.uptimeSec = SystemClock.elapsedRealtime() / 1000L;
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        if (manufacturer.length() > 0 && !model.toLowerCase(Locale.US).startsWith(manufacturer.toLowerCase(Locale.US))) {
            s.model = capitalize(manufacturer) + " " + model;
        } else {
            s.model = capitalize(model);
        }
        s.android = Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
    }

    private static String capitalize(String value) {
        if (value == null || value.length() == 0) {
            return "—";
        }
        return value.substring(0, 1).toUpperCase(Locale.US) + value.substring(1);
    }

    // =====================================================================
    // network
    // =====================================================================

    private void network(Snapshot s, StringBuilder hints) {
        long rx = -1;
        long tx = -1;
        try {
            rx = TrafficStats.getTotalRxBytes();
            tx = TrafficStats.getTotalTxBytes();
        } catch (Throwable ignored) {
            // fall through to /proc/net/dev
        }
        if (rx <= 0 || tx <= 0 || rx == TrafficStats.UNSUPPORTED || tx == TrafficStats.UNSUPPORTED) {
            long[] proc = readProcNetDev();
            if (proc != null) {
                rx = proc[0];
                tx = proc[1];
            }
        }

        s.rxTotal = rx;
        s.txTotal = tx;

        long now = SystemClock.elapsedRealtime();
        if (lastRx >= 0 && lastTx >= 0 && rx >= 0 && tx >= 0 && now > lastNetAt) {
            double dt = (now - lastNetAt) / 1000.0;
            // A gap longer than 5 s (screen off, widget refresh, cold start) would
            // average the counters over minutes, so report "unknown" and let the
            // UI fall back to the totals since boot.
            if (dt <= 5.0) {
                long dRx = rx - lastRx;
                long dTx = tx - lastTx;
                // a counter reset must never produce a negative rate
                s.rxBps = dRx < 0 ? 0 : Math.round(dRx / dt);
                s.txBps = dTx < 0 ? 0 : Math.round(dTx / dt);
            }
        }
        if (rx >= 0 && tx >= 0) {
            lastRx = rx;
            lastTx = tx;
            lastNetAt = now;
        } else {
            hints.append("network counters unreadable\n");
        }

        transportAndIp(s);
    }

    /** Sum rx_bytes / tx_bytes over all interfaces except loopback. */
    private static long[] readProcNetDev() {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader("/proc/net/dev"));
            long rx = 0;
            long tx = 0;
            boolean any = false;
            String line;
            int index = 0;
            while ((line = reader.readLine()) != null) {
                index++;
                if (index <= 2) {
                    continue;   // two header lines
                }
                int colon = line.indexOf(':');
                if (colon < 0) {
                    continue;
                }
                String iface = line.substring(0, colon).trim();
                if (iface.equals("lo")) {
                    continue;
                }
                String[] parts = line.substring(colon + 1).trim().split("\\s+");
                if (parts.length < 9) {
                    continue;
                }
                try {
                    rx += Long.parseLong(parts[0]);     // rx_bytes
                    tx += Long.parseLong(parts[8]);     // tx_bytes
                    any = true;
                } catch (NumberFormatException ignored) {
                    // skip malformed row
                }
            }
            return any ? new long[]{rx, tx} : null;
        } catch (Throwable t) {
            return null;
        } finally {
            closeQuietly(reader);
        }
    }

    private void transportAndIp(Snapshot s) {
        String transport = "offline";
        try {
            Network network = cm.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    transport = "Wi-Fi";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    transport = "Mobile";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    transport = "Ethernet";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    transport = "VPN";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) {
                    transport = "Bluetooth";
                } else {
                    transport = "online";
                }
            }
        } catch (Throwable ignored) {
            transport = "unknown";
        }
        s.transport = transport;
        s.ip = localIpv4();
    }

    /** First usable IPv4 address, preferring wlan/eth over the cellular interface. */
    private static String localIpv4() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            String preferred = null;
            String other = null;
            for (NetworkInterface ni : interfaces) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName();
                String address = null;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                        address = a.getHostAddress();
                        break;
                    }
                }
                if (address == null) {
                    continue;
                }
                if (name.startsWith("wlan") || name.startsWith("eth")) {
                    if (preferred == null) {
                        preferred = address;
                    }
                } else if (other == null) {
                    other = address;
                }
            }
            if (preferred != null) {
                return preferred;
            }
            return other != null ? other : "—";
        } catch (Throwable t) {
            return "—";
        }
    }

    // =====================================================================
    // memory + storage
    // =====================================================================

    private void memory(Snapshot s) {
        try {
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            s.memTotal = info.totalMem;
            s.memUsed = info.totalMem - info.availMem;
        } catch (Throwable ignored) {
            // leave unknown
        }
    }

    private void storage(Snapshot s) {
        try {
            File data = Environment.getDataDirectory();
            StatFs stat = new StatFs(data.getAbsolutePath());
            s.diskTotal = stat.getTotalBytes();
            s.diskUsed = s.diskTotal - stat.getAvailableBytes();
        } catch (Throwable ignored) {
            // leave unknown
        }
        try {
            File shared = Environment.getExternalStorageDirectory();
            if (shared != null) {
                StatFs stat = new StatFs(shared.getAbsolutePath());
                s.sharedTotal = stat.getTotalBytes();
                s.sharedUsed = s.sharedTotal - stat.getAvailableBytes();
            }
        } catch (Throwable ignored) {
            // no shared storage / not mounted
        }
    }

    // =====================================================================
    // cpu
    // =====================================================================

    private void cpu(Snapshot s, StringBuilder hints) {
        long[] times = readCpuTimes();
        if (times != null) {
            if (lastCpuBusy >= 0 && times[1] > lastCpuTotal) {
                double busy = times[0] - lastCpuBusy;
                double total = times[1] - lastCpuTotal;
                if (total > 0) {
                    s.cpuPercent = (int) Math.max(0, Math.min(100, Math.round(busy * 100.0 / total)));
                }
            }
            lastCpuBusy = times[0];
            lastCpuTotal = times[1];
        } else {
            hints.append("/proc/stat unreadable\n");
        }

        s.cpuTempC = cpuTempC();
        int[] freq = cpuFreqKhz();
        if (freq != null) {
            s.cpuMhz = freq[0] / 1000;
            s.cpuMaxMhz = freq[1] / 1000;
        }
    }

    /** @return {busy, total} jiffies of the aggregate "cpu" line, or null. */
    private static long[] readCpuTimes() {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader("/proc/stat"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("cpu ")) {
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 5) {
                    return null;
                }
                long total = 0;
                long idle = 0;
                for (int i = 1; i < parts.length && i <= 8; i++) {
                    long value = Long.parseLong(parts[i]);
                    total += value;
                    if (i == 4 || i == 5) {          // idle + iowait
                        idle += value;
                    }
                }
                if (total <= 0) {
                    return null;
                }
                return new long[]{total - idle, total};
            }
            return null;
        } catch (Throwable t) {
            return null;
        } finally {
            closeQuietly(reader);
        }
    }

    /** Hottest CPU/SOC thermal zone, or NaN. Many devices restrict this via SELinux. */
    private static double cpuTempC() {
        File[] zones = THERMAL_DIR.listFiles();
        if (zones == null) {
            return Double.NaN;
        }
        double hottest = Double.NaN;
        for (File zone : zones) {
            String type = readFirstLine(new File(zone, "type"));
            if (type == null) {
                continue;
            }
            String lower = type.toLowerCase(Locale.US);
            boolean cpuZone = lower.contains("cpu") || lower.contains("soc") || lower.contains("tsens")
                    || lower.contains("apc") || lower.contains("cluster") || lower.contains("core")
                    || lower.contains("mtktscpu") || lower.contains("silver") || lower.contains("gold");
            boolean otherZone = lower.contains("battery") || lower.contains("chg") || lower.contains("charger")
                    || lower.contains("usb") || lower.contains("xo") || lower.contains("quiet")
                    || lower.contains("skin") || lower.contains("pa");
            if (!cpuZone || otherZone) {
                continue;
            }
            double value = parseTemp(zone);
            if (!Double.isNaN(value) && (Double.isNaN(hottest) || value > hottest)) {
                hottest = value;
            }
        }
        return hottest;
    }

    private static double parseTemp(File zone) {
        String raw = readFirstLine(new File(zone, "temp"));
        if (raw == null) {
            return Double.NaN;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            if (Math.abs(value) > 1000) {
                value /= 1000.0;            // millidegrees
            }
            if (value < 1.0 || value > 150.0) {
                return Double.NaN;
            }
            return value;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** @return {current max kHz, hardware max kHz} or null. */
    private static int[] cpuFreqKhz() {
        int current = 0;
        int max = 0;
        for (int cpu = 0; cpu < 16; cpu++) {
            File dir = new File(CPU_DIR, "cpu" + cpu + "/cpufreq");
            if (!dir.isDirectory()) {
                continue;
            }
            current = Math.max(current, readInt(new File(dir, "scaling_cur_freq")));
            max = Math.max(max, readInt(new File(dir, "scaling_max_freq")));
            max = Math.max(max, readInt(new File(dir, "cpuinfo_max_freq")));
        }
        if (current <= 0) {
            return null;
        }
        return new int[]{current, max};
    }

    // =====================================================================
    // gpu - Android has no public GPU utilisation API; sysfs is vendor
    // specific and often blocked by SELinux, so this is usually N/A.
    // =====================================================================

    private void gpu(Snapshot s) {
        Double percent = readPercentFile("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        if (percent == null) {
            percent = readPercentFile("/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load");
        }
        if (percent == null) {
            percent = readPercentFile("/sys/kernel/gpu/gpu_busy_percentage");
        }
        if (percent == null) {
            percent = readPercentFile("/sys/class/devfreq/gpufreq/load");
        }
        if (percent == null) {
            percent = readBusyPair("/sys/class/kgsl/kgsl-3d0/gpubusy");
        }
        s.gpuPercent = percent == null ? Double.NaN : percent;
    }

    private static Double readPercentFile(String path) {
        String raw = readFirstLine(new File(path));
        if (raw == null) {
            return null;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            if (value >= 0 && value <= 100) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // some kernels write "12 3456" pairs; handled by readBusyPair
        }
        return null;
    }

    /** Adreno exports "busy total" counters; turn them into a percentage. */
    private static Double readBusyPair(String path) {
        String raw = readFirstLine(new File(path));
        if (raw == null) {
            return null;
        }
        String[] parts = raw.trim().split("\\s+");
        if (parts.length < 2) {
            return null;
        }
        try {
            double busy = Double.parseDouble(parts[0]);
            double total = Double.parseDouble(parts[1]);
            if (total > 0) {
                return Math.max(0, Math.min(100, busy * 100.0 / total));
            }
        } catch (NumberFormatException ignored) {
            // unreadable
        }
        return null;
    }

    // =====================================================================
    // battery / power
    // =====================================================================

    private void battery(Snapshot s) {
        Intent status = null;
        try {
            status = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable ignored) {
            // no battery service (rare)
        }

        int voltageMv = -1;
        if (status != null) {
            int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) {
                s.batteryLevel = Math.round(level * 100f / scale);
            }
            voltageMv = status.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            int tenths = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (tenths != Integer.MIN_VALUE) {
                s.batteryTempC = tenths / 10.0;
            }
            s.batteryState = batteryState(
                    status.getIntExtra(BatteryManager.EXTRA_STATUS, -1),
                    status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0));
        }

        int microAmps = 0;
        try {
            microAmps = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        } catch (Throwable ignored) {
            // not every device exposes current_now
        }
        if (microAmps != 0 && voltageMv > 0) {
            double watts = Math.abs((double) microAmps * voltageMv) / 1.0e9;
            if (watts > 250.0) {
                watts /= 1000.0;    // a few OEMs report mA instead of uA
            }
            if (watts >= 0.01 && watts <= 250.0) {
                s.batteryWatts = watts;
            }
        }

        try {
            int chargeCounter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            if (chargeCounter > 0) {
                s.batteryMah = Math.round(chargeCounter / 1000f);
            }
        } catch (Throwable ignored) {
            // optional
        }
    }

    private static String batteryState(int status, int plugged) {
        String state;
        if (status == BatteryManager.BATTERY_STATUS_CHARGING) {
            state = "charging";
        } else if (status == BatteryManager.BATTERY_STATUS_DISCHARGING) {
            state = "discharging";
        } else if (status == BatteryManager.BATTERY_STATUS_FULL) {
            state = "full";
        } else if (status == BatteryManager.BATTERY_STATUS_NOT_CHARGING) {
            state = "idle";
        } else {
            state = "—";
        }
        if (plugged == BatteryManager.BATTERY_PLUGGED_USB) {
            state += " (USB)";
        } else if (plugged == BatteryManager.BATTERY_PLUGGED_AC) {
            state += " (AC)";
        } else if (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS) {
            state += " (wireless)";
        }
        return state;
    }

    // =====================================================================
    // signal: mobile (dBm / bars / technology / carrier) and Wi-Fi (RSSI)
    // =====================================================================

    private void cell(Snapshot s, StringBuilder hints) {
        if (tm == null) {
            hints.append("no telephony radio\n");
            return;
        }
        String carrier = null;
        try {
            carrier = tm.getNetworkOperatorName();
        } catch (Throwable ignored) {
            // carrier name is optional
        }
        s.carrier = (carrier == null || carrier.trim().length() == 0) ? "no SIM" : carrier.trim();

        try {
            s.cellTech = technologyName(tm.getDataNetworkType());
        } catch (SecurityException e) {
            s.cellTech = "—";
            hints.append("network type needs the phone-state permission\n");
        } catch (Throwable ignored) {
            s.cellTech = "—";
        }

        try {
            SignalStrength strength = tm.getSignalStrength();
            if (strength == null) {
                hints.append("no signal reading\n");
                return;
            }
            // getLevel() is public since API 23 - bars always work with phone state.
            int level = strength.getLevel();
            int dbm = Integer.MAX_VALUE;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                List<CellSignalStrength> strengths = strength.getCellSignalStrengths();
                if (strengths != null) {
                    for (CellSignalStrength css : strengths) {
                        int candidate = css.getDbm();
                        if (validDbm(candidate) && (dbm == Integer.MAX_VALUE || candidate > dbm)) {
                            dbm = candidate;
                        }
                    }
                }
            }
            if (dbm == Integer.MAX_VALUE) {
                dbm = dbmFromCellInfo();      // public since API 17, needs location
            }

            if (validDbm(dbm)) {
                s.cellKnown = true;
                s.cellDbmKnown = true;
                s.cellDbm = dbm;
                s.cellLevel = level < 0 ? 0 : level;
            } else if (level >= 0) {
                s.cellKnown = true;           // bars only, dBm not exposed here
                s.cellLevel = level;
            } else {
                hints.append("no serving cell (Wi-Fi only or airplane mode)\n");
            }
        } catch (SecurityException e) {
            hints.append("signal strength needs the phone-state permission\n");
        } catch (Throwable ignored) {
            hints.append("signal strength unavailable\n");
        }
    }

    /** Best registered-cell dBm via the public CellInfo API; needs location access. */
    private int dbmFromCellInfo() {
        try {
            List<android.telephony.CellInfo> cells = tm.getAllCellInfo();
            if (cells == null) {
                return Integer.MAX_VALUE;
            }
            int best = Integer.MAX_VALUE;
            for (android.telephony.CellInfo cell : cells) {
                if (cell == null || !cell.isRegistered()) {
                    continue;
                }
                CellSignalStrength css = cell.getCellSignalStrength();
                if (css == null) {
                    continue;
                }
                int dbm = css.getDbm();
                if (validDbm(dbm) && (best == Integer.MAX_VALUE || dbm > best)) {
                    best = dbm;
                }
            }
            return best;
        } catch (SecurityException e) {
            return Integer.MAX_VALUE;         // no location permission
        } catch (Throwable ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static boolean validDbm(int dbm) {
        return dbm < 0 && dbm > -150;
    }

    private void wifi(Snapshot s, StringBuilder hints) {
        if (wm == null) {
            return;
        }
        try {
            WifiInfo info = wm.getConnectionInfo();
            if (info == null) {
                return;
            }
            int rssi = info.getRssi();
            if (rssi < 0 && rssi > -127) {
                s.wifiKnown = true;
                s.wifiRssi = rssi;
                s.wifiLevel = WifiManager.calculateSignalLevel(rssi, 5);
                s.wifiMbps = info.getLinkSpeed();
                s.wifiMhz = info.getFrequency();
                String ssid = info.getSSID();
                if (ssid != null && ssid.length() > 2 && !ssid.contains("unknown")) {
                    s.wifiSsid = ssid.replace("\"", "");
                } else {
                    s.wifiSsid = "—";
                }
            }
        } catch (SecurityException e) {
            hints.append("Wi-Fi details need location permission\n");
        } catch (Throwable ignored) {
            // Wi-Fi off / not connected
        }
    }

    private static String technologyName(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_NR:
                return "5G";
            case TelephonyManager.NETWORK_TYPE_LTE:
                return "LTE";
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
                return "HSPA";
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA:
                return "3G";
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_GSM:
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT:
            case TelephonyManager.NETWORK_TYPE_IDEN:
                return "2G";
            case TelephonyManager.NETWORK_TYPE_IWLAN:
                return "Wi-Fi call";
            default:
                return "—";
        }
    }

    // =====================================================================
    // tiny file helpers - every one of them swallows errors on purpose
    // =====================================================================

    private static String readFirstLine(File file) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(file));
            String line = reader.readLine();
            return line == null ? null : line.trim();
        } catch (Throwable t) {
            return null;
        } finally {
            closeQuietly(reader);
        }
    }

    private static int readInt(File file) {
        String raw = readFirstLine(file);
        if (raw == null) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void closeQuietly(BufferedReader reader) {
        if (reader != null) {
            try {
                reader.close();
            } catch (Throwable ignored) {
                // nothing to do
            }
        }
    }
}
