package com.ilmi.termon.core;

import android.content.Context;
import android.content.SharedPreferences;
import com.ilmi.termon.Logger;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class StealthAdBlocker {
    private static final String PREFS = "adblock_prefs";
    private static final String KEY_ENABLED = "stealth_adblock_enabled";
    private static final String KEY_WHITELIST = "stealth_adblock_whitelist";
    private static final String MAGISK_HOSTS = "/data/adb/modules/hosts/system/etc/hosts";
    private static final String MANAGED_HOSTS = "/data/adb/termon_hosts";
    private static final String BACKUP_HOSTS = "/data/adb/termon_hosts.orig";

    private static final String[] AD_DOMAINS = {
        "googleads.g.doubleclick.net",
        "pagead2.googlesyndication.com",
        "adservice.google.com",
        "adservice.google.co.id",
        "tpc.googlesyndication.com",
        "ads.google.com",
        "adclick.g.doubleclick.net",
        "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "cm.g.doubleclick.net",
        "stats.g.doubleclick.net",
        "partnerad.l.doubleclick.net",
        "app-measurement.com",
        "firebase-settings.crashlytics.com",
        "ads.youtube.com",
        "unityads.unity3d.com",
        "adserver.unityads.unity3d.com",
        "auction.unityads.unity3d.com",
        "config.unityads.unity3d.com",
        "webview.unityads.unity3d.com",
        "d.applovin.com",
        "a.applovin.com",
        "ms.applovin.com",
        "rt.applovin.com",
        "prod-a.applovin.com",
        "assets.applovin.com",
        "init.supersonicads.com",
        "outcome-ssp.supersonicads.com",
        "logs.ironsrc.mobi",
        "s.ironsrc.mobi",
        "ads.vungle.com",
        "api.vungle.com",
        "ingest.vungle.com",
        "events.vungle.com",
        "ad.bytedance.com",
        "api-access.pangolin-sdk-toutiao.com",
        "pangolin-sdk-toutiao.com",
        "is.snssdk.com",
        "log-va.tiktokv.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        "an.facebook.com",
        "ads.facebook.com",
        "pixel.facebook.com",
        "net.rayjump.com",
        "setting.rayjump.com",
        "analytics.rayjump.com",
        "hybrid.rayjump.com",
        "req.startappservice.com",
        "infoevent.startappservice.com",
        "init.startappservice.com",
        "ads.inmobi.com",
        "config.inmobi.com",
        "telemetry.sdk.inmobi.com",
        "live.chartboost.com",
        "da.chartboost.com",
        "adc3-launch.adcolony.com",
        "events3alt.adcolony.com",
        "ws.tapjoyads.com",
        "rpc.tapjoy.com",
        "connect.tapjoy.com",
        "app.adjust.com",
        "s2s.adjust.com",
        "t.appsflyer.com",
        "launches.appsflyer.com",
        "inapps.appsflyer.com",
        "events.appsflyer.com",
        "api.branch.io",
        "api2.branch.io",
        "cdn.taboola.com",
        "trc.taboola.com",
        "widgets.outbrain.com",
        "log.outbrain.com",
        "ads.mopub.com",
        "ads.pubmatic.com",
        "hbopenbid.pubmatic.com",
        "rtb.openx.net",
        "bidder.criteo.com",
        "static.criteo.net",
        "aax-us-east.amazon-adsystem.com",
        "mads.amazon-adsystem.com",
        "s.amazon-adsystem.com",
        "ad.xiaomi.com",
        "api.ad.xiaomi.com",
        "sdkconfig.ad.xiaomi.com",
        "globalapi.ad.xiaomi.com",
        "tracking.miui.com",
        "ad.intl.xiaomi.com",
        "samsungads.com",
        "config.samsungads.com",
        "metrics.data.hicloud.com",
        "adx.ads.oppomobile.com",
        "adsfs.oppomobile.com",
        "stsdk.vivo.com.cn",
        "ads.flurry.com",
        "data.flurry.com",
        "api.mixpanel.com",
        "api.amplitude.com",
        "appmetrica.yandex.ru"
    };

    public static boolean isEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_ENABLED, false)) return false;
        if (isHostsMountOrRuleActive()) return true;
        sp.edit().putBoolean(KEY_ENABLED, false).apply();
        return false;
    }

    private static boolean isHostsMountOrRuleActive() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/mounts"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("/system/etc/hosts") || line.contains("termon_hosts")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        try (BufferedReader br = new BufferedReader(new FileReader("/system/etc/hosts"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("0.0.0.0 googleads.g.doubleclick.net")
                    || line.contains("0.0.0.0 pagead2.googlesyndication.com")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        if (RootHandler.isRooted()) {
            String out = RootHandler.executeCommand(
                "(grep -q '/system/etc/hosts' /proc/1/mounts 2>/dev/null "
                + "|| grep -q 'termon_hosts' /proc/1/mounts 2>/dev/null "
                + "|| grep -q '/system/etc/hosts' /proc/mounts 2>/dev/null "
                + "|| (command -v nsenter >/dev/null 2>&1 && nsenter -t 1 -m -- grep -q '0.0.0.0 googleads.g.doubleclick.net' /system/etc/hosts 2>/dev/null) "
                + "|| grep -q '0.0.0.0 googleads.g.doubleclick.net' /system/etc/hosts 2>/dev/null) "
                + "&& echo __ACTIVE__"
            );
            return out != null && out.contains("__ACTIVE__");
        }
        return false;
    }

    public static int getBlockedDomainCount() {
        return AD_DOMAINS.length;
    }

    public static void addWhitelist(Context context, String domain) {
        if (context == null || domain == null || domain.trim().isEmpty()) return;
        String clean = domain.trim().toLowerCase(Locale.US);
        if (!clean.matches("^[a-z0-9.-]+$")) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> current = new HashSet<>(sp.getStringSet(KEY_WHITELIST, new HashSet<>()));
        current.add(clean);
        sp.edit().putStringSet(KEY_WHITELIST, current).apply();
        if (isEnabled(context) && RootHandler.isRooted()) {
            setEnabled(context, true);
        }
    }

    public static boolean setEnabled(Context context, boolean enable) {
        if (context == null) return false;
        if (!RootHandler.isRooted()) {
            Logger.add("[AdBlock] Root required");
            return false;
        }
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean ok = enable
            ? applyHostsBlock(context, sp.getStringSet(KEY_WHITELIST, new HashSet<>()))
            : disableHostsBlock();
        if (ok) {
            sp.edit().putBoolean(KEY_ENABLED, enable).apply();
        }
        return ok;
    }

    private static boolean applyHostsBlock(Context context, Set<String> whitelist) {
        if (!RootHandler.isRooted()) return false;
        File tmp = new File(context.getCacheDir(), "termon_hosts.tmp");
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("127.0.0.1 localhost\n");
            sb.append("::1 ip6-localhost\n");
            for (String domain : AD_DOMAINS) {
                if (whitelist != null && whitelist.contains(domain)) continue;
                sb.append("0.0.0.0 ").append(domain).append("\n");
            }

            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }

            String tmpPath = tmp.getAbsolutePath().replace("'", "'\\''");
            String cmd = "if [ ! -f '" + BACKUP_HOSTS + "' ]; then cp /system/etc/hosts '" + BACKUP_HOSTS + "' 2>/dev/null; fi; "
                + "if [ -d /data/adb/modules/hosts/system/etc ]; then "
                + "cp '" + tmpPath + "' '" + MAGISK_HOSTS + "' && chmod 644 '" + MAGISK_HOSTS + "' && echo __OK__; "
                + "else "
                + "cp '" + tmpPath + "' '" + MANAGED_HOSTS + "' && chmod 644 '" + MANAGED_HOSTS + "' && "
                + "(chcon u:object_r:system_file:s0 '" + MANAGED_HOSTS + "' 2>/dev/null; true) && "
                + "if command -v nsenter >/dev/null 2>&1; then "
                + "nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null; "
                + "nsenter -t 1 -m -- mount -o bind '" + MANAGED_HOSTS + "' /system/etc/hosts && echo __OK__; "
                + "else "
                + "umount /system/etc/hosts 2>/dev/null; "
                + "mount -o bind '" + MANAGED_HOSTS + "' /system/etc/hosts && echo __OK__; "
                + "fi; fi";
            String out = RootHandler.executeCommand(cmd);
            boolean ok = out != null && out.contains("__OK__");
            if (ok) {
                Logger.add("[AdBlock] Stealth hosts active (" + AD_DOMAINS.length + " domains, no VPN)");
            } else {
                Logger.add("[AdBlock] Mount/apply failed");
            }
            return ok;
        } catch (Exception e) {
            Logger.add("[AdBlock] Enable failed: " + e.getMessage());
            return false;
        } finally {
            try { tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    private static boolean disableHostsBlock() {
        if (!RootHandler.isRooted()) return false;
        try {
            String cmd = "ok=0; "
                + "if [ -d /data/adb/modules/hosts/system/etc ]; then "
                + "if [ -f '" + BACKUP_HOSTS + "' ]; then "
                + "cp '" + BACKUP_HOSTS + "' '" + MAGISK_HOSTS + "' && chmod 644 '" + MAGISK_HOSTS + "' && ok=1; "
                + "fi; "
                + "else "
                + "if command -v nsenter >/dev/null 2>&1; then "
                + "nsenter -t 1 -m -- umount /system/etc/hosts 2>/dev/null && ok=1; "
                + "else "
                + "umount /system/etc/hosts 2>/dev/null && ok=1; "
                + "fi; "
                + "fi; "
                + "[ \"$ok\" = \"1\" ] && echo __OK__";
            String out = RootHandler.executeCommand(cmd);
            boolean ok = out != null && out.contains("__OK__");
            if (ok) {
                Logger.add("[AdBlock] Stealth hosts disabled");
            }
            return ok;
        } catch (Exception e) {
            Logger.add("[AdBlock] Disable failed: " + e.getMessage());
            return false;
        }
    }
}
