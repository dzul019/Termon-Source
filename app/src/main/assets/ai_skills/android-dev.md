SKILL: android-dev
TRIGGERS: android, java, kotlin, gradle, apk, xml, activity, fragment, recyclerview, ndk, manifest
RULES:
1. Never block Main/UI thread with network or disk I/O.
2. Guard Fragment callbacks with isAdded() and getActivity() != null.
3. Check AndroidManifest permissions, View IDs, and API level compatibility (minSdk 26 / targetSdk 34).
