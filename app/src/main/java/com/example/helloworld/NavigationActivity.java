package com.example.helloworld;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.location.Location;
import android.location.LocationListener;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.card.MaterialCardView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class NavigationActivity extends AppCompatActivity implements LocationListener {
    private static final String TAG = "NavigationActivity";

    private MapView mapView;
    private TextView myPositionText;
    private TextView observersText;
    private TextView rocketsCountText;
    private TextView speedText;
    private TextView connectionStatusText;
    private View connectionIndicator;
    private BottomNavigationView bottomNav;
    private FrameLayout mapContainer;
    private MaterialCardView infoCard;
    private MaterialCardView networkCard;

    private GPSTracker gpsTracker;
    private NetworkManager networkManager;
    private Handler updateHandler;
    private Runnable updateRunnable;

    private double myLat = 0;
    private double myLon = 0;
    private double myAlt = 0;

    private Map<String, RocketInfo> rockets = new HashMap<>();
    private long rocketLastUpdate = 0;
    private static final long ROCKET_TIMEOUT_MS = 5000;

    private List<TrackingData> allObservers = new ArrayList<>();
    private ConcurrentHashMap<String, long[]> observerTimestamps = new ConcurrentHashMap<>();
    private final Object observersLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_navigation);

        mapContainer = findViewById(R.id.mapContainer);
        infoCard = findViewById(R.id.infoCard);
        networkCard = findViewById(R.id.networkCard);
        myPositionText = findViewById(R.id.myPositionText);
        observersText = findViewById(R.id.observersText);
        rocketsCountText = findViewById(R.id.rocketsCountText);
        speedText = findViewById(R.id.speedText);
        connectionStatusText = findViewById(R.id.connectionStatusText);
        connectionIndicator = findViewById(R.id.connectionIndicator);
        bottomNav = findViewById(R.id.bottomNav);

        mapView = new MapView(this);
        mapContainer.addView(mapView);

        bottomNav.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.nav_map) {
                showMapView();
                return true;
            } else if (itemId == R.id.nav_list) {
                showRocketsList();
                return true;
            } else if (itemId == R.id.nav_settings) {
                showSettings();
                return true;
            }
            return false;
        });

        gpsTracker = new GPSTracker(this);
        gpsTracker.setListener(loc -> {
            myLat = loc[0];
            myLon = loc[1];
            myAlt = loc[2];
        });
        requestGPSPermission();

        networkManager = NetworkManager.getInstance();
        networkManager.setListener(networkListener);

        updateHandler = new Handler(Looper.getMainLooper());
        updateRunnable = new Runnable() {
            @Override
            public void run() {
                updateDisplay();
                updateHandler.postDelayed(this, 100);
            }
        };
        updateHandler.post(updateRunnable);
    }

    private void showMapView() {
        mapContainer.setVisibility(View.VISIBLE);
    }

    private void showRocketsList() {
        // Could show a list of rockets in a bottom sheet
    }

    private void showSettings() {
        // Could show settings in a bottom sheet
    }

    private void requestGPSPermission() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1001);
        } else {
            gpsTracker.startTracking();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            gpsTracker.startTracking();
        }
    }

    private void updateDisplay() {
        runOnUiThread(() -> {
            if (myLat != 0 && myLon != 0) {
                myPositionText.setText(String.format("%.6f, %.6f", myLat, myLon));
            } else {
                myPositionText.setText("Acquiring GPS...");
            }

            int activeRockets = 0;
            float totalSpeed = 0;
            long now = System.currentTimeMillis();
            
            for (RocketInfo rocket : rockets.values()) {
                if (now - rocket.lastUpdate < ROCKET_TIMEOUT_MS) {
                    activeRockets++;
                    totalSpeed += rocket.speed;
                }
            }

            rocketsCountText.setText(activeRockets + " tracked");
            
            if (activeRockets > 0) {
                speedText.setText(String.format("%.1f m/s", totalSpeed / activeRockets));
            } else {
                speedText.setText("-- m/s");
            }

            observersText.setText(String.valueOf(allObservers.size()));

            mapView.updatePositions(myLat, myLon, rockets, allObservers);
        });
    }

    private final NetworkManager.TrackingDataListener networkListener = new NetworkManager.TrackingDataListener() {
        @Override
        public void onTrackingDataReceived(TrackingData data) {
            if (data.rocketDetected && data.rocketId != null) {
                runOnUiThread(() -> {
                    RocketInfo rocket = rockets.get(data.rocketId);
                    if (rocket == null) {
                        rocket = new RocketInfo(data.rocketId);
                        rockets.put(data.rocketId, rocket);
                    }

                    float[] newPos = new float[]{(float) data.latitude, (float) data.longitude, (float) data.altitude};
                    long now = System.currentTimeMillis();

                    if (rocket.position != null && rocket.positionHistory.size() > 0) {
                        long prevTime = rocket.timeHistory.get(rocket.timeHistory.size() - 1);
                        double dt = (now - prevTime) / 1000.0;
                        if (dt > 0.01) {
                            rocket.velocity[0] = (float) ((newPos[0] - rocket.position[0]) / dt * 111320);
                            rocket.velocity[1] = (float) ((newPos[1] - rocket.position[1]) / dt * 111320 * Math.cos(Math.toRadians(rocket.position[0])));
                            rocket.velocity[2] = (float) ((newPos[2] - rocket.position[2]) / dt);
                        }
                    }

                    rocket.position = newPos;
                    rocket.lastUpdate = now;
                    rocket.positionHistory.add(newPos);
                    rocket.timeHistory.add(now);
                    while (rocket.positionHistory.size() > 10) {
                        rocket.positionHistory.remove(0);
                        rocket.timeHistory.remove(0);
                    }

                    observerTimestamps.put(data.deviceId, new long[]{System.currentTimeMillis(), data.timestamp});
                    synchronized (observersLock) {
                        allObservers.add(data);
                    }

                    long cleanupTime = System.currentTimeMillis();
                    synchronized (observersLock) {
                        allObservers.removeIf(d -> {
                            long[] ts = observerTimestamps.get(d.deviceId);
                            return ts != null && cleanupTime - ts[0] > 10000;
                        });
                    }
                });
            }
        }

        @Override
        public void onClientConnected(String clientId) {
            runOnUiThread(() -> connectionStatusText.setText("Connected (" + clientId + ")"));
        }

        @Override
        public void onClientDisconnected(String clientId) {
            runOnUiThread(() -> connectionStatusText.setText("Disconnected"));
        }

        @Override
        public void onConnectionStatusChanged(boolean connected, String status) {
            runOnUiThread(() -> {
                if (connected) {
                    connectionStatusText.setText("WiFi Direct: " + status);
                } else {
                    connectionStatusText.setText("WiFi Direct: " + status);
                }
            });
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        gpsTracker.startTracking();
    }

    @Override
    protected void onPause() {
        super.onPause();
        gpsTracker.stopTracking();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        updateHandler.removeCallbacks(updateRunnable);
    }

    @Override
    public void onLocationChanged(Location location) {
    }

    private static class RocketInfo {
        String id;
        float[] position;
        float[] velocity = new float[3];
        long lastUpdate = 0;
        List<float[]> positionHistory = new ArrayList<>();
        List<Long> timeHistory = new ArrayList<>();

        RocketInfo(String id) {
            this.id = id;
        }

        float getSpeed() {
            return (float) Math.sqrt(velocity[0]*velocity[0] + velocity[1]*velocity[1] + velocity[2]*velocity[2]);
        }
    }

    private class MapView extends View {
        private double centerLat = 0;
        private double centerLon = 0;
        private Map<String, RocketInfo> rockets = new HashMap<>();
        private List<TrackingData> observers = new ArrayList<>();
        private static final double METERS_PER_DEG_LAT = 111320;
        private static final double SCALE = 100;

        private Paint myPaint = new Paint();
        private Paint rocketPaint = new Paint();
        private Paint observerPaint = new Paint();
        private Paint zonePaint = new Paint();
        private Paint pathPaint = new Paint();

        public MapView(Context context) {
            super(context);
            myPaint.setColor(0xFF2196F3);
            myPaint.setStyle(Paint.Style.FILL);
            myPaint.setAntiAlias(true);

            rocketPaint.setColor(0xFFF44336);
            rocketPaint.setStyle(Paint.Style.FILL);
            rocketPaint.setAntiAlias(true);

            observerPaint.setColor(0xFF4CAF50);
            observerPaint.setStyle(Paint.Style.FILL);
            observerPaint.setAntiAlias(true);

            zonePaint.setColor(0x40F44336);
            zonePaint.setStyle(Paint.Style.FILL);
            zonePaint.setAntiAlias(true);

            pathPaint.setColor(0xFFF44336);
            pathPaint.setStyle(Paint.Style.STROKE);
            pathPaint.setStrokeWidth(4);
            pathPaint.setAntiAlias(true);
        }

        public void updatePositions(double myLat, double myLon, Map<String, RocketInfo> rockets, List<TrackingData> observers) {
            this.centerLat = myLat;
            this.centerLon = myLon;
            this.rockets = new HashMap<>(rockets);
            this.observers = new ArrayList<>(observers);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float w = getWidth();
            float h = getHeight();
            float cx = w / 2;
            float cy = h / 2;

            double metersPerDegLon = METERS_PER_DEG_LAT * Math.cos(Math.toRadians(centerLat));
            double pixelsPerDegLat = SCALE;
            double pixelsPerDegLon = SCALE * (metersPerDegLon / METERS_PER_DEG_LAT);

            drawMyPosition(canvas, cx, cy);

            for (TrackingData obs : observers) {
                drawObserver(canvas, cx, cy, obs, pixelsPerDegLat, pixelsPerDegLon);
            }

            long now = System.currentTimeMillis();
            for (RocketInfo rocket : rockets.values()) {
                if (rocket.position != null && now - rocket.lastUpdate < ROCKET_TIMEOUT_MS) {
                    drawRocket(canvas, cx, cy, rocket, pixelsPerDegLat, pixelsPerDegLon);
                }
            }
        }

        private void drawMyPosition(Canvas canvas, float cx, float cy) {
            canvas.drawCircle(cx, cy, 20, myPaint);
        }

        private void drawObserver(Canvas canvas, float cx, float cy, TrackingData obs, double ppdLat, double ppdLon) {
            double dLat = obs.latitude - centerLat;
            double dLon = obs.longitude - centerLon;
            float x = (float) (cx + dLon * ppdLon);
            float y = (float) (cy - dLat * ppdLat);
            canvas.drawCircle(x, y, 15, observerPaint);
        }

        private void drawRocket(Canvas canvas, float cx, float cy, RocketInfo rocket, double ppdLat, double ppdLon) {
            double dLat = rocket.position[0] - centerLat;
            double dLon = rocket.position[1] - centerLon;
            float rx = (float) (cx + dLon * ppdLon);
            float ry = (float) (cy - dLat * ppdLat);

            canvas.drawCircle(rx, ry, 25, rocketPaint);

            float speed = rocket.getSpeed();
            if (speed < 1) return;

            double projectionTime = 60;
            double distanceMeters = speed * projectionTime;
            double zoneRadiusDeg = (distanceMeters * 0.3) / METERS_PER_DEG_LAT;
            float zoneRadiusPx = (float) (zoneRadiusDeg * ppdLat);

            Path zonePath = new Path();
            zonePath.addCircle(rx, ry, zoneRadiusPx, Path.Direction.CW);
            canvas.drawPath(zonePath, zonePaint);

            double velLat = rocket.velocity[0] / METERS_PER_DEG_LAT;
            double velLon = rocket.velocity[1] / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(centerLat)));
            double dLatForward = velLat * projectionTime * 0.7;
            double dLonForward = velLon * projectionTime * 0.7;
            float fx = (float) (cx + (dLon + dLonForward) * ppdLon);
            float fy = (float) (cy - (dLat + dLatForward) * ppdLat);

            Path arrowPath = new Path();
            arrowPath.moveTo(rx, ry);
            arrowPath.lineTo(fx, fy);
            canvas.drawPath(arrowPath, pathPaint);
        }
    }
}
