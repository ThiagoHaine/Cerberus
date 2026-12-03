package com.winlator.core;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkInfo;
import android.system.OsConstants;
import android.util.Log;

import com.winlator.core.envvars.EnvVars;

import java.io.File;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

public class NetworkHelper {
    public static final String FALLBACK_DNS = "8.8.4.4";
    /** Link up, with broadcast and multicast, so a guest can advertise a LAN address. */
    public static final int GUEST_INTERFACE_FLAGS =
            OsConstants.IFF_UP | OsConstants.IFF_RUNNING | OsConstants.IFF_BROADCAST | OsConstants.IFF_MULTICAST;

    private static final String[] CERTIFICATE_BUNDLE_PATHS = {
            "usr/etc/tls/cert.pem",
            "etc/ssl/certs/ca-certificates.crt",
    };

    private final ConnectivityManager connectivityManager;

    public static class IFAddress {
        public String name = "eth0";
        public int flags = 0;
        public int family = OsConstants.AF_INET;
        public int scopeId = 0;
        public String address = "0";
        public String netmask = "0";

        public String toString() {
            return this.name + "," + this.flags + "," + this.family + "," + this.scopeId + "," + this.address + "," + this.netmask;
        }
    }

    public NetworkHelper(Context context) {
        this.connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    public String getIPv4Address() {
        if (!isConnected()) {
            return null;
        }
        Network activeNetwork = this.connectivityManager.getActiveNetwork();
        LinkProperties linkProperties = this.connectivityManager.getLinkProperties(activeNetwork);
        if (linkProperties == null) {
            return null;
        }
        List<LinkAddress> linkAddresses = linkProperties.getLinkAddresses();
        for (LinkAddress linkAddress : linkAddresses) {
            InetAddress address = linkAddress.getAddress();
            if (address instanceof Inet4Address) {
                return hostWithoutZone(address);
            }
        }
        return null;
    }

    public List<IFAddress> getIFAddresses() {
        LinkProperties linkProperties;
        ArrayList<IFAddress> result = new ArrayList<>();
        if (this.connectivityManager == null) return result;
        Network activeNetwork = this.connectivityManager.getActiveNetwork();
        if (activeNetwork == null || (linkProperties = this.connectivityManager.getLinkProperties(activeNetwork)) == null) {
            return result;
        }
        List<LinkAddress> linkAddresses = linkProperties.getLinkAddresses();
        for (LinkAddress linkAddress : linkAddresses) {
            InetAddress address = linkAddress.getAddress();
            if ((address instanceof Inet4Address) || (address instanceof Inet6Address)) {
                IFAddress ifAddress = new IFAddress();
                if (address instanceof Inet6Address) {
                    ifAddress.family = OsConstants.AF_INET6;
                    ifAddress.scopeId = ((Inet6Address) address).getScopeId();
                }
                ifAddress.address = hostWithoutZone(address);
                ifAddress.netmask = formatNetmask(linkAddress.getPrefixLength());
                ifAddress.flags = GUEST_INTERFACE_FLAGS;
                result.add(ifAddress);
            }
        }
        return result;
    }

    /** DNS servers of the active network, IPv4 first. The fallback is used only when the link has none. */
    public List<String> getDnsServers() {
        List<String> ipv4 = new ArrayList<>();
        List<String> ipv6 = new ArrayList<>();
        if (this.connectivityManager != null) {
            Network activeNetwork = this.connectivityManager.getActiveNetwork();
            LinkProperties linkProperties = activeNetwork != null
                    ? this.connectivityManager.getLinkProperties(activeNetwork) : null;
            if (linkProperties != null) {
                for (InetAddress dns : linkProperties.getDnsServers()) {
                    if (dns == null) continue;
                    String host = hostWithoutZone(dns);
                    if (host.isEmpty()) continue;
                    if (dns instanceof Inet4Address) ipv4.add(host);
                    else ipv6.add(host);
                }
            }
        }
        List<String> all = new ArrayList<>(ipv4.size() + ipv6.size());
        all.addAll(ipv4);
        all.addAll(ipv6);
        if (all.isEmpty()) all.add(FALLBACK_DNS);
        return all;
    }

    /** First IPv4 resolver, or {@link #FALLBACK_DNS} when the link only has IPv6 or none. */
    public String getPrimaryDns() {
        for (String server : getDnsServers()) {
            if (server.indexOf(':') < 0) return server;
        }
        return FALLBACK_DNS;
    }

    public void publishResolver(EnvVars envVars) {
        envVars.put("ANDROID_RESOLV_DNS", getPrimaryDns());
        envVars.put("WINE_NEW_NDIS", "1");
    }

    /**
     * Point OpenSSL and Wine's Windows certificate store at a bundle that exists in this rootfs.
     * A missing file is logged and left unset, so the guest does not trust an empty path.
     */
    public static void publishCertificateBundle(EnvVars envVars, File rootDir, String logTag) {
        File bundle = resolveCertificateBundle(rootDir);
        if (bundle == null) {
            Log.w(logTag, "No CA bundle in " + rootDir.getAbsolutePath());
            return;
        }
        Log.i(logTag, "CA bundle " + bundle.getAbsolutePath());
        envVars.put("SSL_CERT_FILE", bundle.getAbsolutePath());
        envVars.put("WINE_ADDITIONAL_CERTS_DIR", bundle.getAbsolutePath());
        File hashed = new File(rootDir, "usr/etc/tls/certs");
        if (hashed.isDirectory()) {
            envVars.put("SSL_CERT_DIR", hashed.getAbsolutePath());
        } else if (bundle.getParentFile() != null) {
            envVars.put("SSL_CERT_DIR", bundle.getParentFile().getAbsolutePath());
        }
        File openssl = new File(rootDir, "usr/etc/tls/openssl.cnf");
        if (openssl.isFile()) envVars.put("OPENSSL_CONF", openssl.getAbsolutePath());
    }

    public static File resolveCertificateBundle(File rootDir) {
        if (rootDir == null) return null;
        for (String relative : CERTIFICATE_BUNDLE_PATHS) {
            File candidate = new File(rootDir, relative);
            if (candidate.isFile() && candidate.length() > 0L) return candidate;
        }
        return null;
    }

    public static String hostsFile(String ipv4) {
        StringBuilder content = new StringBuilder();
        content.append("127.0.0.1\tlocalhost\n");
        content.append("::1\tlocalhost\n");
        if (ipv4 != null && !ipv4.isEmpty() && !"127.0.0.1".equals(ipv4)) {
            content.append(ipv4).append("\tandroid\n");
        }
        return content.toString();
    }

    public static String resolvConf(List<String> servers) {
        StringBuilder content = new StringBuilder();
        if (servers != null) {
            for (String server : servers) {
                if (server == null || server.isEmpty()) continue;
                content.append("nameserver ").append(server).append('\n');
            }
        }
        if (content.length() == 0) content.append("nameserver ").append(FALLBACK_DNS).append('\n');
        return content.toString();
    }

    public static String formatIpAddress(int ipAddress) {
        return (ipAddress & 255)+"."+((ipAddress >> 8) & 255)+"."+((ipAddress >> 16) & 255)+"."+((ipAddress >> 24) & 255);
    }

    public static String formatNetmask(int prefixLength) {
        if (prefixLength >= 0 && prefixLength <= 32) {
            int bits = prefixLength == 0 ? 0 : (int) (0xffffffffL << (32 - prefixLength));
            return ((bits >>> 24) & 0xff) + "." + ((bits >>> 16) & 0xff) + "."
                    + ((bits >>> 8) & 0xff) + "." + (bits & 0xff);
        }
        if (prefixLength > 32 && prefixLength <= 128) {
            return formatIpv6Netmask(prefixLength);
        }
        return "";
    }

    public boolean isConnected() {
        if (this.connectivityManager == null) return false;
        NetworkInfo networkInfo = this.connectivityManager.getActiveNetworkInfo();
        if (networkInfo == null) {
            return false;
        }
        int type = networkInfo.getType();
        if (networkInfo.isAvailable() && networkInfo.isConnectedOrConnecting()) {
            return type == 1 || type == 9 || type == 0;
        }
        return false;
    }

    static String hostWithoutZone(InetAddress address) {
        String host = address.getHostAddress();
        if (host == null) return "";
        int zone = host.indexOf('%');
        return zone >= 0 ? host.substring(0, zone) : host;
    }

    private static String formatIpv6Netmask(int prefixLength) {
        int[] groups = new int[8];
        for (int bit = 0; bit < prefixLength; bit++) {
            groups[bit / 16] |= 1 << (15 - (bit % 16));
        }
        int bestStart = -1;
        int bestLength = 0;
        for (int i = 0; i < groups.length; ) {
            if (groups[i] != 0) {
                i++;
                continue;
            }
            int end = i;
            while (end < groups.length && groups[end] == 0) end++;
            if (end - i > bestLength) {
                bestStart = i;
                bestLength = end - i;
            }
            i = end;
        }
        if (bestLength < 2) bestStart = -1;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < groups.length; ) {
            if (i == bestStart) {
                text.append("::");
                i += bestLength;
                continue;
            }
            if (text.length() > 0 && text.charAt(text.length() - 1) != ':') text.append(':');
            text.append(Integer.toHexString(groups[i]));
            i++;
        }
        return text.toString();
    }
}
