package com.example.helloworld;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.card.MaterialCardView;

public class MainActivity extends AppCompatActivity {
    private MaterialCardView connectionCard;
    private MaterialCardView connectedCard;
    private TextView statusText;
    private TextView sessionCodeText;
    private TextView connectedDevicesText;
    private EditText codeInput;
    private NetworkManager networkManager;
    private Handler mainHandler;
    private String hostCode = "";
    private int connectedCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        
        mainHandler = new Handler(Looper.getMainLooper());
        
        networkManager = NetworkManager.getInstance();
        networkManager.initialize(this);
        networkManager.setListener(networkListener);

        connectionCard = findViewById(R.id.connectionCard);
        connectedCard = findViewById(R.id.connectedCard);
        statusText = findViewById(R.id.statusText);
        sessionCodeText = findViewById(R.id.sessionCodeText);
        connectedDevicesText = findViewById(R.id.connectedDevicesText);
        codeInput = findViewById(R.id.codeInput);

        Button hostButton = findViewById(R.id.hostButton);
        hostButton.setOnClickListener(v -> {
            networkManager.startHost();
        });

        Button joinButton = findViewById(R.id.joinButton);
        joinButton.setOnClickListener(v -> {
            String code = codeInput.getText().toString().trim();
            if (code.length() == 4) {
                networkManager.joinWithCode(code);
            } else {
                statusText.setText("Enter a 4-digit code");
            }
        });

        Button trackButton = findViewById(R.id.trackButton);
        trackButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, TrackingActivity.class);
            startActivity(intent);
        });

        Button navigateButton = findViewById(R.id.navigateButton);
        navigateButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, NavigationActivity.class);
            startActivity(intent);
        });

        Button disconnectButton = findViewById(R.id.disconnectButton);
        disconnectButton.setOnClickListener(v -> {
            networkManager.stopAll();
            NetworkManager.resetInstance();
            showConnectionLayout();
        });
    }

    private void showConnectedLayout() {
        runOnUiThread(() -> {
            connectionCard.setVisibility(View.GONE);
            connectedCard.setVisibility(View.VISIBLE);
            sessionCodeText.setText("Code: " + hostCode);
            connectedDevicesText.setText(connectedCount + " observers connected");
        });
    }

    private void showConnectionLayout() {
        runOnUiThread(() -> {
            connectedCard.setVisibility(View.GONE);
            connectionCard.setVisibility(View.VISIBLE);
            statusText.setText("Enter a 4-digit code to join");
            codeInput.setText("");
        });
    }

    private final NetworkManager.TrackingDataListener networkListener = new NetworkManager.TrackingDataListener() {
        @Override
        public void onTrackingDataReceived(TrackingData data) {
        }

        @Override
        public void onClientConnected(String clientId) {
            connectedCount++;
            mainHandler.post(() -> {
                statusText.setText("Client connected: " + clientId);
                connectedDevicesText.setText(connectedCount + " observers connected");
            });
        }

        @Override
        public void onClientDisconnected(String clientId) {
            connectedCount--;
            mainHandler.post(() -> {
                statusText.setText("Client disconnected: " + clientId);
                connectedDevicesText.setText(connectedCount + " observers connected");
            });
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
