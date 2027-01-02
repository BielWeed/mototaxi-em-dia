package com.barberflow.app.mototaxi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.seedBase
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.RideStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Só nomes e telefones inventados. */
@RunWith(RobolectricTestRunner::class)
class RideStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var store: RideStore
    private var clock = 1_000_000L

    @Before
    fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.databaseBuilder(context, AppDatabase::class.java, "ride-store-test.db").build()
        seedBase(db)
        store = RideStore(db, now = { clock })
    }

    @After
    fun close() {
        db.close()
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase("ride-store-test.db")
    }

    private val draft = RideDraft(pickup = "Rua Goiás, 120, Centro", pickupPlaceId = "centro", dropoff = "Rodoviária", dropoffPlaceId = "rodoviaria")

    private suspend fun ride(key: String, passenger: String? = null, price: Long? = 1_000L, d: RideDraft = draft): RideEntity {
        store.create(RideRequest(d, price, key, passengerId = passenger, conversationId = passenger?.let { "conversa-$it" }, name = "Ana", phone = "+5534900000014"))
        return db.rides().group(key).first()
    }

    private suspend fun passenger(id: String) =
        db.dao().saveClient(ClientEntity(id = id, name = "Ana", phone = "+5534900000014", savedAddress = "Rua Goiás, 120, Centro"))

    private suspend fun places() = db.rides().drivers().associate { it.id to it.place }

    @Test
    fun `o horario escolhido em Funcionamento vale para a base, e um valor estragado cai em Brasilia`() = runBlocking<Unit> {
        assertEquals("America/Sao_Paulo", store.settingsNow().zoneId)
        db.dao().saveSettings(BotSettingsEntity(timezone = "America/Manaus"))
        assertEquals("America/Manaus", store.settingsNow().zoneId)
        assertEquals("America/Manaus", store.settings.first().zoneId)
        assertEquals("Mototáxi Central", store.settings.first().name)
        assertEquals("America/Manaus", baseZone(db).id)
        db.dao().saveSettings(BotSettingsEntity(timezone = "Marte/Base"))
        assertEquals("America/Sao_Paulo", store.settingsNow().zoneId)
    }

    @Test
    fun `motoqueiro recem cadastrado nao tem hora de saida, porque nunca saiu`() = runBlocking<Unit> {
        val id = checkNotNull(store.saveDriver(null, "Lucas", "(34) 90000-1111"))
        assertEquals(0L, checkNotNull(db.rides().driver(id)).since)
    }

    @Test
    fun `mudar endereco e valor e uma gravacao so, e valor recusado nao muda nada`() = runBlocking<Unit> {
        val quote = ride("k-combinar", price = null)
        assertEquals(RideStatus.QUOTE.name, quote.status)

        val refused = store.editRide(quote.id, "Rua Nova, 10", "Fazenda", 0L)
        assertTrue(refused is QueueResult.Refused)
        assertEquals(quote, db.rides().ride(quote.id))

        val saved = store.editRide(quote.id, " Rua Nova, 10 ", "Fazenda", 1_500L) as QueueResult.Ok
        val row = db.rides().ride(quote.id)!!
        assertEquals(listOf("Rua Nova, 10", "Fazenda", 1_500L, RideStatus.WAITING.name), listOf(row.pickup, row.dropoff, row.priceCents, row.status))

        assertTrue(store.undo(saved.undo!!) is QueueResult.Ok)
        val back = db.rides().ride(quote.id)!!
        assertEquals("desfazer devolve o valor, e o endereço novo fica", listOf("Rua Nova, 10", null, RideStatus.QUOTE.name), listOf(back.pickup, back.priceCents, back.status))

        assertEquals(QueueResult.AlreadyDone, store.editRide(quote.id, "Rua Velha, 1", "Fazenda", null))
        assertEquals("Rua Velha, 1", db.rides().ride(quote.id)!!.pickup)
        assertTrue(store.editRide("nao-existe", "a", "b", 100L) is QueueResult.Refused)
    }

    @Test
    fun `com o dia em aberto o valor so grava junto com a data, e o desfazer devolve a pergunta`() = runBlocking<Unit> {
        val note = "FALTA COMBINAR O DIA E A HORA: \"amanhã\""
        store.create(RideRequest(draft, null, "k-dia", name = "Ana", note = note))
        val row = db.rides().group("k-dia").first()
        assertTrue(store.editRide(row.id, "Rua Nova, 10", "Fazenda", 1_500L) is QueueResult.Refused)
        assertEquals(row, db.rides().ride(row.id))

        val at = clock + 24 * 60 * 60_000L
        val saved = store.editRide(row.id, row.pickup, row.dropoff, 1_500L, AgreedWhen(at)) as QueueResult.Ok
        val done = db.rides().ride(row.id)!!
        assertEquals(listOf(RideStatus.SCHEDULED.name, at, 1_500L), listOf(done.status, done.scheduledAt, done.priceCents))
        assertTrue(store.undo(saved.undo!!) is QueueResult.Ok)
        assertEquals(row, db.rides().ride(row.id))
    }

    @Test
    fun `a mesma chave nunca grava duas vezes`() = runBlocking<Unit> {
        val first = store.create(RideRequest(draft, 1_000L, "k1"))
        val second = store.create(RideRequest(draft, 1_000L, "k1"))
        assertEquals(CreateResult.Created(listOf(14), 2), first)
        assertEquals(CreateResult.AlreadyThere(listOf(14), 2), second)
        assertEquals(1, db.rides().all().size)
    }

    @Test
    fun `duas motos sao duas corridas com numeros seguidos e a proxima continua a conta`() = runBlocking<Unit> {
        assertEquals(CreateResult.Created(listOf(14, 15), 2), store.create(RideRequest(draft.copy(bikes = 2), 1_000L, "k1")))
        assertEquals(CreateResult.Created(listOf(16), 2), store.create(RideRequest(draft, 1_000L, "k2")))
        assertEquals(listOf(1_000L, 1_000L), db.rides().group("k1").map { it.priceCents })
    }

    @Test
    fun `corrida marcada para longe espera e para daqui a pouco ja entra na fila`() = runBlocking<Unit> {
        assertEquals("SCHEDULED", ride("longe", d = draft.copy(scheduledAt = clock + 3 * 3_600_000L)).status)
        assertEquals("WAITING", ride("perto", d = draft.copy(scheduledAt = clock + 60_000L)).status)
        assertEquals("QUOTE", ride("combinar", price = null, d = draft.copy(scheduledAt = clock + 3 * 3_600_000L)).status)
    }

    @Test
    fun `dois toques ao mesmo tempo mandam o motoqueiro uma vez so`() = runBlocking<Unit> {
        val id = ride("k1").id
        val results = List(8) { async(Dispatchers.IO) { store.act { QueueRules.called(it, id, "joao", clock) } } }.awaitAll()
        assertEquals(1, results.count { it is QueueResult.Ok })
        assertEquals(7, results.count { it == QueueResult.AlreadyDone })
        assertEquals(mapOf("joao" to null, "carlos" to 1), places())
    }

    @Test
    fun `duas corridas disputando o mesmo motoqueiro so uma leva`() = runBlocking<Unit> {
        val ids = listOf(ride("k1").id, ride("k2").id)
        val results = ids.map { id -> async(Dispatchers.IO) { store.act { QueueRules.called(it, id, "joao", clock) } } }.awaitAll()
        assertEquals(1, results.count { it is QueueResult.Ok })
        assertEquals(1, results.count { it is QueueResult.Refused })
        assertEquals(1, db.rides().all().count { it.status == "ON_ROAD" })
    }

    @Test
    fun `voltou fecha a corrida desfazer reabre e nada fica pela metade`() = runBlocking<Unit> {
        val id = ride("k1").id
        store.act { QueueRules.called(it, id, "joao", clock) }
        val back = store.act { QueueRules.back(it, "joao", clock) } as QueueResult.Ok
        assertEquals("DONE", db.rides().ride(id)!!.status)
        assertEquals(mapOf("carlos" to 1, "joao" to 2), places())
        assertTrue(store.undo(back.undo!!) is QueueResult.Ok)
        assertEquals("ON_ROAD", db.rides().ride(id)!!.status)
        assertEquals(DriverState.ON_ROAD.name, db.rides().driver("joao")!!.state)
        assertEquals(mapOf("carlos" to 1, "joao" to null), places())
    }

    @Test
    fun `corrida feita reabre mesmo fora do retrato`() = runBlocking<Unit> {
        val id = ride("k1").id
        store.act { QueueRules.called(it, id, "joao", clock) }
        store.act { QueueRules.back(it, "joao", clock) }
        assertTrue(store.act(id) { QueueRules.reopen(it, id, clock) } is QueueResult.Ok)
        assertEquals("ON_ROAD", db.rides().ride(id)!!.status)
    }

    @Test
    fun `cancelada com passageiro esperando continua na base ate avisarem`() = runBlocking<Unit> {
        val id = ride("k1").id
        store.act { QueueRules.called(it, id, "joao", clock) }
        store.act { QueueRules.passengerTold(it, id) }
        store.act { QueueRules.cancel(it, id, clock) }
        assertTrue(store.snapshot.first().rides.single { it.id == id }.correctionPending)
        store.act { QueueRules.passengerTold(it, id) }
        assertTrue(store.snapshot.first().rides.none { it.id == id })
    }

    @Test
    fun `cancelar impede a confirmacao que ainda nao saiu`() = runBlocking<Unit> {
        val id = ride("k1").id
        db.dao().enqueue(OutboxEntity("reply:e1", "conversa", "Corrida anotada", "confirm:e1|o:k1"))
        db.dao().enqueue(OutboxEntity("reply:e2", "conversa", "Outra corrida", "confirm:e2|o:k11"))
        store.act { QueueRules.cancel(it, id, clock) }
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:e1")!!.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:e2")!!.state)
    }

    @Test
    fun `encomenda nao ensina onde a pessoa mora`() = runBlocking<Unit> {
        passenger("p1")
        ride("k1", passenger = "p1", d = draft.copy(kind = com.mototaxiemdia.core.RideKind.PARCEL, pickup = "Avenida Brasil, 300, Centro"))
        assertEquals("Rua Goiás, 120, Centro", db.passengers().client("p1")!!.savedAddress)
        ride("k2", passenger = "p1", d = draft.copy(pickup = "Rua Bahia, 45, Santa Rita", pickupPlaceId = "santa-rita"))
        assertEquals("Rua Bahia, 45, Santa Rita", db.passengers().client("p1")!!.savedAddress)
    }

    @Test
    fun `apagar a pessoa limpa a corrida feita agora e a que esta na rua so quando acabar`() = runBlocking<Unit> {
        passenger("p1")
        val done = ride("feita", passenger = "p1").id
        store.act { QueueRules.called(it, done, "joao", clock) }
        store.act { QueueRules.back(it, "joao", clock) }
        val live = ride("na-rua", passenger = "p1").id
        store.act { QueueRules.called(it, live, "carlos", clock) }

        val outcome = erasePassenger(db, "p1", clock, byOwner = true)

        assertTrue(outcome.erased)
        assertTrue(outcome.openRidesKept)
        val cleaned = db.rides().ride(done)!!
        assertEquals(ANONYMIZED_CLIENT_NAME, cleaned.passengerName)
        assertEquals("", cleaned.pickup + cleaned.dropoff + cleaned.passengerPhone)
        assertNull(cleaned.passengerId)
        assertEquals(1_000L, cleaned.priceCents)
        assertEquals("Rua Goiás, 120, Centro", db.rides().ride(live)!!.pickup)
        assertNull(db.passengers().client("p1")!!.savedAddress)

        store.act { QueueRules.back(it, "carlos", clock) }
        val after = db.rides().ride(live)!!
        assertEquals("", after.pickup + after.passengerPhone)
        assertEquals("carlos", after.driverId)
    }

    private suspend fun byPhone(key: String, name: String = "Ana", phone: String = "(34) 90000-0014"): RideEntity {
        store.create(RideRequest(draft, 1_000L, key, name = name, phone = phone))
        return db.rides().group(key).first()
    }

    /** Como quem já conversou: a ficha nasce sem telefone, e o número fica na conversa. */
    private suspend fun talked(id: String, name: String, phone: String = "5534900000014") {
        db.dao().saveClient(ClientEntity(id = id, name = name, phone = "", nameConfirmed = true, source = "whatsapp"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(conversationId = "conversa-$id", displayLabel = name, clientId = id, paused = false, lastSeenAt = clock, detectedPhone = phone))
    }

    private suspend fun finish(vararg keys: String) =
        keys.map { db.rides().group(it).first().id }.forEach { id -> store.act { QueueRules.cancel(it, id, clock) } }

    private suspend fun dataOf(key: String) = db.rides().group(key).first().let { it.pickup + it.dropoff + it.passengerPhone }

    @Test
    fun `corrida por telefone e de quem ja conversou com o robo, e sai quando ela apaga os dados`() = runBlocking<Unit> {
        talked("ana", "Ana Paula")
        assertEquals("ana", byPhone("com-nome").passengerId)
        assertEquals("ana", byPhone("sem-nome", name = "").passengerId)
        assertEquals("nenhuma ficha repetida", 1, db.clientesDao().allClients().size)

        finish("com-nome", "sem-nome")
        assertTrue(erasePassenger(db, "ana", clock, byOwner = false).erased)
        assertEquals("", dataOf("com-nome") + dataOf("sem-nome"))
    }

    @Test
    fun `quem ligou antes de conversar tambem tem a corrida do telefone apagada`() = runBlocking<Unit> {
        assertNull(byPhone("k1").passengerId)
        assertTrue("anotar por telefone não cria ficha", db.clientesDao().allClients().isEmpty())
        talked("ana", "Ana")
        assertEquals("a corrida aberta já é dela", listOf("k1"), openRidesOf(db, db.passengers().client("ana")!!).map { it.groupKey })
        finish("k1")
        erasePassenger(db, "ana", clock, byOwner = false)
        assertEquals("", dataOf("k1"))
    }

    @Test
    fun `ficha feita a mao da mesma pessoa e apagada junto`() = runBlocking<Unit> {
        passenger("a-mao")
        byPhone("k1")
        talked("ana", "Ana Paula")
        assertEquals(1, openRidesOf(db, db.passengers().client("ana")!!).size)
        finish("k1")
        erasePassenger(db, "ana", clock, byOwner = false)
        assertEquals("", dataOf("k1"))
        assertEquals("", db.passengers().client("a-mao")!!.phone)
        assertEquals(setOf("ana", "a-mao"), db.passengers().erasedClients().map { it.clientId }.toSet())
    }

    @Test
    fun `primeiro nome igual e sobrenome que nao discorda`() {
        for ((a, b) in listOf("Ana" to "Ana Paula", "Dona Ana" to "ana silva", "Zé" to "ze", "Ana Silva" to "Ana Paula da Silva")) assertTrue("$a/$b", sameName(a, b) && sameName(b, a))
        for ((a, b) in listOf("Ana Silva" to "Maria Silva", "Ana Silva" to "Ana Souza", "" to "Ana", "Dona" to "Dona", "Ana" to "Mariana")) assertFalse("$a/$b", sameName(a, b) || sameName(b, a))
    }

    @Test
    fun `apagar a Ana Silva nao toca na Maria Silva do mesmo numero`() = runBlocking<Unit> {
        talked("ana", "Ana Silva")
        db.passengers().rememberPickup("ana", "Rua Goiás, 120, Centro", "centro", clock)
        db.dao().saveClient(ClientEntity(id = "maria", name = "Maria Silva", phone = "+5534900000014", savedAddress = "Rua Bahia, 45"))
        val hers = byPhone("k1", name = "Maria Silva")
        assertEquals("maria", hers.passengerId)
        assertEquals("Rua Goiás, 120, Centro", db.passengers().client("ana")!!.savedAddress)
        assertTrue(openRidesOf(db, db.passengers().client("ana")!!).isEmpty())

        erasePassenger(db, "ana", clock, byOwner = false)
        val maria = db.passengers().client("maria")!!
        assertNull(maria.anonymizedAt)
        assertEquals("Maria Silva", maria.name)
        assertEquals("Maria Silva", db.rides().ride(hers.id)!!.passengerName)
    }

    @Test
    fun `duas fichas que discordam entre si nao saem quando a Ana apaga os dados dela`() = runBlocking<Unit> {
        talked("ana", "Ana")
        for ((id, name) in listOf("silva" to "Ana Silva", "souza" to "Ana Souza")) db.dao().saveClient(ClientEntity(id = id, name = name, phone = "+5534900000014"))
        erasePassenger(db, "ana", clock, byOwner = false)
        assertEquals(listOf("Ana Silva", "Ana Souza"), listOf("silva", "souza").map { db.passengers().client(it)!!.name })
    }

    @Test
    fun `apagar a Ana Silva leva a ficha Ana, mas nao chega na Ana Souza`() = runBlocking<Unit> {
        talked("silva", "Ana Silva")
        for ((id, name) in listOf("ana" to "Ana", "souza" to "Ana Souza")) db.dao().saveClient(ClientEntity(id = id, name = name, phone = "+5534900000014"))
        val hers = byPhone("k1", name = "Ana Souza")
        assertEquals("souza", hers.passengerId)
        erasePassenger(db, "silva", clock, byOwner = false)
        assertEquals(setOf("silva", "ana"), db.passengers().erasedClients().map { it.clientId }.toSet())
        assertEquals("Ana Souza", db.passengers().client("souza")!!.name)
        assertEquals("Ana Souza", db.rides().ride(hers.id)!!.passengerName)
    }

    @Test
    fun `quem ligou e escreve antes de dizer o nome ja encontra a corrida`() = runBlocking<Unit> {
        byPhone("k1")
        talked("nova", "Passageiro WhatsApp")
        val fresh = db.passengers().client("nova")!!.copy(nameConfirmed = false).also { db.dao().saveClient(it) }
        assertEquals(listOf("k1"), openRidesOf(db, fresh).map { it.groupKey })
        assertNull("sem o nome, a corrida nova não é gravada no nome dela", byPhone("k2").passengerId)
    }

    @Test
    fun `mesmo telefone com outro nome nao e a mesma pessoa`() = runBlocking<Unit> {
        passenger("ana")
        val school = byPhone("k1", name = "Maria").also { assertNull(it.passengerId) }
        assertEquals("Rua Goiás, 120, Centro", db.passengers().client("ana")!!.savedAddress)
        assertTrue("a Ana não vê nem cancela a corrida da Maria", openRidesOf(db, db.passengers().client("ana")!!).isEmpty())

        db.dao().saveClient(ClientEntity(id = "maria", name = "Maria", phone = "+5534900000014", nameConfirmed = true))
        finish("k1")
        erasePassenger(db, "ana", clock, byOwner = true)
        assertEquals("Maria", db.rides().ride(school.id)!!.passengerName)
        assertNull(db.passengers().client("maria")!!.anonymizedAt)
    }

    @Test
    fun `apagar a pessoa alcanca a corrida antiga que so tinha o telefone dela`() = runBlocking<Unit> {
        passenger("p1")
        val loose = ride("solta").id
        db.rides().save(listOf(db.rides().ride(loose)!!.copy(passengerId = null, conversationId = null)))
        val other = byPhone("outra", name = "Bia", phone = "(34) 90000-0077").id
        store.act { QueueRules.cancel(it, loose, clock) }
        store.act { QueueRules.cancel(it, other, clock) }

        erasePassenger(db, "p1", clock, byOwner = true)

        assertEquals("", db.rides().ride(loose)!!.let { it.pickup + it.passengerPhone })
        assertEquals("Bia", db.rides().ride(other)!!.passengerName)
    }

    @Test
    fun `corrida de quem nao deixou telefone tem os dados apagados por ela mesma, so depois de acabar`() = runBlocking<Unit> {
        val id = byPhone("k1", phone = "").id
        assertFalse("ainda precisa do endereço", store.eraseRide(id))
        store.act { QueueRules.cancel(it, id, clock) }
        assertTrue(store.eraseRide(id))
        val row = db.rides().ride(id)!!
        assertEquals("", row.pickup + row.dropoff + row.passengerPhone)
        assertEquals(1_000L, row.priceCents)
    }

    @Test
    fun `corrida sem endereco nunca e gravada`() = runBlocking<Unit> {
        assertTrue(runCatching { store.create(RideRequest(draft.copy(pickup = " "), 1_000L, "k1")) }.isFailure)
        assertTrue(runCatching { store.create(RideRequest(draft.copy(dropoff = ""), 1_000L, "k1")) }.isFailure)
        assertTrue(db.rides().all().isEmpty())
    }

    @Test
    fun `diaria recebida uma vez por dia e pode ser desfeita`() = runBlocking<Unit> {
        assertTrue(store.receiveFee("joao", "2026-12-30", 1_000L))
        assertFalse(store.receiveFee("joao", "2026-12-30", 1_000L))
        assertTrue(store.receiveFee("joao", "2026-12-31", 1_000L))
        assertTrue(store.undoFee("joao", "2026-12-30"))
        assertEquals(listOf("2026-12-31"), db.rides().allFees().map { it.day })
    }

    @Test
    fun `mudar o nome do motoqueiro nao mexe na fila`() = runBlocking<Unit> {
        assertEquals("joao", store.saveDriver("joao", " João Paulo ", "(34) 90000-0901"))
        assertEquals("João Paulo", db.rides().driver("joao")!!.name)
        assertEquals(mapOf("joao" to 1, "carlos" to 2), places())
    }

    @Test
    fun `numero da corrida nao volta ao mudar os ajustes`() = runBlocking<Unit> {
        ride("k1")
        store.saveSettings { it.copy(name = "Mototáxi Avenida") }
        assertEquals(15, ride("k2").number)
        assertEquals(RideStatus.WAITING.name, db.rides().group("k2").single().status)
    }
}
