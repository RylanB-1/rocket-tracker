package com.example.helloworld;

import android.util.Log;

public class KalmanTracker {
    private static final String TAG = "KalmanTracker";

    private KalmanFilter xFilter;
    private KalmanFilter yFilter;
    private long lastTimestamp;
    private boolean isTracking = false;
    private int trackId = -1;

    public KalmanTracker() {
        xFilter = new KalmanFilter();
        yFilter = new KalmanFilter();
    }

    public void init(float x, float y, long timestamp) {
        xFilter.init(x);
        yFilter.init(y);
        lastTimestamp = timestamp;
        isTracking = true;
    }

    public void update(float x, float y, long timestamp) {
        if (!isTracking) {
            init(x, y, timestamp);
            return;
        }

        float dt = (timestamp - lastTimestamp) / 1000.0f;
        if (dt > 0) {
            xFilter.predict(dt);
            yFilter.predict(dt);

            xFilter.update(x);
            yFilter.update(y);
        }
        lastTimestamp = timestamp;
    }

    public float[] getPosition() {
        return new float[] { xFilter.getPosition(), yFilter.getPosition() };
    }

    public float[] getVelocity() {
        return new float[] { xFilter.getVelocity(), yFilter.getVelocity() };
    }

    public void stop() {
        isTracking = false;
    }

    public boolean isTracking() {
        return isTracking;
    }

    public void setTrackId(int id) {
        this.trackId = id;
    }

    public int getTrackId() {
        return trackId;
    }

    private static class KalmanFilter {
        private float x = 0;
        private float v = 0;
        private float q = 1.0f;
        private float r = 10.0f;
        private float p = 1.0f;
        private float lastDt = 1.0f / 30.0f;

        public void init(float position) {
            this.x = position;
            this.v = 0;
            this.p = 1.0f;
        }

        public void predict(float dt) {
            x = x + v * dt;
            p = p + dt * dt * q;
            lastDt = dt;
        }

        public void update(float measurement) {
            float k = p / (p + r);
            x = x + k * (measurement - x);
            p = (1 - k) * p;
            v = (x - v) / (Math.abs(lastDt) > 0.001f ? lastDt : 1.0f / 30.0f);
        }

        public float getPosition() {
            return x;
        }

        public float getVelocity() {
            return v;
        }
    }
}
