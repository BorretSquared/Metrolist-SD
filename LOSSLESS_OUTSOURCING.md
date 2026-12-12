# Lossless Audio Outsourcing Architecture for Metrolist SD

This document outlines how to cleanly "outsource" downloaded or played tracks in **Metrolist SD** to a **legitimate lossless (FLAC / Hi-Res) audio source** so Metrolist treats and plays them identically to native downloaded songs—while falling back transparently to YouTube Music (`AudioQuality.HIGH`) whenever a lossless match isn't available.

---

## 1. Why an External Lossless Source Is Needed

- **YouTube Music's server ceiling:** YouTube Music only serves lossy audio streams:
  - Free accounts: up to ~160 kbps Opus (`itag 251`) or 128 kbps AAC (`itag 140`).
  - YouTube Music Premium: up to 256 kbps AAC (`itag 141`) or 256 kbps Opus (`itag 774`, where available).
- **Transcoding is not lossless:** Converting a downloaded YouTube Opus/AAC stream to `.flac` only increases file size without recovering lost audio detail.
- **Legitimate lossless sources:** True lossless (16-bit/44.1 kHz CD quality or 24-bit/48–192 kHz Hi-Res) must come from a lossless source you have rights to use, such as:
  1. **Local owned FLAC files on your SD card** (CD rips, Bandcamp, Qobuz, 7digital, HDtracks purchases).
  2. **A self-hosted music server** (Navidrome, Jellyfin, Plex, or any OpenSubsonic-compatible server hosting your own lossless library).
  3. **Official user-authenticated lossless APIs** where you hold an active paid subscription and valid API access.

---

## 2. How Metrolist Resolves & Plays Downloaded Songs

In `androidApp`, Metrolist's playback and download pipeline already has clean interception points:

```text
User taps Play / Download (SongItem with YouTube videoId)
  │
  ├─► LocalAudioSource (AppModule.kt)
  │     └─► AudioCacheManager.getCachedPlaybackResource(song)
  │           └─► Reads CachedAudioEntity from MusicDatabase (filePath, mimeType, fileSize)
  │           └─► Returns PlaybackResource pointing directly to local file:// or content:// URI
  │               (ExoPlayer plays it natively—never hits YouTube!)
  │
  └─► SongDownloadManager.resolvePlaybackResource(song)
        └─► DefaultStreamResolver.resolveRemote(...)  [YouTube InnerTube]
        └─► AudioCacheManager.downloadSong(song, resource)
              └─► prepareStoredAudio() -> writes file to SD card -> upserts CachedAudioEntity
```

**Key insight:** ExoPlayer (Media3) on Android natively decodes **FLAC (`audio/flac`)** (including 24-bit Hi-Res) out of the box. As long as a `.flac` file is stored on the SD card and registered in `CachedAudioEntity` under the track's Metrolist `songId` (YouTube video ID) with `mimeType = "audio/flac"` and `kind = KIND_DOWNLOAD`, Metrolist's UI, queue, lyrics, artwork, offline badge, and player will treat it identically to a native download.

---

## 3. Recommended Outsourcing Designs

### Option A: Local SD Card FLAC Override (Zero Server, Simplest)
Best if you already buy/rip FLACs and copy them onto your Galaxy A14's microSD card (e.g., `SD Card/Music/Lossless/`).

1. **Add a `LosslessLibraryIndex` component** in `androidApp`:
   - Scans a user-selected SD card folder (via SAF `DocumentTree` or `SD Card/Music/Lossless`) on startup / manual refresh.
   - Reads embedded Vorbis/FLAC tags (`TITLE`, `ARTIST`, `ALBUM`, `DURATION`, plus an optional custom `YT_VIDEO_ID` tag for 100% deterministic matching).
   - Stores a lightweight Room table or JSON index mapping `(normalizedTitle, normalizedArtist, durationSec)` → `fileUri`.
2. **Hook into `LocalAudioSource` (`AppModule.kt`):**
   - Before checking `AudioCacheManager.getCachedPlaybackResource(song)` (or right after checking native downloads), query `LosslessLibraryIndex.findMatch(song)`.
   - If a match is found, return a `PlaybackResource` with `url = match.uri.toString()`, `mimeType = "audio/flac"`, `isDirectFile = true`.
3. **Result:** Any YouTube Music track in your Metrolist playlists/library automatically plays from your local SD card FLAC file with zero network usage and zero changes to your playlists.

---

### Option B: Self-Hosted OpenSubsonic / Navidrome / Jellyfin Download Bridge
Best if you keep a large lossless library on a home PC/NAS and want Metrolist's **Download** button to pull FLACs onto your phone's SD card automatically.

1. **Define a `LosslessDownloadProvider` interface:**
   ```kotlin
   internal interface LosslessDownloadProvider {
       suspend fun resolveLossless(song: SongItem): LosslessStream?
   }

   internal data class LosslessStream(
       val url: String,
       val headers: Map<String, String> = emptyMap(),
       val mimeType: String = "audio/flac",
       val contentLengthBytes: Long? = null,
   )
   ```
2. **Implement an OpenSubsonic / Navidrome provider:**
   - Configured in Settings with your server URL + credentials/token.
   - Queries `/rest/search3.view?query=<artist> <title>&f=json` to find candidate tracks.
   - Applies strict track-matching (see Section 4 below).
   - Returns the raw lossless stream URL (`/rest/download.view?id=<trackId>` — no server-side transcoding).
3. **Hook into `SongDownloadManager.kt`:**
   - Inside `resolvePlaybackResource()` (before falling back to YouTube's `DefaultStreamResolver`):
     1. Attempt `losslessProvider.resolveLossless(song)`.
     2. If a match is returned, wrap it as a direct-file `PlaybackResource` with `mimeType = "audio/flac"`.
     3. If no match (or server unreachable), fall back seamlessly to `DefaultStreamResolver.resolveRemote(..., downloadAudioQuality())` (YouTube High).
4. **Preserve FLAC Pass-Through in `AudioCacheManager.kt`:**
   - In `prepareStoredAudio()`, add an explicit pass-through branch for `audio/flac` (and `.flac` file extension) so Metrolist does **not** try to remux or wrap it as `.opus` or `.m4a`.
   - Embed/retain cover art via `DownloadedArtwork` as usual, write the `.flac` directly to the SD card download directory, and upsert `CachedAudioEntity` with `mimeType = "audio/flac"`.

---

## 4. Accurate Track Matching (Avoiding Wrong Versions)

Because YouTube Music tracks can be album versions, radio edits, live recordings, or covers, matching by title alone causes mismatches. Use a strict multi-signal scorer:

1. **Normalize strings:** lowercase, strip diacritics, remove noise suffixes like `(Official Audio)`, `(Remastered 20xx)`, `[HD]`, and normalize `feat.` / `ft.`.
2. **Exact/high-similarity artist + title match:** Require both primary artist and track title to match (e.g., token overlap or normalized Levenshtein ≥ 0.85).
3. **Duration gate (critical):** Require `abs(candidateDurationSec - song.duration) <= 4` seconds. This immediately filters out live versions, extended mixes, and radio edits.
4. **Album tie-breaker:** If multiple candidates pass, prefer the one whose album title matches `song.album?.title`, then prefer higher bit depth / sample rate (e.g., 24-bit/96kHz > 16-bit/44.1kHz).
5. **Fallback rule:** If no candidate passes the threshold, **never guess**—fall back to YouTube Music `AudioQuality.HIGH`.

---

## 5. Playback Fidelity Tips on Samsung Galaxy A14

Even with true FLAC files on the SD card, Android's audio pipeline can introduce artifacts if misconfigured:
- **Disable Audio Normalization / Loudness Enhancer** in Metrolist settings (software loudness gain frequently clips loud masters and causes static on instrumental peaks).
- **Wired 3.5 mm jack or USB-C DAC:** Gives the cleanest playback without Bluetooth re-compression (SBC/AAC).
- **Bluetooth:** If using wireless headphones, check Developer Options / Bluetooth settings to use **LDAC** or **aptX** if your headphones support it.
- **Storage sizing:** Expect ~25–45 MB per song for 16-bit/44.1 kHz FLAC and ~80–150 MB per song for 24-bit/96 kHz Hi-Res FLAC—well within a large microSD card.
