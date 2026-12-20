# GIP

**Ganga_Ippo_Povanda**

An Android app that limits which apps you can open for a set time.

## Modes

- **Allow only the apps I choose:** everything else is covered by GIP's screen until the time is up.
- **Block the apps I choose:** only those apps are covered; the rest of the phone works as usual.

Calls, alarms and other critical system functions keep working in both modes. To end a session early, tap **End early** and wait 60 seconds.

## Setup on the phone

Needs Android 9 or later. GIP asks for two permissions when you first open it:

1. Display over other apps
2. The "GIP app blocking" accessibility service

GIP reads only which app is on screen, and sends nothing off the phone.

## Build

Needs JDK 17 and the Android SDK (platform 35). Set `ANDROID_HOME`, or put `sdk.dir=<path to the SDK>` in `local.properties`.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
