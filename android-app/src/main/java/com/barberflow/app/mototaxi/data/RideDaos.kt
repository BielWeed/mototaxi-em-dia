package com.barberflow.app.mototaxi.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Corridas que ainda pedem alguma coisa. As finais (DONE, CANCELLED) ficam fora da regra da fila. */
private const val LIVE = "status NOT IN ('DONE', 'CANCELLED')"

/** Corridas, total e última corrida de um passageiro, para a lista. */
data class PassengerRow(val id: String, val name: String, val phone: String, val rides: Int, val lastAt: Long?)

/** Corridas feitas e total de um motoqueiro num período. */
data class DriverTotal(val driverId: String, val rides: Int, val totalCents: Long)

@Dao
interface RideDao {
    /** Também a cancelada cujo passageiro ainda espera alguém: a base precisa avisar. */
    @Query("SELECT * FROM rides WHERE $LIVE OR correctionPending=1 ORDER BY createdAt, number") suspend fun live(): List<RideEntity>
    @Query("SELECT * FROM rides WHERE $LIVE OR correctionPending=1 ORDER BY createdAt, number") fun liveFlow(): Flow<List<RideEntity>>
    @Query("SELECT * FROM rides WHERE id=:id") suspend fun ride(id: String): RideEntity?
    @Query("SELECT * FROM rides WHERE id=:id") fun rideFlow(id: String): Flow<RideEntity?>
    @Query("SELECT * FROM rides WHERE id IN (:ids)") suspend fun rides(ids: List<String>): List<RideEntity>
    @Query("SELECT * FROM rides WHERE groupKey=:key ORDER BY bikeIndex") suspend fun group(key: String): List<RideEntity>
    @Query("SELECT * FROM rides WHERE passengerId=:id AND $LIVE ORDER BY createdAt, number") suspend fun liveOf(id: String): List<RideEntity>
    @Query("SELECT * FROM rides WHERE passengerId=:id ORDER BY createdAt DESC, number DESC LIMIT :limit") fun ofPassenger(id: String, limit: Int): Flow<List<RideEntity>>
    @Query("SELECT COUNT(*) FROM rides WHERE passengerId=:id AND status!='CANCELLED'") fun countOfPassenger(id: String): Flow<Int>
    @Query("SELECT * FROM rides ORDER BY createdAt DESC, number DESC LIMIT :limit") fun latest(limit: Int): Flow<List<RideEntity>>
    @Query("SELECT * FROM rides ORDER BY number") suspend fun all(): List<RideEntity>
    @Query("SELECT COUNT(*) FROM rides WHERE status='DONE' AND finishedAt>=:from AND finishedAt<:to") fun doneCount(from: Long, to: Long): Flow<Int>
    @Query(
        "SELECT driverId, COUNT(*) AS rides, COALESCE(SUM(priceCents), 0) AS totalCents FROM rides " +
            "WHERE status='DONE' AND driverId IS NOT NULL AND finishedAt>=:from AND finishedAt<:to GROUP BY driverId",
    )
    fun totals(from: Long, to: Long): Flow<List<DriverTotal>>
    @Query("SELECT * FROM rides WHERE status='SCHEDULED' ORDER BY scheduledAt, number") suspend fun scheduled(): List<RideEntity>
    @Query("SELECT * FROM rides WHERE status='SCHEDULED' ORDER BY scheduledAt, number") fun scheduledFlow(): Flow<List<RideEntity>>
    @Upsert suspend fun save(rides: List<RideEntity>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(rides: List<RideEntity>)
    /** Motoqueiro já chamado, ou com a mensagem para ele aberta: quem resolve é a secretária. */
    @Query("UPDATE rides SET cancelAskedAt=:at WHERE groupKey=:key AND cancelAskedAt IS NULL AND (status='ON_ROAD' OR (askedAt IS NOT NULL AND $LIVE))")
    suspend fun askCancel(key: String, at: Long): Int
    /** Só vale enquanto ainda é este o motoqueiro chamado: entre ler e gravar ninguém mudou, porque é a mesma transação. */
    @Query("UPDATE rides SET toldDriverName=:name, correctionPending=0 WHERE id=:id AND calledAt IS NOT NULL") suspend fun told(id: String, name: String): Int
    /** Corrida anotada à mão que não aponta para ninguém, mas tem telefone. */
    @Query("SELECT DISTINCT passengerPhone FROM rides WHERE passengerId IS NULL AND passengerPhone!=''") suspend fun phonesWithoutPassenger(): List<String>
    /** Encerrada e já sem os dados da pessoa: uma cópia antiga não pode trazê-los de volta. */
    @Query("SELECT * FROM rides WHERE NOT ($LIVE) AND passengerId IS NULL AND passengerName=:name AND passengerPhone='' AND pickup='' AND dropoff=''")
    suspend fun alreadyErased(name: String): List<RideEntity>
    @Query("UPDATE rides SET passengerId=:passengerId WHERE passengerPhone=:phone AND passengerId IS NULL") suspend fun linkPassenger(phone: String, passengerId: String): Int
    /** Corrida encerrada sem passageiro cadastrado: os dados de quem só ligou são apagados por aqui. */
    @Query(
        "UPDATE rides SET conversationId=NULL, passengerName=:name, passengerPhone='', pickup='', dropoff='', note='', " +
            "parcelWhat='', parcelReceiver='', toldDriverName=NULL, passengerNoticePending=0, correctionPending=0 " +
            "WHERE id=:id AND passengerId IS NULL AND NOT ($LIVE)",
    )
    suspend fun anonymizeRide(id: String, name: String): Int
    /** LGPD: a corrida feita fica na conta do motoqueiro, sem dizer de quem era nem onde foi. */
    @Query(
        "UPDATE rides SET passengerId=NULL, conversationId=NULL, passengerName=:name, passengerPhone='', pickup='', dropoff='', note='', " +
            "parcelWhat='', parcelReceiver='', toldDriverName=NULL, passengerNoticePending=0, correctionPending=0 " +
            "WHERE passengerId=:id AND NOT ($LIVE)",
    )
    suspend fun anonymizeFinished(id: String, name: String): Int
    /** Corrida que acabou depois de a pessoa ter sido apagada. */
    @Query(
        "UPDATE rides SET passengerId=NULL, conversationId=NULL, passengerName=:name, passengerPhone='', pickup='', dropoff='', note='', " +
            "parcelWhat='', parcelReceiver='', toldDriverName=NULL, passengerNoticePending=0, correctionPending=0 " +
            "WHERE NOT ($LIVE) AND passengerId IN (SELECT id FROM clients WHERE anonymizedAt IS NOT NULL)",
    )
    suspend fun anonymizeFinishedOfErased(name: String): Int
    @Query("SELECT DISTINCT conversationId FROM rides WHERE passengerId=:id AND conversationId IS NOT NULL") suspend fun conversationsOf(id: String): List<String>
    @Query("SELECT DISTINCT groupKey FROM rides WHERE passengerId=:id") suspend fun groupsOf(id: String): List<String>
    @Query("SELECT DISTINCT groupKey FROM rides WHERE passengerId=:id AND $LIVE") suspend fun liveGroupsOf(id: String): List<String>
    /** A confirmação ("Corrida 14 anotada") que ainda não saiu, ou está reservada para sair, não pode sair depois do cancelamento. */
    @Query(
        "UPDATE outbox SET state='CANCELLED' WHERE state IN ('PENDING', 'UNCERTAIN') AND :key!='' AND deduplicationKey LIKE 'confirm:%' " +
            "AND substr(deduplicationKey, -length('|o:' || :key)) = ('|o:' || :key)",
    )
    suspend fun cancelConfirmation(key: String): Int
    @Query(
        "UPDATE outbox SET body='' WHERE state IN ('SENT', 'FAILED', 'CANCELLED', 'MANUAL_NOTIFY') AND body!='' AND :key!='' " +
            "AND deduplicationKey LIKE 'confirm:%' AND substr(deduplicationKey, -length('|o:' || :key)) = ('|o:' || :key)",
    )
    suspend fun clearConfirmationText(key: String): Int

    @Query("SELECT * FROM drivers WHERE archived=0 ORDER BY place IS NULL, place, name COLLATE NOCASE") suspend fun drivers(): List<DriverEntity>
    @Query("SELECT * FROM drivers WHERE archived=0 ORDER BY place IS NULL, place, name COLLATE NOCASE") fun driversFlow(): Flow<List<DriverEntity>>
    @Query("SELECT * FROM drivers ORDER BY id") suspend fun allDrivers(): List<DriverEntity>
    @Query("SELECT * FROM drivers") fun allDriversFlow(): Flow<List<DriverEntity>>
    @Query("SELECT * FROM drivers WHERE id=:id") suspend fun driver(id: String): DriverEntity?
    @Upsert suspend fun saveDrivers(drivers: List<DriverEntity>)

    @Query("SELECT * FROM fee_payments WHERE day=:day") fun fees(day: String): Flow<List<FeePaymentEntity>>
    @Query("SELECT * FROM fee_payments ORDER BY day, driverId") suspend fun allFees(): List<FeePaymentEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun receiveFee(fee: FeePaymentEntity): Long
    @Query("DELETE FROM fee_payments WHERE driverId=:driverId AND day=:day") suspend fun undoFee(driverId: String, day: String): Int
}

@Dao
interface BaseDao {
    @Query("SELECT * FROM base_settings WHERE singleton=1") suspend fun settings(): BaseSettingsEntity?
    @Query("SELECT * FROM base_settings WHERE singleton=1") fun settingsFlow(): Flow<BaseSettingsEntity?>
    @Upsert suspend fun saveSettings(value: BaseSettingsEntity)
    @Query("SELECT * FROM base_hours ORDER BY dayOfWeek") suspend fun hours(): List<BaseHoursEntity>
    @Query("SELECT * FROM base_hours ORDER BY dayOfWeek") fun hoursFlow(): Flow<List<BaseHoursEntity>>
    @Upsert suspend fun saveHours(value: List<BaseHoursEntity>)
    @Query("SELECT * FROM places WHERE archived=0 ORDER BY name COLLATE NOCASE") suspend fun places(): List<PlaceEntity>
    @Query("SELECT * FROM places") fun allPlacesFlow(): Flow<List<PlaceEntity>>
    @Query("SELECT * FROM places WHERE archived=0 ORDER BY name COLLATE NOCASE") fun placesFlow(): Flow<List<PlaceEntity>>
    @Query("SELECT * FROM places ORDER BY id") suspend fun allPlaces(): List<PlaceEntity>
    @Upsert suspend fun savePlaces(value: List<PlaceEntity>)
    @Query("UPDATE places SET archived=1 WHERE id=:id") suspend fun archivePlace(id: String)
}
