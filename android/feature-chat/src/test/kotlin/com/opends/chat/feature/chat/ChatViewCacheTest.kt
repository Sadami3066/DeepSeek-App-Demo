package com.opends.chat.feature.chat

import com.opends.chat.core.ChatMessage
import com.opends.chat.core.Fragment
import com.opends.chat.core.MessageStatus
import com.opends.chat.core.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewCacheTest {

    private fun conversation(turns: Int, chunkLength: Int = 240): List<ChatMessage> {
        val messages = ArrayList<ChatMessage>(turns * 2)
        var parent: Long? = null
        for (turn in 1..turns) {
            val userId = turn * 2L - 1
            val assistantId = turn * 2L
            messages.add(
                ChatMessage(
                    id = userId,
                    parentId = parent,
                    role = Role.USER,
                    status = MessageStatus.FINISHED,
                    fragments = listOf(Fragment.Request("question $turn ".repeat(chunkLength / 12))),
                ),
            )
            messages.add(
                ChatMessage(
                    id = assistantId,
                    parentId = userId,
                    role = Role.ASSISTANT,
                    status = MessageStatus.FINISHED,
                    fragments = listOf(Fragment.Response("answer $turn ".repeat(chunkLength / 11))),
                ),
            )
            parent = assistantId
        }
        return messages
    }

    @Test
    fun pathMatchesFullWalk() {
        val all = conversation(turns = 12)
        val cache = ChatViewCache()
        val derived = cache.derive(all.last().id, all)
        assertEquals(all.map { it.id }, derived.map { it.id })
        assertEquals(emptyMap<Long, VersionIds>(), cache.versions)
    }

    @Test
    fun warmDeriveReusesPath() {
        val all = conversation(turns = 200)
        val cache = ChatViewCache()
        cache.derive(all.last().id, all)
        val firstPath = cache.pathIds
        val grown = all + ChatMessage(
            id = 401,
            parentId = all.last().id,
            role = Role.USER,
            status = MessageStatus.FINISHED,
            fragments = listOf(Fragment.Request("next")),
        )
        val messages = cache.derive(grown.last().id, grown)
        assertTrue(cache.pathIds.size == firstPath.size + 1)
        assertEquals(401L, messages.last().id)
    }

    @Test
    fun versionsDetectSiblings() {
        val base = conversation(turns = 3)
        val branch = ChatMessage(
            id = 99,
            parentId = base[3].parentId,
            role = Role.ASSISTANT,
            status = MessageStatus.FINISHED,
            fragments = listOf(Fragment.Response("regenerated")),
        )
        val all = base + branch
        val versions = siblingVersions(all.associateBy { it.id }, all, listOf(2L, 4L, 99L))
        assertEquals(listOf(4L, 99L), versions[99L]?.ids)
        assertEquals(listOf(4L, 99L), versions[4L]?.ids)
    }

    @Test
    fun deletedMessagesLeaveNoStaleEntries() {
        val all = conversation(turns = 5)
        val cache = ChatViewCache()
        cache.derive(all.last().id, all)
        val afterDelete = all.dropLast(2)
        val seen = cache.derive(afterDelete.last().id, afterDelete)
        assertEquals(afterDelete.map { it.id }, seen.map { it.id })

        val restored = all
        val again = cache.derive(restored.last().id, restored)
        assertEquals(restored.map { it.id }, again.map { it.id })
    }

    @Test
    fun switchedBranchRewritesPath() {
        val base = conversation(turns = 4)
        val cache = ChatViewCache()
        cache.derive(base.last().id, base)
        val branch = base.dropLast(1) + ChatMessage(
            id = 77,
            parentId = base[base.size - 2].id,
            role = Role.ASSISTANT,
            status = MessageStatus.FINISHED,
            fragments = listOf(Fragment.Response("branch")),
        )
        val seen = cache.derive(77L, branch)
        assertEquals(branch.size, seen.size)
        assertEquals(77L, seen.last().id)
    }

    @Test
    fun derivedCostDoesNotScaleWithConversationLength() {
        val small = conversation(turns = 40)
        val large = conversation(turns = 800)
        val smallCache = ChatViewCache()
        val largeCache = ChatViewCache()
        smallCache.derive(small.last().id, small)
        largeCache.derive(large.last().id, large)

        val smallNanos = warmLoop(smallCache, small)
        val largeNanos = warmLoop(largeCache, large)

        println("derive warm cost: 40 turns=${smallNanos}us 800 turns=${largeNanos}us")
        assertTrue(
            "warm derive should stay near constant, was small=${smallNanos}us large=${largeNanos}us",
            largeNanos < smallNanos * 8,
        )
    }

    private fun warmLoop(cache: ChatViewCache, all: List<ChatMessage>): Long {
        val current = all.last().id
        repeat(50) { cache.derive(current, all) }
        val start = System.nanoTime()
        repeat(400) { cache.derive(current, all) }
        return (System.nanoTime() - start) / 400 / 1000
    }
}
