# Aniharbour search posters — implementation and debugging handoff

27 December 2026 · Android 16 (API 36) · debug 0.1.0 (code 1) · branch `main` · base commit `500a058`

## Current state

**The posters render. The failure occurred later, when switching sources after returning from Settings.** Android recorded a Compose state restoration crash in `DownloaderScreen.kt:66`. The revised debug build passed the original source-switch sequence and the offline cache check on the disposable emulator. See [verification results](#verification-results) below.

Changes are uncommitted. Keep the new Kotlin files and test file when resuming. The app ID, signing setup, public video folders and queue schema are unchanged. Testing used only the disposable emulator, never a phone.

## Goal and design

Add poster thumbnails to AniWorld and AniLight results in separate and unified search. Users should be able to read and open a title immediately, even if its cover is missing or slow. The [emulator screenshot](images/unified-search.png) shows both *Bakuman* sources.

| Decision | Reason and trade-off |
| --- | --- |
| Reserve a 56 × 80 dp portrait area with a title initial underneath | Rows stay in place as artwork arrives. A failed request leaves a usable result. Narrow screens and large text put the badge under the title. |
| Request AniList cover fields with the AniLight search | The existing query supplies image addresses. Live inspection showed that the medium field may use a small image path. |
| Resolve AniWorld artwork lazily | The live `/animes` catalogue contains text links. The title page has a portrait in `.series-hero__poster` and a landscape Open Graph image. Prefer the mobile WebP portrait. Delay uncached page lookups by 120 ms and allow two at a time to avoid fetching up to 100 pages immediately. A first visit may show the initial briefly. |
| Share one Coil 2.7 loader | Up to 16 MiB of decoded images in RAM and 100 MiB on private disk under `cache/anime_posters`. The video download concurrency setting is independent. |
| Cache the AniWorld title-to-image mapping separately from the image | The canonical title URL identifies the lookup for up to 30 days. The public artwork URL identifies the image. Respect HTTP disk caching rules, supply a 30-day fallback when headers are absent, and discard discovered mappings on HTTP 404 or 410. Stale artwork can persist until refresh. |
| Limit what can be cached | Validate public HTTPS artwork paths, disable image redirects, strip response cookies, and keep title HTML, signed media links and video files out of the poster cache. Clearing the cache leaves the download queue and Library alone. Offline posters still require a known title. |

## Where the work lives

All Kotlin paths below are relative to [the main package](../app/src/main/java/io/github/bl1eaker/aniworld/).

| File | Responsibility |
| --- | --- |
| [Gradle](../app/build.gradle.kts) and [manifest](../app/src/main/AndroidManifest.xml) | Add Coil Compose and register the application factory. |
| [AniharbourApplication.kt](../app/src/main/java/io/github/bl1eaker/aniworld/AniharbourApplication.kt) | Shared loader, HTTP policy, lookup concurrency, disk records, size and clear operations. New file. |
| [Posters.kt](../app/src/main/java/io/github/bl1eaker/aniworld/Posters.kt) | Parse and validate covers and reject stale lookup records. New file. |
| `CatalogueRepository.kt` and `AniLightRepository.kt` | Add optional artwork to AnimeTitle, parse inline covers and request AniList cover sizes. |
| `ui/CataloguePanel.kt` | Lazy poster rows, fallback initial and source badge layout. |
| `MainActivity.kt`, `ui/AniharbourScreen.kt`, `ui/SettingsScreen.kt` | Connect the shared cache to Settings → Storage → Clear poster cache. |
| [DownloaderScreen.kt](../app/src/main/java/io/github/bl1eaker/aniworld/ui/DownloaderScreen.kt) | Changed result and season list state restoration after the crash. |
| [PosterTest.kt](../app/src/test/java/io/github/bl1eaker/aniworld/PosterTest.kt) | Five new offline regression tests. |
| [README](../README.md) and [screenshot](images/unified-search.png) | User-facing behaviour and example. The local learning log is in `docs/steering/system-design-qa.md`, which Git ignores. |

## Exact failure and reproduction

1. Use the Android 16 debug build. Open **Welcome → Downloader → Browse**.
2. Enable **Settings → Browse → Unified search**. Return and search for **Bakuman**.
3. Open the AniWorld row, wait for the seasons and episodes, then use **Search results**. Do the same for AniLight, leaving AniLight as the last opened source.
4. Open Settings from the drawer, turn unified search off and press Android Back. Confirm the query remains and separate source chips return.
5. Tap **AniWorld**. The expected result is a new AniWorld list. The observed result was the Android launcher. The automation then failed while looking for the AniLight chip. That assertion was a symptom of the app exiting.
6. For the closest reproduction, use dark mode and relaunch before step 3. Both had occurred during the failing run. Their role has not been established.

Android reported an application exception at 04:25:12 IST. The relevant stack frames were:

```text
java.lang.ClassCastException: androidx.compose.runtime.ParcelableSnapshotMutableState cannot be cast to java.util.List
    at androidx.compose.foundation.lazy.LazyListState$Companion$Saver$2.invoke(LazyListState.kt:613)
    at androidx.compose.runtime.saveable.SaverKt$Saver$1.restore(Saver.kt:68)
    at androidx.compose.runtime.saveable.RememberSaveableKt.rememberSaveable(RememberSaveable.kt:87)
    at androidx.compose.foundation.lazy.LazyListStateKt.rememberLazyListState(LazyListState.kt:82)
    at io.github.bl1eaker.aniworld.ui.DownloaderScreenKt.DownloaderScreen(DownloaderScreen.kt:66)
```

**What the trace establishes.** The lazy list saver received a mutable state object where it expected a list containing scroll position. The stack points at list state restoration. No image decoding or network frame appears in this trace.

**Working hypothesis and fix.** The old results and season lists used changing Compose `key(...)` groups around `rememberLazyListState()`. Restoring the Downloader destination after a layout change appears to have selected an incompatible saved value. The precise cause of that mismatch is unconfirmed. The patch keeps each saver at a stable composition position and passes source or season as a reset input.

```kotlin
val resultsState = rememberSaveable(browse.searchSources, saver = LazyListState.Saver) { LazyListState() }
val seasonState = rememberSaveable(browse.season?.url, saver = LazyListState.Saver) { LazyListState() }
```

## Debugging record

1. Inspected the project, the prior roadmap and the live catalogue, title and AniList responses. Confirmed the difference between the portrait and backdrop, the mobile WebP response and actual AniList CDN paths. Added offline fixtures for these cases.
2. The sandbox blocked network access and Gradle cache writes. Approved commands used the installed JDK 21, cached wrapper and network access for initial dependency resolution. The first signing check failed because `apksigner` could not find Java. Adding the JDK bin directory to PATH fixed it. Verified matching APK signing certificates before each emulator update.
3. Built and installed the debug APK. Observed posters for both sources in light and dark themes. In Settings the cache changed from 0.6 MiB to 0 after clearing. The first automation accidentally skipped opening leaf UI nodes because it checked XML element truthiness. Changed the check to `is None` and reran. Both sources opened 25 episodes, with three seasons on AniWorld.
4. Repeated the search after force-stop. The disk files remained and posters showed again. The test expected the disk journal's READ count to increase, but both samples showed 10 READ and 14 CLEAN records. This count cannot prove a cache hit or miss. Replaced that assertion with the offline comparison below.
5. After the source-switch crash, inspected the crash buffer and Android exit reason. Applied the list-state change above. Also added explicit Coil API opt-in, handling for removed covers and badge wrapping for larger fonts. Rebuilt, verified the certificate and installed the update in place.
6. The offline test warms *Bakuman*, force-stops and relaunches, searches *Neon* to load the catalogue into memory, then disables emulator Wi-Fi and mobile data. Searching *Bakuman* again should display its disk-cached poster. Clearing posters while offline should leave a tappable initial. Restore networking, open the title and check that its artwork returns. A fresh launch entirely offline cannot fetch the catalogue.

## Commands and evidence

Run from the project root with JDK 21 active. The initial online build resolved Coil. The final verification used the offline command.

```sh
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --quiet
git diff --check
git status --short
```

The test report contained **76 passing tests, 1 skipped opt-in AniLight live media test, 0 failures**. The five new tests cover WebP selection, inline and missing covers, AniList fallback, URL restrictions and stale or corrupt lookup records. Lint reported **0 errors and 12 dependency update warnings**. Reports are under `app/build/reports/`. The APK is `app/build/outputs/apk/debug/app-debug.apk`.

The following commands target only the disposable emulator used for this run. Set the SDK tools on PATH first. Check the package and certificate before updating any install. Never uninstall a personal build for this test.

```sh
emulator -avd Medium_Phone_API_36.1 -port 5582 -no-window -no-audio -no-boot-anim -no-snapshot -read-only -gpu swiftshader_indirect
# From a second shell, after boot
adb -s emulator-5582 shell pm path io.github.bl1eaker.aniworld
adb -s emulator-5582 pull "$(adb -s emulator-5582 shell pm path io.github.bl1eaker.aniworld | head -1 | tr -d '\r' | cut -d: -f2)" /tmp/aniharbour-poster-installed.apk
apksigner verify --print-certs /tmp/aniharbour-poster-installed.apk
apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
# Only after the signer matches
adb -s emulator-5582 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5582 shell am force-stop io.github.bl1eaker.aniworld
adb -s emulator-5582 shell am start -W -n io.github.bl1eaker.aniworld/.MainActivity
adb -s emulator-5582 logcat -b crash -d -v brief | grep -A 16 'Process: io.github.bl1eaker.aniworld' | sed -E 's#https?://[^ ]+#<address>#g'
adb -s emulator-5582 shell dumpsys activity exit-info io.github.bl1eaker.aniworld | grep -E 'reason=|timestamp=' | head -6
adb -s emulator-5582 shell run-as io.github.bl1eaker.aniworld du -sh cache/anime_posters
```

The local UI automation and screenshots were temporary. To repeat the checks on a disposable emulator, use the sequence above and these controls. Run each group separately, checking the screen between changes. Restore the original settings when finished.

```sh
# After warming Bakuman, restarting and loading the catalogue with Neon
adb -s emulator-5582 shell svc wifi disable
adb -s emulator-5582 shell svc data disable
adb -s emulator-5582 shell dumpsys connectivity | grep 'Active default network'
# Search for Bakuman, clear the poster cache in Settings and open the row
adb -s emulator-5582 shell svc wifi enable
adb -s emulator-5582 shell svc data enable
adb -s emulator-5582 shell dumpsys connectivity | grep 'Active default network'

# With unified results visible, inspect the badges and scroll through longer titles
adb -s emulator-5582 shell settings put system font_scale 1.35
adb -s emulator-5582 shell settings put system font_scale 1.0
# Inspect landscape, return to portrait, then repeat steps 3–5 of the reproduction
adb -s emulator-5582 shell wm user-rotation lock 1
adb -s emulator-5582 shell wm user-rotation lock 0
adb -s emulator-5582 shell wm user-rotation free
```

## Verification results

On 27 December 2026 the revised APK passed the original sequence once in the first emulator session. Follow-up runs used read-only Android 16 emulators and in-place updates after verifying the debug signing certificates. The following command reran the unit tests and lint.

```sh
./gradlew --offline :app:testDebugUnitTest --rerun :app:lintAnalyzeDebug --rerun :app:lintReportDebug --rerun :app:lintDebug :app:assembleDebug --quiet
```

All 76 offline tests passed, the opt-in live media test was skipped, and lint reported 0 errors and 12 version warnings.

- **Source availability.** AniWorld initially returned HTTP 404 for `/animes`. Unified search displayed the source error and AniLight posters together. After the catalogue returned HTTP 200, both sources worked without changes to the APK.
- **Source switching.** After a dark-mode relaunch, both *Bakuman* rows showed posters. AniWorld listed three seasons with 25 videos in season one. AniLight listed 25 videos. After opening each release, returning to results and disabling unified search in Settings, switching to AniWorld and back to AniLight preserved the query and the app process.
- **Large text.** At font scale 1.35 in dark mode, badges appeared below titles. Scrolling showed that *Bakuman. 2nd Season Special* wrapped onto two lines without covering the poster or badge.
- **Disk cache.** In light mode, the test loaded *Bakuman* on AniWorld, force-stopped the app, relaunched and searched for *Neon* to load the catalogue. With Wi-Fi and mobile data disabled, Android reported no default network. Searching for *Bakuman* showed the cached poster. Clearing the cache in Settings showed 0 MiB and left a tappable **B** in the row. After restoring both networks, the poster returned and the title opened with 25 videos. The 147 × 210 pixel poster area matched pixel for pixel before restart, offline and after reloading. Only the cleared state differed. A cold start still needs network access to load the catalogue.
- **Rotation.** The emulator and test runner stopped during the first rotation attempt. A fresh session completed the entire sequence in dark mode. After rotating to landscape and back, both releases opened with 25 videos each. Turning off unified search in Settings and switching to AniWorld and back to AniLight retained *Bakuman* and the same process ID throughout. Android's crash buffer contained no Aniharbour crashes. The test restored display settings and confirmed an active network before shutting down the emulator.

These checks support the list-state fix. The exact reason Compose restored an incompatible value in the earlier build remains unconfirmed. If it recurs, compare the crash timestamp and first app frame before inspecting the destination state holder and list savers. No physical phone update, release signing, media download or playback was performed for this feature.
