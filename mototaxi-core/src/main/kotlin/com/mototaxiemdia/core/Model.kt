package com.mototaxiemdia.core

/** Regras puras do mototáxi: sem Android, sem banco, sem relógio próprio (a hora sempre chega por parâmetro). */

enum class RideKind { PASSENGER, PARCEL }

/**
 * WAITING = precisando de moto. QUOTE = a atendente ainda combina o valor (também precisa dela, mas a moto não sai).
 * SCHEDULED = hora marcada que ainda não tocou. ON_ROAD = motoqueiro chamado. DONE e CANCELLED são finais.
 */
enum class RideStatus { WAITING, QUOTE, SCHEDULED, ON_ROAD, DONE, CANCELLED }

enum class ParcelPayer { SENDER, RECEIVER }

data class Ride(
    val id: String,
    val number: Int,
    val kind: RideKind = RideKind.PASSENGER,
    val status: RideStatus,
    /** Corridas pedidas juntas ("2 motos"): cancelar pela conversa vale para o grupo. */
    val groupKey: String,
    val passengerId: String? = null,
    val conversationId: String? = null,
    val passengerName: String = "",
    val passengerPhone: String = "",
    val pickup: String,
    val dropoff: String,
    /** Por moto. null = a combinar com a atendente. Congelado na confirmação. */
    val priceCents: Long? = null,
    val note: String = "",
    val changeForCents: Long? = null,
    val parcelWhat: String = "",
    val parcelReceiver: String = "",
    val parcelPayer: ParcelPayer? = null,
    val scheduledAt: Long? = null,
    val createdAt: Long,
    val driverId: String? = null,
    /** Motoqueiro segurado para esta corrida: WhatsApp aberto sem confirmação, ou escolhido enquanto ainda estava na rua. */
    val heldDriverId: String? = null,
    /** O WhatsApp do motoqueiro foi aberto; falta a secretária dizer "foi chamado". Só vale com [heldDriverId]. */
    val askedAt: Long? = null,
    /** A secretária disse que o motoqueiro foi chamado. É a ÚNICA prova para o robô dizer "a base chamou". */
    val calledAt: Long? = null,
    /** Lugar (1 = primeiro) que o motoqueiro tinha na fila quando saiu. */
    val driverPlaceBefore: Int? = null,
    val outOfTurn: Boolean = false,
    /** Falta avisar o passageiro que o motoqueiro foi. */
    val passengerNoticePending: Boolean = false,
    /** Nome do motoqueiro que o robô já disse ao passageiro que estava indo. */
    val toldDriverName: String? = null,
    /** O que o robô disse deixou de ser verdade (desfazer, troca): a secretária precisa corrigir com o passageiro. */
    val correctionPending: Boolean = false,
    /** O passageiro pediu para cancelar depois de o motoqueiro ser chamado. */
    val cancelAskedAt: Long? = null,
    val finishedAt: Long? = null,
)

enum class DriverState { AT_BASE, ON_ROAD, AWAY }

data class Driver(
    val id: String,
    val name: String,
    val phone: String = "",
    val state: DriverState = DriverState.AWAY,
    /** 1 = é a vez. Só existe com [DriverState.AT_BASE]; sempre 1..n sem buraco nem repetição. */
    val place: Int? = null,
    /** Desde quando está no estado de agora. */
    val since: Long = 0,
    val archived: Boolean = false,
)

/** Bairro ou lugar com preço. */
data class Place(val id: String, val name: String, val priceCents: Long, val archived: Boolean = false)

/** Regra entre dois lugares da lista. */
enum class PriceRule { HIGHEST, DESTINATION }

/** Um dia de funcionamento, em minutos desde 00:00. [closeMinute] <= [openMinute] = fecha no dia seguinte. 0 a 1440 = 24 horas. */
data class DayHours(val dayOfWeek: Int, val open: Boolean, val openMinute: Int, val closeMinute: Int)

data class BaseSettings(
    val name: String = "",
    /** "Monte Carmelo, MG": sem ela o link do mapa abriria a rua em outra cidade, então ele não sai. */
    val city: String = "",
    val zoneId: String = "America/Sao_Paulo",
    val acceptsParcels: Boolean = true,
    val acceptsCash: Boolean = true,
    val acceptsPix: Boolean = true,
    val priceRule: PriceRule = PriceRule.HIGHEST,
    val nightExtraCents: Long = 0,
    val nightStartMinute: Int = 22 * 60,
    val nightEndMinute: Int = 6 * 60,
    /** 0 = a base não cobra diária, e ela some de todas as telas. */
    val dailyFeeCents: Long = 0,
    /** Minutos antes da hora marcada em que o celular toca. */
    val scheduledAlertMinutes: Int = 15,
    /** Vale para qualquer bairro da cidade fora da lista. 0 = a base ainda não disse, e a atendente combina. */
    val normalPriceCents: Long = 0,
)
