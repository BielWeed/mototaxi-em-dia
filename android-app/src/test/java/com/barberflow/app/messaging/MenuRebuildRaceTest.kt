package com.barberflow.app.messaging

import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Corridas de tela e rajada no processador de verdade do mototáxi: uma escolha digitada antes de a tela correspondente
 * sair (resumo, confirmação de cancelamento, confirmação de apagamento, menu de edição ou aviso de base fechada) nunca
 * grava, cancela, apaga nem escolhe às cegas; digitação adiantada em passos abertos continua funcionando.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MenuRebuildRaceTest : OwnerNoticeHarness() {
    private var t: Long = clock + 60_000L

    private fun proc(
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = fake,
        enabled = { true },
        now = { t },
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = rideRoomEngine(),
        onOwnerNotice = { notice ->
            delivered++
            OwnerNoticeDelivery.deliver(context, db, notice)
        },
    )

    private fun sent(): List<String> = fake.sent.map { it.second }

    private suspend fun clientSays(id: String, body: String) {
        t += 5_000L
        proc().process(batch(chat, event(id, body, t)))
    }

    /** Dois balões no mesmo lote (rajada): o segundo chega antes do envio da resposta do primeiro. */
    private suspend fun clientBursts(firstId: String, first: String, secondId: String, second: String) {
        t += 5_000L
        proc().process(batch(chat, event(firstId, first, t - 1), event(secondId, second, t)))
    }

    private suspend fun stored(chatId: String = chat) = requireNotNull(RoomTalkStore(db).load(chatId))
    private suspend fun state(chatId: String = chat) = stored(chatId).state

    private suspend fun toDropoffStep(prefix: String) {
        clientSays("${prefix}1", "oi")
        clientSays("${prefix}2", "1")
        clientSays("${prefix}3", "Rua Goiás, 120, Centro")
        assertEquals(TalkStep.ASK_DROPOFF, state().step)
    }

    private suspend fun toReviewStep(prefix: String) {
        toDropoffStep(prefix)
        clientSays("${prefix}4", "Rodoviária")
        assertEquals(TalkStep.REVIEW, state().step)
    }

    @Test
    fun `if review never reaches the passenger the next 1 reprints it instead of creating a ride, and nothing stays stuck`() = runBlocking<Unit> {
        toDropoffStep("pn")

        var snapshotValid = true
        t += 5_000L
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, event("pn-drop", "Rodoviária", t))),
        )
        assertEquals(TalkStep.REVIEW, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pn-drop")?.state)
        assertEquals("o resumo é a tela que ainda não saiu", "reply:pn-drop", stored().screenOutboxId)
        // A notificação sumiu e a resposta nunca vai sair: a linha é cancelada.
        db.dao().cancelOutboxById("reply:pn-drop")

        val before = sent().size
        clientSays("pn-try1", "1")
        assertEquals(TalkStep.REVIEW, state().step)
        assertTrue("o 1 não grava corrida com o resumo não entregue", allRides().isEmpty())
        assertEquals("o resumo é reenviado em vez de o número ficar mudo", before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("confira a corrida", ignoreCase = true))
        assertEquals("a tela do passo agora é a que acabou de sair", "reply:pn-try1", stored().screenOutboxId)

        clientSays("pn-confirm", "1")
        assertEquals("depois de ver o resumo, o 1 grava a corrida", TalkStep.START, state().step)
        assertEquals(1, allRides().size)
    }

    @Test
    fun `voltar - returns to review from edit menu without leaving a held screen behind`() = runBlocking<Unit> {
        toReviewStep("vb")
        clientSays("vb-edit", "2")
        assertEquals(TalkStep.EDIT_MENU, state().step)

        clientSays("vb-back", "voltar")
        assertEquals(TalkStep.REVIEW, state().step)
        assertEquals("voltar não deixa tela presa: a tela do passo saiu", "SENT", db.dao().outboxMessage(requireNotNull(stored().screenOutboxId))?.state)
        assertTrue(sent().last(), sent().last().contains("confira a corrida", ignoreCase = true))

        clientSays("vb-confirm", "1")
        assertEquals(TalkStep.START, state().step)
        assertEquals(1, allRides().size)
    }

    @Test
    fun `burst dropoff then 1 never places ride before review is sent`() = runBlocking<Unit> {
        toDropoffStep("pr")

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evDrop = event("pr-drop", "Rodoviária", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evDrop)),
        )
        assertEquals(TalkStep.REVIEW, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pr-drop")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evConfirm = event("pr-confirm", "1", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evDrop, evConfirm)),
        )
        assertTrue("nenhuma corrida gravada antes do resumo sair", allRides().isEmpty())
        assertEquals(TalkStep.REVIEW, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pr-drop")?.state)
        assertNull(db.dao().outboxMessage("reply:pr-confirm"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evDrop, evConfirm)))
        assertTrue("ainda nenhuma corrida gravada", allRides().isEmpty())
        assertEquals(TalkStep.REVIEW, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:pr-drop")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("confira a corrida", ignoreCase = true))

        clientSays("pr-after", "1")
        assertEquals(TalkStep.START, state().step)
        assertEquals(1, allRides().size)
    }

    @Test
    fun `burst 1 after unsent apagar confirmation never erases the passenger`() = runBlocking<Unit> {
        clientSays("ap1", "oi")
        assertEquals(TalkStep.MENU, state().step)

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evApagar = event("ap2", "APAGAR", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evApagar)),
        )
        assertEquals(TalkStep.ERASE_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ap2")?.state)
        assertNull(db.dao().client("client")?.anonymizedAt)
        assertEquals(before, sent().size)

        t += 500L
        val evConfirm = event("ap3", "1", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evApagar, evConfirm)),
        )
        assertNull("rajada antes da pergunta sair não pode apagar dados", db.dao().client("client")?.anonymizedAt)
        assertEquals(TalkStep.ERASE_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ap2")?.state)
        assertNull(db.dao().outboxMessage("reply:ap3"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evApagar, evConfirm)))
        assertNull(db.dao().client("client")?.anonymizedAt)
        assertEquals(TalkStep.ERASE_CONFIRM, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:ap2")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Apagar seus dados?"))

        clientSays("ap4", "1")
        assertNotNull(db.dao().client("client")?.anonymizedAt)
        assertTrue(sent().last(), sent().last().contains("Seus dados foram apagados"))
    }

    @Test
    fun `burst 1 after unsent cancel confirmation never cancels the open ride`() = runBlocking<Unit> {
        toReviewStep("cc")
        clientSays("cc-go", "1")
        assertEquals(1, allRides().size)
        assertEquals(RideStatus.WAITING.name, allRides().single().status)

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evCancel = event("cc-ask", "cancelar", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evCancel)),
        )
        assertEquals(TalkStep.CANCEL_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:cc-ask")?.state)
        assertEquals(RideStatus.WAITING.name, allRides().single().status)

        t += 500L
        val evYes = event("cc-yes", "1", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evCancel, evYes)),
        )
        assertEquals("rajada antes da pergunta sair não pode cancelar a corrida", RideStatus.WAITING.name, allRides().single().status)
        assertEquals(TalkStep.CANCEL_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:cc-ask")?.state)
        assertNull(db.dao().outboxMessage("reply:cc-yes"))

        assertEquals(SendResult.Sent, proc().process(batch(chat, evCancel, evYes)))
        assertEquals(RideStatus.WAITING.name, allRides().single().status)
        assertEquals(TalkStep.CANCEL_CONFIRM, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:cc-ask")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Cancelar a corrida"))

        clientSays("cc-confirm", "1")
        assertEquals(RideStatus.CANCELLED.name, allRides().single().status)
    }

    @Test
    fun `burst after closed-base notice keeps the pending notice instead of replacing it`() = runBlocking<Unit> {
        db.base().saveHours((1..7).map { BaseHoursEntity(it, open = false, openMinute = 0, closeMinute = 0) })
        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evClosed = event("st1", "oi", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evClosed)),
        )
        assertEquals(TalkStep.CLOSED_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:st1")?.state)

        t += 500L
        val evExtra = event("st2", "estão abertos?", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evClosed, evExtra)),
        )
        assertEquals(TalkStep.CLOSED_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:st1")?.state)
        assertNull(db.dao().outboxMessage("reply:st2"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evClosed, evExtra)))
        assertEquals("SENT", db.dao().outboxMessage("reply:st1")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("fechada agora"))
    }

    @Test
    fun `thanks right after the erase confirmation never replaces Seus dados foram apagados with the menu`() = runBlocking<Unit> {
        // APAGAR (LGPD) confirmado com "1" e um "obrigado" no mesmo lote: o passageiro PRECISA ler que os dados foram apagados.
        t += 5_000L
        assertEquals(SendResult.Sent, proc().process(batch(otherChat, event("st3", "APAGAR", t))))
        val beforeErase = sent().size
        t += 5_000L
        assertEquals(
            SendResult.Sent,
            proc().process(batch(otherChat, event("st4", "1", t - 1), event("st5", "obrigado", t))),
        )
        assertEquals(beforeErase + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Seus dados foram apagados"))
        assertFalse(sent().last(), sent().last().contains("Do que você precisa?"))
        assertEquals("SENT", db.dao().outboxMessage("reply:st4")?.state)
        assertNull("o 'obrigado' do mesmo lote não gera resposta própria", db.dao().outboxMessage("reply:st5"))
        assertNotNull(db.dao().client("client2")?.anonymizedAt)

        // Controle: depois que a confirmação do apagamento SAIU, o próximo "oi" volta a abrir o menu normalmente.
        t += 5_000L
        assertEquals(SendResult.Sent, proc().process(batch(otherChat, event("st6", "oi", t))))
        assertTrue(sent().last(), sent().last().contains("Do que você precisa?"))
        assertEquals(TalkStep.MENU, state(otherChat).step)
    }

    @Test
    fun `burst 2 after edit choice on review never picks from the reopened edit menu`() = runBlocking<Unit> {
        toReviewStep("ed")

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evEdit = event("ed-2", "2", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evEdit)),
        )
        assertEquals(TalkStep.EDIT_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ed-2")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evPick = event("ed-pick", "2", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evEdit, evPick)),
        )
        assertEquals(TalkStep.EDIT_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ed-2")?.state)
        assertNull(db.dao().outboxMessage("reply:ed-pick"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evEdit, evPick)))
        assertEquals(TalkStep.EDIT_MENU, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:ed-2")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("O que você quer mudar?"))

        clientSays("ed-after", "2")
        assertEquals(TalkStep.ASK_DROPOFF, state().step)
    }

    @Test
    fun `nothing changed in the base - typed-ahead in the same burst still works`() = runBlocking<Unit> {
        clientSays("ta1", "oi")
        assertEquals(TalkStep.MENU, state().step)

        clientBursts("ta2", "1", "ta3", "Rua Goiás, 120, Centro")

        assertEquals(TalkStep.ASK_DROPOFF, state().step)
        assertEquals("Rua Goiás, 120, Centro", state().draft.pickup)
        assertEquals("centro", state().draft.pickupPlaceId)
    }
}
