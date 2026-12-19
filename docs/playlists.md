# Playlists

For installation-specific endpoints, sample IDs, and read-only queries, see the [media server reference index](media-server-reference.md).

Use **Default Player** for video and M3U/M3U8 URLs. Use **Stash DLNA Player** for Stash pages and DLNA `upnp://` URLs. Paste the URL and press **Play**. DLNA folders include all nested videos in server order. Videos play in order and restart after the last item when **Loop Playlist** is on. **Previous** and **Next** change items; the controller shows the current title and item number. Hosted playlists support relative URLs and optional `#EXTINF` titles. HLS manifests remain a single stream. Playlist text uses UTF-8.

## Playlist controls

**Limit** sets the maximum number of results per load, starting at 750. **Cancel** beside **Clear playlist cache** stops a pending load and keeps the current playlist.

In **Playlist**, **Filter by tag** lists tags from the loaded Stash scenes. **Include** keeps tagged matches. **Exclude** keeps the other videos, including untagged scenes. Choose **All videos** to clear the tag. A new playlist resets the filter. These controls appear when the Stash GraphQL results contain tags.

Turn off **Show rating overlay** in **Playback** to hide a Stash player's stars on the TV. You can still view and change ratings in the remote.

Stash players apply **Skip ratings at or below** to the loaded results in sort order. The default skips one-star videos. Unrated videos stay eligible. Choose **Off** to include all ratings.

## Playback errors

Choose **Playback errors** in the TV settings or under **Debug** on the remote. The choice applies to all players and takes effect on the next playback error.

- **Wait for Next** keeps the failed item selected until you act. This is the default.
- **Next after 3 seconds** advances when there is another item. Manual navigation, pause, stop or loading a new source cancels the pending advance.
- **Try transcode** tries one HLS stream offered by Stash for the same scene at the current playback position. It prefers 480p. If no HLS stream is available or the transcode fails, the player stays on the item so you can choose Next.

This setting applies to playback after a playlist loads. Use **Debug → Show logs → Copy logs** to investigate a playlist that never starts.

## Stash URL Player

Select **+** and choose **Stash URL Player**. Paste a full Stash scene or collection URL such as `https://stash.example/performers/7/scenes?sortby=date` and press **Play**. For a collection, you can edit the order with **Sort scenes by** before pressing **Play**. The player queries `/graphql` on the same scheme, host and port. It requests scenes in pages, honors `sortby` and `sortdir`, and plays the stream URLs returned by Stash. The [playlist cache](playback.md#playlist-cache) controls when the TV fetches a fresh list.

For an open server leave **Setting → Stash API → API key** blank. For authentication, save the key on the TV. Only use trusted remotes and trusted Stash URLs because the configured key is sent to the origin in the submitted URL.

## Stash Scenes Player

On the TV, open **Setting → Stash API**. Enter the server URL including the scheme and port, such as `https://stash.example:9999`, and the optional API key. Select **Save Stash settings**.

In the remote, select **+ → Stash Scenes Player**. Type part of a saved scene filter name and select a suggestion to play it. The TV reads the selected filter when fetching the playlist. Leave **Sort scenes by** on **Use filter default** to follow the saved order, or choose another order for playback without editing the saved filter.

## Stash Path Player

Set the Stash server URL and optional API key in **Setting → Stash API**. Choose **+ → Stash Path Player** and open **Browse folders** or type part of a path. Use Up and Down to move, Enter to open a folder and Left to go back. Choose **Play** beside the folder path to queue scenes in that folder and its subfolders.

Focus an empty **Path** field to replay a recently selected path. Path players share this history. The sort order, orientation, saved scene filter, rating threshold and playlist limit apply to the selected folder.

## Stash Performer Player and Stash Tag Player

Use the same TV server URL and API key as Stash Scenes Player. Select **+ → Stash Performer Player** or **+ → Stash Tag Player**. Type part of a name and select a suggestion to play its scenes. Focus an empty name field to see recent choices. Clear the text to see them again. The magnifying glass beside **Performer name** searches immediately. The remote shows up to 20 search matches. Type more letters to narrow the list.

**Sort scenes by** and **Direction** control the order Stash returns. The default is newest scene date first. Changing either option after selection reloads that selection.

Stash Tag Player includes a scene when the scene itself or any of its performers has the selected tag or one of its descendants.

## Recent selections

Open **Recent selections** in a Stash Scenes, Performer or Tag player. Search by name and tap a result to load the playlist. Recent selections restore your sort choice. **Use filter default** follows the current saved order in Stash.

After a playlist loads, its selection moves to the top. The TV keeps a separate list for each player type across restarts. The trash button removes an entry from every tab of that type.

## Stash DLNA Player

Under **Setting** in the Android app, enter the DLNA **Server address** without a protocol, enter the **Port** separately, and select **Save DLNA server**. In the phone remote, paste a Stash page URL into **Stash DLNA URL** and press **Play**. Android translates the URL, browses the configured server, loads the returned playlist, and starts playback. There is no separate parsing step or UPnP form on the remote.

Supported page paths are `/scenes/{id}` and `/{collection}/{id}` with an optional `/scenes` suffix, where collection is `performers`, `studios`, `tags`, `movies`, or `groups`, and IDs are numeric. Trailing slashes are accepted. The hostname is not hardcoded. Page query parameters and fragments are not forwarded: the mapped object ID is the path without its trailing `/scenes`, and the configured server must support that object ID under `/ctl`. Explicit `upnp://` URLs use the server specified in the URL.

The last loaded source is retained on Android and restored in the remote after reloads, Stop, and app restarts. Press Play to load it again.

Bare paths with illustrative IDs such as `tags/123/scenes` and `/performers/456/scenes` can also be entered directly in Stash DLNA URL. Only the path identifies the DLNA collection.

## Sorting

Stash Scenes, Performer, Tag and URL players play scenes in the order returned by Stash. Choose **Random** to request a fresh random order each time you load a collection or filter. Stash uses the same random seed across pages. The player reshuffles cached results on replay.

Default and Stash DLNA players remember the local **Sorting** setting and apply changes immediately. Choose Default, Length (Shortest), Length (Longest), Name, or Random. Random shuffles the playlist each time it is applied or a new playlist is loaded. Changing sorting keeps the current video playing; Default restores the original server order.

## Scene ratings

In Stash players, select a star to rate the current scene. Select the highest filled star again to clear the rating. Selecting any other star sets that rating directly. The TV shows the saved rating in the lower corner of the video. Unrated scenes have no stars on the TV.

## Favourites

In Default Player, use the star beside the playback controls to toggle its current video in or out of Favourites. A filled star means the video is saved; click it again to remove the video without opening the list. Favourites are stored on the TV and shared across all players and remotes, including after app restarts and upgrades. Saving the same video again does not create a duplicate.

Expand **Favourites** in **Source selection** to search by title or URL. Choose **Play favourites** to load the playlist, or select a video to start the playlist from that entry. Previous, next and repeat work as for other playlists. Local sorting is available in Default and Stash DLNA players. Use an entry's delete icon to remove it from the shared saved list. Already loaded queues keep their contents until you select the playlist again; deleting a favourite does not interrupt playback.
