# Aniharbour branch guide

Use `main` for the current app and verification instructions. It includes the experimental AniLight browser, the feature test layout and queue cleanup. The original work branches predate resumable transfers, Miruro and subtitle export.

| Branch | Purpose | Start here |
| --- | --- | --- |
| `main` | Current Android app and all six feature test suites. | [App guide](../README.md) |
| `feature/anilight-webview` | Experimental AniLight browsing and manual retry, merged into `main` at `c32bc68`. | [AniLight browser](anilight-webview.md) |
| `test/unit-regression-mutation` | Original test layout, mutation runner and queue cleanup example. The branch has separate history. These features are present on `main`. | [Feature tests](../tests/README.md) |

## Read either document without switching branches

To compare the original guides with the current versions linked above, run these commands from the repository root. They leave local edits in place.

```sh
git show feature/anilight-webview:docs/anilight-webview.md
git show test/unit-regression-mutation:tests/README.md
```

## Work on a branch

Check `git status --short --branch` first. If you have local edits, save them before switching. Choose the command for the work you want to do.

```sh
git switch feature/anilight-webview
git switch test/unit-regression-mutation
git switch main
```

### AniLight workflow

Use *Madoka* to review the point where search succeeds and the release lookup requests verification. Check browser access and native episode loading separately. A page opening inside the app does not establish that the download queue can access that release.

### Feature tests

The testing branch includes **Remove** and **Clear stopped** because the tests exercise those queue rules directly. The existing tests in `app/src/test/` still run. Each new suite under `tests/<feature>/` has three parts.

| Directory | Question it answers | Queue cleanup example |
| --- | --- | --- |
| `unit/` | Does one rule work in isolation? | Only selected stopped entries can be removed. |
| `regression/` | Does a specific failure stay fixed? | A new failure survives a confirmation dialog opened earlier. |
| `mutation/` | Would the tests catch a deliberate defect? | Ignoring the selected IDs must fail the named test. |

Keep each feature, its tests and its guide update together. With JDK 21 and the Android SDK configured, run Gradle first and then the affected mutation suite. For example, to check queue cleanup on the current app, run

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
python3 tests/mutate.py queuecleanup
```
