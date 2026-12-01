package com.gravity.remote.data.local

import android.content.Context
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ConversationRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ConversationCacheRepository(context: Context) {
    private val rootDir = File(context.filesDir, "gravity_conversations")
    private val indexFile = File(rootDir, "conversations_index.json")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun loadConversations(): List<ConversationRecord> = withContext(Dispatchers.IO) {
        if (!indexFile.isFile) return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<ConversationRecord>>(indexFile.readText())
        }.getOrElse { emptyList() }
    }

    suspend fun saveConversations(list: List<ConversationRecord>) = withContext(Dispatchers.IO) {
        runCatching {
            rootDir.mkdirs()
            val trimmed = list.take(120)
            val tmp = File(rootDir, "conversations_index.json.tmp")
            tmp.writeText(json.encodeToString(trimmed))
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    suspend fun loadMessages(pcId: String, convId: String): List<ChatItem> = withContext(Dispatchers.IO) {
        val file = messageFile(pcId, convId)
        if (!file.isFile) return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<ChatItem>>(file.readText())
        }.getOrElse { emptyList() }
    }

    suspend fun saveMessages(pcId: String, convId: String, items: List<ChatItem>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        runCatching {
            rootDir.mkdirs()
            val file = messageFile(pcId, convId)
            val tmp = File(rootDir, "${file.name}.tmp")
            val sanitized = items.map { item ->
                when (item) {
                    is ChatItem.AssistantMessage -> if (item.isStreaming) item.copy(isStreaming = false) else item
                    is ChatItem.ThoughtBlock -> if (item.isStreaming) item.copy(isStreaming = false) else item
                    else -> item
                }
            }
            tmp.writeText(json.encodeToString(sanitized))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    suspend fun removeConversation(pcId: String, convId: String) = withContext(Dispatchers.IO) {
        runCatching {
            messageFile(pcId, convId).delete()
        }
    }

    private fun messageFile(pcId: String, convId: String): File {
        val key = "${safeName(pcId)}__${safeName(convId)}.json"
        return File(rootDir, key)
    }

    private fun safeName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
}
