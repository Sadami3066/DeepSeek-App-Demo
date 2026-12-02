package com.opends.chat.core.net

internal interface WireSettings {
    fun apiKey(): String
    fun baseUrl(): String
    fun backupApiKey(): String
}
