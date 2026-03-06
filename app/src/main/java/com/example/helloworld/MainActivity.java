package com.example.helloworld;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private LinearLayout connectionLayout;
    private LinearLayout connectedLayout;
    private TextView statusText;
    private EditText codeInput;
    private NetworkManager networkManager;
    private Handler mainHandler;
    private String hostCode = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        mainHandler = new Handler(Looper.getMainLooper());
        
        networkManager = NetworkManager.getInstance();
        networkManager.setListener(networkListener);

        connectionLayout = new LinearLayout(this);
        connectionLayout.setOrientation(LinearLayout.VERTICAL);
        connectionLayout.setPadding(50, 50, 50, 50);

        TextView title = new TextView(this);
        title.setText("Rocket Tracker - Connection");
        title.setTextSize(24);
        connectionLayout.addView(title);

        statusText = new TextView(this);
        statusText.setText("Not connected");
        statusText.setTextSize(16);
        connectionLayout.addView(statusText);

        codeInput = new EditText(this);
        codeInput.setHint("Enter 4-digit code to join");
        connectionLayout.addView(codeInput);

        Button hostButton = new Button(this);
        hostButton.setText("Host Session");
        hostButton.setOnClickListener(v -> {
            networkManager.startHost();
        });
        connectionLayout.addView(hostButton);

        Button joinButton = new Button(this);
        joinButton.setText("Join Session");
        joinButton.setOnClickListener(v -> {
            String code = codeInput.getText().toString().trim();
            if (code.length() == 4) {
                networkManager.joinWithCode(code);
            } else {
                statusText.setText("Enter a 4-digit code");
            }
        });
        connectionLayout.addView(joinButton);

        connectedLayout = new LinearLayout(this);
        connectedLayout.setOrientation(LinearLayout.VERTICAL);
        connectedLayout.setPadding(50, 50, 50, 50);
        connectedLayout.setVisibility(android.view.View.GONE);

        TextView connectedTitle = new TextView(this);
        connectedTitle.setText("Connected!");
        connectedTitle.setTextSize(24);
        connectedLayout.addView(connectedTitle);

        Button trackButton = new Button(this);
        trackButton.setText("Start Tracking Mode");
        trackButton.setTextSize(20);
        trackButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, TrackingActivity.class);
            startActivity(intent);
        });
        connectedLayout.addView(trackButton);

        Button navigateButton = new Button(this);
        navigateButton.setText("Start Navigation Mode");
        navigateButton.setTextSize(20);
        navigateButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, NavigationActivity.class);
            startActivity(intent);
        });
        connectedLayout.addView(navigateButton);

        Button disconnectButton = new Button(this);
        disconnectButton.setText("Disconnect");
        disconnectButton.setTextSize(16);
        disconnectButton.setOnClickListener(v -> {
            networkManager.stopAll();
            NetworkManager.resetInstance();
            showConnectionLayout();
        });
        connectedLayout.addView(disconnectButton);

        setContentView(connectionLayout);
    }

    private void showConnectedLayout() {
        runOnUiThread(() -> {
            connectionLayout.setVisibility(android.view.View.GONE);
            connectedLayout.setVisibility(android.view.View.VISIBLE);
            setContentView(connectedLayout);
        });
    }

    private void showConnectionLayout() {
        runOnUiThread(() -> {
            connectedLayout.setVisibility(android.view.View.GONE);
            connectionLayout.setVisibility(android.view.View.VISIBLE);
            statusText.setText("Not connected");
            setContentView(connectionLayout);
        });
    }

    private final NetworkManager.TrackingDataListener networkListener = new NetworkManager.TrackingDataListener() {
        @Override
        public void onTrackingDataReceived(TrackingData data) {
        }

        @Override
        public void onClientConnected(String clientId) {
            mainHandler.post(() -> statusText.setText("Client connected: " + clientId));
        }

        @Override
        public void onClientDisconnected(String clientId) {
            mainHandler.post(() -> statusText.setText("Client disconnected: " + clientId));
        }

        @Override
        public void onConnectionStatusChanged(boolean connected, String status) {
            mainHandler.post(() -> {
                statusText.setText(status);
                if (connected) {
                    hostCode = networkManager.getHostCode();
                    showConnectedLayout();
                }
            });
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        if (networkManager.isConnected()) {
            showConnectedLayout();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        networkManager.stopAll();
    }
}
