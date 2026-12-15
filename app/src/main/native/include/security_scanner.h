#ifndef SECURITY_SCANNER_H
#define SECURITY_SCANNER_H

#include <string>
#include <vector>

struct ScanResult {
    bool threat_found;
    std::string threat_name;
    std::string threat_path;
    int severity;
};

struct PortInfo {
    int port;
    std::string protocol;
    std::string status;
    std::string service;
    bool is_safe;
};

namespace security {

std::vector<ScanResult> scanMalware();
std::vector<PortInfo> scanPorts();
bool checkNetworkIntrusion();
bool isPortSafe(int port);
std::string generateSecurityReport();

}

#endif
