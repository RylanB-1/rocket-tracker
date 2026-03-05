package com.example.helloworld;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 50, 50, 50);

        Button trackingButton = new Button(this);
        trackingButton.setText("Start Tracking Mode");
        trackingButton.setTextSize(20);
        trackingButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, TrackingActivity.class);
            startActivity(intent);
        });

        layout.addView(trackingButton);
        setContentView(layout);
    }
}
