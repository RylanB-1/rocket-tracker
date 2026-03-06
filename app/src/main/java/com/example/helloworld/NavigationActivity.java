package com.example.helloworld;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class NavigationActivity extends AppCompatActivity implements LocationListener {
    private static final String TAG = "NavigationActivity";

    private MapView mapView;
    private TextView infoText;
    private GPSTracker gpsTracker;
    private NetworkManager networkManager;
    private Handler updateHandler;
    private Runnable updateRunnable;

    private double myLat = 0;
    private double myLon = 0;
    private double myAlt = 0;

    private float[] rocketPosition;
    private long rocketLastUpdate = 0;
    private static final long ROCKET_TIMEOUT_MS = 5000;

    private float[] rocketVelocity = new float[3];
    private List<float[]> positionHistory = new ArrayList<>();
    private List<Long> timeHistory = new ArrayList<>();
    private static final int HISTORY_SIZE = 10;

    private List<TrackingData> allObservers = new ArrayList<>();
    private ConcurrentHashMap<String, long[]> observerTimestamps = new ConcurrentHashMap<>();
    private final Object observersLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        infoText = new TextView(this);
        infoText.setPadding(16, 16, 16, 16);
        infoText.setText("Initializing...");
        layout.addView(infoText);

        mapView = new MapView(this);
        mapView.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        layout.addView(mapView);

        setContentView(layout);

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
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("My Position: %.6f, %.6f\n", myLat, myLon));

        if (rocketPosition != null && System.currentTimeMillis() - rocketLastUpdate < ROCKET_TIMEOUT_MS) {
            sb.append(String.format("Rocket: %.6f, %.6f, %.1fm\n", rocketPosition[0], rocketPosition[1], rocketPosition[2]));
            double speed = Math.sqrt(rocketVelocity[0]*rocketVelocity[0] + rocketVelocity[1]*rocketVelocity[1] + rocketVelocity[2]*rocketVelocity[2]);
            sb.append(String.format("Speed: %.1f m/s\n", speed));
        } else {
            sb.append("Rocket: Unknown\n");
        }

        sb.append(String.format("Observers: %d", allObservers.size()));
        infoText.setText(sb.toString());

        mapView.updatePositions(myLat, myLon, rocketPosition, rocketVelocity, allObservers);
    }

    private final NetworkManager.TrackingDataListener networkListener = new NetworkManager.TrackingDataListener() {
        @Override
        public void onTrackingDataReceived(TrackingData data) {
            if (data.rocketDetected) {
                float[] newPos = new float[]{(float) data.latitude, (float) data.longitude, (float) data.altitude};
                long now = System.currentTimeMillis();

                synchronized (observersLock) {
                    if (rocketPosition != null && !positionHistory.isEmpty()) {
                        long prevTime = timeHistory.get(timeHistory.size() - 1);
                        double dt = (now - prevTime) / 1000.0;
                        if (dt > 0.01) {
                            float[] vel = new float[]{
                                (float) ((newPos[0] - rocketPosition[0]) / dt * 111320),
                                (float) ((newPos[1] - rocketPosition[1]) / dt * 111320 * Math.cos(Math.toRadians(rocketPosition[0]))),
                                (float) ((newPos[2] - rocketPosition[2]) / dt)
                            };
                            rocketVelocity[0] = (rocketVelocity[0] * 0.7f + vel[0] * 0.3f);
                            rocketVelocity[1] = (rocketVelocity[1] * 0.7f + vel[1] * 0.3f);
                            rocketVelocity[2] = (rocketVelocity[2] * 0.7f + vel[2] * 0.3f);
                        }
                    }

                    rocketPosition = newPos;
                    rocketLastUpdate = now;

                    positionHistory.add(newPos);
                    timeHistory.add(now);
                    while (positionHistory.size() > HISTORY_SIZE) {
                        positionHistory.remove(0);
                        timeHistory.remove(0);
                    }
                }

                observerTimestamps.put(data.deviceId, new long[]{System.currentTimeMillis(), data.timestamp});
                synchronized (observersLock) {
                    allObservers.add(data);
                }

                long now = System.currentTimeMillis();
                synchronized (observersLock) {
                    allObservers.removeIf(d -> {
                        long[] ts = observerTimestamps.get(d.deviceId);
                        return ts != null && now - ts[0] > 10000;
                    });
                }
            }

        @Override
        public void onClientConnected(String clientId) {}

        @Override
        public void onClientDisconnected(String clientId) {}

        @Override
        public void onConnectionStatusChanged(boolean connected, String status) {}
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
    public void onLocationChanged(Location location) {}

    private class MapView extends View {
        private double centerLat = 0;
        private double centerLon = 0;
        private float[] rocketPos;
        private float[] rocketVel;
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

        public void updatePositions(double myLat, double myLon, float[] rocketPos, float[] rocketVel, List<TrackingData> observers) {
            this.centerLat = myLat;
            this.centerLon = myLon;
            this.rocketPos = rocketPos;
            this.rocketVel = rocketVel;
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

            if (rocketPos != null && System.currentTimeMillis() - rocketLastUpdate < ROCKET_TIMEOUT_MS) {
                drawRocketZone(canvas, cx, cy, pixelsPerDegLat, pixelsPerDegLon);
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

        private void drawRocketZone(Canvas canvas, float cx, float cy, double ppdLat, double ppdLon) {
            double dLat = rocketPos[0] - centerLat;
            double dLon = rocketPos[1] - centerLon;
            float rx = (float) (cx + dLon * ppdLon);
            float ry = (float) (cy - dLat * ppdLat);

            canvas.drawCircle(rx, ry, 25, rocketPaint);

            if (rocketVel == null) return;

            double speed = Math.sqrt(rocketVel[0]*rocketVel[0] + rocketVel[1]*rocketVel[1] + rocketVel[2]*rocketVel[2]);
            if (speed < 1) return;

            double projectionTime = 60;
            double distanceMeters = speed * projectionTime;
            double zoneRadiusDeg = (distanceMeters * 0.3) / METERS_PER_DEG_LAT;
            float zoneRadiusPx = (float) (zoneRadiusDeg * ppdLat);

            Path zonePath = new Path();
            zonePath.addCircle(rx, ry, zoneRadiusPx, Path.Direction.CW);
            canvas.drawPath(zonePath, zonePaint);

            double velLat = rocketVel[0] / METERS_PER_DEG_LAT;
            double velLon = rocketVel[1] / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(centerLat)));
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
