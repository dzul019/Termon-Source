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
#define MAX_LOG_SIZE (1024 * 1024)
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
    mkdir(DAEMON_DIR, 0700);
    int fd = open(LOG_FILE, O_WRONLY | O_CREAT | O_APPEND | O_NOFOLLOW | O_CLOEXEC, 0600);
    if (fd < 0) return;
    struct stat st;
    if (fstat(fd, &st) == 0 && st.st_size > MAX_LOG_SIZE) {
        if (ftruncate(fd, 0) == 0) {
            lseek(fd, 0, SEEK_SET);
        }
    }
    FILE* log = fdopen(fd, "a");
    if (!log) {
        close(fd);
        return;
    }
    time_t now = time(NULL);
    char ts_buf[32];
    char* ts = ctime_r(&now, ts_buf);
    if (ts) {
        size_t len = strlen(ts);
        if (len > 0 && ts[len - 1] == '\n') {
            ts[len - 1] = '\0';
        }
    }
    fprintf(log, "[%s] %s\n", ts ? ts : "unknown", msg);
    fclose(log);
}

void write_pid(void) {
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

    pid_t self_pid = getpid();
    struct dirent* entry;
    while ((entry = readdir(dir)) != NULL) {
        if (entry->d_type == DT_DIR) {
            int pid = atoi(entry->d_name);
            if (pid <= 0 || pid == (int)self_pid) continue;
            char status_path[256];
            snprintf(status_path, sizeof(status_path), "/proc/%d/cmdline", pid);
            FILE* f = fopen(status_path, "r");
            if (f) {
                char cmdline[256];
                cmdline[0] = '\0';
                char* got = fgets(cmdline, sizeof(cmdline), f);
                fclose(f);
                if (got != NULL && strcmp(cmdline, name) == 0) {
                    closedir(dir);
                    return 1;
                }
            }
        }
    }
    closedir(dir);
    return 0;
}

void start_thermal_service(void) {
    log_msg("Starting thermal service...");
    pid_t pid = fork();
    if (pid == 0) {
        setsid();
        signal(SIGCHLD, SIG_DFL);
        signal(SIGHUP, SIG_DFL);
        execl("/system/bin/am", "am", "start-foreground-service",
              "--user", "0",
              "-n", "com.ilmi.termon/.service.ThermalDaemonService", NULL);
        _exit(127);
    }
}

void start_security_service(void) {
    log_msg("Starting security monitor...");
    pid_t pid = fork();
    if (pid == 0) {
        setsid();
        signal(SIGCHLD, SIG_DFL);
        signal(SIGHUP, SIG_DFL);
        execl("/system/bin/am", "am", "start-foreground-service",
              "--user", "0",
              "-n", "com.ilmi.termon/.service.SystemManagerService", NULL);
        _exit(127);
    }
}

static int is_governor_available(const char* avail_path, const char* target) {
    FILE* f = fopen(avail_path, "r");
    if (!f) return 0;
    char buf[512];
    int found = 0;
    while (fgets(buf, sizeof(buf), f) != NULL) {
        char* saveptr = NULL;
        char* tok = strtok_r(buf, " \t\r\n", &saveptr);
        while (tok != NULL) {
            if (strcmp(tok, target) == 0) {
                found = 1;
                break;
            }
            tok = strtok_r(NULL, " \t\r\n", &saveptr);
        }
        if (found) break;
    }
    fclose(f);
    return found;
}

void apply_thermal_settings(void) {
    FILE* f;

    f = fopen("/sys/module/msm_thermal/parameters/enabled", "w");
    if (f) { fprintf(f, "Y"); fclose(f); }

    if (is_governor_available("/sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors", "schedutil")) {
        f = fopen("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "w");
        if (f) { fprintf(f, "schedutil"); fclose(f); }
    }

    log_msg("Thermal settings applied");
}

static volatile sig_atomic_t g_stop_flag = 0;

void signal_handler(int sig) {
    if (sig == SIGTERM || sig == SIGINT) {
        g_stop_flag = 1;
    }
}

static void setup_signal_handlers(void) {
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

int main(int argc, char* argv[]) {
    log_msg("=== Termon Native Daemon Starting ===");

    setup_signal_handlers();
    write_pid();
    set_oom_score(-1000);

    int restart_count = 0;
    (void)argc;
    (void)argv;

    while (!g_stop_flag) {

        if (!is_process_running("com.ilmi.termon")) {
            log_msg("App not running, restarting services...");
            start_thermal_service();
            start_security_service();
            apply_thermal_settings();
            restart_count++;

            if (restart_count >= MAX_RESTARTS) {
                log_msg("Max restarts reached, waiting...");
                sleep(60);
                if (g_stop_flag) break;
                restart_count = 0;
            }
        } else {
            restart_count = 0;
        }

        if (!g_stop_flag) sleep(WATCHDOG_INTERVAL);
    }

    return 0;
}
