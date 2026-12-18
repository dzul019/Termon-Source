package com.ilmi.termon.security;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import com.ilmi.termon.Logger;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.core.RootHandler;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SecurityScanner {
    private static final String TAG = "SecurityScanner";
    private static final long MALWARE_SCAN_INTERVAL = 12 * 60 * 60 * 1000L;
    private static final long PORT_SCAN_INTERVAL = 24 * 60 * 60 * 1000L;
    private static final int MAX_SCAN_DEPTH = 6;
    private static final Pattern SAFE_PKG_PATTERN = Pattern.compile("^[a-zA-Z0-9._]+$");
    private static final Pattern PID_PATTERN = Pattern.compile("PID (\\d+)");

    private static volatile long lastMalwareScan = 0;
    private static volatile long lastPortScan = 0;
    public static volatile boolean lastMalwareScanRestricted = false;
    public static volatile boolean lastPortScanRestricted = false;

    public static class ScanResult {
        public boolean threatFound;
        public String threatName;
        public String threatPath;
        public String category;
        public int severity;
    }

    public static class PortInfo {
        public int port;
        public String protocol;
        public String status;
        public String service;
        public boolean isSafe;
    }

    private static final String[] SPYWARE_IOC_SIGNATURES = {
        "chrysaor", "pegasus", "finspy", "finfisher", "predator", "cytrox",
        "hermit", "candiru", "quadream", "spynote", "ahmyth", "cerberus",
        "anubis", "flubot", "hydra", "medusa", "triada", "joker",
        "mspy", "flexispy", "cocoshield", "spyzie", "hoverwatch",
        "frida-server", "frida-agent", "frida-gadget", "metasploit",
        "msfvenom", "meterpreter", "reverse_shell", "bind_shell", "cobaltstrike"
    };

    private static final String[] SUSPICIOUS_EXEC_DIRS = {
        "/data/local/tmp",
        "/dev/.tmp",
        "/data/adb/service.d",
        "/data/adb/post-fs-data.d",
        "/sdcard/Download"
    };

    private static final String[] ALLOWLISTED_DELETE_ROOTS = {
        "/data/local/tmp/",
        "/dev/.tmp/",
        "/data/adb/service.d/",
        "/data/adb/post-fs-data.d/",
        "/sdcard/Download/",
        "/storage/emulated/0/Download/"
    };

    private static final int[] SUSPICIOUS_PORTS = {
        22, 23, 1337, 3389, 4444, 5555, 6666, 7777, 8888, 9001, 9999, 12345, 27042, 27043, 31337
    };

    public static void init(Context context) {
        long now = System.currentTimeMillis();
        Logger.add("SecurityScanner init at " + now);
        if (now - lastMalwareScan > MALWARE_SCAN_INTERVAL) {
            scanMalware(context);
            lastMalwareScan = now;
        }
        if (now - lastPortScan > PORT_SCAN_INTERVAL) {
            scanPorts(context);
            lastPortScan = now;
        }
    }

    public static void scanNow(Context context) {
        scanMalware(context);
        scanPorts(context);
    }

    private static ScanResult makeFinding(String category, String name, String path, int severity) {
        ScanResult r = new ScanResult();
        r.threatFound = true;
        r.category = category;
        r.threatName = name;
        r.threatPath = path;
        r.severity = severity;
        return r;
    }

    public interface ScanProgressListener {
        void onStep(int step, int total, String message);
    }

    private static boolean isBenignAndroidMemfd(String lower) {
        return lower.contains("jit-cache")
            || lower.contains("jit-zygote-cache")
            || lower.contains("dalvik-jit")
            || lower.contains("ashmem")
            || lower.contains("gralloc")
            || lower.contains("binder")
            || lower.contains("kgsl")
            || lower.contains("mali");
    }

    public static List<ScanResult> scanMalware(Context context) {
        return scanMalwareWithProgress(context, null);
    }

    public static List<ScanResult> scanMalwareWithProgress(Context context, ScanProgressListener listener) {
        List<ScanResult> results = new ArrayList<>();
        lastMalwareScan = System.currentTimeMillis();
        lastMalwareScanRestricted = false;

        if (listener != null) listener.onStep(1, 6, "Memeriksa file & signature IOC (/data/local/tmp, Download, adb)...");
        scanFilesystemIOCs(results);

        if (listener != null) listener.onStep(2, 6, "Memindai proses fileless & peta memori /proc (non-JIT)...");
        scanFilelessProcesses(results);

        if (listener != null) listener.onStep(3, 6, "Memeriksa skrip boot & persistensi (service.d, post-fs-data.d)...");
        scanPersistenceScripts(results);

        if (listener != null) listener.onStep(4, 6, "Mengaudit paket terpasang & izin berisiko tinggi...");
        if (context != null) {
            scanDangerousPrivilegedApps(context, results);
        }

        if (listener != null) listener.onStep(5, 6, "Memeriksa layanan aksesibilitas & device admin aktif...");
        if (context != null) {
            scanAccessibilityAndAdminAbuse(context, results);
        }

        if (listener != null) listener.onStep(6, 6, "Memeriksa integritas SELinux & intrusi TCP native...");
        scanSelinuxAndIntegrity(results);

        if (!results.isEmpty() && context != null) {
            String msg = "SECURITY ALERT: " + results.size() + " anomalies detected";
            Logger.add(msg);
            NotificationHelper.showSecurityAlert(context, msg);
        } else {
            Logger.add("Deep security scan: Clean");
        }
        return results;
    }

    private static void scanFilesystemIOCs(List<ScanResult> results) {
        boolean rooted = RootHandler.isRooted();
        for (String path : SUSPICIOUS_EXEC_DIRS) {
            File dir = new File(path);
            File[] listed = dir.listFiles();
            if (listed != null) {
                scanDirectory(dir, results, 0);
            } else if (rooted) {
                String out = RootHandler.executeCommand("find '" + path + "' -maxdepth 3 -type f 2>/dev/null");
                if (out != null && !out.trim().isEmpty()) {
                    for (String fp : out.split("\r?\n")) {
                        String clean = fp.trim();
                        if (clean.isEmpty()) continue;
                        String low = clean.toLowerCase(Locale.ROOT);
                        for (String sig : SPYWARE_IOC_SIGNATURES) {
                            if (low.contains(sig)) {
                                results.add(makeFinding("SPYWARE_IOC", sig, clean, 90));
                                break;
                            }
                        }
                    }
                }
            } else if ("/data/local/tmp".equals(path)) {
                lastMalwareScanRestricted = true;
            }
        }
    }

    private static void scanDirectory(File dir, List<ScanResult> results, int depth) {
        if (depth > MAX_SCAN_DEPTH) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (java.nio.file.Files.isSymbolicLink(dir.toPath())) return;
            } catch (Exception ignored) {
            }
        }
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(file, results, depth + 1);
            } else {
                String name = file.getName().toLowerCase(Locale.ROOT);
                for (String sig : SPYWARE_IOC_SIGNATURES) {
                    if (name.contains(sig)) {
                        results.add(makeFinding("SPYWARE_IOC", sig, file.getAbsolutePath(), 90));
                        break;
                    }
                }
                if (file.getAbsolutePath().startsWith("/data/local/tmp/") && file.canExecute() && !name.endsWith(".sh")) {
                    results.add(makeFinding("TMP_EXECUTABLE", "Executable in /data/local/tmp", file.getAbsolutePath(), 80));
                }
            }
        }
    }

    private static void scanFilelessProcesses(List<ScanResult> results) {
        File proc = new File("/proc");
        File[] entries = proc.listFiles();
        if (entries == null) {
            lastMalwareScanRestricted = true;
            return;
        }
        int readableProcs = 0;
        for (File entry : entries) {
            String name = entry.getName();
            if (!name.matches("\\d+")) continue;
            try {
                File exe = new File(entry, "exe");
                String target = exe.getCanonicalPath();
                String lowerTarget = target.toLowerCase(Locale.ROOT);
                if ((lowerTarget.contains("(deleted)") || lowerTarget.contains("memfd:") || lowerTarget.startsWith("/data/local/tmp"))
                    && !isBenignAndroidMemfd(lowerTarget)) {
                    results.add(makeFinding("FILELESS_PROC", "Suspicious process PID " + name, target, 95));
                }
            } catch (Exception ignored) {
            }
            try (BufferedReader br = new BufferedReader(new FileReader(new File(entry, "maps")))) {
                readableProcs++;
                String line;
                int linesRead = 0;
                while ((line = br.readLine()) != null && linesRead < 250) {
                    linesRead++;
                    String lower = line.toLowerCase(Locale.ROOT);
                    boolean suspiciousMemfd = lower.contains("memfd:") && !isBenignAndroidMemfd(lower);
                    if (lower.contains("frida") || suspiciousMemfd || lower.contains("libsubstrate") || lower.contains("pegasus")) {
                        results.add(makeFinding("MEM_INJECTION", "Injected library in PID " + name, line.trim(), 95));
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (readableProcs <= 1 && !RootHandler.isRooted()) {
            lastMalwareScanRestricted = true;
        }
    }

    private static void scanPersistenceScripts(List<ScanResult> results) {
        String[] bootDirs = {"/data/adb/service.d", "/data/adb/post-fs-data.d"};
        String[] badCmds = {"nc -e", "bash -i", "/dev/tcp/", "curl ", "wget ", "frida-server", "setenforce 0"};
        String fileMarker = "__TERMON_FILE_" + java.util.UUID.randomUUID().toString().replace("-", "") + "__:";
        Set<String> seenScripts = new HashSet<>();
        for (String dPath : bootDirs) {
            File dir = new File(dPath);
            File[] scripts = dir.listFiles();
            if (scripts == null) {
                if (RootHandler.isRooted()) {
                    String out = RootHandler.executeCommand("for f in '" + dPath + "'/*; do [ -f \"$f\" ] || continue; echo \"" + fileMarker + "$f\"; head -c 65536 \"$f\" 2>/dev/null; echo \"\"; done");
                    if (out != null && !out.isEmpty()) {
                        String curFile = null;
                        boolean flaggedCur = false;
                        for (String line : out.split("\n")) {
                            if (line.startsWith(fileMarker)) {
                                String candidate = line.substring(fileMarker.length()).trim();
                                if (candidate.startsWith(dPath + "/") && !candidate.contains("..")) {
                                    curFile = candidate;
                                } else {
                                    curFile = null;
                                }
                                flaggedCur = false;
                                continue;
                            }
                            if (curFile == null || flaggedCur) continue;
                            String lower = line.toLowerCase(Locale.ROOT);
                            for (String bad : badCmds) {
                                if (lower.contains(bad)) {
                                    if (seenScripts.add(curFile)) {
                                        results.add(makeFinding("BOOT_PERSISTENCE", "Suspicious boot script (" + bad.trim() + ")", curFile, 85));
                                    }
                                    flaggedCur = true;
                                    break;
                                }
                            }
                        }
                    }
                } else {
                    lastMalwareScanRestricted = true;
                }
                continue;
            }
            for (File script : scripts) {
                if (!script.isFile() || script.length() > 65536) continue;
                String scriptPath = script.getAbsolutePath();
                boolean flagged = false;
                try (BufferedReader br = new BufferedReader(new FileReader(script))) {
                    String line;
                    while (!flagged && (line = br.readLine()) != null) {
                        String lower = line.toLowerCase(Locale.ROOT);
                        for (String bad : badCmds) {
                            if (lower.contains(bad)) {
                                if (seenScripts.add(scriptPath)) {
                                    results.add(makeFinding("BOOT_PERSISTENCE", "Suspicious boot script (" + bad.trim() + ")", scriptPath, 85));
                                }
                                flagged = true;
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void scanDangerousPrivilegedApps(Context context, List<ScanResult> results) {
        try {
            PackageManager pm = context.getPackageManager();
            List<PackageInfo> packages = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            String selfPkg = context.getPackageName();
            for (PackageInfo pi : packages) {
                if (pi.packageName == null || pi.packageName.equals(selfPkg)) continue;
                if (pi.applicationInfo != null && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                String lowerPkg = pi.packageName.toLowerCase(Locale.ROOT);
                for (String sig : SPYWARE_IOC_SIGNATURES) {
                    if (lowerPkg.contains(sig)) {
                        results.add(makeFinding("SPYWARE_PKG", sig, pi.packageName, 95));
                        break;
                    }
                }
                if (pi.requestedPermissions == null) continue;
                Set<String> perms = new HashSet<>(Arrays.asList(pi.requestedPermissions));
                boolean hasMic = perms.contains("android.permission.RECORD_AUDIO");
                boolean hasCam = perms.contains("android.permission.CAMERA");
                boolean hasLoc = perms.contains("android.permission.ACCESS_FINE_LOCATION");
                boolean hasSms = perms.contains("android.permission.READ_SMS");
                boolean hasCall = perms.contains("android.permission.READ_CALL_LOG");
                if (hasMic && hasCam && hasLoc && (hasSms || hasCall)) {
                    String installer = null;
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            android.content.pm.InstallSourceInfo info = pm.getInstallSourceInfo(pi.packageName);
                            installer = info != null ? info.getInstallingPackageName() : null;
                        } else {
                            installer = pm.getInstallerPackageName(pi.packageName);
                        }
                    } catch (Throwable ignored) {}
                    boolean officialStore = "com.android.vending".equals(installer)
                        || "com.vivo.appstore".equals(installer)
                        || "com.transsion.phoenix".equals(installer)
                        || "com.palmstore.palmstore".equals(installer)
                        || "com.sec.android.app.samsungapps".equals(installer)
                        || "com.xiaomi.mipicks".equals(installer)
                        || "com.heytap.market".equals(installer);
                    boolean debuggable = pi.applicationInfo != null && (pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
                    if (!officialStore || debuggable) {
                        String reason = debuggable ? "Aplikasi debuggable dengan izin pengawasan tinggi" : "Aplikasi luar toko resmi dengan izin kamera/mic/lokasi";
                        results.add(makeFinding("SPYWARE_BEHAVIOR", reason, pi.packageName, 85));
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Package audit failed", e);
        }
    }

    private static void scanAccessibilityAndAdminAbuse(Context context, List<ScanResult> results) {
        try {
            String acc = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (acc != null && !acc.trim().isEmpty()) {
                for (String svc : acc.split(":")) {
                    String lower = svc.toLowerCase(Locale.ROOT);
                    if (!lower.contains("google") && !lower.contains("android") && !lower.contains(context.getPackageName())) {
                        results.add(makeFinding("ACCESSIBILITY_AUDIT", "Third-party Accessibility Service", svc, 60));
                    }
                }
            }
            DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null) {
                List<ComponentName> admins = dpm.getActiveAdmins();
                if (admins != null) {
                    for (ComponentName admin : admins) {
                        String pkg = admin.getPackageName();
                        if (!pkg.contains("google") && !pkg.contains("android") && !pkg.equals(context.getPackageName())) {
                            results.add(makeFinding("DEVICE_ADMIN", "Active Device Admin", pkg, 70));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void scanSelinuxAndIntegrity(List<ScanResult> results) {
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/fs/selinux/enforce"))) {
            String val = br.readLine();
            if ("0".equals(val != null ? val.trim() : "")) {
                results.add(makeFinding("SELINUX_WEAK", "SELinux is Permissive", "/sys/fs/selinux/enforce", 75));
            }
        } catch (Exception ignored) {
        }
        try {
            if (NativeBridge.safeCheckNetworkIntrusionNative()) {
                results.add(makeFinding("NATIVE_NET", "Suspicious native TCP intrusion detected", "/proc/net/tcp", 85));
            }
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private static boolean isSafeDeleteTarget(String rawPath, boolean rooted) {
        if (rawPath == null || rawPath.isEmpty()) return false;
        if (rawPath.contains(";") || rawPath.contains("&") || rawPath.contains("|")
            || rawPath.contains("$") || rawPath.contains("`") || rawPath.contains("\n")
            || rawPath.contains("\r") || rawPath.indexOf('\0') >= 0 || rawPath.contains("\\")
            || rawPath.contains("'") || rawPath.indexOf(34) >= 0 || rawPath.contains("..")) {
            return false;
        }
        try {
            File target = new File(rawPath);
            if (target.isDirectory()) return false;
            if (!target.exists() && !rooted) return false;
            String canonical = target.getCanonicalPath();
            for (String allowedRoot : ALLOWLISTED_DELETE_ROOTS) {
                if (canonical.startsWith(allowedRoot) && canonical.length() > allowedRoot.length()) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean isSafeUninstallPkg(Context ctx, String pkg) {
        if (pkg == null || !SAFE_PKG_PATTERN.matcher(pkg).matches()) return false;
        if (pkg.equals(ctx.getPackageName())) return false;
        if (pkg.equals("android") || pkg.startsWith("com.android.") || pkg.startsWith("com.google.android.")) return false;
        return true;
    }

    public static boolean hasAutoRemediableFindings(List<ScanResult> findings, List<PortInfo> ports) {
        if (findings != null) {
            for (ScanResult r : findings) {
                if ("SPYWARE_IOC".equals(r.category)
                    || "TMP_EXECUTABLE".equals(r.category)
                    || "BOOT_PERSISTENCE".equals(r.category)
                    || "FILELESS_PROC".equals(r.category)
                    || "MEM_INJECTION".equals(r.category)
                    || "SPYWARE_PKG".equals(r.category)
                    || "SELINUX_WEAK".equals(r.category)) {
                    return true;
                }
            }
        }
        if (ports != null) {
            for (PortInfo p : ports) {
                if ("LISTENING".equals(p.status) && p.port == 5555) {
                    return true;
                }
            }
        }
        return false;
    }

    public static String remediateAll(Context context) {
        List<ScanResult> findings = scanMalware(context);
        List<PortInfo> ports = scanPorts(context);
        StringBuilder log = new StringBuilder();
        log.append("Laporan Pembersihan Termon\n\n");
        int removed = 0;
        int manualReview = 0;
        boolean rooted = RootHandler.isRooted();

        for (ScanResult r : findings) {
            if ("SPYWARE_IOC".equals(r.category) || "TMP_EXECUTABLE".equals(r.category) || "BOOT_PERSISTENCE".equals(r.category)) {
                if (isSafeDeleteTarget(r.threatPath, rooted)) {
                    String canonPath = null;
                    try {
                        canonPath = new File(r.threatPath).getCanonicalPath();
                    } catch (Exception ignored) {}
                    boolean deleted = false;
                    if (canonPath != null && isSafeDeleteTarget(canonPath, rooted)) {
                        File f = new File(canonPath);
                        deleted = f.exists() && f.delete();
                        if (!deleted && rooted) {
                            String out = RootHandler.executeCommand("[ -f '" + canonPath + "' ] && [ ! -L '" + canonPath + "' ] && rm -f '" + canonPath + "' && test ! -e '" + canonPath + "' && echo __OK");
                            deleted = out != null && out.contains("__OK");
                        }
                    }
                    if (deleted) {
                        removed++;
                        log.append("[DIHAPUS] ").append(r.threatPath).append("\n");
                    } else {
                        manualReview++;
                        log.append("[GAGAL HAPUS] ").append(r.threatPath).append("\n");
                    }
                } else {
                    manualReview++;
                    log.append("[LEWATI PATH] ").append(r.threatPath).append("\n");
                }
            } else if ("FILELESS_PROC".equals(r.category) || "MEM_INJECTION".equals(r.category)) {
                Matcher m = PID_PATTERN.matcher(r.threatName != null ? r.threatName : "");
                if (m.find() && rooted) {
                    int pid = Integer.parseInt(m.group(1));
                    if (pid > 100 && pid != android.os.Process.myPid()) {
                        String out = RootHandler.executeCommand("kill -9 " + pid + " 2>/dev/null && echo __OK");
                        if (out != null && out.contains("__OK")) {
                            removed++;
                            log.append("[PROSES DIHENTIKAN] PID ").append(pid).append("\n");
                        } else {
                            manualReview++;
                            log.append("[GAGAL HENTIKAN] PID ").append(pid).append("\n");
                        }
                    }
                } else {
                    manualReview++;
                    log.append("[TINJAU] ").append(r.threatName).append("\n");
                }
            } else if ("SPYWARE_PKG".equals(r.category)) {
                if (rooted && context != null && r.threatPath != null && r.threatPath.matches("^[a-zA-Z0-9._]+$") && isSafeUninstallPkg(context, r.threatPath)) {
                    String out = RootHandler.executeCommand("am force-stop " + r.threatPath + "; pm uninstall --user 0 " + r.threatPath);
                    if (out != null && out.toLowerCase(Locale.US).contains("success")) {
                        removed++;
                        log.append("[PAKET DIHAPUS] ").append(r.threatPath).append("\n");
                    } else {
                        manualReview++;
                        log.append("[GAGAL HAPUS PAKET] ").append(r.threatPath).append("\n");
                    }
                } else {
                    manualReview++;
                    log.append("[TINJAU PAKET] ").append(r.threatPath).append("\n");
                }
            } else if ("SELINUX_WEAK".equals(r.category)) {
                if (rooted) {
                    String out = RootHandler.executeCommand("setenforce 1 2>/dev/null && getenforce");
                    if (out != null && out.toLowerCase(Locale.US).contains("enforcing")) {
                        removed++;
                        log.append("[DIPERKERAS] SELinux dikembalikan ke Enforcing\n");
                    } else {
                        manualReview++;
                        log.append("[GAGAL] SELinux tidak dapat diubah ke Enforcing\n");
                    }
                } else {
                    manualReview++;
                    log.append("[BUTUH ROOT] SELinux Permissive\n");
                }
            } else {
                manualReview++;
                log.append("[TINJAU MANUAL] ").append(r.category).append(": ").append(r.threatPath).append("\n");
            }
        }

        for (PortInfo p : ports) {
            if (!p.isSafe && "LISTENING".equals(p.status) && p.port == 5555) {
                if (rooted) {
                    String out = RootHandler.executeCommand("setprop service.adb.tcp.port -1 && stop adbd && start adbd && getprop service.adb.tcp.port");
                    if (out != null && out.trim().equals("-1")) {
                        removed++;
                        log.append("[PORT DITUTUP] ADB-WiFi 5555 dinonaktifkan\n");
                    } else {
                        manualReview++;
                        log.append("[GAGAL TUTUP PORT] ADB-WiFi 5555\n");
                    }
                } else {
                    manualReview++;
                    log.append("[BUTUH ROOT] ADB-WiFi 5555 terbuka\n");
                }
            }
        }

        log.append("\nRingkasan: ").append(removed).append(" ditangani, ")
           .append(manualReview).append(" perlu tinjauan manual.");
        Logger.add("[Remediation] " + removed + " threats neutralized");
        return log.toString();
    }

    public static List<PortInfo> scanPorts(Context context) {
        List<PortInfo> results = new ArrayList<>();
        lastPortScan = System.currentTimeMillis();
        lastPortScanRestricted = false;
        Set<Integer> listeningPorts = readListeningTcpPorts();

        boolean hasThreat = false;
        for (int port : SUSPICIOUS_PORTS) {
            PortInfo info = new PortInfo();
            info.port = port;
            info.protocol = "TCP";
            if (listeningPorts == null) {
                info.status = "TERBATAS";
                info.isSafe = true;
            } else {
                boolean open = listeningPorts.contains(port);
                info.status = open ? "LISTENING" : "closed";
                info.isSafe = !open;
                if (open) hasThreat = true;
            }
            info.service = getServiceName(port);
            results.add(info);
        }

        if (listeningPorts == null) {
            Logger.add("Port scan restricted (requires Root)");
        } else if (hasThreat && context != null) {
            String msg = "PORT ALERT: Suspicious listening port detected";
            Logger.add(msg);
            NotificationHelper.showSecurityAlert(context, msg);
        } else {
            Logger.add("Port scan: No suspicious listening ports");
        }
        return results;
    }

    private static void parseProcNetLines(String content, Set<Integer> ports) {
        if (content == null || content.isEmpty()) return;
        for (String line : content.split("\r?\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("sl")) continue;
            String[] parts = trimmed.split("\\s+");
            if (parts.length > 3) {
                String state = parts[3];
                if (!"0A".equalsIgnoreCase(state)) continue;
                String localAddr = parts[1];
                int colon = localAddr.indexOf(':');
                if (colon >= 0 && colon + 1 < localAddr.length()) {
                    try {
                        int portNum = Integer.parseInt(localAddr.substring(colon + 1), 16);
                        ports.add(portNum);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
    }

    private static Set<Integer> readListeningTcpPorts() {
        Set<Integer> ports = new HashSet<>();
        boolean anyRead = false;
        String[] procFiles = {"/proc/net/tcp", "/proc/net/tcp6"};
        for (String path : procFiles) {
            try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                anyRead = true;
                String line = reader.readLine();
                while ((line = reader.readLine()) != null) {
                    parseProcNetLines(line, ports);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed reading " + path, e);
            }
        }
        if (!anyRead && RootHandler.isRooted()) {
            String out = RootHandler.executeCommand("cat /proc/net/tcp /proc/net/tcp6 2>/dev/null");
            if (out != null && out.contains("local_address")) {
                anyRead = true;
                parseProcNetLines(out, ports);
            }
        }
        if (!anyRead) {
            lastPortScanRestricted = true;
            return null;
        }
        return ports;
    }

    private static String getServiceName(int port) {
        switch (port) {
            case 22: return "SSH";
            case 23: return "Telnet";
            case 1337: return "Backdoor/C2";
            case 3389: return "RDP";
            case 4444: return "Metasploit";
            case 5555: return "ADB-WiFi";
            case 6666: return "IRC-C2";
            case 27042:
            case 27043: return "Frida";
            case 31337: return "Backdoor";
            default: return "Suspicious";
        }
    }

    public static String getSecurityReport(Context context) {
        return generateReport(context);
    }

    public static String generateReport(Context context) {
        StringBuilder report = new StringBuilder();
        report.append("Termon Deep Security Audit\n");
        report.append("Checks: Spyware IOC, Fileless Proc, Mem Injection, Boot Scripts, Perms, Ports, SELinux\n\n");

        List<ScanResult> findings = scanMalware(context);
        List<PortInfo> ports = scanPorts(context);
        List<PortInfo> openUnsafe = new ArrayList<>();
        for (PortInfo p : ports) {
            if (!p.isSafe && "LISTENING".equals(p.status)) {
                openUnsafe.add(p);
            }
        }

        if (findings.isEmpty() && openUnsafe.isEmpty()) {
            if (lastMalwareScanRestricted || lastPortScanRestricted) {
                report.append("Status: PARTIAL (Non-Root)\nNo anomalies found in accessible checks, but some deep scans were restricted without Root.");
            } else {
                report.append("Status: CLEAN\nNo spyware indicators, injected processes, or exposed backdoor ports found.");
            }
            return report.toString();
        }

        report.append("Anomalies found: ").append(findings.size()).append("\n");
        int limit = Math.min(findings.size(), 12);
        for (int i = 0; i < limit; i++) {
            ScanResult r = findings.get(i);
            report.append("- [").append(r.category).append("] ")
                .append(r.threatName).append(" -> ").append(r.threatPath).append("\n");
        }
        if (findings.size() > limit) {
            report.append("...and ").append(findings.size() - limit).append(" more.\n");
        }

        report.append("\nSuspicious open ports: ").append(openUnsafe.size()).append("\n");
        for (PortInfo p : openUnsafe) {
            report.append("- Port ").append(p.port).append(" (").append(p.service).append(")\n");
        }
        return report.toString();
    }

    public static boolean shouldScanMalware() {
        return System.currentTimeMillis() - lastMalwareScan > MALWARE_SCAN_INTERVAL;
    }

    public static boolean shouldScanPorts() {
        return System.currentTimeMillis() - lastPortScan > PORT_SCAN_INTERVAL;
    }
}
