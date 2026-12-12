# SDKs and source repositories

2026-12-11 · [Bundle](README.md) · [API use cases](REFERENCE_SUMMARY.md) · [Archive checksums](SHA256SUMS)

## Which source to open first

- **Embedded playback** — Start with the [IFrame API](developers.google.com/youtube/iframe_api_reference.md). Google's [revision history](developers.google.com/youtube/terms/revision-history.md) records the retirement of the Android Player API. The Android wrapper below is an independent project. Its examples do not establish YouTube policy compliance.
- **Library browsing** — Start with the [Google client library directory](developers.google.com/youtube/code.md) and generated YouTube v3 client. The shared Java client supplies the underlying request machinery.
- **TV authorization** — Follow the [official device flow](developers.google.com/identity/protocols/oauth2/limited-input-device.md) for codes, polling and scopes. The Java OAuth library is a general reference. Its presence does not sign a viewer into an embedded player.

## Pinned sources

| Repository at captured commit | Target use and compatibility | Offline files |
| --- | --- | --- |
| [youtube/api-samples](https://github.com/youtube/api-samples/tree/07263305b59a7c3275bc7e925f9ce6cabf774022) | Official YouTube examples from 2018. Read Search.java and MyUploads.java for request patterns. Check current endpoint rules before adapting the examples. | [README](raw.githubusercontent.com/youtube/api-samples/07263305b59a7c3275bc7e925f9ce6cabf774022/repository.md) · [Source ZIP](github.com/api-samples.zip) |
| [googleapis/google-api-java-client](https://github.com/googleapis/google-api-java-client/tree/0edefd257b5b49a9743d2570ad625bed7972a933) | Google API Client for Java 2.9.4. Shared request and transport infrastructure for the generated YouTube client. | [README](raw.githubusercontent.com/googleapis/google-api-java-client/0edefd257b5b49a9743d2570ad625bed7972a933/repository.md) · [Source ZIP](github.com/google-api-java-client.zip) |
| [googleapis/google-oauth-java-client](https://github.com/googleapis/google-oauth-java-client/tree/12c05b7774e2a9c0878291cd3c328502f88d7a63) | Google OAuth Client for Java 1.41.0-SNAPSHOT. Maintenance mode. TokenRequest.java illustrates token requests. This snapshot has no dedicated TV device grant implementation. | [README](raw.githubusercontent.com/googleapis/google-oauth-java-client/12c05b7774e2a9c0878291cd3c328502f88d7a63/repository.md) · [Source ZIP](github.com/google-oauth-java-client.zip) |
| [PierfrancescoSoffritti/android-youtube-player](https://github.com/PierfrancescoSoffritti/android-youtube-player/tree/bfd08c0802b312a43502874603db4093b45e24b1) | Community Android wrapper, core 13.1.0 in the dev branch README. Inspect WebViewYouTubePlayer.kt and YouTubePlayerView.kt for IFrame hosting and events. Review any custom UI against YouTube embedding rules. | [README](raw.githubusercontent.com/PierfrancescoSoffritti/android-youtube-player/bfd08c0802b312a43502874603db4093b45e24b1/repository.md) · [Source ZIP](github.com/android-youtube-player.zip) |
| [googleapis/google-api-java-client-services](https://github.com/googleapis/google-api-java-client-services/tree/bfc004ed0a6f6aa87c084bcc66bdd0011eed94ca) | Google's generated Data API v3 client, v3-rev20261204-2.9.4 per module POM and README. Inspect YouTube.java and model classes for playlist, search and video requests. | [README](raw.githubusercontent.com/googleapis/google-api-java-client-services/bfc004ed0a6f6aa87c084bcc66bdd0011eed94ca/clients/google-api-services-youtube/v3/repository.md) · [Source ZIP](github.com/google-api-services-youtube.zip) |

Each ZIP contains the source tree at the linked commit without Git history. For google-api-java-client-services the archive contains only the YouTube v3 2.0.0 directory, its v3 README, metadata, root README and license. The metadata file lists an older coordinate than the module POM. The table follows the POM. No build or device tests were performed. These are reference snapshots and add no application dependencies.
