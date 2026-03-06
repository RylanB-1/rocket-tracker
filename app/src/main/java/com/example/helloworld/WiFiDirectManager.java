package com.example.helloworld;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Looper;
import android.util.Log;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class WiFiDirectManager {
    private static final String TAG = "WiFiDirectManager";
    
    private final WifiP2pManager wifiP2pManager;
    private final WifiP2pManager.Channel channel;
    private final Context context;
    private final Handler mainHandler;
    
    private boolean isInitialized = false;
    private boolean isGroupOwner = false;
    private String groupOwnerAddress = "";
    private List<WifiP2pDevice> peers = new CopyOnWriteArrayList<>();
    
    private WiFiDirectListener listener;
    private BroadcastReceiver receiver;
    
    public interface WiFiDirectListener {
        void onPeersUpdated(List<WifiP2pDevice> peers);
        void onConnectionChanged(boolean connected, boolean isGroupOwner, String groupOwnerAddress);
        void onThisDeviceChanged(WifiP2pDevice device);
        void onError(String error);
    }
    
    public WiFiDirectManager(Context context) {
        this.context = context;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.wifiP2pManager = (WifiP2pManager) context.getSystemService(Context.WIFI_P2P_SERVICE);
        this.channel = wifiP2pManager.initialize(context, Looper.getMainLooper(), null);
    }
    
    public void setListener(WiFiDirectListener listener) {
        this.listener = listener;
    }
    
    public void initialize() {
        if (isInitialized) return;
        
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION);
        
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action)) {
                    int state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_DISABLED);
                    if (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        Log.d(TAG, "WiFi P2P is enabled");
                    } else {
                        Log.d(TAG, "WiFi P2P is not enabled");
                    }
                } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
                    requestPeers();
                } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
                    requestConnectionInfo();
                } else if (WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION.equals(action)) {
                    WifiP2pDevice device = intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE);
                    if (device != null && listener != null) {
                        listener.onThisDeviceChanged(device);
                    }
                }
            }
        };
        
        context.registerReceiver(receiver, intentFilter);
        isInitialized = true;
        Log.d(TAG, "WiFi Direct initialized");
    }
    
    public void discoverPeers() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.discoverPeers(channel, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d(TAG, "Discovery started");
            }
            
            @Override
            public void onFailure(int reason) {
                Log.e(TAG, "Discovery failed: " + reason);
                if (listener != null) {
                    listener.onError("Discovery failed: " + reasonToString(reason));
                }
            }
        });
    }
    
    public void stopDiscovery() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.stopPeerDiscovery(channel, null);
    }
    
    @SuppressLint("MissingPermission")
    private void requestPeers() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.requestPeers(channel, new WifiP2pManager.PeerListListener() {
            @Override
            public void onPeersAvailable(WifiP2pDeviceList peerList) {
                peers.clear();
                peers.addAll(peerList.getDeviceList());
                Log.d(TAG, "Peers available: " + peers.size());
                
                if (listener != null) {
                    listener.onPeersUpdated(peers);
                }
            }
        });
    }
    
    @SuppressLint("MissingPermission")
    public void connectToDevice(WifiP2pDevice device) {
        if (wifiP2pManager == null || device == null) return;
        
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = device.deviceAddress;
        
        wifiP2pManager.connect(channel, config, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d(TAG, "Connection initiated to " + device.deviceName);
            }
            
            @Override
            public void onFailure(int reason) {
                Log.e(TAG, "Connection failed: " + reason);
                if (listener != null) {
                    listener.onError("Connection failed: " + reasonToString(reason));
                }
            }
        });
    }
    
    public void createGroup() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.createGroup(channel, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d(TAG, "Group created");
            }
            
            @Override
            public void onFailure(int reason) {
                Log.e(TAG, "Group creation failed: " + reason);
                if (listener != null) {
                    listener.onError("Group creation failed: " + reasonToString(reason));
                }
            }
        });
    }
    
    public void removeGroup() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d(TAG, "Group removed");
            }
            
            @Override
            public void onFailure(int reason) {
                Log.e(TAG, "Group removal failed: " + reason);
            }
        });
    }
    
    public void disconnect() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d(TAG, "Disconnected");
            }
            
            @Override
            public void onFailure(int reason) {
                Log.e(TAG, "Disconnect failed: " + reason);
            }
        });
    }
    
    @SuppressLint("MissingPermission")
    private void requestConnectionInfo() {
        if (wifiP2pManager == null) return;
        
        wifiP2pManager.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override
            public void onConnectionAvailable(WifiP2pInfo info) {
                boolean connected = info.groupFormed;
                isGroupOwner = info.isGroupOwner;
                
                if (info.groupFormed) {
                    if (info.isGroupOwner) {
                        groupOwnerAddress = "self";
                        Log.d(TAG, "Connected as Group Owner");
                    } else {
                        groupOwnerAddress = info.groupOwnerAddress.getHostAddress();
                        Log.d(TAG, "Connected as Client, GO: " + groupOwnerAddress);
                    }
                } else {
                    groupOwnerAddress = "";
                }
                
                if (listener != null) {
                    listener.onConnectionChanged(connected, isGroupOwner, groupOwnerAddress);
                }
            }
        });
    }
    
    public List<WifiP2pDevice> getPeers() {
        return new ArrayList<>(peers);
    }
    
    public boolean isConnected() {
        return !groupOwnerAddress.isEmpty();
    }
    
    public boolean isGroupOwner() {
        return isGroupOwner;
    }
    
    public String getGroupOwnerAddress() {
        return groupOwnerAddress;
    }
    
    public void cleanup() {
        if (receiver != null && context != null) {
            try {
                context.unregisterReceiver(receiver);
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering receiver", e);
            }
        }
        isInitialized = false;
    }
    
    private String reasonToString(int reason) {
        switch (reason) {
            case WifiP2pManager.P2P_UNSUPPORTED:
                return "WiFi Direct not supported";
            case WifiP2pManager.BUSY:
                return "System busy";
            case WifiP2pManager.ERROR:
                return "Internal error";
            default:
                return "Unknown error";
        }
    }
    
    private static class Handler {
        private final android.os.Handler handler;
        
        Handler(Looper looper) {
            this.handler = new android.os.Handler(looper);
        }
        
        void post(Runnable runnable) {
            handler.post(runnable);
        }
    }
}
