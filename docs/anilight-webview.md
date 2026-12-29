# AniLight verification inside Aniharbour

**Workflow proposal · 29 December 2026 · [Branch guide](branches.md)**

When a user taps *Madoka* and AniLight asks for browser verification, offer to open the website inside Aniharbour. Preserve the user's search so they can close the website and retry the same release. **The app can only show its own episode picker after AniLight returns episode data to the app.** Completing a browser challenge alone does not guarantee that response.

The WebView and the controls below are proposed. They have yet to be implemented or tested on Android.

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
    G -->|Open AniLight in app| I["Visit the website in WebView"]
    I -->|Close at any time| G
    G -->|Retry| B
    G -->|Back to results| J["Restore the search results"]
    H -->|Back to results| J
```

### 1. Select a release

Open **Downloader → Browse**, search for **Madoka** and tap the AniLight result. This works the same way with separate sources and unified search. Keep the query, results, scroll position, selected source and release while the request is in progress.

If episodes load normally, skip the browser entirely. The user can tap one episode or check several, choose an available English Sub or English Dub version, and confirm. A successful download moves from **Queue** to **Library**. Live AniLight download and offline playback still need verification.

### 2. Offer a choice when verification is required

Show this prompt on the selected title screen only when the response identifies a browser challenge. A plain 403, a missing release and a network timeout each need their own explanation.

> **Puella Magi Madoka Magica** · AniLight
>
> **Browser verification required**
>
> AniLight asked for a browser check. You can visit the website here, then return and retry loading the episodes. The check may only work on the website.
>
> **Open AniLight in app** &nbsp; · &nbsp; **Retry** &nbsp; · &nbsp; **Back to results**

**Retry** is available immediately. **Back to results** restores the original list, including any AniWorld matches. Neither action opens a browser.

### 3. Visit AniLight inside the app

**Open AniLight in app** opens a full-screen [Android WebView](https://developer.android.com/develop/ui/views/layout/webapps/webview). Keep **Close**, the site name, and **Reload** visible above the website. Display the selected title for reference.

| Where the request stopped | Where the browser opens |
| --- | --- |
| Matching the search result to a release, as observed for *Madoka* | The [AniLight homepage](https://anilight.live/). The user may need to search again on the website. |
| Loading episodes after the release was identified | The known, validated AniLight release page. |

AniLight controls the page and any verification it presents. The user completes the check manually. If it succeeds, they can keep browsing the website in the same view. **Reload** refreshes the website only. If the page fails to load, verification repeats, or the user cancels, **Close** remains available.

### 4. Return and retry

**Close** returns to the preserved title screen. Android Back goes to the previous web page when one exists and otherwise closes the WebView. Returning does not mark verification successful, start a download or trigger another request.

When the user taps **Retry**, [DownloadViewModel](../app/src/main/java/io/github/bl1eaker/aniworld/DownloadViewModel.kt) requests the same release and its episodes again. Disable duplicate retries while the request is running.

| Response to Retry | What the user sees |
| --- | --- |
| Episodes load | The native episode list with language and batch controls. |
| Another browser challenge | The same choices. The browser stays closed until the user opens it. |
| Access denied without a challenge | A message that AniLight denied access, with a route back to results. |
| No matching release, no episodes or a connection failure | A message specific to that outcome. The original search remains available. |

## What the first prototype should establish

An embedded browser keeps the user in Aniharbour without a companion server. The trade-off is that [Cloudflare gives embedded browsers limited support](https://developers.cloudflare.com/cloudflare-challenges/reference/supported-browsers/). A successful check grants [temporary access in the browser](https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/challenge-passage/). Aniharbour uses a separate [HTTP client](../app/src/main/java/io/github/bl1eaker/aniworld/EpisodeRepository.kt). No supported AniLight handoff to that client has been confirmed.

Keep browser data separate from the native queue. Do not copy session credentials into requests, logs or fixtures. Opening and closing the website should leave existing transfers, saved videos, source preferences and AniWorld browsing unchanged.

### Verification checklist

- [ ] **Offline tests** — Distinguish a challenge from a plain 403 and a missing release. Simulate a successful retry and a repeated challenge. Check that neither case automatically reopens the browser.
- [ ] **Phone** — Try *Madoka* in separate and unified search. Check the homepage and known-release paths, Close, Android Back, reload, cancellation, rotation and search restoration.
- [ ] **Browser result** — Record whether verification appears, whether it completes and whether the website shows the intended release and episodes.
- [ ] **Native result** — Close the website, retry and record whether Aniharbour itself loads the correct episode list. If it does, check language selection, a batch, download completion and offline playback separately.
- [ ] **Existing work** — Leave a transfer running while browsing, return to Queue and confirm that its source, progress and controls remain available.

Record the build, Android and WebView versions, title, failed step and observed outcomes. Keep private links and session values out of the report. If only the website works, describe the feature as in-app browsing. Native downloading remains unverified.
