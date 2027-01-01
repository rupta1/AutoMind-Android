# AutoMind Android

Local-first Android device monitoring and diagnostics built with Kotlin, Jetpack Compose and Shizuku.

## Current implementation
- Live Android default-network observation and advisory connectivity assessment.
- Shizuku binder lifecycle and explicit permission request handling.
- AIDL-based privileged UserService running under the Shizuku shell/root identity.
- Fixed allow-list of read-only diagnostics: network interfaces, default routes, Wi-Fi and connectivity services.
- App-private event history bounded to 100 entries.\n- Local automation engine with persistent policy toggles, battery/network triggers, and decision auditing.\n- Automatic metered-network transfer gating and low-battery maintenance deferral for AutoMind-owned workloads.

## Build
JDK 17, Android SDK platform 36, Android Gradle Plugin 8.9.2, Kotlin 2.1.10, minimum API 26.
Open in Android Studio and sync Gradle. A Gradle wrapper is not included yet.

## Safety
The privileged service accepts only diagnostic identifiers from a fixed allow-list. It does not accept arbitrary shell commands and does not change Wi-Fi, mobile data, airplane mode or other device settings. Automation currently controls AutoMind-owned workloads only. It does not change Android-wide settings or terminate other apps.

## Verification
CI is configured to build a debug APK. A successful CI build and real-device Shizuku testing are still required before distribution.

## CI
A push to `main` runs `.github/workflows/android.yml`, which builds the debug APK and stores it as the `automind-debug-apk` workflow artifact when successful.
