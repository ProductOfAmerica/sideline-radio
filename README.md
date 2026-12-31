<div align="center">

<picture>
  <source media="(prefers-color-scheme: light)" srcset=".github/assets/banner-light.png">
  <img src=".github/assets/banner-dark.png" width="100%" alt="Sideline Radio: college sports radio for Android">
</picture>

<br>

Listen to college sports on the radio: live games, replays and podcasts, with live scores.

[![Latest version](https://img.shields.io/github/v/tag/ProductOfAmerica/sideline-radio?sort=semver&label=version&labelColor=161616&color=3CCF73)](https://github.com/ProductOfAmerica/sideline-radio/releases)
[![Android 8.0 and later](https://img.shields.io/badge/Android-8.0%2B-3CCF73?logo=android&logoColor=white&labelColor=161616)](#download)
[![License: PolyForm Noncommercial 1.0.0](https://img.shields.io/badge/license-PolyForm%20Noncommercial-3CCF73?labelColor=161616)](LICENSE.md)

<br>

**[Download](#download)** · **[Features](#features)** · **[Architecture](#architecture)** · **[Building](#building)** · **[License](#license)**

<br>

<img src=".github/assets/screen-live.webp" width="24%" alt="Live: today's broadcasts, with your teams first">
<img src=".github/assets/screen-game.webp" width="24%" alt="A game: where it's played and where to watch it">
<img src=".github/assets/screen-player.webp" width="24%" alt="The player, with a game's replay">
<img src=".github/assets/screen-drive.webp" width="24%" alt="Drive mode">

</div>

## Download

<a href="https://github.com/ProductOfAmerica/sideline-radio/releases/latest"><img src=".github/assets/button-apk.png" height="52" alt="Download the APK"></a>&nbsp;&nbsp;<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.sideline.radio%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FProductOfAmerica%2Fsideline-radio%22%2C%22author%22%3A%22ProductOfAmerica%22%2C%22name%22%3A%22Sideline%20Radio%22%7D"><img src=".github/assets/button-obtainium.png" height="52" alt="Get it on Obtainium"></a>

Runs on Android 8.0 (API 26) and later. The app tells you when there's a new version, and updates itself from its Settings. [Obtainium](https://github.com/ImranR98/Obtainium) can install it straight from this repository's releases too.

## Android Auto

Android Auto hides apps that did not come from a store until you allow them:

1. Open Android Auto's settings on your phone.
2. Near the bottom, tap **Version**, then keep tapping it until you are asked to allow developer settings. Accept.
3. In the menu at the top, open **Developer settings** and turn on **Unknown sources**.
4. Connect the phone to your car again.

The app's Settings shows the same steps under **Android Auto**.

## Features

<table>
<tr>
<td width="50%" valign="top">
<img src=".github/assets/icons/radio.svg" width="28" height="28" alt=""><br>
<b>Live and upcoming</b><br>
Today's and upcoming broadcasts, filtered by sport.
</td>
<td width="50%" valign="top">
<img src=".github/assets/icons/mic.svg" width="28" height="28" alt=""><br>
<b>Choose a crew</b><br>
All of a game's broadcasts together, to choose the call you hear.
</td>
</tr>
<tr>
<td valign="top">
<img src=".github/assets/icons/scoreboard.svg" width="28" height="28" alt=""><br>
<b>Live scores</b><br>
In the player, on a home screen widget with today's broadcasts, and in the notification of the game you are listening to.
</td>
<td valign="top">
<img src=".github/assets/icons/star.svg" width="28" height="28" alt=""><br>
<b>Your teams</b><br>
Your teams come first, with reminders before their games.
</td>
</tr>
<tr>
<td valign="top">
<img src=".github/assets/icons/replay.svg" width="28" height="28" alt=""><br>
<b>Replays</b><br>
A page for each school, with its replays.
</td>
<td valign="top">
<img src=".github/assets/icons/search.svg" width="28" height="28" alt=""><br>
<b>Podcasts and search</b><br>
Podcasts, and search across schools, broadcasts and episodes.
</td>
</tr>
<tr>
<td valign="top">
<img src=".github/assets/icons/headphones.svg" width="28" height="28" alt=""><br>
<b>Continue listening</b><br>
Unfinished replays and episodes pick up where you stopped, at the speed you like, with a sleep timer.
</td>
<td valign="top">
<img src=".github/assets/icons/car.svg" width="28" height="28" alt=""><br>
<b>Drive mode</b><br>
Large controls, opened by hand or when the Bluetooth output you marked as your car connects.
</td>
</tr>
</table>

## Architecture

Four Gradle modules, each depending only on the ones below it:

```mermaid
flowchart LR
    app["<b>app</b><br>the application, wiring<br>the modules together"]
    ui["<b>ui</b><br>Jetpack Compose screens<br>and the widget"]
    platform["<b>platform-android</b><br>HTTP, playback, storage,<br>alarms, the score socket,<br>Android's installer"]
    core["<b>core</b><br>plain Kotlin: state and<br>rules, API, score feed"]
    app --> ui --> platform --> core
```

A fifth, `detekt-rules`, holds the project's own [detekt](https://detekt.dev) rules, and a sixth, `baselineprofile`, writes and measures the app's baseline profiles.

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

## License

> [!NOTE]
> Sideline Radio is under the [PolyForm Noncommercial License 1.0.0](LICENSE.md): you may use, change and share it for any noncommercial purpose.

The bundled DM Sans font is under the SIL Open Font License 1.1 ([docs/licenses/DMSans-OFL.txt](docs/licenses/DMSans-OFL.txt)).

<br>

<p align="center"><img src=".github/assets/icon.svg" width="48" height="48" alt="Sideline Radio's icon"></p>
