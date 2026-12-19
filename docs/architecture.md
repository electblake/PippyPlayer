# Architecture and API

Kotlin/Compose TV launcher, foreground media playback service, Media3 ExoPlayer, one video overlay (SurfaceView for opaque sharp edges, TextureView for transparency) and ExoPlayer per player, Ktor CIO HTTP server, ZXing QR generator, and a bundled vanilla HTML/CSS/JS controller. No application recovery, retry, fallback provider, or compatibility layer is implemented.

The service owns `PlaybackResources`: one playback thread, shared `PipLoadControl`/allocator, HTTP factory and media-byte cache. Runtimes release their ExoPlayers before the service closes these resources. Player snapshots include `preparedItems` (at most three) and `sampleBytes` (the shared allocation total).

All routes are below `/<session-token>`:

| Method | Route | Purpose |
| --- | --- | --- |
| GET | `/` (without trailing slash) | Controller HTML |
| GET | `/state` | `players` array with IDs, settings and playback/debug state; `type` per player, `histories` keyed by type and a shared debug flag |
| POST | `/players` | Create a player with `type=DEFAULT`, `type=STASH_DLNA` or `type=STASH_API` and return its state |
| DELETE | `/players/{playerId}` | Release its playback engine and window, delete its settings and remove it from the player list |
| POST | `/debug` | Set shared debug visibility (`enabled`) |
| POST | `/players/{playerId}/recent-url-name` | Name a recent URL for the player type (`url`, `name`) |
| POST | `/players/{playerId}/recent-url-delete` | Remove `url` from the history for the player type |
| POST | `/players/{playerId}/config` | Update only supplied layout/audio form fields: `position`, `size`, `zoom`, `volume` |
| POST | `/players/{playerId}/source` | Load `url` with a unique `requestId`; use the player type to select the Default video/playlist, Stash DLNA or Stash API provider |
| POST | `/players/{playerId}/previous`, `/players/{playerId}/next` | Move through the queue |
| POST | `/players/{playerId}/play` | Resume |
| POST | `/players/{playerId}/pause` | Pause |
| POST | `/players/{playerId}/stop` | Clear video; keep controller running |

Positions: `TOP_LEFT`, `TOP_CENTER`, `TOP_RIGHT`, `MIDDLE_LEFT`, `MIDDLE_CENTER`, `MIDDLE_RIGHT`, `BOTTOM_LEFT`, `BOTTOM_CENTER`, `BOTTOM_RIGHT`. Settings updates preserve playback; loading a source starts a new queue. Queues and playback are in memory; restarting the service clears streams and rotates the controller URL. Player IDs and settings persist. The `playback` preferences store the `players` list, monotonic `nextPlayerId`, shared UPnP server URL, recent URLs/names grouped by player type, and debug flag. Each `player_<id>` preferences file stores its type, last URL, volume, position, size, zoom, sorting, repeat, and buffer threshold. A one-time migration copies the original single-player settings from `playback` into missing Player 1 settings. Existing per-player values are preserved, and a deleted Player 1 is not recreated. The original shared history remains available for import from TV settings.

All playback operations are scoped to `/players/{playerId}`, including `/sorting`, `/speed`, `/jump`, `/seek`, `/skip-backward`, `/skip-forward`, `/toggle-repeat`, and `/toggle-visibility`. The service creates and releases every player independently on the main thread. Each remote panel retains its own inputs and captures its player ID for asynchronous requests. Switching tabs only changes the controls shown, without changing playback. Debug is shared and displays labelled statistics for every player.

Each player retains its source-loading exception until its next source attempt. The original exception is rethrown to Ktor and its full text is exposed in that player's state; no retry or substitute source is used. The remote displays errors separately from polling status.

Stash DLNA resolves page URLs using the shared `playback.upnpServer` preference. Stash API derives its GraphQL endpoint from each page URL. The 0.12.2 migration promotes a configured Player 1 server from 0.12.0/0.12.1; otherwise it preserves the original shared server, or moves the first configured remaining player server when no shared address exists. Subsequent writes use only shared storage. Deleting players leaves the shared server intact.

Playlist sorting updates Media3's custom traversal order once, using stable media IDs to map native indices. Native item indices remain unchanged; the controller reports the queue's sorted index. This avoids one full timeline update per moved item and preserves the current media period. See [Media3 custom shuffle order](https://developer.android.com/media/media3/exoplayer/playlists#setting-a-custom-shuffle-order). The same order mechanism is used for every sorting mode and reset for each new source.

The TV loading view responds directly to playback-state and is-playing callbacks. Remote status polls run sequentially, and the current playback status is shown separately from retained request errors.

## Player ownership and request lifecycle

`PlaybackSettings` owns the shared store and player registry. `PlayerSettings` owns only one registered player's preferences. `PlayerRuntime` owns that player's engine, window, queue, and source operation. `PlayerService` routes HTTP commands to those runtimes on the main dispatcher. No player is selected implicitly when reading or changing settings.

Starting a source cancels the previous operation for that player. Stop and Delete cancel pending work before clearing or releasing the engine. A canceled operation cannot commit a queue or save a URL. Pause and Hide during loading remain effective when the source completes. Failures retain their original exception and propagate to the HTTP server.

State snapshots carry a monotonically increasing `revision`; each player also reports `sourceRevision`, `sourceRequestId`, and `sourceLoading`. Controllers reject older snapshots and use the accepted source operation's state to finish loading independently of its HTTP response. Each control sends only the changed field. Unsaved input remains local until submitted; other fields follow the server state.
