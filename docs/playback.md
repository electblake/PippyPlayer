# Playback scope

Media3 ExoPlayer handles progressive media (such as MP4/WebM), HLS, DASH, RTSP and accessible Android media URIs. Fully opaque video with sharp edges renders directly to a SurfaceView. Lower opacity, rounded corners or soft edges use a TextureView so the video blends with the picture underneath. The window applies opacity and masks the cropped edges after zoom. Changing rendering paths keeps the same ExoPlayer and overlay window. Decoder prewarming is disabled: next-item preloading buffers compressed samples without starting a second video decoder. PiP does not request audio focus or display refresh-rate changes.

A source must use a video codec/profile supported by the device's hardware decoder. There is no software video decoder path or on-device transcoding. Audio uses Android's available decoders. A URI must be readable by the TV app; a phone's local file URI does not transfer the file. Webpages, authenticated providers, DRM services, and video-file uploads are outside this version.

Portrait, landscape, square and ultrawide videos retain their aspect ratio. Window size fits the video into the chosen percentage of the screen's width and height. Zoom enlarges/crops the video inside that window. Volume affects this player only and survives video transitions. Simultaneous playback with another app depends on the TV's decoder and memory-bandwidth capacity.

## Buffering and rendition selection

- Forward buffering targets 10–20 seconds, within a shared 32 MiB compressed-sample budget and no retained back buffer. A single player targets up to 16 MiB, or 24 MiB when its current or enabled automatic speed reaches 3×. With multiple players, each gets an equal share of the combined budget. Startup waits for 1.5 seconds; rebuffering defaults to 3 seconds. Media3 also considers byte limits and end of source when deciding readiness. These are targets, not guarantees or total process-memory limits.
- Up to 3 seconds of the next playlist item is preloaded only with one active player, after its current buffer is filled and within its sample budget. Multiple active players do not preload upcoming items. In-flight reads can overshoot allocation targets; these are not codec/GPU or total process-memory limits.
- HLS/DASH track selection prefers video within 1280×720 and 30 fps. This selects existing tracks; it does not resize encoded video. A single higher-resolution source still requires decoding its original resolution.
- DLNA ranks advertised HTTP video resources: largest known resolution within 1280×720 (either orientation), then smallest known resolution above that budget, then resources with unknown resolution in server order. It does not request transcoding. Frame rate is constrained for adaptive tracks, not inferred from DLNA resolution metadata.
- Only the previous, current and next items enter each ExoPlayer timeline, regardless of full playlist size. Next/Previous and automatic advancement update this window. Sorting retains the current occurrence, position and volume, including duplicate URLs.
- Pause and hide stop decoding and release sample buffers while retaining queue and position. Resume prepares that position again; it can briefly buffer.

A smaller PiP window alone does not reduce decode workload. Prebuffering absorbs delivery jitter; it cannot fix sustained insufficient bandwidth, unsupported codecs, decoder contention or corrupt frames. Test simultaneous playback on the target TV.

The overlay uses permission-based `TYPE_APPLICATION_OVERLAY` to support all 15 positions. Native Android PiP is system-positioned and does not expose that control. See [Android PiP documentation](https://developer.android.com/develop/ui/views/picture-in-picture).

## Android playback settings

Open **Settings** to set the DLNA **Server address**, **Port**, and **Resume buffer after a stall (milliseconds)**. Both are saved on Android. The existing saved cache value is now the rebuffer threshold. Stop and start the PippyPlayer service from the TV app to apply a changed threshold. Thresholds greater than 10/20 seconds also raise the respective forward-buffer time targets; the byte target remains unchanged.

The last loaded source URL remains saved across Stop, remote reloads and app restarts. Stop clears playback but keeps the URL. Playback does not start automatically.

## Shared playback resources

One service-owned coordinator provides a shared playback looper, load control and sample allocator for all players. Decoders and surfaces remain independent because each video has independent playback controls. A shared HTTP factory uses Android's network connection pooling. Progressive HTTP media bytes use one 128 MiB LRU disk cache across players and service restarts. HLS, DASH and RTSP bypass this media cache so adaptive manifests remain fresh. Clear playlist cache does not clear video bytes or saved state.

## Playlist cache

Setting includes **Cache duration (hours)** (6 by default, 0 disables caching) and **Clear playlist cache**. Parsed M3U and DLNA playlists are cached in app-private storage across players and restarts. Stash GraphQL playlists stay in memory because their stream links can be session-specific. Saving or clearing a rating expires only the playlist that supplied the scene. The playing queue continues unchanged. Concurrent requests for the same resolved playlist share a single fetch. Expiry is measured from the last completed fetch and uses the current duration setting. Changing the UPnP server selects a separate cache entry.

Clear playlist cache removes only cached playlist metadata. Saved sources, display names, player settings, and playing queues remain unchanged. The next playlist load fetches fresh data; an already-running fetch does not refill a cache cleared while it was downloading. Video bytes, direct streams, and live HLS manifests are not cached by this feature. Android may reclaim the app cache.

Caching avoids repeated playlist downloads and parsing; it does not reduce the decoder resources needed by simultaneous videos or establish a fix for a device-wide freeze.

## Playback speed and buffering

Manual speed and both automatic stages use ExoPlayer's `setPlaybackSpeed` on the active and incoming players. Media3 handles late inputs and outputs. At 3× and above, PippyPlayer also checks H.264 samples before decoding through [Media3’s video renderer](https://developer.android.com/reference/androidx/media3/exoplayer/video/MediaCodecVideoRenderer). It uses the extractor’s dependency flag or [Media3’s H.264 dependency check](https://developer.android.com/reference/androidx/media3/container/NalUnitUtil) for transport streams that only mark keyframes.

PippyPlayer compares presentation timestamps with the TV’s refresh interval at renderer creation. A disposable picture within one refresh of a recent required picture can be skipped before decoding. This reduces decoder work at the expense of some intermediate pictures. Streams with only reference pictures still need full decoding. Network demand is unchanged.

Startup and rebuffering use the current playback speed. To prepare for a speed change, forward loading targets 10–20 seconds at the fastest of normal speed, the current speed and the enabled automatic stages. A longer configured rebuffer threshold extends this target. The byte target uses the same rate and remains subject to the shared budget.

The load control measures remaining playback time at the effective speed. For example, 12 seconds of buffered media last 24 seconds at 0.5×, 3 seconds at 4× and 2 seconds at 6×. Sustaining 4× on a 5 Mbps stream requires about 20 Mbps on average. A larger buffer can cover brief dips in throughput. It still drains if delivery stays below consumption.

Check `playableMs` and the buffering state when playback stalls. If data remains available, compare `queued`, `rendered`, `dropped`, `skippedInput`, `skippedOutput` and `droppedInput` to investigate decoding and presentation.

### High-speed HLS comparison, v0.67.1 → v0.67.2

One player on the API 36 x86_64 TV emulator (60 Hz, `c2.goldfish.h264.decoder`) played a local 1080p30 H.264/AAC transport stream with B pictures. Each automatic stage ran for about ten measured seconds after startup. Stage two followed 2×. Gaps use SurfaceFlinger presentation timestamps. CPU is a percentage of one core for the app process. Memory is a single PSS sample per run.

| Stage | Media seconds | Longest gap (ms) | Gaps over 80 ms | CPU (%) | PSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 3× first | 30.1 → 30.0 | 25 → 42 | 0 → 0 | 73 → 67 | 166 → 189 |
| 4× first | 33.3 → 40.0 | 183 → 37 | 15 → 0 | 113 → 70 | 167 → 190 |
| 6× first | 35.4 → 60.1 | 213 → 36 | 30 → 0 | 115 → 86 | 167 → 196 |
| 3× second | 29.9 → 30.1 | 104 → 39 | 2 → 0 | 115 → 60 | 171 → 190 |
| 4× second | 32.6 → 40.1 | 198 → 40 | 19 → 0 | 115 → 67 | 167 → 193 |
| 6× second | 34.8 → 60.1 | 198 → 41 | 32 → 0 | 119 → 85 | 168 → 194 |

At 3× in the first stage the earlier build presented about 60 frames per second and the candidate about 30. Both advanced at 3×. At 4× and 6× the reduction in long gaps came with a higher memory footprint. These short samples cannot establish sustained performance on another device, or whether memory is retained after stopping.

In a separate test, the local HLS server held segment responses for 7.4 seconds during each of the six speed transitions. No state poll reported buffering after startup. At 6× the lowest sampled playable durations were 2.49 seconds in stage one and 1.95 seconds in stage two. This tests an interruption after read-ahead, not a persistently slow source.

After each stop, allocated sample bytes returned to zero. Process PSS fell from about 196 MiB just after the sixth stop to 144 MiB five seconds later. After collection, both builds retained three player runtimes and three ExoPlayers for three configured players, two bitmaps, and no MediaCodec instances or sample allocations. This short test cannot rule out a leak during longer sessions.

### Historical comparison of v0.67.0 and v0.67.1

The v0.67.1 experiment selected every second or fourth frame when dependencies permitted.

The Google TV API 36 x86_64 emulator used `c2.goldfish.h264.decoder` with a local 1080p30 H.264 MP4, three B frames between references and AAC audio. Each row compares v0.67.0 → v0.67.1 over about ten seconds after startup. Stage two followed 2×. Gap counts come from SurfaceFlinger presentation timestamps. CPU is app process time as a percentage of one core. PSS is a single process memory sample.

| Speed and stage | Media seconds | 95th percentile gap (ms) | Gaps over 80 ms | CPU (%) | PSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1× manual | 10.0 → 10.0 | 35 → 35 | 0 → 0 | 29 → 22 | 115 → 154 |
| 2× first | 20.0 → 20.0 | 40 → 41 | 0 → 0 | 66 → 63 | 148 → 188 |
| 3× first | 30.1 → 29.9 | 44 → 42 | 0 → 1 | 105 → 80 | 158 → 196 |
| 3× second | 30.1 → 30.0 | 44 → 41 | 0 → 0 | 112 → 75 | 169 → 203 |
| 4× first | 34.9 → 39.9 | 61 → 28 | 11 → 4 | 133 → 111 | 152 → 206 |
| 4× second | 36.0 → 40.1 | 52 → 28 | 7 → 6 | 137 → 106 | 162 → 181 |
| 6× first | 37.1 → 60.1 | 99 → 36 | 23 → 2 | 140 → 97 | 179 → 206 |
| 6× second | 36.3 → 60.0 | 103 → 42 | 28 → 2 | 142 → 81 | 175 → 206 |

These are single emulator samples, sensitive to host load, display refresh and cache state. They do not predict performance on a physical TV. Only the active player ran during these samples. The 3× comparison was sensitive to load. In a separate run with selective skipping disabled at 3×, the two stages advanced 29.0 and 24.6 seconds with 8 and 21 gaps over 80 ms.

First-stage progress counters near ten seconds of playback follow. These are cumulative counts from the renderer. Queued inputs include frames still in flight. Rendered and skipped outputs describe decoded buffers. The previous release did not log separate skip counts.

| Speed | Queued | Rendered | Skipped before decode | Skipped after decode | Dropped | Playable buffer (s) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 3× | 467 | 318 | 403 | 130 | 2 | 19.2 |
| 4× | 600 | 554 | 535 | 25 | 6 | 13.9 |
| 6× | 477 | 447 | 1229 | 11 | 2 | 9.5 |

The optimized runs used less CPU at the higher speeds. PSS was 19–54 MiB higher, including 39–40 MiB at control speeds with no selective skipping. The samples include different cache and process histories, so they cannot isolate the cause. No network savings were measured. With a separate face clip, playback returned from the second stage to the selected 1.25× when faces reappeared. At 4×, a timecoded test clip tracked the playback clock with an active 48 kHz audio track. The headless emulator could not verify audible lip-sync.

## Playback diagnostics

The TV and remote show **Loading…** during startup and **Buffering…** during refills. These indicators work with diagnostics disabled and hide during pause. They use Media3's buffering state; they do not label every decoder/rendering stall as buffering or invent a percentage.

Toggle **Debug info** on the TV or remote to see one-second samples (remote refreshes every 1.5 seconds):

- Active hardware video decoder name and selected video dimensions, MIME type and source frame rate.
- Rendered FPS and frames queued to the decoder, plus cumulative dropped buffers for the active renderer. Queued frames are not proof of successful decoding.
- Network input Mbps, including next-item preloading. Bursty reads and zero-input intervals while buffered video plays are normal.
- Actual buffered media duration, playWhenReady and playback suppression reason. Duration is Media3's total buffered media time, not allocated memory or link speed.
- A snapshot immediately before the last Resume request, also written to logcat under `PippyPlayer`. Resume does not automatically reload or retry failed media.

Disabling diagnostics stops periodic sampling. Buffering indicators and lightweight network-byte/decoder-event counters continue to operate. To investigate a stall, compare buffered duration, rendered FPS, dropped buffers and the pre-Resume state while both apps are playing.
