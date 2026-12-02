package com.opends.chat.core.chat

import com.opends.chat.core.db.FragmentCodec
import com.opends.chat.core.db.StoredMessage
import com.opends.chat.core.util.string

internal object ContextBudget {
    const val CONTEXT_WINDOW = 1_048_576
    const val RETAIN_TOKENS = 167_772L
    private const val MIN_COMPACTED_TOKENS = 2_048

    fun thresholdTokens(percent: Int): Long =
        CONTEXT_WINDOW.toLong() * percent.coerceIn(1, 100) / 100

    fun estimateTokens(text: String): Int {
        var cjk = 0
        var other = 0
        var index = 0
        while (index < text.length) {
            val code = text.codePointAt(index)
            index += Character.charCount(code)
            when {
                code == ' '.code || code == '\n'.code || code == '\t'.code || code == '\r'.code -> Unit
                code in 0x2E80..0x9FFF || code in 0xF900..0xFAFF || code in 0xFF00..0xFFEF -> cjk += 1
                code in 0x1F000..0x1FAFF -> other += 2
                else -> other += 1
            }
        }
        return cjk + (other + 2) / 3
    }

    fun estimateStoredTokens(message: StoredMessage): Int {
        val items = FragmentCodec.parse(message.fragmentsJson)
        val text = buildString {
            items.forEach { item ->
                when (item.string("type")) {
                    FragmentCodec.TYPE_REQUEST,
                    FragmentCodec.TYPE_RESPONSE,
                    FragmentCodec.TYPE_THINK,
                    FragmentCodec.TYPE_TEMPLATE_RESPONSE -> append(item.string("content").orEmpty())
                    else -> Unit
                }
                append('\n')
            }
        }
        return estimateTokens(text) + 8
    }

    fun minimumCompactedTokens(): Int = MIN_COMPACTED_TOKENS
}
