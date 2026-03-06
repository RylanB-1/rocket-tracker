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
import com.google.common.util.concurrent.ListenableFuture;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TrackingActivity extends AppCompatActivity implements SensorEventListener {
    private static final String TAG = "TrackingActivity";
    private static final int GPS_PERMISSION_REQUEST = 1001;
    private static final int CAMERA_PERMISSION_REQUEST = 1002;

    private PreviewView previewView;
    private TextView angleText;
    private TextView networkStatusText;
    private TextView triangulationText;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor magnetometer;

    private float[] gravity;
    private float[] geomagnetic;
    private float azimuth = 0;
    private float pitch = 0;
    private float roll = 0;

    private ExecutorService cameraExecutor;
    private int[] rocketPosition = new int[2];
    private boolean rocketDetected = false;
    private boolean userConfirmedRocket = false;

    private float[] rayDirection = new float[3];

    private NetworkManager networkManager;
    private Triangulator triangulator;
    private Handler dataBroadcastHandler;
    private boolean isNetworkActive = false;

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
        requestGPSPermission();
        requestCameraPermission();

        dataBroadcastHandler = new Handler(Looper.getMainLooper());
        dataBroadcastHandler.postDelayed(broadcastRunnable, 100);

        setupNetworkButtons();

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
                if (!userConfirmedRocket) {
                    showRocketConfirmationDialog(x, y);
                } else {
                    kalmanTracker.update(x, y, timestamp);
                    float[] pos = kalmanTracker.getPosition();
                    float[] vel = kalmanTracker.getVelocity();
                    rocketPosition[0] = (int) pos[0];
                    rocketPosition[1] = (int) pos[1];
                    currentVelX = vel[0];
                    currentVelY = vel[1];
                }
            });
        }
    };

    private void showRocketConfirmationDialog(float x, float y) {
        if (rocketDetected) return;

        new AlertDialog.Builder(this)
                .setTitle("Rocket Detected")
                .setMessage("Motion detected at position (" + String.format("%.0f", x) + ", " + String.format("%.0f", y) + "). Is this a rocket?")
                .setPositiveButton("Yes", (dialog, which) -> {
                    userConfirmedRocket = true;
                    rocketDetected = true;
                    kalmanTracker.init(x, y, System.currentTimeMillis());
                    Log.d(TAG, "User confirmed rocket tracking");
                })
                .setNegativeButton("No", (dialog, which) -> {
                    userConfirmedRocket = false;
                    rocketDetected = false;
                    kalmanTracker.stop();
                    Log.d(TAG, "User rejected motion as rocket");
                })
                .setOnDismissListener(dialog -> {
                })
                .show();
    }

    private void setupNetworkButtons() {
        LinearLayout networkLayout = new LinearLayout(this);
        networkLayout.setOrientation(LinearLayout.HORIZONTAL);
        networkLayout.setPadding(16, 16, 16, 16);

        EditText codeInput = new EditText(this);
        codeInput.setHint("4-digit code");
        codeInput.setWidth(300);

        Button hostButton = new Button(this);
        hostButton.setText("Host");
        hostButton.setOnClickListener(v -> {
            networkManager.startHost();
            isNetworkActive = true;
        });

        Button joinButton = new Button(this);
        joinButton.setText("Join");
        joinButton.setOnClickListener(v -> {
            String code = codeInput.getText().toString().trim();
            if (code.length() == 4) {
                networkManager.joinWithCode(code);
                isNetworkActive = true;
            } else {
                networkStatusText.setText("Enter a 4-digit code");
            }
        });

        Button disconnectButton = new Button(this);
        disconnectButton.setText("Disconnect");
        disconnectButton.setOnClickListener(v -> {
            networkManager.stopAll();
            isNetworkActive = false;
            networkStatusText.setText("Disconnected");
        });

        networkLayout.addView(codeInput);
        networkLayout.addView(hostButton);
        networkLayout.addView(joinButton);
        networkLayout.addView(disconnectButton);

        LinearLayout mainLayout = findViewById(R.id.mainLayout);
        mainLayout.addView(networkLayout, 0);
    }

    private final Runnable broadcastRunnable = new Runnable() {
        @Override
        public void run() {
            if (isNetworkActive && networkManager.isConnected()) {
                TrackingData data = new TrackingData(
                        networkManager.getDeviceId(),
                        rocketDetected,
                        rayDirection,
                        azimuth,
                        pitch,
                        roll,
                        currentLat,
                        currentLon,
                        currentAlt,
                        currentVelX,
                        currentVelY,
                        0f
                );
                networkManager.broadcastTrackingData(data);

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
            runOnUiThread(() -> networkStatusText.setText(status));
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
        Bitmap bitmap = bitmapFromImage(image);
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

        if (rocketDetected) {
            float viewWidth = previewView.getWidth();
            float viewHeight = previewView.getHeight();

            if (viewWidth <= 0 || viewHeight <= 0) return;

            float normalizedX = (rocketPosition[0] / viewWidth) * 2 - 1;
            float normalizedY = (rocketPosition[1] / viewHeight) * 2 - 1;

            float horizontalAngle = azimuth + normalizedX * 30;
            float verticalAngle = pitch - normalizedY * 20;

            float fovHorizontal = 60f;
            float fovVertical = 45f;
            float angleX = (float) Math.toRadians(horizontalAngle - azimuth);
            float angleY = (float) Math.toRadians(verticalAngle - pitch);

            rayDirection[0] = (float) (Math.cos(angleY) * Math.sin(angleX));
            rayDirection[1] = (float) Math.sin(angleY);
            rayDirection[2] = (float) (Math.cos(angleY) * Math.cos(angleX));

            sb.append("Rocket Detected!\n");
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
}
