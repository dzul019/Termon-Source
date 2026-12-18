#include "../include/root.h"
#include <map>
#include <string>

namespace root {

static std::map<int, std::string> commandMap = {
    {1, "thermald.governor.performance"},
    {2, "thermald.governor.powersave"},
    {3, "thermald.governor.schedutil"},
    {14, "thermald.ram.optimize"},
    {20, "sysman.start"},
    {21, "sysman.stop"},
    {22, "sysman.freeze"},
    {23, "sysman.thaw"},
    {24, "sysman.ram.optimize"},
    {25, "sysman.focus"},
    {26, "sysman.thermal.auto"},
    {27, "sysman.thermal.emergency"},
    {28, "sysman.protect"},
    {29, "sysman.whitelist.add"},
    {30, "sysman.whitelist.remove"}
};

std::string mapCommand(int cmd_id) {
    auto it = commandMap.find(cmd_id);
    if(it != commandMap.end()) {
        return it->second;
    }
    return "";
}

bool validateCommand(const std::string& cmd) {
    size_t space = cmd.find(' ');
    std::string base = (space != std::string::npos) ? cmd.substr(0, space) : cmd;

    for(const auto& pair : commandMap) {
        if(base == pair.second) return true;
    }

    return false;
}

}
