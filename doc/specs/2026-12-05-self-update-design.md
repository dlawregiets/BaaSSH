# Self-update from GitHub Releases — design

Approach A from the design conversation: the app checks, downloads, verifies,
and installs its own release APK. On a new branch `feat/self-update`.

Size: a small change (one new module, one manifest permission, one settings
row). Not a project.

## Intent and why

Releases are published only on GitHub. Users install an APK by hand and have no
way to learn that a newer one exists, so they stay on old builds. The app
should find the newest published release and install it in one flow.

## Goals

- Tell the user that a newer version exists, and which one.
- Download the release APK from GitHub over HTTPS, verify its SHA-256 against
  the digest GitHub reports, and install it with the system installer.
- One entry point: Settings → About.
- No new runtime dependency.

## Non-goals

- Play Store, F-Droid, or any update channel other than GitHub Releases.
- Background or periodic checks, notifications, auto-download, auto-install.
- Delta/patched updates, resume of an interrupted download, channels
  (beta/stable), downgrade.
- Updating the dev build. It has a different application id and signing key.

## Anti-goals

- Installing bytes whose hash does not match the digest from the API.
- Installing a version that is not newer than the running one.
- Telling the user "up to date" when the check silently failed.

## Constraints

- `minSdk 28`, `targetSdk 36`. Installing a package needs
  `REQUEST_INSTALL_PACKAGES` in the manifest and a one-time user grant of
  "install unknown apps" for this app (`PackageManager.canRequestPackageInstalls()`,
  corrected through `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`).
- Android shows its own confirmation dialog for a self-update. It cannot be
  skipped by a sideloaded app. Updates install only over the same signing key,
  which `release.yml` already uses.
- `GET https://api.github.com/repos/dlawregiets/BaaSSH/releases/latest` is
  unauthenticated (public repo, 60 requests/hour per IP) and returns the newest
  **published** release. Drafts are invisible, which is what we want.
- Each asset carries `digest: "sha256:<hex>"` (verified on the live v0.6.45
  release). Older releases may lack it; such a release is not installable by
  this feature.
- Asset names are not stable: v0.6.45 published `baassh-0.6.45-45.apk`, the
  current workflow writes `baassh-<version>.apk`. Select by the `.apk` suffix.
- The release is draft until a human publishes it, so the check never sees a
  half-built release.
- Installing kills the process, so live SSH sessions end. The UI must say so
  before the install starts.
- No JSON library is on the classpath. `org.json` ships with Android.
  `testOptions.unitTests.isReturnDefaultValues` makes it useless on the JVM, so
  the new module adds a **test-scope** `org.json:json` dependency to unit-test
  the parser.

## Approaches considered

1. **A — in-app check, download, install.** ~400 lines in one new `core:update`
   module plus a settings row. Needs the install permission, a merged manifest
   receiver, and a manual test on a real device.
2. **B — check only, open the release page.** ~80 lines, no new permission, but
   the user still downloads and installs by hand. Rejected: the user asked for
   downloading and installing.
3. **C — a third-party updater library.** Rejected: a dependency for ~400 lines
   of code the project can own, with less control over the digest check.

## Design

**New module `core:update`** (`com.dlawregiets.baassh.core.update`), wired in
`app/AppContainer.kt` the same way the other core modules are.

- `Release.kt` — `data class Update(versionName, versionCode, downloadUrl, size,
  sha256)` and a pure `parseRelease(json, currentVersionCode): Update?` that
  accepts `tag_name` matching `^v(\d+)\.(\d+)\.(\d+)$`, takes the single asset
  whose name ends in `.apk`, and returns `null` when it is not newer. The
  `versionCode` formula is `major*1_000_000 + minor*1_000 + patch`, the same one
  `app/build.gradle.kts` uses; a comment points at it.
- `UpdateChecker.kt` — `suspend fun check(currentVersionCode): Update?` using
  `HttpURLConnection` on `Dispatchers.IO`, with an explicit `User-Agent` and
  `Accept: application/vnd.github+json`. Only `https://api.github.com` is used;
  cleartext is already disabled app-wide.
- `ApkInstaller.kt` — creates a `PackageInstaller` session with
  `MODE_FULL_INSTALL`, streams the response into `session.openWrite` while
  computing SHA-256, then either `session.commit(pendingIntent)` or, on a
  mismatch or a size other than the one the API reported, `session.abandon()`
  and a failure. Nothing touches the file system, so no asset name ever becomes
  a path. Refuse assets over 100 MB and any `digest` that is not `sha256:`.
- `InstallResultReceiver.kt` — reads `PackageInstaller.EXTRA_STATUS` and reports
  success or a message; declared in the **app** manifest with
  `android:exported="false"` (library manifests merge, but this project keeps
  all components in the app manifest).
- `UpdateController.kt` — holds the UI state: `Idle`, `Checking`, `UpToDate`,
  `Available(version)`, `NeedsPermission`, `Downloading(percent)`,
  `Installing`, `Failed(message)`.

**UI**: one row in the existing About card in `SettingsScreen`, next to
"Open source licenses", showing the state and a "Check" / "Install" action. The
row is not rendered in debug builds; the app passes nothing and the wiring is
`if (!BuildConfig.DEBUG)`.

**Trigger, my call**: the button only. No check on launch — it costs a network
call on every cold start, needs a dismissible banner, and nobody asked for it.

**Failure copy**: a failed check and "no newer release" are separate states, so
a network error can never read as up to date.

## Left to the builder

- Exact strings, row icon, and progress rendering.
- Whether `UpdateController` lives in `core:update` or in the app's wiring;
  whichever keeps `SettingsScreen` free of `PackageInstaller`.
- Retry behavior after a failed download (a second tap starts over).

## Verification

- `./gradlew test` — new JVM tests in `:core:update`: tag parsing, bad tags,
  no `.apk` asset, missing digest, older/equal/newer comparison, size limit.
- `./gradlew :app:assembleRelease` with the signing variables set, plus the
  manual checklist: install published v0.6.45, check (expect "up to date"),
  install a release-signed copy minus one version, check, download, grant the
  install permission, install, confirm the version text and that hosts and keys
  survived.
- The release workflow needs no change: the digest is computed by GitHub.
