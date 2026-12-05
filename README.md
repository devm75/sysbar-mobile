# sysbar-mobile

The Android sibling of the desktop **sysbar-indicator**: the same always-on
system readout, on a phone **and** a tablet, without a single library
dependency and **without the `INTERNET` permission** (the app physically cannot
send anything anywhere).

```
↓ 1.2M ↑ 321K  |  RAM 5.8/8.0G 72%  |  CPU 23% 48°C  |  BAT 87% 3W  |  DSK 119.2/465.7G 26%  |  5G -89dBm  |  WiFi -52dBm
```

That one line is the notification title, the widget headline and the top of the
dashboard — the same `  |  ` layout as the GNOME indicator, so the two apps read
the same way.

## 1. What it shows

| Segment / card | Source | Notes |
|---|---|---|
| ↓ / ↑ throughput | `TrafficStats.getTotalRxBytes/TxBytes`, fallback `/proc/net/dev` | delta per second; a gap > 5 s is reported as unknown instead of a fake average |
| Link + IP | `ConnectivityManager` / `NetworkInterface` | Wi-Fi, Mobile, Ethernet, VPN, offline + IPv4 address |
| RAM used/total/% | `ActivityManager.MemoryInfo` | |
| Storage | `StatFs` on `/data` and shared storage | GiB, the `df -h` convention |
| CPU load | `/proc/stat` | deltas of busy vs. total jiffies |
| CPU temperature | `/sys/class/thermal/thermal_zone*/` | hottest CPU/SoC zone; often blocked by SELinux → `N/A` |
| CPU frequency | `/sys/devices/system/cpu/cpu*/cpufreq/` | current max core vs. hardware max |
| GPU busy | `/sys/class/kgsl/kgsl-3d0/*` (Adreno) and friends | see the warning below |
| Battery % | `ACTION_BATTERY_CHANGED` | |
| **Power draw (W)** | `BatteryManager.BATTERY_PROPERTY_CURRENT_NOW` × `EXTRA_VOLTAGE` | µA × mV → W, plus a sanity clamp for OEMs that report mA |
| Battery temperature | `EXTRA_TEMPERATURE` | |
| Capacity | `BATTERY_PROPERTY_CHARGE_COUNTER` | remaining mAh |
| Charge state | `EXTRA_STATUS` / `EXTRA_PLUGGED` | charging / discharging / full / idle + AC/USB/wireless |
| **Mobile signal** | `TelephonyManager.getSignalStrength()` → dBm + bars, `getAllCellInfo()` fallback | 5G / LTE / HSPA / 3G / 2G, carrier name |
| **Wi-Fi signal** | `WifiManager.getConnectionInfo()` RSSI | dBm + bars + link speed + frequency + SSID |
| Uptime / model / Android | `SystemClock`, `Build` | |

### GPU: read this before complaining

Android has **no public GPU utilisation API**. The Adreno/Mali sysfs counters
exist on some devices but are vendor specific and frequently blocked by SELinux
for normal apps. So on most phones and tablets the card honestly says `GPU N/A`
— exactly the way the desktop build shows `GPU N/A` when no NVML/amdgpu/i915
source is available. Nothing else in the app depends on it.

## 2. Requirements

* Android **7.0 (API 24)** or newer, phones, tablets and foldables
* 100 % vanilla Java, no AndroidX, no Play Services, no native code
* The dashboard, notification and widget all work without a single permission;
  only the signal/Wi-Fi details ask for one (section 4)

## 3. Where the numbers appear

| Surface | What it shows | Where | Update rate |
|---|---|---|---|
| **Status-bar icon** | RAM digits, CPU digits or two gauges (RAM left, CPU right), rendered at run time | *inside* the status bar | 2 s |
| **Notification** | line 1 `RAM 72% · CPU 23% 49°C`, line 2 network/power/disk/signal, big-text detail on expand, `Stop` action | notification shade | samples 1 s, repaints 2 s |
| **Floating text** (opt-in) | the full one-liner, on top of every app | just under the status bar | 1 s |
| **Dashboard** | cards in a responsive grid: 1 / 2 / 3 columns (`w600dp`, `w840dp`) | the app | 1 s |
| **Home-screen widget** | headline + 3 compact rows | home screen | 5 s while the monitor runs, else 30 min / tap |

Start the notification set with **Start monitor**; the icon and the floating pill
only exist while that service runs.

### Why the status bar cannot show text (unlike the GNOME app)

Android's status bar belongs to the system: a third-party app cannot put a
string in it (that `app_indicator_set_label()` call is a GNOME/AppIndicator
feature). The only thing an app may place there is a notification's **small
icon**. So the app does the maximum the platform allows:

1. **Status icon** — tap the button to cycle `off → RAM → CPU → RAM+CPU`.
   *RAM* and *CPU* draw the percentage as large digits; *RAM+CPU* draws two
   vertical gauges. It is 24 dp, so digits stay legible from ~hdpi upwards.
2. **Notification** — the collapsed row leads with `RAM …% · CPU …% °C`; pull
   down for everything else. This is as close to "text in the status bar" as
   Android gets.
3. **Floating text** — the only way to see continuous *text* over other apps.
   Tap **Floating text**, allow *display over other apps* once, and a small
   pill with the full label sits under the status bar; tap it to open the app.

The floating pill needs the `SYSTEM_ALERT_WINDOW` permission, cannot be drawn
over the status bar itself (system windows are above app overlays), and is off
by default.

The notification is a foreground service (`specialUse` type), which is the
Android equivalent of the desktop app's top-bar label: it keeps sampling with
the screen off. Start it with **Start monitor**; it also restarts after a reboot
if you tick the *Start at boot* box.


## 4. Permissions and privacy

```
NOT declared: android.permission.INTERNET        <-- the app cannot reach the network
```

| Permission | Type | Needed for | Without it |
|---|---|---|---|
| `READ_PHONE_STATE` | runtime | mobile signal strength, network technology (5G/LTE/…) | `MOBILE N/A` |
| `ACCESS_FINE_LOCATION` | runtime | Wi-Fi RSSI/SSID and the `getAllCellInfo()` dBm fallback (Android 10+ requires location for those values) | `WI-FI N/A`, bars only |
| `POST_NOTIFICATIONS` | runtime (13+) | showing the ongoing notification | service runs, notification hidden |
| `ACCESS_NETWORK_STATE` | normal | link type and IP | `offline` |
| `ACCESS_WIFI_STATE` | normal | Wi-Fi link speed / frequency | `N/A` |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | normal | the always-on monitor | cannot start the service on Android 14+ |
| `RECEIVE_BOOT_COMPLETED` | normal | *Start at boot* option | no restart after reboot |

The **Allow details** button asks for the three runtime permissions and explains
why. Deny them and the app still works — those rows just read `N/A`, and the
footnote at the bottom tells you which one is missing.

## 5. Build it

### Option A — `build.sh` (no Gradle, no network, ~2 s)

```bash
./build.sh
# built: build/sysbar-mobile-1.2.0.apk
```

It runs the plain SDK pipeline: `aapt2` (resources + `R.java`) → `javac` →
`d8` (dex) → `zip` → `zipalign` → `apksigner`. It needs:

* a JDK 17 (`$JAVA_HOME`, or the portable one in the cache below)
* Android SDK `platforms/android-34` + `build-tools/34.0.0`
  (`$ANDROID_SDK_ROOT`, `$ANDROID_HOME`, or `~/.cache/sysbar-android/sdk`)

No toolchain yet? This fetches both into `~/.cache/sysbar-android` without root:

```bash
scripts/fetch-toolchain.sh     # ~340 MB: JDK 17, cmdline-tools, platform-34, build-tools
./build.sh
```

The APK is signed with the standard debug key (`~/.android/debug.keystore`,
created on first run). Override it with `SYSBAR_KEYSTORE=/path/to/keystore`.

### Option B — Android Studio / Gradle

Open the directory as a project (AGP 8.5.2, `compileSdk 34`, Java 8 target) and
build the APK from the menu, or:

```bash
gradle assembleDebug        # needs Gradle 8.7+ on PATH
```

`build.gradle` and `build.sh` describe the *same* source tree (`src/main/...`),
so both routes produce an equivalent APK. Gradle needs `local.properties` with
`sdk.dir=...`, which Android Studio writes for you.

### Option C — GitHub Actions

`.github/workflows/apk.yml` runs `build.sh` on every push/PR (no Gradle in CI
either), runs `tools/validate.sh`, uploads `build/*.apk` as an artifact and
attaches it to the release for any `v*` tag.

### Verify the artefacts

```bash
tools/validate.sh
# aapt2 dump badging        -> package, sdk 24/34, permissions, widget, FGS type
# dexdump                   -> all classes present
# javac + TestSnapshot      -> prints label/summary/widget text on the JVM
```

## 6. Install on a device

```bash
adb install -r build/sysbar-mobile-1.2.0.apk
```

or copy the `.apk` to the device and tap it (allow *Install unknown apps* for the
file manager). Then:

1. open **Sysbar Mobile** — the dashboard starts sampling immediately;
2. tap **Allow details** if you want dBm / SSID numbers;
3. tap **Start monitor** for the ongoing notification, and tick *Start at boot*;
4. on a Xiaomi/OPPO/OnePlus ROM tap **Keep alive** and follow §8 — otherwise the
   ROM will kill the service after a while;
5. long-press the home screen → **Widgets** → **Sysbar Mobile** for the widget.
6. If something looks wrong, **Copy report** puts the full reading, the device
   model and the permission/battery state on the clipboard — paste that when
   reporting an issue.

## 7. Tuning

| What | Where |
|---|---|
| sample rate | `MonitorService.TICK_MS`, `MainActivity.TICK_MS` (1000 ms) |
| notification repaint / widget refresh | `ticks % 2` and `ticks % 5` in `MonitorService` |
| tablet breakpoints / columns | `res/values-w600dp/integers.xml` (2), `res/values-w840dp/integers.xml` (3) |
| colours, cards, bar | `res/values/colors.xml`, `res/drawable/bg_card.xml`, `bg_bar.xml` |
| the one-liner itself | `Snapshot.label()` — one place, like `SYSBAR_LABEL_SEP` on the desktop |

## 8. Limitations and troubleshooting

Everything below degrades to `N/A` on purpose: one missing sensor never breaks
the app or spams the UI.

| Symptom | Cause / fix |
|---|---|
| **nothing** in the status bar | 1) Android 13+: *notifications* are denied → the foreground notification and its icon are hidden entirely; the dashboard now says `monitor running · notifications blocked`; 2) the monitor is not started; 3) on MIUI/HyperOS the ROM may substitute the app icon for bitmap notification icons |
| a dot or two flat bars instead of digits | the icon is in `RAM+CPU` (gauge) mode — tap **Status icon** until it reads `RAM` or `CPU` |
| digits but too small to read | that is the platform size limit (~18 dp); use the **Floating text** pill or pull the notification down for the full line |
| `GPU N/A` | normal — Android has no public GPU utilisation API and vendor sysfs is usually SELinux-blocked |
| `PWR N/A` / no watts | the fuel gauge does not expose `CURRENT_NOW`, or it reports 0 while idle; unplug/replug and it appears |
| `CPU N/A` temperature | sysfs thermal zones unreadable for apps on that ROM |
| `MOBILE N/A` | no `READ_PHONE_STATE`, or no SIM / airplane mode / Wi-Fi-only tablet |
| `MOBILE` shows bars but no dBm | the ROM only exposes `SignalStrength.getLevel()`; grant location to enable the `getAllCellInfo()` dBm fallback |
| `WI-FI N/A` while connected | Android 10+ hides RSSI/SSID without location access — tap **Allow details** |
| `↓ -- ↑ --` | only one sample so far, or the screen was off (a delta over a long gap is shown as totals instead of a fake rate) |
| widget numbers look stale | the widget refreshes when the monitor runs, otherwise every 30 min / on tap — that is an Android limit (`updatePeriodMillis` minimum) |
| no notification | Android 13+: grant *notifications*; Android 14+: the service must be started from the app (it is) |
| two notification entries | you started the monitor twice; **Stop** once |
| wrong watts by 1000× | a few OEMs report `CURRENT_NOW` in mA instead of µA; the code clamps > 250 W by dividing by 1000, if a ROM still looks wrong edit `Sampler.battery()` |

Battery cost: sampling is six small file reads plus a few framework getters per
second. If you want it cheaper, raise `TICK_MS` to 2000–5000 — the widget and
notification follow automatically.

### Device notes (Redmi 15 5G / HyperOS, OnePlus Pad Go / OxygenOS)

**Redmi 15 5G — HyperOS is the aggressive one.** A foreground service is not
enough on MIUI/HyperOS; without these three things it gets killed after a few
minutes or at reboot:

1. in the app, tap **Keep alive** → *Allow* on the "unrestricted battery usage"
   prompt (this is `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, nothing else);
2. Settings → Apps → Manage apps → **Sysbar Mobile** → **Autostart: ON**
   (HyperOS keeps this toggle separate from the battery mode, and it is what
   lets `BootReceiver` run at boot);
3. Settings → Battery → **No restrictions** for the app (some HyperOS builds
   call it *App battery saver → No restrictions*).

Other Redmi specifics:

* `MOBILE` needs the phone-state permission; the dBm value also needs location
  (Android 10+ rule), so grant both if you want numbers rather than bars.
* HyperOS may report `CURRENT_NOW` in mA instead of µA; the >250 W clamp in
  `Sampler.battery()` handles the common case — if watts are still 1000× off,
  tell me and I will add a per-ROM correction.
* Thermals show up as `mtktscpu`/`cpu-*`; those are matched already.

**OnePlus Pad Go — expect these, they are not bugs:**

* `GPU N/A` — Mali (Helio G99) exposes no counters to apps;
* `MOBILE N/A` on the Wi-Fi-only variant (row reads "no SIM"); the LTE variant
  works once the phone-state permission is granted;
* `CPU` temperature `N/A` if OxygenOS restricts the thermal zones;
* battery watts normally works; the tablet has no cellular radio to read.

## 9. Sharing it with someone else

The APK is self-contained (52 KB, no libraries), so sharing means sharing one
file:

1. send `build/sysbar-mobile-1.2.0.apk` (Telegram/Drive/email/USB);
2. they tap it, allow *Install unknown apps* for whatever app opened it, done;
3. Play Protect may warn because it is not from the Play Store — *Install
   anyway* is expected for a self-built, debug-signed APK.

Things worth telling them:

* it needs Android 7.0+ and works on phones **and** tablets;
* nothing is uploaded — the app has no `INTERNET` permission at all;
* the signal/Wi-Fi rows stay `N/A` until they tap **Allow details**;
* the widget lives under long-press → Widgets → Sysbar Mobile;
* uninstall normally from Settings → Apps.

If you ever want a store listing, the same source builds an `.aab` with the
Gradle route (`gradle bundleRelease`), and you would replace the debug key with
a release keystore — keep that keystore out of git (`.gitignore` already does).

## 10. Files

```
AndroidManifest.xml                  (src/main) permissions, service, widget, receiver
build.sh                             Gradle-less build: aapt2 -> javac -> d8 -> apksigner
build.gradle / settings.gradle        Android Studio route, same sources
scripts/fetch-toolchain.sh            JDK 17 + Android SDK into ~/.cache/sysbar-android
tools/validate.sh                     dump badging/dex + run the JVM formatting test
tools/TestSnapshot.java               prints label/summary/widget text for known inputs

src/main/java/io/github/devm75/sysbarmobile/
  MainActivity.java                   adaptive dashboard, cards, permission prompts
  MonitorService.java                 foreground service: notification + widget refresh
  SysbarWidget.java                   AppWidgetProvider (tap to refresh)
  BootReceiver.java                   optional restart after reboot
  Sampler.java                        all collectors, every one fails softly
  Snapshot.java                       one sample + all formatting (label/summary/widget)

src/main/res/
  layout/activity_main.xml            scrollable skeleton + responsive GridLayout
  layout/card_metric.xml              one card
  layout/row_metric.xml               label + monospace value
  layout/widget_sysbar.xml            RemoteViews-safe widget
  values/…                            strings, colours, theme, dimensions
  values-w600dp/…  values-w840dp/…    tablet columns (2 / 3) and larger text
  xml/widget_info.xml                 widget metadata
  drawable/…                          card/bar shapes, launcher + notification icons
```

## 11. Licence

MIT — see `LICENSE`. Same licence as the desktop `sysbar-indicator`.
