package com.barberflow.app.messaging

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tela que não chegou, pelo processador de verdade: notificação que sumiu durante a espera, envio sem ação de resposta,
 * pausa curta do robô, limite da hora. A resposta seguinte da pessoa não confirma nada e ela recebe a tela do passo, uma vez.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenNotDeliveredProcessorTest : OwnerNoticeHarness() {
    private var t = 0L

    private fun next(): Long {
        t = (if (t == 0L) clock + 600_000L else t + 5_000L)
        return t
    }

    private fun sent(): List<String> = fake.sent.map { it.second }
    private suspend fun row(key: String) = db.dao().outboxMessage("reply:$key")
    private suspend fun step(): String? = db.dao().conversation(chat)?.step

    private suspend fun deliver(key: String, body: String, adapter: MessagingAdapter = fake): SendResult? {
        val at = next()
        return processor(now = { at }, adapter = adapter).process(batch(chat, event(key, body, at)))
    }

    private fun answering(result: SendResult) = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String) = result
    }

    /** "1" chega, a resposta é decidida e a notificação some antes do envio: a linha fica na fila. */
    private suspend fun dismissedDuringThePause(key: String, body: String) {
        val at = next()
        var snapshotValid = true
        assertNull(
            OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { at },
                snapshotCurrent = { snapshotValid },
                notificationDismissed = { !snapshotValid },
                replyPacing = ReplyPacing { snapshotValid = false },
                conversationEngine = rideRoomEngine(),
            ).process(batch(chat, event(key, body, at))),
        )
    }

    private suspend fun assertTheQueuedSummaryGoesOutAndTheNumberConfirmsNothing(key: String) {
        fake.sent.clear()
        assertEquals(SendResult.Sent, deliver("b2", "1"))
        assertEquals("uma mensagem só: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("onfira a corrida"))
        assertEquals("SENT", row(key)?.state)
        assertNull("o 1 não vira outra resposta", row("b2"))
        assertEquals("REVIEW", step())
        assertEquals("nada gravado sem a pessoa ver o resumo", 0, allRides().size)

        assertEquals(SendResult.Sent, deliver("b3", "1"))
        assertEquals(1, allRides().size)
    }

    @Test fun `screen left queued because the notification was dismissed`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        dismissedDuringThePause("b1", RIDE_IN_ONE_MESSAGE)
        assertEquals("PENDING", row("b1")?.state)
        assertEquals(0, row("b1")?.attempts)
        assertTheQueuedSummaryGoesOutAndTheNumberConfirmsNothing("b1")
    }

    @Test fun `screen left queued because there was no reply action`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        assertTrue(deliver("b1", RIDE_IN_ONE_MESSAGE, answering(SendResult.Unavailable("sem ação de resposta"))) is SendResult.Unavailable)
        assertEquals("PENDING", row("b1")?.state)
        assertEquals(1, row("b1")?.attempts)
        assertTheQueuedSummaryGoesOutAndTheNumberConfirmsNothing("b1")
    }

    private suspend fun assertLostSummaryIsShownAgain(expectedState: String) {
        assertEquals(expectedState, row("b1")?.state)
        fake.sent.clear()
        assertEquals(SendResult.Sent, deliver("b2", "1"))
        assertEquals("uma mensagem só: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("onfira a corrida"))
        assertEquals("REVIEW", step())
        assertEquals("nada gravado sem a pessoa ver o resumo", 0, allRides().size)
        assertEquals(SendResult.Sent, deliver("b3", "1"))
        assertEquals(1, allRides().size)
    }

    @Test fun `screen that failed to send is shown again`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        deliver("b1", RIDE_IN_ONE_MESSAGE, answering(SendResult.Failed("falhou")))
        assertLostSummaryIsShownAgain("FAILED")
    }

    @Test fun `screen cancelled by the hourly quota is shown again`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        deliver("b1", RIDE_IN_ONE_MESSAGE, answering(SendResult.Unavailable(MessagingSettings.HOURLY_LIMIT_DIAGNOSTIC)))
        assertLostSummaryIsShownAgain("CANCELLED")
    }

    @Test fun `screen cancelled by a short robot pause is shown again`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val at = next()
            OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { at },
                settings = settings,
                replyPacing = ReplyPacing { settings.paused = true },
                conversationEngine = rideRoomEngine(),
            ).process(batch(chat, event("b1", RIDE_IN_ONE_MESSAGE, at)))
        } finally {
            settings.paused = false
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
        assertLostSummaryIsShownAgain("CANCELLED")
    }

    @Test fun `erase data with the question not delivered never erases`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        deliver("b1", "APAGAR", answering(SendResult.Failed("falhou")))
        fake.sent.clear()
        deliver("b2", "1")
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("apagar meus dados"))
        assertNull(db.dao().client("client")?.anonymizedAt)
        deliver("b3", "1")
        assertNotNull("agora que ele viu a pergunta, o 1 apaga", db.dao().client("client")?.anonymizedAt)
    }

    @Test fun `a send that keeps failing gives one attempt per message and never chooses`() = runBlocking<Unit> {
        deliver("b0", "Oi")
        val failing = answering(SendResult.Failed("falhou"))
        deliver("b1", RIDE_IN_ONE_MESSAGE, failing)
        val rows = db.dao().outboxMessages().size
        deliver("b2", "1", failing)
        assertEquals(rows + 1, db.dao().outboxMessages().size)
        assertEquals("o 1 sobre o resumo que não saiu não confirma", "REVIEW", step())
        deliver("b3", "1", failing)
        assertEquals(rows + 2, db.dao().outboxMessages().size)
        assertEquals("REVIEW", step())
        assertEquals("nada gravado sem a pessoa ver o resumo", 0, allRides().size)
    }

    private suspend fun greetingAndAudioTogether(adapter: MessagingAdapter) {
        val at = next()
        processor(now = { at + 1L }, adapter = adapter).process(
            batch(chat, event("g1", "oi", at), event("g2", "Mensagem de voz", at + 1L, mediaKind = MediaKind.AUDIO)),
        )
    }

    @Test fun `greeting and audio in one batch - the next number chooses`() = runBlocking<Unit> {
        fake.sent.clear()
        greetingAndAudioTogether(fake)
        assertEquals("só a resposta do áudio sai: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Pedir"))
        deliver("g3", "1")
        assertEquals("ASK_PICKUP", step())
    }

    @Test fun `greeting and audio in one batch whose reply fails - the number does not choose`() = runBlocking<Unit> {
        greetingAndAudioTogether(answering(SendResult.Failed("falhou")))
        fake.sent.clear()
        deliver("g3", "1")
        assertEquals("MENU", step())
        assertTrue(sent().single(), sent().single().contains("Pedir uma moto"))
    }

    @Test fun `a whole ride on the normal path keeps one message per client message`() = runBlocking<Unit> {
        fake.sent.clear()
        say(chat, *untilReview)
        say(chat, "1")
        assertEquals(untilReview.size + 1, sent().size)
        assertEquals("START", step())
        assertEquals(1, allRides().size)
    }
}
