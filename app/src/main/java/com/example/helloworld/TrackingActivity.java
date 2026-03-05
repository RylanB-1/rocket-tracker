package com.example.helloworld;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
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

    private PreviewView previewView;
    private TextView angleText;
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

    private float[] rayDirection = new float[3];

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

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);

        cameraExecutor = Executors.newSingleThreadExecutor();

        startCamera();
    }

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
        Mat mat = new Mat();
        Utils.bitmapToMat(bitmapFromImage(image), mat);

        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGBA2RGB);

        Mat hsv = new Mat();
        Imgproc.cvtColor(mat, hsv, Imgproc.COLOR_RGB2HSV);

        Scalar lowerWhite = new Scalar(0, 0, 200);
        Scalar upperWhite = new Scalar(180, 50, 255);
        Mat mask = new Mat();
        Core.inRange(hsv, lowerWhite, upperWhite, mask);

        Mat hierarchy = new Mat();
        List<MatOfPoint> contours = new java.util.ArrayList<>();
        Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);

        rocketDetected = false;
        for (MatOfPoint contour : contours) {
            double area = Imgproc.contourArea(contour);
            if (area > 500) {
                org.opencv.core.Rect rect = Imgproc.boundingRect(contour);
                rocketPosition[0] = rect.x + rect.width / 2;
                rocketPosition[1] = rect.y + rect.height / 2;
                rocketDetected = true;
                break;
            }
        }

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
