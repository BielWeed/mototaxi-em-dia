package com.barberflow.app.mototaxi.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ERASE_CONFIRMATION_PREFIX_SQL
import kotlinx.coroutines.flow.Flow

/**
 * Guarda de exclusividade de conversa para limpeza/coleta de `outbox` e avisos no apagamento: nenhum outro cliente ativo
 * (`anonymizedAt IS NULL`) pode possuir vínculo, sessão ou qualquer pedido (aberto ou fechado) nessa conversa.
 */
private const val EXCLUSIVE_CONVERSATION_GUARD_SQL =
    "NOT EXISTS (" +
        "SELECT 1 FROM messaging_bindings b JOIN clients c ON c.id = b.clientId " +
        "WHERE b.conversationId = :conversationId AND b.clientId != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM conversation_sessions s JOIN clients c ON c.id = s.clientId " +
        "WHERE s.conversationId = :conversationId AND s.clientId != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM rides o JOIN clients c ON c.id = o.passengerId " +
        "WHERE o.conversationId = :conversationId AND o.passengerId != :clientId AND c.anonymizedAt IS NULL" +
        ")"

/**
 * Guarda para operações de apagamento sobre `messaging_bindings`, `outbox`, `conversation_menus` e
 * `conversation_sessions`: preserva conversas nas quais outro cliente ativo (`anonymizedAt IS NULL`)
 * mantém vínculo ou sessão, inclusive quando `messaging_bindings.clientId != conversation_sessions.clientId`.
 */
private const val NO_OTHER_ACTIVE_CLIENT_FOR_BINDINGS_SQL =
    "NOT EXISTS (" +
        "SELECT 1 FROM messaging_bindings b JOIN clients c ON c.id = b.clientId " +
        "WHERE b.conversationId = messaging_bindings.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM conversation_sessions s JOIN clients c ON c.id = s.clientId " +
        "WHERE s.conversationId = messaging_bindings.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ")"

private const val NO_OTHER_ACTIVE_CLIENT_FOR_OUTBOX_SQL =
    "NOT EXISTS (" +
        "SELECT 1 FROM messaging_bindings b JOIN clients c ON c.id = b.clientId " +
        "WHERE b.conversationId = outbox.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM conversation_sessions s JOIN clients c ON c.id = s.clientId " +
        "WHERE s.conversationId = outbox.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ")"

private const val NO_OTHER_ACTIVE_CLIENT_FOR_MENUS_SQL =
    "NOT EXISTS (" +
        "SELECT 1 FROM messaging_bindings b JOIN clients c ON c.id = b.clientId " +
        "WHERE b.conversationId = conversation_menus.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM conversation_sessions s JOIN clients c ON c.id = s.clientId " +
        "WHERE s.conversationId = conversation_menus.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ")"

private const val NO_OTHER_ACTIVE_CLIENT_FOR_SESSIONS_SQL =
    "NOT EXISTS (" +
        "SELECT 1 FROM messaging_bindings b JOIN clients c ON c.id = b.clientId " +
        "WHERE b.conversationId = conversation_sessions.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ") " +
        "AND NOT EXISTS (" +
        "SELECT 1 FROM conversation_sessions s JOIN clients c ON c.id = s.clientId " +
        "WHERE s.conversationId = conversation_sessions.conversationId AND c.id != :clientId AND c.anonymizedAt IS NULL" +
        ")"

/** Passageiro e o apagamento dos dados dele. */
@Dao
interface PassengerDao {
    @Query("SELECT * FROM clients WHERE id = :id")
    suspend fun client(id: String): ClientEntity?

    @Query("SELECT id FROM clients WHERE anonymizedAt IS NOT NULL")
    suspend fun anonymizedClientIds(): List<String>

    @Query("UPDATE clients SET name = :name, nameConfirmed = 1 WHERE id = :id AND anonymizedAt IS NULL")
    suspend fun confirmName(id: String, name: String): Int

    @Query("UPDATE clients SET savedAddress = :address, savedNeighborhoodId = :placeId, lastOrderAt = :at WHERE id = :id AND anonymizedAt IS NULL")
    suspend fun rememberPickup(id: String, address: String, placeId: String?, at: Long): Int

    /**
     * Quem já disse o nome, foi cadastrado à mão ou veio dos contatos; do mais recente para o mais antigo. Quem só escreveu (o
     * cadastro provisório do robô) fica em "Pessoas sem cadastro".
     */
    @Query(
        "SELECT c.id AS id, c.name AS name, c.phone AS phone, " +
            "(SELECT COUNT(*) FROM rides r WHERE r.passengerId = c.id AND r.status != 'CANCELLED') AS rides, " +
            "(SELECT MAX(r.createdAt) FROM rides r WHERE r.passengerId = c.id AND r.status != 'CANCELLED') AS lastAt " +
            "FROM clients c WHERE c.anonymizedAt IS NULL AND (c.nameConfirmed = 1 OR c.source IS NULL OR c.source != 'whatsapp') ORDER BY lastAt IS NULL, lastAt DESC, c.name COLLATE NOCASE",
    )
    fun passengers(): Flow<List<PassengerRow>>

    @Query("UPDATE messaging_bindings SET detectedPhone = :phone WHERE conversationId = :conversationId")
    suspend fun setDetectedPhone(conversationId: String, phone: String?): Int

    @Query("UPDATE messaging_bindings SET attentionReason = :reason, attentionAt = :at WHERE conversationId = :conversationId")
    suspend fun markAttention(conversationId: String, reason: String, at: Long): Int

    @Query("UPDATE messaging_bindings SET attentionReason = NULL, attentionAt = NULL WHERE conversationId = :conversationId")
    suspend fun clearAttention(conversationId: String): Int

    @Query(
        "UPDATE clients SET " +
            "name = :removedName, " +
            "phone = '', " +
            "nameConfirmed = 0, " +
            "savedAddress = NULL, " +
            "savedReference = NULL, " +
            "savedNeighborhoodId = NULL, " +
            "lgpdNoticeShownAt = NULL, " +
            // A origem guarda o nome do contato, o apelido e a chave do contato (cliente trazido dos contatos): tudo é dado pessoal.
            "source = NULL, " +
            "anonymizedAt = :now " +
            "WHERE id = :clientId",
    )
    suspend fun anonymizeClient(clientId: String, removedName: String, now: Long): Int

    @Query(
        "UPDATE messaging_bindings SET displayLabel = :label, detectedPhone = NULL, attentionReason = NULL, attentionAt = NULL " +
            "WHERE (clientId = :clientId " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)) " +
            "AND $NO_OTHER_ACTIVE_CLIENT_FOR_BINDINGS_SQL",
    )
    suspend fun anonymizeBindingsForClient(clientId: String, label: String): Int

    /**
     * "Apagar dados" pela DONA: o que ainda está na fila (PENDING) ou reservado para sair (UNCERTAIN) não sai mais. Roda na
     * mesma transação do apagamento e ANTES de [clearFinishedOutboxBodiesForClient] (que então limpa o texto destas linhas) e
     * de [deleteSessionsForClient] (a sessão também diz quais conversas são do cliente). O APAGAR pedido pelo cliente no
     * WhatsApp não passa por aqui. Preserva conversas em que outro cliente ativo mantém vínculo ou sessão.
     */
    @Query(
        "UPDATE outbox SET state='CANCELLED' " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)) " +
            "AND $NO_OTHER_ACTIVE_CLIENT_FOR_OUTBOX_SQL",
    )
    suspend fun cancelUnsentOutboxForClient(clientId: String): Int

    /**
     * APAGAR: texto das mensagens já encerradas (SENT/FAILED/CANCELLED) e dos avisos manuais
     * registrados pelo dono (MANUAL_NOTIFY) some; PENDING (a resposta do próprio APAGAR) e
     * UNCERTAIN (em envio) ficam. Preserva conversas em que outro cliente ativo mantém vínculo ou sessão.
     */
    @Query(
        "UPDATE outbox SET body = '' " +
            "WHERE state IN ('SENT', 'FAILED', 'CANCELLED', 'MANUAL_NOTIFY') AND body != '' " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)) " +
            "AND $NO_OTHER_ACTIVE_CLIENT_FOR_OUTBOX_SQL",
    )
    suspend fun clearFinishedOutboxBodiesForClient(clientId: String): Int

    /**
     * Retorna 1 quando nenhum outro cliente ativo possui vínculo, sessão ou qualquer pedido (aberto ou fechado)
     * nessa conversa, reutilizando exatamente [EXCLUSIVE_CONVERSATION_GUARD_SQL].
     */
    @Query("SELECT CASE WHEN $EXCLUSIVE_CONVERSATION_GUARD_SQL THEN 1 ELSE 0 END")
    suspend fun isConversationExclusiveToClient(conversationId: String, clientId: String): Int

    /**
     * Cancela linhas ainda não enviadas (`PENDING`/`UNCERTAIN`) de uma conversa desligada referenciada por pedido do cliente
     * apagado, somente quando nenhum outro cliente ativo possui vínculo, sessão ou pedido nessa conversa.
     */
    @Query(
        "UPDATE outbox SET state = 'CANCELLED' " +
            "WHERE conversationId = :conversationId " +
            "AND state IN ('PENDING', 'UNCERTAIN') " +
            "AND $EXCLUSIVE_CONVERSATION_GUARD_SQL",
    )
    suspend fun cancelUnsentOutboxForExclusiveConversation(conversationId: String, clientId: String): Int

    /**
     * Limpa o corpo das mensagens encerradas (`SENT`/`FAILED`/`CANCELLED`/`MANUAL_NOTIFY`) de uma conversa desligada
     * referenciada por pedido do cliente apagado, somente quando nenhum outro cliente ativo possui vínculo, sessão ou pedido
     * nessa conversa. Preserva o texto fixo de confirmação do próprio APAGAR.
     */
    @Query(
        "UPDATE outbox SET body = '' " +
            "WHERE conversationId = :conversationId " +
            "AND state IN ('SENT', 'FAILED', 'CANCELLED', 'MANUAL_NOTIFY') AND body != '' " +
            "AND body NOT LIKE '$ERASE_CONFIRMATION_PREFIX_SQL' " +
            "AND $EXCLUSIVE_CONVERSATION_GUARD_SQL",
    )
    suspend fun clearFinishedOutboxBodiesForExclusiveConversation(conversationId: String, clientId: String): Int

    @Query(
        "DELETE FROM conversation_menus " +
            "WHERE (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)) " +
            "AND $NO_OTHER_ACTIVE_CLIENT_FOR_MENUS_SQL",
    )
    suspend fun deleteMenusForClient(clientId: String): Int

    @Query(
        "DELETE FROM conversation_sessions " +
            "WHERE (clientId = :clientId " +
            "OR conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId)) " +
            "AND $NO_OTHER_ACTIVE_CLIENT_FOR_SESSIONS_SQL",
    )
    suspend fun deleteSessionsForClient(clientId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertErasedClient(value: ErasedClientEntity): Long

    @Query("SELECT * FROM erased_clients ORDER BY erasedAt, clientId")
    suspend fun erasedClients(): List<ErasedClientEntity>
}
