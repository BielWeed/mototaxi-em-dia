package com.barberflow.app.messaging

import androidx.room.RoomDatabase
import com.barberflow.app.data.AppDatabase
import com.mototaxiemdia.core.RideStatus
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O serviço encerrado (`onDestroy`) na hora em que a confirmação de uma corrida gravada é cancelada. A corrida segue na base e o
 * passageiro ficou sem a resposta: a base precisa saber, uma vez só. Vindo do Barber (01/01/2027).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LostConfirmationOnStopTest : OwnerNoticeHarness() {
    private val service = CoroutineScope(Job() + Dispatchers.IO)
    private val reply = "reply:c1"
    private lateinit var settings: MessagingSettings
    private var t: Long = clock

    /** Roda na hora em que o banco cancela UMA linha da fila, ainda dentro da gravação. */
    @Volatile private var onRowCancelled: (() -> Unit)? = null

    override fun prepare(builder: RoomDatabase.Builder<AppDatabase>) {
        builder.setQueryCallback(
            RoomDatabase.QueryCallback { sql, _ ->
                if (sql.startsWith("UPDATE outbox SET state='CANCELLED'") and ("WHERE id=" in sql)) onRowCancelled?.also { onRowCancelled = null }?.invoke()
            },
            Executor { it.run() },
        )
    }

    @Before fun setupStop() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
    }

    @After fun teardownStop() {
        service.cancel()
        settings.setListenerConnected(false)
    }

    private fun proc(
        adapter: MessagingAdapter = fake,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { !settings.paused },
        now = { t },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = rideRoomEngine(),
        onOwnerNotice = { OwnerNoticeDelivery.deliver(context, db, it) },
    )

    private suspend fun goToReview() {
        say(chat, *untilReview)
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        fake.sent.clear()
        t = clock + 60_000L
    }

    /** Uma transação solta (sem o conserto ela termina depois) já acabou quando esta, atrás dela na fila do banco, roda. */
    private suspend fun inService(block: suspend () -> Unit) {
        service.launch { block() }.join()
        db.runCommittedTransaction<Unit>({ false }, {}) { }
        assertNull("o encerramento precisa cair na hora do cancelamento da linha", onRowCancelled)
    }

    private suspend fun processInService(processor: OperationalMessageProcessor, event: OperationalEvent) =
        inService { processor.process(batch(chat, event)) }

    /** Cancela o serviço e segura a transação: o cancelamento chega a quem chamou antes do COMMIT. */
    private fun stopAndHold() {
        service.cancel()
        Thread.sleep(300)
    }

    /** A corrida gravada com a confirmação ainda na fila: a notificação mudou durante a espera do envio. */
    private suspend fun confirmationStaysQueued(): OperationalEvent {
        goToReview()
        val choice = event("c1", "1", t)
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, choice))
        assertEquals("PENDING", db.dao().outboxMessage(reply)?.state)
        return choice
    }

    private suspend fun assertBaseWarnedOnce(state: String = "CANCELLED") {
        assertEquals(state, db.dao().outboxMessage(reply)?.state)
        assertEquals("a corrida segue na base", RideStatus.WAITING.name, allRides().single().status)
        assertTrue(fake.sent.isEmpty())
        assertEquals("a base precisa saber, uma vez só", 1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.isConfirmationWarningRecorded(reply))
    }

    @Test(timeout = 60_000)
    fun `encerrado enquanto a confirmacao vencida e cancelada ainda avisa a base`() = runBlocking {
        val choice = confirmationStaysQueued()
        // A mensagem já vista só vence depois de 30 minutos (a nova, depois de 5).
        t += 31 * 60_000L
        onRowCancelled = ::stopAndHold
        processInService(proc(), choice)
        assertBaseWarnedOnce()
    }

    @Test(timeout = 60_000)
    fun `encerrado enquanto fecha a confirmacao que nao pode mais sair ainda avisa a base`() = runBlocking {
        confirmationStaysQueued()
        onRowCancelled = ::stopAndHold
        inService { proc().closeUnsentConfirmations(chat) }
        assertBaseWarnedOnce()
    }

    @Test(timeout = 60_000)
    fun `encerrado enquanto o robo desligado cancela a confirmacao ainda avisa a base`() = runBlocking {
        goToReview()
        onRowCancelled = { service.cancel() }
        processInService(proc(pacing = ReplyPacing { settings.paused = true }), event("c1", "1", t))
        assertBaseWarnedOnce()
    }

    @Test(timeout = 60_000)
    fun `encerrado na espera depois que a base pausou a conversa ainda avisa a base`() = runBlocking {
        goToReview()
        val pacing = ReplyPacing {
            bindings.pause(chat, now = t)
            service.cancel()
            awaitCancellation()
        }
        processInService(proc(pacing = pacing), event("c1", "1", t))
        assertBaseWarnedOnce()
    }

    @Test(timeout = 60_000)
    fun `encerrado enquanto o envio da confirmacao falha ainda avisa a base`() = runBlocking {
        goToReview()
        val failing = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                service.cancel()
                return SendResult.Failed("sem envio")
            }
        }
        processInService(proc(adapter = failing), event("c1", "1", t))
        assertBaseWarnedOnce(state = "FAILED")
    }

    @Test(timeout = 60_000)
    fun `encerrado na espera com a confirmacao ainda na fila nao avisa nada`() = runBlocking {
        goToReview()
        val pacing = ReplyPacing {
            service.cancel()
            awaitCancellation()
        }
        processInService(proc(pacing = pacing), event("c1", "1", t))
        assertEquals("PENDING", db.dao().outboxMessage(reply)?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }
}
