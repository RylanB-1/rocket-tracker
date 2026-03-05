package com.example.helloworld;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.util.Log;
import androidx.core.app.ActivityCompat;

public class GPSTracker implements LocationListener {
    private static final String TAG = "GPSTracker";

    private final LocationManager locationManager;
    private final Context context;
    private Location lastLocation;
    private boolean isTracking = false;

    public interface LocationUpdateListener {
        void onLocationUpdate(double lat, double lon, double alt);
    }

    private LocationUpdateListener listener;

    public GPSTracker(Context context) {
        this.context = context;
        this.locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    public void setListener(LocationUpdateListener listener) {
        this.listener = listener;
    }

    public void startTracking() {
        if (isTracking) return;

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "GPS permission not granted");
            return;
        }

        Location gpsLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (gpsLocation != null) {
            updateLocation(gpsLocation);
        }

        locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000,
                1,
                this
        );

        locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                1000,
                1,
                this
        );

        isTracking = true;
        Log.d(TAG, "GPS tracking started");
    }

    public void stopTracking() {
        if (!isTracking) return;
        locationManager.removeUpdates(this);
        isTracking = false;
        Log.d(TAG, "GPS tracking stopped");
    }

    public double[] getPosition() {
        if (lastLocation != null) {
            return new double[] { lastLocation.getLatitude(), lastLocation.getLongitude(), lastLocation.getAltitude() };
        }
        return new double[] { 0, 0, 0 };
    }

    public boolean hasLocation() {
        return lastLocation != null;
    }

    @Override
    public void onLocationChanged(Location location) {
        updateLocation(location);
    }

    private void updateLocation(Location location) {
        if (location == null) return;

        lastLocation = location;
        Log.d(TAG, String.format("Location: %.6f, %.6f, %.2f", 
                location.getLatitude(), location.getLongitude(), location.getAltitude()));

        if (listener != null) {
            listener.onLocationUpdate(location.getLatitude(), location.getLongitude(), location.getAltitude());
        }
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {}

    @Override
    public void onProviderEnabled(String provider) {}

    @Override
    public void onProviderDisabled(String provider) {}
}
