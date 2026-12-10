package com.opends.chat.feature.chat

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.opends.chat.core.ChatMessage
import com.opends.chat.core.Role

internal class ChatViewCache {
    private val live: SnapshotStateList<ChatMessage> = mutableStateListOf()
    private val byId = HashMap<Long, ChatMessage>()
    private val indexById = HashMap<Long, Int>()
    private val changed = ArrayList<ChatMessage>(8)
    private var lastAll: List<ChatMessage> = emptyList()

    private var currentId: Long? = null
    private var pathStale = true

    var pathIds: List<Long> = emptyList()
        private set

    var versions: Map<Long, VersionIds> = emptyMap()
        private set

    val messages: List<ChatMessage> get() = live

    fun derive(currentId: Long?, all: List<ChatMessage>): List<ChatMessage> {
        val previousSize = lastAll.size
        val changedCount = refreshInstances(all)
        if (this.currentId != currentId) {
            this.currentId = currentId
            pathStale = true
        }
        if (all.size < previousSize) pathStale = true
        if (pathStale) {
            rebuildPath()
            return live
        }
        if (changedCount == 0) return live
        for (index in changed.indices) {
            val message = changed[index]
            val position = indexById[message.id]
            if (position == null) {
                pathStale = true
                rebuildPath()
                return live
            }
            if (live[position] !== message) live[position] = message
        }
        return live
    }

    private fun refreshInstances(all: List<ChatMessage>): Int {
        changed.clear()
        val previous = lastAll
        val appendOnly = all.size >= previous.size &&
            (previous.isEmpty() || all.isEmpty() || all[0].id == previous[0].id)
        if (appendOnly) {
            for (index in previous.indices) {
                val current = all[index]
                if (current !== previous[index]) changed.add(current)
            }
            for (index in previous.size until all.size) changed.add(all[index])
        } else {
            byId.clear()
            changed.addAll(all)
        }
        if (changed.isEmpty()) {
            lastAll = all
            return 0
        }
        for (index in changed.indices) {
            val message = changed[index]
            byId[message.id] = message
        }
        lastAll = all
        return changed.size
    }

    private fun rebuildPath() {
        pathStale = false
        pathIds = visiblePathIds(byId, currentId, lastAll)
        versions = siblingVersions(byId, lastAll, pathIds)
        indexById.clear()
        live.clear()
        for (index in pathIds.indices) {
            val id = pathIds[index]
            val message = byId[id] ?: continue
            indexById[id] = live.size
            live.add(message)
        }
    }
}

internal fun visiblePathIds(
    byId: Map<Long, ChatMessage>,
    currentMessageId: Long?,
    all: List<ChatMessage>,
): List<Long> {
    if (all.isEmpty()) return emptyList()
    var cursor = currentMessageId?.takeIf { byId.containsKey(it) }
        ?: all.maxByOrNull { it.id }?.id
        ?: return emptyList()
    val path = ArrayList<Long>()
    val visited = HashSet<Long>()
    while (visited.add(cursor)) {
        val message = byId[cursor] ?: break
        path.add(cursor)
        cursor = message.parentId ?: break
    }
    path.reverse()
    return path
}

internal fun siblingVersions(
    byId: Map<Long, ChatMessage>,
    all: List<ChatMessage>,
    pathIds: List<Long>,
): Map<Long, VersionIds> {
    if (pathIds.isEmpty()) return emptyMap()
    val groups = HashMap<SiblingKey, MutableList<ChatMessage>>()
    for (message in all) {
        groups.getOrPut(SiblingKey(message.parentId, message.role)) { ArrayList() }.add(message)
    }
    val result = HashMap<Long, VersionIds>()
    for (id in pathIds) {
        val message = byId[id] ?: continue
        val siblings = groups[SiblingKey(message.parentId, message.role)] ?: continue
        if (siblings.size > 1) result[id] = VersionIds(siblings.sortedBy { it.id }.map { it.id })
    }
    return result
}

private data class SiblingKey(val parentId: Long?, val role: Role)
