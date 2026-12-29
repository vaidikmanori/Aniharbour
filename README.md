# Aniharbour

Aniharbour is an anime downloader for **Android 10 and later**. Browse **AniWorld** or try **AniLight** (experimental), queue a season, and save episodes as MP4s for offline viewing. Everything runs on your phone without a separate server, companion app, or API key.

I just wanted an Android app that could download videos from AniWorld. It spiraled from there.

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/twilight.webp" width="640" alt="A black cat in a red scarf overlooking a lakeside town at sunset">
</p>

[Download episodes](#download-an-episode-or-a-season) · [Manage the queue](#managing-the-queue) · [Find saved videos](#library-and-storage) · [Build](#build-from-source) · [Run tests](#tests-and-lint)

## Sources

Open **Downloader → Browse** to search AniWorld by default. Tap **AniLight** to switch sources, or turn on [Unified search](#unified-search) to see both in one list.

| Source | How to use it | Available versions |
| --- | --- | --- |
| **AniWorld** | Search by title in **Browse** or paste an episode or movie URL in **Link**. | German and English subtitles or dubs, depending on what VOE offers for the episode. |
| **AniLight** (experimental) | Search AniList in **Browse** and open a release to check availability on AniLight. | English Sub or English Dub. The app cannot merge separate subtitle files. |
| **Direct MP4** | Paste an HTTPS URL whose path ends in `.mp4` in **Link**. | The file as provided. |

AniLight's live download and playback flow still needs verification. An AniList search result alone doesn't guarantee that a video is available.

### Search posters

Posters load as you scroll in both separate and unified search. You can open a title immediately, even when the poster is missing or still loading. AniWorld may need an extra title-page request to find the artwork. AniLight uses covers supplied by AniList.

**Settings → Storage → Clear poster cache** removes cached artwork and cover lookups. The cache uses up to 100 MiB of private disk space. Clearing it leaves saved videos and the download queue intact. Searching still requires a connection after restarting the app.

### Unified search

Turn on **Settings → Browse → Unified search**. Aniharbour remembers this setting after you close the app. In **Downloader → Browse**, enter a title once and tap **Search AniWorld and AniLight**.

Results appear as each source responds. If both list the same title, look for the source badge on the right and tap the row you want. For example, the AniWorld result for *Bakuman* opens a season picker, while the AniLight result opens the episodes for that release. If one source fails, you can still open results from the other.

<details>
  <summary>See both Bakuman results on Android 16</summary>
  <p align="center">
    <img src="docs/images/unified-search.png" width="320" alt="Bakuman search results with posters on the left and AniWorld and AniLight badges on the right">
  </p>
</details>

Turn off **Unified search** to bring back the source buttons. Switching sources or changing the layout repeats a valid search and clears episode selections. Downloads already in the queue keep their original source.

## Download an episode or a season

1. Open **Downloader → Browse**. Search for a title, then open a season or release. Partial searches such as `neo gen` work for *Neon Genesis Evangelion*.
2. For **one episode**, tap its title, choose a language, and tap **Queue download**. For **several episodes**, check the ones you want or tap **Select all**, then choose one language for the batch and confirm.
3. Follow progress in **Queue**. You can leave the screen while downloads run. If a language is unavailable, that episode stops and the queue continues.
4. Open **Library** from the navigation menu and tap **Open** to watch a completed video in your preferred video player.

Already have a link? Open **Downloader → Link**, paste it, and tap **Find video**. Choose a language if prompted, then tap **Queue download**. AniWorld links work with or without `/stream/`.

## Managing the queue

Open **Downloader → Queue** to see active, waiting and stopped downloads. Completed videos move to [Library](#library-and-storage).

| Action | What happens |
| --- | --- |
| **Cancel** | Stops an active or waiting download and moves it to **Stopped**. |
| **Retry** | Restarts a stopped episode from the beginning. For a stopped direct MP4, paste the URL again in **Link**. |
| **Remove** | Immediately removes one failed, cancelled or interrupted entry and its retry shortcut, if available. |
| **Clear stopped** | Shows the number of stopped entries. Tap **Clear** to remove them or **Keep** to leave them in the queue. |

**Queue cleanup leaves active downloads, waiting jobs and saved videos untouched.** If two episodes are stopped when you open the confirmation and a third fails while you decide, the third stays in the queue. Removed entries stay gone after a restart.

### Batches and parallel downloads

Episodes in a batch start in catalogue order. Aniharbour skips episodes already queued, running or saved in the same language. To save a second copy, tap the episode title with no boxes checked.

By default, one video downloads at a time. Turn on **Settings → Downloads → Parallel downloads** for up to two at once. Turning it off lets both active downloads finish before the next one starts.

### After a force stop

Open **Queue → Stopped** and tap **Retry** for each interrupted or waiting episode you still want. Aniharbour checks the status of direct MP4s already handed to Android’s DownloadManager. If a direct MP4 was still waiting for a slot, paste its link again.

## Library and storage

Aniharbour keeps using `Movies/AniWorld/` in shared storage so existing downloads and new videos stay together. In **Library**, you can preview, sort, open, share, or delete them. Confirming **Delete** removes the file from your device.

| Video | Example path under `Movies/AniWorld/` |
| --- | --- |
| AniWorld episode | `Bakuman/Staffel 01/Bakuman-S01E05.mp4` |
| AniWorld movie | `Sample/Filme/Sample-Movie01.mp4` |
| AniLight episode | `Sample/AniLight/Sample-E05.mp4` |
| Direct MP4 | `Other/Aniharbour-<id>.mp4` |

After reinstalling, tap **Library → Find existing videos** and select `Movies/AniWorld` in Android's folder picker. Use **Refresh folder** to rescan. Recovered files lack the original episode and language information, so a batch may download them again.

## Build from source

The app uses Kotlin, Jetpack Compose, and Media3. Open the project root in Android Studio with Android SDK Platform 36 and JDK 21, or use the included Gradle Wrapper from the project root.

```sh
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` in place of `./gradlew`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. To install it on a connected test device with USB debugging enabled, run `./gradlew :app:installDebug`.

### Signed release APK

In Android Studio, choose **Build → Generate Signed Bundle / APK → APK**, select the `app` module and your signing key, then choose **release → Create**. The wizard supplies the signing details directly. Use **Locate** in the build notification to find the APK.

For command-line builds, set `ANIWORLD_RELEASE_STORE_FILE`, `ANIWORLD_RELEASE_STORE_PASSWORD`, `ANIWORLD_RELEASE_KEY_ALIAS` and `ANIWORLD_RELEASE_KEY_PASSWORD` in your shell. Run `./gradlew :app:assembleRelease` to produce `app/build/outputs/apk/release/app-release.apk`. Keep the keystore and passwords private and use the same key for future updates.

### Tests and lint

Run the local JVM tests, Android lint and debug build from the project root. The tests use local fixtures. Gradle may need a connection on the first run to fetch build dependencies.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Gradle picks up both the [existing JVM tests](app/src/test/) and the unit and regression tests under [`tests/`](tests/README.md). To focus on queue cleanup, run the following commands after the first build.

```sh
./gradlew :app:testDebugUnitTest --tests 'io.github.bl1eaker.aniworld.queuecleanup.*'
python3 tests/mutate.py queuecleanup
```

The Python 3 mutation runner works offline in a temporary copy. It changes one rule at a time and checks that a test catches the fault. For example, one change lets cleanup remove a completed video’s Library entry. See the [feature test guide](tests/README.md#queue-cleanup) for the cases and Android checks. Update the guide and the affected tests together when changing a feature.

### Optional live AniLight check

In a POSIX shell, run the following to check search, release lookup, episode listing and English Sub resolution against the live services. This check stops before downloading or playing a video.

```sh
CHECK_ANILIGHT=1 ./gradlew :app:testDebugUnitTest --tests '*AniLightLiveTest' --rerun-tasks
```

## Reporting issues

Include your Android version, app version, source, and steps to reproduce the problem. For search issues, include the query, whether **Unified search** was on, and which source showed an error. For playback issues, include the episode, language, player, and timestamp. Remove signed media links, session tokens, and personal information from any logs or screenshots.

## Credits

Aniharbour is an independent project. AniWorld provider parsing and VOE extraction were adapted from the MIT-licensed [AniWorld-Downloader](https://github.com/phoenixthrush/AniWorld-Downloader). The [upstream copyright and license notice](app/src/main/assets/upstream-license.txt) is bundled with the app.
