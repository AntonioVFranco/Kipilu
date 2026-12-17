# Building Kipilu 1.2

Kipilu is a single Android application in the root Gradle project. The application ID is `com.antoniovfranco.kipilu`, version code 9. The Kotlin namespace is `dev.engnotes` and the Gradle project name is `ENGNotes`. The app runs on Android 11 (API 30) or later.

## Prerequisites

- Use JDK 21 and set `JAVA_HOME` to its installation directory. The project's Java compatibility level is 17.
- Install Android SDK Platform 37 and Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK directory or configure `sdk.dir` in an untracked `local.properties`.
- Use the included Gradle 9.3.1 wrapper. The first run needs access to the Gradle distribution, Google Maven and Maven Central. Robolectric also downloads Android test runtimes on first use.

Run these commands from the directory containing `settings.gradle.kts`. On Windows, use `gradlew.bat` in place of `./gradlew`. If extraction removed the executable bit on Unix, run `chmod +x gradlew`.

## Tests and lint

The release variant needs the Gradle property below to expose its unit test task. The tests use synthetic data and run on the JVM with Robolectric. No attached device is required.

```sh
./gradlew -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false testReleaseUnitTest lintRelease
```

Open `build/reports/tests/testReleaseUnitTest/index.html` for test results and `build/reports/lint-results-release.html` for lint findings.

## Unsigned release APK

```sh
./gradlew clean assembleRelease
```

The output is `build/outputs/apk/release/ENGNotes-release-unsigned.apk`. Running `clean` removes prior build outputs, including reports. Save any reports you need before cleaning.

The release build has no signing configuration. An unsigned APK cannot be installed directly. A local build can differ in bytes due to tooling, packaging or build environment. The source archive makes no guarantee of byte-for-byte reproducibility.
