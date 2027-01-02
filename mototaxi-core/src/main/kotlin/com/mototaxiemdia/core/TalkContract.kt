package com.mototaxiemdia.core

import java.time.LocalDate

enum class TalkStep {
    /** Nada em andamento: a próxima mensagem abre a conversa. */
    START, MENU, ASK_NAME, ASK_PICKUP, ASK_PICKUP_AREA, ASK_DROPOFF, ASK_DROPOFF_AREA,
    PARCEL_WHAT, PARCEL_RECEIVER, PARCEL_PAYER, ASK_WHEN, REVIEW, EDIT_MENU,
    /** "Espera e volta": a atendente combina, ou só a ida. */
    ROUND_TRIP,
    /** Dois endereços possíveis, ou corrida e encomenda: a pessoa escolhe (ver [WhichDoubt]). */
    ASK_WHICH,
    /** "Bairro Vila Nova, certo?": sem o sim, o preço normal não aparece (ver AreaConfirm.kt). */
    CONFIRM_AREA,
    PRICE_ASK, PRICE_SHOWN,
    /** Já existe corrida aberta e o robô mostrou a situação: 1 atendente, 2 desistir. */
    RIDE_OPEN, CANCEL_CONFIRM, CLOSED_MENU, ERASE_CONFIRM,
    /** Com a atendente: o robô fica calado até a secretária devolver. */
    HANDOFF,
}

enum class InputKind { TEXT, AUDIO, IMAGE, LOCATION, OTHER_MEDIA }

data class TalkInput(val text: String, val kind: InputKind = InputKind.TEXT)

/** O pedido em construção. Texto vazio = ainda não se sabe. */
data class RideDraft(
    val kind: RideKind = RideKind.PASSENGER,
    val bikes: Int = 1,
    val pickup: String = "",
    /** Lugar da lista de preços reconhecido; vazio = nenhum. */
    val pickupPlaceId: String = "",
    val dropoff: String = "",
    val dropoffPlaceId: String = "",
    /** Endereço veio do cadastro ("o da última vez"). */
    val pickupFromLast: Boolean = false,
    val scheduledAt: Long? = null,
    val parcelWhat: String = "",
    val parcelReceiver: String = "",
    val parcelPayer: ParcelPayer? = null,
    val changeForCents: Long? = null,
    /** Espera e volta: sem preço da lista, a atendente combina. */
    val roundTrip: Boolean = false,
    /** O que a pessoa escreveu neste pedido sobre lugar, uma mensagem por linha (ver Conference.kt). */
    val said: String = "",
    /** O que ela mesma trocou ou recusou, uma linha cada: "quantas mensagens havia antes|o que saiu". */
    val released: String = "",
)

data class TalkState(
    val step: TalkStep = TalkStep.START,
    val draft: RideDraft = RideDraft(),
    /** Corrigindo um item: ao responder, volta ao resumo. */
    val editing: Boolean = false,
    /** Valor que o resumo MOSTROU (null = a combinar). É ele que vale na confirmação, mesmo se a lista mudar no meio. */
    val shownPriceCents: Long? = null,
    /** Chave deste pedido: a mesma confirmação repetida nunca cria duas corridas. */
    val orderKey: String = "",
    /** Grupo da corrida que a pessoa está cancelando. */
    val cancelGroupKey: String = "",
    val misses: Int = 0,
    /** O que está em dúvida; só existe no passo [TalkStep.ASK_WHICH]. */
    val which: WhichDoubt? = null,
) {
    companion object
}

data class Passenger(
    val id: String,
    /** Vazio = ainda não disse o nome. */
    val name: String = "",
    val lastPickup: String = "",
    val lastPickupPlaceId: String = "",
)

/** Corrida aberta desta pessoa, com o nome do motoqueiro quando já foi chamado. */
data class OpenRide(val ride: Ride, val driverName: String? = null)

data class TalkContext(
    val settings: BaseSettings,
    val hours: List<DayHours>,
    val places: List<Place>,
    val passenger: Passenger,
    val openRides: List<OpenRide>,
    /** Motoqueiros livres na base e não segurados por outra corrida. */
    val freeDrivers: Int,
    val now: Long,
    /** Conversa parada além do tempo limite: o rascunho antigo não vale. */
    val timedOut: Boolean = false,
    /** false = a última tela do robô não chegou à pessoa: número e "sim" não escolhem nada, e a tela volta. */
    val screenDelivered: Boolean = true,
    /** O dia já marcado no pedido em andamento, quando não é hoje. Quem preenche é a própria conversa. */
    val day: LocalDate? = null,
    val newKey: () -> String,
)

sealed interface TalkEffect {
    data class SaveName(val name: String) : TalkEffect
    /** Grava [RideDraft.bikes] corridas com a chave; repetir a chave não grava de novo. */
    data class CreateRides(val draft: RideDraft, val priceCents: Long?, val orderKey: String) : TalkEffect
    /** Só corridas que ainda não têm motoqueiro chamado. */
    data class CancelRides(val groupKey: String) : TalkEffect
    /** Motoqueiro já chamado: marca o pedido de cancelamento para a secretária resolver. */
    data class AskCancel(val groupKey: String) : TalkEffect
    data class CallAttendant(val gaveUp: Boolean = false) : TalkEffect
    /** O robô disse à pessoa que este motoqueiro foi chamado. */
    data class ToldDriver(val rideId: String, val driverName: String) : TalkEffect
    data object ErasePassenger : TalkEffect
}

/** Resultado de gravar a corrida, lido na mesma transação. */
sealed interface CreateResult {
    data class Created(val numbers: List<Int>, val freeDrivers: Int) : CreateResult
    data class AlreadyThere(val numbers: List<Int>, val freeDrivers: Int) : CreateResult
}

data class TalkTurn(
    val state: TalkState,
    /** null = calado. */
    val reply: String?,
    val effects: List<TalkEffect> = emptyList(),
    val understood: Boolean = true,
)

/** O que uma frase solta disse. Campo nulo ou vazio = a frase não falou disso. */
data class Understanding(
    val intent: Intent? = null,
    val pickup: FoundPlace? = null,
    val dropoff: FoundPlace? = null,
    /** "aqui em casa", "no mesmo lugar". */
    val pickupIsHome: Boolean = false,
    val scheduledAt: Long? = null,
    /** Falou de hora marcada, mas a hora não ficou clara: perguntar. */
    val whenUnclear: Boolean = false,
    val bikes: Int? = null,
    val changeForCents: Long? = null,
    val roundTrip: Boolean = false,
    val parcelWhat: String = "",
) {
    enum class Intent { RIDE, PARCEL, PRICE, ATTENDANT, WHERE_IS_IT, CANCEL, ERASE }
}

/** [text] já arrumado para mostrar ("Rua Goiás, 120, Centro"); [place] só quando UM lugar da lista bate sem dúvida. */
data class FoundPlace(val text: String, val place: Place? = null)
