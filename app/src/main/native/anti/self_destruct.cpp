#include "../include/secure.h"

namespace anti {
void triggerSelfDestruct(const char* reason) { (void)reason; }
void wipeAppData() {}
bool wasTampered() { return false; }
}
