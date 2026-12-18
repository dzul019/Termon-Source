#include <cstring>
#include <cstdio>
#include <cctype>
#include <string>
#include <vector>
#include <fstream>
#include <sstream>
#include <algorithm>
#include <cstdlib>
#include <ctime>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <dirent.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <poll.h>
#include <cerrno>

#include "security_scanner.h"
#include "../include/jni_utils.h"

namespace security {

static const std::vector<std::string> MALWARE_SIGNATURES = {
    "frida-server", "frida-agent", "frida-gadget",
    "substrate", "substratum", "edxposed",
    "xposed", "lsposed",
    "reverse_shell", "bind_shell",
    "metasploit", "msfvenom",
    "pegasus", "chrysaor", "finspy", "predator", "spynote", "ahmyth", "netcat", "ncat"
};

static const std::vector<int> SUSPICIOUS_PORTS = {
    22, 23, 3389, 4444, 5555, 6666, 7777, 8888,
    9999, 1337, 31337, 12345, 54321
};

static const std::vector<int> SAFE_PORTS = {
    80, 443, 8080, 8443,
    53, 67, 68, 123, 161,
    3000, 5000, 8000, 9000
};

static std::string getServiceName(int port) {
    switch(port) {
        case 22: return "SSH";
        case 23: return "Telnet";
        case 53: return "DNS";
        case 80: return "HTTP";
        case 443: return "HTTPS";
        case 3389: return "RDP";
        case 4444: return "Metasploit";
        case 5555: return "ADB";
        case 6666: return "IRC";
        case 7777: return "GameServer";
        case 8080: return "HTTP-Proxy";
        case 8443: return "HTTPS-Alt";
        default: return "Unknown";
    }
}

std::vector<ScanResult> scanMalware() {
    std::vector<ScanResult> results;
    struct dirent* entry;

    std::vector<std::string> scanPaths = {
        "/data/data",
        "/data/app",
        "/system/app",
        "/system/priv-app",
        "/sdcard/Download",
        "/sdcard/Android/data",
        "/data/local/tmp"
    };

    for (const auto& basePath : scanPaths) {
        jni_utils::ScopedDir dir(basePath.c_str());
        if (!dir) continue;

        while ((entry = readdir(dir.get())) != nullptr) {
            std::string filename = entry->d_name;
            std::transform(filename.begin(), filename.end(), filename.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });

            for (const auto& sig : MALWARE_SIGNATURES) {
                std::string lowerSig = sig;
                std::transform(lowerSig.begin(), lowerSig.end(), lowerSig.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });

                if (filename.find(lowerSig) != std::string::npos) {
                    ScanResult result;
                    result.threat_found = true;
                    result.threat_name = sig;
                    result.threat_path = basePath + "/" + entry->d_name;
                    result.severity = 75;
                    results.push_back(result);
                }
            }
        }
    }

    return results;
}

static bool checkPort(int port) {
    int sock = socket(AF_INET, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (sock < 0) return false;
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(port);
    addr.sin_addr.s_addr = inet_addr("127.0.0.1");
    bool isOpen = false;
    int rc = connect(sock, (struct sockaddr*)&addr, sizeof(addr));
    if (rc == 0) {
        isOpen = true;
    } else if (errno == EINPROGRESS) {
        struct pollfd pfd;
        pfd.fd = sock;
        pfd.events = POLLOUT;
        pfd.revents = 0;
        if (poll(&pfd, 1, 200) > 0 && (pfd.revents & POLLOUT)) {
            int soErr = 0;
            socklen_t len = sizeof(soErr);
            if (getsockopt(sock, SOL_SOCKET, SO_ERROR, &soErr, &len) == 0 && soErr == 0) {
                isOpen = true;
            }
        }
    }
    close(sock);
    return isOpen;
}

std::vector<PortInfo> scanPorts() {
    std::vector<PortInfo> results;

    for (int port : SUSPICIOUS_PORTS) {
        PortInfo info;
        info.port = port;
        info.protocol = "TCP";
        info.is_safe = false;
        info.service = getServiceName(port);
        info.status = checkPort(port) ? "open" : "closed";
        results.push_back(info);
    }

    for (int port : SAFE_PORTS) {
        PortInfo info;
        info.port = port;
        info.protocol = "TCP";
        info.is_safe = true;
        info.service = getServiceName(port);
        info.status = checkPort(port) ? "open" : "closed";
        results.push_back(info);
    }

    return results;
}

static int countListeningSuspiciousPorts(const char* procPath) {
    std::ifstream netstat(procPath);
    if (!netstat.is_open()) return 0;

    std::string line;
    std::getline(netstat, line);
    int suspiciousCount = 0;

    while (std::getline(netstat, line)) {
        std::istringstream iss(line);
        std::string sl;
        std::string localAddress;
        std::string remAddress;
        std::string state;
        if (!(iss >> sl >> localAddress >> remAddress >> state)) continue;
        if (state != "0A" && state != "0a") continue;

        int port = 0;
        size_t colonPos = localAddress.find(':');
        if (colonPos != std::string::npos && localAddress.length() >= colonPos + 5) {
            std::string portStr = localAddress.substr(colonPos + 1, 4);
            std::stringstream ss;
            ss << std::hex << portStr;
            ss >> port;
        }

        for (int susPort : SUSPICIOUS_PORTS) {
            if (port == susPort) {
                suspiciousCount++;
            }
        }
    }

    return suspiciousCount;
}

bool checkNetworkIntrusion() {
    int suspiciousCount = countListeningSuspiciousPorts("/proc/net/tcp")
                        + countListeningSuspiciousPorts("/proc/net/tcp6");
    return suspiciousCount > 0;
}

bool isPortSafe(int port) {
    for (int safePort : SAFE_PORTS) {
        if (port == safePort) return true;
    }
    for (int susPort : SUSPICIOUS_PORTS) {
        if (port == susPort) return false;
    }
    return true;
}

std::string generateSecurityReport() {
    std::time_t now = std::time(nullptr);
    char timestamp[100];
    struct tm tmBuf;
    if (localtime_r(&now, &tmBuf) != nullptr) {
        std::strftime(timestamp, sizeof(timestamp), "%Y-%m-%d %H:%M:%S", &tmBuf);
    } else {
        snprintf(timestamp, sizeof(timestamp), "unknown");
    }

    std::string report = "=== Termon Security Report ===\n";
    report += "Timestamp: " + std::string(timestamp) + "\n";

    auto malwareResults = scanMalware();
    report += "Malware Threats: " + std::to_string(malwareResults.size()) + "\n";

    std::string intrusion = checkNetworkIntrusion() ? "ALERT" : "Clean";
    report += "Intrusion: " + intrusion + "\n";

    return report;
}

}
