package com.example.helloworld;

import android.graphics.Bitmap;
import android.util.Log;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class MotionDetector {
    private static final String TAG = "MotionDetector";

    private Mat previousFrame;
    private Mat grayPrevious;
    private float minArea = 300;
    private float maxMovementSpeed = 500;

    public interface MotionListener {
        void onMotionDetected(float x, float y, float vx, float vy, long timestamp);
    }

    private MotionListener listener;

    public void setListener(MotionListener listener) {
        this.listener = listener;
    }

    public void processFrame(Bitmap bitmap, long timestamp) {
        Mat currentFrame = new Mat();
        Utils.bitmapToMat(bitmap, currentFrame);

        Mat gray = new Mat();
        Imgproc.cvtColor(currentFrame, gray, Imgproc.COLOR_RGBA2GRAY);
        Imgproc.GaussianBlur(gray, gray, new org.opencv.core.Size(21, 21), 0);

        if (previousFrame != null) {
            Mat diff = new Mat();
            Core.absdiff(gray, grayPrevious, diff);

            Mat threshold = new Mat();
            Imgproc.threshold(diff, threshold, 25, 255, Imgproc.THRESH_BINARY);

            Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new org.opencv.core.Size(5, 5));
            Imgproc.morphologyEx(threshold, threshold, Imgproc.MORPH_OPEN, kernel);

            List<MatOfPoint> contours = new ArrayList<>();
            Mat hierarchy = new Mat();
            Imgproc.findContours(threshold, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);

            if (!contours.isEmpty()) {
                MatOfPoint largest = contours.stream()
                        .max(Comparator.comparingDouble(c -> Imgproc.contourArea(c)))
                        .orElse(null);

                if (largest != null) {
                    double area = Imgproc.contourArea(largest);
                    if (area > minArea) {
                        Rect rect = Imgproc.boundingRect(largest);
                        float centerX = rect.x + rect.width / 2f;
                        float centerY = rect.y + rect.height / 2f;

                        Log.d(TAG, "Motion detected at: (" + centerX + ", " + centerY + ") area: " + area);

                        if (listener != null) {
                            listener.onMotionDetected(centerX, centerY, 0, 0, timestamp);
                        }
                    }
                }
            }

            threshold.release();
            hierarchy.release();
            diff.release();
        }

        if (previousFrame != null) {
            previousFrame.release();
        }
        previousFrame = currentFrame;
        grayPrevious = gray;
        currentFrame.release();
    }

    public void release() {
        if (previousFrame != null) {
            previousFrame.release();
            previousFrame = null;
        }
        if (grayPrevious != null) {
            grayPrevious.release();
            grayPrevious = null;
        }
    }
}
