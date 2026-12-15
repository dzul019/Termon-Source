#include "sysopt.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <sstream>
#include <string>
#include <unistd.h>
#include <fcntl.h>
#include <sys/wait.h>

static void safeExec(const char* cmd) {
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/sh", "sh", "-c", cmd, nullptr);
        _exit(127);
    } else if(pid > 0) {
        int status;
        waitpid(pid, &status, 0);
    }
}

#define SYS(cmd) safeExec(cmd)
#define WRITE(path, val) { \
    int fd = open(path, O_WRONLY); \
    if(fd >= 0) { write(fd, val, strlen(val)); close(fd); } \
}

using namespace sysopt;

void writeSys(const char* path, const char* val) {
    int fd = open(path, O_WRONLY);
    if(fd >= 0) {
        write(fd, val, strlen(val));
        close(fd);
    }
}

void sysopt::applyAll() {
    applyThermal();
    applyPerformance();
    applyBattery();
    applyNetwork();
    applyMemory();
    applyIO();
    applyEntropy();
    applyGPU();
    applyDisplay();
    applyAudio();
    applyTouch();
    applySched();
    applyProcess();
    applyFS();
    applyWatchdog();
    applyVM();
}

void sysopt::applyThermal() {
    writeSys("/sys/module/msm_thermal/core_control/enabled", "0");
    writeSys("/sys/module/msm_thermal/parameters/enabled", "N");
    writeSys("/sys/class/thermal/thermal_message/sconfig", "0");
    writeSys("/sys/class/qcom-bms/temp_adjust", "0");
    writeSys("/sys/class/thermal/thermal_zone0/trip_point_0_temp", "55000");
    writeSys("/sys/class/thermal/thermal_zone1/trip_point_0_temp", "55000");
    writeSys("/sys/class/kgsl/kgsl-3d0/thermal_pwrlevel", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/max_gpuclk", "0");
    writeSys("/sys/module/adreno_idler/parameters/adreno_idler_active", "N");
    writeSys("/sys/devices/platform/msm_ssoc.0/wakeup", "0");
}

void sysopt::applyPerformance() {
    writeSys("/sys/module/workqueue/parameters/power_efficient", "N");
    writeSys("/sys/kernel/hmp/boost", "1");
    writeSys("/sys/kernel/hmp/down_migration_threshold", "400");
    writeSys("/sys/kernel/hmp/up_migration_threshold", "800");
    writeSys("/sys/module/cpu_boost/parameters/input_boost_freq", "0:1324800");
    writeSys("/sys/module/cpu_boost/parameters/input_boost_ms", "100");
    writeSys("/sys/module/cpu_boost/parameters/dynamic_stune_boost", "20");
    writeSys("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "schedutil");
    writeSys("/sys/devices/system/cpu/cpu4/cpufreq/scaling_governor", "schedutil");
    writeSys("/sys/devices/system/cpu/cpu0/cpufreq/schedutil/up_rate_limit_us", "500");
    writeSys("/sys/devices/system/cpu/cpu4/cpufreq/schedutil/up_rate_limit_us", "500");
    writeSys("/sys/devices/system/cpu/cpu0/cpufreq/schedutil/down_rate_limit_us", "20000");
    writeSys("/sys/devices/system/cpu/cpu4/cpufreq/schedutil/down_rate_limit_us", "20000");
    writeSys("/sys/devices/system/cpu/cpu0/cpufreq/scaling_min_freq", "300000");
    writeSys("/sys/devices/system/cpu/cpu4/cpufreq/scaling_min_freq", "300000");
    writeSys("/sys/kernel/sched/boost", "1");
    writeSys("/proc/sys/kernel/sched_child_runs_first", "1");
    writeSys("/proc/sys/kernel/sched_autogroup_enabled", "1");
    writeSys("/sys/kernel/dbg/dynamic_debug/control", "module msm_performance +p");
}

void sysopt::applyBattery() {
    writeSys("/sys/module/lpm_levels/parameters/sleep_disabled", "N");
    writeSys("/sys/module/msm_pm/modes/cpu0/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu1/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu2/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu3/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu4/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu5/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu6/pc/disabled_by_sysfs", "N");
    writeSys("/sys/module/msm_pm/modes/cpu7/pc/disabled_by_sysfs", "N");
    writeSys("/sys/kernel/fast_charge/force_fast_charge", "1");
    writeSys("/sys/class/power_supply/battery/input_suspend", "0");
    writeSys("/sys/class/power_supply/battery/charge_control_limit_max", "0");
    writeSys("/sys/module/battery/parameters/battery_sleep_optimization", "Y");
}

void sysopt::applyNetwork() {
    writeSys("/proc/sys/net/ipv4/tcp_congestion_control", "bbr");
    writeSys("/proc/sys/net/ipv4/tcp_adv_win_scale", "2");
    writeSys("/proc/sys/net/ipv4/tcp_low_latency", "1");
    writeSys("/proc/sys/net/ipv4/tcp_fastopen", "3");
    writeSys("/proc/sys/net/ipv4/tcp_slow_start_after_idle", "0");
    writeSys("/proc/sys/net/ipv4/tcp_mtu_probing", "1");
    writeSys("/proc/sys/net/core/rmem_max", "26214400");
    writeSys("/proc/sys/net/core/wmem_max", "26214400");
    writeSys("/proc/sys/net/core/rmem_default", "262144");
    writeSys("/proc/sys/net/core/wmem_default", "262144");
    writeSys("/proc/sys/net/ipv4/tcp_rmem", "4096 87380 6291456");
    writeSys("/proc/sys/net/ipv4/tcp_wmem", "4096 65536 6291456");
    writeSys("/proc/sys/net/ipv4/udp_mem", "24576 32768 49152");
    writeSys("/proc/sys/net/ipv4/tcp_fin_timeout", "15");
    writeSys("/proc/sys/net/ipv4/tcp_tw_reuse", "1");
    writeSys("/proc/sys/net/ipv4/tcp_no_metrics_save", "1");
    writeSys("/proc/sys/net/core/netdev_budget", "600");
    writeSys("/proc/sys/net/core/dev_weight", "64");
}

void sysopt::applyMemory() {
    writeSys("/proc/sys/vm/vfs_cache_pressure", "50");
    writeSys("/proc/sys/vm/swappiness", "40");
    writeSys("/proc/sys/vm/dirty_ratio", "30");
    writeSys("/proc/sys/vm/dirty_background_ratio", "5");
    writeSys("/proc/sys/vm/dirty_expire_centisecs", "3000");
    writeSys("/proc/sys/vm/dirty_writeback_centisecs", "3000");
    writeSys("/proc/sys/vm/min_free_kbytes", "8192");
    writeSys("/proc/sys/vm/overcommit_memory", "1");
    writeSys("/proc/sys/vm/min_free_order_shift", "1");
    writeSys("/proc/sys/vm/laptop_mode", "0");
    writeSys("/proc/sys/vm/block_dump", "0");
    writeSys("/proc/sys/vm/oom_kill_allocating_task", "0");
    writeSys("/proc/sys/vm/panic_on_oom", "0");
    writeSys("/sys/module/lowmemorykiller/parameters/enable_adaptive_lmk", "1");
    writeSys("/sys/module/lowmemorykiller/parameters/minfree", "8192,10240,12288,14336,16384,20480");
}

void sysopt::applyIO() {
    const char* ioscheds[] = {
        "/sys/block/mmcblk0/queue/scheduler",
        "/sys/block/sda/queue/scheduler",
        "/sys/block/sdf/queue/scheduler"
    };
    for(const char* path : ioscheds) {
        writeSys(path, "maple");
    }

    const char* ioparms[] = {
        "/sys/block/mmcblk0/queue/read_ahead_kb",
        "/sys/block/sda/queue/read_ahead_kb",
        "/sys/block/sdf/queue/read_ahead_kb"
    };
    for(const char* path : ioparms) {
        writeSys(path, "512");
    }

    writeSys("/sys/block/mmcblk0/queue/nr_requests", "256");
    writeSys("/sys/block/mmcblk0/queue/iosched/slice_idle", "0");
    writeSys("/sys/block/mmcblk0/queue/iosched/low_latency", "1");
    writeSys("/sys/block/mmcblk0/queue/iosched/group_idle", "0");
    writeSys("/sys/block/mmcblk0/queue/rq_affinity", "2");
    writeSys("/sys/block/mmcblk0/queue/nomerges", "0");
    writeSys("/sys/block/mmcblk0/queue/rotational", "0");
    writeSys("/sys/block/mmcblk0/queue/iostats", "0");
    writeSys("/sys/block/mmcblk0/queue/add_random", "0");
}

void sysopt::applyEntropy() {
    writeSys("/proc/sys/kernel/random/read_wakeup_threshold", "64");
    writeSys("/proc/sys/kernel/random/write_wakeup_threshold", "128");
    writeSys("/proc/sys/kernel/random/urandom_min_reseed_secs", "60");
    int fd = open("/dev/urandom", O_RDONLY);
    if(fd >= 0) {
        char buf[64];
        read(fd, buf, 64);
        close(fd);
    }
}

void sysopt::applyGPU() {
    writeSys("/sys/class/kgsl/kgsl-3d0/min_pwrlevel", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/max_pwrlevel", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/force_clk_on", "1");
    writeSys("/sys/class/kgsl/kgsl-3d0/force_bus_on", "1");
    writeSys("/sys/class/kgsl/kgsl-3d0/force_rail_on", "1");
    writeSys("/sys/class/kgsl/kgsl-3d0/throttling", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/popp", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/bus_split", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/keep_alive", "1");
    writeSys("/sys/class/kgsl/kgsl-3d0/default_pwrlevel", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/max_clock_mhz", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/min_clock_mhz", "0");
    writeSys("/sys/class/kgsl/kgsl-3d0/devfreq/adrenoboost", "1");
    writeSys("/sys/class/kgsl/kgsl-3d0/devfreq/governor", "performance");
    writeSys("/sys/kernel/gpu/gpu_force_bandwidth", "1");
    writeSys("/sys/kernel/gpu/gpu_boost", "1");
    writeSys("/sys/module/simple_gpu_algorithm/parameters/simple_gpu_activate", "1");
    writeSys("/sys/module/simple_gpu_algorithm/parameters/simple_gpu_max_lag", "15");
    writeSys("/sys/module/simple_gpu_algorithm/parameters/simple_gpu_boost", "1");
}

void sysopt::applyDisplay() {
    writeSys("/sys/module/sync/parameters/fsync_enabled", "N");
    writeSys("/sys/module/msm_drm/parameters/drm_async", "1");
    writeSys("/sys/class/graphics/fb0/modes", "1");
    writeSys("/sys/class/graphics/fb0/msm_cmd_autorefresh_enable", "1");
    writeSys("/sys/class/graphics/fb0/msm_fb_persistent_mode", "1");
    writeSys("/sys/class/graphics/fb0/msm_fb_asym", "1");
    writeSys("/sys/class/graphics/fb0/dynamic_fps", "0");
    writeSys("/sys/class/graphics/fb0/idle_time", "0");
    writeSys("/sys/class/graphics/fb0/mdp/comp_ratio_1", "100");
    writeSys("/sys/class/graphics/fb0/mdp/comp_ratio_2", "100");
    writeSys("/debug/msm_fb/0/bpp", "32");
    writeSys("/sys/module/subsystem_restart/parameters/enable_ramdumps", "0");
}

void sysopt::applyAudio() {
    writeSys("/sys/module/snd_soc_wcd9340/parameters/enable_dc_block", "1");
    writeSys("/sys/module/snd_soc_wcd9340/parameters/enable_swr_hp", "1");
    writeSys("/sys/module/audio_parameters/parameters/high_perf_mode", "1");
    writeSys("/sys/module/audio_parameters/parameters/enable_fast_audio", "1");
    writeSys("/sys/module/snd_soc_skylake/parameters/high_perf", "1");
    writeSys("/sys/kernel/debug/msm_subsys/audio", "1");
    writeSys("/sys/module/snd_soc_wcd_mbhc/parameters/enable_hp_det", "1");
    writeSys("/proc/sys/kernel/sched_latency_ns", "1000000");
    writeSys("/proc/sys/kernel/sched_min_granularity_ns", "750000");
    writeSys("/proc/sys/kernel/sched_wakeup_granularity_ns", "1000000");
    writeSys("/sys/module/snd_soc_wsa881x/parameters/boost_enable", "1");
    writeSys("/sys/module/snd_soc_wsa881x/parameters/boost_voltage", "6000000");
    writeSys("/sys/kernel/debug/msm_subsys/audio", "1");
    writeSys("/sys/module/snd_soc_wcd_spi/parameters/always_on", "1");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/high_perf_mode", "1");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/disable_airmode", "1");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/dig_gain_limit", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/lineout_vol", "20");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/hph_vol", "20");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/earpa_vol", "20");
    writeSys("/sys/module/audio_parameters/parameters/headphone_gain", "20");
    writeSys("/sys/module/audio_parameters/parameters/speaker_gain", "20");
    writeSys("/sys/module/audio_parameters/parameters/mic_gain", "20");
    writeSys("/sys/module/audio_parameters/parameters/earpiece_gain", "20");
    writeSys("/sys/module/wcd9xxx/parameters/hph_type", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/hifi_mode", "1");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/master_gain", "20");
    writeSys("/sys/module/audio_parameters/parameters/digital_gain", "20");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/compander_enable", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/gil_low_pwr", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/swap_ground_mic", "0");
    writeSys("/sys/module/wcd9xxx/parameters/high_perf", "1");
    writeSys("/sys/module/wcd9xxx/parameters/impd", "1");
    writeSys("/sys/module/wcd9xxx/parameters/earpa_on", "1");
    writeSys("/sys/module/wcd9xxx/parameters/spkpa_on", "1");
    writeSys("/sys/module/wcd9xxx/parameters/anc_func", "0");
    writeSys("/sys/module/wcd9xxx/parameters/hph_comp", "0");
    writeSys("/sys/module/wcd9xxx/parameters/speaker_protection", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/speaker_high_thres", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/speaker_low_thres", "0");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/speaker_max_gain", "24");
    writeSys("/sys/module/snd_soc_wcd9xxx/parameters/speaker_min_gain", "0");

    int fd = open("/proc/asound/card0/pcm0p/sub0/sw_params", O_WRONLY);
    if(fd >= 0) {
        write(fd, "buffer_size 65536", 17);
        write(fd, "period_size 16384", 17);
        close(fd);
    }
    fd = open("/proc/asound/card0/pcm0p/sub0/hw_params", O_WRONLY);
    if(fd >= 0) {
        write(fd, "format S32_LE", 13);
        write(fd, "rate 48000", 10);
        write(fd, "channels 2", 10);
        close(fd);
    }
}

void sysopt::applyTouch() {
    writeSys("/sys/module/msm_drm/parameters/refresh_rate", "1");
    writeSys("/sys/devices/virtual/touch/touch_dev/bump_sample_rate", "1");
    writeSys("/sys/devices/virtual/touch/touch_dev/sample_rate", "1");
    writeSys("/sys/module/hid_magicmouse/parameters/scroll_speed", "1");
    writeSys("/sys/module/mtk_hif_sdio/parameters/boost_interval", "1");
    writeSys("/sys/module/mtk_hif_sdio/parameters/boost_level", "1");
    writeSys("/sys/kernel/touchscreen/panel/switch", "1");
    writeSys("/sys/kernel/touchscreen/panel/switch_time", "0");
    writeSys("/sys/module/atmel_mxt_ts/parameters/disable_gesture", "1");
}

void sysopt::applySched() {
    writeSys("/proc/sys/kernel/sched_migration_cost_ns", "5000000");
    writeSys("/proc/sys/kernel/sched_nr_migrate", "8");
    writeSys("/proc/sys/kernel/sched_time_avg_ms", "1000");
    writeSys("/proc/sys/kernel/sched_shares_window_ns", "10000000");
    writeSys("/proc/sys/kernel/sched_cstate_aware", "1");
    writeSys("/proc/sys/kernel/sched_idle_wakeup", "1");
    writeSys("/proc/sys/kernel/sched_use_hrtick", "1");
    writeSys("/proc/sys/kernel/sched_use_waiting", "1");
    writeSys("/proc/sys/kernel/sched_prefer_sync_wakee", "1");
    writeSys("/proc/sys/kernel/sched_tunable_scaling", "1");
    writeSys("/proc/sys/kernel/perf_cpu_time_max_percent", "25");
    writeSys("/proc/sys/kernel/perf_event_max_sample_rate", "100000");
    writeSys("/proc/sys/kernel/perf_event_mlock_kb", "512");
    writeSys("/sys/kernel/debug/sched_features", "NO_NEW_FAIR_SLEEPERS");
    writeSys("/sys/kernel/debug/sched_features", "NO_NORMALIZED_SLEEPER");
    writeSys("/sys/kernel/debug/sched_features", "NO_GENTLE_FAIR_SLEEPERS");
    writeSys("/sys/kernel/debug/sched_features", "NO_ARCH_POWER");
    writeSys("/sys/kernel/debug/sched_features", "AFFINE_WAKEUPS");
    writeSys("/sys/kernel/debug/sched_features", "CACHE_HOT_BUDDY");
}

void sysopt::applyProcess() {
    writeSys("/proc/sys/kernel/panic", "0");
    writeSys("/proc/sys/kernel/panic_on_oops", "0");
    writeSys("/proc/sys/kernel/panic_on_unrecovered_nmi", "0");
    writeSys("/proc/sys/kernel/panic_on_rcu_stall", "0");
    writeSys("/proc/sys/kernel/softlockup_panic", "0");
    writeSys("/proc/sys/kernel/hardlockup_panic", "0");
    writeSys("/proc/sys/kernel/softlockup_thresh", "60");
    writeSys("/proc/sys/kernel/nmi_watchdog", "0");
    writeSys("/proc/sys/kernel/randomize_va_space", "2");
    writeSys("/proc/sys/kernel/exec-shield", "1");
    writeSys("/proc/sys/kernel/kptr_restrict", "1");
    writeSys("/proc/sys/kernel/dmesg_restrict", "0");
    writeSys("/proc/sys/kernel/printk", "0 0 0 0");
    writeSys("/proc/sys/kernel/printk_devkmsg", "off");
    writeSys("/proc/sys/kernel/numa_balancing", "0");
}

void sysopt::applyFS() {
    writeSys("/proc/sys/fs/dir-notify-enable", "0");
    writeSys("/proc/sys/fs/lease-break-time", "10");
    writeSys("/proc/sys/fs/file-max", "2097152");
    writeSys("/proc/sys/fs/inotify/max_user_watches", "65536");
    writeSys("/proc/sys/fs/inotify/max_user_instances", "1024");
    writeSys("/proc/sys/fs/inotify/max_queued_events", "32768");
    writeSys("/proc/sys/fs/nfs/nfs_congestion_kb", "0");
    const char* mount_opts[] = {
        "/system",
        "/data",
        "/cache",
        "/vendor",
        "/persist"
    };
    for(const char* mnt : mount_opts) {
        char cmd[256];
        snprintf(cmd, sizeof(cmd),
            "mount -o remount,noatime,nodiratime %s 2>/dev/null", mnt);
        SYS(cmd);
    }
}

void sysopt::applyWatchdog() {
    writeSys("/proc/sys/kernel/watchdog", "0");
    writeSys("/proc/sys/kernel/watchdog_thresh", "30");
    writeSys("/proc/sys/kernel/nmi_watchdog", "0");
    writeSys("/sys/module/rcupdate/parameters/rcu_cpu_stall_timeout", "100");
    writeSys("/sys/module/rcupdate/parameters/rcu_cpu_stall_suppress", "1");
    writeSys("/sys/module/kernel/parameters/unknown_nmi_panic", "0");
    writeSys("/sys/module/kernel/parameters/panic", "0");
    writeSys("/sys/module/kernel/parameters/panic_on_warn", "0");
}

void sysopt::applyVM() {
    writeSys("/proc/sys/vm/page-cluster", "0");
    writeSys("/proc/sys/vm/stat_interval", "10");
    writeSys("/proc/sys/vm/percpu_pagelist_fraction", "0");
    writeSys("/proc/sys/vm/extra_free_kbytes", "108134");
    writeSys("/proc/sys/vm/oom_dump_tasks", "0");
    writeSys("/proc/sys/vm/scan_unevictable_pages", "0");
    writeSys("/proc/sys/vm/mmap_min_addr", "65536");
    writeSys("/proc/sys/vm/swap_ratio", "100");
    writeSys("/proc/sys/vm/watermark_scale_factor", "10");
    writeSys("/proc/sys/vm/watermark_boost_factor", "15000");
    writeSys("/sys/kernel/mm/ksm/run", "0");
    writeSys("/sys/kernel/mm/ksm/sleep_millisecs", "0");
    writeSys("/sys/kernel/mm/uksm/run", "0");
    writeSys("/sys/kernel/mm/transparent_hugepage/enabled", "madvise");
    writeSys("/sys/kernel/mm/transparent_hugepage/defrag", "defer+madvise");
    writeSys("/sys/kernel/mm/transparent_hugepage/sc_enabled", "1");
    writeSys("/sys/kernel/mm/transparent_hugepage/khugepaged/defrag", "1");
    writeSys("/sys/kernel/mm/transparent_hugepage/use_zero_page", "1");
    writeSys("/sys/kernel/ipv4/tcp_ecn", "0");
}

int sysopt::getCPUTemp() {
    FILE* f = fopen("/sys/class/thermal/thermal_zone0/temp", "r");
    if(!f) return 0;
    int temp = 0;
    fscanf(f, "%d", &temp);
    fclose(f);
    return temp / 1000;
}

int sysopt::getGPUTemp() {
    FILE* f = fopen("/sys/class/thermal/thermal_zone1/temp", "r");
    if(!f) return 0;
    int temp = 0;
    fscanf(f, "%d", &temp);
    fclose(f);
    return temp / 1000;
}

int sysopt::getBatteryTemp() {
    FILE* f = fopen("/sys/class/power_supply/battery/temp", "r");
    if(!f) return 0;
    int temp = 0;
    fscanf(f, "%d", &temp);
    fclose(f);
    return temp / 10;
}
