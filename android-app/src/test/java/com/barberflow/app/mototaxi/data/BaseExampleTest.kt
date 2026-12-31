package com.barberflow.app.mototaxi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Um dia de uma base inventada, vivido pelas regras de verdade (fila, preço, diária), copiado e restaurado em outro celular.
 * A cópia fica em `build/exemplo/`: é o arquivo que mostra o aplicativo já em uso. Nenhum nome, telefone ou endereço é real.
 * `MOTOTAXI_EXEMPLO_AGORA=AAAA-MM-DDTHH:MM` faz o exemplo parecer recém usado naquele momento, com a base aberta 24 horas; sem ela, o dia é fixo.
 */
@RunWith(RobolectricTestRunner::class)
class BaseExampleTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val pedido = System.getenv("MOTOTAXI_EXEMPLO_AGORA")?.takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
    private val today = pedido?.toLocalDate() ?: LocalDate.of(2026, 12, 30)
    private var clock = 0L

    private fun at(day: LocalDate, hour: Int, minute: Int): Long = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** O instante do exemplo, [minutos] antes ou depois; sem um momento pedido, a hora fixa de [day]. */
    private fun perto(day: LocalDate, minutos: Long, hour: Int, minute: Int): Long =
        if (pedido == null || day != today) at(day, hour, minute) else pedido.plusMinutes(minutos).atZone(zone).toInstant().toEpochMilli()

    private fun open(): AppDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()

    @Test
    fun `um dia inteiro da base vai para a copia e volta igual em outro celular`() = runBlocking<Unit> {
        val source = open()
        val target = open()
        try {
            live(source)
            val json = LocalDataTransfer(source, now = { clock }).exportJson()
            LocalDataTransfer(target, now = { clock }).restoreJson(json)

            assertEquals(source.rides().all(), target.rides().all())
            assertEquals(source.rides().drivers(), target.rides().drivers())
            assertEquals(source.base().allPlaces(), target.base().allPlaces())
            assertEquals(source.rides().allFees(), target.rides().allFees())
            assertEquals(4, target.rides().drivers().count { it.state == DriverState.AT_BASE.name })
            for (status in RideStatus.entries) assertTrue("falta corrida $status", target.rides().all().any { it.status == status.name })

            File("build/exemplo").apply { mkdirs() }.resolve("mototaxi-base-de-exemplo.json").writeText(json)
        } finally {
            source.close()
            target.close()
        }
    }

    private suspend fun live(db: AppDatabase) {
        val store = RideStore(db, now = { clock })
        clock = at(today.minusDays(1), 6, 0)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        store.saveSettings {
            it.copy(name = "Mototáxi Central", city = "Monte Carmelo, MG", nightExtraCents = 300, dailyFeeCents = 1_500, normalPriceCents = 800)
        }
        store.saveHours((1..7).map { DayHours(it, open = true, openMinute = if (pedido == null) 6 * 60 else 0, closeMinute = if (pedido == null) 23 * 60 else 24 * 60) })
        db.base().savePlaces(
            listOf(
                "centro" to ("Centro" to 800L), "santa-rita" to ("Santa Rita" to 1_000L), "boa-vista" to ("Boa Vista" to 1_000L),
                "rodoviaria" to ("Rodoviária" to 1_000L), "hospital" to ("Hospital" to 1_000L), "distrito" to ("Distrito Industrial" to 1_500L),
            ).map { (id, place) -> PlaceEntity(id, place.first, place.second, archived = false) },
        )
        val drivers = listOf("João", "Carlos", "Pedro", "Marcos", "Rafael", "Tiago").mapIndexed { i, name ->
            checkNotNull(store.saveDriver(null, name, "(34) 90000-090${i + 1}"))
        }
        listOf(
            Triple("ana", "Ana Souza", "Rua Goiás, 120, Centro"), Triple("bruno", "Bruno Lima", "Rua das Flores, 45, Santa Rita"),
            Triple("clara", "Clara Alves", "Avenida Brasil, 900, Boa Vista"), Triple("davi", "Davi Rocha", "Rua Minas, 33, Centro"),
        ).forEachIndexed { i, (id, name, address) ->
            db.dao().saveClient(ClientEntity(id = id, name = name, phone = "+553490000001$i", savedAddress = address, createdAt = clock))
        }
        val places = mapOf("Rodoviária" to "rodoviaria", "Hospital" to "hospital", "Centro" to "centro", "Distrito Industrial" to "distrito")

        suspend fun ride(passenger: String?, name: String, from: String, fromId: String, to: String, price: Long?, draft: (RideDraft) -> RideDraft = { it }): String {
            val key = "exemplo-${clock}-$name"
            val base = RideDraft(pickup = from, pickupPlaceId = fromId, dropoff = to, dropoffPlaceId = places[to].orEmpty())
            val phone = passenger?.let { db.passengers().client(it)?.phone }.orEmpty()
            val made = store.create(RideRequest(draft(base), price, key, passengerId = passenger, conversationId = null, name = name, phone = phone))
            check(made is CreateResult.Created)
            return db.rides().group(key).first().id
        }
        suspend fun ok(result: QueueResult) = check(result is QueueResult.Ok) { "a regra recusou: $result" }
        suspend fun go(rideId: String, driver: String) = ok(store.act { QueueRules.called(it, rideId, driver, clock) })
        suspend fun back(driver: String) = ok(store.act { QueueRules.back(it, driver, clock) })

        for (day in listOf(today.minusDays(1), today)) {
            clock = perto(day, -180, 6, 5)
            for (driver in drivers.take(5)) {
                clock += 60_000
                if (db.rides().driver(driver)?.state == DriverState.AWAY.name) ok(store.act { QueueRules.arrived(it, driver, clock) })
            }
            drivers.take(if (day == today) 3 else 5).forEach { store.receiveFee(it, day.toString(), 1_500) }
            val morning = listOf(
                ride("ana", "Ana Souza", "Rua Goiás, 120, Centro", "centro", "Rodoviária", 1_000) to 0,
                ride("bruno", "Bruno Lima", "Rua das Flores, 45, Santa Rita", "santa-rita", "Hospital", 1_000) to 1,
                ride("clara", "Clara Alves", "Avenida Brasil, 900, Boa Vista", "boa-vista", "Centro", 1_000) to 2,
            )
            for ((id, who) in morning) { clock += 4 * 60_000; go(id, drivers[who]) }
            for ((_, who) in morning) { clock += 9 * 60_000; back(drivers[who]) }
            clock = perto(day, -60, 12, 10)
            val cancelled = ride("davi", "Davi Rocha", "Rua Minas, 33, Centro", "centro", "Distrito Industrial", 1_500)
            clock += 60_000
            ok(store.act { QueueRules.cancel(it, cancelled, clock, byPassenger = true) })
        }

        // Agora: uma moto na rua, duas pessoas esperando, uma encomenda, uma com valor a combinar e uma marcada.
        clock = perto(today, -5, 14, 0)
        go(ride("ana", "Ana Souza", "Rodoviária", "rodoviaria", "Centro", 1_000), checkNotNull(db.rides().drivers().first().id))
        clock += 3 * 60_000
        ride("davi", "Davi Rocha", "Rua Minas, 33, Centro", "centro", "Hospital", 1_000) { it.copy(changeForCents = 5_000) }
        clock += 60_000
        ride("bruno", "Bruno Lima", "Rua das Flores, 45, Santa Rita", "santa-rita", "Centro", 1_000) {
            it.copy(kind = RideKind.PARCEL, parcelWhat = "Documentos", parcelReceiver = "Dona Lúcia", parcelPayer = ParcelPayer.SENDER)
        }
        clock += 60_000
        ride(null, "Seu Antônio", "Fazenda Boa Esperança", "", "Centro", null)
        ride("clara", "Clara Alves", "Avenida Brasil, 900, Boa Vista", "boa-vista", "Rodoviária", 1_000) { it.copy(scheduledAt = perto(today, 180, 17, 30)) }
        clock += 60_000
    }
}
