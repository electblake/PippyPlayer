# PippyPlayer

Watch video in a floating window on your Android TV or Google TV while using other apps. Scan the on-screen QR code to control playback from your phoneâ€”move and resize the video, adjust zoom and volume, or switch between playlist items. No companion phone app is needed.

## TV remote controls

On Android TV 13 or later, open **Settings > PippyPlayer TV remote** and enable the service in Android accessibility settings. This optional feature requires the TV to provide the D-pad center accessibility action. Check the diagnostic log for **TV remote Select replay available=true** after enabling the service. The Android TV 16 emulator tested here reported **false**, so triple Select did not activate controls there.

Press Select three times quickly while a video is visible. With multiple visible players, use the arrows to move the bright border and press Select to choose a player. A single visible player opens its controls immediately.

Use Left and Right for Previous, Stop and Next. Down focuses the exit icon. Press Select to perform the highlighted action. Stop clears that player's queue. The exit icon or another triple press releases the remote without stopping playback. Back returns to the player picker when available or leaves controls.

While a player is visible, the service filters remote input and waits briefly for additional taps before sending ordinary Select presses to the foreground app. Holding Select acts as one press. Disable the service in accessibility settings to restore normal Select timing and long presses.

## Supported video

- Direct video URLs, including MP4 and WebM.
- HLS, DASH, and RTSP streams.
- M3U/M3U8 playlists and DLNA/UPnP video folders.
- Android media URIs accessible to the TV.

Video requires a hardware decoder for the source codec/profile. PiP prefers existing smaller renditions and shares buffer/cache resources across players without transcoding on the TV.

Webpages, DRM-protected services, authenticated providers, and video-file uploads are not supported. See [playback details](docs/playback.md) and [playlist usage](docs/playlists.md).

## Screenshots

Main app after granting permissions:

![PippyPlayer main app with permissions granted](demo1.png)

Web remote:

![PippyPlayer web remote with playback controls](demo2.png)

Player server running, with the remote control QR code:

![PippyPlayer with the server started and remote control QR code visible](demo3.png)

## Device performance and compatibility

PippyPlayer uses [Android Media3 / ExoPlayer](https://developer.android.com/media/media3/exoplayer/supported-devices) and the TV's hardware video decoders. Compatibility depends on the operating system and hardware, not just the manufacturer. Android TV and Google TV models need **Android 10 / API 29 or newer** and permission to display over other apps.

Playback performance varies by codec, resolution, and available decoder resources. Playing another video app alongside PippyPlayer can cause contention even when either video plays smoothly on its own. PippyPlayer prefers existing smaller renditions and shares buffer/cache resources across players without transcoding on the TV.

Manufacturers with compatible Android TV / Google TV product lines:

- [Sony BRAVIA](https://www.sony.com/electronics/support/audio-video/articles/00200248): Android TV and Google TV models meeting the requirements above; older non-Android Sony TVs are not supported.
- [TCL](https://support.tcl.com/en_CA/62992-televisions): Android TV and Google TV models meeting the requirements above; Roku models are not supported.
- [Hisense](https://www.hisense-usa.com/televisions/smart-tv-platforms): Android TV and Google TV models meeting the requirements above; VIDAA and Roku models are not supported.

These are eligible product lines, not a guarantee that every model has been tested. Playback is confirmed by a user on a **Sony BRAVIA 4K AE1 running Android TV 14**. Other manufacturers' Android TV and Google TV models may also meet the requirements. Samsung Tizen and LG webOS TVs cannot run this Android APK natively; Fire TV compatibility remains unverified.

## Install

Requires **Android 10 / API 29 or newer** on an Android TV or Google TV device that supports displaying apps over other apps. Fire TV compatibility is unverified.

1. Install **Downloader by AFTVnews** on your TV, or open it if you already have it.
2. In TV settings, allow **Install unknown apps** for Downloader.
3. Enter code **8535690** in Downloader, or open **[aftv.news/8535690](http://aftv.news/8535690)**.
4. Download the APK, choose **Install**, then open **PippyPlayer**.
5. Select **Allow display over other apps**, grant the overlay permission, and return to PippyPlayer.
6. Select **Start PippyPlayer**, then scan the QR code with a phone on the same network. Enter a video URL and select **Play on TV**. Press Home on the TV to keep watching alongside another app.

See [usage and controls](docs/usage.md) for more details.

## Updates

Open **App updates** in PippyPlayer to check the latest GitHub release. Allow installs from PippyPlayer when prompted, then choose **Download and install update** and confirm in Android’s installer. Your saved settings remain in place. Versions before 0.5.0 need one final manual APK installation to gain the updater.
