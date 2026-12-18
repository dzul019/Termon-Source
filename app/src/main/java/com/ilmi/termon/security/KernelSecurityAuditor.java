package com.ilmi.termon.security;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;
import com.ilmi.termon.core.RootHandler;
import java.io.BufferedReader;
import java.io.FileReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public class KernelSecurityAuditor {

    public static class AuditItem {
        public final String category;
        public final String title;
        public final String status;
        public final String evidence;
        public final int penalty;

        public AuditItem(String category, String title, String status, String evidence, int penalty) {
            this.category = category;
            this.title = title;
            this.status = status;
            this.evidence = evidence;
            this.penalty = penalty;
        }
    }

    public static class DeepAuditReport {
        public int score = 100;
        public int kernelIssues = 0;
        public int processIssues = 0;
        public int networkIssues = 0;
        public int privacyIssues = 0;
        public boolean rooted = false;
        public boolean hasRestrictedChecks = false;
        public boolean hasAutoRemediable = false;
        public final List<AuditItem> items = new ArrayList<>();
    }

    public static DeepAuditReport runFullAudit(Context ctx) {
        DeepAuditReport r = new DeepAuditReport();
        try { r.rooted = RootHandler.isRooted(); } catch (Throwable ignored) {}

        checkKernelHardening(r);
        checkProcessAndHooks(ctx, r);
        checkNetworkAndProxy(ctx, r);
        checkPrivacyApps(ctx, r);

        if (r.rooted) {
            try {
                String mods = RootHandler.executeCommand("ls /data/adb/service.d /data/adb/post-fs-data.d 2>/dev/null");
                if (mods != null && !mods.trim().isEmpty()) {
                    r.items.add(new AuditItem("Root Kernel", "Skrip Boot Magisk/KSU", "INFO", "Skrip terdeteksi: " + mods.trim().replace("\n", ", "), 0));
                } else {
                    r.items.add(new AuditItem("Root Kernel", "Skrip Boot Magisk/KSU", "AMAN", "Tidak ada skrip boot tambahan di service.d/post-fs-data.d", 0));
                }
                String ldp = RootHandler.executeCommand("cat /etc/ld.so.preload 2>/dev/null");
                if (ldp != null && !ldp.trim().isEmpty()) {
                    r.kernelIssues++;
                    r.items.add(new AuditItem("Root Kernel", "LD_PRELOAD Injection", "WASPADA", "Ditemukan entri preload: " + ldp.trim(), 25));
                } else {
                    r.items.add(new AuditItem("Root Kernel", "LD_PRELOAD Injection", "AMAN", "Tidak ada injeksi pustaka preload", 0));
                }
                String kmods = RootHandler.executeCommand("head -n 8 /proc/modules 2>/dev/null");
                if (kmods != null && !kmods.trim().isEmpty()) {
                    int cnt = kmods.trim().split("\n").length;
                    r.items.add(new AuditItem("Root Kernel", "Modul Kernel (/proc/modules)", "INFO", cnt + " modul kernel aktif terbaca", 0));
                }
            } catch (Throwable ignored) {}
        }
        int totalPenalty = 0;
        for (AuditItem it : r.items) totalPenalty += it.penalty;
        int rawScore = Math.max(0, Math.min(100, 100 - totalPenalty));
        r.score = r.hasRestrictedChecks ? Math.min(rawScore, 80) : rawScore;
        return r;
    }

    private static void checkKernelHardening(DeepAuditReport r) {
        String selinux = readFirstLine("/sys/fs/selinux/enforce");
        if (selinux == null && r.rooted) {
            String raw = RootHandler.executeCommand("getenforce 2>/dev/null || cat /sys/fs/selinux/enforce 2>/dev/null");
            if (raw != null) {
                String trimmed = raw.trim();
                if ("Enforcing".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
                    selinux = "1";
                } else if ("Permissive".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
                    selinux = "0";
                }
            }
        }
        if ("1".equals(selinux)) {
            r.items.add(new AuditItem("Kernel", "SELinux Enforcing", "AMAN", "/sys/fs/selinux/enforce = 1", 0));
        } else if ("0".equals(selinux)) {
            r.kernelIssues++;
            r.items.add(new AuditItem("Kernel", "SELinux Permissive", "WASPADA", "/sys/fs/selinux/enforce = 0 (proteksi MAC lemah)", 18));
        } else {
            r.items.add(new AuditItem("Kernel", "SELinux Status", "INFO", "Terbatas di mode non-root (node terisolasi)", 0));
        }

        String kptr = readFirstLine("/proc/sys/kernel/kptr_restrict");
        if (kptr != null) {
            boolean ok = "1".equals(kptr) || "2".equals(kptr);
            if (!ok) r.kernelIssues++;
            r.items.add(new AuditItem("Kernel", "Kernel Pointer Restrict", ok ? "AMAN" : "TINJAU", "/proc/sys/kernel/kptr_restrict = " + kptr, ok ? 0 : 8));
        }

        String dmesg = readFirstLine("/proc/sys/kernel/dmesg_restrict");
        if (dmesg != null) {
            boolean ok = "1".equals(dmesg);
            if (!ok) r.kernelIssues++;
            r.items.add(new AuditItem("Kernel", "Dmesg Restrict", ok ? "AMAN" : "TINJAU", "/proc/sys/kernel/dmesg_restrict = " + dmesg, ok ? 0 : 6));
        }

        String adbPort = getProp("service.adb.tcp.port");
        if (adbPort != null && !adbPort.isEmpty() && !"-1".equals(adbPort) && !"0".equals(adbPort)) {
            r.kernelIssues++;
            r.items.add(new AuditItem("Kernel", "ADB over Wi-Fi Aktif", "WASPADA", "service.adb.tcp.port = " + adbPort + " (rawan akses jarak jauh)", 16));
        } else {
            r.items.add(new AuditItem("Kernel", "ADB over Wi-Fi", "AMAN", "Tidak ada port ADB jaringan terbuka", 0));
        }

        String vboot = getProp("ro.boot.verifiedbootstate");
        if (vboot != null && !vboot.isEmpty()) {
            boolean green = "green".equalsIgnoreCase(vboot);
            r.items.add(new AuditItem("Kernel", "Verified Boot (" + vboot + ")", green ? "AMAN" : "INFO", "ro.boot.verifiedbootstate = " + vboot, 0));
        }

        boolean rwSystem = false;
        String rwLine = "";
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/mounts"))) {
            String ln;
            while ((ln = br.readLine()) != null) {
                if ((ln.contains(" /system ") || ln.contains(" /vendor ")) && ln.contains(" rw,")) {
                    rwSystem = true;
                    rwLine = ln;
                    break;
                }
            }
        } catch (Exception ignored) {}
        if (rwSystem) {
            r.kernelIssues++;
            r.items.add(new AuditItem("Kernel", "Partisi Sistem Mount RW", "WASPADA", rwLine, 12));
        } else {
            r.items.add(new AuditItem("Kernel", "Integritas Mount /system", "AMAN", "Tidak ada mount /system atau /vendor RW mencurigakan", 0));
        }
    }

    private static void checkProcessAndHooks(Context ctx, DeepAuditReport r) {
        String tracerPid = "0";
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/self/status"))) {
            String ln;
            while ((ln = br.readLine()) != null) {
                if (ln.startsWith("TracerPid:")) {
                    tracerPid = ln.replace("TracerPid:", "").trim();
                    break;
                }
            }
        } catch (Exception ignored) {}
        if (!"0".equals(tracerPid)) {
            r.processIssues++;
            r.items.add(new AuditItem("Proses", "Debugger / Ptrace Terdeteksi", "WASPADA", "TracerPid = " + tracerPid, 22));
        } else {
            r.items.add(new AuditItem("Proses", "Anti-Ptrace / Debugger", "AMAN", "TracerPid = 0 (tidak ada debugger menempel)", 0));
        }

        boolean fridaSocket = false;
        boolean unixReadable = false;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/unix"))) {
            unixReadable = true;
            String ln;
            while ((ln = br.readLine()) != null) {
                String low = ln.toLowerCase(Locale.ROOT);
                if (low.contains("frida") || low.contains("linjector")) {
                    fridaSocket = true;
                    break;
                }
            }
        } catch (Exception ignored) {}
        if (!unixReadable && r.rooted) {
            String out = RootHandler.executeCommand("cat /proc/net/unix 2>/dev/null");
            if (out != null && !out.trim().isEmpty()) {
                unixReadable = true;
                String low = out.toLowerCase(Locale.ROOT);
                if (low.contains("frida") || low.contains("linjector")) {
                    fridaSocket = true;
                }
            }
        }
        if (!unixReadable) {
            r.hasRestrictedChecks = true;
            r.items.add(new AuditItem("Proses", "Soket Unix & Anti-Frida", "TERBATAS (Butuh Root)", "Akses /proc/net/unix dibatasi oleh Android tanpa Root", 0));
        } else if (fridaSocket) {
            r.processIssues++;
            r.items.add(new AuditItem("Proses", "Soket Hook Frida Terdeteksi", "WASPADA", "Ditemukan entri frida/linjector di /proc/net/unix", 25));
        } else {
            r.items.add(new AuditItem("Proses", "Soket Unix & Anti-Frida", "AMAN", "Tidak ditemukan soket hooking aktif", 0));
        }

        List<SecurityScanner.ScanResult> scan = SecurityScanner.scanMalware(ctx);
        if (SecurityScanner.hasAutoRemediableFindings(scan, null)) {
            r.hasAutoRemediable = true;
        }
        if (scan.isEmpty()) {
            if (SecurityScanner.lastMalwareScanRestricted) {
                r.hasRestrictedChecks = true;
                r.items.add(new AuditItem("Proses", "Audit IOC, Memori & Skrip Boot", "TERBATAS (Butuh Root)", "Akses /data/local/tmp dan /proc/<pid> dibatasi tanpa Root; hanya audit paket & izin yang berjalan", 0));
            } else {
                r.items.add(new AuditItem("Proses", "Audit IOC, Memori & Skrip Boot", "AMAN", "0 anomali (cache ART JIT normal dikecualikan)", 0));
            }
        } else {
            r.processIssues += scan.size();
            StringBuilder ev = new StringBuilder();
            int lim = Math.min(scan.size(), 5);
            for (int i = 0; i < lim; i++) {
                SecurityScanner.ScanResult sr = scan.get(i);
                ev.append("[").append(sr.category).append("] ").append(sr.threatName).append(" -> ").append(sr.threatPath).append("\n");
            }
            r.items.add(new AuditItem("Proses", scan.size() + " Anomali Sistem Terdeteksi", "WASPADA", ev.toString().trim(), Math.min(30, scan.size() * 12)));
        }
    }

    private static void checkNetworkAndProxy(Context ctx, DeepAuditReport r) {
        String proxy = "";
        try {
            proxy = Settings.Global.getString(ctx.getContentResolver(), Settings.Global.HTTP_PROXY);
        } catch (Exception ignored) {}
        if (proxy != null && !proxy.trim().isEmpty() && !":0".equals(proxy.trim())) {
            r.networkIssues++;
            r.items.add(new AuditItem("Jaringan", "Proxy Global Aktif", "TINJAU", "http_proxy = " + proxy, 10));
        } else {
            r.items.add(new AuditItem("Jaringan", "Proxy Sistem Global", "AMAN", "Tidak ada proxy tersembunyi", 0));
        }

        String pDns = "";
        try {
            pDns = Settings.Global.getString(ctx.getContentResolver(), "private_dns_mode");
        } catch (Exception ignored) {}
        boolean dnsOn = "hostname".equalsIgnoreCase(pDns) || "opportunistic".equalsIgnoreCase(pDns);
        r.items.add(new AuditItem("Jaringan", "Private DNS Android", dnsOn ? "AMAN" : "INFO", "Mode: " + (pDns == null || pDns.isEmpty() ? "otomatis" : pDns), 0));

        List<SecurityScanner.PortInfo> ports = SecurityScanner.scanPorts(ctx);
        if (SecurityScanner.hasAutoRemediableFindings(null, ports)) {
            r.hasAutoRemediable = true;
        }
        if (SecurityScanner.lastPortScanRestricted) {
            r.hasRestrictedChecks = true;
            r.items.add(new AuditItem("Jaringan", "Port Lokal Berisiko", "TERBATAS (Butuh Root)", "Akses /proc/net/tcp dibatasi oleh Android tanpa Root", 0));
        } else {
            int openCount = 0;
            StringBuilder openEv = new StringBuilder();
            if (ports != null) {
                for (SecurityScanner.PortInfo p : ports) {
                    if ("LISTENING".equals(p.status)) {
                        openCount++;
                        openEv.append("Port ").append(p.port).append("/").append(p.protocol).append(" (").append(p.service).append(")\n");
                    }
                }
            }
            if (openCount > 0) {
                r.networkIssues += openCount;
                r.items.add(new AuditItem("Jaringan", openCount + " Port Berisiko Terbuka", "WASPADA", openEv.toString().trim(), Math.min(24, openCount * 10)));
            } else {
                r.items.add(new AuditItem("Jaringan", "Port Lokal Berisiko", "AMAN", "0 dari 15 port target terbuka", 0));
            }
        }

        try {
            String host = "one.one.one.one";
            String ip = InetAddress.getByName(host).getHostAddress();
            SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (SSLSocket sock = (SSLSocket) sf.createSocket()) {
                SSLParameters params = sock.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                sock.setSSLParameters(params);
                sock.connect(new InetSocketAddress(host, 443), 4000);
                sock.setSoTimeout(4000);
                sock.startHandshake();
                SSLSession sess = sock.getSession();
                HostnameVerifier hv = HttpsURLConnection.getDefaultHostnameVerifier();
                if (!hv.verify(host, sess)) {
                    throw new SSLPeerUnverifiedException("Hostname verification failed for " + host);
                }
                r.items.add(new AuditItem("Jaringan", "Enkripsi TLS & DNS", "AMAN", host + " -> " + ip + " · " + sess.getProtocol(), 0));
            }
        } catch (SSLException e) {
            r.networkIssues++;
            r.items.add(new AuditItem("Jaringan", "Verifikasi TLS Gagal", "WASPADA", "Sertifikat/hostname tidak valid: " + e.getMessage(), 20));
        } catch (Exception e) {
            r.items.add(new AuditItem("Jaringan", "Uji TLS Jaringan", "INFO", "Offline atau timeout: " + e.getClass().getSimpleName(), 0));
        }
    }

    private static void checkPrivacyApps(Context ctx, DeepAuditReport r) {
        int risky = 0;
        StringBuilder ev = new StringBuilder();
        try {
            PackageManager pm = ctx.getPackageManager();
            List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            String self = ctx.getPackageName();
            for (PackageInfo pi : pkgs) {
                if (pi.packageName == null || pi.packageName.equals(self)) continue;
                if (pi.applicationInfo != null && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                if (pi.requestedPermissions == null) continue;
                boolean cam = false, mic = false, loc = false, sms = false, call = false;
                for (String perm : pi.requestedPermissions) {
                    if ("android.permission.CAMERA".equals(perm)) cam = true;
                    else if ("android.permission.RECORD_AUDIO".equals(perm)) mic = true;
                    else if ("android.permission.ACCESS_FINE_LOCATION".equals(perm)) loc = true;
                    else if ("android.permission.READ_SMS".equals(perm)) sms = true;
                    else if ("android.permission.READ_CALL_LOG".equals(perm)) call = true;
                }
                int sc = (cam ? 1 : 0) + (mic ? 1 : 0) + (loc ? 1 : 0) + (sms ? 2 : 0) + (call ? 2 : 0);
                if (sc >= 4) {
                    risky++;
                    if (risky <= 6) {
                        CharSequence lbl = pi.applicationInfo != null ? pi.applicationInfo.loadLabel(pm) : pi.packageName;
                        ev.append("• ").append(lbl != null ? lbl.toString() : pi.packageName).append("\n");
                    }
                }
            }
        } catch (Exception ignored) {}
        if (risky > 0) {
            r.privacyIssues = risky;
            r.items.add(new AuditItem("Privasi", risky + " Aplikasi Izin Sensitif", "TINJAU", ev.toString().trim(), Math.min(12, risky * 3)));
        } else {
            r.items.add(new AuditItem("Privasi", "Audit Izin Aplikasi", "AMAN", "Tidak ada kombinasi izin pengawasan berisiko tinggi", 0));
        }
    }

    private static String readFirstLine(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String ln = br.readLine();
            return ln != null ? ln.trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String getProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class, String.class).invoke(null, key, "");
        } catch (Throwable ignored) {
            return "";
        }
    }
}
