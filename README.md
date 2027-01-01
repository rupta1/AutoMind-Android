# AutoMind Android

Local-first Android device monitoring and diagnostics built with Kotlin, Jetpack Compose and Shizuku.

## Current implementation
- Live Android default-network observation and advisory connectivity assessment.
- Shizuku binder lifecycle and explicit permission request handling.
- AIDL-based privileged UserService running under the Shizuku shell/root identity.
- Fixed allow-list of read-only diagnostics: network interfaces, default routes, Wi-Fi and connectivity services.
- App-private event history bounded to 100 entries.
- Local automation engine with persistent policy toggles, battery/network triggers, and decision auditing.
- Automatic metered-network transfer gating and low-battery maintenance deferral for AutoMind-owned workloads.
- WorkManager-backed periodic health-maintenance worker (15-minute minimum interval).
- Background worker checks automation state, battery threshold, metered-network policy and app-private free storage; it defers when policy conditions require it.

## Build
JDK 17, Android SDK platform 36, Android Gradle Plugin 8.9.2, Kotlin 2.1.10, minimum API 26.
Open in Android Studio and sync Gradle. A Gradle wrapper is not included yet.

## Safety
The privileged service accepts only diagnostic identifiers from a fixed allow-list. It does not accept arbitrary shell commands and does not change Wi-Fi, mobile data, airplane mode or other device settings. Automation currently controls AutoMind-owned workloads only. The scheduled worker performs a safe health check and policy-based deferral; it does not yet execute device-wide optimizations. It does not change Android-wide settings or terminate other apps.

## Verification
CI is configured to build a debug APK. A successful CI build and real-device Shizuku testing are still required before distribution.

## CI
A push to `main` runs `.github/workflows/android.yml`, which builds the debug APK and stores it as the `automind-debug-apk` workflow artifact when successful.


## Offline connectivity recovery
The automation dashboard includes an opt-in offline recovery policy. When Android reports no validated default network, AutoMind can request Wi-Fi and mobile-data enablement through two fixed Shizuku UserService actions (`svc wifi enable` and `svc data enable`). Shizuku must be running and AutoMind must have explicit Shizuku authorization. This request is not a guarantee that Android/OEM policy will permit the radio change. The current trigger is the in-process network callback while AutoMind is running; persistent recovery while the app process is stopped and verified radio-state detection are follow-up work. The feature does not select a preferred network or disable either radio.

### Radio-state inspection and recovery verification
The privileged service now exposes a read-only radio-state query using `cmd wifi status` and `settings get global mobile_data`. Auto recovery only sends allow-listed enable requests when the returned text positively identifies a radio as disabled (Wi-Fi matching is currently based on common `cmd wifi status` output; mobile data uses the global `mobile_data` setting). It records pre/post command output and applies a 60-second attempt throttle. This is best-effort: OEM output formats, multi-SIM settings, Android policy and Shizuku shell restrictions can prevent reliable state detection or radio activation. The post-check verifies radio indicators, not actual internet reachability; validated internet is separately observed by Android's connectivity callback. The current trigger remains tied to the app process being alive.
