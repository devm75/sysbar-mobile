package io.github.devm75.sysbarmobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the monitor after a reboot - only if the user ticked the option. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        boolean wanted = context.getSharedPreferences("sysbar", Context.MODE_PRIVATE)
                .getBoolean(MonitorService.PREF_START_ON_BOOT, false);
        if (wanted) {
            MonitorService.start(context);
        }
    }
}
