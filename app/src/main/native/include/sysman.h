#ifndef SYSMAN_H
#define SYSMAN_H

#include <cstdint>
#include <string>
#include <vector>

namespace sysman {

struct ProcessInfo {
    int pid;
    char name[256];
    int oom_score;
    int cpu_usage;
    int64_t rss_kb;
    int uid;
    bool is_foreground;
    bool is_system;
    bool is_chat_app;
};

std::vector<ProcessInfo> scanProcesses();
ProcessInfo getProcessByPid(int pid);
int findForegroundPid();
bool isAppInForeground(const char* package);

void freezeBackground();
void thawAll();
bool freezePid(int pid);
bool thawPid(int pid);
void addWhitelist(const char* package);
void removeWhitelist(const char* package);
bool isWhitelisted(const char* package);
void setChatWhitelist(const char* packages[]);

void focusForeground();
void allocateBigLITTLE(int foreground_pid);
void restrictBackgroundCores();
void releaseAllCores();
void setCoreAffinity(int pid, const char* cpuset);
void writeCpuset(int pid, const char* cpuset_path);

void optimizeRAM();
void reclaimFromFrozen();
void dropPageCache();
void compactMemory();
void adjustSwappiness(int val);
void setProcessOOM(int pid, int score);
void protectPid(int pid);

int readCPUTemp();
int readGPUTemp();
int readBatteryTemp();
void autoThermalControl();
void emergencyThrottle();
void restoreThermal();
void setThermalThresholds(int warn_c, int crit_c);
void dynamicGovernorControl(int temp);

void protectSelf();
void setFgsPriority();
void preventKill(int pid);

void injectTap(int x, int y);
void injectSwipe(int x1, int y1, int x2, int y2, int duration_ms);
void injectKey(int keycode);
void injectText(const char* text);
void openApp(const char* package);
void openUrl(const char* url);
void executeShell(const char* cmd);

std::string getSystemStats();
int getProcessCount();
int getTotalRAM();
int getAvailRAM();
int getFrozenCount();

bool init(const char* device_id);
void startAll();
void stopAll();
void setInterval(int ms);

void writeSys(const char* path, const char* val);
bool fileExists(const char* path);
int readIntFromFile(const char* path);
void logMessage(const char* tag, const char* msg);

}

#endif
