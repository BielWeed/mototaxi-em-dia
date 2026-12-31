package com.barberflow.app.mototaxi.data

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity

internal const val ANONYMIZED_CONVERSATION_LABEL = "Conversa removida"

internal data class EraseOutcome(
    val erased: Boolean,
    /** Conversas da pessoa, para encerrar os avisos dela na bandeja do celular DEPOIS de gravar. */
    val boundConversationIds: List<String> = emptyList(),
    val exclusiveConversationIds: List<String> = emptyList(),
    val rideGroups: List<String> = emptyList(),
    /** Corrida em andamento guarda nome e endereço até acabar. */
    val openRidesKept: Boolean = false,
)

/**
 * Apaga nome, telefone e endereço. Corrida em andamento precisa deles e é limpa assim que acabar
 * ([RideDao.anonymizeFinishedOfErased]). [byOwner]: a secretária apagou, então nada mais sai para a pessoa; pedido pela conversa, a
 * resposta que confirma ainda sai.
 */
internal suspend fun erasePassenger(db: AppDatabase, clientId: String, now: Long, byOwner: Boolean): EraseOutcome =
    erase(db, clientId, now, byOwner, withTwins = true)

private suspend fun erase(db: AppDatabase, clientId: String, now: Long, byOwner: Boolean, withTwins: Boolean): EraseOutcome = db.withTransaction {
    val people = db.passengers()
    val rides = db.rides()
    val client = people.client(clientId) ?: return@withTransaction EraseOutcome(erased = false)
    if (client.anonymizedAt != null) return@withTransaction EraseOutcome(erased = true)
    // Só as fichas de quem pediu. As fichas parecidas com elas já são de outra pessoa: "Ana Silva" leva "Ana", e não "Ana Souza".
    val twins = if (withTwins) PhoneBook.read(db).twinsOf(client) else emptyList()
    linkRidesByPhone(db, client, twins)
    val bound = db.clientesDao().bindingsOfClientAll(clientId).map { it.conversationId }
    val fromRides = rides.conversationsOf(clientId)
    val exclusive = (bound + fromRides).distinct().filter { people.isConversationExclusiveToClient(it, clientId) == 1 }
    val groups = rides.groupsOf(clientId)
    val live = rides.liveGroupsOf(clientId).toSet()
    if (byOwner) {
        people.cancelUnsentOutboxForClient(clientId)
        fromRides.forEach { people.cancelUnsentOutboxForExclusiveConversation(it, clientId) }
    }
    val stillSending = if (byOwner) emptySet() else live
    groups.filter { it !in stillSending }.forEach { rides.cancelConfirmation(it) }
    groups.forEach { rides.clearConfirmationText(it) }
    // A limpeza das mensagens usa os vínculos e as sessões para achar as conversas: antes de as sessões saírem.
    applyErasure(db, clientId, now)
    people.clearFinishedOutboxBodiesForClient(clientId)
    fromRides.forEach { people.clearFinishedOutboxBodiesForExclusiveConversation(it, clientId) }
    people.deleteMenusForClient(clientId)
    people.deleteSessionsForClient(clientId)
    people.insertErasedClient(ErasedClientEntity(clientId, now))
    // Cadastrada à mão e também pela conversa: "seus dados foram apagados" precisa valer para as duas fichas.
    val others = twins.map { erase(db, it.id, now, byOwner, withTwins = false) }
    EraseOutcome(
        erased = true,
        boundConversationIds = bound,
        exclusiveConversationIds = exclusive,
        rideGroups = groups + others.flatMap { it.rideGroups },
        openRidesKept = live.isNotEmpty() || others.any { it.openRidesKept },
    )
}

/**
 * A corrida anotada só com o telefone de quem está sendo apagado sai junto, também a de uma cópia antiga: o número é dado dele.
 * Número de mais de um cadastro fica de fora: a corrida pode ser do outro, e cada uma se apaga pela tela dela.
 */
private suspend fun linkRidesByPhone(db: AppDatabase, client: ClientEntity, twins: List<ClientEntity> = emptyList()) {
    val loose = db.rides().phonesWithoutPassenger()
    if (loose.isEmpty()) return
    val book = PhoneBook.read(db)
    loose.filter { book.ownsAlone(client, it, twins) }.forEach { db.rides().linkPassenger(it, client.id) }
}

/** Também usado ao restaurar uma cópia: quem pediu para sair não volta com ela. */
internal suspend fun applyErasure(db: AppDatabase, clientId: String, now: Long) {
    db.passengers().client(clientId)?.let { linkRidesByPhone(db, it) }
    db.rides().anonymizeFinished(clientId, ANONYMIZED_CLIENT_NAME)
    db.passengers().anonymizeClient(clientId, ANONYMIZED_CLIENT_NAME, now)
    db.passengers().anonymizeBindingsForClient(clientId, ANONYMIZED_CONVERSATION_LABEL)
}
