package com.zapla.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the cast receiver when the TV boots and after an update, so the phone finds the TV right away. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (CastService.keepInBackground(c)) CastService.start(c);
    }
}
