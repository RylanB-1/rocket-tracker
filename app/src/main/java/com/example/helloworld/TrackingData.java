package com.example.helloworld;

public class TrackingData {
    public String deviceId;
    public long timestamp;
    public boolean rocketDetected;
    public float rayX;
    public float rayY;
    public float rayZ;
    public float azimuth;
    public float pitch;
    public float roll;

    public TrackingData() {}

    public TrackingData(String deviceId, boolean rocketDetected, float[] rayDirection, float azimuth, float pitch, float roll) {
        this.deviceId = deviceId;
        this.timestamp = System.currentTimeMillis();
        this.rocketDetected = rocketDetected;
        if (rayDirection != null && rayDirection.length >= 3) {
            this.rayX = rayDirection[0];
            this.rayY = rayDirection[1];
            this.rayZ = rayDirection[2];
        }
        this.azimuth = azimuth;
        this.pitch = pitch;
        this.roll = roll;
    }

    public float[] getRayDirection() {
        return new float[] { rayX, rayY, rayZ };
    }
}
