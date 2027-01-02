package com.barberflow.app.mototaxi.talk

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.RIDE_UNTIL_REVIEW
import com.barberflow.app.messaging.seedBase
import com.barberflow.app.mototaxi.data.RideEntity
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.RideStore
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A conversa de verdade gravando no banco de verdade: o que o robô diz e o que fica gravado precisam andar juntos. */
@RunWith(RobolectricTestRunner::class)
class RideCoordinatorTest {
    private lateinit var db: AppDatabase
    private var clock = 1_798_650_000_000L
    private var events = 0

    @Before
    fun open() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        seedBase(db)
        db.dao().saveClient(ClientEntity(id = CLIENT, name = "Cliente WhatsApp", phone = "", nameConfirmed = false))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(conversationId = CHAT, displayLabel = "Ana", clientId = CLIENT, paused = false, lastSeenAt = clock, detectedPhone = "5534900000014"),
        )
    }

    @After
    fun close() = db.close()

    private suspend fun turn(text: String, event: String = "e${++events}", sentAt: Long = clock): InboundTurnResult =
        RideCoordinator(db, isBlocked = { false }).process(InboundTurn(event, CHAT, CLIENT, text, MediaKind.TEXT, clock, sentAt = sentAt), preservePendingPrompt = true)

    /** A mensagem da pessoa, e a resposta do robô chegando a ela. */
    private suspend fun say(text: String): InboundTurnResult {
        clock += 10_000
        val result = turn(text)
        arrive(result)
        return result
    }

    private suspend fun arrive(result: InboundTurnResult) {
        val id = result.outboxId ?: return
        db.dao().claimOutbox(id, clock)
        db.dao().finishOutbox(id, "SENT")
        clock += 1_000
        db.dao().recordOutboxSentAt(id, clock)
    }

    private suspend fun untilReview() = RIDE_UNTIL_REVIEW.map { say(it) }.last()
    private suspend fun rides(): List<RideEntity> = db.rides().all()
    private suspend fun step() = RoomTalkStore(db).load(CHAT)?.state?.step

    @Test
    fun `do oi ao sim a corrida entra uma vez so com o que a pessoa disse`() = runBlocking<Unit> {
        val review = untilReview()
        assertTrue(review.reply.orEmpty(), review.reply.orEmpty().contains("Confira a corrida"))
        assertTrue("nada gravado antes do sim", rides().isEmpty())

        val done = say("1")
        val ride = rides().single()
        assertEquals(ride.groupKey, done.rideCreatedGroup)
        assertTrue(done.reply.orEmpty(), done.reply.orEmpty().contains("14"))
        assertEquals("Lucas", ride.passengerName)
        assertEquals("+5534900000014", ride.passengerPhone)
        assertEquals("Rodoviária", ride.dropoff)
        assertEquals(1_000L, ride.priceCents)
        assertEquals("WAITING", ride.status)
        assertEquals("Lucas", db.passengers().client(CLIENT)?.name)
    }

    @Test
    fun `a corrida leva na observacao a mensagem que diz mais que o endereco`() = runBlocking<Unit> {
        listOf("Oi, boa noite", "1", "Lucas", "Rua Goiás, 120, Centro, troco pra 50", "Rodoviária").forEach { say(it) }
        say("1")
        assertEquals("Mensagem do passageiro: Rua Goiás, 120, Centro, troco pra 50", rides().single().note)
    }

    /** Do que a pessoa escreve até a atendente pôr o valor: em nenhum ponto a corrida entra na fila para agora. */
    @Test
    fun `dia falado e nao fechado chega na atendente sem data, e so vai para a fila com o dia combinado`() = runBlocking<Unit> {
        listOf("Oi, boa noite", "1", "Lucas", "Rua Goiás, 120, Centro", "Rodoviária, de madrugada").forEach { say(it) }
        val done = say("1")
        val ride = rides().single()
        assertEquals(done.reply, listOf("QUOTE", null, null), listOf(ride.status, ride.scheduledAt, ride.priceCents))
        assertTrue(ride.note, ride.note.startsWith("FALTA COMBINAR O DIA E A HORA: \"de madrugada\""))

        val store = RideStore(db, now = { clock })
        assertTrue(store.editRide(ride.id, ride.pickup, ride.dropoff, 1_500L) is QueueResult.Refused)
        assertEquals("QUOTE", rides().single().status)
        val at = clock + 12 * 60 * 60_000L
        assertTrue(store.editRide(ride.id, ride.pickup, ride.dropoff, 1_500L, AgreedWhen(at)) is QueueResult.Ok)
        assertEquals(listOf("SCHEDULED", at, 1_500L), rides().single().let { listOf(it.status, it.scheduledAt, it.priceCents) })
    }

    @Test
    fun `outro dia dito logo depois de confirmar chama a atendente`() = runBlocking<Unit> {
        untilReview()
        say("1")
        assertTrue(say("é pra amanhã às 8h").humanRequested)
        assertEquals(1, rides().size)
    }

    @Test
    fun `segundo sim depois de gravar nao cria outra corrida`() = runBlocking<Unit> {
        untilReview()
        say("1")
        val again = say("1")
        assertNull(again.rideCreatedGroup)
        assertEquals(1, rides().size)
    }

    @Test
    fun `a mesma mensagem entregue duas vezes pelo celular vale uma`() = runBlocking<Unit> {
        untilReview()
        clock += 10_000
        turn("1", event = "repetido")
        assertTrue(turn("1", event = "repetido").duplicate)
        assertEquals(1, rides().size)
    }

    @Test
    fun `sim mandado antes de o resumo chegar nao grava`() = runBlocking<Unit> {
        RIDE_UNTIL_REVIEW.dropLast(1).forEach { say(it) }
        val writtenBefore = clock
        clock += 5_000
        arrive(turn(RIDE_UNTIL_REVIEW.last()))
        clock += 1_000
        val early = turn("1", sentAt = writtenBefore)
        assertNull(early.rideCreatedGroup)
        assertTrue(rides().isEmpty())
        arrive(early)
        assertNotNull("com o resumo na frente, o sim grava", say("1").rideCreatedGroup)
    }

    @Test
    fun `cancelar antes de chamar a moto cancela na hora`() = runBlocking<Unit> {
        untilReview()
        say("1")
        say("quero cancelar")
        assertEquals("WAITING", rides().single().status)
        say("1")
        assertEquals("CANCELLED", rides().single().status)
    }

    @Test
    fun `cancelar com a moto na rua so pede a base e nao cancela`() = runBlocking<Unit> {
        untilReview()
        say("1")
        val ride = rides().single()
        assertTrue(RideStore(db, now = { clock }).act { QueueRules.called(it, ride.id, "joao", clock) } is QueueResult.Ok)
        say("quero cancelar")
        say("1")
        val after = rides().single()
        assertEquals("ON_ROAD", after.status)
        assertNotNull(after.cancelAskedAt)
    }

    @Test
    fun `cade a moto diz quem a base chamou e guarda o nome dito`() = runBlocking<Unit> {
        untilReview()
        say("1")
        val ride = rides().single()
        RideStore(db, now = { clock }).act { QueueRules.called(it, ride.id, "joao", clock) }
        val answer = say("cadê a moto?")
        assertTrue(answer.reply.orEmpty(), answer.reply.orEmpty().contains("João"))
        assertEquals("João", rides().single().toldDriverName)
        assertFalse(rides().single().correctionPending)
    }

    @Test
    fun `desfazer depois de o robo dizer o nome deixa a correcao pedida`() = runBlocking<Unit> {
        untilReview()
        say("1")
        val ride = rides().single()
        val store = RideStore(db, now = { clock })
        val called = store.act { QueueRules.called(it, ride.id, "joao", clock) } as QueueResult.Ok
        say("cadê a moto?")
        assertTrue(store.undo(called.undo!!) is QueueResult.Ok)
        val after = rides().single()
        assertEquals("WAITING", after.status)
        assertTrue("a base precisa contar que mudou", after.correctionPending)
    }

    @Test
    fun `pediu atendente o robo se cala e a base fica sabendo`() = runBlocking<Unit> {
        say("oi")
        val asked = say("quero falar com a atendente")
        assertTrue(asked.humanRequested)
        assertEquals(TalkStep.HANDOFF, step())
        assertEquals("HUMAN", db.dao().messagingBinding(CHAT)?.attentionReason)
        assertNull(say("tem alguém aí?").reply)
    }

    @Test
    fun `corrida anotada pela base com o telefone dela aparece na conversa e impede apagar`() = runBlocking<Unit> {
        RideStore(db, now = { clock }).create(
            RideRequest(RideDraft(pickup = "Rua Goiás, 120, Centro", dropoff = "Rodoviária"), 1_000L, "anotada", phone = "(34) 90000-0014"),
        )
        assertTrue(say("apagar meus dados").reply!!.contains("Você tem uma corrida aberta"))
        assertNull(db.passengers().client(CLIENT)!!.anonymizedAt)
        say("cancelar")
        say("1")
        assertEquals("CANCELLED", rides().single().status)
        say("apagar meus dados")
        say("1")
        assertEquals("", rides().single().let { it.pickup + it.dropoff + it.passengerPhone })
    }

    @Test
    fun `base sem nome cadastrado nao responde nem grava`() = runBlocking<Unit> {
        RideStore(db, now = { clock }).saveSettings { it.copy(name = "") }
        assertNull(say("oi").reply)
        assertNull(step())
    }

    private companion object {
        const val CHAT = "conversa-ana"
        const val CLIENT = "ana"
    }
}
