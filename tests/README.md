# Aniharbour feature tests

Gradle discovers feature suites here alongside the existing [app tests](../app/src/test/). Source filtering, queue cleanup, resume, AniLight verification, Miruro and subtitle export use the [mutation runner](mutate.py).

## Running the checks

Use the [project build setup](../README.md#build-from-source) with JDK 21. Run Gradle first so dependencies are cached. Leave `CHECK_ANILIGHT`, `CHECK_MIRURO` and `SUBTITLE_FIXTURE` unset for the offline suite.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests 'io.github.bl1eaker.aniworld.anilightverification.*'
python3 tests/mutate.py sourcefilter
python3 tests/mutate.py resume
python3 tests/mutate.py queuecleanup
python3 tests/mutate.py anilightverification
python3 tests/mutate.py miruro
python3 tests/mutate.py subtitleexport
```

The runner tests a temporary project offline, first unchanged and then with one deliberate defect at a time. **KILLED** means the named test caught the defect with an assertion. **MISSED** means it did not. A stale rule, failed build, skipped feature test or unexpected exception fails the run. The score covers only the defects listed in the feature's mutation file.

## Source filter

- [Unit tests](sourcefilter/unit/SourceFilterTest.kt) cover the default All selection, single-source scope, empty results, errors and loading indicators.
- [Regression tests](sourcefilter/regression/SourceFilterRegressionTest.kt) use local catalogues with the real view model. They check request counts, provider routing, stale taps, delayed responses, and editing a query while a request is pending.
- [Mutations](sourcefilter/mutation/cases.json) change the default, filter selection, stale result handling, query editing and expansion to All.

### Browse checks

1. On a fresh launch, open **Downloader → Browse**. Check that **All** is selected, including after upgrading from a build with Unified search turned off. The old Settings switch should be absent.
2. Search for *Bakuman*. Tap **AniWorld**, **AniLight** and **Miruro** in turn, then **All**. Check that the query stays in place, only the chosen source's matches or error appear and the combined ranking returns. Switch while loading and confirm a late response cannot replace an open title.
3. Select a single source before searching. Check the Search button names that source. Open a title and return to results. Rotate the device and visit Queue, then return to Browse. Check that the filter survives. Force-stop and relaunch to check the All default.
4. With large text or a narrow display, verify all four options are reachable. Confirm changing a filter leaves existing downloads alone.

**2 January 2027.** On a disposable Android 16 emulator, *Bakuman* returned AniLight and Miruro results and an AniWorld HTTP 403. Selecting each source isolated its results or error. All restored the combined list. The [Miruro filter](../docs/images/source-filter.png) survived opening a title and returning, switching to Queue and back, and rotation. At 1.45× text size the chips wrapped onto two rows. Force-stop and relaunch restored All. Searching Miruro first and expanding to All also worked. A successful live AniWorld result, an in-place upgrade and filtering during an active download remain unchecked in this run.

The offline Gradle run passed 141 tests, including seven source filter tests, and skipped four opt-in checks. The debug APK built. Lint reported zero errors and ten warnings. The source filter suite detected 5/5 mutations and AniLight verification detected 7/7.

## Miruro

The [unit tests](miruro/unit/MiruroPairTest.kt) cover release validation, declared referrers, HTTPS hosts, subtitle arrays and isolation between providers and audio versions. The [regression tests](miruro/regression/MiruroExportTest.kt) run search, episode enumeration, batch creation and resolution with local pages. The [mutation cases](miruro/mutation/cases.json) check five ways of accepting an unsafe or mismatched pair.

The opt-in [live check](../app/src/test/java/io/github/bl1eaker/aniworld/MiruroLiveTest.kt) searches for *Bakuman* and *Madoka*, selects the original TV release, checks the episode count and resolves episode 1 using the production resolver. Gradle uses cached dependencies. The resolver contacts live services and needs internet access. It checks bounded responses, skips redirects and never fetches video segments. Keep signed addresses, response bodies and subtitle text out of diagnostics.

```sh
CHECK_MIRURO=1 ./gradlew --offline :app:testDebugUnitTest --tests '*MiruroLiveTest' --rerun --quiet
```

Both live cases passed on 2 January 2027. The working providers required their declared referrers. An earlier provider returned HTTP 403. Check for host and markup changes if resolution stops working. These checks establish playlist and timed text availability for the two samples. They cannot verify dialogue coverage, actual episode playback or synchronization.

## English subtitle export

| Suite | Coverage |
| --- | --- |
| [Unit](subtitleexport/unit/SubtitleTimelineTest.kt) | Exclusive end times, overlaps, repeated layers, gaps, seeking, Unicode, SRT, WebVTT, malformed input, default mode and legacy background settings |
| [Layout](subtitleexport/unit/SubtitleLayoutTest.kt) | Default size and position, font scaling, preview and Media3 anchors, reset while burning in |
| [MP4 regression](subtitleexport/regression/LocalMp4Test.kt) | Preserved media offsets, track IDs, sample timing, unsupported containers and truncated input |
| [Queue regression](subtitleexport/regression/SubtitleQueueTest.kt) | Per-job selection, legacy sources, duplicate checks, ready files for each mode, background, font size and position, and interrupted inputs |
| [Mutations](subtitleexport/mutation/cases.json) | Thirteen defects covering defaults, time conversion, gaps, overlap, size limits, duration, style matching, font scaling, placement and reset |

For a repeatable [MP4 writer check](../app/src/test/java/io/github/bl1eaker/aniworld/SubtitleFixtureTest.kt), use a new temporary directory. The fixture contains silent AAC and a solid background. The test refuses to overwrite an existing output.

```sh
fixture=$(mktemp -d)
ffmpeg -v error -f lavfi -i color=c=0x19354d:s=640x360:r=24:d=12 -f lavfi -i anullsrc=r=48000:cl=stereo -t 12 -c:v libx264 -g 48 -pix_fmt yuv420p -c:a aac "$fixture/input.mp4"
cat > "$fixture/captions.vtt" <<'VTT'
WEBVTT

00:00:01.000 --> 00:00:04.000
First &amp; second

00:00:03.000 --> 00:00:05.000
A second line

00:00:06.500 --> 00:00:09.500
End of the test.
VTT
SUBTITLE_FIXTURE="$fixture" ./gradlew --offline :app:testDebugUnitTest --tests '*SubtitleFixtureTest' --rerun --quiet
ffprobe -v error -show_entries stream=codec_name,duration:stream_tags=language -of compact "$fixture/embedded.mp4"
ffmpeg -v error -i "$fixture/embedded.mp4" -map 0:s -f srt -
for file in "$fixture/input.mp4" "$fixture/embedded.mp4"
do
  ffmpeg -v error -i "$file" -map 0:v -map 0:a -c copy -f streamhash -
done
```

Expect `mov_text` in English (`eng`), four visible intervals and matching audio and video hashes. Disable subtitle file auto-discovery or copy just the MP4 elsewhere.

### Device checks

1. Choose **Settings → Downloads → English subtitles → Burn in subtitles**. Restart the app. Open a Miruro episode, override it with **Embed subtitles** and queue it. Select two episodes and check that the batch still defaults to Burn in. A matching saved mode is skipped. Verify AniWorld and AniLight keep their language choices.
2. For controlled timing checks use the generated video and captions above with a local HTTPS test source in an isolated debug copy. Generate HLS with `ffmpeg -v error -i input.mp4 -c copy -hls_time 2 -hls_list_size 0 test.m3u8`. Use only test trust settings in that copy. Keep private keys, test endpoints and debug trust overrides out of the application.
3. Check the saved MP4s with the player disconnected. At 0.5, 6 and 11 seconds expect no caption. At 1.5 seconds expect the first line, at 3.5 both lines, at 4.5 the second line and at 8 the last line. Toggle the embedded track. For Burn in, disable all player subtitles and inspect the frames. Check that audio is present in both.
4. Force-stop while burning, disconnect the source, reopen **Downloader → Queue** and tap **Retry**. Expect one saved video and no new source request. Check that Pause also keeps inputs and that Cancel discards them. Test unavailable captions, inadequate space, a failed encode and switching mode explicitly on Retry. Never accept a silent fallback.
5. Compare a complete authorized release against the same episode in an offline player on a physical phone. Check late seeks, audio sync and battery use.

**2 January 2027.** On a disposable Android 16 emulator, both modes produced a single MP4 per job from retained test inputs and from a six-segment synthetic HLS stream in a separate test build. The original local MP4 and embedded output had identical compressed audio and video hashes. The HLS embed had identical decoded frames. Extracted burn-in frames matched the cue and gap checks. Headless mpv and VLC selected, disabled and re-enabled the English track and sought within the file. Force-stop during burn-in followed by Retry with the fixture server disconnected produced one completed entry. The Settings choice survived a relaunch. With parallel downloads enabled, a single Embed override and a two-episode Burn in batch produced three distinct MP4s. The final APK was also tested against an all-white video to check the dark backing behind each line. Physical phone performance, storage exhaustion and full live playback remain unverified.

### Burn-in style checks

1. On a disposable install, select **Settings → Downloads → English subtitles → Burn in subtitles**. The preview should start at Medium, Bottom and Black. Choose Transparent, Large and Top. Tap Light and Dark. The sample scene should change brightness, and the captions should keep the same style and position.
2. Tap **Reset to defaults**. Check Black, Medium and Bottom, with Burn in still selected. Try Small and Raised. Reopen the app and verify that the saved style survived. Embedded tracks should hide these controls.
3. Use the local HTTPS fixture described above. For a direct comparison with the preview, use the two sample lines “Meet me by the lake” and “before the last train.” Select Large and Top in Settings, then queue one episode. Change to Small and Raised for the next batch. The first item should keep its settings. Check that the episode and batch dialogs still offer the existing mode and background choices.
4. Compare the saved MP4s at the same time during the sample dialogue and in a gap. The top block starts 6% down the frame. A raised block ends 18% above the bottom. Bottom ends 6% above the bottom. Allow for font padding and pixel rounding. Legacy entries without style fields should retain the original Medium and Bottom.

**Style verification on 2 January 2027.** The Android 16 emulator showed all three text sizes and positions, both preview lighting choices, and reset to Black, Medium and Bottom. The debug APK resumed three generated 640 × 360 videos, including a legacy job without layout fields. The [saved frames](../docs/images/subtitle-positions.png) showed 22 pixels of top margin for Large at the top, 65 pixels of bottom margin for Small raised and 22 pixels of bottom margin for the legacy Medium placement. The text cleared during gaps. In an isolated local HTTPS build, the first episode retained Large and Top after changing Settings and relaunching. Both subsequent batch entries used Small and Raised. Decoded frames confirmed the same margins.

With `SUBTITLE_FIXTURE` pointing to a fresh generated fixture directory, 135 tests passed and the three opt-in live provider checks were skipped. The debug APK built, lint reported zero errors and ten version warnings, and the subtitle suite detected 13 of 13 mutations.

```sh
SUBTITLE_FIXTURE="$fixture" ./gradlew --offline :app:testDebugUnitTest --rerun :app:lintDebug :app:assembleDebug --quiet
python3 tests/mutate.py subtitleexport
```

### Burn-in background checks

1. Choose **Settings → Downloads → English subtitles → Burn in subtitles**. Select **Transparent** and reopen the app. Check that the choice survived. Switch to Embed and check that the background picker disappears.
2. Using the generated HLS fixture, queue one episode with **Black** as an override. Then queue a batch with **Transparent**. Expect both copies of that episode. Repeating the same batch should skip existing copies. Embedded output should always ignore the background.
3. Use an all-white version of the generated video (replace `color=c=0x19354d` with `color=c=white`). Inspect the frames at 1.5 and 3.5 seconds in each saved MP4. Black should show a dark rectangle behind each line. Transparent should show a thin dark outline around the letters, leaving the video visible between words. Both should clear at 6 seconds.
4. Resume a previous-version paused burn without a `subtitleBackground` value alongside a paused Transparent burn. Check that the older job retains its black box even when the current default is Transparent. Retry should use the same source video and only reuse an output matching that job’s style.

**Background verification on 2 January 2027.** The debug APK on an Android 16 emulator preserved a paused legacy Black job and an explicit Transparent job after restart. Both produced 12-second MP4s with audio. Frame checks on white video verified the box, the outlined letters, overlaps and gaps. The picker disappeared when Embed was selected. A separate local HLS build retained the Transparent preference across launch, applied a Black override to one episode and burned in both episodes of the subsequent batch with Transparent. Frame checks confirmed the selected styles on dark video.

Using a fresh fixture directory with the generated white video, these commands produced 129 passing tests, three skipped live provider tests, a debug APK, zero lint errors, ten version warnings and 9/9 detected subtitle mutations.

```sh
SUBTITLE_FIXTURE="$fixture" ./gradlew --offline :app:testDebugUnitTest --rerun :app:lintDebug :app:assembleDebug --quiet
python3 tests/mutate.py subtitleexport
```

### Initial export verification on 2 January 2027

The combined run used a fresh directory with the generated video and WebVTT above. The last fixture used a white background to test caption contrast. The opt-in AniLight live check was left off. Gradle reported 127 passed, one skipped and zero failed. The debug APK built successfully. Lint reported zero errors and ten version warnings.

```sh
CHECK_MIRURO=1 SUBTITLE_FIXTURE="$fixture" ./gradlew --offline :app:testDebugUnitTest --rerun :app:lintDebug :app:assembleDebug --quiet
python3 tests/mutate.py subtitleexport
python3 tests/mutate.py miruro
python3 tests/mutate.py resume
python3 tests/mutate.py queuecleanup
python3 tests/mutate.py anilightverification
```

The five suites detected all 33 listed defects. Subtitle export caught 6, Miruro 5, resume 8, queue cleanup 7 and AniLight verification 7.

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
4. Tap **All** above the search box. Repeat the flow from the AniLight row. Confirm any AniWorld results remain available.
5. Check denied permissions, off-site links, pop-ups and failed page loads. Confirm Close remains available. While a transfer runs, open and close the website and verify the queue continues. Record native success, download and playback separately. Omit credentials, signed addresses and page contents from diagnostics.

### Verification record · 29 December 2026

The debug build passed 87 offline tests, including 11 in this feature. All seven mutations were detected. The opt-in live JVM test was skipped. Lint reported 0 errors and 15 version warnings. An Android 16 emulator with System WebView 134.0.6998.135 reached the live *Madoka* challenge from separate and unified search. Checks covered the menu, prompt, browser toolbar, reload, rotation, Close, Android Back with no prior page, repeated challenge after manual retry, and returning to the search results.

The known-release and successful native retry paths use fixtures. A live known-release challenge, multi-page Back, exact scroll offset, adverse page conditions, concurrent transfers, AniLight download and offline playback remain device checks. The earlier [phone comparison](../docs/anilight-webview.md#what-happened-on-android-16) used a separate diagnostic app.

## Adding a feature

Use `tests/<feature>/unit/`, `regression/` and `mutation/cases.json` with a lowercase feature name. Use the corresponding Kotlin package under `io.github.bl1eaker.aniworld`. Each test method name must be unique within the feature. Keep each mutation's source fragment unambiguous and name the test that should catch it. Update this guide and the affected suites together.
