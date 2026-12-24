# DIVINE FOCUS

**Made by Naitik Singh**

Kotlin study companion for Android 10 and newer. Package `com.divine.focus`. Compose Material 3, AndroidViewModel, Room with KSP, Preferences DataStore. No account, analytics SDK, app ads or subscription. Third-party YouTube playback can include ads.

## Install or build

Download the debug APK from [Releases](https://github.com/DIVINENAITIK/Study-focus-/releases) if available, or extract the **DIVINE-FOCUS-v1.0.0** artifact from a successful [Android workflow](https://github.com/DIVINENAITIK/Study-focus-/actions). Check the source and checksum before opening the APK. Allow installation from that source only if you trust it, install, then turn the permission back off. On a development device you can use `adb install -r app-debug.apk`.

Use Android Studio with JDK 17, SDK platform 36 and build tools 35.0.0. Set ANDROID_HOME or use a local.properties sdk.dir. The Gradle wrapper downloads Gradle 8.13. The first build and Robolectric tests need network access.

```sh
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

Output is `app/build/outputs/apk/debug/app-debug.apk`. Debug signing is for testing. Different runners generate different keys. An incompatible update can require uninstalling the previous build, which erases local data. Do not uninstall if you need to keep your history.

## Using the app

1. Review onboarding. Settings lets you set subjects, daily minutes and exam dates (YYYY-MM-DD). Each field has its own Save action.
2. Select apps in Settings → Choose blocked apps for Study or Deep. If you want blocking, review the disclosure and enable the Android Accessibility service. Choose Off to study without blocking. Always keep access to calls and system settings. Never bypass restricted settings or device management.
3. In Focus, choose Timer, Pomodoro or Stopwatch. Timed rounds may include a final break. A break length of zero skips breaks. Stopwatch runs until stopped. Manual pause suspends blocking. Strict mode adds a confirmation to ending early. Study totals are credited on completion or stop, grouped by local end date. A month is the last 30 days.
4. Schedule uses local 24-hour time and weekdays. Enable notifications. The lead reminder defaults to five minutes. Tap the notification body to edit, or use Start now and snooze actions. Android may display only three action buttons. A schedule never starts a session by itself. One session runs at a time.
5. Home → Study videos accepts watch links or 11-character video IDs and stores approved IDs by subject. For search, add a restricted YouTube Data API v3 key in Settings and an approved UC channel ID in the library. Search is limited to that channel and medium-length embeddable videos. Review each result manually. No AI classifier is used. The embedded YouTube player controls availability, authentication, advertisements, links and end screens. There is no app-provided feed. Playback and search require network access.

## Permissions and privacy

- Foreground service (special use) runs a visible user-started study clock. Notification permission enables reminders and normal notification controls.
- Receive boot completed restores future routines. Optional exact alarm access improves delivery. Without it, alarms can be delayed by idle mode. Android background restrictions and force-stop can prevent reminders. On OxygenOS check App info → Battery usage → Allow background activity if necessary.
- Optional phone state permission pauses on cellular call state changes. No call log or phone numbers are stored. Optional Android 12+ communication audio mode detection is an approximation for VoIP.
- Optional Accessibility compares foreground package names and Reels class/view identifiers locally. No event text, private messages, screenshots or view trees are saved. Selected apps, not every installed app, are stored. Reels IDs change. If selective blocking misses or misidentifies a screen, disable Reels only and select the entire app instead. Device policy can restrict service activation.
- Optional notification policy access creates a separate automatic rule allowing calls, alarms and repeat callers. Other user rules still apply. Check Android Modes if access is revoked during a session or the app is force-stopped.
- Internet is used for requested YouTube features. The optional key is stored in app-private DataStore, not a hardware vault. Restrict its API and quota. YouTube receives search/playback requests. Optional reminders use the installed Android TTS engine and its language data. Choose offline voices for offline use.
- Room saves the elapsed-realtime anchor, pause reason and accumulated time. Reopening after process loss reconciles the timer on the same boot. A reboot ends the active timer because the monotonic clock resets. No automatic restrictive restart after reboot.

## Verification checklist

The automated suite covers timer arithmetic, calls, blocking eligibility, weekly rollover, persistence, permission denial, DND rule handling, reminders, URL validation and simulated activity startup. Robolectric is a host simulation.

Before relying on the app, test a short timer with screen off, process loss, Doze, reboot and timezone changes. Verify incoming/outgoing calls and manual pause, WhatsApp, notification actions, Hindi and English voices, existing DND rules, system settings, launcher and dialer access without placing an emergency call. Check current Instagram/Facebook builds, YouTube embedding and search with your own restricted key. Test OxygenOS power management, accessibility settings, battery use and visual layout on the intended device.
