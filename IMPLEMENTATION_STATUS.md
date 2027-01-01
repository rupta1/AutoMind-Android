# AutoMind implementation status

## Implemented in source
- Opt-in background outage detection inside the persistent foreground guardian.
- Debounce of network-loss events, two consecutive failed probe threshold, and five-minute notification cooldown.
- High-importance recovery notification with explicit Open recovery action.
- Notification-tap trampoline opens the Android Internet panel and activates the previously opted-in panel assistant flow.
- Optional REQUEST_IGNORE_BATTERY_OPTIMIZATIONS user-consent flow and UI status.
- Android 13+ notification permission request before starting the guardian.
- Kotlin + Jetpack Compose standalone dashboard.
- Removed Shizuku API/provider dependencies, Shizuku provider declaration, AIDL contract and Shizuku UserService/controller sources.
- No root, ADB, Wireless Debugging or Shizuku runtime dependency.
- Android default-network callback for transport, metered state and validated-internet capability.
- User-started foreground ConnectivityGuardianService using Android specialUse foreground-service type and an ongoing notification.
- Guardian service remains independent of the Activity while running and exposes a notification stop action.
- HTTPS reachability probe (HTTP 204 endpoint) with latency, consecutive-failure and slow-response tracking.
- Android Internet Connectivity Settings panel launch for system-controlled Wi-Fi/mobile-data changes.
- Optional AccessibilityService for the visible Android Internet panel, disabled by default.
- Explicit in-app opt-in switch plus separate Android Accessibility Settings enablement.
- User-triggered recovery sequence: identify Wi-Fi switch, request enable if off, then reopen the Internet panel if needed and request Mobile networks enable as a second step. This enables both radios; Android selects the default route.
- Strict package allow-list for Android System UI/Settings, strict switch label matching, ambiguity refusal, and pending-request gate; no interaction with other apps.
- WorkManager-backed periodic app-private maintenance worker (15-minute minimum interval).
- Local automation engine with persistent enable/disable policies, battery and metered-network evaluation.
- Bounded app-private event history.
- GitHub Actions workflow configured to build and upload a debug APK.

## Platform limitations
- A normal app targeting Android 10+ cannot programmatically enable/disable Wi-Fi through public radio APIs.
- Accessibility panel automation is a best-effort, visible-UI helper requiring separate user opt-in and Android Accessibility Settings enablement; it is not guaranteed across OEMs and panel layouts.
- A normal third-party app cannot silently toggle device-wide mobile data.
- This implementation does not bypass restrictions through hidden APIs, shell, accessibility, root, ADB or Shizuku.
- It therefore does not claim to automatically turn radios on or switch the system-wide default network.
- The foreground service is user-started; it is not guaranteed to survive force-stop, OEM process killing or all battery restrictions.
- Background activity launch restrictions prevent reliably opening the Internet panel without user interaction; outage detection therefore posts a notification and requires a tap on Open recovery.
- Battery-optimization exemption is optional and user-controlled; it does not override force-stop or OEM-specific restrictions.
- Android/Google Play may require review/declaration for the specialUse foreground-service subtype.

## Remaining
- Add runtime notification permission UX for Android 13+ and explain foreground-monitor notification requirements.
- Add tests for network callback lifecycle, probe timeouts, consecutive failure reset and service restart.
- Add probe endpoint configuration/fallback and avoid classifying a single endpoint outage as device-wide internet failure.
- Add a user-controlled quality threshold and monitoring interval.
- Physical-device validation of Accessibility node labels and switch states across OEMs/locales and Android versions.
- Review AccessibilityService policy and Play distribution requirements before publishing.
- Release signing and distribution hardening.

## Verification
Source changes are committed to main. Check GitHub Actions for the latest debug build result. No claim of physical-device validation is made.
