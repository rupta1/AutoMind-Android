# AutoMind Android

Local-first Android device monitoring app built with Kotlin, Jetpack Compose and Shizuku.

## Current implementation
- Native Kotlin / Compose dashboard.
- Android default-network observation: transport, validated internet and metered status.
- Advisory network policy assessment.
- Shizuku availability, authorization and privilege detection.
- Fixed allow-list of read-only Shizuku network diagnostics.
- Bounded app-private local event history (100 events).

## Build
JDK 17, Android SDK platform 36, Android Gradle Plugin 8.9.2, Kotlin 2.1.10, minimum API 26.
Open in Android Studio and sync Gradle. A Gradle wrapper is not included yet.

## Safety
AutoMind currently observes state and runs read-only diagnostics only. It does not automatically toggle Wi-Fi, mobile data, airplane mode or other device settings. Build and device compatibility have not yet been verified.
