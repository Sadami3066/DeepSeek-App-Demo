package com.opends.chat.core.chat

internal object BackupProvider {
    const val BASE_URL = "https://opencode.ai/inference/go"
    const val MODEL = "deepseek-v4.1-flash"
    const val SESSION_HEADER = "x-opencode-session"
    const val ENDPOINT = "/v1/messages"
    const val VERIFY_TEXT = "ping"
}
