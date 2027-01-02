# Experimental AniLight browsing inside Aniharbour

**Phone test and implemented workflow · 29 December 2026 · [Branch guide](branches.md)**

## What happened on Android 16

**Opening AniLight in WebView did not restore native access.** On one phone (API 36, Android System WebView 159.0.8154.107), the website reached the *Puella Magi Madoka Magica* release page. Aniharbour’s native lookup received a [Cloudflare challenge](https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/) on all three attempts.

| When the native client ran | Result |
| --- | --- |
| Before the first WebView visit | AniList found the title. AniLight returned HTTP 403 during release lookup. |
| After opening the release and reloading it in WebView | The same lookup returned HTTP 403 while the website was open. |
| After restarting the test app, before reopening WebView | The lookup still returned HTTP 403. |

The isolated test app used the repository from `a72a325` and checked the response header before handling HTTP errors. It kept the browser and native sessions separate. WebView reported three main-page HTTP 503 responses during the first visit and blocked one new window or external navigation. Those counters do not identify the cause of the 503s. The test app was removed afterward. The installed Aniharbour app stayed in place.

**Recommendation.** Treat WebView as optional website browsing. The native client never received episode data, so the test could not exercise language selection, downloads or offline playback. A single phone and release cannot establish reliability across devices.

## How it works

If AniLight requests verification, Aniharbour offers an optional website visit and keeps the selected title open underneath. **The app can only show its own episode picker after AniLight returns episode data to the app.** Completing a browser challenge alone does not guarantee that response.

## Why the title appears before the error

AniList supplies the search results. When the user selects an AniLight row, [AniLightRepository](../app/src/main/java/io/github/bl1eaker/aniworld/AniLightRepository.kt) asks AniLight to match the AniList ID to a release. Only then can it request episodes.

On 29 December, the *Madoka* lookup returned HTTP 403 and an HTML page carrying [Cloudflare's verification header](https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/). The live *Bakuman* test also received a 403 at release lookup. At this point the app has a title but still lacks an AniLight release address. Episode availability remains unknown.

## From search to the download queue

```mermaid
flowchart TD
    A["Search Madoka and tap the AniLight result"] --> B["Look up the release and load episodes"]
    B --> C{"What did the app receive?"}
    C -->|Episodes| D["Show Aniharbour's episode picker"]
    D --> E["Select episodes and language"]
    E --> F["Confirm download and follow progress in Queue"]
    C -->|Browser challenge| G["Show verification options"]
    C -->|Other error| H["Explain the error and keep the title open"]
    G -->|Open AniLight · Experimental| I["Visit the website in WebView"]
    I -->|Close at any time| G
    G -->|Retry| B
    G -->|Back to results| J["Restore the search results"]
    H -->|Back to results| J
```

### 1. Select a release

Open **Downloader → Browse**, search for **Madoka** and tap the AniLight result. The result is available under the **All** and **AniLight** filters when AniList returns a match. Aniharbour keeps the query, results, scroll position and selected release while you browse.

If episodes load normally, skip the browser entirely. The user can tap one episode or check several, choose an available English Sub or English Dub version, and confirm. A successful download moves from **Queue** to **Library**. Live AniLight download and offline playback still need verification.

### 2. Offer a choice when verification is required

The [response check](../app/src/main/java/io/github/bl1eaker/aniworld/AniLightVerification.kt) looks for the challenge header during release or episode lookup. A plain 403, missing release or network timeout gets a separate explanation.

<img src="images/anilight-verification.png" width="320" alt="Madoka title screen offering experimental AniLight browsing, manual retry and a return to results">

**Retry in Aniharbour** is available immediately. **Back to results** restores the original list, including any AniWorld matches. Neither action opens a browser.

### 3. Visit AniLight inside the app

**Open AniLight · Experimental** opens a full-screen [Android WebView](https://developer.android.com/develop/ui/views/layout/webapps/webview). The toolbar keeps **Close**, the domain, the selected title and **Reload** visible. The [browser activity](../app/src/main/java/io/github/bl1eaker/aniworld/AniLightBrowserActivity.kt) restricts top-level navigation to HTTPS on anilight.live. It disables new windows, website downloads and local file access. Ads within the page can still appear.

| Where the request stopped | Where the browser opens |
| --- | --- |
| Matching the search result to a release, as observed for *Madoka* | The [AniLight homepage](https://anilight.live/). The user may need to search again on the website. |
| Loading episodes after the release was identified | The known, validated AniLight release page. |

AniLight controls the page and any verification it presents. The user completes the check manually. If it succeeds, they can keep browsing the website in the same view. **Reload** refreshes the website only. If the page fails to load, verification repeats, or the user cancels, **Close** remains available.

### 4. Return and retry

**Close** returns to the preserved title screen. Android Back goes to the previous web page when one exists and otherwise closes the WebView. Returning does not mark verification successful, start a download or trigger another request.

When the user taps **Retry in Aniharbour**, [DownloadViewModel](../app/src/main/java/io/github/bl1eaker/aniworld/DownloadViewModel.kt) retries the failed step. If the release is already known, it loads the episodes directly. The prompt disappears while the request runs, and duplicate retries are ignored.

| Response to Retry | What the user sees |
| --- | --- |
| Episodes load | The native episode list with language and batch controls. |
| Another browser challenge | The same choices. The browser stays closed until the user opens it. |
| Access denied without a challenge | A message that AniLight denied access, with a route back to results. |
| No matching release, no episodes or a connection failure | A message specific to that outcome. The original search remains available. |

## Limits and remaining checks

An embedded browser keeps the user in Aniharbour without a companion server. The trade-off is that [Cloudflare gives embedded browsers limited support](https://developers.cloudflare.com/cloudflare-challenges/reference/supported-browsers/). A successful check grants [temporary access in the browser](https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/challenge-passage/). Aniharbour uses a separate [HTTP client](../app/src/main/java/io/github/bl1eaker/aniworld/EpisodeRepository.kt). No supported AniLight handoff to that client has been confirmed.

The app leaves website data in Android WebView. It never copies browser credentials into the native queue. Only the browser runs website scripts, and the page has no JavaScript interface to the app.

See the [feature tests and remaining device checks](../tests/README.md#anilight-verification) for the verification record.
