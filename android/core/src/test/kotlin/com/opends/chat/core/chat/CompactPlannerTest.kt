package com.opends.chat.core.chat

import com.opends.chat.core.MessageStatus
import com.opends.chat.core.Role
import com.opends.chat.core.db.StoredMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactPlannerTest {

    private fun message(id: Long, role: Role, content: String): StoredMessage = StoredMessage(
        id = id,
        parentId = if (id == 1L) null else id - 1,
        role = role,
        status = MessageStatus.FINISHED,
        thinkingEnabled = false,
        searchEnabled = false,
        prefix = false,
        accumulatedTokenUsage = 0,
        insertedAt = id,
        fragmentsJson = if (role == Role.USER) {
            """[{"type":"REQUEST","content":"$content"}]"""
        } else {
            """[{"type":"RESPONSE","content":"$content"}]"""
        },
    )

    private fun history(rounds: Int, content: String): List<StoredMessage> = (1..rounds).flatMap { index ->
        listOf(
            message(index * 2L - 1, Role.USER, content),
            message(index * 2L, Role.ASSISTANT, content),
        )
    }

    @Test
    fun planKeepsRecentTailAndCutsAtAssistant() {
        val history = history(rounds = 30, content = "上下文内容".repeat(2_000))
        val plan = CompactPlanner.plan(history, null, retainTokens = 20_000L)
        assertNotNull(plan)
        val cut = plan!!
        assertTrue(cut.compactedTokens > 0)
        assertTrue(cut.rounds.isNotEmpty())
        assertTrue(cut.tail.isNotEmpty())
        assertEquals(0, cut.cutMessageId % 2)
        assertEquals(cut.rounds.last().assistant.id, cut.cutMessageId)
        val tailTokens = cut.tail.sumOf { CompactPlanner.estimateRound(it) }
        assertTrue(cut.tail.size == 1 || tailTokens <= 20_000L)
        val cutIndex = history.indexOfFirst { it.id == cut.cutMessageId }
        assertTrue(cutIndex in 0 until history.size)
    }

    @Test
    fun planIgnoresAlreadyCompactedPrefix() {
        val content = "内容".repeat(300)
        val history = history(rounds = 10, content = content)
        val cut = CompactPlanner.plan(history, null, retainTokens = 3_000L)
        assertNotNull(cut)
        val storedCut = cut!!.cutMessageId
        val extended = history + (11..14).flatMap { index ->
            listOf(
                message(index * 2L - 1, Role.USER, content),
                message(index * 2L, Role.ASSISTANT, content),
            )
        }
        val next = CompactPlanner.plan(extended, storedCut, retainTokens = 3_000L)
        assertNotNull(next)
        assertTrue(next!!.cutMessageId > storedCut)
        assertEquals(2, CompactPlanner.effectiveHistory(extended, next!!.cutMessageId).count { it.role == Role.USER })
    }

    @Test
    fun planReturnsNullForShortHistory() {
        val history = history(rounds = 1, content = "短")
        assertNull(CompactPlanner.plan(history, null, retainTokens = 20_000L))
        assertEquals(0, CompactPlanner.effectiveHistory(history, null).indexOfFirst { it.id == 1L })
    }

    @Test
    fun estimatorCountsCjkHeavierThanLatin() {
        assertEquals(0, ContextBudget.estimateTokens(""))
        assertTrue(ContextBudget.estimateTokens("中文内容") > ContextBudget.estimateTokens("abcd"))
    }
}
