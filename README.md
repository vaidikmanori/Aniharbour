# Aniharbour

Aniharbour is an anime downloader for **Android 10 and later**. Browse **AniWorld** or try **AniLight** and **Miruro** (experimental), queue a season, and save episodes as MP4s for offline viewing. Everything runs on your phone without a separate server, companion app, or API key.

I just wanted an Android app that could download videos from AniWorld. It spiraled from there.

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/twilight.webp" width="640" alt="A black cat in a red scarf overlooking a lakeside town at sunset">
</p>

## Sources

Open **Downloader → Browse**. [Filter by source](#filter-by-source) using **All** (the default), **AniWorld**, **AniLight** or **Miruro**.

| Source | How to use it | Available versions |
| --- | --- | --- |
| **AniWorld** | Search by title in **Browse** or paste an episode or movie URL in **Link**. | German and English subtitles or dubs, depending on what VOE offers for the episode. |
| **AniLight** (experimental) | Search AniList in **Browse** and open a release to check availability on AniLight. | English Sub or English Dub. AniLight releases with separate text tracks are filtered out. |
| **Miruro** (experimental) | Search in **Browse** and open a release. | English Sub when a matching video and separate English dialogue track are available. |
| **Direct MP4** | Paste an HTTPS URL whose path ends in `.mp4` in **Link**. | The file as provided. |

AniLight's live download and playback flow still needs verification. An AniList search result alone doesn't guarantee that a video is available.

### Experimental AniLight browser

If opening an AniLight result shows **Browser verification required**, tap **Open AniLight · Experimental** to visit the site inside Aniharbour. If the app couldn't identify the release yet, search again on the website. The site may show ads. New windows, off-site navigation and website downloads are blocked.

**Close** returns to the selected title. **Retry in Aniharbour** repeats the app's request. The browser session stays separate, so seeing episodes on the website doesn't enable queued downloads. **Back to results** restores your search. See the [phone test and browsing guide](docs/anilight-webview.md).

### Search posters

Posters load as you scroll through results. If a poster is missing or still loading, the title’s first letter appears in its place. You can tap the row right away. AniWorld may need an extra title-page request to find the artwork. AniLight uses covers supplied by AniList. Miruro uses supported AniList covers found in its search results.

**Settings → Storage → Clear poster cache** removes cached artwork and cover lookups. The cache uses up to 100 MiB of private disk space. Clearing it leaves saved videos and the download queue intact. Searching still requires a connection after restarting the app.

### Filter by source

Enter a title and tap **Search all sources**. Tap a source above the search box to see only its matches. For example, after searching for *Bakuman*, tap **Miruro** to narrow the list, then **All** to restore it. You can switch while results are still loading.

To search just one catalogue, select it before submitting the title. Switching filters reuses results for the current search and requests only missing sources. Tap Search again to refresh the selected sources.

Results appear as each source responds. If several list the same title, look for the source badge and tap the row you want. For example, the AniWorld result for *Bakuman* opens a season picker, while the AniLight result opens the episodes for that release. If one source fails, you can still open results from the others.

<details>
  <summary>See Bakuman results filtered to Miruro on Android 16</summary>
  <p align="center">
    <img src="docs/images/source-filter.png" width="320" alt="All, AniWorld, AniLight and Miruro filters above Bakuman search results with Miruro selected">
  </p>
</details>

Your filter stays selected when you open a title, return to results or change the query. A fresh launch starts on **All**. This replaces the previous Unified search switch in Settings. Queued downloads keep their original source.

## Download an episode or a season

1. Open **Downloader → Browse**. Search for a title, then open a season or release. Partial searches such as `neo gen` work for *Neon Genesis Evangelion*.
2. For **one episode**, tap its title, choose a language, and tap **Queue download**. For **several episodes**, check the ones you want or tap **Select all**, then choose one language for the batch and confirm.
3. Follow progress in **Queue**. You can leave the screen while downloads run. If a language is unavailable, that episode stops and the queue continues.
4. Open **Library** from the navigation menu and tap **Open** to watch a completed video in your preferred video player.

Already have a link? Open **Downloader → Link**, paste it, and tap **Find video**. Choose a language if prompted, then tap **Queue download**. AniWorld links work with or without `/stream/`.

### English subtitles on Miruro

Open **Settings → Downloads → English subtitles** to choose your default. You can override it when queueing one episode or a batch. Each download saves one offline MP4.

- **Embed subtitles** is the default. It preserves the original video quality. Choose English in your player’s subtitle menu to show the text.
- **Burn in subtitles** makes the text permanent. It works even if your player ignores text tracks. Re-encoding takes longer, uses more battery and can reduce quality.
- When you select **Burn in subtitles**, choose a **Subtitle background**. **Black** keeps the existing dark box behind each line. **Transparent** uses white letters with a thin black outline and leaves the picture visible between them. You can change this for a single episode or batch. Queued and saved videos keep their original look.

To adjust burned-in captions, open **Settings → Downloads → English subtitles → Burn in subtitles**. Try Small, Medium or Large text at the Bottom, Raised or Top position. Switch the preview between Light and Dark to check contrast. **Reset to defaults** restores Black, Medium and Bottom while keeping Burn in enabled. Size and position apply to future jobs, including batches. Episode and batch dialogs still let you override the mode and background.

Availability is checked when the episode starts. If no matching English track is available, the job stops. If processing is interrupted, Retry can reuse the downloaded video and captions. Local encoding starts again from the first frame. See [how subtitle export works](docs/subtitle-burn-in.md).

### Managing the queue

- **Parallel downloads** in Settings lets two videos download at once. The default is one. Turning the setting off lets both active downloads finish.
- **Pause** saves progress and frees a slot. **Resume** puts the video back in the queue. Paused jobs survive a restart and stay out of **Clear stopped**.
- **Retry** attempts to reuse partial downloads after failure or interruption. For a direct MP4, paste the same link again when prompted after a restart or link expiry. Aniharbour keeps the link in memory only.
- **Cancel** discards partial data. Retrying a cancelled download starts from zero. Removing stopped entries also discards their partial data.
- In **Queue → Stopped**, **Remove** clears one entry immediately. **Clear stopped** asks for confirmation and removes only entries that were listed when the dialog opened and are still stopped. Saved videos stay in Library.
- **Batch downloads** start in catalogue order and skip matching episodes already queued, running, paused, or saved in the same language, subtitle mode and, for burned-in captions, background, size and position. To save a second copy, tap the episode title with no boxes checked.

MP4 resume needs a server that supports byte ranges and provides a matching strong ETag, which identifies the file version. Otherwise the transfer restarts.

For HLS, **Processing saved segments** means Aniharbour is rebuilding the MP4 locally. The queue keeps the paused percentage until the export catches up. The last unfinished segment can download again. For supported on-demand playlists, renewed link signatures alone no longer invalidate completed segments. A different playlist, track or server can still require new downloads.

Partial data uses private device storage until completion, cancellation or removal. HLS needs space for these segments, the temporary export and the final copy. Direct MP4s already handed to Android by a previous version keep their existing system controls.

## Library and storage

Aniharbour saves MP4s in `Movies/AniWorld/` in shared storage. In **Library**, you can preview and sort videos, tap **Open** to watch one, or use **Send** to share it. **Library → Delete** asks for confirmation before removing the file from your device.

| Video | Example path under `Movies/AniWorld/` |
| --- | --- |
| AniWorld episode | `Bakuman/Staffel 01/Bakuman-S01E05.mp4` |
| AniWorld movie | `Sample/Filme/Sample-Movie01.mp4` |
| AniLight episode | `Sample/AniLight/Sample-E05.mp4` |
| Miruro episode | `Sample/Miruro/Sample-E05.mp4` |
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

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug
```

The default tests use local fixtures. See the [feature test guide](tests/README.md) for mutation suites and device checks. To check a live source, run its command in a POSIX shell. AniLight checks search through English Sub resolution. [Miruro](tests/README.md#miruro) checks for a matching playlist and English dialogue captions. Neither check saves a video.

```sh
CHECK_ANILIGHT=1 ./gradlew :app:testDebugUnitTest --tests '*AniLightLiveTest' --rerun-tasks
CHECK_MIRURO=1 ./gradlew :app:testDebugUnitTest --tests '*MiruroLiveTest' --rerun-tasks
```

## Reporting issues

Include your Android version, app version, source, and steps to reproduce the problem. For search issues, include the query, the selected source filter, and which source showed an error. For playback issues, include the episode, language, player, and timestamp. Remove signed media links, session tokens, and personal information from any logs or screenshots.

## Credits

Aniharbour is an independent project. AniWorld provider parsing and VOE extraction were adapted from the MIT-licensed [AniWorld-Downloader](https://github.com/phoenixthrush/AniWorld-Downloader). The [upstream copyright and license notice](app/src/main/assets/upstream-license.txt) is bundled with the app.
