package com.ilmi.termon.core;

import android.content.Context;
import com.ilmi.termon.utils.Lang;
import java.io.File;
import java.util.Locale;

public class TermonModuleManager {
    public static final String MOD_DIR = "/data/adb/modules/termon_bridge";
    public static final String BACKUP_CONF = "/data/adb/termon_kernel_backup.conf";
    public static final Object BACKUP_LOCK = new Object();
    public static final String PREFS = "termon_module_prefs";
    public static final String KEY_PERM = "mod_perm_oom";
    public static final String KEY_PERF = "mod_perf_bridge";
    public static final String KEY_HOSTS = "mod_hosts_adblock";
    public static final String KEY_NET = "mod_net_bbr";
    public static final int MODULE_VERSION = 88;
    private static final java.util.concurrent.ExecutorService FLAG_EXEC = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-mod-flag");
        t.setDaemon(true);
        return t;
    });

    private static final String[] DEFAULT_BLOCK_HOSTS = {
        "0.0.0.0 doubleclick.net",
        "0.0.0.0 googleads.g.doubleclick.net",
        "0.0.0.0 pagead2.googlesyndication.com",
        "0.0.0.0 adservice.google.com",
        "0.0.0.0 analytics.tiktok.com",
        "0.0.0.0 ads.tiktok.com",
        "0.0.0.0 graph.facebook.com",
        "0.0.0.0 pixel.facebook.com",
        "0.0.0.0 app-measurement.com",
        "0.0.0.0 crashlytics.com",
        "0.0.0.0 unityads.unity3d.com",
        "0.0.0.0 applovin.com",
        "0.0.0.0 ironsrc.com",
        "0.0.0.0 vungle.com",
        "0.0.0.0 chartboost.com",
        "0.0.0.0 mopub.com",
        "0.0.0.0 taboola.com",
        "0.0.0.0 outbrain.com",
        "0.0.0.0 scorecardresearch.com",
        "0.0.0.0 adjust.com",
        "0.0.0.0 appsflyer.com",
        "0.0.0.0 branch.io",
        "0.0.0.0 sentry.io"
    };

    public static String buildSafeReadBackupSnippet() {
        return "if [ -f \"$BACKUP\" ]; then while IFS='=' read -r _k _v; do "
            + "case \"$_v\" in ''|*[!0-9a-zA-Z._-]*) continue ;; esac; "
            + "case \"$_k\" in "
            + "ORIG_SWAPPINESS) ORIG_SWAPPINESS=\"$_v\" ;; "
            + "ORIG_TCP_CC) ORIG_TCP_CC=\"$_v\" ;; "
            + "ORIG_QDISC) ORIG_QDISC=\"$_v\" ;; "
            + "ORIG_TFO) ORIG_TFO=\"$_v\" ;; "
            + "ORIG_MIN_RR) ORIG_MIN_RR=\"$_v\" ;; "
            + "ORIG_PEAK_RR) ORIG_PEAK_RR=\"$_v\" ;; "
            + "esac; done < \"$BACKUP\"; fi; ";
    }

    public static String buildAtomicBackupSnippet() {
        return "BACKUP=\"" + BACKUP_CONF + "\"; "
            + "BKLOCK=\"${BACKUP}.lock\"; "
            + "bki=0; while ! mkdir \"$BKLOCK\" 2>/dev/null; do bki=$((bki+1)); [ \"$bki\" -ge 20 ] && break; sleep 0.1; done; "
            + "if [ ! -f \"$BACKUP\" ] || ! grep -q '^ORIG_MIN_RR=' \"$BACKUP\" 2>/dev/null || ! grep -q '^ORIG_PEAK_RR=' \"$BACKUP\" 2>/dev/null || ! grep -q '^ORIG_SWAPPINESS=' \"$BACKUP\" 2>/dev/null; then "
            + buildSafeReadBackupSnippet()
            + "BKTMP=\"${BACKUP}.tmp.$$\"; "
            + "{ "
            + "echo \"ORIG_SWAPPINESS=${ORIG_SWAPPINESS:-$(cat /proc/sys/vm/swappiness 2>/dev/null)}\"; "
            + "echo \"ORIG_TCP_CC=${ORIG_TCP_CC:-$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)}\"; "
            + "echo \"ORIG_QDISC=${ORIG_QDISC:-$(cat /proc/sys/net/core/default_qdisc 2>/dev/null)}\"; "
            + "echo \"ORIG_TFO=${ORIG_TFO:-$(cat /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null)}\"; "
            + "echo \"ORIG_MIN_RR=${ORIG_MIN_RR:-$(settings get system min_refresh_rate 2>/dev/null | tr -cd '0-9a-zA-Z._-')}\"; "
            + "echo \"ORIG_PEAK_RR=${ORIG_PEAK_RR:-$(settings get system peak_refresh_rate 2>/dev/null | tr -cd '0-9a-zA-Z._-')}\"; "
            + "} > \"$BKTMP\" && chmod 600 \"$BKTMP\" 2>/dev/null && mv -f \"$BKTMP\" \"$BACKUP\"; "
            + "fi; "
            + "rmdir \"$BKLOCK\" 2>/dev/null; ";
    }

    public static boolean isModuleInstalled() {
        return new File(MOD_DIR + "/module.prop").exists() || RootHandler.checkFileExists(MOD_DIR + "/module.prop");
    }

    public static boolean isFlagEnabled(Context ctx, String key, boolean defVal) {
        if (ctx == null) return defVal;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, defVal);
    }

    public static void setFlagEnabled(Context ctx, String key, boolean val) {
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, val).apply();
        }
        final String flagName = flagFileForKey(key);
        if (flagName == null) return;
        FLAG_EXEC.execute(() -> {
            if (!RootHandler.isRooted() || !isModuleInstalled()) return;
            if (val) {
                RootHandler.executeCommand("echo 1 > " + MOD_DIR + "/flags/" + flagName);
            } else {
                RootHandler.executeCommand("rm -f " + MOD_DIR + "/flags/" + flagName);
            }
            if (KEY_HOSTS.equals(key)) {
                RootHandler.executeCommand("sh " + MOD_DIR + "/termon_ctl.sh " + (val ? "hosts_on" : "hosts_off"));
            } else if (KEY_NET.equals(key)) {
                synchronized (BACKUP_LOCK) {
                    RootHandler.executeCommand("sh " + MOD_DIR + "/termon_ctl.sh " + (val ? "net_on" : "net_off"));
                }
            }
        });
    }

    private static String flagFileForKey(String key) {
        if (KEY_PERM.equals(key)) return "perm_oom";
        if (KEY_PERF.equals(key)) return "perf_bridge";
        if (KEY_HOSTS.equals(key)) return "hosts_adblock";
        if (KEY_NET.equals(key)) return "net_bbr";
        return null;
    }

    public static boolean installOrUpdateModule(Context ctx) {
        if (!RootHandler.isRooted()) return false;
        boolean perm = isFlagEnabled(ctx, KEY_PERM, true);
        boolean perf = isFlagEnabled(ctx, KEY_PERF, true);
        boolean hosts = isFlagEnabled(ctx, KEY_HOSTS, false);
        boolean net = isFlagEnabled(ctx, KEY_NET, true);

        StringBuilder hostsBody = new StringBuilder("127.0.0.1 localhost\n::1 localhost\n");
        for (String h : DEFAULT_BLOCK_HOSTS) {
            hostsBody.append(h).append("\n");
        }

        StringBuilder cmd = new StringBuilder();
        cmd.append("mkdir -p ").append(MOD_DIR).append("/flags\n");
        cmd.append("rm -f ").append(MOD_DIR).append("/flags/spy_guard\n");
        cmd.append("cat << 'EOF_PROP' > ").append(MOD_DIR + "/module.prop").append("\n");
        cmd.append("id=termon_bridge\n");
        cmd.append("name=Termon Bridge\n");
        cmd.append("version=v88\n");
        cmd.append("versionCode=88\n");
        cmd.append("author=Termon\n");
        cmd.append("description=Systemless bridge untuk izin, performa, jaringan BBR, dan adblock hosts\n");
        cmd.append("EOF_PROP\n");
        cmd.append("cat << 'EOF_HOSTS' > ").append(MOD_DIR).append("/hosts_termon\n");
        cmd.append(hostsBody);
        cmd.append("EOF_HOSTS\n");
        cmd.append("chmod 644 ").append(MOD_DIR).append("/hosts_termon 2>/dev/null; chcon u:object_r:system_file:s0 ").append(MOD_DIR).append("/hosts_termon 2>/dev/null || true\n");
        cmd.append("cat << 'EOF_CTL' > ").append(MOD_DIR + "/termon_ctl.sh").append("\n");
        cmd.append("#!/system/bin/sh\n");
        cmd.append("MODDIR=\"${0%/*}\"\n");
        cmd.append("ACT=\"$1\"\n");
        cmd.append("ARG=\"$2\"\n");
        cmd.append("BACKUP=\"").append(BACKUP_CONF).append("\"\n");
        cmd.append("save_backup_once() {\n");
        cmd.append("  BKLOCK=\"${BACKUP}.lock\"\n");
        cmd.append("  bki=0; while ! mkdir \"$BKLOCK\" 2>/dev/null; do bki=$((bki+1)); [ \"$bki\" -ge 20 ] && break; sleep 0.1; done\n");
        cmd.append("  if [ ! -f \"$BACKUP\" ] || ! grep -q '^ORIG_MIN_RR=' \"$BACKUP\" 2>/dev/null || ! grep -q '^ORIG_PEAK_RR=' \"$BACKUP\" 2>/dev/null || ! grep -q '^ORIG_SWAPPINESS=' \"$BACKUP\" 2>/dev/null; then\n");
        cmd.append("    ").append(buildSafeReadBackupSnippet()).append("\n");
        cmd.append("    BKTMP=\"${BACKUP}.tmp.$$\"\n");
        cmd.append("    {\n");
        cmd.append("      echo \"ORIG_SWAPPINESS=${ORIG_SWAPPINESS:-$(cat /proc/sys/vm/swappiness 2>/dev/null)}\"\n");
        cmd.append("      echo \"ORIG_TCP_CC=${ORIG_TCP_CC:-$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)}\"\n");
        cmd.append("      echo \"ORIG_QDISC=${ORIG_QDISC:-$(cat /proc/sys/net/core/default_qdisc 2>/dev/null)}\"\n");
        cmd.append("      echo \"ORIG_TFO=${ORIG_TFO:-$(cat /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null)}\"\n");
        cmd.append("      echo \"ORIG_MIN_RR=${ORIG_MIN_RR:-$(settings get system min_refresh_rate 2>/dev/null | tr -cd '0-9a-zA-Z._-')}\"\n");
        cmd.append("      echo \"ORIG_PEAK_RR=${ORIG_PEAK_RR:-$(settings get system peak_refresh_rate 2>/dev/null | tr -cd '0-9a-zA-Z._-')}\"\n");
        cmd.append("    } > \"$BKTMP\" && chmod 600 \"$BKTMP\" 2>/dev/null && mv -f \"$BKTMP\" \"$BACKUP\"\n");
        cmd.append("  fi\n");
        cmd.append("  rmdir \"$BKLOCK\" 2>/dev/null\n");
        cmd.append("}\n");
        cmd.append("restore_rr() {\n");
        cmd.append("  ").append(buildSafeReadBackupSnippet()).append("\n");
        cmd.append("  if [ -n \"$ORIG_MIN_RR\" ] && [ \"$ORIG_MIN_RR\" != \"null\" ]; then settings put system min_refresh_rate \"$ORIG_MIN_RR\" 2>/dev/null; else settings delete system min_refresh_rate 2>/dev/null; fi\n");
        cmd.append("  if [ -n \"$ORIG_PEAK_RR\" ] && [ \"$ORIG_PEAK_RR\" != \"null\" ]; then settings put system peak_refresh_rate \"$ORIG_PEAK_RR\" 2>/dev/null; else settings delete system peak_refresh_rate 2>/dev/null; fi\n");
        cmd.append("}\n");
        cmd.append("save_backup_once\n");
        cmd.append("case \"$ACT\" in\n");
        cmd.append("  mode_smart)\n");
        cmd.append("    settings put global low_power 0 2>/dev/null; restore_rr\n");
        cmd.append("    for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$m\" ] && echo \"$m\" > \"$p/scaling_max_freq\" 2>/dev/null; grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null && echo schedutil > \"$p/scaling_governor\" 2>/dev/null; done\n");
        cmd.append("    echo smart > \"$MODDIR/last_mode\"\n");
        cmd.append("    ;;\n");
        cmd.append("  mode_eco)\n");
        cmd.append("    settings put global low_power 1 2>/dev/null\n");
        cmd.append("    for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); mn=$(cat \"$p/scaling_min_freq\" 2>/dev/null); if [ -n \"$m\" ] && [ -n \"$mn\" ]; then t=$((m * 65 / 100)); [ \"$t\" -lt \"$mn\" ] && t=$mn; pick=$t; if [ -r \"$p/scaling_available_frequencies\" ]; then best=\"\"; for f in $(cat \"$p/scaling_available_frequencies\" 2>/dev/null); do [ \"$f\" -ge \"$mn\" ] && [ \"$f\" -le \"$m\" ] && [ \"$f\" -ge \"$t\" ] && { [ -z \"$best\" ] || [ \"$f\" -lt \"$best\" ]; } && best=$f; done; [ -n \"$best\" ] && pick=$best; fi; echo \"$pick\" > \"$p/scaling_max_freq\" 2>/dev/null; fi; done\n");
        cmd.append("    settings put system min_refresh_rate 60.0 2>/dev/null; settings put system peak_refresh_rate 60.0 2>/dev/null\n");
        cmd.append("    echo eco > \"$MODDIR/last_mode\"\n");
        cmd.append("    ;;\n");
        cmd.append("  mode_bal)\n");
        cmd.append("    settings put global low_power 0 2>/dev/null; restore_rr\n");
        cmd.append("    for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$m\" ] && echo \"$m\" > \"$p/scaling_max_freq\" 2>/dev/null; grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null && echo schedutil > \"$p/scaling_governor\" 2>/dev/null; done\n");
        cmd.append("    echo bal > \"$MODDIR/last_mode\"\n");
        cmd.append("    ;;\n");
        cmd.append("  mode_turbo)\n");
        cmd.append("    settings put global low_power 0 2>/dev/null; restore_rr\n");
        cmd.append("    for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$m\" ] && echo \"$m\" > \"$p/scaling_max_freq\" 2>/dev/null; if grep -qw performance \"$p/scaling_available_governors\" 2>/dev/null; then echo performance > \"$p/scaling_governor\" 2>/dev/null; elif grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null; then echo schedutil > \"$p/scaling_governor\" 2>/dev/null; fi; done\n");
        cmd.append("    echo turbo > \"$MODDIR/last_mode\"\n");
        cmd.append("    ;;\n");
        cmd.append("  net_on)\n");
        cmd.append("    if grep -qw bbr /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null; then sysctl -w net.ipv4.tcp_congestion_control=bbr >/dev/null 2>&1; fi\n");
        cmd.append("    [ -w /proc/sys/net/core/default_qdisc ] && sysctl -w net.core.default_qdisc=fq_codel >/dev/null 2>&1\n");
        cmd.append("    [ -w /proc/sys/net/ipv4/tcp_fastopen ] && sysctl -w net.ipv4.tcp_fastopen=3 >/dev/null 2>&1\n");
        cmd.append("    cc=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)\n");
        cmd.append("    if [ \"$cc\" = \"bbr\" ]; then echo \"BBR aktif\" > \"$MODDIR/last_net\"; else echo \"Standar (${cc:-unknown})\" > \"$MODDIR/last_net\"; fi\n");
        cmd.append("    ;;\n");
        cmd.append("  net_off)\n");
        cmd.append("    ").append(buildSafeReadBackupSnippet()).append("\n");
        cmd.append("    cc=\"${ORIG_TCP_CC:-cubic}\"\n");
        cmd.append("    sysctl -w net.ipv4.tcp_congestion_control=\"$cc\" >/dev/null 2>&1\n");
        cmd.append("    [ -n \"$ORIG_QDISC\" ] && sysctl -w net.core.default_qdisc=\"$ORIG_QDISC\" >/dev/null 2>&1\n");
        cmd.append("    [ -n \"$ORIG_TFO\" ] && sysctl -w net.ipv4.tcp_fastopen=\"$ORIG_TFO\" >/dev/null 2>&1\n");
        cmd.append("    echo \"Standar ($cc)\" > \"$MODDIR/last_net\"\n");
        cmd.append("    ;;\n");
        cmd.append("  hosts_on)\n");
        cmd.append("    if [ ! -d /data/adb/modules/hosts ] && [ -s \"$MODDIR/hosts_termon\" ] && grep -q \"127.0.0.1 localhost\" \"$MODDIR/hosts_termon\" 2>/dev/null; then chmod 644 \"$MODDIR/hosts_termon\" 2>/dev/null; chcon u:object_r:system_file:s0 \"$MODDIR/hosts_termon\" 2>/dev/null || true; (nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null || umount /system/etc/hosts 2>/dev/null); (nsenter -t 1 -m -- mount --bind \"$MODDIR/hosts_termon\" /system/etc/hosts 2>/dev/null || mount --bind \"$MODDIR/hosts_termon\" /system/etc/hosts 2>/dev/null); fi\n");
        cmd.append("    ;;\n");
        cmd.append("  hosts_off)\n");
        cmd.append("    nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null || umount /system/etc/hosts 2>/dev/null\n");
        cmd.append("    ;;\n");
        cmd.append("  quarantine_pkg)\n");
        cmd.append("    if [ -n \"$ARG\" ]; then am force-stop \"$ARG\" 2>/dev/null; pm disable-user --user 0 \"$ARG\" 2>&1; fi\n");
        cmd.append("    ;;\n");
        cmd.append("  uninstall_pkg)\n");
        cmd.append("    if [ -n \"$ARG\" ]; then am force-stop \"$ARG\" 2>/dev/null; pm uninstall --user 0 \"$ARG\" 2>&1; fi\n");
        cmd.append("    ;;\n");
        cmd.append("esac\n");
        cmd.append("EOF_CTL\n");
        cmd.append("chmod 755 ").append(MOD_DIR).append("/termon_ctl.sh\n");
        cmd.append("cat << 'EOF_SVC' > ").append(MOD_DIR + "/service.sh").append("\n");
        cmd.append("#!/system/bin/sh\n");
        cmd.append("MODDIR=\"${0%/*}\"\n");
        cmd.append("LOG=\"$MODDIR/last_boot.log\"\n");
        cmd.append("if [ -f \"$MODDIR/boot_pending\" ]; then\n");
        cmd.append("  rm -f \"$MODDIR/flags/perf_bridge\" \"$MODDIR/flags/net_bbr\" \"$MODDIR/flags/hosts_adblock\" \"$MODDIR/boot_pending\"\n");
        cmd.append("  echo \"Safe-Mode aktif: tweak ditunda setelah restart mendadak\" > \"$LOG\"\n");
        cmd.append("  exit 0\n");
        cmd.append("fi\n");
        cmd.append("touch \"$MODDIR/boot_pending\"\n");
        cmd.append("while [ \"$(getprop sys.boot_completed)\" != \"1\" ]; do sleep 2; done\n");
        cmd.append("sleep 20\n");
        cmd.append("if ! pm path com.ilmi.termon >/dev/null 2>&1; then\n");
        cmd.append("  sh \"$MODDIR/uninstall.sh\" 2>/dev/null\n");
        cmd.append("  wm size reset 2>/dev/null; wm density reset 2>/dev/null\n");
        cmd.append("  if [ -f /data/local/tmp/.termon_downscaled_pkgs ]; then while IFS= read -r p; do case \"$p\" in \"\"|*[!a-zA-Z0-9._]*) ;; *) cmd game reset \"$p\" 2>/dev/null; device_config delete game_overlay \"$p\" 2>/dev/null ;; esac; done < /data/local/tmp/.termon_downscaled_pkgs; rm -f /data/local/tmp/.termon_downscaled_pkgs; fi\n");
        cmd.append("  settings delete system min_refresh_rate 2>/dev/null; settings delete system peak_refresh_rate 2>/dev/null; settings delete system user_refresh_rate 2>/dev/null\n");
        cmd.append("  settings put global low_power 0 2>/dev/null; settings put global disable_window_blurs 0 2>/dev/null\n");
        cmd.append("  device_config set_sync_disabled_for_tests none 2>/dev/null\n");
        cmd.append("  rm -rf \"$MODDIR\" \"").append(BACKUP_CONF).append("\"\n");
        cmd.append("  exit 0\n");
        cmd.append("fi\n");
        cmd.append("if [ ! -f /data/data/com.ilmi.termon/shared_prefs/termon_module_prefs.xml ]; then\n");
        cmd.append("  sh \"$MODDIR/uninstall.sh\" 2>/dev/null\n");
        cmd.append("  rm -f \"$MODDIR/flags/perf_bridge\" \"$MODDIR/flags/net_bbr\" \"$MODDIR/flags/hosts_adblock\" \"$MODDIR/last_mode\"\n");
        cmd.append("  echo \"Boot OK | Data direset: kernel dikembalikan ke bawaan pabrik\" > \"$LOG\"\n");
        cmd.append("  rm -f \"$MODDIR/boot_pending\"\n");
        cmd.append("  exit 0\n");
        cmd.append("fi\n");
        cmd.append("KEEP_HOSTS=\"\"\n");
        cmd.append("if [ -f \"$MODDIR/flags/hosts_adblock\" ] || grep -q 'stealth_adblock_enabled.*value=\"true\"' /data/data/com.ilmi.termon/shared_prefs/adblock_prefs.xml 2>/dev/null; then KEEP_HOSTS=\"--keep-hosts\"; fi\n");
        cmd.append("sh \"$MODDIR/uninstall.sh\" $KEEP_HOSTS 2>/dev/null\n");
        cmd.append("rm -f \"$MODDIR/last_mode\"\n");
        cmd.append("STATUS=\"Boot OK | Mode Normal Pabrik (Ephemeral)\"\n");
        cmd.append("if [ -f \"$MODDIR/flags/perm_oom\" ]; then\n");
        cmd.append("  pm grant com.ilmi.termon android.permission.WRITE_SECURE_SETTINGS 2>/dev/null\n");
        cmd.append("  appops set com.ilmi.termon GET_USAGE_STATS allow 2>/dev/null\n");
        cmd.append("  TPID=$(pidof com.ilmi.termon 2>/dev/null); [ -n \"$TPID\" ] && echo -900 > \"/proc/$TPID/oom_score_adj\" 2>/dev/null\n");
        cmd.append("  STATUS=\"$STATUS | Izin & Anti-OOM OK\"\n");
        cmd.append("fi\n");
        cmd.append("if [ -f \"$MODDIR/flags/hosts_adblock\" ]; then sh \"$MODDIR/termon_ctl.sh\" hosts_on; STATUS=\"$STATUS | Hosts AdBlock OK\"; elif [ -n \"$KEEP_HOSTS\" ] && [ -s /data/adb/termon_hosts ] && [ ! -d /data/adb/modules/hosts ]; then chmod 644 /data/adb/termon_hosts 2>/dev/null; chcon u:object_r:system_file:s0 /data/adb/termon_hosts 2>/dev/null || true; (nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null || umount /system/etc/hosts 2>/dev/null); (nsenter -t 1 -m -- mount --bind /data/adb/termon_hosts /system/etc/hosts 2>/dev/null || mount --bind /data/adb/termon_hosts /system/etc/hosts 2>/dev/null) && STATUS=\"$STATUS | Stealth AdBlock OK\"; fi\n");
        cmd.append("echo \"$STATUS\" > \"$LOG\"\n");
        cmd.append("rm -f \"$MODDIR/boot_pending\"\n");
        cmd.append("EOF_SVC\n");
        cmd.append("chmod 755 ").append(MOD_DIR).append("/service.sh\n");
        cmd.append("cat << 'EOF_UN' > ").append(MOD_DIR + "/uninstall.sh").append("\n");
        cmd.append("#!/system/bin/sh\n");
        cmd.append("BACKUP=\"").append(BACKUP_CONF).append("\"\n");
        cmd.append(buildSafeReadBackupSnippet()).append("\n");
        cmd.append("if [ \"$1\" != \"--keep-hosts\" ]; then nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null || umount /system/etc/hosts 2>/dev/null; fi\n");
        cmd.append("settings put global low_power 0 2>/dev/null\n");
        cmd.append("wm size reset 2>/dev/null; wm density reset 2>/dev/null; cmd netpolicy set restrict-background false 2>/dev/null\n");
        cmd.append("settings put global heads_up_notifications_enabled 1 2>/dev/null; settings put global disable_window_blurs 0 2>/dev/null\n");
        cmd.append("settings put global window_animation_scale 1.0 2>/dev/null; settings put global transition_animation_scale 1.0 2>/dev/null; settings put global animator_duration_scale 1.0 2>/dev/null\n");
        cmd.append("if [ -n \"$ORIG_MIN_RR\" ] && [ \"$ORIG_MIN_RR\" != \"null\" ]; then settings put system min_refresh_rate \"$ORIG_MIN_RR\" 2>/dev/null; else settings delete system min_refresh_rate 2>/dev/null; fi\n");
        cmd.append("if [ -n \"$ORIG_PEAK_RR\" ] && [ \"$ORIG_PEAK_RR\" != \"null\" ]; then settings put system peak_refresh_rate \"$ORIG_PEAK_RR\" 2>/dev/null; else settings delete system peak_refresh_rate 2>/dev/null; fi\n");
        cmd.append("[ -n \"$ORIG_SWAPPINESS\" ] && sysctl -w vm.swappiness=\"$ORIG_SWAPPINESS\" >/dev/null 2>&1\n");
        cmd.append("[ -n \"$ORIG_TCP_CC\" ] && sysctl -w net.ipv4.tcp_congestion_control=\"$ORIG_TCP_CC\" >/dev/null 2>&1\n");
        cmd.append("[ -n \"$ORIG_QDISC\" ] && sysctl -w net.core.default_qdisc=\"$ORIG_QDISC\" >/dev/null 2>&1\n");
        cmd.append("[ -n \"$ORIG_TFO\" ] && sysctl -w net.ipv4.tcp_fastopen=\"$ORIG_TFO\" >/dev/null 2>&1\n");
        cmd.append("for p in /sys/devices/system/cpu/cpufreq/policy*; do mn=$(cat \"$p/cpuinfo_min_freq\" 2>/dev/null); mx=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$mn\" ] && echo \"$mn\" > \"$p/scaling_min_freq\" 2>/dev/null; [ -n \"$mx\" ] && echo \"$mx\" > \"$p/scaling_max_freq\" 2>/dev/null; done\n");
        cmd.append("EOF_UN\n");
        cmd.append("chmod 755 ").append(MOD_DIR).append("/uninstall.sh\n");

        if (perm) cmd.append("echo 1 > ").append(MOD_DIR).append("/flags/perm_oom\n");
        else cmd.append("rm -f ").append(MOD_DIR).append("/flags/perm_oom\n");
        if (perf) cmd.append("echo 1 > ").append(MOD_DIR).append("/flags/perf_bridge\n");
        else cmd.append("rm -f ").append(MOD_DIR).append("/flags/perf_bridge\n");
        if (hosts) cmd.append("echo 1 > ").append(MOD_DIR).append("/flags/hosts_adblock && sh ").append(MOD_DIR).append("/termon_ctl.sh hosts_on\n");
        else cmd.append("rm -f ").append(MOD_DIR).append("/flags/hosts_adblock\n");
        if (net) cmd.append("echo 1 > ").append(MOD_DIR).append("/flags/net_bbr && sh ").append(MOD_DIR).append("/termon_ctl.sh net_on\n");
        else cmd.append("rm -f ").append(MOD_DIR).append("/flags/net_bbr\n");

        if (perm) {
            cmd.append("pm grant com.ilmi.termon android.permission.WRITE_SECURE_SETTINGS 2>/dev/null\n");
            cmd.append("appops set com.ilmi.termon GET_USAGE_STATS allow 2>/dev/null\n");
            cmd.append("TPID=$(pidof com.ilmi.termon 2>/dev/null); [ -n \"$TPID\" ] && echo -900 > \"/proc/$TPID/oom_score_adj\" 2>/dev/null\n");
        }
        cmd.append("echo 'Modul aktif · Siap digunakan' > ").append(MOD_DIR).append("/last_boot.log\n");

        synchronized (BACKUP_LOCK) {
            RootHandler.executeCommand(cmd.toString());
        }
        return isModuleInstalled();
    }

    public static boolean uninstallModule() {
        if (!RootHandler.isRooted()) return false;
        synchronized (BACKUP_LOCK) {
            RootHandler.executeCommand("sh " + MOD_DIR + "/uninstall.sh 2>/dev/null; rm -rf " + MOD_DIR);
        }
        return !isModuleInstalled();
    }

    public static String readLastBootLog() {
        if (!isModuleInstalled()) return Lang.t("Module is not installed.", "Modul belum terpasang.");
        String out = RootHandler.executeCommand("cat " + MOD_DIR + "/last_boot.log 2>/dev/null");
        if (out == null || out.trim().isEmpty()) return Lang.t("Installed · Waiting for next boot sync.", "Terpasang · Menunggu sinkronisasi boot berikutnya.");
        return out.trim();
    }

    public static void applyPerformanceMode(Context ctx, int slot) {
        if (!isFlagEnabled(ctx, KEY_PERF, true)) return;
        String arg = slot == 0 ? "mode_smart" : (slot == 1 ? "mode_eco" : (slot == 3 ? "mode_turbo" : "mode_bal"));
        FLAG_EXEC.execute(() -> {
            if (!RootHandler.isRooted() || !isModuleInstalled()) return;
            synchronized (BACKUP_LOCK) {
                RootHandler.executeCommand("sh " + MOD_DIR + "/termon_ctl.sh " + arg);
            }
        });
    }

    public static void applyNetworkBoost(Context ctx, boolean enable) {
        if (!isFlagEnabled(ctx, KEY_NET, true)) return;
        FLAG_EXEC.execute(() -> {
            if (!RootHandler.isRooted() || !isModuleInstalled()) return;
            synchronized (BACKUP_LOCK) {
                RootHandler.executeCommand("sh " + MOD_DIR + "/termon_ctl.sh " + (enable ? "net_on" : "net_off"));
            }
        });
    }

    public static boolean quarantineOrRemoveApp(String pkg, boolean fullUninstall) {
        if (!RootHandler.isRooted() || pkg == null) return false;
        String clean = pkg.trim();
        if (!clean.matches("^[a-zA-Z0-9_.]+$")) return false;
        if (clean.equals("com.ilmi.termon") || clean.equals("android") || clean.startsWith("com.android.systemui")) {
            return false;
        }
        String cmd;
        if (isModuleInstalled()) {
            cmd = "sh " + MOD_DIR + "/termon_ctl.sh " + (fullUninstall ? "uninstall_pkg " : "quarantine_pkg ") + clean + "; echo __EXIT:$?";
        } else {
            String act = fullUninstall ? "pm uninstall --user 0 " : "pm disable-user --user 0 ";
            cmd = "am force-stop " + clean + " 2>/dev/null; " + act + clean + " 2>&1; echo __EXIT:$?";
        }
        String out = RootHandler.executeCommand(cmd);
        if (out == null) return false;
        String low = out.toLowerCase(Locale.US);
        if (low.contains("failure") || low.contains("exception") || low.contains("unknown") || low.contains("error")) {
            return false;
        }
        return low.contains("success") || low.contains("disabled") || low.contains("new state:") || out.contains("__EXIT:0");
    }

    public static boolean resetKernelToFactory(Context ctx) {
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("bridge_initialized", true)
                .apply();
        }
        if (RootHandler.isRooted()) {
            String cmd = "BACKUP=\"" + BACKUP_CONF + "\"; " + buildSafeReadBackupSnippet()
                + "(nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null || umount /system/etc/hosts 2>/dev/null); "
                + "settings put global low_power 0 2>/dev/null; "
                + "if [ -n \"$ORIG_MIN_RR\" ] && [ \"$ORIG_MIN_RR\" != \"null\" ]; then settings put system min_refresh_rate \"$ORIG_MIN_RR\" 2>/dev/null; else settings delete system min_refresh_rate 2>/dev/null; fi; "
                + "if [ -n \"$ORIG_PEAK_RR\" ] && [ \"$ORIG_PEAK_RR\" != \"null\" ]; then settings put system peak_refresh_rate \"$ORIG_PEAK_RR\" 2>/dev/null; else settings delete system peak_refresh_rate 2>/dev/null; fi; "
                + "[ -n \"$ORIG_SWAPPINESS\" ] && sysctl -w vm.swappiness=\"$ORIG_SWAPPINESS\" >/dev/null 2>&1; "
                + "[ -n \"$ORIG_TCP_CC\" ] && sysctl -w net.ipv4.tcp_congestion_control=\"$ORIG_TCP_CC\" >/dev/null 2>&1; "
                + "[ -n \"$ORIG_QDISC\" ] && sysctl -w net.core.default_qdisc=\"$ORIG_QDISC\" >/dev/null 2>&1; "
                + "[ -n \"$ORIG_TFO\" ] && sysctl -w net.ipv4.tcp_fastopen=\"$ORIG_TFO\" >/dev/null 2>&1; "
                + "wm size reset 2>/dev/null; wm density reset 2>/dev/null; cmd netpolicy set restrict-background false 2>/dev/null; "
                + "settings put global heads_up_notifications_enabled 1 2>/dev/null; settings put global disable_window_blurs 0 2>/dev/null; "
                + "settings put global window_animation_scale 1.0 2>/dev/null; settings put global transition_animation_scale 1.0 2>/dev/null; settings put global animator_duration_scale 1.0 2>/dev/null; "
                + "cmd power set-fixed-performance-mode-enabled false 2>/dev/null; "
                + "for p in /sys/devices/system/cpu/cpufreq/policy*; do mn=$(cat \"$p/cpuinfo_min_freq\" 2>/dev/null); mx=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$mn\" ] && echo \"$mn\" > \"$p/scaling_min_freq\" 2>/dev/null; [ -n \"$mx\" ] && echo \"$mx\" > \"$p/scaling_max_freq\" 2>/dev/null; grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null && echo schedutil > \"$p/scaling_governor\" 2>/dev/null; done; "
                + "rm -f " + MOD_DIR + "/last_mode " + MOD_DIR + "/flags/net_bbr " + MOD_DIR + "/flags/hosts_adblock 2>/dev/null; "
                + "([ ! -d " + MOD_DIR + " ] || echo 'Reset ke bawaan pabrik selesai' > " + MOD_DIR + "/last_boot.log 2>/dev/null) && echo __TERMON_RESET_OK__";
            String out;
            synchronized (BACKUP_LOCK) {
                out = RootHandler.executeCommand(cmd);
            }
            return out != null && !out.startsWith("Error:") && !out.startsWith("Root not available") && out.contains("__TERMON_RESET_OK__");
        }
        if (ShizukuBridge.isReady()) {
            String out = ShizukuBridge.exec(
                "settings put global low_power 0 2>/dev/null; "
                + "settings delete system min_refresh_rate 2>/dev/null; "
                + "settings delete system peak_refresh_rate 2>/dev/null; "
                + "wm size reset 2>/dev/null; wm density reset 2>/dev/null; cmd netpolicy set restrict-background false 2>/dev/null; "
                + "settings put global heads_up_notifications_enabled 1 2>/dev/null; settings put global disable_window_blurs 0 2>/dev/null; "
                + "settings put global window_animation_scale 1.0 2>/dev/null; settings put global transition_animation_scale 1.0 2>/dev/null; settings put global animator_duration_scale 1.0 2>/dev/null; "
                + "(cmd power set-fixed-performance-mode-enabled false 2>/dev/null || true) && echo __TERMON_RESET_OK__"
            );
            return out != null && !out.startsWith("Error:") && out.contains("__TERMON_RESET_OK__");
        }
        return false;
    }

    public static void reconcileOnAppLaunch(Context ctx) {
        if (ctx == null) return;
        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean("bridge_initialized", false)) return;
        sp.edit().putBoolean("bridge_initialized", true).apply();
        new Thread(() -> {
            try {
                if (RootHandler.isRooted() && (new File(BACKUP_CONF).exists() || isModuleInstalled())) {
                    resetKernelToFactory(ctx);
                }
            } catch (Throwable ignored) {}
        }).start();
    }
}
