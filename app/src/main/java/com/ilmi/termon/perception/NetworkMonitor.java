package com.ilmi.termon.perception;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.telephony.TelephonyManager;
import com.ilmi.termon.Logger;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;

public class NetworkMonitor {

    private static NetworkMonitor instance;
    private Context appContext;
    private ConnectivityManager connectivityManager;
    private WifiManager wifiManager;
    private TelephonyManager telephonyManager;

    private static final long PING_TIMEOUT = 5000;
    private static final String TEST_URL = "https://www.google.com/generate_204";
    private volatile boolean lastReachable = false;

    public static NetworkMonitor getInstance() {
        if (instance == null) {
            instance = new NetworkMonitor();
        }
        return instance;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
        this.connectivityManager = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.wifiManager = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
        this.telephonyManager = (TelephonyManager) appContext.getSystemService(Context.TELEPHONY_SERVICE);
    }

    public String getNetworkState() {
        StringBuilder sb = new StringBuilder();

        if (connectivityManager == null) return "ConnectivityManager unavailable";

        try {
            NetworkInfo activeNetwork = connectivityManager.getActiveNetworkInfo();
            boolean isConnected = activeNetwork != null && activeNetwork.isConnected();

            sb.append("Connected: ").append(isConnected).append("\n");

            if (isConnected) {
                sb.append("Type: ").append(activeNetwork.getTypeName()).append("\n");
                sb.append("Subtype: ").append(activeNetwork.getSubtypeName()).append("\n");
                sb.append("Roaming: ").append(activeNetwork.isRoaming()).append("\n");
                sb.append("Failover: ").append(activeNetwork.isFailover()).append("\n");

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Network network = connectivityManager.getActiveNetwork();
                    if (network != null) {
                        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
                        if (caps != null) {
                            sb.append("Transport: ");
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) sb.append("WiFi ");
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) sb.append("Cellular ");
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) sb.append("Ethernet ");
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) sb.append("Bluetooth ");
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) sb.append("VPN ");
                            sb.append("\n");

                            if (caps.getLinkDownstreamBandwidthKbps() > 0) {
                                sb.append("Downlink: ").append(caps.getLinkDownstreamBandwidthKbps() / 1000).append(" Mbps\n");
                            }
                            if (caps.getLinkUpstreamBandwidthKbps() > 0) {
                                sb.append("Uplink: ").append(caps.getLinkUpstreamBandwidthKbps() / 1000).append(" Mbps\n");
                            }
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {}

        try {
            if (wifiManager != null && wifiManager.isWifiEnabled()) {
                WifiInfo wifiInfo = wifiManager.getConnectionInfo();
                if (wifiInfo != null) {
                    sb.append("\nWiFi Details:\n");
                    sb.append("  SSID: ").append(wifiInfo.getSSID()).append("\n");
                    sb.append("  BSSID: ").append(wifiInfo.getBSSID()).append("\n");
                    sb.append("  Signal: ").append(wifiInfo.getRssi()).append(" dBm\n");
                    sb.append("  Speed: ").append(wifiInfo.getLinkSpeed()).append(" Mbps\n");
                    sb.append("  Frequency: ").append(wifiInfo.getFrequency()).append(" MHz\n");
                }
            }
        } catch (RuntimeException ignored) {}

        try {
            if (telephonyManager != null) {
                sb.append("\nCellular:\n");
                sb.append("  Network Operator: ").append(telephonyManager.getNetworkOperatorName()).append("\n");
                sb.append("  Data State: ").append(getDataStateName(telephonyManager.getDataState())).append("\n");
            }
        } catch (RuntimeException ignored) {}

        return sb.toString();
    }

    public boolean isInternetReachable() {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(TEST_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout((int) PING_TIMEOUT);
            conn.setReadTimeout((int) PING_TIMEOUT);
            conn.setRequestMethod("HEAD");
            int responseCode = conn.getResponseCode();
            boolean ok = responseCode == 204 || responseCode == 200;
            lastReachable = ok;
            return ok;
        } catch (Exception e) {
            lastReachable = false;
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public long pingHost(String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            long start = System.currentTimeMillis();
            boolean reachable = address.isReachable((int) PING_TIMEOUT);
            long elapsed = System.currentTimeMillis() - start;
            return reachable ? elapsed : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    public String getSpeedTest() {
        if (!isInternetReachable()) return "No internet connection";

        StringBuilder sb = new StringBuilder();
        sb.append("Speed Test Results:\n\n");

        String[] hosts = {"google.com", "cloudflare.com", "dns.google"};
        for (String host : hosts) {
            long latency = pingHost(host);
            sb.append(host).append(": ").append(latency > 0 ? latency + "ms" : "timeout").append("\n");
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && connectivityManager != null) {
            Network network = connectivityManager.getActiveNetwork();
            if (network != null) {
                NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
                if (caps != null) {
                    int downlink = caps.getLinkDownstreamBandwidthKbps();
                    int uplink = caps.getLinkUpstreamBandwidthKbps();
                    sb.append("\nEstimated Downlink: ").append(downlink / 1000).append(" Mbps\n");
                    sb.append("Estimated Uplink: ").append(uplink / 1000).append(" Mbps\n");
                }
            }
        }

        return sb.toString();
    }

    public boolean isWifiEnabled() {
        return wifiManager != null && wifiManager.isWifiEnabled();
    }

    public boolean isMobileDataEnabled() {
        if (connectivityManager == null) return false;
        NetworkInfo mobile = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
        return mobile != null && mobile.isConnected();
    }

    public boolean isVpnActive() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || connectivityManager == null) return false;
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    public String getLocalIp() {
        try {
            for (java.net.NetworkInterface intf : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                for (java.net.InetAddress addr : java.util.Collections.list(intf.getInetAddresses())) {
                    if (!addr.isLoopbackAddress() && addr instanceof java.net.Inet4Address) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "Unknown";
    }

    public String toJson() {
        return toJson(false);
    }

    public String toJson(boolean includeReachability) {
        try {
            JSONObject obj = new JSONObject();
            boolean connected = false;
            try {
                NetworkInfo info = connectivityManager != null ? connectivityManager.getActiveNetworkInfo() : null;
                connected = info != null && info.isConnected();
            } catch (RuntimeException ignored) {}
            obj.put("connected", connected);
            obj.put("internetReachable", includeReachability ? isInternetReachable() : lastReachable);
            obj.put("wifiEnabled", isWifiEnabled());
            obj.put("mobileDataEnabled", isMobileDataEnabled());
            obj.put("vpnActive", isVpnActive());
            obj.put("localIp", getLocalIp());
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public void toggleWifi(boolean enable) {
        if (wifiManager == null) return;
        wifiManager.setWifiEnabled(enable);
        Logger.add("[NetworkMonitor] WiFi " + (enable ? "enabled" : "disabled"));
    }

    private String getDataStateName(int state) {
        switch (state) {
            case TelephonyManager.DATA_CONNECTED: return "Connected";
            case TelephonyManager.DATA_CONNECTING: return "Connecting";
            case TelephonyManager.DATA_DISCONNECTED: return "Disconnected";
            case TelephonyManager.DATA_SUSPENDED: return "Suspended";
            default: return "Unknown";
        }
    }

    private String getPhysicalChannelTypeName(Object stats) {
        if (stats == null) return "Unknown";
        return stats.toString();
    }
}
