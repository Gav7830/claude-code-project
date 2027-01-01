package com.noads.tv;

import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.BatteryManager;

/** Decides which of the two screens fits: {@link MainActivity} for TVs, {@link MobileActivity} for phones. */
final class Device {
    private Device() {}

    static boolean isTv(Context context) {
        PackageManager features = context.getPackageManager();
        if (features.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true;
        UiModeManager mode = context.getSystemService(UiModeManager.class);
        if (mode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) return true;
        if (!features.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) return true;
        // Simple TV boxes run Android for tablets, but have no battery.
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return battery != null && !battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true);
    }
}
