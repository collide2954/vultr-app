# GPU Server control (Android)

A small Android app that manages a single Vultr Cloud GPU server through the
[Vultr API v2](https://www.vultr.com/api/). The idea: snapshot the server and destroy it when
it is not in use, then redeploy it from the snapshot from your phone before you need it.

Kotlin, Jetpack Compose, Material 3, coroutines, OkHttp and kotlinx.serialization.
minSdk 26, compileSdk 37.2, targetSdk 37.

> **Status: phase 1 of 5.** Settings and encrypted API key storage are in place, along with
> the Vultr client core (auth, errors, 429 backoff, dry-run). The status screen, snapshot,
> deploy, destroy and reminders follow in later phases.

## Build and install

Requirements:

- JDK 17 or newer
- Android SDK with `platforms;android-37.2` and `build-tools;37.0.0`
  (Android Studio installs these, or use `sdkmanager`)

Point Gradle at your SDK, either with `ANDROID_HOME` or a `local.properties` file in the
project root (this file is git-ignored):

```properties
sdk.dir=/path/to/Android/Sdk
```

Build the debug APK:

```sh
./gradlew assembleDebug
```

Enable USB debugging on the phone, connect it, and install:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Run the unit tests (JVM, no device needed):

```sh
./gradlew testDebugUnitTest
```

## First run

1. Create an API key in the Vultr console under **Account › API**. Vultr API keys have an
   access-control list of allowed IP subnets. Your phone's IP changes between mobile data and
   Wi-Fi, so either allow those ranges or accept that requests fail with 401 when it is not
   allowed.
2. Open the app, paste the key and tap **Save key**.
3. Fill in region, plan (defaults to `vcg-a16-6c-60g-16vram`), instance label and the optional
   fields, choose a snapshot (or leave it on *newest complete*), then tap **Save settings**.
4. **Dry-run mode is on by default.** While it is on, any request that would change something
   on Vultr is logged on the Settings screen (and to Logcat with tag `GpuCtlDryRun`) instead of
   being sent. Read-only requests are still sent so the app shows real data. Turn it off only
   after checking the logged requests.

## Security

- The API key is encrypted with AES-256-GCM using a non-exportable key in the Android
  Keystore. Only the IV and ciphertext are stored, in private SharedPreferences. The key is
  never shown again after saving, never logged, and not kept in saved instance state.
- Backups are disabled (`allowBackup="false"`, `fullBackupContent="false"`, and data
  extraction rules that exclude everything from cloud backup and device-to-device transfer).
- HTTPS only: the network security config forbids cleartext and trusts system CAs only, and
  the HTTP client is restricted to TLS connection specs.
- There is no API key in the source. `local.properties` and other secret-like files are
  git-ignored.

## Project layout

```
app/src/main/java/dev/gpuctl/app/
  vultr/   Vultr API client and models (pure Kotlin, unit-tested with MockWebServer)
  data/    Keystore key storage, settings, validation, snapshot selection, repository
  ui/      Compose screens and view models
```
