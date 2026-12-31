package com.barberflow.app.mototaxi.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.PriceRule
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus

/** Nome que fica no lugar do nome de quem pediu para ser apagado. */
internal const val ANONYMIZED_CLIENT_NAME: String = "Passageiro removido"

/** Corrida. O índice único de [groupKey] e [bikeIndex] é o que impede a mesma confirmação de gravar duas vezes. */
@Entity(
    tableName = "rides",
    indices = [
        Index(value = ["groupKey", "bikeIndex"], unique = true),
        Index(value = ["number"], unique = true),
        Index("status"),
        Index("passengerId"),
        Index("createdAt"),
        Index("finishedAt"),
        Index("driverId"),
    ],
)
data class RideEntity(
    @PrimaryKey val id: String,
    val number: Int,
    val kind: String,
    val status: String,
    val groupKey: String,
    val bikeIndex: Int,
    val passengerId: String?,
    val conversationId: String?,
    val passengerName: String,
    val passengerPhone: String,
    val pickup: String,
    val dropoff: String,
    val priceCents: Long?,
    val note: String,
    val changeForCents: Long?,
    val parcelWhat: String,
    val parcelReceiver: String,
    val parcelPayer: String?,
    val scheduledAt: Long?,
    val createdAt: Long,
    val driverId: String?,
    val heldDriverId: String?,
    val askedAt: Long?,
    val calledAt: Long?,
    val driverPlaceBefore: Int?,
    val outOfTurn: Boolean,
    val passengerNoticePending: Boolean,
    val toldDriverName: String?,
    val correctionPending: Boolean,
    val cancelAskedAt: Long?,
    val finishedAt: Long?,
)

@Entity(tableName = "drivers")
data class DriverEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String,
    val state: String,
    /** Lugar na fila; quem garante 1..n sem repetir é a regra, dentro da transação. */
    val place: Int?,
    val since: Long,
    val archived: Boolean,
)

@Entity(tableName = "places")
data class PlaceEntity(@PrimaryKey val id: String, val name: String, val priceCents: Long, val archived: Boolean)

@Entity(tableName = "base_hours")
data class BaseHoursEntity(@PrimaryKey val dayOfWeek: Int, val open: Boolean, val openMinute: Int, val closeMinute: Int)

/** Diária recebida de um motoqueiro num dia ("2026-12-30"): uma por dia, para o segundo toque não cobrar de novo. */
@Entity(tableName = "fee_payments", primaryKeys = ["driverId", "day"])
data class FeePaymentEntity(val driverId: String, val day: String, val cents: Long, val receivedAt: Long)

/** Lápide de quem pediu para apagar os dados: impede uma cópia antiga de trazer a pessoa de volta. */
@Entity(tableName = "erased_clients")
data class ErasedClientEntity(@PrimaryKey val clientId: String, val erasedAt: Long)

@Entity(tableName = "base_settings")
data class BaseSettingsEntity(
    @PrimaryKey val singleton: Int = 1,
    val name: String,
    val city: String,
    val acceptsParcels: Boolean,
    val acceptsCash: Boolean,
    val acceptsPix: Boolean,
    val priceRule: String,
    val nightExtraCents: Long,
    val nightStartMinute: Int,
    val nightEndMinute: Int,
    val dailyFeeCents: Long,
    val scheduledAlertMinutes: Int,
    /** Número da próxima corrida; só sobe, para um número nunca servir a duas corridas. */
    @ColumnInfo(defaultValue = "1") val nextRideNumber: Int = 1,
    /** Desde o banco 2. 0 = a base ainda não disse o preço normal da corrida. */
    @ColumnInfo(defaultValue = "0") val normalPriceCents: Long = 0,
)

private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

internal fun RideEntity.toRide() = Ride(
    id = id, number = number, kind = enumOr(kind, RideKind.PASSENGER), status = enumOr(status, RideStatus.WAITING), groupKey = groupKey,
    passengerId = passengerId, conversationId = conversationId, passengerName = passengerName, passengerPhone = passengerPhone,
    pickup = pickup, dropoff = dropoff, priceCents = priceCents, note = note, changeForCents = changeForCents,
    parcelWhat = parcelWhat, parcelReceiver = parcelReceiver,
    parcelPayer = parcelPayer?.let { name -> ParcelPayer.entries.firstOrNull { it.name == name } },
    scheduledAt = scheduledAt, createdAt = createdAt, driverId = driverId, heldDriverId = heldDriverId, askedAt = askedAt,
    calledAt = calledAt, driverPlaceBefore = driverPlaceBefore, outOfTurn = outOfTurn, passengerNoticePending = passengerNoticePending,
    toldDriverName = toldDriverName, correctionPending = correctionPending, cancelAskedAt = cancelAskedAt, finishedAt = finishedAt,
)

internal fun Ride.toEntity(bikeIndex: Int) = RideEntity(
    id = id, number = number, kind = kind.name, status = status.name, groupKey = groupKey, bikeIndex = bikeIndex,
    passengerId = passengerId, conversationId = conversationId, passengerName = passengerName, passengerPhone = passengerPhone,
    pickup = pickup, dropoff = dropoff, priceCents = priceCents, note = note, changeForCents = changeForCents,
    parcelWhat = parcelWhat, parcelReceiver = parcelReceiver, parcelPayer = parcelPayer?.name,
    scheduledAt = scheduledAt, createdAt = createdAt, driverId = driverId, heldDriverId = heldDriverId, askedAt = askedAt,
    calledAt = calledAt, driverPlaceBefore = driverPlaceBefore, outOfTurn = outOfTurn, passengerNoticePending = passengerNoticePending,
    toldDriverName = toldDriverName, correctionPending = correctionPending, cancelAskedAt = cancelAskedAt, finishedAt = finishedAt,
)

internal fun DriverEntity.toDriver() = Driver(id, name, phone, enumOr(state, DriverState.AWAY), place, since, archived)
internal fun Driver.toEntity() = DriverEntity(id, name, phone, state.name, place, since, archived)

internal fun PlaceEntity.toPlace() = Place(id, name, priceCents, archived)
internal fun Place.toEntity() = PlaceEntity(id, name, priceCents, archived)

internal fun BaseHoursEntity.toDayHours() = DayHours(dayOfWeek, open, openMinute, closeMinute)
internal fun DayHours.toEntity() = BaseHoursEntity(dayOfWeek, open, openMinute, closeMinute)

internal fun BaseSettingsEntity.toSettings() = BaseSettings(
    name = name, city = city, acceptsParcels = acceptsParcels, acceptsCash = acceptsCash, acceptsPix = acceptsPix,
    priceRule = enumOr(priceRule, PriceRule.HIGHEST), nightExtraCents = nightExtraCents, nightStartMinute = nightStartMinute,
    nightEndMinute = nightEndMinute, dailyFeeCents = dailyFeeCents, scheduledAlertMinutes = scheduledAlertMinutes,
    normalPriceCents = normalPriceCents,
)

internal fun BaseSettings.toEntity(nextRideNumber: Int) = BaseSettingsEntity(
    1, name, city, acceptsParcels, acceptsCash, acceptsPix, priceRule.name, nightExtraCents, nightStartMinute,
    nightEndMinute, dailyFeeCents, scheduledAlertMinutes, nextRideNumber, normalPriceCents,
)
