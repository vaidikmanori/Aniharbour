# Aniharbour feature tests

Keep this guide and the tests in the same change as the feature they describe. Record what the user can do, which data must survive, how to run the checks and any device checks still needed. When fixing a bug, include a regression that would have caught it.

The first feature in this layout is [queue cleanup](#queue-cleanup). Earlier tests remain in [app/src/test](../app/src/test/). Gradle runs both trees together.

## Running the checks

Use the [project build setup](../README.md#build-from-source) and run these commands from the repository root.

```sh
# All local JVM tests, lint and debug packaging
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# Only the unit and regression tests for queue cleanup
./gradlew :app:testDebugUnitTest --tests 'io.github.bl1eaker.aniworld.queuecleanup.*'

# The same feature tests against deliberately changed code
python3 tests/mutate.py queuecleanup
```

The [mutation runner](mutate.py) uses Python 3's standard library and the Gradle Wrapper. Run the normal build first to cache dependencies. The runner works offline in a temporary copy of the project, checks the original tests, then applies each change separately. It leaves your source and normal test reports untouched.

**KILLED** means the named test caught the change with an assertion. **MISSED** means it did not. The command exits unsuccessfully for a missed change, a stale rule, a broken baseline, a compile error or a skipped feature test. The score covers the listed changes to the selected Kotlin file. It does not measure every possible defect in the feature.

## Queue cleanup

In **Downloader → Queue → Stopped**, **Remove** immediately dismisses one failed, cancelled or interrupted entry. Episodes keep their **Retry** button until removed. Direct MP4s can be removed too. To retry a direct MP4, paste the link again.

**Clear stopped** counts the stopped entries when the dialog opens. **Keep** or dismissing the dialog leaves them alone. **Clear** removes only those original entries that are still stopped. If another episode fails during confirmation, it stays available for retry. A job that resumed or finished is protected. Cleanup preserves queue order, saved videos and recovered Library entries.

The [queue screen](../app/src/main/java/io/github/bl1eaker/aniworld/ui/DownloaderScreen.kt) captures the IDs. [DownloadQueue](../app/src/main/java/io/github/bl1eaker/aniworld/DownloadQueue.kt) checks the [cleanup rules](../app/src/main/java/io/github/bl1eaker/aniworld/QueueCleanup.kt) against current entries while holding the queue lock and saves a changed list once. Cleanup never asks Android to cancel a transfer or delete a file.

| Suite | What it checks |
| --- | --- |
| [Unit](queuecleanup/unit/QueueCleanupUnitTest.kt) | Both download kinds, all stopped states, protected states, identical titles, empty selections, stale IDs and repeated removal. |
| [Regression](queuecleanup/regression/QueueCleanupRegressionTest.kt) | State changes during confirmation, restart recovery, system transfers, recovered files, scheduling order and batch duplicate checks. |
| [Mutation](queuecleanup/mutation/cases.json) | Seven changes that omit a stopped state, ignore selected IDs, ignore the current phase, admit completed videos or reverse the queue. |

### Android checks

1. On a disposable install, prepare stopped episodes, a stopped direct MP4 and a Library entry. Check that only episodes offer **Retry**. Open **Clear stopped**, verify the count and choose **Keep**.
2. Remove the direct MP4 entry. Restart the app and verify the other entries remain. Remove one episode and check the singular confirmation when one entry remains.
3. Confirm cleanup and relaunch. Check that the stopped section disappears and the Library entry remains. Repeat with several stopped entries and verify the plural count.
4. With a real transfer and another job waiting, clear stopped entries. Check progress, queue order and playback of a previously saved video. These checks require a device and suitable media.

**Verified on 29 December 2026.** On a disposable Android 16 emulator (API 36), the debug APK passed steps 1–3 with synthetic entries. The check inspected both the UI and the stored queue, including a restart after individual removal and another after clearing. The Library kept its sample entry. Live transfers and playback in step 4 remain unverified on-device.

## Adding or changing a feature

- Use a lowercase feature name in `tests/<feature>/` and the Kotlin package `io.github.bl1eaker.aniworld.<feature>`. Put focused JUnit tests in `unit/` and realistic failure or interaction scenarios in `regression/`. Use unique test method names within the feature.
- Add `mutation/cases.json` using the queue cleanup file as a template. Set `source` relative to the app's Kotlin package. Each case gives a name, a unique source fragment to find, a replacement and the test method expected to catch it. Revisit these fragments when refactoring.
- Add or update a section in this guide with links to all three suites. Run the Gradle checks and `python3 tests/mutate.py <feature>` and exercise any changed Android behavior on a device or emulator.
