package com.jose.geoalert;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

public class AlarmActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        setContentView(R.layout.activity_alarm);

        TextView tvDestino = findViewById(R.id.tvDestino);
        if (tvDestino != null && getIntent() != null && getIntent().hasExtra(AlarmReceiver.EXTRA_DESTINO)) {
            String destino = getIntent().getStringExtra(AlarmReceiver.EXTRA_DESTINO);
            if (destino != null && !destino.trim().isEmpty()) {
                tvDestino.setText("Destino: " + destino);
            }
        }

        Button btnStop = findViewById(R.id.btnStop);
        btnStop.setOnClickListener(v -> {
            Intent stopIntent = new Intent(this, AlarmService.class);
            stopIntent.setAction(AlarmService.ACTION_DETENER);
            startService(stopIntent);
            finishAndRemoveTask();
        });
    }
}