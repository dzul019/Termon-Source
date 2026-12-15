#include "../include/secure.h"

namespace anti {
bool detectDebug() { return false; }
bool detectDebugByFork() { return false; }
bool detectDebugByProc() { return false; }
void startAntiDebugLoop() {}
}
