package com.jose.geoalert;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import androidx.core.content.ContextCompat;

public class AlarmReceiver extends BroadcastReceiver {

    public static final String EXTRA_DESTINO = "extra_destino";
    public static final String EXTRA_DISTANCIA_M = "extra_distancia_m";

    @Override
    public void onReceive(Context context, Intent intent) {
        Intent serviceIntent = new Intent(context, AlarmService.class);
        if (intent != null) {
            if (intent.hasExtra(EXTRA_DESTINO)) {
                serviceIntent.putExtra(EXTRA_DESTINO, intent.getStringExtra(EXTRA_DESTINO));
            }
            if (intent.hasExtra(EXTRA_DISTANCIA_M)) {
                serviceIntent.putExtra(EXTRA_DISTANCIA_M, intent.getDoubleExtra(EXTRA_DISTANCIA_M, -1));
            }
        }
        ContextCompat.startForegroundService(context, serviceIntent);
    }
}