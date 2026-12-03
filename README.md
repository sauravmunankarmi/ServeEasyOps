# ServeEasy Ops

ServeEasy Ops is an Android app for managing bookings, tracking visits on a map, and sharing staff locations. The booking screens are built with Kotlin and Jetpack Compose. The service catalogue is a Flutter module embedded in the Android app.

## Development environment

| Tool | Project version |
| --- | --- |
| Android Studio | Build `AI-262.10968.63.2622.17032966` |
| JDK for Gradle | Eclipse Temurin 25.0.3 |
| Gradle | 9.6.0, provided by the project wrapper |
| Android Gradle Plugin | 9.5.3 |
| Android SDK | Compile and target API 37, minimum API 26 |
| Flutter / Dart | Flutter 3.50.1 stable / Dart 3.14.0 |

Gradle runs on JDK 25. The Android app compiles to Java 17 bytecode.

## Set up on Windows

1. Open the repository root in Android Studio. In **SDK Manager**, install Android SDK Platform 37, Android SDK Platform-Tools, and Android SDK Command-line Tools. Use an API 26 or newer device to run the app. For Maps and Firebase Cloud Messaging, use a device or emulator with Google Play services.
2. Select JDK 25 under **Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK**. Set `JAVA_HOME` to the same JDK for command-line builds.
3. Add the Flutter SDK’s `bin` directory to your Windows `PATH`. From PowerShell, run `flutter doctor -v` and resolve any Android toolchain issues it reports. Run `flutter doctor --android-licenses` if licenses are outstanding.
4. From the repository root, build the Flutter archives. The Android host resolves them from the local Maven repository generated under `service_catalogue/build/host/outputs/repo/`. Repeat this step after changing the Dart module.

```powershell
Push-Location service_catalogue
flutter pub get
flutter build aar --no-profile
Pop-Location
.\gradlew.bat --version
```

## Build and run

Choose **mockDebug** for a local run. Its HTTP API and WebSocket server run inside the app. To use staging, set the staging flavor’s `BASE_URL` in `app/build.gradle.kts` to a reachable HTTPS endpoint ending in `/`. The checked-in value, `https://staging.example.com/`, is a placeholder.

Run the command for the desired variant from the repository root. APKs are written under `app/build/outputs/apk/`.

| Variant | Application ID | PowerShell command |
| --- | --- | --- |
| Mock debug | `com.android.serveeasyops.mock` | `.\gradlew.bat :app:assembleMockDebug` |
| Staging debug | `com.android.serveeasyops.staging` | `.\gradlew.bat :app:assembleStagingDebug` |
| Mock release | `com.android.serveeasyops.mock` | `.\gradlew.bat :app:assembleMockRelease` |
| Staging release | `com.android.serveeasyops.staging` | `.\gradlew.bat :app:assembleStagingRelease` |

To install the mock app on a connected device, run `.\gradlew.bat :app:installMockDebug`, then open **ServeEasy Ops**. Sign in with one of the mock accounts below.

| Role | Email | Password |
| --- | --- | --- |
| ADMIN | `admin@example.test` | `MockPass123!` |
| STAFF | `staff1@example.test` | `MockPass123!` |
| STAFF | `staff2@example.test` | `MockPass123!` |
| STAFF (empty schedule) | `staff3@example.test` | `MockPass123!` |

Staff 1 and Staff 2 have visits on December 2–5, 2026, in Kathmandu time. Admin can see both schedules. To install the demo dataset, run `.\gradlew.bat :app:installMockDebug -PmockBookingDataset=pitch`. The demo's **Today** screen is fixed to December 2. To see later dates, open **All bookings** and set the date range.

### Build a debug APK with a local keystore

To use a custom certificate for the reviewer APK, add these four entries to the root `local.properties` alongside your existing SDK and Maps settings. Use your actual keystore path, alias and passwords. Use forward slashes in Windows paths, omit quotes, and escape any literal backslash in a password as `\\`.

```properties
MOCK_DEBUG_STORE_FILE=C:/Users/your-name/keystores/serveeasyops-demo.jks
MOCK_DEBUG_STORE_PASSWORD=your_keystore_password
MOCK_DEBUG_KEY_ALIAS=serveeasyops-demo
MOCK_DEBUG_KEY_PASSWORD=your_key_password
```

Keep the keystore outside the repository and the passwords in the ignored `local.properties`. Both `mockDebug` and `stagingDebug` use this config when supplied. Leave all four entries unset to use Android's default debug keystore. Gradle reports missing keys if the configuration is incomplete.

With the mock Firebase client configuration in place, build the FCM-enabled pitch APK and inspect its signing configuration.

```powershell
.\gradlew.bat :app:assembleMockDebug -PenableFcm=true -PmockBookingDataset=pitch
.\gradlew.bat :app:signingReport
```

The APK is written to `app/build/outputs/apk/mock/debug/app-mock-debug.apk`. Check the `mockDebug` entry for the expected keystore, alias and certificate fingerprints. Use its SHA-1 for the Maps key restriction. A certificate change requires a fresh installation if the same package is already installed with a different signer. Uninstalling the old APK clears its local data.

### Build a signed staging App Bundle

In Android Studio, select **Build > Generate Signed Bundle / APK**, choose **Android App Bundle** and select the `app` module. Enter the upload keystore and alias, then select **stagingRelease** and build. The wizard displays the output directory.

For a command-line build, configure the release build type’s Gradle signing configuration with your local upload keystore, alias and passwords. Run `.\gradlew.bat :app:bundleStagingRelease`. The expected output is `app/build/outputs/bundle/stagingRelease/app-staging-release.aab`.

## Configure Google Maps

1. Select a Google Cloud project with billing enabled. Enable **Maps SDK for Android** and create an API key.
2. Run `.\gradlew.bat :app:signingReport` and copy the SHA-1 fingerprint for the variant you will install.
3. In the key’s application restrictions, select **Android apps** and add the variant’s application ID from the table above together with its SHA-1. Under API restrictions, select **Maps SDK for Android**.
4. Add the following line to the root `local.properties`, alongside the existing SDK path. Replace the placeholder with your key, then rebuild and reinstall the app.

```properties
MAPS_API_KEY=your_android_maps_key
```

## Connect a Firebase project

Firebase is optional for local booking and catalogue development. Enable it when testing push notifications, crash reporting, or analytics.

1. In Firebase Console, create or select a project. Enable Google Analytics if you plan to inspect Analytics events.
2. Add an **Android app** using the exact application ID you intend to run. If you use both mock and staging, register each ID in the same Firebase project.
3. Download each registration’s `google-services.json`. For debug builds, place the matching file at `app/src/mockDebug/google-services.json` or `app/src/stagingDebug/google-services.json`. To use one registration for both build types of a flavor, place it at `app/src/mock/google-services.json` or `app/src/staging/google-services.json`. The repository ignores these files and `local.properties`.
4. Build with the desired Gradle properties. `-PenableFcm=true` enables Cloud Messaging. `-PenableTelemetry=true` enables Crashlytics and Analytics. To install a mock debug build with both enabled, run:

```powershell
.\gradlew.bat :app:installMockDebug -PenableFcm=true -PenableTelemetry=true
```

For push testing, enable the **Firebase Cloud Messaging API** in the same Google Cloud project. Sign in on the test device and open **Schedule > More options > Booking alerts** to enable notifications and copy its FCM registration token. Use an authorized backend or test sender in that project to send a data message for a booking event the signed-in account can access. Check that tapping the notification opens the matching booking.

## Run the tests

```powershell
.\gradlew.bat :app:testMockDebugUnitTest :app:testStagingDebugUnitTest
.\gradlew.bat :app:connectedMockDebugAndroidTest
Push-Location service_catalogue
flutter analyze
flutter test
Pop-Location
```

The connected Android tests require a running emulator or an attached device.
