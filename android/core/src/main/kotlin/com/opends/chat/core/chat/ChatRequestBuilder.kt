package com.opends.chat.core.chat

import com.google.gson.JsonArray
import com.google.gson.JsonObject

internal object ChatRequestBuilder {
    const val MODEL = "deepseek-flash"
    const val SYSTEM_PROMPT = "该助手为DeepSeek，由深度求索公司创造。"

    fun build(
        messages: JsonArray,
        thinkingEnabled: Boolean,
        searchEnabled: Boolean,
        titleEnabled: Boolean,
        includeReadUrl: Boolean = true,
        model: String = MODEL,
        system: String = SYSTEM_PROMPT,
    ): JsonObject {
        val tools = JsonArray()
        if (includeReadUrl) {
            tools.add(JsonObject().apply {
                addProperty("type", "deepseek_read_url")
                addProperty("name", "deepseek_read_url")
            })
        }
        if (searchEnabled) {
            tools.add(JsonObject().apply {
                addProperty("type", "deepseek_web_search")
                addProperty("name", "deepseek_web_search")
            })
        }
        return JsonObject().apply {
            addProperty("model", model)
            addProperty("system", system)
            add("messages", messages)
            add("thinking", JsonObject().apply {
                addProperty("type", if (thinkingEnabled) "enabled" else "disabled")
            })
            if (tools.size() > 0) add("tools", tools)
            if (titleEnabled) {
                add("title", JsonObject().apply { addProperty("enabled", true) })
            }
            addProperty("stream", true)
        }
    }
}
