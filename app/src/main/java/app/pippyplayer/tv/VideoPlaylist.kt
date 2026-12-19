package app.pippyplayer.tv

import java.net.URI

data class PlaylistEntry(val uri: String, val title: String?, val durationSeconds: Double? = null, val mimeType: String? = null, val sceneId: String? = null, val transcodeUri: String? = null, val rating100: Int? = null, val tags: Map<String, String> = emptyMap())

enum class PlaylistSort { DEFAULT, LENGTH_SHORTEST, LENGTH_LONGEST, NAME, RANDOM }

object VideoPlaylist {
    fun parse(text: String, source: URI, limit: Int = DEFAULT_PLAYLIST_LIMIT) =
        parse(text.lineSequence(), source, limit)

    internal fun parse(lines: Sequence<String>, source: URI, limit: Int): List<PlaylistEntry> {
        var title: String? = null
        return buildList {
            for (raw in lines) {
                val line = raw.removePrefix("\uFEFF").trim()
                when {
                    line.startsWith("#EXT-X-") -> return listOf(
                        PlaylistEntry(source.toString(), null, mimeType = "application/x-mpegURL")
                    )
                    line.startsWith("#EXTINF:") -> title = line.substringAfter(',')
                    line.isNotEmpty() && !line.startsWith('#') -> {
                        add(PlaylistEntry(source.resolve(line).toString(), title))
                        if (size == limit) break
                        title = null
                    }
                }
            }
        }
    }
}

class PlaybackQueue {
    private var original: List<IndexedValue<PlaylistEntry>> = emptyList()
    private var traversal: List<IndexedValue<PlaylistEntry>> = emptyList()
    private var threshold = 0
    var tagId = ""
        private set
    var excludeTag = false
        private set
    private fun matchesTag(entry: PlaylistEntry) = tagId.isEmpty() || (tagId in entry.tags) != excludeTag
    val allSkipped get() = ordered.isEmpty() && traversal.any { matchesTag(it.value) }

    fun filterTag(id: String, exclude: Boolean): Boolean {
        val currentId = ordered.getOrNull(index)?.index
        tagId = id
        excludeTag = exclude
        ordered = traversal.filter(::eligible)
        val retained = ordered.indexOfFirst { it.index == currentId }
        index = maxOf(0, retained)
        return retained < 0
    }

    private fun eligible(item: IndexedValue<PlaylistEntry>): Boolean {
        val rating = item.value.rating100
        return matchesTag(item.value) && (rating == null || rating == 0 || rating > threshold * 20)
    }

    /** Retain the current item or advance in the existing order, including a shuffled order. */
    fun filterRatings(stars: Int, loop: Boolean): Boolean {
        val currentId = ordered.getOrNull(index)?.index
        threshold = stars
        ordered = traversal.filter(::eligible)
        index = 0
        if (currentId == null || ordered.isEmpty()) return true
        val position = traversal.indexOfFirst { it.index == currentId }
        val next = traversal.asSequence().drop(position).firstOrNull(::eligible)
        if (next == null) {
            if (!loop) clear()
            return true
        }
        index = ordered.indexOf(next)
        return currentId != next.index
    }

    fun recordRating(rating: Int?, loop: Boolean): Boolean {
        if (current.rating100 == rating) return false
        val id = current.sceneId
        fun List<IndexedValue<PlaylistEntry>>.updated() = map {
            if (it.value.sceneId == id) IndexedValue(it.index, it.value.copy(rating100 = rating)) else it
        }
        original = original.updated()
        traversal = traversal.updated()
        return filterRatings(threshold, loop)
    }

    private var ordered: List<IndexedValue<PlaylistEntry>> = emptyList()
    val entries get() = ordered.map { it.value }
    val itemIds get() = ordered.map { it.index.toString() }
    internal fun entryAt(index: Int) = ordered[index].value
    internal fun idAt(index: Int) = ordered[index].index.toString()
    internal fun selectId(id: String) { index = ordered.indexOfFirst { it.index.toString() == id } }
    val count get() = ordered.size
    var sorting = PlaylistSort.DEFAULT
        private set
    var index = 0
        private set
    val current get() = ordered[index].value
    val hasPrevious get() = index > 0
    val hasNext get() = index + 1 < ordered.size

    private fun sorted(sort: PlaylistSort) = when (sort) {
        PlaylistSort.RANDOM -> original.shuffled()
        PlaylistSort.DEFAULT -> original
        PlaylistSort.LENGTH_SHORTEST -> original.sortedWith(compareBy(nullsLast<Double>()) { it.value.durationSeconds })
        PlaylistSort.LENGTH_LONGEST -> original.sortedWith(compareBy(nullsLast(reverseOrder<Double>())) { it.value.durationSeconds })
        PlaylistSort.NAME -> original.sortedWith(compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.value.title })
    }

    fun sort(sort: PlaylistSort) {
        val currentId = ordered.getOrNull(index)?.index
        traversal = sorted(sort)
        ordered = traversal.filter(::eligible)
        sorting = sort
        index = if (currentId == null) 0 else ordered.indexOfFirst { it.index == currentId }
    }

    fun load(items: List<PlaylistEntry>, skipStars: Int = 0) {
        tagId = ""
        excludeTag = false
        threshold = skipStars
        original = items.withIndex().toList()
        traversal = sorted(sorting)
        ordered = traversal.filter(::eligible)
        index = 0
    }
    fun next() { index++ }
    fun previous() { index-- }
    fun select(index: Int) { this.index = index }
    fun clear() = load(emptyList())
}
