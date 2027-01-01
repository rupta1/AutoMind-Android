# AutoMind Android

AutoMind is a standalone Android connectivity-monitoring and device-automation app built with Kotlin, Jetpack Compose, Android connectivity APIs and WorkManager.

## Standalone architecture
- No root requirement.
- No ADB or Wireless Debugging requirement.
- No Shizuku dependency or privileged shell service.
- User-started foreground connectivity guardian with an ongoing notification.
- Opt-in background outage detection while the guardian is running, with an 8-second loss debounce, two failed-probe threshold, and five-minute recovery cooldown.
- High-importance recovery notification with a user-tap action that opens the Android Internet panel and starts the already opted-in Accessibility recovery sequence.
- Optional user-approved battery-optimization exemption flow.
- Android ConnectivityManager default-network callback for Wi-Fi/mobile/Ethernet/VPN state and validated-internet capability.
- Periodic low-volume HTTPS reachability probe with latency and consecutive-failure tracking.
- Android Internet Settings panel integration for radio/network changes that require user approval.
- Local event history bounded to 100 entries.
- WorkManager periodic app-private maintenance checks.
- Battery and metered-network policies for AutoMind-owned work.

## Important Android platform limits
This is a normal third-party APK, not a system app or device-owner controller. Android 10+ prevents ordinary apps targeting API 29+ from enabling/disabling Wi-Fi with WifiManager.setWifiEnabled(). Ordinary apps also cannot silently toggle the device-wide mobile-data setting. AutoMind therefore cannot promise unattended Wi-Fi activation or mobile-data fallback. It monitors connectivity and quality, then opens Android's system connectivity panel for user-approved changes. It never uses hidden APIs, shell commands, root, ADB, Wireless Debugging or Shizuku to bypass platform controls. An optional, explicitly user-enabled Accessibility Service can assist with the visible Android Internet panel only after the user presses Run panel recovery. It is limited to identifying the Wi-Fi and Mobile networks switches in Android System UI/Settings; it does not inspect or interact with other apps. The user must separately enable the service in Android Accessibility settings. This is UI automation of the visible system panel, not a privileged radio API, and OEM layouts or Android policy may prevent it from working.

The foreground guardian is started by the user from the dashboard and continues independently of the Activity while its ongoing notification is present. If background recovery is enabled, it detects a sustained outage and posts a recovery notification. Android's background-activity-launch rules mean AutoMind cannot silently force the Internet panel over another app; the user must tap Open recovery in the notification. After that tap, the opted-in Accessibility Service can operate the visible panel. The user may grant the optional ignore-battery-optimizations special access, but this does not guarantee survival against force-stop, OEM task killers or restricted-app modes. Android can still stop or restrict services due to user force-stop, battery management, OEM policies or permission changes. The specialUse foreground-service declaration may require Google Play review/declaration if distributed through Play.

## Connectivity Panel Assistant
- Disabled by default; user must opt in inside AutoMind and separately enable the Accessibility Service in Android Settings.
- A recovery run is user-triggered from AutoMind. Only then does the assistant open the Internet connectivity panel and look for a uniquely identified Wi-Fi switch.
- If Wi-Fi is off, it requests a click on that switch, then waits 20 seconds for Android-validated internet.
- If internet is still not validated and the panel remains visible, it may request the Mobile networks switch to be enabled.
- It does not toggle a switch when its state cannot be confidently identified or when multiple matching controls are found.
- It does not run a hidden/background system-wide automation loop. The user must initiate each recovery run; panel layout, localization, OEM accessibility node descriptions and panel dismissal can prevent the mobile fallback step.

## Network quality model
- Android validated-internet capability is displayed separately from probe reachability.
- HTTPS probe targets Google's connectivity-check endpoint and expects HTTP 204.
- A probe runs once per minute while the foreground guardian is active.
- Three consecutive failed probes or repeated latency above 1.5 seconds are surfaced as quality warnings.
- Probe success is not a guarantee for every app/server; VPNs, captive portals, DNS filters and endpoint blocking can affect results.

## Build
JDK 17, Android SDK platform 36, Android Gradle Plugin 8.9.2, Kotlin 2.1.10, minimum API 26, target API 35. Open in Android Studio and sync Gradle. A Gradle wrapper is not included yet.

## Verification
GitHub Actions is configured to build a debug APK. A successful CI build is required before distributing. Foreground-service behavior and connectivity probes must also be tested on physical devices from Android 8 through current Android releases, including OEM battery restrictions.
