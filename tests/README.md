# Aniharbour feature tests

Gradle discovers feature suites here alongside the existing [app tests](../app/src/test/). Queue cleanup, resume and AniLight verification use the [mutation runner](mutate.py).

## Running the checks

Use the [project build setup](../README.md#build-from-source) with JDK 21. Run Gradle first so dependencies are cached. Leave `CHECK_ANILIGHT` unset for the offline suite.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests 'io.github.bl1eaker.aniworld.anilightverification.*'
python3 tests/mutate.py resume
python3 tests/mutate.py queuecleanup
python3 tests/mutate.py anilightverification
```

The runner tests a temporary project offline, first unchanged and then with one deliberate defect at a time. **KILLED** means the named test caught the defect with an assertion. **MISSED** means it did not. A stale rule, failed build, skipped feature test or unexpected exception fails the run. The score covers only the defects listed in the feature's mutation file.

## Resume

- [Unit](resume/unit/ResumeTest.kt) covers restart, batch duplicates, slot release, phase guards, validators and byte ranges.
- [Regression](resume/regression/TransferTest.kt) simulates a truncated MP4 followed by a matching range, a changed entity or a full response. It also checks that incomplete HLS segments are discarded.
- [Playlist regression](resume/regression/PlaylistResumeTest.kt) covers renewed signatures at 5%, changed tracks, timeline changes, ambiguous segment addresses and the distinction between local processing and new downloads.
- [Mutation](resume/mutation/cases.json) breaks offset checks, validator comparison, segment identity, segment completion, paused eligibility, timeline matching, signature handling and replay progress.

### Android checks

1. Queue two videos in serial mode. Pause the active download and verify the next starts. Pause a waiting entry. Check that Clear stopped leaves both paused entries alone. Resume each and check the slot limit.
2. Use a test HTTPS MP4 with a strong ETag and range support. Pause, force-stop and relaunch. Resume with the same URL and check that the range starts at the partial file length. Compare final bytes. Verify no link is stored in the queue. Repeat with a failure and **Retry**.
3. Pause an HLS export, restart and resume. Verify a fresh playlist request, reuse of complete matching segments, and playback of the entire MP4. With the first two segments saved, rotate only the signatures on a plain, unencrypted on-demand playlist. Verify neither completed segment is requested again. Change the track or timeline and verify new requests. Repeat without relaunching.
4. Cancel a paused job. Confirm the private files disappear and a retry starts from zero. Remove a failed job and check cleanup. Verify legacy DownloadManager requests can finish without a Pause control.

### Verification record · 1 January 2027

**Rotating signatures.** The previous build requested segment 0 again when the test server changed each signature after a pause. With the fix, the same-session run paused at 5% and a separate force-stop run paused at 4%. Both fetched a new playlist and continued at the unfinished third segment. Neither repeated the first two requests. Both exports matched their respective 72-second and 80-second source intervals frame for frame.

On a disposable Android 16 emulator, a separate debug copy used a local HTTPS certificate for localhost and a generated 84-second video. The test supplied the HLS playlist directly at episode resolution and routed the direct MP4 to the local test port. Both tests began with synthetic paused queue entries. Each started a transfer, paused it, force-stopped the app and resumed from Queue after relaunch.

The HLS export paused at 21%. The fresh playlist reused segments 0–8 and the server received requests starting at segment 9. The decoded frames matched the original. The direct MP4 paused at 20%, requested byte 1,933,312 onward after link re-entry and matched the original byte for byte. In a separate run, same-session Resume requested byte 1,212,416 onward without prompting for a link. Cancelling the paused entry deleted its private files. Retry requested byte zero, and cancelling the active transfer also left no partial files. These checks cover transfer and publication with controlled media. Live providers, upgrade from an active system transfer and external player checks remain separate.

## Queue cleanup

In **Downloader → Queue → Stopped**, **Remove** immediately dismisses one failed, cancelled or interrupted entry. Episodes keep their **Retry** button until removed. Direct MP4s can be removed too. For a direct MP4, paste the link again when prompted.

**Clear stopped** counts the stopped entries when the dialog opens. **Keep** or dismissing the dialog leaves them alone. **Clear** removes only those original entries that are still stopped. If another episode fails during confirmation, it stays available for retry. A job that resumed or finished is protected. Cleanup preserves queue order, saved videos and recovered Library entries.

The [queue screen](../app/src/main/java/io/github/bl1eaker/aniworld/ui/DownloaderScreen.kt) captures the IDs. [DownloadQueue](../app/src/main/java/io/github/bl1eaker/aniworld/DownloadQueue.kt) checks the [cleanup rules](../app/src/main/java/io/github/bl1eaker/aniworld/QueueCleanup.kt) against current entries while holding the queue lock and saves a changed list once. Cleanup never asks Android to cancel a transfer or delete a file.

| Suite | What it checks |
| --- | --- |
| [Unit](queuecleanup/unit/QueueCleanupUnitTest.kt) | Both download kinds, all stopped states, protected states, identical titles, empty selections, stale IDs and repeated removal. |
| [Regression](queuecleanup/regression/QueueCleanupRegressionTest.kt) | State changes during confirmation, restart recovery, system transfers, recovered files, scheduling order and batch duplicate checks. |
| [Mutation](queuecleanup/mutation/cases.json) | Seven changes that omit a stopped state, ignore selected IDs, ignore the current phase, admit completed videos or reverse the queue. |

### Android checks

1. On a disposable install, prepare stopped episodes, a stopped direct MP4 and a Library entry. Check that app-managed downloads offer **Retry**. Open **Clear stopped**, verify the count and choose **Keep**.
2. Remove the direct MP4 entry. Restart the app and verify the other entries remain. Remove one episode and check the singular confirmation when one entry remains.
3. Confirm cleanup and relaunch. Check that the stopped section disappears and the Library entry remains. Repeat with several stopped entries and verify the plural count.
4. With a real transfer and another job waiting, clear stopped entries. Check progress, queue order and playback of a previously saved video. These checks require a device and suitable media.

**Verified on 29 December 2026.** On a disposable Android 16 emulator (API 36), the debug APK passed steps 1–3 with synthetic entries. The check inspected both the UI and the stored queue, including a restart after individual removal and another after clearing. The Library kept its sample entry. Live transfers and playback in step 4 remain unverified on-device.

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
