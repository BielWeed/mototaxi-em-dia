package com.barberflow.app.messaging

import com.barberflow.app.data.AppDatabase
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideEntity
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.mototaxi.talk.ProductionRideEngine
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState

/**
 * Motor do mototáxi de verdade (Room nas duas pontas) para os testes de infraestrutura do processador: os guardas não dependem da
 * conversa, mas precisam de um motor real que grave no mesmo banco. Só nomes e telefones inventados.
 */
internal fun rideRoomEngine(): InboundConversationEngine = ProductionRideEngine

/** Base sempre aberta, com três lugares e dois motoqueiros no ponto. */
internal suspend fun seedBase(db: AppDatabase) {
    db.base().saveSettings(BaseSettings(name = "Mototáxi Central").toEntity(nextRideNumber = 14))
    db.base().savePlaces(
        listOf(
            PlaceEntity("centro", "Centro", 800L, archived = false),
            PlaceEntity("santa-rita", "Santa Rita", 1_000L, archived = false),
            PlaceEntity("rodoviaria", "Rodoviária", 1_000L, archived = false),
        ),
    )
    db.rides().saveDrivers(
        listOf(
            Driver("joao", "João", "(34) 90000-0901", DriverState.AT_BASE, 1, 1L).toEntity(),
            Driver("carlos", "Carlos", "(34) 90000-0902", DriverState.AT_BASE, 2, 2L).toEntity(),
        ),
    )
}

/** Fechada em todos os dias da semana. */
internal suspend fun closeBase(db: AppDatabase) =
    db.base().saveHours((1..7).map { BaseHoursEntity(it, open = false, openMinute = 0, closeMinute = 0) })

/** Do primeiro "oi" até o resumo: o próximo "1" grava a corrida. */
internal val RIDE_UNTIL_REVIEW: List<String> = listOf("Oi, boa noite", "1", "Lucas", "Rua Goiás, 120, Centro", "Rodoviária")

/** A corrida toda já na primeira mensagem de quem o robô conhece: a resposta é o resumo. */
internal const val RIDE_IN_ONE_MESSAGE = "moto da rua Goiás 120 Centro para a Rodoviária"

/** Corrida mínima e válida para testes que só precisam de uma linha na tabela. */
internal fun testRide(
    id: String,
    number: Int = 1,
    passengerId: String? = null,
    status: String = "WAITING",
    createdAt: Long = 1_000L,
    groupKey: String = id,
    conversationId: String? = null,
) = RideEntity(
    id = id, number = number, kind = "PASSENGER", status = status, groupKey = groupKey, bikeIndex = 0,
    passengerId = passengerId, conversationId = conversationId, passengerName = "Passageiro Sigiloso", passengerPhone = "+5511900004321",
    pickup = "Rua Sigilosa, 1, Centro", dropoff = "Rodoviária", priceCents = 1_000L, note = "", changeForCents = null,
    parcelWhat = "", parcelReceiver = "", parcelPayer = null, scheduledAt = null, createdAt = createdAt, driverId = null, heldDriverId = null,
    askedAt = null, calledAt = null, driverPlaceBefore = null, outOfTurn = false, passengerNoticePending = false, toldDriverName = null,
    correctionPending = false, cancelAskedAt = null, finishedAt = if (status == "DONE" || status == "CANCELLED") createdAt else null,
)
