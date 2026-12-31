package com.barberflow.app.messaging

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O "sim" escrito grava corrida só quando responde ao resumo, pelo processador de verdade: "ok" que agradece outra mensagem,
 * ou digitado antes de o resumo sair, mostra o resumo de novo (0.4.56).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClearYesProcessorTest : OwnerNoticeHarness() {
    private var t = 0L
    private var seq = 0

    private fun next(): Long {
        t = (if (t == 0L) clock + 600_000L else t + 5_000L)
        return t
    }

    private suspend fun say(body: String, kind: MediaKind = MediaKind.TEXT) {
        val at = next()
        // A resposta sai 2 s depois de a mensagem chegar.
        processor(now = { at + 2_000L }).process(batch(chat, event("y${++seq}", body, at, mediaKind = kind)))
    }

    private suspend fun step(): String? = db.dao().conversation(chat)?.step
    private suspend fun orders(): Int = db.rides().all().size
    private fun last(): String = fake.sent.last().second

    private suspend fun toReview() {
        say(RIDE_IN_ONE_MESSAGE)
        assertEquals("REVIEW", step())
    }

    @Test
    fun `ok right after the summary creates the ride`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        say("ok")
        assertEquals(1, orders())
    }

    /** [other] acontece com o resumo na tela: o "ok" seguinte só mostra o resumo de novo, e o próximo confirma. */
    private fun okAfter(other: suspend () -> Unit) = runBlocking<Unit> {
        say("Oi")
        toReview()
        other()
        assertEquals("REVIEW", step())
        say("ok")
        assertEquals(0, orders())
        assertTrue(last(), "onfira a corrida" in last())
        say("beleza")
        assertEquals(1, orders())
    }

    @Test
    fun `ok after a request the robot did not understand`() = okAfter { say("sim, só espera um pouquinho aí moço") }

    @Test
    fun `ok after an audio`() = okAfter { say("Mensagem de voz", MediaKind.AUDIO) }

    @Test
    fun `ok after the store warned the client by hand`() =
        okAfter { ManualNotifyEcho.record(db, chat, "O motoqueiro já está indo!") }

    private fun msg(body: String, at: Long) =
        event("y${++seq}", body, at, mediaKind = if (body == audio) MediaKind.AUDIO else MediaKind.TEXT)

    private val audio = "Mensagem de voz"
    private val confirmations = listOf("ok", "1", "👍")

    /** Cada confirmação num banco novo, com o resumo na tela há um minuto. */
    private fun eachConfirmation(block: suspend (String) -> Unit) = runBlocking<Unit> {
        for (yes in confirmations) {
            db.close()
            teardownOwnerNotices()
            setupOwnerNotices()
            t = 0L
            say("Oi")
            toReview()
            t += 60_000L
            block(yes)
        }
    }

    private suspend fun nextOkConfirms(label: String) {
        assertEquals(label, "REVIEW", step())
        assertEquals("$label fechou sem a mudança", 0, orders())
        // Quem já recebeu o resumo de novo confirma de primeira, com palavra ou com número.
        if ("onfira a corrida" !in last()) say("ok")
        say(if (seq % 2 == 0) "ok" else "1")
        assertEquals(label, 1, orders())
    }

    @Test
    fun `a change and the ok in the same burst never create the ride`() {
        for (burst in listOf(
            listOf(CHANGE, "YES"), listOf("na verdade é pra Santa Rita", "YES"), listOf(audio, "YES"),
            listOf(CHANGE, "na verdade é pra Santa Rita", "YES"), listOf(CHANGE, "YES", "na verdade é pra Santa Rita"),
        )) {
            eachConfirmation { yes ->
                val events = burst.mapIndexed { i, body -> msg(if (body == "YES") yes else body, t + i * 1_000L) }
                processor(now = { t + 4_000L }).process(batch(chat, *events.toTypedArray()))
                nextOkConfirms("$burst $yes")
            }
        }
    }

    @Test
    fun `an ok after a change whose reply never went out shows the summary again`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        processor(now = { t + 1_000L }, adapter = FakeMessagingAdapter(fail = true)).process(batch(chat, change))
        assertEquals("FAILED", db.dao().outboxMessage("reply:${change.eventKey}")?.state)
        t += 10_000L
        processor(now = { t + 1_000L }).process(batch(chat, change, msg(yes, t)))
        assertTrue(last(), "onfira a corrida" in last())
        nextOkConfirms(yes)
    }

    @Test
    fun `an ok typed before the reply to the change arrives shows the summary again`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        processor(now = { t + 3_000L }).process(batch(chat, change))
        processor(now = { t + 5_000L }).process(batch(chat, change, msg(yes, t + 1_000L)))
        assertTrue(last(), "onfira a corrida" in last())
        t += 10_000L
        nextOkConfirms(yes)
    }

    /** O robô viu a mudança e não respondeu nada: não sobra linha na fila para avisar que ela ficou para trás. */
    private fun silentThen(silence: suspend () -> Unit) = eachConfirmation { yes ->
        silence()
        say(yes)
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        nextOkConfirms(yes)
    }

    @Test
    fun `a change sent while the robot was off is not confirmed over`() = silentThen {
        val at = next()
        OperationalMessageProcessor(db = db, adapter = fake, enabled = { false }, now = { at + 1_000L }, conversationEngine = rideRoomEngine())
            .process(batch(chat, msg(CHANGE, at)))
    }

    @Test
    fun `a store notice does not hide the change whose reply failed`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        processor(now = { t + 1_000L }, adapter = FakeMessagingAdapter(fail = true)).process(batch(chat, change))
        ManualNotifyEcho.record(db, chat, "O motoqueiro já está indo!")
        t += 10_000L
        processor(now = { t + 1_000L }).process(batch(chat, change, msg(yes, t)))
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        nextOkConfirms(yes)
    }

    /** Relógio da base 90 s adiantado: a hora do passageiro fica sempre antes da hora do envio, e ele não pode ficar preso no resumo. */
    @Test
    fun `a store clock running ahead never traps the client in the summary`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        t += 60_000L
        val seen = mutableListOf<OperationalEvent>()
        for (body in listOf(CHANGE, "1", "1")) {
            assertEquals(body, 0, orders())
            t += 10_000L
            seen += msg(body, t)
            processor(now = { t + 90_000L }).process(batch(chat, *seen.toTypedArray()))
        }
        assertEquals(1, orders())
    }

    /** Relógio da base adiantado e resposta por escrito: a segunda, dada depois de ler, confirma. */
    @Test
    fun `written answers also get out of the summary with the store clock ahead`() = runBlocking<Unit> {
        for (yes in listOf("ok", "sim", "confirmar")) {
            db.close()
            teardownOwnerNotices()
            setupOwnerNotices()
            t = 0L
            say("Oi")
            t += 60_000L
            val seen = mutableListOf<OperationalEvent>()
            for (body in listOf(RIDE_IN_ONE_MESSAGE, yes, yes)) {
                assertEquals("$yes: $body", 0, orders())
                t += 10_000L
                seen += msg(body, t)
                processor(now = { t + 90_000L }).process(batch(chat, *seen.toTypedArray()))
            }
            assertEquals(yes, 1, orders())
        }
    }

    /** Relógio da base adiantado, o segundo "1" escrito 5 s depois mas entregue logo que o resumo voltou: ainda não foi lido. */
    @Test
    fun `an answer delivered right after the summary came back does not confirm`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        t += 60_000L
        val seen = mutableListOf(msg(CHANGE, t))
        processor(now = { t + 90_000L }).process(batch(chat, *seen.toTypedArray()))
        seen += msg("1", t + 1_000L)
        processor(now = { t + 100_000L }).process(batch(chat, *seen.toTypedArray()))
        seen += msg("1", t + 6_000L)
        processor(now = { t + 101_000L }).process(batch(chat, *seen.toTypedArray()))
        assertEquals(0, orders())
        assertTrue(last(), "onfira a corrida" in last())
    }

    /** "2" (mudar) engolido com a resposta ao áudio ainda na fila: o "ok" seguinte não grava a corrida sem a mudança. */
    @Test
    fun `asking to change right after an audio is not confirmed over by the next ok`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        t += 60_000L
        processor(now = { t + 4_000L }).process(batch(chat, msg(audio, t), msg("2", t + 1_000L)))
        assertEquals("REVIEW", step())
        t += 20_000L
        say("ok")
        assertEquals(0, orders())
        assertTrue(last(), "onfira a corrida" in last())
    }

    /** Dois "1" escritos antes de a resposta à mudança chegar, entregues atrasados e separados: nenhum confirma. */
    @Test
    fun `late numbers written before the reply never confirm over the change`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        t += 60_000L
        val seen = mutableListOf(msg(CHANGE, t))
        processor(now = { t + 5_000L }).process(batch(chat, *seen.toTypedArray()))
        seen += msg("1", t + 1_000L)
        processor(now = { t + 6_000L }).process(batch(chat, *seen.toTypedArray()))
        // Escrito junto com os outros, mas preso na internet: chega bem depois de o resumo voltar.
        seen += msg("1", t + 2_000L)
        processor(now = { t + 15_000L }).process(batch(chat, *seen.toTypedArray()))
        assertEquals(0, orders())
        assertTrue(last(), "onfira a corrida" in last())
        t += 20_000L
        say("1")
        assertEquals(1, orders())
    }

    @Test
    fun `a change too old to answer is not confirmed over`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        t += 6 * 60_000L
        processor(now = { t + 1_000L }).process(batch(chat, change, msg(yes, t)))
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        // A mudança antiga continua na notificação: não pode prender a pessoa no resumo.
        t += 10_000L
        processor(now = { t + 1_000L }).process(batch(chat, change, msg("1", t)))
        assertEquals(yes, 1, orders())
    }

    @Test
    fun `a reaction after the confirmation does not undo it`() = eachConfirmation { yes ->
        val events = arrayOf(msg(yes, t), event("y${++seq}", "Reagiu", t + 1_000L, mediaKind = MediaKind.REACTION))
        processor(now = { t + 2_000L }).process(batch(chat, *events))
        assertEquals(yes, 1, orders())
    }

    @Test
    fun `the number after reading the reply still creates the ride`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        say(CHANGE)
        say("1")
        assertEquals(1, orders())
    }

    @Test
    fun `ok typed before the summary went out does not create the ride`() = runBlocking<Unit> {
        say("Oi")
        toReview()
        // Escrito 1 s depois do pedido, quando o resumo ainda ia sair.
        val typedAt = t + 1_000L
        processor(now = { t + 4_000L }).process(batch(chat, event("late", "ok", typedAt)))
        assertEquals(0, orders())
        assertTrue(last(), "onfira a corrida" in last())
        say("1")
        assertEquals(1, orders())
    }

    /** Entrega como o de sempre, mas a resposta leva [ms] para sair: o relógio anda enquanto ela é enviada. */
    private fun slow(ms: Long) = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult {
            baseNow += ms
            return fake.send(conversationId, body)
        }
    }

    private var baseNow = 0L

    private suspend fun baseAt(now: Long, adapter: MessagingAdapter = fake, vararg events: OperationalEvent) {
        baseNow = now
        processor(now = { baseNow }, adapter = adapter).process(batch(chat, *events))
    }

    /** A mensagem foi lida de verdade e respondida, e a resposta saiu na hora esperada: sem isto "0 corridas" não prova nada. */
    private suspend fun assertAnswered(event: OperationalEvent, leftAt: Long) {
        val row = checkNotNull(db.dao().outboxMessage("reply:${event.eventKey}")) { "sem resposta: ${event.body}" }
        assertEquals("SENT", row.state)
        assertEquals(leftAt, row.nextAttemptAt)
    }

    /**
     * Relógio da base 4 s atrasado (com mais de 5 s a entrada já recusa a mensagem). A resposta à mudança sai, no relógio da base, antes
     * da hora do "1", que foi escrito sem ter lido a tela: não grava a corrida com o destino antigo. O "1" escrito depois de ler, sim.
     */
    @Test
    fun `a store clock running behind never confirms over the change`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        baseAt(t + 50L, slow(3_950L), change)
        assertAnswered(change, t + 4_000L)
        val early = msg(yes, t + 5_000L)
        baseAt(t + 5_050L, fake, change, early)
        assertAnswered(early, t + 5_050L)
        assertEquals(yes, 0, orders())
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        baseAt(t + 15_050L, fake, change, early, msg(yes, t + 15_000L))
        assertEquals(yes, 1, orders())
    }

    /** Relógio da base adiantado e resposta demorada: o "1" escrito 5 s depois do outro, e 3 s antes de a tela voltar, não confirma. */
    @Test
    fun `an answer written before a slow summary came back does not confirm`() = eachConfirmation { yes ->
        val ahead = 90_000L
        val change = msg(CHANGE, t)
        baseAt(t + ahead, fake, change)
        assertAnswered(change, t + ahead)
        val first = msg(yes, t + 10_000L)
        baseAt(t + 10_000L + ahead, slow(8_000L), change, first)
        assertAnswered(first, t + 18_000L + ahead)
        val early = msg(yes, t + 15_000L)
        baseAt(t + 25_000L + ahead, fake, change, first, early)
        assertAnswered(early, t + 25_000L + ahead)
        assertEquals(yes, 0, orders())
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        baseAt(t + 40_000L + ahead, fake, change, first, early, msg(yes, t + 40_000L))
        assertEquals(yes, 1, orders())
    }

    /** O aplicativo fechou no meio do envio: não se sabe se a tela chegou nem a que horas. O "1" escrito logo após a mudança não confirma. */
    @Test
    fun `an answer written right after the change does not confirm when the reply may not have arrived`() = eachConfirmation { yes ->
        val change = msg(CHANGE, t)
        baseAt(t + 1_000L, fake, change)
        assertAnswered(change, t + 1_000L)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE outbox SET state='UNCERTAIN', nextAttemptAt=0 WHERE id=?", arrayOf<Any>("reply:${change.eventKey}"),
        )
        val early = msg(yes, t + 1_500L)
        baseAt(t + 20_000L, fake, change, early)
        assertAnswered(early, t + 20_000L)
        assertEquals(yes, 0, orders())
        assertTrue("$yes: ${last()}", "onfira a corrida" in last())
        baseAt(t + 40_050L, fake, change, early, msg(yes, t + 40_000L))
        assertEquals(yes, 1, orders())
    }

    private companion object {
        const val CHANGE = "espera, esqueci uma coisa"
    }
}
