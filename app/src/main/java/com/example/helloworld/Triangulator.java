package com.example.helloworld;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import android.util.Log;

public class Triangulator {
    private static final String TAG = "Triangulator";
    private static final long DATA_TIMEOUT_MS = 2000;
    private static final int RANSAC_ITERATIONS = 100;
    private static final float RANSAC_THRESHOLD = 10.0f;

    private final List<TrackingData> recentData = new ArrayList<>();
    private final Object dataLock = new Object();

    public void addTrackingData(TrackingData data) {
        long now = System.currentTimeMillis();
        synchronized (dataLock) {
            recentData.removeIf(d -> now - d.timestamp > DATA_TIMEOUT_MS);
            if (data.rocketDetected) {
                recentData.add(data);
            }
        }
    }

    public float[] getTriangulatedPosition() {
        List<TrackingData> detections;
        synchronized (dataLock) {
            detections = new ArrayList<>(recentData);
        }
        detections.removeIf(d -> !d.rocketDetected);

        if (detections.size() < 2) {
            return null;
        }

        float[] result = ransacTriangulation(detections);
        if (result != null) {
            double[] gpsResult = localToGPS(result[0], result[1], result[2], detections);
            Log.d(TAG, String.format("Triangulated position: (%.6f, %.6f, %.2f)", 
                    gpsResult[0], gpsResult[1], gpsResult[2]));
            return new float[] { (float)gpsResult[0], (float)gpsResult[1], (float)gpsResult[2] };
        }
        return null;
    }

    private double[] localToGPS(float x, float y, float z, List<TrackingData> observations) {
        if (observations.isEmpty()) {
            return new double[] { x, y, z };
        }
        
        TrackingData first = observations.get(0);
        double lat = first.latitude + (y / 111320.0);
        double lon = first.longitude + (x / (111320.0 * Math.cos(Math.toRadians(first.latitude))));
        double alt = first.altitude + z;
        
        return new double[] { lat, lon, alt };
    }

    private float[] gpsToLocal(double lat, double lon, double alt, TrackingData origin) {
        float x = (float) ((lon - origin.longitude) * 111320.0 * Math.cos(Math.toRadians(origin.latitude)));
        float y = (float) ((lat - origin.latitude) * 111320.0);
        float z = (float) (alt - origin.altitude);
        return new float[] { x, y, z };
    }

    private float[] ransacTriangulation(List<TrackingData> detections) {
        if (detections.size() < 2) return null;

        Random rand = new Random();
        float[] bestResult = null;
        int bestInliers = 0;

        for (int iter = 0; iter < RANSAC_ITERATIONS; iter++) {
            if (detections.size() < 2) break;
            
            int idx1 = rand.nextInt(detections.size());
            int idx2 = (idx1 + 1 + rand.nextInt(detections.size() - 1)) % detections.size();
            
            TrackingData d1 = detections.get(idx1);
            TrackingData d2 = detections.get(idx2);

            float[] candidate = triangulateTwoObservations(d1, d2);
            if (candidate == null) continue;

            int inliers = countInliers(candidate, detections);

            if (inliers > bestInliers) {
                bestInliers = inliers;
                bestResult = candidate;
            }
        }

        if (bestInliers >= 2 && bestResult != null) {
            return leastSquaresRefine(bestResult, detections);
        }

        return null;
    }

    private float[] triangulateTwoObservations(TrackingData d1, TrackingData d2) {
        float[] p1 = gpsToLocal(d1.latitude, d1.longitude, d1.altitude, d1);
        float[] p2 = gpsToLocal(d2.latitude, d2.longitude, d2.altitude, d1);

        float[] r1 = d1.getRayDirection();
        float[] r2 = d2.getRayDirection();

        float[] diff = new float[] { p2[0] - p1[0], p2[1] - p1[1], p2[2] - p1[2] };

        float a = r1[0] * r1[0] + r1[1] * r1[1] + r1[2] * r1[2];
        float b = r2[0] * r2[0] + r2[1] * r2[1] + r2[2] * r2[2];
        float c = -2 * (r1[0] * r2[0] + r1[1] * r2[1] + r1[2] * r2[2]);
        float d = 2 * (r1[0] * diff[0] + r1[1] * diff[1] + r1[2] * diff[2]);
        float e = 2 * (r2[0] * diff[0] + r2[1] * diff[1] + r2[2] * diff[2]);
        float f = diff[0] * diff[0] + diff[1] * diff[1] + diff[2] * diff[2];

        float denom = 4 * a * b - c * c;
        if (Math.abs(denom) < 1e-10) return null;

        float t1 = (2 * b * d - c * e) / denom;
        float t2 = (2 * a * e - c * d) / denom;

        if (t1 <= 0 || t2 <= 0) {
            t1 = Math.max(t1, 1.0f);
            t2 = Math.max(t2, 1.0f);
        }

        float[] intersection1 = new float[] { 
            p1[0] + t1 * r1[0], 
            p1[1] + t1 * r1[1], 
            p1[2] + t1 * r1[2] 
        };

        float[] intersection2 = new float[] { 
            p2[0] + t2 * r2[0], 
            p2[1] + t2 * r2[1], 
            p2[2] + t2 * r2[2] 
        };

        return new float[] {
            (intersection1[0] + intersection2[0]) / 2,
            (intersection1[1] + intersection2[1]) / 2,
            (intersection1[2] + intersection2[2]) / 2
        };
    }

    private int countInliers(float[] position, List<TrackingData> detections) {
        int inliers = 0;
        for (TrackingData d : detections) {
            float[] obsPos = gpsToLocal(d.latitude, d.longitude, d.altitude, d);
            float[] ray = d.getRayDirection();
            
            float t = ray[0] * (position[0] - obsPos[0]) + 
                      ray[1] * (position[1] - obsPos[1]) + 
                      ray[2] * (position[2] - obsPos[2]);
            
            float[] closestPoint = new float[] {
                obsPos[0] + t * ray[0],
                obsPos[1] + t * ray[1],
                obsPos[2] + t * ray[2]
            };
            
            float distance = (float) Math.sqrt(
                Math.pow(position[0] - closestPoint[0], 2) +
                Math.pow(position[1] - closestPoint[1], 2) +
                Math.pow(position[2] - closestPoint[2], 2)
            );
            
            if (distance < RANSAC_THRESHOLD) {
                inliers++;
            }
        }
        return inliers;
    }

    private float[] leastSquaresRefine(float[] initial, List<TrackingData> detections) {
        int n = detections.size();
        if (n < 2) return initial;

        float[][] A = new float[n * 3][3];
        float[] b = new float[n * 3];

        for (int i = 0; i < n; i++) {
            TrackingData d = detections.get(i);
            float[] obsPos = gpsToLocal(d.latitude, d.longitude, d.altitude, d);
            float[] ray = d.getRayDirection();

            A[i * 3][0] = ray[0];
            A[i * 3][1] = ray[1];
            A[i * 3][2] = ray[2];
            b[i * 3] = ray[0] * obsPos[0] + ray[1] * obsPos[1] + ray[2] * obsPos[2];

            A[i * 3 + 1][0] = ray[0] * ray[0] - 1;
            A[i * 3 + 1][1] = ray[0] * ray[1];
            A[i * 3 + 1][2] = ray[0] * ray[2];
            b[i * 3 + 1] = -obsPos[0] * (ray[0] * ray[0] - 1) - obsPos[1] * (ray[0] * ray[1]) - obsPos[2] * (ray[0] * ray[2]);

            A[i * 3 + 2][0] = ray[0] * ray[1];
            A[i * 3 + 2][1] = ray[1] * ray[1] - 1;
            A[i * 3 + 2][2] = ray[1] * ray[2];
            b[i * 3 + 2] = -obsPos[0] * (ray[0] * ray[1]) - obsPos[1] * (ray[1] * ray[1] - 1) - obsPos[2] * (ray[1] * ray[2]);
        }

        return solveLeastSquares(A, b);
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

        return gaussJordan(ATA, ATb);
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
        synchronized (dataLock) {
            recentData.removeIf(d -> now - d.timestamp > DATA_TIMEOUT_MS);
            return recentData.size();
        }
    }

    public List<TrackingData> getRecentData() {
        long now = System.currentTimeMillis();
        synchronized (dataLock) {
            List<TrackingData> valid = new ArrayList<>();
            for (TrackingData d : recentData) {
                if (now - d.timestamp < DATA_TIMEOUT_MS) {
                    valid.add(d);
                }
            }
            return valid;
        }
    }
}
