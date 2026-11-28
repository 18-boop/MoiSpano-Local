package com.moispano.lite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives ADB debug commands; protected by android.permission.DUMP in the manifest. */
public final class DebugCommandReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !DebugControl.ACTION.equals(intent.getAction())) {
            return;
        }
        DebugControl.handle(context, intent);
    }
}
