package com.example.helloworld;

import android.util.Log;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

public class DiscoveryManager {
    private static final String TAG = "DiscoveryManager";
    private static final int DISCOVERY_PORT = 9877;
    private static final int BROADCAST_PORT = 9878;
    private static final int CODE_LENGTH = 4;

    public static final String MSG_HOST = "HOST:";
    public static final String MSG_JOIN = "JOIN:";
    public static final String MSG_ACCEPT = "ACCEPT:";

    private Thread broadcastThread;
    private Thread listenThread;
    private boolean isRunning = false;

    private String currentCode = "";
    private String localIp = "";

    private final List<DiscoveredDevice> discoveredDevices = new CopyOnWriteArrayList<>();

    public interface DiscoveryListener {
        void onHostCreated(String code, String ip);
        void onDeviceFound(String deviceId, String ip, String code);
        void onJoinRequestReceived(String deviceId, String ip);
        void onError(String error);
    }

    private DiscoveryListener listener;

    public void setListener(DiscoveryListener listener) {
        this.listener = listener;
    }

    public String generateCode() {
        Random rand = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(rand.nextInt(10));
        }
        return sb.toString();
    }

    public void startHost(String ip) {
        stopAll();
        this.localIp = ip;
        this.currentCode = generateCode();
        isRunning = true;

        Log.d(TAG, "Starting host with code: " + currentCode);

        broadcastThread = new Thread(() -> broadcastHost());
        broadcastThread.start();

        listenThread = new Thread(() -> listenForJoins());
        listenThread.start();

        if (listener != null) {
            listener.onHostCreated(currentCode, ip);
        }
    }

    public void startScan(String targetCode) {
        stopAll();
        this.currentCode = targetCode;
        isRunning = true;

        broadcastThread = new Thread(() -> broadcastJoin(targetCode));
        broadcastThread.start();

        listenThread = new Thread(() -> listenForHosts(targetCode));
        listenThread.start();
    }

    public void stopAll() {
        isRunning = false;
        if (broadcastThread != null) {
            broadcastThread.interrupt();
        }
        if (listenThread != null) {
            listenThread.interrupt();
        }
        discoveredDevices.clear();
    }

    private void broadcastHost() {
        try {
            DatagramSocket socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(1000);

            String message = MSG_HOST + currentCode + ":" + localIp;
            byte[] buffer = message.getBytes();

            while (isRunning) {
                try {
                    InetAddress broadcast = InetAddress.getByName("255.255.255.255");
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length, broadcast, BROADCAST_PORT);
                    socket.send(packet);
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    break;
                }
            }
            socket.close();
        } catch (IOException e) {
            Log.e(TAG, "Broadcast error", e);
        }
    }

    private void broadcastJoin(String code) {
        try {
            DatagramSocket socket = new DatagramSocket();
            socket.setBroadcast(true);

            String message = MSG_JOIN + code;
            byte[] buffer = message.getBytes();

            while (isRunning) {
                try {
                    InetAddress broadcast = InetAddress.getByName("255.255.255.255");
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length, broadcast, BROADCAST_PORT);
                    socket.send(packet);
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    break;
                }
            }
            socket.close();
        } catch (IOException e) {
            Log.e(TAG, "Join broadcast error", e);
        }
    }

    private void listenForJoins() {
        try {
            DatagramSocket socket = new DatagramSocket(BROADCAST_PORT);
            socket.setSoTimeout(500);

            byte[] buffer = new byte[1024];

            while (isRunning) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);

                    String msg = new String(packet.getData(), 0, packet.getLength());
                    String ip = packet.getAddress().getHostAddress();

                    if (msg.startsWith(MSG_JOIN)) {
                        String code = msg.substring(MSG_JOIN.length());
                        if (code.equals(currentCode)) {
                            Log.d(TAG, "Join request from: " + ip);
                            if (listener != null) {
                                listener.onJoinRequestReceived("client_" + ip, ip);
                            }
                        }
                    }
                } catch (IOException e) {
                    // timeout, continue
                }
            }
            socket.close();
        } catch (IOException e) {
            Log.e(TAG, "Listen error", e);
            if (listener != null) {
                listener.onError("Discovery error: " + e.getMessage());
            }
        }
    }

    private void listenForHosts(String targetCode) {
        try {
            DatagramSocket socket = new DatagramSocket(BROADCAST_PORT);
            socket.setSoTimeout(500);

            byte[] buffer = new byte[1024];

            while (isRunning) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);

                    String msg = new String(packet.getData(), 0, packet.getLength());
                    String ip = packet.getAddress().getHostAddress();

                    if (msg.startsWith(MSG_HOST)) {
                        String data = msg.substring(MSG_HOST.length());
                        String[] parts = data.split(":");
                        if (parts.length >= 2) {
                            String code = parts[0];
                            String hostIp = parts[1];
                            if (code.equals(targetCode)) {
                                Log.d(TAG, "Found host: " + hostIp + " with code: " + code);
                                if (listener != null) {
                                    listener.onDeviceFound("host_" + code, hostIp, code);
                                }
                            }
                        }
                    }
                } catch (IOException e) {
                    // timeout, continue
                }
            }
            socket.close();
        } catch (IOException e) {
            Log.e(TAG, "Listen error", e);
            if (listener != null) {
                listener.onError("Discovery error: " + e.getMessage());
            }
        }
    }

    public String getCurrentCode() {
        return currentCode;
    }

    public static class DiscoveredDevice {
        public String deviceId;
        public String ip;
        public String code;

        public DiscoveredDevice(String deviceId, String ip, String code) {
            this.deviceId = deviceId;
            this.ip = ip;
            this.code = code;
        }
    }
}
