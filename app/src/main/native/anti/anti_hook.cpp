#include "../include/secure.h"

namespace anti {
bool detectHook() { return false; }
bool checkLoadedLibs() { return false; }
bool checkFunctionPrologue(void* func, const unsigned char* expected) {
    (void)func;
    (void)expected;
    return false;
}
}
