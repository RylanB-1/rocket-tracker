package com.example.helloworld;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TrackingActivity extends AppCompatActivity implements SensorEventListener {
    private static final String TAG = "TrackingActivity";
    private static final int GPS_PERMISSION_REQUEST = 1001;
    private static final int CAMERA_PERMISSION_REQUEST = 1002;
    private static final int WIFI_PERMISSION_REQUEST = 1003;

    private PreviewView previewView;
    private TextView angleText;
    private TextView networkStatusText;
    private TextView triangulationText;
    private TextView rocketsText;
    private Button addRocketButton;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor magnetometer;

    private float[] gravity;
    private float[] geomagnetic;
    private float azimuth = 0;
    private float pitch = 0;
    private float roll = 0;

    private ExecutorService cameraExecutor;

    private float[] rayDirection = new float[3];

    private NetworkManager networkManager;
    private Triangulator triangulator;
    private Handler dataBroadcastHandler;
    private boolean isNetworkActive = false;

    private Map<String, TrackedRocket> trackedRockets = new HashMap<>();
    private String selectedRocketId = null;

    private KalmanTracker kalmanTracker;
    private MotionDetector motionDetector;
    private GPSTracker gpsTracker;
    private double currentLat = 0;
    private double currentLon = 0;
    private double currentAlt = 0;
    private float currentVelX = 0;
    private float currentVelY = 0;

    static {
        if (!OpenCVLoader.initDebug()) {
            Log.e(TAG, "OpenCV initialization failed");
        } else {
            Log.d(TAG, "OpenCV initialized successfully");
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tracking);

        previewView = findViewById(R.id.previewView);
        angleText = findViewById(R.id.angleText);
        networkStatusText = findViewById(R.id.networkStatusText);
        triangulationText = findViewById(R.id.triangulationText);
        rocketsText = findViewById(R.id.rocketsText);
        addRocketButton = findViewById(R.id.addRocketButton);

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);

        cameraExecutor = Executors.newSingleThreadExecutor();

        networkManager = NetworkManager.getInstance();
        networkManager.setListener(networkListener);

        triangulator = new Triangulator();

        kalmanTracker = new KalmanTracker();
        motionDetector = new MotionDetector();
        motionDetector.setListener(motionListener);

        gpsTracker = new GPSTracker(this);
        gpsTracker.setListener(locationListener);

        addRocketButton.setOnClickListener(v -> showAddRocketDialog());

        requestGPSPermission();
        requestCameraPermission();
        requestWifiDirectPermission();

        dataBroadcastHandler = new Handler(Looper.getMainLooper());
        dataBroadcastHandler.postDelayed(broadcastRunnable, 100);

        startCamera();
    }

    private void requestGPSPermission() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, GPS_PERMISSION_REQUEST);
        } else {
            gpsTracker.startTracking();
        }
    }

    private void requestCameraPermission() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST);
        } else {
            startCamera();
        }
    }

    private void requestWifiDirectPermission() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}, WIFI_PERMISSION_REQUEST);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == GPS_PERMISSION_REQUEST) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                gpsTracker.startTracking();
            } else {
                Log.w(TAG, "GPS permission denied");
            }
        } else if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                Log.w(TAG, "Camera permission denied");
            }
        }
    }

    private final GPSTracker.LocationUpdateListener locationListener = new GPSTracker.LocationUpdateListener() {
        @Override
        public void onLocationUpdate(double lat, double lon, double alt) {
            currentLat = lat;
            currentLon = lon;
            currentAlt = alt;
        }
    };

    private final MotionDetector.MotionListener motionListener = new MotionDetector.MotionListener() {
        @Override
        public void onMotionDetected(float x, float y, float vx, float vy, long timestamp) {
            runOnUiThread(() -> {
                if (trackedRockets.isEmpty()) {
                    showRocketConfirmationDialog(x, y);
                } else {
                    TrackedRocket rocket = getSelectedRocket();
                    if (rocket != null) {
                        rocket.kalmanTracker.update(x, y, timestamp);
                        float[] pos = rocket.kalmanTracker.getPosition();
                        float[] vel = rocket.kalmanTracker.getVelocity();
                        rocket.position[0] = (int) pos[0];
                        rocket.position[1] = (int) pos[1];
                        currentVelX = vel[0];
                        currentVelY = vel[1];
                        updateRocketsDisplay();
                    }
                }
            });
        }
    };

    private void showRocketConfirmationDialog(float x, float y) {
        EditText input = new EditText(this);
        input.setHint("Rocket name");
        input.setText("Rocket " + (trackedRockets.size() + 1));

        new MaterialAlertDialogBuilder(this)
                .setTitle("New Rocket Detected")
                .setMessage("Motion detected at position (" + String.format("%.0f", x) + ", " + String.format("%.0f", y) + ")")
                .setView(input)
                .setPositiveButton("Track", (dialog, which) -> {
                    String rocketName = input.getText().toString().trim();
                    if (rocketName.isEmpty()) {
                        rocketName = "Rocket " + (trackedRockets.size() + 1);
                    }
                    addNewRocket(rocketName, x, y);
                })
                .setNegativeButton("Ignore", (dialog, which) -> {
                })
                .show();
    }

    private void showAddRocketDialog() {
        EditText input = new EditText(this);
        input.setHint("Rocket name");
        input.setText("Rocket " + (trackedRockets.size() + 1));

        new MaterialAlertDialogBuilder(this)
                .setTitle("Add Rocket")
                .setMessage("Enter a name for this rocket")
                .setView(input)
                .setPositiveButton("Add", (dialog, which) -> {
                    String rocketName = input.getText().toString().trim();
                    if (rocketName.isEmpty()) {
                        rocketName = "Rocket " + (trackedRockets.size() + 1);
                    }
                    addNewRocket(rocketName, 0, 0);
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                })
                .show();
    }

    private void addNewRocket(String name, float x, float y) {
        String rocketId = UUID.randomUUID().toString().substring(0, 8);
        TrackedRocket rocket = new TrackedRocket(rocketId, name);
        
        if (x > 0 && y > 0) {
            rocket.kalmanTracker.init(x, y, System.currentTimeMillis());
            rocket.isDetected = true;
        }
        
        trackedRockets.put(rocketId, rocket);
        selectedRocketId = rocketId;
        updateRocketsDisplay();
    }

    private TrackedRocket getSelectedRocket() {
        if (selectedRocketId != null) {
            return trackedRockets.get(selectedRocketId);
        }
        return null;
    }

    private void updateRocketsDisplay() {
        if (trackedRockets.isEmpty()) {
            rocketsText.setText("No rockets detected");
        } else {
            StringBuilder sb = new StringBuilder();
            for (TrackedRocket rocket : trackedRockets.values()) {
                sb.append(rocket.name);
                if (rocket.isDetected) {
                    sb.append(" ✓");
                }
                sb.append("\n");
            }
            rocketsText.setText(sb.toString().trim());
        }
    }

    private final Runnable broadcastRunnable = new Runnable() {
        @Override
        public void run() {
            if (isNetworkActive && networkManager.isConnected()) {
                for (TrackedRocket rocket : trackedRockets.values()) {
                    TrackingData data = new TrackingData(
                            rocket.id,
                            networkManager.getDeviceId(),
                            rocket.isDetected,
                            rayDirection,
                            azimuth,
                            pitch,
                            currentLat,
                            currentLon,
                            currentAlt,
                            currentVelX,
                            currentVelY,
                            0f
                    );
                    networkManager.broadcastTrackingData(data);
                }

                float[] position = triangulator.getTriangulatedPosition();
                updateTriangulationDisplay(position);
            }
            dataBroadcastHandler.postDelayed(this, 100);
        }
    };

    private void updateTriangulationDisplay(float[] position) {
        StringBuilder sb = new StringBuilder();
        sb.append("Network:\n");

        int connected = triangulator.getConnectedCount();
        sb.append(String.format("Connected: %d\n", connected));

        if (position != null) {
            sb.append("\nTriangulated Position:\n");
            sb.append(String.format("X: %.2f m\n", position[0]));
            sb.append(String.format("Y: %.2f m\n", position[1]));
            sb.append(String.format("Z: %.2f m", position[2]));
            triangulationText.setText(sb.toString());
        } else {
            triangulationText.setText(sb.toString() + "\nWaiting for more observers...");
        }
    }

    private NetworkManager.TrackingDataListener networkListener = new NetworkManager.TrackingDataListener() {
        @Override
        public void onTrackingDataReceived(TrackingData data) {
            triangulator.addTrackingData(data);
        }

        @Override
        public void onClientConnected(String clientId) {
            runOnUiThread(() -> networkStatusText.append("\nClient connected: " + clientId));
        }

        @Override
        public void onClientDisconnected(String clientId) {
            runOnUiThread(() -> networkStatusText.append("\nClient disconnected: " + clientId));
        }

        @Override
        public void onConnectionStatusChanged(boolean connected, String status) {
            runOnUiThread(() -> {
                networkStatusText.setText(status);
                isNetworkActive = connected;
            });
        }
    };

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                imageAnalysis.setAnalyzer(cameraExecutor, image -> analyzeFrame(image));

                CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);

            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Camera initialization failed", e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void analyzeFrame(ImageProxy image) {
        android.graphics.Bitmap bitmap = bitmapFromImage(image);
        motionDetector.processFrame(bitmap, System.currentTimeMillis());
        image.close();
    }

    private android.graphics.Bitmap bitmapFromImage(ImageProxy image) {
        android.graphics.Bitmap bitmap = image.toBitmap();
        return bitmap;
    }

    @Override
    protected void onResume() {
        super.onResume();
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
        sensorManager.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_UI);
    }

    @Override
    protected void onPause() {
        super.onPause();
        sensorManager.unregisterListener(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        networkManager.stopAll();
        dataBroadcastHandler.removeCallbacks(broadcastRunnable);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            gravity = event.values.clone();
        } else if (event.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
            geomagnetic = event.values.clone();
        }

        if (gravity != null && geomagnetic != null) {
            float[] R = new float[9];
            float[] I = new float[9];
            if (SensorManager.getRotationMatrix(R, I, gravity, geomagnetic)) {
                float[] orientation = new float[3];
                SensorManager.getOrientation(R, orientation);

                azimuth = (float) Math.toDegrees(orientation[0]);
                pitch = (float) Math.toDegrees(orientation[1]);
                roll = (float) Math.toDegrees(orientation[2]);

                if (azimuth < 0) azimuth += 360;

                updateAngleDisplay();
            }
        }
    }

    private void updateAngleDisplay() {
        StringBuilder sb = new StringBuilder();
        sb.append("Phone Orientation:\n");
        sb.append(String.format("Azimuth: %.1f deg\n", azimuth));
        sb.append(String.format("Pitch: %.1f deg\n", pitch));
        sb.append(String.format("Roll: %.1f deg\n\n", roll));

        TrackedRocket rocket = getSelectedRocket();
        if (rocket != null && rocket.isDetected) {
            float viewWidth = previewView.getWidth();
            float viewHeight = previewView.getHeight();

            if (viewWidth <= 0 || viewHeight <= 0) return;

            float normalizedX = (rocket.position[0] / viewWidth) * 2 - 1;
            float normalizedY = (rocket.position[1] / viewHeight) * 2 - 1;

            float horizontalAngle = azimuth + normalizedX * 30;
            float verticalAngle = pitch - normalizedY * 20;

            float fovHorizontal = 60f;
            float fovVertical = 45f;
            float angleX = (float) Math.toRadians(horizontalAngle - azimuth);
            float angleY = (float) Math.toRadians(verticalAngle - pitch);

            rayDirection[0] = (float) (Math.cos(angleY) * Math.sin(angleX));
            rayDirection[1] = (float) Math.sin(angleY);
            rayDirection[2] = (float) (Math.cos(angleY) * Math.cos(angleX));

            sb.append(rocket.name).append(" Detected!\n");
            sb.append(String.format("Horizontal: %.1f deg\n", horizontalAngle));
            sb.append(String.format("Vertical: %.1f deg\n\n", verticalAngle));
            sb.append("3D Ray (world coords):\n");
            sb.append(String.format("X: %.3f\n", rayDirection[0]));
            sb.append(String.format("Y: %.3f\n", rayDirection[1]));
            sb.append(String.format("Z: %.3f\n", rayDirection[2]));
        } else {
            sb.append("Rocket: Not detected");
        }

        angleText.setText(sb.toString());
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private static class TrackedRocket {
        String id;
        String name;
        int[] position = new int[2];
        boolean isDetected = false;
        KalmanTracker kalmanTracker = new KalmanTracker();

        TrackedRocket(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }
}
