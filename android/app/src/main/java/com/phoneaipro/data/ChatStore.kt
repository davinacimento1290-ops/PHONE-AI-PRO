package com.phoneaipro.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ChatStore(private val dao: ChatDao) {
    fun conversations(): Flow<List<ConversationEntity>> = dao.observeConversations()

    fun messages(conversationId: String): Flow<List<MessageEntity>> =
        dao.observeMessages(conversationId)

    suspend fun createConversation(): ConversationEntity {
        val now = System.currentTimeMillis()
        val conversation = ConversationEntity(
            id = UUID.randomUUID().toString(),
            title = "Nova conversa",
            createdAt = now,
            updatedAt = now
        )
        dao.insertConversation(conversation)
        return conversation
    }

    suspend fun ensureConversation(id: String?): ConversationEntity =
        id?.let { dao.getConversation(it) } ?: createConversation()

    suspend fun addMessage(conversationId: String, role: String, content: String) {
        require(role == "user" || role == "assistant") { "Papel de mensagem inválido." }
        val now = System.currentTimeMillis()
        dao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                content = content,
                createdAt = now
            )
        )
        dao.touchConversation(conversationId, now)
        if (role == "user") {
            val conversation = dao.getConversation(conversationId)
            if (conversation?.title == "Nova conversa") {
                val title = content.trim().replace(Regex("\\s+"), " ").take(42)
                if (title.isNotBlank()) dao.renameConversation(conversationId, title, now)
            }
        }
    }

    suspend fun historyForApi(conversationId: String): List<MessageEntity> =
        dao.getMessages(conversationId).takeLast(20)

    suspend fun rename(id: String, title: String) {
        val normalized = title.trim().take(60)
        require(normalized.isNotBlank()) { "O título não pode ficar vazio." }
        dao.renameConversation(id, normalized, System.currentTimeMillis())
    }

    suspend fun delete(id: String) = dao.deleteConversation(id)
}
