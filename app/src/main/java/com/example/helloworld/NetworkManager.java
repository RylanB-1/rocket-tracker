package com.example.helloworld;

import android.content.Context;
import android.net.wifi.p2p.WifiP2pDevice;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public class NetworkManager {
    private static final String TAG = "NetworkManager";
    private static final int DEFAULT_PORT = 9876;
    private static NetworkManager instance;

    private final Gson gson = new GsonBuilder().create();
    private final String deviceId = UUID.randomUUID().toString().substring(0, 8);

    private ServerSocket serverSocket;
    private Socket clientSocket;
    private PrintWriter out;
    private BufferedReader in;

    private final List<ClientHandler> clients = new ArrayList<>();
    private ServerThread serverThread;
    private ClientThread clientThread;

    private DiscoveryManager discoveryManager;
    private WiFiDirectManager wifiDirectManager;
    private Context appContext;
    private String hostIpAddress = "";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TrackingDataListener listener;

    public static synchronized NetworkManager getInstance() {
        if (instance == null) {
            instance = new NetworkManager();
        }
        return instance;
    }

    public interface TrackingDataListener {
        void onTrackingDataReceived(TrackingData data);
        void onClientConnected(String clientId);
        void onClientDisconnected(String clientId);
        void onConnectionStatusChanged(boolean connected, String status);
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setListener(TrackingDataListener listener) {
        this.listener = listener;
    }

    public void initialize(Context context) {
        this.appContext = context.getApplicationContext();
        
        wifiDirectManager = new WiFiDirectManager(appContext);
        wifiDirectManager.setListener(wifiDirectListener);
        wifiDirectManager.initialize();
    }

    public void startHost() {
        stopAll();
        
        if (wifiDirectManager != null) {
            wifiDirectManager.createGroup();
            wifiDirectManager.discoverPeers();
        }
        
        discoveryManager = new DiscoveryManager();
        discoveryManager.setListener(discoveryListener);
        
        hostIpAddress = getLocalIpAddress();
        discoveryManager.startHost(hostIpAddress);
    }

    public void joinWithCode(String code) {
        stopAll();
        
        discoveryManager = new DiscoveryManager();
        discoveryManager.setListener(discoveryListener);
        
        discoveryManager.startScan(code);
        
        if (wifiDirectManager != null) {
            wifiDirectManager.discoverPeers();
        }
    }

    public void connectToPeer(WifiP2pDevice device) {
        if (wifiDirectManager != null) {
            wifiDirectManager.connectToDevice(device);
        }
    }

    public List<WifiP2pDevice> getAvailablePeers() {
        if (wifiDirectManager != null) {
            return wifiDirectManager.getPeers();
        }
        return new ArrayList<>();
    }

    public void stopAll() {
        try {
            if (wifiDirectManager != null) {
                wifiDirectManager.stopDiscovery();
                wifiDirectManager.disconnect();
            }
            if (discoveryManager != null) {
                discoveryManager.stopAll();
            }
            if (serverSocket != null) {
                serverSocket.close();
            }
            for (ClientHandler client : clients) {
                client.close();
            }
            clients.clear();
            if (clientSocket != null) {
                clientSocket.close();
            }
        } catch (IOException e) {
            Log.e(TAG, "Error closing connections", e);
        }
        serverThread = null;
        clientThread = null;
        discoveryManager = null;
    }

    public static synchronized void resetInstance() {
        if (instance != null) {
            instance.stopAll();
            if (instance.wifiDirectManager != null) {
                instance.wifiDirectManager.cleanup();
            }
        }
        instance = null;
    }

    private void startServer() {
        serverThread = new ServerThread();
        serverThread.start();
    }

    private void connectToHost(String ip) {
        clientThread = new ClientThread(ip);
        clientThread.start();
    }

    public void broadcastTrackingData(TrackingData data) {
        String json = gson.toJson(data);
        synchronized (clients) {
            for (ClientHandler client : clients) {
                client.send(json);
            }
        }
        if (out != null) {
            out.println(json);
        }
    }

    public boolean isConnected() {
        return (serverSocket != null && serverSocket.isBound()) || (clientSocket != null && clientSocket.isConnected());
    }

    public String getLocalIpAddress() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (!addr.isLoopbackAddress()) {
                        String sAddr = addr.getHostAddress();
                        boolean isIPv4 = sAddr.indexOf(':') < 0;
                        if (isIPv4) {
                            return sAddr;
                        }
                    }
                }
            }
        } catch (SocketException e) {
            Log.e(TAG, "Error getting IP address", e);
        }
        return null;
    }

    public String getHostCode() {
        if (discoveryManager != null) {
            return discoveryManager.getCurrentCode();
        }
        return "";
    }

    private final WiFiDirectManager.WiFiDirectListener wifiDirectListener = new WiFiDirectManager.WiFiDirectListener() {
        @Override
        public void onPeersUpdated(List<WifiP2pDevice> peers) {
            Log.d(TAG, "WiFi Direct peers updated: " + peers.size());
        }

        @Override
        public void onConnectionChanged(boolean connected, boolean isGroupOwner, String groupOwnerAddress) {
            mainHandler.post(() -> {
                if (connected) {
                    String status = isGroupOwner ? "Hosting (WiFi Direct)" : "Connected to GO: " + groupOwnerAddress;
                    if (listener != null) {
                        listener.onConnectionStatusChanged(true, status);
                    }
                    
                    if (isGroupOwner) {
                        startServer();
                    } else if (!groupOwnerAddress.isEmpty() && !groupOwnerAddress.equals("self")) {
                        connectToHost(groupOwnerAddress);
                    }
                } else {
                    if (listener != null) {
                        listener.onConnectionStatusChanged(false, "WiFi Direct disconnected");
                    }
                }
            });
        }

        @Override
        public void onThisDeviceChanged(WifiP2pDevice device) {
            Log.d(TAG, "This device changed: " + device.deviceName + " - " + device.status);
        }

        @Override
        public void onError(String error) {
            mainHandler.post(() -> {
                if (listener != null) {
                    listener.onConnectionStatusChanged(false, error);
                }
            });
        }
    };

    private final DiscoveryManager.DiscoveryListener discoveryListener = new DiscoveryManager.DiscoveryListener() {
        @Override
        public void onHostCreated(String code, String ip) {
            Log.d(TAG, "Host created with code: " + code);
            startServer();
            mainHandler.post(() -> {
                if (listener != null) {
                    listener.onConnectionStatusChanged(true, "Hosting\nCode: " + code + "\nIP: " + ip);
                }
            });
        }

        @Override
        public void onDeviceFound(String deviceId, String ip, String code) {
            Log.d(TAG, "Found host at: " + ip);
            discoveryManager.stopAll();
            connectToHost(ip);
        }

        @Override
        public void onJoinRequestReceived(String deviceId, String ip) {
            Log.d(TAG, "Join request from: " + ip);
            mainHandler.post(() -> {
                if (listener != null) {
                    listener.onClientConnected(deviceId + " (" + ip + ")");
                }
            });
        }

        @Override
        public void onError(String error) {
            mainHandler.post(() -> {
                if (listener != null) {
                    listener.onConnectionStatusChanged(false, error);
                }
            });
        }
    };

    private void notifyStatus(boolean connected, String status) {
        mainHandler.post(() -> {
            if (listener != null) {
                listener.onConnectionStatusChanged(connected, status);
            }
        });
    }

    private void notifyDataReceived(TrackingData data) {
        mainHandler.post(() -> {
            if (listener != null) {
                listener.onTrackingDataReceived(data);
            }
        });
    }

    private void notifyClientConnected(String clientId) {
        mainHandler.post(() -> {
            if (listener != null) {
                listener.onClientConnected(clientId);
            }
        });
    }

    private void notifyClientDisconnected(String clientId) {
        mainHandler.post(() -> {
            if (listener != null) {
                listener.onClientDisconnected(clientId);
            }
        });
    }

    private class ServerThread extends Thread {
        ServerThread() {
        }

        @Override
        public void run() {
            try {
                serverSocket = new ServerSocket(DEFAULT_PORT);
                Log.d(TAG, "Server started on port " + DEFAULT_PORT);

                while (!Thread.interrupted()) {
                    Socket clientSocket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(clientSocket);
                    synchronized (clients) {
                        clients.add(handler);
                    }
                    handler.start();
                }
            } catch (IOException e) {
                Log.e(TAG, "Server error", e);
                notifyStatus(false, "Server error: " + e.getMessage());
            }
        }
    }

    private class ClientThread extends Thread {
        private final String ipAddress;

        ClientThread(String ipAddress) {
            this.ipAddress = ipAddress;
        }

        @Override
        public void run() {
            try {
                clientSocket = new Socket(ipAddress, DEFAULT_PORT);
                out = new PrintWriter(clientSocket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream()));

                Log.d(TAG, "Connected to " + ipAddress + ":" + DEFAULT_PORT);
                notifyStatus(true, "Connected to " + ipAddress);

                String line;
                while ((line = in.readLine()) != null) {
                    TrackingData data = gson.fromJson(line, TrackingData.class);
                    if (data != null && !data.deviceId.equals(deviceId)) {
                        notifyDataReceived(data);
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "Client error", e);
                notifyStatus(false, "Disconnected: " + e.getMessage());
            }
        }
    }

    private class ClientHandler extends Thread {
        private final Socket socket;
        private PrintWriter out;
        private BufferedReader in;
        private String clientId;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        void send(String message) {
            if (out != null) {
                out.println(message);
            }
        }

        void close() {
            try {
                if (out != null) out.close();
                if (in != null) in.close();
                if (socket != null) socket.close();
            } catch (IOException e) {
                Log.e(TAG, "Error closing client", e);
            }
        }

        @Override
        public void run() {
            try {
                out = new PrintWriter(socket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

                String line;
                while ((line = in.readLine()) != null) {
                    TrackingData data = gson.fromJson(line, TrackingData.class);
                    if (data != null && !data.deviceId.equals(deviceId)) {
                        notifyDataReceived(data);
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "Client handler error", e);
            } finally {
                synchronized (clients) {
                    clients.remove(this);
                }
                close();
                notifyClientDisconnected(clientId);
            }
        }
    }
}
