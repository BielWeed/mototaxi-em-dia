package com.barberflow.app.mototaxi.talk

import androidx.room.withTransaction
import com.barberflow.app.clientes.normalizeSearchText
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.clientes.stripControlAndInvisibleMarks
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.parseMenuNumber
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OUTBOX_LEFT_BEHIND
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.data.mayHaveArrived
import com.barberflow.app.messaging.CONFIRMATION_DEDUP_PREFIX
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.InboundConversationCoordinator
import com.barberflow.app.messaging.InboundConversationEngine
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.EraseOutcome
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.baseRegistered
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.data.openRidesOf
import com.barberflow.app.mototaxi.data.toDayHours
import com.barberflow.app.mototaxi.data.toPlace
import com.barberflow.app.mototaxi.data.toRide
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.InputKind
import com.mototaxiemdia.core.OpenRide
import com.mototaxiemdia.core.Passenger
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.RideTalk
import com.mototaxiemdia.core.RideUnderstanding
import com.mototaxiemdia.core.TalkContext
import com.mototaxiemdia.core.TalkEffect
import com.mototaxiemdia.core.TalkInput
import com.mototaxiemdia.core.TalkState
import com.mototaxiemdia.core.TalkStep
import com.mototaxiemdia.core.isClearYes
import com.mototaxiemdia.core.isSmallTalk
import com.mototaxiemdia.core.originalMessageNote
import java.util.UUID

internal const val REPLY_ID_PREFIX = "reply:"

/** Separa, na chave da confirmação, o grupo de corridas que ela confirma. */
internal const val CONFIRMATION_RIDE_MARKER = "|o:"

/** Marca, na chave, a tela de confirmação que voltou porque a resposta da pessoa parecia mais velha que ela. */
private const val SHOWN_AGAIN_PREFIX = "again:"

/** Toda tela de confirmação guarda na chave a hora da mensagem que ela responde (relógio da pessoa) e a hora em que a base a leu. */
private const val SCREEN_PREFIX = "screen:"

/** Menos que isto depois de a tela sair, a resposta foi escrita antes de a pessoa ler. */
private const val READING_MS = 3_000L

/** Passos em que um número ou um "sim" gravam, cancelam, apagam ou liberam o valor: só valem para a tela que a pessoa tem na frente. */
private val COMMITTING = setOf(TalkStep.REVIEW, TalkStep.CONFIRM_AREA, TalkStep.CANCEL_CONFIRM, TalkStep.ERASE_CONFIRM)

/** A conversa é de um motoqueiro da base? O robô se cala com ele, e a tela não o mostra como "pessoa sem cadastro". */
internal fun isDriver(drivers: List<DriverEntity>, phone: String?, label: String): Boolean {
    val known = phone?.ifBlank { null }?.let { "+" + it.trimStart('+') }
    if (known != null) return drivers.any { it.phone.isNotBlank() && phonesMatchForComparison(it.phone, known) }
    val name = normalizeSearchText(label)
    return drivers.any { driver -> normalizeSearchText(driver.name).let { it.isNotEmpty() && name in DRIVER_LABELS.map { word -> "$it $word" } } }
}

private val DRIVER_LABELS = listOf("moto", "motoqueiro", "mototaxi", "moto taxi", "mototaxista")

/** Passos de pergunta aberta: a resposta é o texto dela, e não uma escolha de tela. */
private val OPEN_QUESTIONS = setOf(
    TalkStep.START, TalkStep.ASK_NAME, TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA,
    TalkStep.PARCEL_WHAT, TalkStep.PARCEL_RECEIVER, TalkStep.ASK_WHEN, TalkStep.PRICE_ASK,
)

internal fun isTalkTimedOut(updatedAt: Long, now: Long, timeoutMinutes: Int): Boolean =
    if (updatedAt <= 0L || now <= 0L || timeoutMinutes <= 0) false else if (now >= updatedAt) now - updatedAt > timeoutMinutes * 60_000L else updatedAt - now > FUTURE_GENERATION_TOLERANCE_MS

/** Motor do mototáxi na porta que a mensageria usa. */
val ProductionRideEngine: InboundConversationEngine = RideInboundEngine()

internal class RideInboundEngine : InboundConversationEngine {
    override fun handlesMedia(kind: MediaKind): Boolean = kind != MediaKind.TEXT && kind != MediaKind.DELETED && kind != MediaKind.REACTION

    override suspend fun clientRetired(db: AppDatabase, clientId: String): Boolean = db.passengers().client(clientId)?.anonymizedAt != null

    override suspend fun acceptsTurns(db: AppDatabase): Boolean = baseRegistered(db)

    /** Motoqueiro combina com a base, não pede corrida. Salvo na agenda, ele chega sem número: aí vale "João Moto", nunca só "João". */
    override suspend fun isStaff(db: AppDatabase, conversationId: String, phone: String?, label: String): Boolean {
        val known = phone?.ifBlank { null } ?: db.dao().messagingBinding(conversationId)?.detectedPhone
        return isDriver(db.rides().drivers(), known, label)
    }

    /** O segundo "1" (ou "sim") do resumo não pode virar uma escolha na tela seguinte. Em qualquer outro passo ele pode ser de verdade. */
    override suspend fun isRedundantRepeat(
        db: AppDatabase,
        conversationId: String,
        body: String,
        priorReplyDedupKey: String?,
        now: Long,
    ): Boolean {
        if (parseMenuNumber(body) != 1 && !isClearYes(body)) return false
        val stored = RoomTalkStore(db).load(conversationId) ?: return false
        val timeout = (db.dao().conversationPreferences() ?: ConversationPreferencesEntity()).timeoutMinutes
        if (isTalkTimedOut(stored.updatedAt, now, timeout)) return false
        return if (priorReplyDedupKey == null) {
            stored.state.step == TalkStep.REVIEW
        } else {
            stored.state.step == TalkStep.START && priorReplyDedupKey.startsWith(CONFIRMATION_DEDUP_PREFIX)
        }
    }

    override fun open(db: AppDatabase, isBlocked: suspend (conversationId: String) -> Boolean): InboundConversationCoordinator =
        RideCoordinator(db, isBlocked)
}

/**
 * Um turno da conversa, inteiro dentro da transação do processador: o que o robô diz e o que fica gravado (corrida, cancelamento,
 * nome) entram juntos ou não entram.
 */
class RideCoordinator(
    private val db: AppDatabase,
    private val isBlocked: suspend (String) -> Boolean,
    private val newKey: () -> String = { UUID.randomUUID().toString() },
) : InboundConversationCoordinator {
    private val talk = RideTalk()
    private val sessions = RoomTalkStore(db)

    /** Telas nascidas neste lote: a mensagem seguinte do mesmo lote é digitação adiantada e responde a elas. */
    private val typedAhead = mutableSetOf<String>()

    private enum class Screen { REACHED, QUEUED, LOST }

    private val silent = InboundTurnResult(duplicate = false, reply = null, outboxId = null, unrecognizedInput = false)

    override suspend fun process(turn: InboundTurn, preservePendingPrompt: Boolean): InboundTurnResult = db.withTransaction {
        require(turn.eventId.isNotBlank() && turn.conversationId.isNotBlank() && turn.clientId.isNotBlank())
        val dao = db.dao()
        if (dao.insertEvent(InboundEventEntity(turn.eventId, turn.now)) == -1L) return@withTransaction silent.copy(duplicate = true)
        if (turn.detectedPhone != null) db.passengers().setDetectedPhone(turn.conversationId, turn.detectedPhone.trim().ifEmpty { null })
        if (isBlocked(turn.conversationId) || !baseRegistered(db)) {
            dao.cancelPendingOutbox(turn.conversationId)
            return@withTransaction silent
        }
        val stored = sessions.load(turn.conversationId)

        // Com a atendente: a despedida que ainda está na fila sai; depois dela, silêncio.
        if (stored?.state?.step == TalkStep.HANDOFF) {
            val farewell = stored.screenOutboxId?.let { dao.outboxMessage(it) }?.takeIf { it.conversationId == turn.conversationId && it.canStillLeave() }
            return@withTransaction silent.copy(outboxId = farewell?.id)
        }
        val timeout = (dao.conversationPreferences() ?: ConversationPreferencesEntity()).timeoutMinutes
        val timedOut = stored != null && isTalkTimedOut(stored.updatedAt, turn.now, timeout)
        val pending = if (preservePendingPrompt && stored != null && !timedOut) pendingPrompt(turn.conversationId) else null
        if (turn.mediaKind == MediaKind.DELETED || turn.mediaKind == MediaKind.REACTION) {
            return@withTransaction silent.copy(outboxId = pending?.id)
        }
        val screen = if (preservePendingPrompt && stored != null && !timedOut) screenOf(turn, stored) else Screen.REACHED

        val client = db.passengers().client(turn.clientId)
        val places = db.base().places().map { it.toPlace() }
        val store = RideStore(db, now = { turn.now })
        val settings = store.settingsNow()

        if (pending != null && stored != null && turn.mediaKind == MediaKind.TEXT) {
            // Tela de escolha que ainda não saiu: o que a pessoa mandou não responde a ela. A mesma linha sai agora.
            if (screen == Screen.QUEUED && stored.state.step !in OPEN_QUESTIONS && !isCommand(turn, settings.zoneId)) {
                // O "sim" já foi dado uma vez, e a tela que sai agora responde a ele: o próximo vale.
                if (stored.state.step in COMMITTING && stored.state.misses > 0 && isYes(turn)) {
                    sessions.save(turn.conversationId, turn.clientId, stored.copy(state = stored.state.copy(misses = 0)), turn.now)
                }
                return@withTransaction silent.copy(outboxId = stored.screenOutboxId)
            }
            // "Rua Goiás, 120" e logo "portão azul": complemento do endereço, e não o destino que ainda nem foi perguntado.
            val complement = pickupComplement(stored, pending, turn)
            if (complement != null) {
                val draft = stored.state.draft
                sessions.save(
                    turn.conversationId, turn.clientId,
                    stored.copy(state = stored.state.copy(draft = draft.copy(pickup = "${draft.pickup}, $complement".take(MAX_ADDRESS)))),
                    turn.now,
                )
                return@withTransaction silent.copy(outboxId = pending.id)
            }
        }

        val state = stored?.state ?: TalkState()
        val delivered = screen == Screen.REACHED && (state.step !in COMMITTING || timedOut || answersWhatThePersonSees(turn, stored))
        dao.cancelSupersededOutbox(turn.conversationId)
        val open = client?.let { openRidesOf(db, it) }.orEmpty().map { it.toRide() }
        val ctx = TalkContext(
            settings = settings,
            hours = db.base().hours().map { it.toDayHours() },
            places = places,
            passenger = client.toPassenger(),
            openRides = open.map { ride -> OpenRide(ride, ride.driverId?.let { db.rides().driver(it)?.name }) },
            freeDrivers = store.freeDrivers(),
            now = turn.now,
            timedOut = timedOut,
            screenDelivered = delivered,
            newKey = newKey,
        )
        var next = talk.handle(state, TalkInput(turn.body, turn.mediaKind.toInputKind()), ctx)
        var createdGroup: String? = null
        var confirmedGroup: String? = null
        var cancelledGroup: String? = null
        var erased: EraseOutcome? = null
        var name = client?.takeIf { it.nameConfirmed }?.name.orEmpty()
        for (effect in next.effects) {
            when (effect) {
                is TalkEffect.SaveName -> {
                    db.passengers().confirmName(turn.clientId, effect.name)
                    name = effect.name
                }
                is TalkEffect.CreateRides -> {
                    val result = store.create(
                        RideRequest(
                            draft = effect.draft, priceCents = effect.priceCents, groupKey = effect.orderKey, passengerId = turn.clientId,
                            conversationId = turn.conversationId, name = name, phone = phoneOf(turn.conversationId, client),
                            note = originalMessageNote(effect.draft),
                        ),
                    )
                    if (result is CreateResult.Created) createdGroup = effect.orderKey
                    confirmedGroup = effect.orderKey
                    next = talk.afterCreate(next, result, ctx)
                }
                is TalkEffect.CancelRides -> {
                    cancelFree(store, open, effect.groupKey, turn.now)
                    cancelledGroup = effect.groupKey
                }
                is TalkEffect.AskCancel -> {
                    // "2 motos" com uma na rua: a que ainda não tem motoqueiro cai agora, a outra é a secretária que resolve.
                    cancelFree(store, open, effect.groupKey, turn.now)
                    db.rides().askCancel(effect.groupKey, turn.now)
                    cancelledGroup = effect.groupKey
                }
                is TalkEffect.ToldDriver -> db.rides().told(effect.rideId, effect.driverName)
                is TalkEffect.CallAttendant -> db.passengers().markAttention(turn.conversationId, if (effect.gaveUp) "LOOP" else "HUMAN", turn.now)
                TalkEffect.ErasePassenger -> erased = erasePassenger(db, turn.clientId, turn.now, byOwner = false)
            }
        }
        val attendant = next.effects.filterIsInstance<TalkEffect.CallAttendant>().firstOrNull()
        val asked = attendant != null && !attendant.gaveUp
        val reply = next.reply?.takeIf { it.isNotBlank() }
        val outboxId = reply?.let { text ->
            val id = "$REPLY_ID_PREFIX${turn.eventId}"
            val key = when {
                // Só esta chave passa pela trava de quem está com a atendente.
                asked -> HumanWaiting.handoffKey(turn.conversationId, turn.now, turn.eventId)
                confirmedGroup != null -> "$CONFIRMATION_DEDUP_PREFIX${turn.eventId}$CONFIRMATION_RIDE_MARKER$confirmedGroup"
                next.state.step in COMMITTING -> {
                    val again = !delivered && state.step in COMMITTING && next.understood && next.state.step == state.step && next.state.draft == state.draft
                    "${if (again) SHOWN_AGAIN_PREFIX else SCREEN_PREFIX}${turn.sentAt}:${turn.now}:$id"
                }
                else -> id
            }
            check(dao.enqueue(OutboxEntity(id = id, conversationId = turn.conversationId, body = text, deduplicationKey = key)) != -1L) {
                "Reply key already exists"
            }
            id
        }
        if (erased == null) {
            // Calado: a tela da pessoa continua sendo a de antes. Resposta nova: é ela que leva a tela.
            outboxId?.let { typedAhead += it }
            sessions.save(turn.conversationId, turn.clientId, StoredTalk(next.state, outboxId ?: stored?.screenOutboxId, turn.now), turn.now)
        }
        InboundTurnResult(
            duplicate = false,
            reply = reply,
            outboxId = outboxId,
            unrecognizedInput = reply != null && !next.understood,
            humanRequested = asked,
            robotGaveUp = attendant?.gaveUp == true,
            rideCreatedGroup = createdGroup,
            rideCancelledGroup = cancelledGroup,
            erasedExclusiveConversationIds = erased?.exclusiveConversationIds.orEmpty(),
            erasedRideGroups = erased?.rideGroups.orEmpty(),
            erasedClientId = if (erased != null) turn.clientId else null,
        )
    }

    private suspend fun cancelFree(store: RideStore, open: List<Ride>, groupKey: String, now: Long) {
        open.filter { it.groupKey == groupKey && it.status != RideStatus.ON_ROAD && it.askedAt == null }.forEach { ride ->
            val done = store.actInsideTransaction { QueueRules.cancel(it, ride.id, now, byPassenger = true) }
            check(done is QueueResult.Ok) { "Cancelamento recusado" }
        }
    }

    private suspend fun phoneOf(conversationId: String, client: ClientEntity?): String =
        client?.phone?.ifBlank { null } ?: db.dao().messagingBinding(conversationId)?.detectedPhone?.let { "+" + it.trimStart('+') }.orEmpty()

    private suspend fun pendingPrompt(conversationId: String): OutboxEntity? =
        db.dao().pendingOutboxForConversation(conversationId).lastOrNull { !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) && it.canStillLeave() }

    private suspend fun screenOf(turn: InboundTurn, stored: StoredTalk): Screen {
        val id = stored.screenOutboxId ?: return Screen.REACHED
        val row = db.dao().outboxMessage(id)?.takeIf { it.conversationId == turn.conversationId } ?: return Screen.LOST
        return when {
            row.mayHaveArrived() -> Screen.REACHED
            !row.canStillLeave() -> Screen.LOST
            // Gravar, cancelar e apagar não aceitam digitação adiantada.
            id in typedAhead && stored.state.step !in COMMITTING -> Screen.REACHED
            else -> Screen.QUEUED
        }
    }

    /**
     * A última coisa que chegou à pessoa foi a tela que pede a confirmação, e ela respondeu DEPOIS? Mensagem dela que ficou sem
     * resposta no meio, ou aviso da base que entrou depois, faz a tela voltar em vez de confirmar.
     */
    private suspend fun answersWhatThePersonSees(turn: InboundTurn, stored: StoredTalk?): Boolean {
        val last = db.dao().outboxForConversation(turn.conversationId, HISTORY).firstOrNull { it.mayHaveArrived() || it.state == ManualNotifyEcho.STATE }
            ?: return false
        if (last.id != stored?.screenOutboxId || last.nextAttemptAt == OUTBOX_LEFT_BEHIND) return false
        // Os dois relógios podem não bater (a entrada só recusa mensagem com hora à frente da base; atraso de poucos segundos passa). Cada
        // tempo é medido por um relógio só: na base, desde que a tela saiu; na pessoa, desde a mensagem que a tela responde, e nunca
        // menos do que a base demorou para responder a ela.
        val times = last.deduplicationKey.removePrefix(SHOWN_AGAIN_PREFIX).removePrefix(SCREEN_PREFIX).split(':')
        val askedAt = times.getOrNull(0)?.toLongOrNull() ?: return false
        val askedNow = times.getOrNull(1)?.toLongOrNull() ?: return false
        // Envio que o aplicativo não viu terminar: não há hora de saída, só a da pessoa.
        if (last.state != "SENT" || last.nextAttemptAt <= 0L) return turn.sentAt - askedAt >= READING_MS
        val hadTimeToRead = turn.now - last.nextAttemptAt >= READING_MS &&
            turn.sentAt - askedAt >= maxOf(READING_MS, last.nextAttemptAt - askedNow)
        // Relógio da base adiantado: toda resposta parece mais velha que a tela. Depois de a tela voltar uma vez, basta o tempo de ler.
        return hadTimeToRead && (turn.sentAt >= last.nextAttemptAt || last.deduplicationKey.startsWith(SHOWN_AGAIN_PREFIX))
    }

    private fun isYes(turn: InboundTurn): Boolean =
        turn.mediaKind == MediaKind.TEXT && (parseMenuNumber(turn.body) == 1 || isClearYes(turn.body))

    private fun isCommand(turn: InboundTurn, zoneId: String): Boolean =
        RideUnderstanding.read(turn.body, emptyList(), turn.now, zoneId).intent != null

    private suspend fun pickupComplement(stored: StoredTalk, pending: OutboxEntity, turn: InboundTurn): String? {
        val draft = stored.state.draft
        if (stored.state.step != TalkStep.ASK_DROPOFF || stored.screenOutboxId != pending.id || draft.pickup.isBlank() || draft.pickupFromLast) return null
        val text = SPACES.replace(INVISIBLE.replace(stripControlAndInvisibleMarks(turn.body, preserveZwj = true), ""), " ").trim()
        val looksLikeDetail = text.length <= MAX_COMPLEMENT && PICKUP_DETAIL.containsMatchIn(text)
        return text.takeIf { looksLikeDetail && !isSmallTalk(it) }
    }

    private fun OutboxEntity.canStillLeave(): Boolean = state == "PENDING" && attempts < MAX_ATTEMPTS

    private fun ClientEntity?.toPassenger(): Passenger = if (this == null || anonymizedAt != null) {
        Passenger(id = this?.id.orEmpty())
    } else {
        Passenger(id, name.takeIf { nameConfirmed }.orEmpty(), savedAddress.orEmpty(), savedNeighborhoodId.orEmpty())
    }

    private fun MediaKind.toInputKind(): InputKind = when (this) {
        MediaKind.TEXT -> InputKind.TEXT
        MediaKind.AUDIO -> InputKind.AUDIO
        MediaKind.IMAGE, MediaKind.IMAGE_WITH_CAPTION -> InputKind.IMAGE
        MediaKind.LOCATION -> InputKind.LOCATION
        else -> InputKind.OTHER_MEDIA
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val HISTORY = 100
        const val MAX_ADDRESS = 300
        const val MAX_COMPLEMENT = 60
        val SPACES = Regex("[\\s\\u0085\\p{Z}]+")

        /** Seletor de variação solto: não se vê, mas impede de reconhecer "casa", "portão". */
        val INVISIBLE = Regex("[\\x{E0100}-\\x{E01EF}]")

        /** Só o que costuma ser detalhe da casa. "Rodoviária" ou "rua das flores 80" na mesma rajada é o destino. */
        val PICKUP_DETAIL = Regex(
            "(?i)^\\s*(?:casa|cs|ap(?:to|artamento)?\\.?|bloco|bl|fundos?|port[aã]o|muro|em frente|na frente|ao lado|do lado|perto|esquina|pr[eé]dio|refer[eê]ncia)\\b",
        )
    }
}
