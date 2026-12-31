package com.barberflow.app.mototaxi.talk

import androidx.room.withTransaction
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationSessionEntity
import com.mototaxiemdia.core.TalkState
import com.mototaxiemdia.core.TalkStateCodec
import com.mototaxiemdia.core.TalkStep
import org.json.JSONException
import org.json.JSONObject

data class StoredTalk(
    val state: TalkState,
    /** Mensagem que levou à pessoa a tela deste passo; `null` = não se sabe, conta como entregue. */
    val screenOutboxId: String?,
    val updatedAt: Long,
)

/** O passo fica em `conversation_sessions` (as telas e a mensageria leem dali) e o resto, em JSON, em `conversation_menus`. */
class RoomTalkStore(private val db: AppDatabase) {
    suspend fun load(conversationId: String): StoredTalk? = db.withTransaction {
        val session = db.dao().conversation(conversationId) ?: return@withTransaction null
        val saved = db.menus().get(conversationId)?.takeIf { it.kind == KIND }?.let { decode(it.itemsJson) }
        // A coluna do passo manda: é ela que a tela muda quando a secretária devolve a conversa ao robô.
        val state = when {
            session.step == TalkStep.HANDOFF.name -> (saved?.first ?: TalkState()).copy(step = TalkStep.HANDOFF)
            saved == null || saved.first.step == TalkStep.HANDOFF -> TalkState()
            else -> saved.first
        }
        StoredTalk(state, saved?.second, session.updatedAt)
    }

    suspend fun save(conversationId: String, clientId: String, talk: StoredTalk, now: Long) = db.withTransaction {
        db.dao().saveConversation(ConversationSessionEntity(conversationId, clientId, talk.state.step.name, now, talk.state.orderKey))
        db.menus().save(ConversationMenuEntity(conversationId, KIND, encode(talk), now))
    }

    companion object {
        const val KIND = "RIDE_STATE"
        private const val SCREEN = "screenOutboxId"
        private const val STATE = "state"

        internal fun encode(talk: StoredTalk): String =
            JSONObject().put(STATE, JSONObject(TalkStateCodec.toMap(talk.state))).put(SCREEN, talk.screenOutboxId).toString()

        /** Texto estragado ou de outra versão recomeça a conversa em vez de derrubar o robô. */
        internal fun decode(json: String): Pair<TalkState, String?>? = try {
            val root = JSONObject(json)
            val fields = root.getJSONObject(STATE)
            TalkStateCodec.fromMap(fields.keys().asSequence().associateWith { fields.getString(it) })
                ?.let { it to root.optString(SCREEN).ifEmpty { null } }
        } catch (_: JSONException) {
            null
        }
    }
}
