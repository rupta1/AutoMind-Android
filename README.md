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


## Firebase security foundation
- Android Firebase configuration is stored at `app/google-services.json`; it contains client configuration and is not a server credential.
- Firebase Authentication uses email/password accounts and requires email verification before device registration.
- Device registration creates a random app-scoped UUID locally and stores only the UUID, Android platform, app version, SDK level and server timestamps under the authenticated user's UID.
- No Android ID, IMEI, SIM identifier, contacts or location are uploaded by the account/device registration layer.
- Firebase App Check is initialised with the Play Integrity provider. Register the Android app in Firebase App Check and monitor valid traffic before enforcing App Check in the Firebase console.
- Firestore access policy is in `firestore.rules`; all unspecified paths are denied. Users can access only their own device documents. Event writes are intentionally denied until a validated event schema and ingestion design are implemented.
- Deploy rules from a trusted development machine using Firebase CLI after selecting the `ruhxmind-dev` project: `firebase deploy --only firestore:rules`. Do not put service-account keys or Admin SDK credentials in the Android app or repository.
- Firebase console setup still required: enable Email/Password under Authentication, register the Android app with the matching SHA fingerprints if required by enabled sign-in providers, register Play Integrity in App Check, and configure enforcement only after valid app traffic is confirmed.
- Account deletion and device unlinking endpoints/UI must be completed before production release. Do not treat this foundation as a complete production backend or as proof of Google Play approval.

## Build
JDK 17, Android SDK platform 36, Android Gradle Plugin 8.9.2, Kotlin 2.1.10, minimum API 26, target API 35. Open in Android Studio and sync Gradle. A Gradle wrapper is not included yet.

## Verification
GitHub Actions is configured to build a debug APK. A successful CI build is required before distributing. Foreground-service behavior and connectivity probes must also be tested on physical devices from Android 8 through current Android releases, including OEM battery restrictions.

## Encryption status and end-to-end encryption roadmap
- `LocalVaultCrypto` provides versioned AES-256-GCM authenticated encryption for byte payloads, using a non-exportable Android Keystore key on the current installation. Callers must supply stable, context-specific associated data (for example, record type, record identifier and schema version) and must persist only the returned envelope when protecting data.
- This is a local-at-rest encryption primitive only. It does not yet encrypt Firebase account/device records, integrate encrypted payloads with Firestore, provide cross-device key sharing, or provide recovery after loss of the device/Keystore key. The application must not claim full end-to-end encryption until those paths are implemented and tested.
- The current Firebase Authentication email remains visible to the Firebase Authentication service. The current device registration document also contains plaintext metadata. Those existing fields must be redesigned/minimised or explicitly excluded from any strict E2EE claim before production.
- The multi-device design must use a reviewed public-key enrolment protocol, per-user random data-encryption keys, authenticated key wrapping for each approved device, explicit recovery and revocation, and versioned key rotation. Private device keys must never be uploaded. Do not upload sensitive plaintext, keys, tokens or decrypted payloads to logs, analytics, crash reports or notification content.
- Required verification before rollout: encryption/decryption round trips; modified ciphertext/AAD rejection; wrong-key failure; envelope parsing/version rejection; nonce uniqueness; cross-account isolation; encrypted persistence audit; and device-loss/recovery tests. No existing Firebase data is retroactively encrypted by adding this class.
