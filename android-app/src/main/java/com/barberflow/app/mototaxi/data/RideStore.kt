package com.barberflow.app.mototaxi.data

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.BaseSnapshot
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.UndoStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import java.util.UUID

internal const val MAINTENANCE_MESSAGE = "O app está cuidando dos dados. Tente de novo em um instante."
internal const val RIDE_GONE = "Esta corrida não está mais aberta."
internal const val UNREGISTERED_BASE_WARNING = "Cadastre a base para o robô começar a responder"
internal val BASE_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

private fun zoneOf(saved: String?): ZoneId =
    saved?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: BASE_ZONE

/** O horário escolhido em Funcionamento. É ele que decide se a base está aberta, a hora marcada, o dia da conta e a hora dos avisos. */
internal suspend fun baseZone(db: AppDatabase): ZoneId = zoneOf(db.dao().settingsValue()?.timezone)

/** Pedido pronto para gravar, venha do robô ou da tela "Nova corrida". [groupKey] repetida nunca grava de novo. */
data class RideRequest(
    val draft: RideDraft,
    val priceCents: Long?,
    val groupKey: String,
    val passengerId: String? = null,
    val conversationId: String? = null,
    val name: String = "",
    val phone: String = "",
    val note: String = "",
)

/**
 * O que a base grava. Toda ação da fila lê o estado, aplica a regra pura e grava na MESMA transação: dois toques, ou duas corridas
 * disputando o mesmo motoqueiro, passam um de cada vez, e o segundo já encontra a decisão do primeiro.
 */
class RideStore(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val rides = db.rides()
    private val base = db.base()

    val snapshot: Flow<BaseSnapshot> = combine(rides.liveFlow(), rides.driversFlow()) { live, drivers ->
        BaseSnapshot(live.map { it.toRide() }, drivers.map { it.toDriver() })
    }.distinctUntilChanged()
    val settings: Flow<BaseSettings> = combine(base.settingsFlow(), db.dao().settings()) { saved, bot ->
        (saved?.toSettings() ?: BaseSettings()).copy(zoneId = zoneOf(bot?.timezone).id)
    }.distinctUntilChanged()
    val hours: Flow<List<DayHours>> = base.hoursFlow().map { list -> list.map { it.toDayHours() } }.distinctUntilChanged()
    val places: Flow<List<Place>> = base.placesFlow().map { list -> list.map { it.toPlace() } }.distinctUntilChanged()

    suspend fun settingsNow(): BaseSettings = (base.settings()?.toSettings() ?: BaseSettings()).copy(zoneId = baseZone(db).id)

    /** Toque da secretária. [alsoRides]: corrida já feita, que não está no retrato, para reabrir. Espera o robô terminar o que estiver gravando; durante cópia ou restauração, recusa com explicação. */
    suspend fun act(vararg alsoRides: String, rule: (BaseSnapshot) -> QueueResult): QueueResult =
        DataMaintenanceLock.withProcessingIfIdle { actInTransaction(alsoRides.toList(), rule) } ?: QueueResult.Refused(MAINTENANCE_MESSAGE)

    /** Para o robô, que já está dentro da transação do turno (e já tem a vez dele na trava). */
    internal suspend fun actInsideTransaction(rule: (BaseSnapshot) -> QueueResult): QueueResult = actInTransaction(emptyList(), rule)

    /** "Voltou" fecha a corrida, e corrida fechada sai do retrato: aqui ela entra de novo para poder ser reaberta. */
    suspend fun undo(step: UndoStep): QueueResult = DataMaintenanceLock.withProcessingIfIdle {
        actInTransaction(step.ridesAfter.map { it.id }) { QueueRules.undo(it, step) }
    } ?: QueueResult.Refused(MAINTENANCE_MESSAGE)

    private suspend fun actInTransaction(alsoRides: List<String>, rule: (BaseSnapshot) -> QueueResult): QueueResult = db.withTransaction {
        val rows = (rides.live() + rides.rides(alsoRides)).distinctBy { it.id }
        val before = BaseSnapshot(rows.map { it.toRide() }, rides.drivers().map { it.toDriver() })
        val result = rule(before)
        if (result is QueueResult.Ok) save(before, result.snapshot, rows)
        result
    }

    private suspend fun save(before: BaseSnapshot, after: BaseSnapshot, rows: List<RideEntity>) {
        val oldRides = before.rides.associateBy { it.id }
        val bikes = rows.associate { it.id to it.bikeIndex }
        val changed = after.rides.filter { it != oldRides[it.id] }
        rides.save(changed.map { it.toEntity(bikes.getValue(it.id)) })
        val oldDrivers = before.drivers.associateBy { it.id }
        rides.saveDrivers(after.drivers.filter { it != oldDrivers[it.id] }.map { it.toEntity() })
        changed.filter { it.status == RideStatus.CANCELLED }.forEach { rides.cancelConfirmation(it.groupKey) }
        if (changed.any { it.isOver }) rides.anonymizeFinishedOfErased(ANONYMIZED_CLIENT_NAME)
    }

    /** Uma gravação por [RideRequest.groupKey]. Quem chama de dentro de uma transação (o robô) continua nela. */
    suspend fun create(request: RideRequest): CreateResult = db.withTransaction {
        require(request.draft.pickup.isNotBlank() && request.draft.dropoff.isNotBlank()) { "Corrida sem endereço" }
        val existing = rides.group(request.groupKey)
        if (existing.isNotEmpty()) return@withTransaction CreateResult.AlreadyThere(existing.map { it.number }, freeDrivers())
        val stored = base.settings() ?: BaseSettings().toEntity(nextRideNumber = 1)
        val draft = request.draft
        val at = now()
        val passengerId = request.passengerId
            ?: request.phone.takeIf { it.isNotBlank() }?.let { PhoneBook.read(db).ownerOf(it, request.name)?.id }
        val status = QueueRules.statusFor(request.priceCents, draft.scheduledAt, at, settingsNow())
        val note = listOf(request.note, if (draft.roundTrip) "Espera e volta" else "").filter { it.isNotBlank() }.joinToString(". ")
        val created = List(draft.bikes.coerceAtLeast(1)) { index ->
            Ride(
                id = newId(), number = stored.nextRideNumber + index, kind = draft.kind, status = status, groupKey = request.groupKey,
                passengerId = passengerId, conversationId = request.conversationId, passengerName = request.name,
                passengerPhone = request.phone, pickup = draft.pickup, dropoff = draft.dropoff, priceCents = request.priceCents,
                note = note, changeForCents = draft.changeForCents, parcelWhat = draft.parcelWhat, parcelReceiver = draft.parcelReceiver,
                parcelPayer = draft.parcelPayer, scheduledAt = draft.scheduledAt, createdAt = at,
            ).toEntity(index)
        }
        base.saveSettings(stored.copy(nextRideNumber = stored.nextRideNumber + created.size))
        rides.insert(created)
        // Encomenda não ensina de onde a pessoa costuma sair: o endereço pode ser o da loja.
        if (passengerId != null && draft.kind == RideKind.PASSENGER) {
            db.passengers().rememberPickup(passengerId, draft.pickup, draft.pickupPlaceId.ifBlank { null }, at)
        }
        CreateResult.Created(created.map { it.number }, freeDrivers())
    }

    /** Livre de verdade: no ponto e não segurado por nenhuma corrida. */
    suspend fun freeDrivers(): Int {
        val held = rides.live().mapNotNull { it.heldDriverId }.toSet()
        return rides.drivers().count { it.state == DriverState.AT_BASE.name && it.id !in held }
    }

    /**
     * Endereço e valor numa gravação só: ou os dois mudam, ou nenhum. O valor passa pela regra da fila, porque corrida
     * "a combinar" só entra na fila quando ganha preço, e com o dia em aberto só junto com [agreed].
     */
    suspend fun editRide(rideId: String, pickup: String, dropoff: String, priceCents: Long?, agreed: AgreedWhen? = null): QueueResult =
        DataMaintenanceLock.withProcessingIfIdle {
            db.withTransaction {
                val row = rides.ride(rideId)
                val ride = row?.toRide()
                if (ride == null || ride.isOver) return@withTransaction QueueResult.Refused(RIDE_GONE)
                rides.save(listOf(ride.copy(pickup = pickup.trim(), dropoff = dropoff.trim()).toEntity(row.bikeIndex)))
                if (priceCents == null) return@withTransaction QueueResult.AlreadyDone
                val settings = settingsNow()
                val priced = actInTransaction(emptyList()) { QueueRules.setPrice(it, rideId, priceCents, now(), settings, agreed) }
                if (priced is QueueResult.Refused) rides.save(listOf(row))
                priced
            }
        } ?: QueueResult.Refused(MAINTENANCE_MESSAGE)

    /** Apaga nome, telefone e endereço de uma corrida encerrada de quem só ligou. */
    suspend fun eraseRide(rideId: String): Boolean = write { rides.anonymizeRide(rideId, ANONYMIZED_CLIENT_NAME) > 0 }

    /** Devolve o id gravado, ou `null` se não deu para gravar. */
    suspend fun saveDriver(id: String?, name: String, phone: String): String? {
        val driverId = id ?: newId()
        val saved = write {
            val old = rides.driver(driverId)?.toDriver() ?: Driver(driverId, name)
            rides.saveDrivers(listOf(old.copy(name = name.trim(), phone = phone.trim(), archived = false).toEntity()))
            true
        }
        return driverId.takeIf { saved }
    }

    /** `false` = a diária deste dia já estava recebida. */
    suspend fun receiveFee(driverId: String, day: String, cents: Long): Boolean =
        write { rides.receiveFee(FeePaymentEntity(driverId, day, cents, now())) != -1L }

    suspend fun undoFee(driverId: String, day: String): Boolean = write { rides.undoFee(driverId, day) > 0 }

    suspend fun saveSettings(change: (BaseSettings) -> BaseSettings): Boolean = write {
        val old = base.settings()
        base.saveSettings(change(old?.toSettings() ?: BaseSettings()).toEntity(old?.nextRideNumber ?: 1))
        true
    }

    suspend fun saveHours(hours: List<DayHours>): Boolean = write {
        base.saveHours(hours.map { it.toEntity() })
        true
    }

    suspend fun savePlace(id: String?, name: String, priceCents: Long): Boolean = write {
        base.savePlaces(listOf(PlaceEntity(id ?: newId(), name.trim(), priceCents, archived = false)))
        true
    }

    suspend fun archivePlace(id: String): Boolean = write {
        base.archivePlace(id)
        true
    }

    private suspend fun write(block: suspend () -> Boolean): Boolean =
        DataMaintenanceLock.withProcessingIfIdle { db.withTransaction { block() } } ?: false
}

internal val Ride.isOver: Boolean get() = status == RideStatus.DONE || status == RideStatus.CANCELLED

/** Base sem nome ainda não começou a usar o app: o robô fica calado. */
internal suspend fun baseRegistered(db: AppDatabase): Boolean = db.base().settings()?.name?.isNotBlank() == true
