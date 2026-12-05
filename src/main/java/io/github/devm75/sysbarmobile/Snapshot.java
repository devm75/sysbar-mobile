package io.github.devm75.sysbarmobile;

import java.util.Locale;

/**
 * One sample of every metric. Every field has a defined "unknown" value so the
 * UI can always render something: -1 / NaN / a placeholder string. This mirrors
 * the desktop sysbar-indicator, where a missing source degrades to N/A instead
 * of crashing.
 */
public final class Snapshot {

    /** Same separator as #define SYSBAR_LABEL_SEP on the desktop build. */
    public static final String SEP = "  |  ";

    // --- network ---------------------------------------------------------
    public long rxBps = -1;          // bytes/second, -1 = not measurable yet
    public long txBps = -1;
    public long rxTotal = -1;        // bytes since boot
    public long txTotal = -1;
    public String transport = "—";   // Wi-Fi / Mobile / Ethernet / VPN / offline
    public String ip = "—";

    // --- memory / storage ------------------------------------------------
    public long memUsed = -1;
    public long memTotal = -1;
    public long diskUsed = -1;
    public long diskTotal = -1;
    public long sharedUsed = -1;
    public long sharedTotal = -1;

    // --- cpu / gpu -------------------------------------------------------
    public int cpuPercent = -1;
    public double cpuTempC = Double.NaN;
    public int cpuMhz = -1;
    public int cpuMaxMhz = -1;
    public double gpuPercent = Double.NaN;

    // --- power -----------------------------------------------------------
    public int batteryLevel = -1;
    public double batteryWatts = Double.NaN;
    public double batteryTempC = Double.NaN;
    public int batteryMah = -1;
    public String batteryState = "—";

    // --- signal ----------------------------------------------------------
    public int cellDbm = 0;
    /** False when the platform only exposes bars (level) and no dBm value. */
    public boolean cellDbmKnown = false;
    public int cellLevel = -1;
    public boolean cellKnown = false;
    public String cellTech = "—";
    public String carrier = "—";

    public int wifiRssi = 0;
    public int wifiLevel = -1;
    public int wifiMbps = -1;
    public int wifiMhz = -1;
    public boolean wifiKnown = false;
    public String wifiSsid = "—";

    // --- device ----------------------------------------------------------
    public long uptimeSec = 0;
    public String model = "—";
    public String android = "—";

    /** Human hints about why something shows N/A (permission, SELinux, ...). */
    public String hints = "";

    // =====================================================================
    // formatting helpers
    // =====================================================================

    public static String shortRate(long bps) {
        if (bps < 0) {
            return "--";
        }
        if (bps < 1000) {
            return bps + "B";
        }
        double v = bps / 1000.0;
        String unit = "K";
        if (v >= 1000.0) {
            v /= 1000.0;
            unit = "M";
        }
        if (v >= 1000.0) {
            v /= 1000.0;
            unit = "G";
        }
        if (v >= 10.0) {
            return String.format(Locale.US, "%.0f%s", v, unit);
        }
        return String.format(Locale.US, "%.1f%s", v, unit);
    }

    public static String rate(long bps) {
        if (bps < 0) {
            return "N/A";
        }
        if (bps < 1000) {
            return bps + " B/s";
        }
        return shortRate(bps) + "B/s";
    }

    /** G means GiB (1024^3), the df -h convention used by the desktop app. */
    public static String gib(long bytes) {
        if (bytes < 0) {
            return "N/A";
        }
        return String.format(Locale.US, "%.1f", bytes / 1073741824.0);
    }

    public static String humanBytes(long bytes) {
        if (bytes < 0) {
            return "N/A";
        }
        if (bytes < 1048576L) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1073741824L) {
            return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        }
        if (bytes < 1099511627776L) {
            return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0);
        }
        return String.format(Locale.US, "%.2f TB", bytes / 1099511627776.0);
    }

    public static String pct(int percent) {
        return percent < 0 ? "N/A" : percent + "%";
    }

    public static String pctOf(long used, long total) {
        if (used < 0 || total <= 0) {
            return "N/A";
        }
        return Math.round(used * 100.0 / total) + "%";
    }

    public static String watts(double w) {
        if (Double.isNaN(w) || w < 0) {
            return "N/A";
        }
        return String.format(Locale.US, "%.1f W", w);
    }

    public static String celsius(double c) {
        if (Double.isNaN(c)) {
            return "N/A";
        }
        return String.format(Locale.US, "%.1f °C", c);
    }

    public static String dbm(int value) {
        return value + " dBm";
    }

    /** 0..4 bars as filled / hollow dots. */
    public static String bars(int level) {
        if (level < 0) {
            return "";
        }
        int filled = Math.max(0, Math.min(4, level));
        StringBuilder b = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            b.append(i < filled ? '●' : '○');
        }
        return b.toString();
    }

    public static String uptime(long seconds) {
        if (seconds <= 0) {
            return "N/A";
        }
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        if (d > 0) {
            return d + "d " + h + "h " + m + "m";
        }
        if (h > 0) {
            return h + "h " + m + "m";
        }
        return m + "m";
    }

    /** Memory usage as a percentage, or -1 when unknown (used by the icon). */
    public int memoryPercent() {
        if (memUsed < 0 || memTotal <= 0) {
            return -1;
        }
        return (int) Math.round(memUsed * 100.0 / memTotal);
    }

    /**
     * What fits on one notification line: the two numbers most people want in
     * the status bar area (RAM and CPU), plus the temperature when present.
     */
    public String headline() {
        StringBuilder b = new StringBuilder(48);
        b.append("RAM ").append(memUsed < 0 ? "N/A" : pctOf(memUsed, memTotal));
        b.append(" · CPU ").append(pct(cpuPercent));
        if (!Double.isNaN(cpuTempC)) {
            b.append(' ').append(Math.round(cpuTempC)).append("°C");
        }
        return b.toString();
    }

    /** The remaining metrics, for the second (content) line of the notification. */
    public String secondary() {
        StringBuilder b = new StringBuilder(96);
        b.append("↓ ").append(shortRate(rxBps)).append(" ↑ ").append(shortRate(txBps));
        b.append("  ·  ").append(powerSegment());
        if (diskUsed >= 0 && diskTotal > 0) {
            b.append("  ·  DSK ").append(pctOf(diskUsed, diskTotal));
        }
        if (cellKnown && cellDbmKnown) {
            b.append("  ·  ").append(cellTech).append(' ').append(cellDbm).append("dBm");
        } else if (wifiKnown) {
            b.append("  ·  WiFi ").append(wifiRssi).append("dBm");
        }
        return b.toString();
    }

    // =====================================================================
    // the three rendered forms
    // =====================================================================

    /** The desktop-style one-liner. */
    public String label() {
        StringBuilder b = new StringBuilder(160);
        b.append("↓ ").append(shortRate(rxBps)).append(" ↑ ").append(shortRate(txBps));
        b.append(SEP).append("RAM ");
        if (memUsed < 0 || memTotal <= 0) {
            b.append("N/A");
        } else {
            b.append(gib(memUsed)).append('/').append(gib(memTotal)).append('G');
            b.append(' ').append(pctOf(memUsed, memTotal));
        }
        b.append(SEP).append("CPU ").append(pct(cpuPercent));
        if (!Double.isNaN(cpuTempC)) {
            b.append(' ').append(Math.round(cpuTempC)).append("°C");
        }
        b.append(SEP).append(powerSegment());
        b.append(SEP).append("DSK ");
        if (diskUsed < 0 || diskTotal <= 0) {
            b.append("N/A");
        } else {
            b.append(gib(diskUsed)).append('/').append(gib(diskTotal)).append('G');
            b.append(' ').append(pctOf(diskUsed, diskTotal));
        }
        if (cellKnown) {
            b.append(SEP).append(cellTech);
            if (cellDbmKnown) {
                b.append(' ').append(cellDbm).append("dBm");
            } else if (cellLevel >= 0) {
                b.append(' ').append(bars(cellLevel));
            }
        }
        if (wifiKnown) {
            b.append(SEP).append("WiFi ").append(wifiRssi).append("dBm");
        }
        return b.toString();
    }

    public String powerSegment() {
        if (batteryLevel < 0) {
            return "BAT N/A";
        }
        StringBuilder b = new StringBuilder(24);
        b.append("BAT ").append(batteryLevel).append('%');
        if (!Double.isNaN(batteryWatts) && batteryWatts >= 0) {
            b.append(' ').append(Math.round(batteryWatts)).append('W');
        }
        return b.toString();
    }

    /** Compact multi-line body for the widget and the notification. */
    public String summary() {
        StringBuilder b = new StringBuilder(320);

        b.append("Net  ").append(rate(rxBps)).append(" down · ").append(rate(txBps)).append(" up");
        if (rxTotal >= 0) {
            b.append("  (Σ ").append(humanBytes(rxTotal)).append(" down / ")
                    .append(humanBytes(txTotal)).append(" up)");
        }
        b.append('\n');

        b.append("Link  ").append(transport);
        if (!"—".equals(ip)) {
            b.append("  ").append(ip);
        }
        b.append('\n');

        b.append("RAM  ");
        if (memUsed < 0) {
            b.append("N/A");
        } else {
            b.append(humanBytes(memUsed)).append(" of ").append(humanBytes(memTotal))
                    .append("  (").append(pctOf(memUsed, memTotal)).append(')');
        }
        b.append('\n');

        b.append("CPU  ").append(pct(cpuPercent));
        if (!Double.isNaN(cpuTempC)) {
            b.append("  ").append(celsius(cpuTempC));
        }
        if (cpuMhz > 0) {
            b.append("  ").append(String.format(Locale.US, "%.2f GHz", cpuMhz / 1000.0));
        }
        if (!Double.isNaN(gpuPercent)) {
            b.append("  · GPU ").append(Math.round(gpuPercent)).append('%');
        }
        b.append('\n');

        b.append("BAT  ").append(pct(batteryLevel)).append("  ").append(watts(batteryWatts));
        if (!Double.isNaN(batteryTempC)) {
            b.append("  ").append(celsius(batteryTempC));
        }
        b.append("  ").append(batteryState);
        b.append('\n');

        b.append("DSK  ");
        if (diskUsed < 0) {
            b.append("N/A");
        } else {
            b.append(humanBytes(diskUsed)).append(" of ").append(humanBytes(diskTotal))
                    .append("  (").append(pctOf(diskUsed, diskTotal)).append(')');
        }
        b.append('\n');

        b.append("MOBILE  ");
        if (cellKnown) {
            b.append(cellTech).append("  ");
            if (cellDbmKnown) {
                b.append(dbm(cellDbm)).append("  ");
            }
            b.append(bars(cellLevel)).append("  ").append(carrier);
        } else {
            b.append("N/A");
        }
        b.append('\n');

        b.append("WI-FI  ");
        if (wifiKnown) {
            b.append(dbm(wifiRssi)).append("  ").append(bars(wifiLevel));
            if (wifiMbps > 0) {
                b.append("  ").append(wifiMbps).append(" Mbps");
            }
            if (wifiMhz > 0) {
                b.append("  ").append(wifiMhz).append(" MHz");
            }
            if (wifiSsid != null && wifiSsid.length() > 0 && !"—".equals(wifiSsid)) {
                b.append("  ").append(wifiSsid);
            }
        } else {
            b.append("N/A");
        }

        if (hints != null && hints.length() > 0) {
            b.append('\n').append(hints);
        }
        return b.toString();
    }

    /** Three short lines for the home-screen widget. */
    public String widgetBody() {
        StringBuilder b = new StringBuilder(180);
        b.append("RAM ").append(memUsed < 0 ? "N/A"
                : gib(memUsed) + "/" + gib(memTotal) + "G " + pctOf(memUsed, memTotal));
        b.append("   CPU ").append(pct(cpuPercent));
        if (!Double.isNaN(cpuTempC)) {
            b.append(' ').append(Math.round(cpuTempC)).append("°C");
        }
        b.append('\n');
        b.append(powerSegment()).append("   DSK ").append(diskUsed < 0 ? "N/A"
                : gib(diskUsed) + "/" + gib(diskTotal) + "G " + pctOf(diskUsed, diskTotal));
        b.append('\n');
        if (cellKnown || wifiKnown) {
            if (cellKnown) {
                b.append(cellTech).append(' ');
                if (cellDbmKnown) {
                    b.append(cellDbm).append("dBm ");
                }
                b.append(bars(cellLevel));
            }
            if (wifiKnown) {
                if (cellKnown) {
                    b.append("   ");
                }
                b.append("WiFi ").append(wifiRssi).append("dBm ").append(bars(wifiLevel));
            }
        } else {
            b.append("Σ ↓ ").append(humanBytes(rxTotal)).append("  ↑ ").append(humanBytes(txTotal));
        }
        return b.toString();
    }
}
