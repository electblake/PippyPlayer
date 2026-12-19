# Playback scope

Media3 ExoPlayer handles progressive media (such as MP4/WebM), HLS, DASH, RTSP and accessible Android media URIs. Fully opaque video with sharp edges renders directly to a SurfaceView. Lower opacity, rounded corners or soft edges use a TextureView so the video blends with the picture underneath. The window applies opacity and masks the cropped edges after zoom. Changing rendering paths keeps the same ExoPlayer and overlay window. Decoder prewarming is disabled: next-item preloading buffers compressed samples without starting a second video decoder. PiP does not request audio focus or display refresh-rate changes.

A source must use a video codec/profile supported by the device's hardware decoder. There is no software video decoder path or on-device transcoding. Audio uses Android's available decoders. A URI must be readable by the TV app; a phone's local file URI does not transfer the file. Webpages, authenticated providers, DRM services, and video-file uploads are outside this version.

Portrait, landscape, square and ultrawide videos retain their aspect ratio. Window size fits the video into the chosen percentage of the screen's width and height. Zoom enlarges/crops the video inside that window. Volume affects this player only and survives video transitions. Simultaneous playback with another app depends on the TV's decoder and memory-bandwidth capacity.

## Buffering and rendition selection

- Forward buffering targets 10–20 seconds, within a shared 32 MiB compressed-sample budget and no retained back buffer. Each active player receives at most 16 MiB or an equal share of the combined budget, whichever is smaller. Startup waits for 1.5 seconds; rebuffering defaults to 3 seconds. Media3 also considers byte limits and end of source when deciding readiness. These are targets, not guarantees or total process-memory limits.
- Up to 3 seconds of the next playlist item is preloaded only with one active player, after its current buffer is filled and within its sample budget. Multiple active players do not preload upcoming items. In-flight reads can overshoot allocation targets; these are not codec/GPU or total process-memory limits.
- HLS/DASH track selection prefers video within 1280×720 and 30 fps. This selects existing tracks; it does not resize encoded video. A single higher-resolution source still requires decoding its original resolution.
- DLNA ranks advertised HTTP video resources: largest known resolution within 1280×720 (either orientation), then smallest known resolution above that budget, then resources with unknown resolution in server order. It does not request transcoding. Frame rate is constrained for adaptive tracks, not inferred from DLNA resolution metadata.
- Only the previous, current and next items enter each ExoPlayer timeline, regardless of full playlist size. Next/Previous and automatic advancement update this window. Sorting retains the current occurrence, position and volume, including duplicate URLs.
- Pause and hide stop decoding and release sample buffers while retaining queue and position. Resume prepares that position again; it can briefly buffer.

A smaller PiP window alone does not reduce decode workload. Prebuffering absorbs delivery jitter; it cannot fix sustained insufficient bandwidth, unsupported codecs, decoder contention or corrupt frames. Test simultaneous playback on the target TV.

The overlay uses permission-based `TYPE_APPLICATION_OVERLAY` to support all nine positions. Native Android PiP is system-positioned and does not expose that control. See [Android PiP documentation](https://developer.android.com/develop/ui/views/picture-in-picture).

## Android playback settings

Open **Settings** to set the DLNA **Server address**, **Port**, and **Resume buffer after a stall (milliseconds)**. Both are saved on Android. The existing saved cache value is now the rebuffer threshold. Stop and start the PippyPlayer service from the TV app to apply a changed threshold. Thresholds greater than 10/20 seconds also raise the respective forward-buffer time targets; the byte target remains unchanged.

The last loaded source URL remains saved across Stop, remote reloads and app restarts. Stop clears playback but keeps the URL. Playback does not start automatically.

## Shared playback resources

One service-owned coordinator provides a shared playback looper, load control and sample allocator for all players. Decoders and surfaces remain independent because each video has independent playback controls. A shared HTTP factory uses Android's network connection pooling. Progressive HTTP media bytes use one 128 MiB LRU disk cache across players and service restarts. HLS, DASH and RTSP bypass this media cache so adaptive manifests remain fresh. Clear playlist cache does not clear video bytes or saved state.

## Playlist cache

Setting includes **Cache duration (hours)** (6 by default, 0 disables caching) and **Clear playlist cache**. Parsed M3U and DLNA playlists are cached in app-private storage across players and restarts. Stash GraphQL playlists stay in memory because their stream links can be session-specific. Saving or clearing a rating expires only the playlist that supplied the scene. The playing queue continues unchanged. Concurrent requests for the same resolved playlist share a single fetch. Expiry is measured from the last completed fetch and uses the current duration setting. Changing the UPnP server selects a separate cache entry.

Clear playlist cache removes only cached playlist metadata. Saved sources, display names, player settings, and playing queues remain unchanged. The next playlist load fetches fresh data; an already-running fetch does not refill a cache cleared while it was downloading. Video bytes, direct streams, and live HLS manifests are not cached by this feature. Android may reclaim the app cache.

Caching avoids repeated playlist downloads and parsing; it does not reduce the decoder resources needed by simultaneous videos or establish a fix for a device-wide freeze.

## Playback diagnostics

The TV and remote show **Loading…** during startup and **Buffering…** during refills. These indicators work with diagnostics disabled and hide during pause. They use Media3's buffering state; they do not label every decoder/rendering stall as buffering or invent a percentage.

Toggle **Debug info** on the TV or remote to see one-second samples (remote refreshes every 1.5 seconds):

- Active hardware video decoder name and selected video dimensions, MIME type and source frame rate.
- Rendered FPS and frames queued to the decoder, plus cumulative dropped buffers for the active renderer. Queued frames are not proof of successful decoding.
- Network input Mbps, including next-item preloading. Bursty reads and zero-input intervals while buffered video plays are normal.
- Actual buffered media duration, playWhenReady and playback suppression reason. Duration is Media3's total buffered media time, not allocated memory or link speed.
- A snapshot immediately before the last Resume request, also written to logcat under `PippyPlayer`. Resume does not automatically reload or retry failed media.

Disabling diagnostics stops periodic sampling. Buffering indicators and lightweight network-byte/decoder-event counters continue to operate. To investigate a stall, compare buffered duration, rendered FPS, dropped buffers and the pre-Resume state while both apps are playing.
