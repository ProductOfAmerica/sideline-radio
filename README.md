# Sideline Radio

An Android app for listening to college sports on the radio: live games, replays and podcasts, with live scores.

## Features

- Today's and upcoming broadcasts, filtered by sport, with your teams first
- All of a game's broadcasts together, to choose a crew
- Live scores in the player and the widget
- A page for each school, with its replays
- Podcasts, and search across schools, broadcasts and episodes
- Continue listening: unfinished replays and episodes pick up where you stopped
- Reminders before your teams' games
- A home screen widget with today's broadcasts
- Drive mode: large controls, opened by hand or when the Bluetooth output you marked as your car connects

Runs on Android 8.0 (API 26) and later.

## Building

Open the project in Android Studio, or install a debug build on a connected device from a terminal:

```sh
./gradlew :app:installDebug
```

The Gradle daemon runs on JDK 25 (`gradle/gradle-daemon-jvm.properties`). The app's version comes from the latest `vX.Y.Z` Git tag, so a build without the tags, from a source download for instance, is versioned `0.0.0-dev`.

Run the unit tests with:

```sh
./gradlew :app:testDebugUnitTest :platform-android:testDebugUnitTest :ui:testDebugUnitTest :core:test
```

Versioning, release builds, lint and the pre-push hook are described in [AGENTS.md](AGENTS.md).

## Modules

- `core`: plain Kotlin with no Android dependency: the app's state and rules, the API's requests and models, the score feed
- `platform-android`: the Android side: HTTP, playback, storage, alarms and the score socket
- `ui`: the Jetpack Compose screens and the home screen widget
- `app`: the application and its activity, which wire the modules together
- `detekt-rules`: the project's own detekt rules

## License

[PolyForm Noncommercial 1.0.0](LICENSE.md): you may use, change and share Sideline Radio for any noncommercial purpose. The bundled DM Sans font is under the SIL Open Font License 1.1 ([docs/licenses/DMSans-OFL.txt](docs/licenses/DMSans-OFL.txt)).
