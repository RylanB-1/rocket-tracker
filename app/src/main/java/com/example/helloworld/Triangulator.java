package com.example.helloworld;

import java.util.ArrayList;
import java.util.List;
import android.util.Log;

public class Triangulator {
    private static final String TAG = "Triangulator";
    private static final long DATA_TIMEOUT_MS = 2000;

    private List<TrackingData> recentData = new ArrayList<>();

    public void addTrackingData(TrackingData data) {
        long now = System.currentTimeMillis();
        recentData.removeIf(d -> now - d.timestamp > DATA_TIMEOUT_MS);
        if (data.rocketDetected) {
            recentData.add(data);
        }
    }

    public float[] getTriangulatedPosition() {
        if (recentData.size() < 2) {
            return null;
        }

        List<TrackingData> detections = new ArrayList<>(recentData);
        for (TrackingData d : detections) {
            if (!d.rocketDetected) {
                detections.remove(d);
            }
        }

        if (detections.size() < 2) {
            return null;
        }

        float[] result = leastSquaresTriangulation(detections);
        if (result != null) {
            Log.d(TAG, String.format("Triangulated position: (%.2f, %.2f, %.2f)", result[0], result[1], result[2]));
        }
        return result;
    }

    private float[] leastSquaresTriangulation(List<TrackingData> detections) {
        if (detections.size() < 2) return null;

        int n = detections.size();
        float[][] A = new float[n * 3][3];
        float[] b = new float[n * 3];

        for (int i = 0; i < n; i++) {
            TrackingData d = detections.get(i);
            float[] ray = d.getRayDirection();

            float rx = ray[0];
            float ry = ray[1];
            float rz = ray[2];

            float px = 0;
            float py = 0;
            float pz = 0;

            A[i * 3][0] = rx;
            A[i * 3][1] = ry;
            A[i * 3][2] = rz;
            b[i * 3] = 0;

            A[i * 3 + 1][0] = rx * rx - 1;
            A[i * 3 + 1][1] = rx * ry;
            A[i * 3 + 1][2] = rx * rz;
            b[i * 3 + 1] = -px * (rx * rx - 1) - py * (rx * ry) - pz * (rx * rz);

            A[i * 3 + 2][0] = rx * ry;
            A[i * 3 + 2][1] = rx * rz;
            A[i * 3 + 2][2] = ry * rz - 1;
            b[i * 3 + 2] = -px * (rx * ry) - py * (ry * rz - 1) - pz * (rx * rz);
        }

        float[] x = solveLeastSquares(A, b);
        return x;
    }

    private float[] solveLeastSquares(float[][] A, float[] b) {
        int m = A.length;
        int n = A[0].length;

        float[][] ATA = new float[n][n];
        float[] ATb = new float[n];

        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                float sum = 0;
                for (int k = 0; k < m; k++) {
                    sum += A[k][i] * A[k][j];
                }
                ATA[i][j] = sum;
            }
            float sum = 0;
            for (int k = 0; k < m; k++) {
                sum += A[k][i] * b[k];
            }
            ATb[i] = sum;
        }

        float[] result = gaussJordan(ATA, ATb);
        return result;
    }

    private float[] gaussJordan(float[][] a, float[] b) {
        int n = b.length;

        for (int i = 0; i < n; i++) {
            int maxRow = i;
            for (int k = i + 1; k < n; k++) {
                if (Math.abs(a[k][i]) > Math.abs(a[maxRow][i])) {
                    maxRow = k;
                }
            }

            float[] tempA = a[i];
            a[i] = a[maxRow];
            a[maxRow] = tempA;
            float tempB = b[i];
            b[i] = b[maxRow];
            b[maxRow] = tempB;

            if (Math.abs(a[i][i]) < 1e-10) {
                continue;
            }

            float pivot = a[i][i];
            for (int j = i; j < n; j++) {
                a[i][j] /= pivot;
            }
            b[i] /= pivot;

            for (int k = 0; k < n; k++) {
                if (k != i) {
                    float factor = a[k][i];
                    for (int j = i; j < n; j++) {
                        a[k][j] -= factor * a[i][j];
                    }
                    b[k] -= factor * b[i];
                }
            }
        }

        return b;
    }

    public int getConnectedCount() {
        long now = System.currentTimeMillis();
        recentData.removeIf(d -> now - d.timestamp > DATA_TIMEOUT_MS);
        return recentData.size();
    }

    public List<TrackingData> getRecentData() {
        long now = System.currentTimeMillis();
        List<TrackingData> valid = new ArrayList<>();
        for (TrackingData d : recentData) {
            if (now - d.timestamp < DATA_TIMEOUT_MS) {
                valid.add(d);
            }
        }
        return valid;
    }
}
