# English subtitles in offline MP4s

**Implemented 2 January 2027 · Miruro is experimental**

Choose **Settings → Downloads → English subtitles** to set a default. Under **Downloader → Browse → Miruro**, tap an episode or check several and choose an option for that download. Each entry remembers its own choice. A later Settings change leaves the queue alone. Both modes save one MP4 under `Movies/AniWorld/<series>/Miruro/`.

| Choice | What the viewer gets | Trade-off |
| --- | --- | --- |
| **Embed subtitles** (default) | An English track that can be turned on or off in a compatible player. The app copies the compressed video and audio. | Some players hide or ignore the track. Look for English in the player’s subtitle menu. |
| **Burn in subtitles** | English text becomes part of the picture and remains visible with player subtitles disabled. | Permanent. Re-encoding takes time, uses more battery and can reduce picture quality. |

For example, someone using *Bakuman* to practice Japanese can hide the embedded text. A viewer whose TV ignores text tracks can choose Burn in for the entire season. Both choices need temporary space for the downloaded video, the processed MP4 and the pending public copy.

## Background for burned-in captions

Choose **Burn in subtitles → Subtitle background** in Settings, or change the selection in an episode or batch dialog. The choice carries over to each job and survives a restart. The player controls the styling of embedded text.

- **Black** keeps the original translucent black rectangle behind each line. This gives white text a consistent backdrop on busy scenes. Older jobs without a background setting retain this look.
- **Transparent** leaves the scene visible between letters and lines. A thin black stroke around each white letter helps on bright frames. Busy scenes may still be harder to read.

For example, a transparent version of *Bakuman* can be queued even when a black-background copy exists. Both use the same source video and captions during a retry, but each style has its own finished file. Changing Settings cannot restyle an MP4 that has already been encoded.

## Preview, size and position

Open **Settings → Downloads → English subtitles → Burn in subtitles**. Use the Light and Dark preview controls to check contrast on the app’s local artwork. They change only the sample scene. No episode request or video encode is needed. The preview uses the same text renderer and placement rules as export, with a 16∶9 sample frame. The actual release can have a different aspect ratio, longer lines or a busier picture.

- **Font size** offers Small (80%), Medium (100%) and Large (125%) relative to the previous caption size. Long lines still wrap. Very tall blocks shrink to stay in frame.
- **Position** places the caption block 6% up from the bottom, 18% up when Raised, or 6% down from the top. The whole block moves together when dialogue overlaps.
- **Reset to defaults** restores Black, Medium and Bottom without turning off burn-in.

These frames show Large at the top, Small raised and Medium at the bottom, from left to right. All three came from the same generated video and caption text.

![Three MP4 exports showing the different caption positions and sizes](images/subtitle-positions.png)

Size and position live in Settings. The existing mode and background overrides remain available for one episode or batch. Queueing captures the current size and position for each entry. Later changes leave paused, retrying and completed jobs alone. The queue distinguishes different burn-in styles during duplicate checks and when reusing a finished private output. Medium and Bottom preserve existing output names. Embedded tracks use the player’s styling and ignore all burn-in style choices.

## Which episodes qualify

The [Miruro resolver](../app/src/main/java/io/github/bl1eaker/aniworld/MiruroRepository.kt) checks the requested episode number and looks for a video playlist and English dialogue captions from the same soft-sub provider. It reads page data without executing scripts. It checks known HTTPS hosts, provider referrers, response limits, WebVTT cues and the HLS playlist before starting video transfer. If a pair fails these checks, another provider must supply its own complete pair. The queue stores the release and episode address, language and mode. Signed media addresses stay in memory.

A search result alone cannot guarantee downloadable subtitles. Missing, malformed, forced or signs-only tracks do not qualify. The app stops the entry if it cannot find a usable pair. It never silently chooses a different output mode. AniWorld, AniLight and direct links keep their existing paths, so this feature does not draw over hard subtitles or change dubbed video.

## Processing on the phone

1. The [download service](../app/src/main/java/io/github/bl1eaker/aniworld/VideoDownloadService.kt) fetches the captions and completes the HLS export using the existing segment cache. Each queue entry has a private directory. A completed source MP4 and matching captions replace the segment cache as the recovery point.
2. A [shared timeline](../app/src/main/java/io/github/bl1eaker/aniworld/SubtitleTimeline.kt) converts standalone UTF-8 WebVTT or SRT to plain text with millisecond boundaries. A cue from 12 to 15 seconds disappears at exactly 15 seconds. Distinct simultaneous lines stack. Repeated styling layers count once. The parser bounds track size, text length and simultaneous lines. It rejects cues entirely beyond the video and allows a final cue to end up to five seconds late by clipping it to the end.
3. **Embed** uses a [small MP4 writer](../app/src/main/java/io/github/bl1eaker/aniworld/TimedTextMp4.kt) because the bundled Media3 in-app muxer writes audio and video. It copies the MP4, marks the original movie metadata as free space and appends text samples and updated metadata. Original audio and video offsets remain valid. The new track uses `tx3g`, language `eng` and empty samples for gaps. This avoids another native library and video encode. The writer targets finished, non-fragmented Media3 MP4s with bounded movie metadata. Unsupported layouts fail explicitly.
4. **Burn in** uses a [Media3 bitmap overlay](../app/src/main/java/io/github/bl1eaker/aniworld/CaptionOverlay.kt) selected by frame presentation time. The renderer wraps the text and reuses the bitmap while the caption stays the same. It clears the overlay during gaps. A single encoder slot limits heat and competing codecs. A second job may wait even with parallel downloads enabled.
5. The service checks available space, video duration and audio retention. Burn in must have rendered a caption. A validated output moves to a mode-specific ready file. Only then does the app copy it to a pending MediaStore entry and make it visible in Library.

## Recovery

| Event | What happens |
| --- | --- |
| Pause during HLS transfer | Completed compatible segments remain reusable under the existing resume rules. |
| Pause, force-stop or failure during local processing | Resume or Retry restarts the unfinished processing step from the downloaded video and captions. The encoder cannot continue from a partially encoded frame. |
| Processing fails | Retry keeps the selected mode. The failed entry also offers an explicit retry with the other mode. |
| Saving fails | The completed private output can be published again without repeating the encode. Storage estimates cannot predict the exact encoded size. |
| Cancel or remove a stopped entry | The entry loses its private checkpoint. Existing Library videos remain untouched. |
| Successful save | The saved URI is recorded and the service discards private inputs and output. |

## Limits and verification

Miruro supplies standalone WebVTT in the tested cases. The parser also accepts basic SRT fixtures. Original styling, placement, complex animation, image subtitles, segmented captions and ASS rendering are outside this implementation. Matching provider metadata cannot prove that every line is translated or synchronized.

See the [test guide](../tests/README.md#english-subtitle-export) for repeatable checks and what was verified with generated media. Full-length live episodes, low-storage failures and battery use on representative phones still need device testing.
