# Aniharbour branch guide

The two work branches share a starting point on `main` at `85f86e8` and this guide. You can review either branch independently.

| Branch | Purpose | Start here |
| --- | --- | --- |
| `main` | Shared baseline for the Android app. At the split it included unified search and cached posters. | `README.md` |
| `feature/anilight-webview` | Review how users could open AniLight inside the app when a release lookup requires verification. The initial change is a proposal. WebView support is still unimplemented. | `docs/anilight-webview.md` |
| `test/unit-regression-mutation` | Maintain the feature test layout, Gradle test discovery and mutation runner. Queue cleanup is the first working example. | `tests/README.md` |

## Read either document without switching branches

Run these commands from the repository root. They read committed files and leave local edits in place.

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

Keep each feature, its tests and its guide update together. Use the testing branch for changes to the shared test setup. Run these checks on the testing branch with JDK 21 and the Android SDK configured.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
python3 tests/mutate.py queuecleanup
```
