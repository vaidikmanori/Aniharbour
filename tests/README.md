# Aniharbour feature tests

Gradle discovers feature suites here alongside the existing [app tests](../app/src/test/). The shared [mutation runner](mutate.py) and test source set come from the [testing branch](../docs/branches.md). Queue cleanup belongs to that branch.

## Running the checks

Use the [project build setup](../README.md#build-from-source) with JDK 21. Run Gradle first so dependencies are cached. Leave `CHECK_ANILIGHT` unset for the offline suite.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests 'io.github.bl1eaker.aniworld.anilightverification.*'
python3 tests/mutate.py anilightverification
```

The runner tests a temporary project offline, first unchanged and then with one deliberate defect at a time. **KILLED** means the named test caught the defect with an assertion. **MISSED** means it did not. A stale rule, failed build, skipped feature test or unexpected exception fails the run. The score covers only the defects listed in the feature's mutation file.

## AniLight verification

The [experimental browser](../docs/anilight-webview.md) is a manual option when the AniLight release or episode lookup encounters a confirmed challenge. Browser data stays separate from downloads. Returning to the title must leave the original query, search results, source, selection and queue intact. A manual retry can load episodes, show a new challenge or report another error.

| Suite | Coverage |
| --- | --- |
| [Unit](anilightverification/unit/AniLightVerificationTest.kt) | Challenge header, plain 403, timeout, source scoping, homepage fallback, validated release and HTTPS navigation restrictions. |
| [Regression](anilightverification/regression/AniLightRetryTest.kt) | Real download view model with local catalogues. Successful and repeated retries, duplicate taps, known releases, navigation during retry, missing releases and combined search results. |
| [Mutation](anilightverification/mutation/cases.json) | Seven deliberate changes to challenge handling, source selection, launch destinations and allowed origins. |

### Android checks

1. On a disposable install, open **Downloader → Browse → AniLight**, search for **Madoka** and select the TV release. A normal response should open episodes directly. An ordinary denial should show an error without a browser action.
2. When a challenge occurs, tap **Open AniLight · Experimental**. Expect the homepage during release lookup or the verified release address during episode lookup. Check the selected title and domain above the page. Confirm **Reload** only refreshes the site. Rotate the device. Check a previous page with Android Back, then **Close**. From a fresh browser visit with no previous page, Back should close it.
3. On returning, check that no automatic retry or download starts. Tap **Retry in Aniharbour**. A renewed challenge must leave the website closed. Use **Back to results** and check the list, query and scroll position.
4. Enable **Settings → Browse → Unified search**. Repeat the flow from the AniLight row. Confirm any AniWorld results remain available.
5. Check denied permissions, off-site links, pop-ups and failed page loads. Confirm Close remains available. While a transfer runs, open and close the website and verify the queue continues. Record native success, download and playback separately. Omit credentials, signed addresses and page contents from diagnostics.

### Verification record · 29 December 2026

The debug build passed 87 offline tests, including 11 in this feature. All seven mutations were detected. The opt-in live JVM test was skipped. Lint reported 0 errors and 15 version warnings. An Android 16 emulator with System WebView 134.0.6998.135 reached the live *Madoka* challenge from separate and unified search. Checks covered the menu, prompt, browser toolbar, reload, rotation, Close, Android Back with no prior page, repeated challenge after manual retry, and returning to the search results.

The known-release and successful native retry paths use fixtures. A live known-release challenge, multi-page Back, exact scroll offset, adverse page conditions, concurrent transfers, AniLight download and offline playback remain device checks. The earlier [phone comparison](../docs/anilight-webview.md#what-happened-on-android-16) used a separate diagnostic app.

## Adding a feature

Use `tests/<feature>/unit/`, `regression/` and `mutation/cases.json` with a lowercase feature name. Use the corresponding Kotlin package under `io.github.bl1eaker.aniworld`. Each test method name must be unique within the feature. Keep each mutation's source fragment unambiguous and name the test that should catch it. Update this guide and the affected suites together.
