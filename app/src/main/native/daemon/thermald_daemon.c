#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <signal.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <errno.h>
#include <time.h>
#include <dirent.h>
#include <limits.h>

#define DAEMON_DIR "/data/adb/termon"
#define LOG_FILE "/data/adb/termon/thermald_daemon.log"
#define PID_FILE "/data/adb/termon/thermald_daemon.pid"
#define WATCHDOG_INTERVAL 30
#define MAX_RESTARTS 5

static FILE* open_secure_file(const char* path, int flags, const char* mode) {
    mkdir(DAEMON_DIR, 0700);
    int fd = open(path, flags | O_NOFOLLOW | O_CLOEXEC, 0600);
    if (fd < 0) return NULL;
    FILE* fp = fdopen(fd, mode);
    if (!fp) close(fd);
    return fp;
}

void log_msg(const char* msg) {
    FILE* log = open_secure_file(LOG_FILE, O_WRONLY | O_CREAT | O_APPEND, "a");
    if (log) {
        time_t now = time(NULL);
        char* ts = ctime(&now);
        if (ts) ts[strlen(ts) - 1] = '\0';
        fprintf(log, "[%s] %s\n", ts ? ts : "unknown", msg);
        fclose(log);
    }
}

void write_pid() {
    FILE* pid = open_secure_file(PID_FILE, O_WRONLY | O_CREAT | O_TRUNC, "w");
    if (pid) {
        fprintf(pid, "%d", getpid());
        fclose(pid);
    }
}

void set_oom_score(int score) {
    char path[256];
    snprintf(path, sizeof(path), "/proc/%d/oom_score_adj", getpid());
    FILE* f = fopen(path, "w");
    if (f) {
        fprintf(f, "%d", score);
        fclose(f);
    }
}

int is_process_running(const char* name) {
    DIR* dir = opendir("/proc");
    if (!dir) return 0;

    struct dirent* entry;
    while ((entry = readdir(dir)) != NULL) {
        if (entry->d_type == DT_DIR) {
            char status_path[256];
            snprintf(status_path, sizeof(status_path), "/proc/%s/cmdline", entry->d_name);
            FILE* f = fopen(status_path, "r");
            if (f) {
                char cmdline[256];
                cmdline[0] = '\0';
                char* got = fgets(cmdline, sizeof(cmdline), f);
                fclose(f);
                if (got != NULL && strstr(cmdline, name)) {
                    closedir(dir);
                    return 1;
                }
            }
        }
    }
    closedir(dir);
    return 0;
}

void start_thermal_service() {
    log_msg("Starting thermal service...");
    pid_t pid = fork();
    if (pid == 0) {
        setsid();
        execl("/system/bin/am", "am", "start-foreground-service",
              "--user", "0",
              "-n", "com.ilmi.termon/.service.ThermalDaemonService", NULL);
        _exit(127);
    }
}

void start_security_service() {
    log_msg("Starting security monitor...");
    pid_t pid = fork();
    if (pid == 0) {
        setsid();
        execl("/system/bin/am", "am", "start-foreground-service",
              "--user", "0",
              "-n", "com.ilmi.termon/.service.SystemManagerService", NULL);
        _exit(127);
    }
}

void apply_thermal_settings() {
    FILE* f;

    f = fopen("/sys/module/msm_thermal/parameters/enabled", "w");
    if (f) { fprintf(f, "Y"); fclose(f); }

    f = fopen("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "w");
    if (f) { fprintf(f, "schedutil"); fclose(f); }

    log_msg("Thermal settings applied");
}

static volatile sig_atomic_t g_restart_flag = 0;

void signal_handler(int sig) {
    if (sig == SIGTERM || sig == SIGINT) {
        g_restart_flag = 1;
    }
}

static void setup_signal_handlers() {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = signal_handler;
    sigaction(SIGTERM, &sa, NULL);
    sigaction(SIGINT, &sa, NULL);

    struct sigaction sa_ign;
    memset(&sa_ign, 0, sizeof(sa_ign));
    sa_ign.sa_handler = SIG_IGN;
    sigaction(SIGHUP, &sa_ign, NULL);

    struct sigaction sa_chld;
    memset(&sa_chld, 0, sizeof(sa_chld));
    sa_chld.sa_handler = SIG_IGN;
    sa_chld.sa_flags = SA_NOCLDWAIT;
    sigaction(SIGCHLD, &sa_chld, NULL);
}

static void resolve_self_exe(char* out, size_t out_size, const char* fallback_argv0) {
    ssize_t len = readlink("/proc/self/exe", out, out_size - 1);
    if (len > 0) {
        out[len] = '\0';
        const char* suffix = " (deleted)";
        size_t slen = strlen(suffix);
        if ((size_t)len > slen && strcmp(out + len - slen, suffix) == 0) {
            out[len - slen] = '\0';
        }
        return;
    }
    if (fallback_argv0 && fallback_argv0[0] != '\0') {
        snprintf(out, out_size, "%s", fallback_argv0);
    } else {
        snprintf(out, out_size, "/proc/self/exe");
    }
}

int main(int argc, char* argv[]) {
    log_msg("=== Termon Native Daemon Starting ===");

    setup_signal_handlers();
    write_pid();
    set_oom_score(-1000);

    int restart_count = 0;
    const char* self_argv0 = (argc > 0 && argv && argv[0]) ? argv[0] : NULL;

    while (1) {
        if (g_restart_flag) {
            g_restart_flag = 0;
            log_msg("Daemon received shutdown signal, restarting...");
            sleep(2);
            char exe_path[PATH_MAX];
            resolve_self_exe(exe_path, sizeof(exe_path), self_argv0);
            char* args[] = {exe_path, NULL};
            execv(exe_path, args);
            break;
        }

        if (!is_process_running("com.ilmi.termon")) {
            log_msg("App not running, restarting services...");
            start_thermal_service();
            start_security_service();
            apply_thermal_settings();
            restart_count++;

            if (restart_count >= MAX_RESTARTS) {
                log_msg("Max restarts reached, waiting...");
                sleep(60);
                restart_count = 0;
            }
        } else {
            restart_count = 0;
        }

        sleep(WATCHDOG_INTERVAL);
    }

    return 0;
}
