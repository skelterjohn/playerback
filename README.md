# PlayerBack

PlayerBack is an Android app project.

## Build

Open the project in Android Studio, or from the command line:

```powershell
.\gradlew.bat assembleDebug
```

## Release builds

Signed Play uploads require `keystore.properties` at the project root (see `keystore.properties.example`).

- `.\gradlew.bat bundleRelease` — signed AAB for Google Play (outputs copied to `app/release/`)
- `.\gradlew.bat assembleRelease` — release APK (unsigned without keystore, signed when configured)

## Tech stack

Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL.
