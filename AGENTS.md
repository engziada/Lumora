## What this is

Lumora is a Java Android TV launcher for Fire TV (`com.firestick.aura.launcher`). `README.md` covers features, build, CI and the project layout; `CHANGELOG.md` carries release notes; `plan.md` the enhancement plan.

## Stack

- **Java 17**, Android Gradle Plugin 8.4.2, Gradle 8.13 wrapper. `compileSdk 34`, `targetSdk 34`, `minSdk 26`.
- **Libraries:** AndroidX AppCompat, Material, RecyclerView, Leanback; Media3 for embedded IPTV playback.
- **TMDB:** the key is compiled into `BuildConfig.TMDB_KEY`; CI passes the repository secret, and a local build can set `TMDB_API_KEY` or put `tmdb.api.key` in `local.properties`.

## Entry points

- `app/src/main/java/` — application sources; `app/build.gradle` — version, signing, TMDB key.
- `.github/workflows/android-build.yml` — the release pipeline.
- `tools/publish-release.ps1` — local publishing when CI cannot publish.
- `plan.md` and `CHANGELOG.md` — what is planned and what shipped.

## Run

- `.\gradlew.bat assembleDebug` builds the debug APK; it installs as "Lumora Preview Test" with the `.localtest` application id suffix.
- Use JDK 21. Gradle 8.13 does not run on JDK 25.

## Test

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

## Deploy

A push to `main` is a release. CI (`.github/workflows/android-build.yml`) builds the signed APK and publishes the GitHub release `build-<versionCode>` with `update.json`, the feed installed launchers update from. Version code = 1100 + CI run number.

1. Before pushing a release, bump `versionName` in `app/build.gradle` and the version in the README title, and add a new top `## <version>` section to `CHANGELOG.md`. That section becomes the release notes and the in-app update notes. Keep it under 1200 characters; the app truncates longer notes.
2. Push to `main` without `[skip ci]`. Put `[skip ci]` in the message only for commits that must not be released: they run no CI and get no run number.
3. Wait for the commit's CI run: `gh run list --repo engziada/Lumora --workflow android-build.yml --limit 3`. If it succeeded, the release is out. If tests or lint failed, fix the code and push again.
4. If the run failed without publishing (for example GitHub Actions is unavailable), publish locally with `tools/publish-release.ps1`. It uses the failed run's number for the version code.
   1. Run the dry run: `pwsh -NoProfile -File tools/publish-release.ps1`.
   2. Show the user the summary (tag, version, APK size, SHA-256, signer) and ask them to confirm.
   3. Only after the user confirms, run `pwsh -NoProfile -File tools/publish-release.ps1 -SkipChecks -Publish`.
5. Never re-run a CI run that was published locally. It would build the same version code and fail on the existing tag.

## Conventions

- **Signing secrets:** the release keystore is `$HOME\lumora-release.jks`. The script reads its password from the DPAPI-encrypted file `$HOME\lumora-ks.sec`.
- Never ask for the keystore password in chat. Never print, log, store or commit it.
- If `lumora-ks.sec` is missing, ask the user to create it in their own terminal with the command in the script help (`Get-Help .\tools\publish-release.ps1 -Full`).
- Keep the launcher free of analytics SDKs and trackers.
- Never commit a TMDB key.

## Current state

- v5.9.9 (`versionName` in `app/build.gradle`). Last commit 2026-12-18 `Release Lumora 5.9.9 with data usage, bounded IPTV previews and Movies navigation fixes`.
- December 2026: IPTV known playlists (5.9.3), web-player sound fix (5.9.2), remote works everywhere (5.9.1), more 18+ shelf sources (5.9.0), TMDB age ratings and score badges (5.8.2).
- `plan.md` records the 5.5.1 IPTV catalog work as complete with its validation counts.

## Pointers

`README.md`; `CHANGELOG.md`; `plan.md`; `docs/`; `distribute.md` (distribution options — its "current version" line is stale, trust `app/build.gradle`); `tools/publish-release.ps1`.
