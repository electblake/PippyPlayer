# First use

The remote's **Recent URLs** picker remembers sources played on this TV. Open it and select a previous URL to start playback immediately; use search to find a saved source. Each source you play moves to the top without duplicates. History is saved with the Android app's settings, shared across remote browsers, and retained after restarting the app. You can still type or paste a new URL at any time.

1. Install `dist/pippyplayer.apk` on an Android TV device running Android 10 or newer.
2. Open **PippyPlayer** from the TV launcher.
3. Select **Allow display over other apps**, grant access, and return.
4. Select **Start PippyPlayer**. Scan its QR code on a phone on the same LAN.
5. Enter a direct stream URL and select **Play**. Press Home on the TV.
6. Choose a position from the 5×3 grid (1 at the top left, 8 in the center, 15 at the bottom right). Adjust window size (15–90%), video zoom (1–3x), and independent volume (0–100%). Pause, resume, and stop video are also available. Drag the timeline or seek backward or forward by 5 or 30 seconds within the current video. Use **Previous** and **Next** for one item or jump 5, 10 or 50 items in either direction. The playback speed menu above Volume shows the current rate and lets you select 0.5× to 6×.
7. Return to the TV app and select **Stop PippyPlayer** to stop the server and remove all player overlays.

**Pause all** and **Hide all** are at the start of the scrolling player row. Hide all keeps playback and audio running. Press either button again to release it. Players you paused or hid individually keep those settings.

### Pause sync

To pause PippyPlayer alongside another TV app, open **Pause sync** on the TV and turn it on. Enable **PippyPlayer Pause sync** in **Accessibility settings** and **Notification access**. Android grants broad permissions through these screens. PippyPlayer uses accessibility to recognize Pause and Play/Pause without consuming the keys. Notification access lets it check the main player's media session. It does not read notification text or screen content.

Select **Test remote**, return to the main player and press Pause or Play/Pause within 30 seconds. Reopen **Pause sync** to check the last press, main player state and **Pause all** result. **Copy diagnostics** includes these checks and device details without media titles, URLs or credentials.

Sync requires the TV to deliver the key and the main player to report a paused media session within two seconds. On Android 13 or later, PippyPlayer checks the session Android targets for media keys. Earlier versions use the highest-priority active session. Hidden videos pause too. Use **Pause all** on the web remote to resume the videos that were playing. Turning off sync leaves the Android permissions in place until you revoke them in the same settings screens.

### Manual face capture

On the TV, open **Facial Recognition** to select detection and recognition models. The built-in pair works offline. Download optional models on the TV before using them. **Test models with photos** checks the selected models and thresholds against bundled images.

Play a video in the selected player. In its remote **Face Detection** group, choose **Capture face**. The leftmost face with usable landmarks becomes the saved reference. A successful recapture replaces the reference and preview together. A frame without a usable face leaves them unchanged. **Clear face** removes both.

The TV stores each player's embedding and cropped preview in private settings. Anyone with the remote link can see the preview. Embeddings stay on the TV. Saved references without a preview need another capture to show a crop.

Upgrading to 0.49.0 keeps models, references and previews. TV screen sharing and automatic face-based visibility have been removed. Saved faces do not control visibility.

Enable **Auto-skip unmatched faces** to advance when a player shows only unmatched faces for **Skip delay (seconds)**, initially 3 seconds. A match or a frame without a usable face resets the delay. The player follows its filtered playlist and loops only if another eligible video exists. Otherwise it pauses at the last item. Clearing the saved face turns off auto-skip. Automatic speed runs independently.

### Remote behavior

After two failed state checks, **TV server unavailable** replaces the controls. Each check times out after five seconds. The remote checks automatically, or tap **Check connection**. Controls return with fresh TV state. Failed commands are never replayed. If the service restarts, open its new QR link.

Under **Debug**, **Copy server logs** requests the latest redacted TV events. **Copy remote logs** copies browser errors from this tab. Each button reads **Copied** for three seconds after a successful copy.

While connected, the remote periodically keeps the latest redacted TV events in memory even with **Debug** closed. During an outage, review the capture time and logs before reloading or closing the tab. **Send logs** shares the TV report and separate browser errors through the system share sheet or saves a text file on browsers without sharing. The TV can be offline.

Performer and tag results close after 15 seconds or when you tap elsewhere. Use the up chevron to dismiss results immediately or **×** to clear both the name and results.

The controller is bundled inside the APK: no hosted website, CDN, companion app, account, or internet connection is needed for controlling LAN videos. Internet streams require internet access. The controller URL contains a random session token which changes every time the service starts. Treat the QR/link as access to this session. HTTP is intended for a trusted home LAN; do not forward the controller port to the internet. Android assigns a free port on each server start; the displayed URL and QR code include that port.

Open **App updates** to review the stable releases since your installed version, newest first. Use the D-pad to scroll through the notes. **Download and install update** installs the latest release directly.

If the crash report screen appears, select **App updates** to open the updater directly without starting playback. The crash report remains available until you select **Dismiss and reopen**. For installations stuck on 0.7.0, install a newer APK through Downloader over the existing app; the crash-screen update button is available from 0.7.1.

In **Playlist**, **Loop Playlist** is on by default for each player. The last video leads back to the first video in the current order. Turn it off to stop playback and release the grid position after the last video.

Turn on **Crossfade** below **Loop Playlist** to blend the picture and sound into the next video. It starts off for each player. The blend lasts one second, or less for short clips. It also runs from the last video to the first when looping. **Display** opacity applies to the combined picture. During the transition, the player uses a second video decoder.

Use the **Repeat current video** button (repeat arrows with a **1**) to toggle looping the current video. Turn it off to resume normal playlist progression. Previous and Next still let you choose another video. Repeat is saved independently for each player.

## Multiple players

The remote opens on **Player 1**. Select **+** and choose a blue **Default Player** for video and playlist URLs, a brown **Stash DLNA Player** for UPnP browsing, an amber **Stash URL Player** for full Stash links over GraphQL or a teal **Stash Scenes Player** for saved scene filters. To [search by name](playlists.md#stash-performer-player-and-stash-tag-player), choose the purple **Stash Performer Player** or burgundy **Stash Tag Player**. For folders, choose [Stash Path Player](playlists.md#stash-path-player). Existing Stash tabs retain their settings and history as Stash DLNA players. Each player has its own playback, playlist sorting, repeat, visibility, volume, position, size, and zoom controls. Switching tabs keeps every other player running and preserves unfinished URL input. Use the pencil or trash icon inside the selected player to rename or delete it. The tabs stay visible as you scroll.

Select **Archive** to stop a player and remove its tab while keeping its name, source and settings. To restore the tab, select **+** and choose the name under **Archived players**. Playback stays stopped until you start it. If the old grid position is occupied, the restored player takes a free position.

Opening a top-level group closes the previous one, including **Debug**. Nested groups keep their state. On a touch screen, drag the handle to adjust a slider or tap the track to jump to a value.

In **Playback**, turn on **Change speed when no face is visible** to use a different speed during stretches without faces. Choose a speed and enter a delay in half-second steps. Use − and + to adjust either delay. The defaults are 2× and one second. Turn on **Second speed change** to switch again after an additional delay. It defaults to 3× five seconds after the first change. Any face cancels the wait. Two consecutive detections restore the speed selected above Volume, including changes you make during automatic playback. The speed overlay appears only while automatic playback changes the selected speed. Automatic speeds range from 0.5× to 6×.

Only the playing video is checked. This works without a saved face or screen sharing and leaves visibility unchanged.

**Playback** includes volume. **Sizing** contains size and zoom.

Tap the link icon beside a setting in **Position**, **Sizing**, **Display**, **Overlays**, **Cropping** or **Flip and Rotate** to link that setting for the selected player. The first player sets the shared value. Each player that joins adopts it. Edits and resets affect only linked players. Unlinking keeps the current value. New players start unlinked. Restoring an archived player rejoins its saved links.

In **Position**, use **−5%**, **−1%**, **+1%** or **+5%** to adjust an offset in percentage points. Each player keeps its own grid position.

**Display** changes each player as you drag. **Opacity** ranges from invisible (0%) to opaque (100%, the default). Audio and remote controls stay active at 0%. **Edge softness** fades all four edges inward from the cropped window. At 0% the edges are sharp. At 100% the fade reaches halfway across the shorter side. **Fade falloff** changes the transition within that width. The default of 50% gives a linear fade. **Corner radius** rounds the window up to half its shorter side. At 100%, a square becomes a circle. Combine it with soft edges for a spotlight. Each slider has its own reset.

Open **Advanced** under **Edge softness** or **Fade falloff** to edit each edge. Turn on **Per edge** to apply those values. Turn it off to use the shared slider. Each player remembers its own settings. Opening or closing **Advanced** leaves them unchanged. Each edge has its own link. Linking an edge leaves **Per edge** unchanged on every player.

In **Overlays**, use each switch to show or hide the rating or playback speed. Rating controls appear on players that support ratings. Each overlay has its own opacity slider and numbered grid inside the visible video window. Positions run from 1 (top left) to 9 (bottom right). Ratings start at 9 and speed at 3 (top right). The player’s Display opacity still applies to both.

Link **Show rating overlay** to show or hide stars together. Each player displays its own video’s rating.

**Flip and Rotate** mirrors the video horizontally or vertically, then rotates it around the center of the player from −360° to 360°. The window fits the rotated picture, including its crop, rounded corners and softened edges. Each player keeps its own settings across videos and restarts. Tap **−45°** or **+45°** to rotate from the current angle. Two taps turn the video by 90°. Reset **Rotation** to return to 0° without changing either flip.

Tap the reset icon beside a slider to restore just that value (volume 50%, size 30%, zoom 1.0× or 0% for each screen offset and crop edge). Open **Recent URLs** or **Recent selections** to replay a previous choice. **Clear playlist cache** in **Playlist** clears the shared playlist cache for all players.

Stopping a player releases its grid position. Pausing keeps the position reserved. Choose a preset to reserve a position again. When you start a new source, the player uses its previous position if free or an available position if another player has taken it.

Recent URLs and their display names are shared among players of the same type. Favourites remain shared across all types.

On Google TV, open **Settings** and find **Import recent URLs**. Choose **Migrate recent URLs to Stash URL Player**, **Migrate recent URLs to Stash DLNA Player** or **Migrate recent URLs to Default Player**. Each button copies the original list into that type without filtering links. Newer entries stay first, duplicates appear once, and existing display names take priority. You can import into multiple types.

Dropped frames are recorded in the server’s playback progress events. Enable **Debug info on TV and remote** for periodic samples.

The debug checkbox below the player controls applies to all players. Player settings and the player list survive a service restart, but videos must be started again. On the TV’s **Settings** screen, enter the DLNA **Server address** (IP or hostname only) and **Port** separately. Select **Save DLNA server** to apply them to all Stash DLNA players. Choose a player only for its buffer threshold and use **Save player buffer**. Restart the service to apply buffer changes.

Version 0.12.2 restores one shared UPnP server, preserving the address entered in Player 1 during 0.12.0/0.12.1 or the original saved shared address. Other saved single-player settings are restored into Player 1 automatically. Settings already changed in Player 1 are preserved. Install the update over the existing app without uninstalling or clearing app data; recent URL history is retained. The number of simultaneous videos supported depends on the TV’s hardware decoders.

Select **Delete player** inside a player’s controls to stop and remove that player and its saved settings. Shared recent URLs are retained. You can delete every player and use **+** to start again.

Source-loading errors remain visible in the player controls until the next source attempt, including through remote reloads. The error text is selectable so you can copy the original failure details.
