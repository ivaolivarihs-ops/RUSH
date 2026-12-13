package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.DeckEntity

data class DestinationIndexEntry(
    val id: String,
    val title: String,
    val parentDeckId: String?,
    val isMainDeck: Boolean,
    val path: String,
    val lowerTitle: String,
    val lowerPath: String,
    val hasChildren: Boolean
)

data class DestinationSearchIndex(
    val entries: List<DestinationIndexEntry> = emptyList(),
    val entriesById: Map<String, DestinationIndexEntry> = emptyMap(),
    val childrenByParent: Map<String?, List<DestinationIndexEntry>> = emptyMap(),
    val topLevelEntries: List<DestinationIndexEntry> = emptyList()
) {
    fun collectBlockedSubtree(rootId: String, out: MutableSet<String>) {
        val queue = ArrayDeque<String>()
        if (out.add(rootId)) queue.add(rootId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenByParent[current].orEmpty().forEach { child ->
                if (out.add(child.id)) queue.add(child.id)
            }
        }
    }

    fun search(
        rawQuery: String,
        excludedIds: Set<String> = emptySet(),
        limit: Int = 250
    ): List<DestinationIndexEntry> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            return if (excludedIds.isEmpty()) entries else entries.filter { it.id !in excludedIds }
        }
        val tokens = trimmed.lowercase().split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return if (excludedIds.isEmpty()) entries else entries.filter { it.id !in excludedIds }
        }

        val titleHits = ArrayList<DestinationIndexEntry>()
        val pathHits = ArrayList<DestinationIndexEntry>()

        for (entry in entries) {
            if (entry.id in excludedIds) continue
            var matchesAll = true
            for (i in tokens.indices) {
                if (!entry.lowerPath.contains(tokens[i])) {
                    matchesAll = false
                    break
                }
            }
            if (matchesAll) {
                if (entry.lowerTitle.contains(tokens[0])) {
                    titleHits.add(entry)
                } else {
                    pathHits.add(entry)
                }
                if (titleHits.size + pathHits.size >= limit) break
            }
        }

        if (pathHits.isEmpty()) return titleHits
        if (titleHits.isEmpty()) return pathHits
        return ArrayList<DestinationIndexEntry>(titleHits.size + pathHits.size).apply {
            addAll(titleHits)
            addAll(pathHits)
        }
    }

    companion object {
        val EMPTY = DestinationSearchIndex()

        fun buildFromDecks(decks: List<DeckEntity>): DestinationSearchIndex {
            if (decks.isEmpty()) return EMPTY
            val activeDecks = decks.filter { it.deletedAt == null && !it.isArchived }
            if (activeDecks.isEmpty()) return EMPTY

            val byId = HashMap<String, DeckEntity>(activeDecks.size * 2)
            val rawChildren = HashMap<String?, MutableList<DeckEntity>>()
            for (d in activeDecks) {
                byId[d.id] = d
                rawChildren.getOrPut(d.parentDeckId) { ArrayList() }.add(d)
            }

            val pathCache = HashMap<String, String>(activeDecks.size * 2)
            fun resolvePath(deckId: String): String {
                pathCache[deckId]?.let { return it }
                val chain = ArrayList<String>(4)
                val visited = HashSet<String>(4)
                var curr: DeckEntity? = byId[deckId]
                while (curr != null && visited.add(curr.id)) {
                    chain.add(curr.title)
                    curr = curr.parentDeckId?.let { byId[it] }
                }
                val built = chain.asReversed().joinToString(" / ")
                pathCache[deckId] = built
                return built
            }

            val builtEntries = ArrayList<DestinationIndexEntry>(activeDecks.size)
            val entryMap = HashMap<String, DestinationIndexEntry>(activeDecks.size * 2)

            for (d in activeDecks) {
                val path = resolvePath(d.id)
                val item = DestinationIndexEntry(
                    id = d.id,
                    title = d.title,
                    parentDeckId = d.parentDeckId,
                    isMainDeck = d.isMainDeck,
                    path = path,
                    lowerTitle = d.title.lowercase(),
                    lowerPath = path.lowercase(),
                    hasChildren = !rawChildren[d.id].isNullOrEmpty()
                )
                builtEntries.add(item)
                entryMap[d.id] = item
            }

            builtEntries.sortBy { it.lowerPath }

            val childrenByParent = HashMap<String?, List<DestinationIndexEntry>>(rawChildren.size * 2)
            for ((parentId, children) in rawChildren) {
                childrenByParent[parentId] = children
                    .mapNotNull { entryMap[it.id] }
                    .sortedBy { it.lowerTitle }
            }

            return DestinationSearchIndex(
                entries = builtEntries,
                entriesById = entryMap,
                childrenByParent = childrenByParent,
                topLevelEntries = childrenByParent[null].orEmpty()
            )
        }
    }
}
