package com.example.helloworld;

public class TrackingData {
    public String deviceId;
    public String rocketId;
    public long timestamp;
    public boolean rocketDetected;
    public float rayX;
    public float rayY;
    public float rayZ;
    public float azimuth;
    public float pitch;
    public float roll;
    public double latitude;
    public double longitude;
    public double altitude;
    public float velocityX;
    public float velocityY;
    public float velocityZ;

    public TrackingData() {}

    public TrackingData(String rocketId, String deviceId, boolean rocketDetected, float[] rayDirection, float azimuth, float pitch, double latitude, double longitude, double altitude, float velocityX, float velocityY, float velocityZ) {
        this.rocketId = rocketId;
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
        this.roll = 0;
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitude = altitude;
        this.velocityX = velocityX;
        this.velocityY = velocityY;
        this.velocityZ = velocityZ;
    }

    public float[] getRayDirection() {
        return new float[] { rayX, rayY, rayZ };
    }

    public float[] getPosition() {
        return new float[] { (float) latitude, (float) longitude, (float) altitude };
    }
}
