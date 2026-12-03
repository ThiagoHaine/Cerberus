package com.winlator.xenvironment.components;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.util.Log;

import com.winlator.core.FileUtils;
import com.winlator.core.NetworkHelper;
import com.winlator.xenvironment.EnvironmentComponent;

import java.io.File;
import java.util.List;

public class NetworkInfoUpdateComponent extends EnvironmentComponent {
    private static final String TAG = "NetworkInfoUpdateComponent";

    private BroadcastReceiver broadcastReceiver;
    private WifiManager.MulticastLock multicastLock;

    @Override
    public void start() {
        Log.d(TAG, "Starting...");
        Context context = environment.getContext();
        final NetworkHelper networkHelper = new NetworkHelper(context);
        publishNetwork(networkHelper);
        acquireMulticastLock(context);
        this.broadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context2, Intent intent) {
                publishNetwork(networkHelper);
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(this.broadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(this.broadcastReceiver, filter);
        }
    }

    @Override
    public void stop() {
        Log.d(TAG, "Stopping...");
        releaseMulticastLock();
        if (broadcastReceiver != null) {
            try {
                environment.getContext().unregisterReceiver(broadcastReceiver);
            } catch(Exception e) {
                Log.e(TAG, "Failed to unregister broadcast receiver: " + e);
            }
            broadcastReceiver = null;
        }
    }

    private void publishNetwork(NetworkHelper networkHelper) {
        String ipv4 = networkHelper.getIPv4Address();
        List<String> dnsServers = networkHelper.getDnsServers();
        updateIFAddrsFile(networkHelper.getIFAddresses());
        updateEtcHostsFile(ipv4);
        updateResolvConf(dnsServers);
        Log.i(TAG, "Guest IPv4 " + ipv4 + " dns " + dnsServers);
    }

    private void acquireMulticastLock(Context context) {
        if (multicastLock != null && multicastLock.isHeld()) return;
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) {
                Log.w(TAG, "WifiManager unavailable; multicast discovery stays filtered");
                return;
            }
            multicastLock = wifi.createMulticastLock("cerberus-guest");
            multicastLock.setReferenceCounted(false);
            multicastLock.acquire();
            Log.d(TAG, "Multicast lock acquired");
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to acquire multicast lock", e);
            multicastLock = null;
        }
    }

    private void releaseMulticastLock() {
        WifiManager.MulticastLock lock = multicastLock;
        multicastLock = null;
        if (lock != null && lock.isHeld()) {
            try {
                lock.release();
            } catch (RuntimeException e) {
                Log.e(TAG, "Failed to release multicast lock", e);
            }
        }
    }

    private void updateAdapterInfoFile(int ipAddress, int netmask, int gateway) {
        File file = new File(environment.getImageFs().getTmpDir(), "adapterinfo");
        FileUtils.writeString(file, "Android Wi-Fi Adapter,"+NetworkHelper.formatIpAddress(ipAddress)+","+NetworkHelper.formatNetmask(netmask)+","+NetworkHelper.formatIpAddress(gateway));
    }

    public void updateIFAddrsFile(List<NetworkHelper.IFAddress> ifAddresses) {
        File file = new File(environment.getImageFs().getTmpDir(), "ifaddrs");
        String content = "";
        if (!ifAddresses.isEmpty()) {
            for (NetworkHelper.IFAddress ifAddress : ifAddresses) {
                StringBuilder sb = new StringBuilder();
                sb.append(content);
                sb.append(!content.isEmpty() ? "\n" : "");
                sb.append(ifAddress.toString());
                content = sb.toString();
            }
        } else {
            content = new NetworkHelper.IFAddress().toString();
        }
        FileUtils.writeString(file, content);
    }

    public void updateEtcHostsFile(String ipAddress) {
        File file = new File(environment.getImageFs().getRootDir(), "etc/hosts");
        FileUtils.writeString(file, NetworkHelper.hostsFile(ipAddress));
    }

    public void updateResolvConf(List<String> dnsServers) {
        File file = new File(environment.getImageFs().getRootDir(), "etc/resolv.conf");
        FileUtils.writeString(file, NetworkHelper.resolvConf(dnsServers));
    }
}
