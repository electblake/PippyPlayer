# First use

The remote's **Recent URLs** picker remembers sources played on this TV. Open it and select a previous URL to start playback immediately; use search to find a saved source. Each source you play moves to the top without duplicates. History is saved with the Android app's settings, shared across remote browsers, and retained after restarting the app. You can still type or paste a new URL at any time.

1. Install `dist/pippyplayer.apk` on an Android TV device running Android 10 or newer.
2. Open **PippyPlayer** from the TV launcher.
3. Select **Allow display over other apps**, grant access, and return.
4. Select **Start PippyPlayer**. Scan its QR code on a phone on the same LAN.
5. Enter a direct stream URL and select **Play**. Press Home on the TV.
6. Use the nine-position grid, window size (15–90%), video zoom (1–3x), and independent volume (0–100%). Pause, resume, and stop video are also available. Drag the timeline or seek backward or forward by 5 or 30 seconds within the current video. Use **Previous** and **Next** for one item or jump 5, 10 or 50 items in either direction. Each player has its own speed controls from 0.5× to 2×.
7. Return to the TV app and select **Stop PippyPlayer** to stop the server and remove all player overlays.

**Pause all** and **Hide all** are at the start of the scrolling player row. Hide all keeps playback and audio running. Press either button again to release it. Players you paused or hid individually keep those settings.

### Pause sync

To pause PippyPlayer alongside another TV app, open **Pause sync** on the TV and turn it on. Enable **PippyPlayer Pause sync** in **Accessibility settings** and **Notification access**. Android grants broad permissions through these screens. PippyPlayer uses accessibility to recognize Pause and Play/Pause without consuming the keys. Notification access lets it check the main player's media session. It does not read notification text or screen content.

Select **Test remote**, return to the main player and press Pause or Play/Pause within 30 seconds. Reopen **Pause sync** to check the last press, main player state and **Pause all** result. **Copy diagnostics** includes these checks and device details without media titles, URLs or credentials.

Sync requires the TV to deliver the key and the main player to report a paused media session within two seconds. On Android 13 or later, PippyPlayer checks the session Android targets for media keys. Earlier versions use the highest-priority active session. Hidden videos pause too. Use **Pause all** on the web remote to resume the videos that were playing. Turning off sync leaves the Android permissions in place until you revoke them in the same settings screens.

### Face visibility

1. On the TV, open **Facial Recognition** to choose a detector and recognizer. Both built-in models work offline. Use **Run test** to check the selected pair.
2. In the remote, play a video on the overlay player. Under **Facial recognition**, select **Capture face**. The leftmost face with usable landmarks becomes the reference. A frame without a face leaves the previous reference intact.
3. Select **Start auto-hide** in the remote and approve Android’s screen-sharing prompt on the TV. You can also use **Share TV screen** on the TV. Matching watches the TV display across apps. PippyPlayer protects its overlay windows from capture.
4. **Start auto-hide** turns on **Auto show/hide by face** for the selected player. The overlay stays under manual control until a face, detector and shared screen are available. It then starts hidden and appears on the first match. The 10-second hide delay starts on the first missed match and resets when the face returns. Fade-in defaults to 0 seconds and fade-out to 1 second. Set either duration to zero for an instant transition. **Hide all** takes precedence. Playback continues while automatically hidden.

**Face debug info** shows or hides markers and player names on the shared TV screen for all monitored players. On the TV you can switch markers and labels independently. Raising **Minimum face detection confidence** filters out uncertain faces before recognition. Lowering the recognition threshold requires a closer match.

Use **Stop sharing** to end the session and return to manual visibility. Other apps and system UI can appear in screen captures. Protected content is unavailable. A PiP can obscure the part of the screen it covers.

The TV saves the reference and a cropped preview in private player settings. Anyone with the remote link can view the crop. Embeddings stay on the TV. References saved before previews were added need a new capture to show a preview. **Capture face** replaces both together on success. Turn off **Auto show/hide by face** to keep the reference and stop responding to matches. **Clear face** deletes the reference and preview and turns the switch off. Stopping screen sharing pauses matching without clearing settings.

### Remote behavior

If the TV becomes unreachable, the remote checks for a connection automatically. It refreshes player controls from the TV when the connection returns. Failed commands are never replayed. Reloading the page restores the selected player, open group and scroll position when available.

Open **Debug** for the combined log. **Remote/UI**, **Server**, **Player** and **App/device** filter both the view and **Copy logs**. Filtering keeps the original history. The TV overlay switch works independently. To copy a dropped-frame message by itself, use the copy icon beside it in **Playback**.

Performer and tag results close after 15 seconds or when you tap elsewhere. Use the up chevron to dismiss results immediately or **×** to clear both the name and results.

The controller is bundled inside the APK: no hosted website, CDN, companion app, account, or internet connection is needed for controlling LAN videos. Internet streams require internet access. The controller URL contains a random session token which changes every time the service starts. Treat the QR/link as access to this session. HTTP is intended for a trusted home LAN; do not forward the controller port to the internet. Android assigns a free port on each server start; the displayed URL and QR code include that port.

If the crash report screen appears, select **App updates** to open the updater directly without starting playback. The crash report remains available until you select **Dismiss and reopen**. For installations stuck on 0.7.0, install a newer APK through Downloader over the existing app; the crash-screen update button is available from 0.7.1.

**Loop Playlist** is on by default for each player. The last video leads back to the first video in the current order. Turn it off to stop playback and release the grid position after the last video.

Use the **Repeat current video** button (repeat arrows with a **1**) to toggle looping the current video. Turn it off to resume normal playlist progression. Previous and Next still let you choose another video. Repeat is saved independently for each player.

## Multiple players

The remote opens on **Player 1**. Select **+** and choose a blue **Default Player** for video and playlist URLs, a brown **Stash DLNA Player** for UPnP browsing, an amber **Stash URL Player** for full Stash links over GraphQL or a teal **Stash Scenes Player** for saved scene filters. To [search by name](playlists.md#stash-performer-player-and-stash-tag-player), choose the purple **Stash Performer Player** or burgundy **Stash Tag Player**. For folders, choose [Stash Path Player](playlists.md#stash-path-player). Existing Stash tabs retain their settings and history as Stash DLNA players. Each player has its own playback, playlist sorting, repeat, visibility, volume, position, size, and zoom controls. Switching tabs keeps every other player running and preserves unfinished URL input. Use the pencil or trash icon inside the selected player to rename or delete it. The tabs stay visible as you scroll.

Select **Archive** to stop a player and remove its tab while keeping its name, source and settings. To restore the tab, select **+** and choose the name under **Archived players**. Playback stays stopped until you start it. If the old grid position is occupied, the restored player takes a free position.

Opening a top-level group closes the previous one, including **Debug**. Nested groups keep their state. On a touch screen, drag the handle to adjust a slider or tap the track to jump to a value.

**Playback** includes volume. **Sizing** contains size and zoom.

**Display** changes each player as you drag. **Opacity** ranges from invisible (0%) to opaque (100%, the default). Audio and remote controls stay active at 0%. **Edge softness** fades all four edges inward from the cropped window. At 0% the edges are sharp. At 100% the fade reaches halfway across the shorter side. **Fade falloff** changes the transition within that width. The default of 50% gives a linear fade. **Corner radius** rounds the window up to half its shorter side. At 100%, a square becomes a circle. Combine it with soft edges for a spotlight. Each slider has its own reset.

**Flip and Rotate** mirrors the video horizontally or vertically, then rotates it around the center of the player from −360° to 360°. The window stays fixed, so the edges of a rotated picture may be clipped. Each player keeps its own settings across videos and restarts. Reset **Rotation** to return to 0° without changing either flip.

Tap the reset icon beside a slider to restore just that value (volume 50%, size 30%, zoom 1.0× or 0% for each screen offset and crop edge). Open **Recent URLs** or **Recent selections** to replay a previous choice. **Clear playlist cache** in **Playlist** clears the shared playlist cache for all players.

Stopping a player releases its grid position. Pausing keeps the position reserved. Choose a preset to reserve a position again. When you start a new source, the player uses its previous position if free or an available position if another player has taken it.

Recent URLs and their display names are shared among players of the same type. Favourites remain shared across all types.

On Google TV, open **Settings** and find **Import recent URLs**. Choose **Migrate recent URLs to Stash URL Player**, **Migrate recent URLs to Stash DLNA Player** or **Migrate recent URLs to Default Player**. Each button copies the original list into that type without filtering links. Newer entries stay first, duplicates appear once, and existing display names take priority. You can import into multiple types.

When a playback sample detects new dropped frames, **Playback** shows the count for that interval, the playback time at sampling, the playlist item for multi-video queues, and the available video format and decoder. The last report stays visible until another drop is detected, playback stops or a new source loads. Progress sampling runs on playback state changes and every five seconds during playback.

The debug checkbox below the player controls applies to all players. Player settings and the player list survive a service restart, but videos must be started again. On the TV’s **Settings** screen, enter the DLNA **Server address** (IP or hostname only) and **Port** separately. Select **Save DLNA server** to apply them to all Stash DLNA players. Choose a player only for its buffer threshold and use **Save player buffer**. Restart the service to apply buffer changes.

Version 0.12.2 restores one shared UPnP server, preserving the address entered in Player 1 during 0.12.0/0.12.1 or the original saved shared address. Other saved single-player settings are restored into Player 1 automatically. Settings already changed in Player 1 are preserved. Install the update over the existing app without uninstalling or clearing app data; recent URL history is retained. The number of simultaneous videos supported depends on the TV’s hardware decoders.

Select **Delete player** inside a player’s controls to stop and remove that player and its saved settings. Shared recent URLs are retained. You can delete every player and use **+** to start again.

Source-loading errors remain visible in the player controls until the next source attempt, including through remote reloads. The error text is selectable so you can copy the original failure details.
