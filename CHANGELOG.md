# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.73.0] - 2026-12-22

### Added

- Added each player's current video title above the playback slider in the remote. The title stays visible after playback stops or ends. Videos without a title show the filename.

## [0.72.0] - 2026-12-22

### Changed

- Made **Play all** resume paused players and restart each stopped player's last playlist, even after an app restart. Players without a selection stay idle.

### Fixed

- Fixed **Play** in Playback so it restarts the last selected playlist after **Stop** or **Stop all**.
- Fixed the remote toolbar to show **Pause all** only while at least one player is playing.

## [0.71.0] - 2026-12-22

### Added

- Added a local build option (`-PselfUpdater=false`) that omits GitHub updates and the permission to install APKs. Standard builds still include updates.

### Changed

- Centered the Remote control heading above the QR code on the TV home screen.

## [0.70.1] - 2026-12-22

### Changed

- Made the remote QR code smaller and centered it between the heading and URL.
- Grouped TV settings under one Save button. Switching players now keeps unsaved buffer edits for each player.

### Removed

- Removed the TV home screen’s Debug info button. The web remote still has the Debug switch and logs.

### Fixed

- Kept the keyboard closed until a field is selected and kept the active field and its label above the keyboard.
- Preserved unrelated settings when saving edits and masked the saved Stash API key.

## [0.70.0] - 2026-12-22

### Added

- Added **Stop all** to stop every player, including paused players, while keeping tabs and settings.
- Added a **Control groups** menu to show, hide, and reorder groups across player tabs. The browser remembers the layout for each TV address. **Reset to defaults** restores the original layout.

### Changed

- Changed the global pause button to show a Play icon and **Resume all** when paused.
- Moved the player tabs below the toolbar on narrow screens to keep all actions within reach.

## [0.69.0] - 2026-12-22

### Added

- Added **Audio Detection** to the remote. Each player can set separate volume levels and confidence thresholds for music and talking. Music takes priority when both are present.
- Added a one-time, on-device audio check near the start of each video. Each video starts at the player's regular volume. Both detection options are off by default.

## [0.68.0] - 2026-12-21

### Removed

- Retired Pause Sync. PippyPlayer no longer listens for media keys or checks other apps’ playback sessions. Use **Pause all** on the web remote to pause and resume players.

## [0.67.2] - 2026-12-21

### Fixed

- Reduced stutter at 3×, 4× and 6× on H.264 videos, including HLS streams with disposable frames.
- Buffered ahead for automatic speed changes and the return from slow motion. A single player can use its 24 MiB fast-playback allowance before switching speeds.
- Released temporary face detection images as soon as playback speed analysis finished.

## [0.67.1] - 2026-12-21

### Fixed

- Reduced stutter at 3×, 4× and 6× by skipping disposable video frames before decoding when the stream identifies them. Audio and playback timing stay on the original timeline.

## [0.67.0] - 2026-12-21

### Changed

- Renamed Pause sync to Remote control settings on Android TV. Setup now requests only missing permissions and turns on Pause sync after both grants.
- Enlarged and centered the remote QR code on the TV home screen and kept the full address selectable below it.

### Removed

- Removed the remote test, diagnostic report and connection readouts from Pause sync settings.

## [0.66.0] - 2026-12-21

### Added

- Added a connection screen with automatic and manual checks, the last connection time and a shareable snapshot of redacted TV logs.

### Changed

- Replaced the combined Debug log viewer and filters with separate buttons for copying server and remote logs.

### Removed

- Removed the TV diagnostic log viewer from the main menu and crash screen.
- Removed dropped-frame messages from player controls. Server logs retained the playback counters.

## [0.65.1] - 2026-12-21

### Fixed

- Reset automatic pan and zoom between playlist items and preserved each video’s proportions during crossfades.
- Moved video frame capture off the main thread so face detection no longer blocks remote input while waiting for a texture copy.
- Kept automatic playback speed through buffering and allowed a single player at 3× or faster to use more of the shared buffer.

## [0.65.0] - 2026-12-20

### Added

- Added per-player easing options for automatic pan and zoom in Person Detection.

### Changed

- Updated Auto-center to aim for the upper third of the frame at head level and use only the extra zoom needed to center the person while keeping their body in view.

## [0.64.2] - 2026-12-20

### Fixed

- Fixed a crash when starting person detection or auto-centering that stopped playback and disconnected the remote.

## [0.64.1] - 2026-12-20

### Fixed

- Centered the PippyPlayer logo in Google TV’s Your apps row and darkened the blue-to-purple background so both play symbols stand out.

## [0.64.0] - 2026-12-20

### Added

- Added horizontal and vertical pan controls with independent resets under **Sizing**.
- Added **Auto-center** and a per-player animation duration under **Person Detection**. Turning it off restores the manual framing.

### Fixed

- Fixed **Default playback speed** so it keeps the manual selection during automatic speed changes. Playback resumes at the latest manual choice.

## [0.63.0] - 2026-12-20

### Added

- Added **Show person bounds** under **Person Detection** for each player. It draws a single outline around detected people without changing the framing.
- Bundled landscape and general person segmentation models for offline playback.

## [0.62.0] - 2026-12-20

### Added

- Added a scrollable history to **App updates**. Review every stable release since your installed version, newest first, and install the latest update directly.

## [0.61.0] - 2026-12-20

### Added

- Added − and + buttons to adjust both automatic speed delays in half-second steps. Preserved saved delays.

### Changed

- Replaced the playback speed buttons with a menu above Volume. It shows the current speed from 0.5× to 6× and remembers the manual choice during automatic changes.
- Centered the playlist counter between elapsed time and duration below the scrubber.

## [0.60.0] - 2026-12-20

### Added

- Added a link button for the playback speed overlay switch.

### Changed

- Made links independent for each player and setting. Joining a link adopts its current value. Unlinking keeps that value.
- Preserved existing links on upgrade. New players start unlinked, and restored players rejoin only their saved links.
- Updated link icons and accessible labels to reflect the selected player across tabs and remotes.

## [0.59.0] - 2026-12-20

### Added

- Added **Auto-skip unmatched faces** to Face Detection with a separate delay for each player, initially 3 seconds. A matching face or a frame without faces resets the timer.
- Kept automatic skips in playlist order with rating exclusions, tag filters and looping. Logged the player and elapsed mismatch time in Debug.

## [0.58.0] - 2026-12-20

### Added

- Added an Overlays group with separate visibility switches, opacity sliders and numbered 3×3 position grids for ratings and automatic playback speed.
- Saved each overlay’s appearance per player and kept its position relative to the visible window after cropping or resizing.

### Changed

- Moved Show rating overlay from Display to Overlays and preserved its saved state and links across players.

## [0.57.0] - 2026-12-20

### Added

- Added a second optional speed change after a further delay without faces. Each player defaults to 3× after five additional seconds.
- Added 2.5×, 3×, 4× and 6× to both automatic speed menus.
- Displayed the automatic speed at the top right of the video while it differs from the manual speed.

### Changed

- Grouped automatic speed settings above the manual speed buttons in Playback and removed the duplicate speed readout.

### Fixed

- Kept edits to speed delays from submitting or blocking the playlist form.

## [0.56.0] - 2026-12-20

### Added

- Added an optional playback speed for stretches without faces. Each player saves its own speed and delay, initially 2× after one second.
- Showed the current speed in Playback and restored the selected speed after two consecutive face detections. Detection uses only the playing video and needs no saved face or screen sharing.

## [0.55.0] - 2026-12-20

### Added

- Added a Crossfade switch under Loop Playlist. Each player saves its own choice, with crossfading off by default.
- Blended video and audio across automatic playlist transitions, including the loop back to the first video. The combined picture keeps the player's opacity.

### Changed

- Renamed the remote’s Facial recognition group to Face Detection.
- Replaced the four rotation presets with −45° and +45° steps. Each tap adjusts the current angle.

### Fixed

- Rotated the crop and edge effects with the video and resized the player window to keep the corners visible.
- Disabled accidental text selection on remote controls while keeping text fields editable.

## [0.54.0] - 2026-12-20

### Added

- Added independent links for crop edges, flips, rotation, opacity, corner radius, edge softness and fade falloff. Each advanced edge can be linked separately.
- Added a link for rating overlay visibility. Each player keeps its own video’s rating.
- Added −180°, −90°, +90° and +180° presets beside the rotation slider.

## [0.53.0] - 2026-12-20

### Added

- Added independent links for size, zoom and each screen offset. Linked edits and resets apply to all players without changing grid positions.
- Saved links and their values on the TV so new players inherit the current settings.
- Added −5%, −1%, +1% and +5% buttons for each screen offset.

## [0.52.0] - 2026-12-20

### Changed

- Switching player tabs keeps the same group open and the same control in view. This includes Favourites and both Advanced sections.
- The Per edge switches now control whether each player uses individual edge settings. You can open Advanced to edit those settings without applying them.

### Fixed

- Opening a control group after scrolling keeps its heading and first controls visible below the player tabs.
- Enabling Per edge for the first time preserves edits made while it was off.

## [0.51.0] - 2026-12-20

### Changed

- Expanded **Position** to a 5×3 grid for all player types. Buttons 1–15 replace the arrows. Existing players keep their saved locations.
- Updated automatic placement to use all 15 positions and release them when players move or stop.

## [0.50.0] - 2026-12-20

### Added

- Added independent **Advanced** switches for **Edge softness** and **Fade falloff** in Display. Each player remembers the width and curve for each edge.

### Changed

- Replaced the white background behind the Google TV launcher logo with a purple and blue gradient. The same adaptive icon appears in the Google TV installer.

## [0.49.0] - 2026-12-20

### Changed

- Moved **Loop Playlist** to Playlist and **Show rating overlay** to Display.
- Moved Volume below playback speed as the last control before playback messages.

### Removed

- Removed TV screen sharing, live face tracking, the shared screen test, face overlays and automatic player visibility. Upgrades retain manual face capture, saved references, previews, installed models and the photo test.

## [0.48.0] - 2026-12-20

### Added

- Added **Stop sharing** to the remote's Debug section.
- Added the time since the last screen update and the percentage of black samples to tracking diagnostics.

### Changed

- Made **Auto show/hide by face** request screen sharing when a saved face is available. Removed the separate start button.
- Limited face scans to once per second and left processing time between slow scans.

### Fixed

- Stopped screen sharing when the last tracking task ends and ignored late approvals for canceled requests.
- Rechecked the current frame after tracking settings change, even when playback is paused.

## [0.47.0] - 2026-12-20

### Added

- Added **Test shared screen** to Facial Recognition on the TV. Swap the sample faces to check whether the match follows the correct person.
- Added live frame, face and match counts to the TV and remote.

### Changed

- Moved screen sharing to **Facial Recognition** on the TV and renamed the photo-only test **Test models with photos**.
- Moved face tracking to the remote's shared **Debug** section. Outlines and identity labels now have separate switches. Enabling either requests TV approval when screen sharing is off.

### Fixed

- Fixed tracking so it outlines all detected faces even with no players or saved faces.
- Fixed tracking getting stuck when restarted on a still screen.

## [0.46.0] - 2026-12-19

### Added

- Added **Start auto-hide** and live face matching status to the remote. Screen sharing requires approval on the TV.
- Added saved face previews to each player in the remote and to Facial Recognition on the TV.
- Added **Face debug info** in the remote to show or hide face markers and identity labels across the TV. The TV also has individual switches.
- Added separate detection confidence controls for supported detectors and clarified the recognition threshold.

### Changed

- Moved Facial recognition between Position and Sizing in the remote.
- Replaced fade switches with durations. Hide delay now defaults to 10 seconds, fade-in to 0 and fade-out to 1. Saved durations take precedence. Each field has minus and plus buttons.

### Fixed

- Prevented pending settings writes from restoring a deleted player’s preferences.

## [0.45.1] - 2026-12-19

### Fixed

- Kept all facial recognition controls visible and editable before face capture, including both fade durations.
- Saved **Auto show/hide by face** per player even when setup is incomplete. Matching starts when a face, detector and shared TV screen are available.
- Added inline messages for missing setup steps.

## [0.45.0] - 2026-12-19

### Added

- Added an offline **Facial Recognition** test on Android TV with a configurable match threshold, highlighted matches and per-face distances.
- Added face test timings and run IDs to the TV and web remote diagnostic logs.
- Added optional YuNet, RetinaFace and BlazeFace detectors and a second MobileFaceNet recognizer on Android TV.
- Added model downloads and separate match thresholds for each recognizer.
- Added **Capture face** and **Clear face** in the web remote. Capturing again replaces the saved face. Each player can turn off **Auto show/hide by face** without clearing it.
- Added automatic overlay visibility with a hide delay, independent fades and live matching diagnostics.
- Added **Share TV screen** for on-device face matching across apps, with PippyPlayer overlays excluded from matching.

### Fixed

- Applied the hide delay when the shared display becomes unavailable.
- Prevented a previous video’s last frame from triggering a match during source changes.
- Allowed the TV menu to open without an active IPv4 connection.

## [0.44.0] - 2026-12-19

### Changed

- Updated the Android TV and Google TV launcher artwork, app screens and updater with the purple and blue PippyPlayer branding and brighter focus indicators.
- Updated the web remote’s light and dark themes while preserving all seven player colors.
- Added the gradient logo and wordmark to the README.

### Fixed

- Hid older release notes when the installed app is up to date.
- Fixed garbled text in Settings and removed empty status rows.

## [0.43.0] - 2026-12-19

### Added

- Added a copy button beside dropped-frame messages in **Playback**.
- Added source filters to the combined, chronological **Debug** log. **Copy logs** includes only the selected sources.

### Changed

- Opened the log viewer automatically with **Debug**, independently of the TV overlay.
- Kept technical failure details in **Debug**, grouped repeated events and redacted credentials and sensitive URLs.

### Fixed

- Restored the selected player, open control group and scroll position after reloading the remote.
- Restored automatic updates after a lost connection without replaying failed commands. The remote now shows one connection notice until the TV responds.

## [0.42.0] - 2026-12-19

### Added

- Added optional **Pause sync** on Android TV. Pause or Play/Pause on the TV remote can now pause all PippyPlayer videos, including hidden ones, when the main player pauses.
- Added connection checks, a remote button test and copyable diagnostics to **Pause sync**.

## [0.41.0] - 2026-12-19

### Added

- Added **Flip and Rotate** to every player. Mirror video horizontally or vertically and rotate it from −360° to 360° during playback. Each player keeps its settings across videos and restarts.

## [0.40.0] - 2026-12-19

### Added

- Added **Filter by tag** to Stash playlists with scene tags. Include or exclude a tag without changing the original playlist order.
- Added **Show rating overlay** to hide or show each Stash player's stars on the TV independently of the remote.

### Changed

- Renamed the selection group to **Playlist** across all player types.
- Restored buttons to seek backward or forward by 5 or 30 seconds within the current video.

## [0.39.0] - 2026-12-19

### Added

- Added **Corner radius** and **Fade falloff** to each player's **Display** controls. Combine rounded corners with soft edges for a spotlight effect.

### Changed

- Changed the remote to keep one top-level control group open at a time. Nested groups retain their state.
- Widened slider handles and their touch targets across the remote.

### Fixed

- Prevented sliders from jumping when you grab a handle off-center. Tapping the track still jumps to the selected value.
- Restored spacing above and below **Debug**.

## [0.38.0] - 2026-12-18

### Added

- Added **Stash Path Player**. Browse or search folders, play scenes from a folder and its subfolders, and replay recent paths from any Path player.

## [0.37.0] - 2026-12-18

### Added

- Added **Display** to every player. Drag **Opacity** to reveal the video underneath while playback and audio continue.
- Added **Edge softness** to fade all four edges and corners. The fade follows the visible window as you crop, resize or zoom.

## [0.36.0] - 2026-12-18

### Added

- Added **Cancel** beside **Clear playlist cache** while a playlist loads. Cancelling keeps the current playlist playing and discards late results.
- Added a per-player **Limit** for playlist loads. It defaults to 750 results.
- Added **Skip ratings at or below** to Stash players. The default skips one-star videos. Unrated videos remain eligible, and **Off** includes every rating.

### Changed

- Switched performer and tag searches to Stash’s full-text search.

## [0.35.0] - 2026-12-18

### Added

- Added **Pause all** and **Hide all** before the player tabs. Hiding players keeps playback and audio running. Both controls preserve individual pause and visibility settings.
- Added an **×** button to clear the performer or tag name and results without opening the keyboard.
- Added separate reset buttons for horizontal and vertical screen offsets. Each restores its own slider to 0%.

### Changed

- Made primary search results close after 15 seconds or when you tap elsewhere. The name and selection stay intact.
- Moved the timeline and time labels above the playback buttons, volume directly below them and dropped-frame details to the bottom of **Playback**.

## [0.34.1] - 2026-12-18

### Changed

- Moved **Playback errors** into **Debug** on the web remote.

### Fixed

- Stopped the dismiss button from returning focus to the performer or tag field and reopening the keyboard.
- Improved contrast on the Android TV home screen. The focused button turns mint and changes to amber while you press Select.

## [0.34.0] - 2026-12-18

### Added

- Added independent playback speeds for each player. Choose 0.5×, 1×, 1.25×, 1.5× or 2×.
- Added buttons below **Previous** and **Next** to jump 5, 10 or 50 playlist items in either direction.
- Added a scroll-to-top button beside **Add player** that keeps the current tab selected.

### Changed

- Made name and search fields select existing text on focus so typing replaces it.
- Moved tag search beside the name field. The performer and tag search buttons now dismiss visible results without clearing the text.

### Removed

- Removed the six timed skip buttons. Drag the playback slider to seek within a video.

### Fixed

- Kept the active field visible when selecting or editing text and when the keyboard reduces the available space.
- Centred the plus icon in **Add player**.

## [0.33.1] - 2026-12-18

### Fixed

- Fixed a brief black flash when advancing to the next video or restarting a playlist.

## [0.33.0] - 2026-12-18

### Added

- Added **Archive** to save a player and remove its tab. Restore it from **New player** with its name and settings intact.
- Added **Loop Playlist** to each player's playback controls. It starts enabled. Turning it off stops playback and frees the grid position after the last video.
- Added a dropped-frame report to the remote with playback time, playlist position, resolution and decoder details when available.
- Added the current scene's rating to the lower corner of Stash videos. The stars update during playback and disappear for unrated scenes.
- Added recent choices to empty performer and tag fields when focused or cleared.

### Changed

- Replaced **Browse performers** with a search icon beside the name field.
- Made a second tap on the highest filled star clear the rating. Tapping any other star sets that rating directly.
- Changed the default playlist cache duration to six hours. Existing custom durations are preserved.
- Cached Stash GraphQL playlists in memory and kept random playback shuffled on replay. Rating a scene expires only the current playlist for its next load.
- Refreshed the video surface when switching playlist items or restarting a playlist.
- Removed repeated labels, instructional text and decorative separators from the web remote.

## [0.32.0] - 2026-12-18

### Added

- Kept player tabs visible while scrolling through the web remote.
- Added individual reset buttons for volume, size, zoom and all four crop edges.

### Changed

- Moved playback controls and volume to the top of every player. Placed rename and delete icons beside the selected player's name.
- Gave recent selections, position and cropping their own top-level groups. Grouped size and zoom under **Sizing**.
- Moved **Clear playlist cache** into each player's selection group. It still clears the shared playlist cache.

### Fixed

- Released grid positions when playback stops so another player can use the space. Paused players keep their positions.

## [0.31.0] - 2026-12-14

### Added

- Added **Random** to Stash scene sorting for Tag, Performer, Scenes and URL players. Each load requests a fresh order that stays consistent across pages.
- Added sorting controls for saved scene filters and Stash collection URLs. Saved filters keep their own order until you choose an override.

### Fixed

- Prevented local playlist sorting from overriding Stash queries. Only Default and Stash DLNA players now show the local **Sorting** menu.

## [0.30.0] - 2026-12-14

### Removed

- Removed the TV remote accessibility service, Select shortcuts and on-screen player controls. PippyPlayer no longer intercepts remote buttons.
- Removed the TV remote settings shortcut, connection status and Gesture help. The mobile web remote still controls playback.

## [0.29.0] - 2026-12-14

### Added

- Added the TV remote service connection status to **Debug and cache > Gesture help** on the mobile remote.

### Changed

- Hold Select for one second to open playback controls on Android TV 13 or later. Press Select three times quickly to exit. On TVs that cannot replay Select, the foreground app may also respond to the hold.

## [0.28.1] - 2026-12-14

### Fixed

- Fixed Stash Tag Player loads on servers that failed when matching scene and performer tags together. Both matches still include child tags.
- Included remote request failures and Stash GraphQL error details in copied diagnostic logs.

## [0.28.0] - 2026-12-14

### Added

- Added **Gesture help** under **Debug and cache** in the mobile remote. It explains how to enter and exit TV controls, choose a player and use playback actions.

## [0.27.0] - 2026-12-13

### Added

- Added a shared Playback errors menu to the TV and remote with options to wait for Next, advance after three seconds, or try a Stash transcode once.
- Added optional icon-only TV remote controls for visible players. Triple-press Select to enter or exit, then use the D-pad to choose a player and action. Requires Android TV 13 or later, the accessibility service and support for D-pad center replay. The Android TV 16 emulator lacked this action.

### Changed

- Updated the remote to show **Copied** briefly after copying diagnostic logs.

### Fixed

- Cleared stale playback errors on the remote when playback resumed.

## [0.26.1] - 2026-12-13

### Fixed

- Included source failures and cancellations in copied diagnostic logs, with the player, request, elapsed time, exception types and code locations.
- Recorded Stash filter and page progress, HTTP status and GraphQL error counts so a stalled load can be traced without sharing private URLs or scene names.

## [0.26.0] - 2026-12-13

### Added

- Added loading and no-match messages beside the Stash Tag search field.

### Changed

- Grouped source selection, playback, and position and display controls into collapsible sections on every remote. Moved shared debug and cache tools to the bottom.
- Put name search first in Stash Tag and Performer players, followed by scene sorting, direction, and orientation. Moved optional saved filters into a separate section that shows the active filter when collapsed.
- Included the player type in default names such as **Stash Tag Player 2**. Kept custom names unchanged.

### Fixed

- Fixed missing scenes in Stash Tag Player when the selected tag or a child tag was assigned to a performer. Included scenes tagged directly with child tags as well.

## [0.25.0] - 2026-12-12

### Added

- Added optional saved scene filters to Stash Tag and Performer players. Choose a filter before or after selecting a tag or performer, or clear it to restore the full selection.
- Added Portrait and Landscape choices to the mobile Stash Scenes, Tag and Performer players. Changes apply to playback without editing the saved filter.
- Added **Test Connection** beside Save in Stash API settings. Test the URL and optional API key before saving.

### Changed

- Replaced Favourites in Stash players with five stars that read and update the playing scene's rating on Stash. For DLNA playback, configure the matching Stash API server in Settings.

## [0.24.1] - 2026-12-12

### Fixed

- Enabled **Open** in the Android TV installer after updating PippyPlayer.

## [0.24.0] - 2026-12-12

### Changed

- Updated the mobile web remote with larger touch targets and Beer CSS styling for player tabs, playback controls, sliders and the Add player dialog. All styles load directly from the TV.

## [0.23.0] - 2026-12-12

### Added

- Added Browse buttons to Stash Performer, Tag and Scenes players. Select a performer, tag or saved scene filter to start playback without typing. Use Load more to browse additional performers and tags.

### Fixed

- Fixed empty performer and tag fields showing no choices when focused. All three pickers now show loading and empty results, and their request errors stay visible during remote updates.

## [0.22.0] - 2026-12-11

### Added

- Added searchable recent selections shared across players of the same Stash type. Tags and performers remember the chosen scene order, and saved scene filters replay with their current settings.
- Added Stash Scenes Player to search saved scene filters by name and play matching scenes in the saved order.
- Added Stash Performer Player and Stash Tag Player to search by partial name and play scenes in the chosen sort order.

### Changed

- Updated Stash Scenes Player to show all saved scene filters when the empty search field gains focus or the search text is cleared.
- Renamed Stash API Player to Stash URL Player. Existing settings and recent URLs are preserved.
- Automated local Android TV startup and shutdown with PowerShell scripts for `$start-this` and `$stop-this`. Saved session details without the remote token so shutdown can skip screen and process discovery.

### Fixed

- Prevented accidental zoom and missed commands when tapping mobile web remote buttons rapidly.

## [0.21.0] - 2026-12-11

### Added

- Added the `$build-this`, `$start-this`, `$stop-this`, `$test-this`, and `$release-this` project skills to build PippyPlayer, start and stop local emulator sessions, verify playback, and publish releases.
- Added color-coded Default, Stash DLNA, and Stash API players with separate recent URL histories.
- Added Stash GraphQL playback for scene and collection links, with an optional API key and support for URL sorting.
- Added Google TV buttons to import existing recent URLs and display names into each player type.

### Changed

- Preserved existing tabs as Default players. Use Stash DLNA or Stash API for Stash page URLs.
- Split DLNA settings into server address and port fields so you can omit the protocol.

## [0.20.0] - 2026-12-11

### Added

- Added a remote scrubber that shows elapsed and total time and lets you tap or drag to seek.
- Added remote buttons to skip forward or backward by 30 seconds or 1 minute.

### Changed

- Grouped all skip buttons in the last row of the remote playback controls.

## [0.19.2] - 2026-11-15

### Added

- Added a Clear playlist cache button at the bottom of the remote, using the same shared cache clearing as Android settings.

## [0.19.1] - 2026-11-15

### Changed

- Changed the player star to toggle the current video in and out of Favourites without opening the list.

## [0.19.0] - 2026-11-15

### Added

- Added per-player stars to save the current video to a persistent Favourites playlist shared across players and remotes.
- Added a searchable, collapsible Favourites list below Recent URLs, with playlist playback, selection of a starting video, and individual delete buttons.
- Preserved favourite titles, durations, and media types for normal playlist sorting and playback.

- Added README screenshots of the Android app before and after starting the player server and the web remote.
- Added repository agent instructions and a release-regression verification skill.
- Added a Stash GraphQL schema snapshot for development reference.
- Added linked DLNA and Stash GraphQL server references with known endpoints, sample IDs, dated metadata observations, and read-only interrogation examples.
- Added a reusable GraphQL scene query verified against the tag and performer collections.

## [0.18.0] - 2026-11-14

### Added

- Added Diagnostic logs below the web remote's debug option, with Show/Hide and Copy logs buttons.
- Added live tailing of the latest 200 log lines, bounded to 64 KiB per response, with polling only while shown in a visible browser tab. Scrolling up preserves the reading position.
- Added a session-scoped diagnostic endpoint that reads logs off the Android main thread without HTTP caching.
- Added per-player transition, queue-update, loading, and five-second playback progress diagnostics, including position/frame/network deltas and shared buffer usage to investigate playlist freezes. Progress sampling runs independently of the debug overlay and remote log visibility.
- Added Device info in Settings with CPU availability, hardware identity, RAM/heap figures, and Android-reported hardware video decoder concurrency limits. Device reports are also logged at service startup and when opening Settings, with the limits explained as upper bounds rather than guaranteed player counts.

## [0.17.1] - 2026-11-14

### Fixed

- Prevented players reading the same uncached video from waiting behind another player's cache writer; completed cached spans remain shared.
- Moved diagnostic file writes to one background worker and removed per-event storage synchronization from playback and layout callbacks. Reports wait for queued writes; abrupt process termination can lose pending events.
- Restored Android audio scheduling priority for the shared playback thread.
- Preserved matching playlist media sources and preloaded samples during navigation and unchanged sorting instead of rebuilding neighbouring sources.
- Released the screen-awake request when playback pauses, buffers, ends, or stops.
- Bounded playlist request coordination to 64 shared locks instead of retaining a lock for every URL ever loaded.

## [0.17.0] - 2026-11-14

### Added

- Added bounded local diagnostic logs flushed to storage after each event, recording player creation, playback states, decoder events, playback errors, and layout changes across app restarts.
- Added a compact TV Diagnostic log screen with the last 40 lines before restart, latest events, and full history, accessible from the home and crash screens.

### Fixed

- Disabled positions occupied by other players, reserving both the old and requested positions until a move completes and rejecting conflicting position requests in the app.
- Assigned new players an unused position and disabled Add player when all nine positions are occupied.

## [0.16.0] - 2026-11-14

### Added

- Added a service-owned playback resource coordinator with one playback thread, shared sample allocation, and a 32 MiB combined sample-buffer target divided among active players.
- Added a shared 128 MiB disk cache for progressive HTTP media. Adaptive streams continue fetching manifests and segments directly.

### Changed

- Disabled next-item preloading while multiple players are active; a single active player preloads only after its current buffer is filled.
- Limited each ExoPlayer timeline to the previous, current, and next playlist items while retaining the full queue for sorting and navigation.
- Updated buffer-setting help to describe shared allocation and preload scheduling.

### Fixed

- Released decoder and sample-buffer resources when pausing or hiding a player, retaining its queue and playback position for resume.
- Preserved current-item identity and playback position when sorting large playlists containing duplicate URLs.

## [0.15.0] - 2026-11-14

### Added

- Cached parsed M3U and DLNA playlists on disk across players and app restarts, with one shared fetch for concurrent requests to the same source.
- Added Playlist cache settings with a default duration of 24 hours, an editable duration in hours, and 0 to disable caching.
- Added Clear playlist cache without deleting saved URLs, names, player settings, or active playback. In-progress downloads cannot restore a cache cleared during their fetch.

### Fixed

- Kept the native Android home screen at full width when starting playback, preventing buttons and columns from shrinking and shifting.

## [0.14.0] - 2026-11-14

### Added

- Added a delete icon after each recent URL's edit pencil. Deletion removes the saved URL and display name across remotes while preserving current playback and keyboard focus.

### Changed

- Replaced remote history bubbles with compact flat rows and smaller text, reduced control spacing, and adopted system light and dark colors.
- Replaced the Android home screen's custom pill buttons and oversized promotional text with native controls, smaller text, and a scrollable layout.
- Moved App updates into the main Android button list and placed Setting at the bottom.
- Removed custom Android button and input backgrounds and used native light and dark themes throughout app screens.

## [0.13.1] - 2026-11-14

### Fixed

- Preserved hardware acceleration during player layout changes and restored the original video surface sizing for uncropped playback.
- Kept cropped video aligned with its overlay and avoided window relayouts for volume changes and unchanged bounds.

## [0.13.0] - 2026-11-14

### Added

- Added a pencil button beside each remote player tab to rename it. Names are saved per player and appear in the TV's player settings.
- Made Position collapsible and added per-player horizontal and vertical offsets saved as percentages of the TV screen.
- Added per-player top, right, bottom, and left cropping as percentages of the video window. Cropping preserves the video scale and works with player size, zoom, and screen offsets.

## [0.12.4] - 2026-11-13

### Fixed

- Canceled pending source loads when stopping, deleting, or replacing a player's source, preventing late results from restarting playback or overwriting newer queues.
- Kept loading state authoritative across remote controllers, including completion before the original request returns; preserve Pause and Hide actions made during loading.
- Sent only changed player controls, preserve unsaved input, and reject stale state snapshots so another remote cannot silently overwrite settings or restore deleted panels.
- Kept shared UPnP configuration, history, and debug settings separate from explicitly identified player settings, with versioned upgrades that preserve saved values.
- Handled empty queues without opening an empty video window and sort playlists with missing titles or durations after known values.
- Forwarded player deletion through the emulator controller proxy.
- Added regression coverage for actual player lifecycles, HTTP service routes, concurrent source requests, and remote control synchronization.

## [0.12.3] - 2026-11-13

### Fixed

- Replaced per-item playlist moves with one native traversal-order update, removing repeated full-timeline allocations when sorting large queues while preserving the current video, position, volume, and navigation order.
- Hid each player's loading overlay directly on ready and playing callbacks instead of waiting for batched events.
- Displayed current playback status alongside retained request errors, and prevented stale loading state from showing a spinner while playback was active.
- Serialized remote status polling so slow responses did not accumulate overlapping requests, and stopped duplicating shared URL history inside every player snapshot.
- Added regression coverage for two 1,778-item players, sorting and navigation, independent loading overlays, and remote status under retained errors and slow responses.

## [0.12.2] - 2026-11-13

### Fixed

- Restored the UPnP server URL as one shared setting for every player, fixing Stash source loading on Player 2 and new players.
- Preserved the server entered in Player 1 during 0.12.0/0.12.1 when restoring shared server storage. Retained the original shared server when no replacement was entered, and retained a configured remaining player's server when it was the only saved address.
- Separated Save shared server from per-player buffer settings; changing or deleting players no longer changed or removed the shared server.
- Tested both players loading Stash performer sources against the same real local HTTP/SOAP endpoint, plus settings-screen and upgrade regressions.

## [0.12.1] - 2026-11-13

### Fixed

- Migrated saved single-player UPnP server, buffer threshold, volume, sorting, and last URL into Player 1, including installations that already ran 0.12.0. Preserved settings changed since the upgrade and did not recreate deleted players.
- Kept source-loading failures visible with their original exception details across status polling, tab changes, and remote reloads, until the next source attempt.
- Kept failed HTTP responses readable instead of immediately replacing them with playback status, and disabled Play while a source request was running.
- Added upgrade regression tests, a real HTTP failure test, and repeatable browser tests for persistent errors.

## [0.12.0] - 2026-11-13

### Added

- Added multiple simultaneous players with independent video windows, playback controls, queues, and saved settings.
- Added player tabs with a plus button to create players and a Delete player control to stop and remove a player, including the last player.
- Added player selection to the TV playback settings screen for separate UPnP servers and buffer thresholds.

### Changed

- Moved remote controls into each player's tab while keeping Recent URLs, their display names, and debug visibility shared.
- Scoped playback API routes and persistent settings by player ID; switching tabs preserved other players' playback and unfinished inputs.
- Saved position, size, zoom, volume, sorting, and repeat independently for each player across service restarts.
- Replaced single-player settings storage with per-player storage. Existing installations need to configure Player 1 again after upgrading; shared Recent URL history is retained.

## [0.11.1] - 2026-11-13

### Fixed

- Made the player visible on every playback-start or resume event, including direct Media3 play requests, to prevent hidden background playback. Hiding the player continued to pause it.

## [0.11.0] - 2026-11-13

### Added

- Added an edit icon beside each Recent URL to save a searchable display name without changing its playback URL. Names persisted with app settings; clearing a name restored URL display.

### Changed

- Started playback immediately when selecting a Recent URL instead of only filling the URL input.

## [0.10.0] - 2026-11-13

### Added

- Added a repeat-one icon button to loop the current video using Media3 repeat mode, with a distinct active highlight and accessible toggle state. Turning it off restored normal playlist progression without changing pause state, position or volume.

## [0.9.0] - 2026-11-13

### Added

- Added a searchable Recent URLs picker with persistent, deduplicated playback history shared across remote browsers.

### Changed

- Restored Previous and Next as full-width text buttons on their own row in the web remote.
- Made Android button focus distinct with a bright mint fill, dark text and white outline, and highlighted focused settings fields with a mint outline.

### Fixed

- Saved volume, including mute, in app preferences and restored it before playback so restarts and in-place updates retain the setting.

## [0.8.0] - 2026-11-13

### Added

- Added an eye toggle to the web remote that hides and pauses the player, then shows and resumes it without losing the current position or volume.
- Documented Media3 device performance, Android requirements, and Sony, TCL and Hisense compatibility links.

### Changed

- Replaced remote playback text buttons with compact icons, accessible labels and tooltips, retaining touch targets and wrapping on narrow screens.
- Made Play and playlist navigation show the player before resuming so playback does not continue hidden.

## [0.7.1] - 2026-11-13

### Added

- Added an App updates button to the crash screen that opens the updater directly without starting playback or deleting the crash report.

### Fixed

- Fixed the 0.7.0 startup crash caused by unimplemented Media3 load-control methods, explicitly forwarding lifecycle and buffering decisions to DefaultLoadControl.
- Exercised the actual custom load controller in player-construction tests, including startup, buffering thresholds and current-playback priority.

## [0.7.0] - 2026-11-13

### Added

- Added loading and buffering indicators on the TV overlay and remote, independent of debug mode.
- Added forward buffering and three-second next-video preloading with current-playback priority and sample-allocation limits.
- Added active hardware decoder, buffered-duration, dropped-frame and pre-Resume diagnostics.

### Changed

- Replaced LibVLC with Media3 hardware video decoding and a persistent SurfaceView across playlist transitions.
- Preferred smaller existing adaptive and DLNA video renditions for PiP without on-device transcoding.
- Reduced remote polling to playlist counts and position instead of serializing every video URL on the main thread.
- Used the saved cache setting as the rebuffer threshold, applied when the service starts.
- Preserved the current video and position when sorting the native player playlist, including duplicate URLs.

### Fixed

- Preserved the selected volume across video changes and loading a new source.

## [0.6.0] - 2026-11-13

### Added

- Added a remembered Random sorting option for playlist playback.
- Added direct performer and tag URI input on Play, including bare paths, using the configured DLNA server without matching the source hostname or query parameters.

## [0.5.0] - 2026-11-10

### Added

- Added a native App updates screen that checked the latest GitHub release and displayed the installed version and release notes.
- Added APK downloads with progress and an Android installer handoff, including the install-source permission flow.
- Added numeric release-version comparison to offer only newer releases.

### Changed

- Documented in-app updates and the one-time manual upgrade needed for versions before 0.5.0.
- Updated the distribution guide’s Downloader link to match the current README.

## [0.4.0] - 2026-11-10

### Added

- Added saved Android playback settings for the UPnP server and network buffer cache.
- Added automatic Stash page URL translation and playback through the configured UPnP server.
- Saved the last loaded source URL on Android across Stop, controller reloads, and app restarts.
- Added a persistent debug toggle showing displayed and decoded FPS, media throughput, dropped frames, video format, and buffering progress.
- Added 10-second backward and forward skip controls for seekable videos.

### Changed

- Enabled Android hardware decoding and direct rendering, switched video output to SurfaceView, and configured a network cache target.
- Stopped diagnostic sampling when debug information was disabled.

### Removed

- Removed Advanced Mode and the UPnP conversion form from the web remote.
- Removed personal server addresses and examples from the current source, documentation, and packaged remote.

### Fixed

- Fixed video surface attachment across Stop and subsequent playback.

## [0.3.1] - 2026-11-10

### Fixed

- Fixed server startup crashing when port 8080 was already in use by letting Android allocate the controller port and including that port in the URL and QR code.
- Updated the README Downloader link and code to `5239707`.

## [0.3.0] - 2026-11-10

### Added

- Added a TV crash screen showing the full uncaught exception stack trace, app version, device, Android version, and crashing thread, with remote scrolling and a Copy crash log button.
- Saved crash reports across app restarts until dismissed, and ran the report viewer in a separate process so it survives the app crash.

## [0.2.0] - 2026-11-10

### Added

- Added a Sorting dropdown below Previous/Next with Default, Length (Shortest), Length (Longest), and Name options, applied immediately and remembered across restarts.
- Added DLNA duration metadata for length sorting, with original server order restored by Default and the current video preserved when sorting.

### Changed

- Updated Android build dependencies and resolved Android lint warnings.
- Rewrote the README with an app overview, supported video sources, and installation instructions using Downloader code `6400452`.
- Moved detailed usage, playback, playlist, build, distribution, emulator, and API documentation into separate files under `docs/`.

## [0.1.0] - 2026-11-10

### Added

- Added an Android TV floating video player with LibVLC playback and a QR-accessible, TV-hosted web controller.
- Added nine-position placement, window sizing, video zoom, independent volume, and playback controls.
- Added automatic video, M3U/M3U8, and recursive DLNA playlist loading with previous and next controls.
- Added Advanced Mode with a saved UPnP server address, source URL conversion, and Send to Player controls.
- Added Gradle build configuration, unit tests, Android lint, APK packaging and installation scripts, and emulator setup documentation.
- Added Git ignore rules for build outputs, caches, local testing artifacts, and signing keys.
- Added a release signing script and a GitHub/Downloader distribution guide.
