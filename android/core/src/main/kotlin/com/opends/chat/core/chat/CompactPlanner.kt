package com.opends.chat.core.chat

import com.opends.chat.core.MessageStatus
import com.opends.chat.core.Role
import com.opends.chat.core.db.FragmentCodec
import com.opends.chat.core.db.StoredMessage
import com.opends.chat.core.util.string

internal data class ContextRound(
    val user: StoredMessage,
    val assistant: StoredMessage,
)

internal data class CutPlan(
    val rounds: List<ContextRound>,
    val tail: List<ContextRound>,
    val cutMessageId: Long,
    val compactedTokens: Long,
)

internal object CompactPlanner {

    fun usableRounds(history: List<StoredMessage>): List<ContextRound> {
        val rounds = ArrayList<ContextRound>()
        var index = 0
        while (index < history.size) {
            val message = history[index]
            if (message.role != Role.USER) {
                index += 1
                continue
            }
            val reply = history.getOrNull(index + 1)
            if (reply != null && reply.role == Role.ASSISTANT && isUsable(reply)) {
                rounds.add(ContextRound(message, reply))
                index += 2
            } else {
                index += 1
            }
        }
        return rounds
    }

    fun isUsable(message: StoredMessage): Boolean {
        if (message.status != MessageStatus.FINISHED && message.status != MessageStatus.INCOMPLETE) return false
        val items = FragmentCodec.parse(message.fragmentsJson)
        if (items.any { it.string("type") == FragmentCodec.TYPE_TEMPLATE_RESPONSE }) return false
        val blocks = WireCodec.blocks(items)
        return WireCodec.plainText(blocks).isNotBlank()
    }

    fun effectiveHistory(history: List<StoredMessage>, cutMessageId: Long?): List<StoredMessage> {
        if (cutMessageId == null) return history
        val index = history.indexOfFirst { it.id == cutMessageId }
        if (index < 0) return history
        return history.subList(index + 1, history.size)
    }

    fun plan(history: List<StoredMessage>, cutMessageId: Long?, retainTokens: Long): CutPlan? {
        val rounds = usableRounds(effectiveHistory(history, cutMessageId))
        if (rounds.size < 2) return null
        var tailTokens = 0L
        var start = rounds.size
        while (start > 0) {
            val roundTokens = estimateRound(rounds[start - 1])
            if (tailTokens > 0 && tailTokens + roundTokens > retainTokens) break
            tailTokens += roundTokens
            start -= 1
        }
        if (start == 0) start = 1
        if (start >= rounds.size) start = rounds.size - 1
        val compacted = rounds.subList(0, start)
        val tail = rounds.subList(start, rounds.size)
        if (compacted.isEmpty() || tail.isEmpty()) return null
        val compactedTokens = compacted.sumOf { estimateRound(it) }
        if (compactedTokens < ContextBudget.minimumCompactedTokens()) return null
        return CutPlan(
            rounds = compacted,
            tail = tail,
            cutMessageId = compacted.last().assistant.id,
            compactedTokens = compactedTokens,
        )
    }

    fun estimateRound(round: ContextRound): Long =
        (ContextBudget.estimateStoredTokens(round.user) + ContextBudget.estimateStoredTokens(round.assistant)).toLong()
}
