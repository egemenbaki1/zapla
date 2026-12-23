package com.zapla.app;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * Android 17's local network permission. Apps that target API 37 need ACCESS_LOCAL_NETWORK for every TCP connection
 * to, or from, the home network (the phone reaching the TV, the TV accepting the phone) and for mDNS. Below target 37
 * the system grants it with INTERNET, so this asks only once the app targets 37 on an Android 17 device.
 */
final class LocalNet {
    static final String PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    static final int REQUEST = 37;

    private LocalNet() { }

    static boolean mustAsk(int sdk, int target, boolean granted) {
        return sdk >= 37 && target >= 37 && !granted;
    }

    static boolean mustAsk(Context c) {
        return mustAsk(Build.VERSION.SDK_INT, c.getApplicationInfo().targetSdkVersion,
                c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED);
    }

    /** Asks once per launch; true when the request went out. */
    static boolean ask(Activity a) {
        if (!mustAsk(a)) return false;
        a.requestPermissions(new String[]{PERMISSION}, REQUEST);
        return true;
    }
}
