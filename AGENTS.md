# AGENTS.md

## Architecture

Sideline Radio (`app.sideline.radio`), an Android app for college sports radio. Each module depends only on those below it, and detekt's `ForbiddenPackage` (`config/detekt/detekt.yml`) holds the boundaries:

- `:baselineprofile`: drives `:app` on a phone to write its baseline and startup profiles and to measure them; nothing depends on it.
- `:app`: `SidelineApp` and `MainActivity`, plus the debug-only receivers in `src/debug`.
- `:ui`: the Compose screens and the home screen widget; no media stack or DataStore.
- `:platform-android`: HTTP, playback, storage, alarms, the score socket, Android's installer and the `AppGraph` interface; no UI.
- `:core`: plain Kotlin (state, rules, the API and the score feed); no Android, OkHttp or Coil.

`:detekt-rules` holds the project's `sideline` detekt rules.

All wiring is in the composition root: `SidelineApp` (which implements `AppGraph`; the libraries reach it as `application as AppGraph`), `CoreWiring` in `:core` (tests build it with fakes at its edges), and `:ui`'s `AppShell.kt` and `*Entries.kt` files. Outside these files and the tests, detekt's `ConstructionOutsideRoot` reports building a project class that takes a scope, dispatcher, clock, `Context` or file.

## Versioning & Releases

- **Single source of truth:** Annotated `vX.Y.Z` Git tags drive versioning via `GitDescribeValueSource` in `app/build.gradle.kts`. Do **not** create `version.properties` or version-bump commits.
- **Computed values:**
  - `versionCode` = `major * 1_000_000 + minor * 1_000 + patch` (`minor` and `patch` must stay in `0..999`; e.g., `v0.2.4` -> `2004`).
  - `versionName` = `"X.Y.Z"` on a clean exact `vX.Y.Z` tag; `"X.Y.Z-<ahead>-g<sha>[-dirty]"` (or `"X.Y.Z-dirty"`) on untagged/dirty dev builds.
  - With no `vX.Y.Z` tag in reach (a shallow clone, a source download): `versionName` = `"0.0.0-dev"`, `versionCode` = `1`.
- **Build types & signing:**
  - `debug`: debug-signed, includes `src/debug` test receivers.
  - `release`: compiled release build **signed with the debug key** so `:app:installRelease` upgrades over `debug` installs on the owner's phone without wiping data.
  - `share`: `release` signed with the owner's private key from `signing/keystore.properties` (gitignored). **Never read, log, or modify anything in `signing/`.**
  - `:app:dist`: packages `share` into `dist/SidelineRadio-<versionName>.apk` alongside its R8 mapping file `dist/SidelineRadio-<versionName>.mapping.txt` (gitignored). Fails if `HEAD` is untagged, the working tree is dirty, or the target APK already exists.
- **What installed copies read of a release is a contract:** every copy signed with the owner's key updates itself from it (`Updating` in `:core`). It reads the tag, which has to be exactly `vX.Y.Z`; the size and the SHA-256 digest GitHub's API gives for the one file named `SidelineRadio-X.Y.Z.apk`, at most 64 MiB (`MOST_APK_BYTES`); and in the APK the package name, the signing key and the version code, which it computes from the tag as above. A release that breaks this for the copies already out leaves them its release page, or is refused by them.
- **Cutting a release (requires a clean working tree and new commits since the last `vX.Y.Z` tag):**
  ```powershell
  .\release.ps1               # next patch (e.g. v0.2.3 -> v0.2.4)
  .\release.ps1 minor         # next minor (v0.3.0)
  .\release.ps1 major         # next major (v1.0.0)
  .\release.ps1 X.Y.Z         # explicit semver
  .\release.ps1 -NoInstall    # skip :app:installRelease on connected phone
  .\release.ps1 -DryRun       # preview the next tag without tagging, building or pushing
  ```
  `release.ps1` creates the annotated `vX.Y.Z` tag, runs `:app:testDebugUnitTest :platform-android:testDebugUnitTest :ui:testDebugUnitTest :core:test :app:assembleRelease`, then pushes the current branch to `origin`, which the pre-push hook may check, and then the tag in a push of its own: pushed in the same push as the branch, the tag started no workflow run (2026-12-15). It deletes the local tag again if anything fails. Then it installs `release` on a connected `adb` device unless `-NoInstall` is set.
- **Publishing:** a pushed `v*` tag runs `.github/workflows/release.yml` on GitHub Actions, in two jobs. `build` runs the unit tests and `:app:assembleRelease` with no secret, since every Gradle plugin and library runs there. `publish` signs that APK with the Android SDK's `apksigner` and runs nothing from the repository. It alone is in the `release` environment, which only `v*` tags can use and whose secrets hold the key: `SIGNING_KEYSTORE_BASE64` (the key file in Base64), `SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD` and `SIGNING_KEY_PASSWORD`. It puts the signing certificate's SHA-256 digest in the job summary, attests the APK's build provenance (check with `gh attestation verify <apk> -R ProductOfAmerica/sideline-radio`), and publishes a GitHub release with the APK and its mapping file. Actions are pinned to a commit SHA, with the version in a comment.

## Linting

Kotlin is checked by ktlint (`intellij_idea` style, set in `.editorconfig`) and detekt (`config/detekt/detekt.yml`, which also configures the project's own `sideline` rules from the `detekt-rules` module).

- **Commands:** check with `./gradlew ktlintCheck` and `./gradlew --no-daemon :app:detektDebug :app:detektDebugUnitTest :baselineprofile:detektNonMinifiedRelease :platform-android:detektDebug :platform-android:detektDebugUnitTest :platform-android:detektDebugTestFixtures :ui:detektDebug :ui:detektDebugUnitTest :core:detektMain :core:detektTest :core:detektTestFixtures :detekt-rules:detektMain :detekt-rules:detektTest`; fix formatting with `./gradlew ktlintFormat`; test the rules with `./gradlew :detekt-rules:test`; the unit tests are `./gradlew :app:testDebugUnitTest :platform-android:testDebugUnitTest :ui:testDebugUnitTest :core:test`.
- **Hook:** install once per clone with `git config core.hooksPath .githooks` (this clone has it). A commit runs no check, so a branch that is never pushed is never checked. `pre-push` runs ktlint on every file and detekt on every module as a whole when the commits pushed add, change or delete Kotlin or a Gradle build script, or change `.editorconfig`, `gradle/libs.versions.toml`, or detekt's configuration or rules. A push of a tag, or one that deletes a branch, runs nothing.
- **What the checks read:** the files on disk, untracked `.kt` files included, which the hook lists. So a push that needs the checks is refused before they run unless the commit pushed is the one checked out and no tracked file has an uncommitted change: commit or stash, or check the branch out, and push again.
- **During a push's checks:** run no other Gradle build, and do not commit or edit tracked files in the same worktree; the hook removes ktlint's last findings before its own run and stops the push if the commit checked out or a tracked file changes.
- **Push timeout:** a push that runs the checks takes about 70 s, and up to 100 s from a clean build (the same Gradle run, timed at a commit on 2026-12-08). Give `git push` a timeout of at least 300000 ms.
- **`--no-daemon` for detekt:** detekt keeps the jars it analyzed open until its JVM exits, and on Windows an open `classes.jar` stops the next build from rewriting it. A daemon can also keep running an older build of the `sideline` rules (see https://detekt.dev/docs/introduction/extensions/, "Pitfalls").
- **Stale ktlint errors:** after files are deleted, `ktlintCheck` can keep reporting them; run `./gradlew ktlintCheck --rerun-tasks`, which reruns only ktlint's tasks. The hook's runs are not affected.
- **`:core` stays free of the JVM's time, concurrent, zip and Base64 classes:** the `sideline` rule `ForbiddenJvmApi` reports `java.time`, `java.util.concurrent`, `java.util.zip` and `java.util.Base64` in `:core`'s main sources (`config/detekt/detekt.yml`); use `kotlin.time`, kotlinx-datetime, `kotlin.io.encoding.Base64` and the helpers in `app.sideline.radio.sync`. `java.io` and `java.net` are allowed there.
- **Suppressions:** each `@Suppress` has a one-line comment above it giving the reason.
- **detekt is pinned to `2.0.0-alpha.7`:** the stable 1.23.8 has no type-aware tasks with this AGP setup, and its plain task fails on JDK 25 (`Invalid value (25) passed to --jvm-target`), measured 2026-12-07.
- **Worktrees:** `.worktreeinclude` copies `local.properties` (the SDK path) into worktrees Claude Code creates; without it Gradle, and so the hook, cannot run there.

## Code standards

detekt enforces what a rule can check (`config/detekt/detekt.yml`). The rest is judgment; apply it to the code you change:

- A name that is hard to choose is a reason to rethink the design, not to pick a vaguer name.
- A missing value is null, not 0, -1 or an empty string.
- Prefer a rename, an extracted function or a type (nullable, sealed, `Duration`, a value class) to a comment. A comment says why: a performance reason or the source of an algorithm. Update or delete the comments near code you change.
- Public declarations have KDoc saying what they represent and how to use them. A `:core` port's KDoc also states its threading, cancellation, states and failures.
- The top function reads as an outline of steps; each extracted function does one thing. Code that computes is pure, with I/O and mutation at the edges, unless mutation is simpler.
- Functions that differ by one condition become one function that takes a lambda.
- A new interface or shared parent needs a one-sentence benefit; removing one duplicate line is not one. Add an interface when the implementation is chosen away from where it is used; keep a one-implementation interface that tests need as a seam. Prefer a little duplication to a parent that only shares constructor parameters.
- A format that will be retired is its own class, so removing it is deleting a file.
- Reuse by passing an object in, not by extending it; data and the operations on it are separate types.
- Code that branches per backend, with nullable parameters only some branches use, becomes one interface with an implementation per backend, each taking its own non-null configuration, chosen at startup or by a factory.
- Collaborators arrive through the constructor. Where Android or a library creates the object (a service, a receiver, a Coil factory), suppress `ConstructionOutsideRoot` with the reason.
- Tests fake the seams (the clock, the stores, the network); integration tests wire real parts and fake only the outer boundary. Wanting to test a private function means extracting it.
- Times are `Duration` and `Instant` in code, and become numbers only at the Media3, Android, storage and wire edges.
- A rename or type change keeps what is stored or sent readable: DataStore keys, the snapshot and history JSON, saved navigation routes and Fastcast payloads keep their names and formats.

## Testing on a device

- Test on the phone attached over `adb`, not on an emulator. It is strictly for development: install, replace, clear data or uninstall on it freely.
- Install a debug build with `./gradlew :app:installDebug`.
- Release and share builds carry the baseline and startup profiles in `app/src/main/generated/baselineProfiles`. Regenerate them with `./gradlew :app:generateBaselineProfile` and commit the result; `./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest` measures with and without the baseline profile compiled. Both drive the phone, which needs network and plays a replay at its media volume, and both uninstall the app afterwards.
- Debug builds add broadcast receivers that only adb can reach (`app/src/debug`); each one's KDoc gives its `adb shell am broadcast` command and logcat tag. The Python scripts in `tools/` serve test streams and capture live data (scores, Fastcast, ad breaks, stream channel levels, how far a score runs ahead of its stream's audio, the app's store files); each docstring gives its usage.
- The phone reaches a server on the development PC at `http://localhost:<port>` after `adb reverse tcp:<port> tcp:<port>`. Debug builds allow plain HTTP only to `localhost` and the emulator's `10.0.2.2`, which `DebugPlayReceiver`'s example uses.
