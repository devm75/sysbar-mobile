package io.github.devm75.sysbarmobile;

/** JVM-side sanity check for the pure-Java formatting in Snapshot. */
public final class TestSnapshot {

    public static void main(String[] args) {
        Snapshot s = new Snapshot();
        s.rxBps = 1234567;
        s.txBps = 321000;
        s.rxTotal = 13300000000L;
        s.txTotal = 1100000000L;
        s.transport = "Wi-Fi";
        s.ip = "192.168.1.42";
        s.memTotal = 8L * 1024 * 1024 * 1024;
        s.memUsed = 6200000000L;
        s.diskTotal = 500000000000L;
        s.diskUsed = 128000000000L;
        s.cpuPercent = 23;
        s.cpuTempC = 48.5;
        s.cpuMhz = 2200;
        s.cpuMaxMhz = 2800;
        s.batteryLevel = 87;
        s.batteryWatts = 3.24;
        s.batteryTempC = 31.0;
        s.batteryMah = 4210;
        s.batteryState = "discharging";
        s.cellKnown = true;
        s.cellDbmKnown = true;
        s.cellDbm = -89;
        s.cellLevel = 3;
        s.cellTech = "5G";
        s.carrier = "Jio";
        s.wifiKnown = true;
        s.wifiRssi = -52;
        s.wifiLevel = 4;
        s.wifiMbps = 866;
        s.wifiMhz = 5180;
        s.wifiSsid = "HomeNet";
        s.uptimeSec = 3 * 86400 + 4 * 3600 + 12 * 60;
        s.model = "Pixel 8";
        s.android = "14 (API 34)";

        System.out.println("LABEL    : " + s.label());
        System.out.println("HEADLINE : " + s.headline() + "   (status bar / collapsed notification line)");
        System.out.println("SECOND   : " + s.secondary() + "   (second line)");
        System.out.println("MEM%     : " + s.memoryPercent() + "   (drives the status-bar icon)");
        System.out.println("--- widget body ---");
        System.out.println(s.widgetBody());
        System.out.println("--- summary ---");
        System.out.println(s.summary());

        Snapshot barsOnly = new Snapshot();
        barsOnly.cellKnown = true;
        barsOnly.cellLevel = 2;
        barsOnly.cellTech = "LTE";
        System.out.println("BARSONLY : " + barsOnly.label());

        Snapshot empty = new Snapshot();
        System.out.println("EMPTY    : " + empty.label());
        System.out.println("EMPTY-HL : " + empty.headline() + "  /  " + empty.secondary());
        System.out.println("--- empty widget body ---");
        System.out.println(empty.widgetBody());

        System.out.println("rates    : " + Snapshot.rate(999) + " | " + Snapshot.rate(1500)
                + " | " + Snapshot.rate(1234567) + " | " + Snapshot.rate(-1));
        System.out.println("misc     : uptime(0)=" + Snapshot.uptime(0)
                + " pctOf(0,0)=" + Snapshot.pctOf(0, 0)
                + " watts(NaN)=" + Snapshot.watts(Double.NaN)
                + " bars(2)=" + Snapshot.bars(2)
                + " gib=" + Snapshot.gib(8589934592L));
    }
}
