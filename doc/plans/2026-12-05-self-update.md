# Self-update from GitHub Releases Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let a release install check GitHub for a newer release, download the APK over HTTPS, verify its SHA-256, and hand it to the system installer.

**Architecture:** One new `core:update` module holds the release parser, the HTTP check, the hash-checking download into a `PackageInstaller` session, and the state holder. `feature:settings` renders one About row through a `UpdateController?` parameter that the app passes only when `!BuildConfig.DEBUG`. No new runtime dependency.

**Tech Stack:** Kotlin, `HttpURLConnection`, `org.json` (Android framework; `org.json:json:20250517` test-scope only), `PackageInstaller`, Compose Material 3, JUnit 4, Ginkgo-free `./gradlew test`.

**Spec:** `doc/specs/2026-12-05-self-update-design.md`

## Global Constraints

- `minSdk 28`, `compileSdk 36`, JVM target 17.
- No new runtime dependency. `org.json` comes from Android; `org.json:json:20250517` is test-scope only.
- `versionCode` formula is `major * 1_000_000 + minor * 1_000 + patch`, the same one in `app/build.gradle.kts`. A comment in `Release.kt` points at it.
- Only `https://api.github.com/repos/dlawregiets/BaaSSH/releases/latest` in production code. The URL is a constructor parameter for tests only; never build a URL from release JSON except `browser_download_url`, which must start with `https://github.com/`.
- Install only when `digest` is `sha256:` + 64 hex characters, the asset is `> 0` and `<= 100 * 1024 * 1024` bytes, and the tag matches `^v(\d+)\.(\d+)\.(\d+)$`.
- Never write an asset name to the file system. Bytes go straight into the installer session.
- A failed check must never read as "up to date": only a parsed, older-or-equal release produces `UpToDate`.
- Commits: Conventional Commits (`feat:`, `test:`, `chore:`), one per task.
- JVM tests are JUnit 4 (`org.junit.Test`, `org.junit.Assert`), in `core/update/src/test/kotlin/`.

## Review Focus

1. A release whose `versionCode` equals the running one: the row must read "up to date", not offer an install that would fail with `INSTALL_FAILED_ALREADY_EXISTS`. Owner: Task 1.
2. A download that ends early or long: size mismatch must abandon the session and report a failure, never commit. Owner: Task 3.
3. A 500, 403, or offline check: must surface a failure, never "up to date". Owner: Task 2.
4. A release with no `digest`, or a `sha512:` one: must refuse to install, not install unverified. Owner: Task 1.
5. Install permission revoked between check and install: must land on `NeedsPermission` before any bytes are downloaded. Owner: Task 3; the check runs before the download, and the manual step 3 proves it on a device.

---

### Task 1: `core:update` module and release parsing

**Files:**
- Create: `core/update/build.gradle.kts`
- Modify: `settings.gradle.kts:22` (add `":core:update",` after `":core:data",`)
- Modify: `gradle/libs.versions.toml` (`[versions]` `orgJson = "20250517"`, `[libraries]` `org-json`)
- Create: `core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/Release.kt`
- Test: `core/update/src/test/kotlin/com/dlawregiets/baassh/core/update/ReleaseTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `data class Update(val versionName: String, val versionCode: Int, val downloadUrl: String, val sizeBytes: Long, val sha256: String)` in `com.dlawregiets.baassh.core.update`
  - `fun parseRelease(json: String, currentVersionCode: Int): Update?` — `null` means "no newer release", and it never throws on malformed input.
  - `fun versionCodeOf(tag: String): Int?`

- [ ] **Step 1: Create the module and wire it in**

`core/update/build.gradle.kts`:

```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.dlawregiets.baassh.core.update"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    // Android's org.json returns defaults in JVM tests; the real one keeps the parser testable.
    testImplementation(libs.org.json)
}
```

Add `orgJson = "20250517"` to `[versions]` and
`org-json = { group = "org.json", name = "json", version.ref = "orgJson" }` to `[libraries]`.

- [ ] **Step 2: Write the failing test**

`ReleaseTest.kt`:

```kotlin
package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val LATEST_RELEASE = """
{"tag_name":"v0.6.45","draft":false,"prerelease":false,"assets":[
 {"name":"baassh-0.6.45-45.apk","size":19785607,
  "digest":"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
  "browser_download_url":"https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk"}]}
"""

class ReleaseTest {
    @Test
    fun parsesNewerRelease() {
        val update = parseRelease(LATEST_RELEASE, currentVersionCode = 6044)!!
        assertEquals("0.6.45", update.versionName)
        assertEquals(6045, update.versionCode)
        assertEquals(19_785_607L, update.sizeBytes)
        assertEquals("0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef", update.sha256)
        assertEquals(
            "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk",
            update.downloadUrl,
        )
    }

    @Test
    fun returnsNullForSameOrOlderVersion() {
        assertNull(parseRelease(LATEST_RELEASE, currentVersionCode = 6045))
        assertNull(parseRelease(LATEST_RELEASE, currentVersionCode = 6046))
    }

    @Test
    fun returnsNullForNonReleaseTags() {
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "0.6.45"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "v0.7.0-beta1"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "v0.7"), 6044))
    }

    @Test
    fun returnsNullUnlessExactlyOneApkAsset() {
        assertNull(parseRelease(LATEST_RELEASE.replace(".apk", ".apk.sig"), 6044))
        // Two APKs are ambiguous: never guess which one to install.
        val two = LATEST_RELEASE.replace(
            """]}""",
            """,{"name":"other.apk","size":1,"digest":"sha256:${"0".repeat(64)}",
                 "browser_download_url":"https://github.com/x/other.apk"}]}""",
        )
        assertNull(parseRelease(two, 6044))
    }

    @Test
    fun returnsNullWithoutUsableDigest() {
        assertNull(parseRelease(LATEST_RELEASE.replace("sha256:0fa8", "sha512:0fa8"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("\"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef\"", "null"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("0fa8dc07", "0fa8dc0g"), 6044))
    }

    @Test
    fun returnsNullForOversizedOrEmptyAsset() {
        assertNull(parseRelease(LATEST_RELEASE.replace("19785607", "104857601"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("19785607", "0"), 6044))
    }

    @Test
    fun returnsNullForMalformedJson() {
        assertNull(parseRelease("not json", 6044))
        assertNull(parseRelease("""{"assets":[]}""", 6044))
    }

    @Test
    fun versionCodeMatchesTheBuildFormula() {
        assertEquals(6045, versionCodeOf("v0.6.45"))
        assertEquals(7_000_000, versionCodeOf("v7.0.0"))
        assertNull(versionCodeOf("v0.6"))
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `./gradlew :core:update:test --tests '*ReleaseTest*'`
Expected: FAIL — `Unresolved reference: parseRelease`.

- [ ] **Step 4: Implement `Release.kt`**

Parse with `org.json.JSONObject`, wrapped in `runCatching { }.getOrNull()` so malformed JSON returns `null`. `versionCodeOf` and `parseRelease` return `null` on: tag not matching `^v(\d+)\.(\d+)\.(\d+)$`, `draft`/`prerelease` true, no asset or more than one asset ending `.apk`, `size` outside `1..104_857_600`, `digest` not `^sha256:[0-9a-f]{64}$`, `browser_download_url` not starting `https://github.com/`, or `versionCode <= currentVersionCode`. The asset `name` is used only for the `.apk` suffix test.

- [ ] **Step 5: Run the test to verify it passes**

Run: `./gradlew :core:update:test --tests '*ReleaseTest*'`
Expected: PASS, 8 tests.

- [ ] **Step 6: Commit**

```bash
git add settings.gradle.kts gradle/libs.versions.toml core/update
git commit -m "feat: add core:update with GitHub release parsing"
```

---

### Task 2: The HTTPS check

**Files:**
- Create: `core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/UpdateChecker.kt`
- Test: `core/update/src/test/kotlin/com/dlawregiets/baassh/core/update/UpdateCheckerTest.kt`

**Interfaces:**
- Consumes: `parseRelease`, `Update`.
- Produces: `class UpdateChecker(private val releasesUrl: String = "https://api.github.com/repos/dlawregiets/BaaSSH/releases/latest")` with `suspend fun checkForUpdate(currentVersionCode: Int): Update?`. Returns `null` only for "no newer release"; throws `IOException` for any other failure.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.dlawregiets.baassh.core.update

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    private fun withServer(
        status: Int,
        body: String,
        headers: MutableMap<String, String> = mutableMapOf(),
        block: (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/releases/latest") { exchange ->
            headers.putAll(exchange.requestHeaders.mapValues { it.value.first() })
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/releases/latest")
        } finally {
            server.stop(0)
        }
    }

    private val release = """
        {"tag_name":"v0.6.45","assets":[{"name":"baassh-0.6.45-45.apk","size":19785607,
         "digest":"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
         "browser_download_url":"https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk"}]}
    """

    @Test
    fun returnsUpdateForNewerRelease() = withServer(200, release) { url ->
        val update = runBlocking { UpdateChecker(url).checkForUpdate(6044) }
        assertEquals(6045, update?.versionCode)
    }

    @Test
    fun returnsNullWhenUpToDate() = withServer(200, release) { url ->
        assertNull(runBlocking { UpdateChecker(url).checkForUpdate(6045) })
    }

    @Test
    fun sendsGitHubHeaders() {
        val seen = mutableMapOf<String, String>()
        withServer(200, release, seen) { url ->
            runBlocking { UpdateChecker(url).checkForUpdate(6044) }
        }
        assertEquals("application/vnd.github+json", seen["Accept"])
        assertTrue(seen["User-agent"]!!.isNotEmpty())
    }

    @Test
    fun throwsOnServerError() = withServer(500, "boom") { url ->
        val failure = runCatching { runBlocking { UpdateChecker(url).checkForUpdate(6044) } }
            .exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue(failure.message!!.contains("500"))
    }

    @Test
    fun throwsOnRateLimit() = withServer(403, """{"message":"API rate limit exceeded"}""") { url ->
        val failure = runCatching { runBlocking { UpdateChecker(url).checkForUpdate(6044) } }
            .exceptionOrNull()
        assertTrue(failure is IOException)
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `./gradlew :core:update:test --tests '*UpdateCheckerTest*'`
Expected: FAIL — `Unresolved reference: UpdateChecker`.

- [ ] **Step 3: Implement `UpdateChecker.kt`**

`withContext(Dispatchers.IO)`: open the connection, set `Accept: application/vnd.github+json`, `User-Agent: BaaSSH`, `instanceFollowRedirects = true`, `connectTimeout = 10_000`, `readTimeout = 15_000`, read at most 1 MiB with `inputStream.bufferedReader().readText()` bounded by a `take` check, and require `responseCode == 200`. Any non-200 or `IOException` becomes `throw IOException("GitHub returned HTTP $code")` / a wrapped `IOException` with the cause kept. Then `parseRelease(body, currentVersionCode)`.

- [ ] **Step 4: Run the test to verify it passes**

Run: `./gradlew :core:update:test --tests '*UpdateCheckerTest*'`
Expected: PASS, 5 tests.

- [ ] **Step 5: Commit**

```bash
git add core/update
git commit -m "feat: check GitHub releases over HTTPS"
```

---

### Task 3: Download, verify, and install

**Files:**
- Create: `core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/ApkInstaller.kt`
- Create: `core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/InstallResultReceiver.kt`
- Modify: `app/src/main/AndroidManifest.xml` (permission + receiver)
- Modify: `app/build.gradle.kts` (add `implementation(project(":core:update"))`)
- Test: `core/update/src/test/kotlin/com/dlawregiets/baassh/core/update/Sha256AccumulatorTest.kt`
- Test: `core/update/src/test/kotlin/com/dlawregiets/baassh/core/update/ApkVerificationTest.kt`

**Interfaces:**
- Consumes: `Update`.
- Produces:
  - `class ApkInstaller(private val context: Context)` with `fun canInstallPackages(): Boolean`, `fun openInstallPermissionSettings()`, `suspend fun install(update: Update, onProgress: (Int) -> Unit)`
  - `sealed interface InstallResult { data object Success : InstallResult; data class Failure(val message: String) : InstallResult }`
  - `object InstallResults { val results: SharedFlow<InstallResult> }` (replay 1, extraBufferCapacity 1)
  - `class InstallResultReceiver : BroadcastReceiver()`
  - `internal class Sha256Accumulator { fun update(bytes: ByteArray, offset: Int, length: Int); fun hex(): String }`
  - `internal fun matchesAsset(update: Update, sha256Hex: String, byteCount: Long): Boolean`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

class Sha256AccumulatorTest {
    @Test
    fun hashesAcrossChunks() {
        val accumulator = Sha256Accumulator()
        accumulator.update("a".toByteArray(), 0, 1)
        accumulator.update("bc".toByteArray(), 0, 2)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", accumulator.hex())
    }

    @Test
    fun respectsOffsetAndLength() {
        val accumulator = Sha256Accumulator()
        val bytes = "xabcx".toByteArray()
        accumulator.update(bytes, 1, 3)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", accumulator.hex())
    }
}
```

Also add to the same test run, `ApkVerificationTest.kt`:

```kotlin
package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVerificationTest {
    private val update = Update(
        versionName = "0.6.45",
        versionCode = 6045,
        downloadUrl = "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
        sizeBytes = 19_785_607L,
        sha256 = "0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
    )

    @Test
    fun acceptsMatchingSizeAndDigest() {
        assertTrue(matchesAsset(update, update.sha256, update.sizeBytes))
    }

    @Test
    fun rejectsShortOrLongDownload() {
        assertFalse(matchesAsset(update, update.sha256, update.sizeBytes - 1))
        assertFalse(matchesAsset(update, update.sha256, 19_785_608L))
    }

    @Test
    fun rejectsDifferentDigest() {
        assertFalse(matchesAsset(update, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", update.sizeBytes))
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:update:test --tests '*Sha256AccumulatorTest*' --tests '*ApkVerificationTest*'`
Expected: FAIL — `Unresolved reference: Sha256Accumulator`, `Unresolved reference: matchesAsset`.

- [ ] **Step 3: Implement `Sha256Accumulator` and `matchesAsset`**

`MessageDigest.getInstance("SHA-256")` in the constructor; `update` forwards to `digest.update(bytes, offset, length)`; `hex` returns lowercase hex via `joinToString("") { "%02x".format(it) }`. `matchesAsset` returns `byteCount == update.sizeBytes && sha256Hex == update.sha256`; the installer calls it before `commit`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:update:test --tests '*Sha256AccumulatorTest*' --tests '*ApkVerificationTest*'`
Expected: PASS, 5 tests.

- [ ] **Step 5: Implement `ApkInstaller`, `InstallResultReceiver`, and the manifest entries**

`install` runs on `Dispatchers.IO`: require `canInstallPackages()` (else throw `IOException("Install permission is not granted")`), open the APK URL with the same timeouts, create a session with `PackageInstaller.SessionParams(MODE_FULL_INSTALL)`, `params.setAppPackageName(context.packageName)`, `params.setSize(update.sizeBytes)`, stream the body into `session.openWrite("base.apk", 0, update.sizeBytes)` in 64 KiB chunks through the accumulator, `session.fsync`, then `matchesAsset(update, accumulator.hex(), bytesRead)`; on `false` call `session.abandon()` and throw `IOException("Downloaded APK does not match its digest")`, otherwise `session.commit(pendingIntent)`. `onProgress` receives `0..100` computed from bytes read versus `sizeBytes`. Use `session.use { }` so the session closes on every path.

The commit `PendingIntent` targets `InstallResultReceiver` with a private action, `PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_MUTABLE or FLAG_UPDATE_CURRENT)` — mutable because the system fills in the status extras.

`InstallResultReceiver.onReceive` reads `PackageInstaller.EXTRA_STATUS`. On `STATUS_PENDING_USER_ACTION`, start the confirmation activity with `context.startActivity(intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.addFlags(FLAG_ACTIVITY_NEW_TASK))` and wrap in `runCatching` (emit `Failure` if it throws). On `STATUS_SUCCESS` emit `Success`; every other status emits `Failure(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed")`. Emit with `InstallResults.results.tryEmit`.

Manifest: add `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />` with the other permissions, and inside `<application>`:

```xml
<receiver
    android:name="com.dlawregiets.baassh.core.update.InstallResultReceiver"
    android:exported="false" />
```

- [ ] **Step 6: Verify it compiles and the whole suite still passes**

Run: `./gradlew :core:update:test :app:assembleDebug`
Expected: BUILD SUCCESSFUL, 18 tests in `:core:update`.

- [ ] **Step 7: Commit**

```bash
git add core/update app/src/main/AndroidManifest.xml app/build.gradle.kts
git commit -m "feat: download and install a verified release APK"
```

---

### Task 4: State holder, settings row, and wiring

**Files:**
- Create: `core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/UpdateController.kt`
- Modify: `feature/settings/build.gradle.kts` (add `implementation(project(":core:update"))`)
- Modify: `feature/settings/src/main/kotlin/com/dlawregiets/baassh/feature/settings/SettingsScreen.kt` (signature at `:64-70`, About card at `:299-314`)
- Modify: `app/src/main/kotlin/com/dlawregiets/baassh/AppContainer.kt`
- Modify: `app/src/main/kotlin/com/dlawregiets/baassh/BaasshApp.kt:145-150`
- Modify: `README.md` (Release section)
- Test: none — the file is UI glue over the tested parts; the manual checklist below covers it.

**Interfaces:**
- Consumes: `UpdateChecker`, `ApkInstaller`, `InstallResults`, `Update`.
- Produces: `class UpdateController(context: Context, currentVersionCode: Int)` with `val state: StateFlow<UpdateState>`, `fun check()`, `fun install()`, `fun openInstallPermissionSettings()`, and `sealed interface UpdateState { Idle; Checking; UpToDate; Available(versionName: String); NeedsPermission; Downloading(percent: Int); Installing; Failed(message: String) }`. `SettingsScreen` gains `update: UpdateController?` (default `null`), rendering the About row only when it is non-null.

- [ ] **Step 1: Implement `UpdateController`**

Own a `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)` for the process lifetime. `check()` sets `Checking`, then `UpToDate` / `Available(update.versionName)` / `Failed(message)`; remember the last `Update` in a field for `install()`. `install()` sets `NeedsPermission` when `!installer.canInstallPackages()`, otherwise starts collecting `InstallResults.results.first()` **before** calling `installer.install` (so a fast status cannot be missed), reports `Downloading(percent)` from the progress callback, `Installing` once the download finishes, then `Idle` on `Success` and `Failed(message)` otherwise. Guard re-entry: ignore `check()`/`install()` while `Checking` or `Downloading`. `openInstallPermissionSettings()` forwards to the installer.

- [ ] **Step 2: Add the settings row**

Below the `BaasshCard` at `:300-312`, inside the same card, add a row styled like the licenses row: title "Updates", subtitle from `state` ("Check for a newer release" / "Checking…" / "Up to date" / "Version $versionName is available" / "Allow installs to update" / "Downloading 42%" / "Installing…" / the failure message), and a trailing action label: "Check", "Install", or "Allow" for `NeedsPermission` (calls `update.openInstallPermissionSettings()` via the controller). Collect with `update.state.collectAsState()` and launch `check()`/`install()` in `rememberCoroutineScope()`. When `state` is `Available` or `Downloading`, show the line "Installing closes open sessions." in `BaasshColors.Muted`.

- [ ] **Step 3: Wire it**

`AppContainer`: `val updateController by lazy { UpdateController(context.applicationContext, BuildConfig.VERSION_CODE) }`.
`BaasshApp.kt`: pass `update = if (BuildConfig.DEBUG) null else container.updateController` to `SettingsScreen`.

- [ ] **Step 4: Document it**

Add to `README.md` under "Releasing": one line saying a published release is offered to users in Settings → About → Updates, and a failed digest check refuses the install.

- [ ] **Step 5: Run the gates**

Run: `./gradlew test :app:assembleDebug`
Expected: BUILD SUCCESSFUL; `:core:update:test` reports 18 tests, no failures.

- [ ] **Step 6: Commit**

```bash
git add core/update feature/settings app README.md
git commit -m "feat: check for and install updates from Settings"
```

---

## Manual verification (needs a device)

1. Install published `v0.6.45` from GitHub, open Settings → About → Updates, tap Check. Expect "Up to date".
2. Set `appVersion` back one patch locally, build with the release keystore, install it, tap Check. Expect "Version 0.6.45 is available".
3. Tap Install on a fresh install where "install unknown apps" was never granted. Expect the "Allow" state and the system settings screen; grant it and return.
4. Tap Install again. Expect the confirmation dialog, then the app updates; hosts and keys are still there after the restart.
5. Airplane mode, tap Check. Expect a failure message, not "Up to date".
