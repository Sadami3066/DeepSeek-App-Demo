package com.opends.chat.core.chat

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.opends.chat.core.db.FragmentCodec
import com.opends.chat.core.util.array
import com.opends.chat.core.util.string

internal object CompactionPrompt {
    const val SUMMARY_OPEN = "<compacted-summary>"
    const val SUMMARY_CLOSE = "</compacted-summary>"

    const val PREAMBLE = "以下是自动生成的对话检查点，用于替代较早的对话内容。把它视为已经发生的事实背景，" +
        "直接基于后续消息继续对话；不要向用户提及本次压缩或检查点本身。"

    const val SYSTEM = "你是一个对话压缩引擎，负责把对话整理成结构化检查点。"

    private const val MAX_SUMMARY_TOKENS = 8192

    private val INSTRUCTION = """
你是一个对话压缩引擎。请把上面的对话记录压缩成一份结构化检查点，使另一个模型在没有原始记录的情况下也能准确继续对话。
严格按下面的 Markdown 结构输出，逐节保留、顺序不变，空节写「（无）」，不要输出结构以外的任何内容：

## 用户目标与意图
- [用户最初和不断变化的目标；措辞重要时保留原话]

## 关键事实与设定
- [人物、地点、时间、数字、专有名词、已确认的设定与事实]

## 已发生的事件
- [按时间顺序的关键事件、决定与结果]

## 未完成事项
- [用户明确要求但尚未完成的事]

## 当前工作
- [检查点发生时的进行中状态]

## 下一步
- [最符合最近请求的下一步动作，或「（无）」]

## 重要上下文
- [用户的偏好与明确要求、约定、未解决的问题、继续对话所需的其他信息]

规则：
- 简洁，用要点，不写长段落；保留人名、数字、专有名词、承诺和用户明确要求。
- 如果对话中已有此前检查点，保留仍然成立的事实，丢弃过时信息，合并成一份。
- 不要提及「压缩」「总结」或本次请求。
- 只输出检查点文本。
""".trimIndent()

    fun transcript(previousSummary: String?, rounds: List<ContextRound>): String = buildString {
        if (!previousSummary.isNullOrBlank()) {
            appendLine("[此前的检查点]")
            appendLine(previousSummary)
            appendLine()
        }
        appendLine("[对话记录]")
        rounds.forEach { round ->
            appendLine("用户：")
            appendLine(userText(round.user))
            appendLine("助手：")
            appendLine(assistantText(round.assistant))
            appendLine()
        }
    }

    fun requestBody(transcript: String, model: String): JsonObject {
        val messages = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", transcript + "\n\n" + INSTRUCTION)
            })
        }
        return JsonObject().apply {
            addProperty("model", model)
            addProperty("system", SYSTEM)
            addProperty("max_tokens", MAX_SUMMARY_TOKENS)
            add("messages", messages)
            add("thinking", JsonObject().apply { addProperty("type", "disabled") })
            addProperty("stream", true)
        }
    }

    fun systemPrompt(base: String, summary: String?): String {
        if (summary.isNullOrBlank()) return base
        return buildString {
            append(base)
            append("\n\n")
            append(PREAMBLE)
            append("\n\n")
            append(SUMMARY_OPEN)
            append('\n')
            append(summary)
            append('\n')
            append(SUMMARY_CLOSE)
        }
    }

    private fun userText(message: com.opends.chat.core.db.StoredMessage): String {
        val items = FragmentCodec.parse(message.fragmentsJson)
        val text = WireCodec.requestText(items)
        val files = items.filter { it.string("type") == FragmentCodec.TYPE_FILE }
            .flatMap { item ->
                item.array("files")?.mapNotNull { element ->
                    if (!element.isJsonObject) null else element.asJsonObject.string("file_name")
                } ?: emptyList()
            }
            .filter { it.isNotBlank() }
        return buildString {
            append(text)
            if (files.isNotEmpty()) {
                if (isNotEmpty()) append('\n')
                append("附件：")
                append(files.joinToString("、"))
            }
        }.ifBlank { "（无文字内容）" }
    }

    private fun assistantText(message: com.opends.chat.core.db.StoredMessage): String {
        val items = FragmentCodec.parse(message.fragmentsJson)
        val text = WireCodec.plainText(WireCodec.blocks(items)).trim()
        return text.ifBlank { "（无文字回复）" }
    }
}
