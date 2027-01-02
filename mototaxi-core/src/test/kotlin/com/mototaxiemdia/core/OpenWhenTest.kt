package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** O dia e a hora ditos e não gravados nunca viram corrida para agora. Só nomes e endereços inventados. */
class OpenWhenTest {
    private val talk = RideTalk()
    private val zone = ZoneId.of("America/Sao_Paulo")
    /** Quarta-feira, 14:00. */
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", zoneId = zone.id, normalPriceCents = 900)
    private val places = listOf(Place("centro", "Centro", 800), Place("santa-rita", "Santa Rita", 1000), Place("hospital", "Hospital", 1000), Place("bar", "Bar da Noite", 1000))
    private val allDay = (1..7).map { DayHours(it, true, 0, 1440) }
    private val ctx = TalkContext(settings, allDay, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })
    private val closed = ctx.copy(hours = (1..7).map { DayHours(it, true, 15 * 60, 20 * 60) })

    private fun talk(c: TalkContext, from: TalkState, vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(from, TalkInput(said.first()), c)) { turn, text -> talk.handle(turn.state, TalkInput(text), c) }
    private fun say(vararg said: String) = talk(ctx, TalkState(), *said)
    private val order = arrayOf("quero uma moto", "centro", "hospital")
    private fun made(turn: TalkTurn) = turn.effects.filterIsInstance<TalkEffect.CreateRides>().single()
    private fun TalkTurn.day() = state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone).let { z -> "${z.dayOfMonth} ${z.hour}:${z.minute}" } }

    private fun assertOpen(turn: TalkTurn, phrase: String, c: TalkContext = ctx) {
        assertEquals("$phrase: ${turn.reply}", TalkStep.REVIEW to null, turn.state.step to turn.state.shownPriceCents)
        assertTrue("$phrase: ${turn.reply}", "📅 Você falou em \"$phrase\". Falta confirmar o dia e a hora." in turn.reply!!.lines())
        assertFalse(turn.reply!!, "Não entendi" in turn.reply!!)
        val sent = talk(c, turn.state, "1")
        val ride = made(sent)
        assertEquals("$phrase: ${sent.reply}", null to null, ride.priceCents to ride.draft.scheduledAt)
        assertTrue(originalMessageNote(ride.draft), originalMessageNote(ride.draft).startsWith("FALTA COMBINAR O DIA E A HORA: \"$phrase\""))
    }

    @Test
    fun `dia ou hora ditos dentro do endereco`() {
        assertOpen(say("quero uma moto", "centro", "hospital, de noite"), "de noite")
        assertEquals("amanhã a tarde", openWhen(say("quero uma moto", "centro amanhã a tarde").state.draft))
        assertEquals("sábado", openWhen(say("quero uma moto", "centro", "hospital no sábado").state.draft))
        assertEquals("depois do almoço", openWhen(say("quero uma moto", "centro", "hospital depois do almoço").state.draft))
    }

    @Test
    fun `com o resumo na tela`() = listOf(
        "de noite" to "de noite", "é pro fim de semana" to "fim de semana", "umas 8" to "umas 8", "é pra dia 5" to "dia 5",
        "semana que vem" to "semana que vem", "às oito" to "às oito", "sete e meia" to "sete e meia", "mais tarde" to "mais tarde",
    ).forEach { (said, phrase) ->
        val turn = say(*order, said)
        if (turn.state.step == TalkStep.REVIEW) assertOpen(turn, phrase) else assertEquals("$said: ${turn.reply}", phrase, openWhen(turn.state.draft))
    }

    @Test
    fun `hora de chegada, negacao e duas opcoes nunca viram data fechada`() = listOf(
        "preciso chegar lá às 18h", "amanhã às 8h não, quinta", "às 18h ou às 19h", "amanhã às 8h ou sexta às 9h", "não sei se é às 18h",
    ).forEach {
        assertTrue("$it: ${say(*order, it).reply}", openWhen(say(*order, it).state.draft) != null)
    }

    @Test
    fun `amanha e depois 8h nao sao somados`() {
        val turn = say("quero uma moto amanhã", "8h", "centro", "hospital")
        assertTrue(turn.reply, openWhen(turn.state.draft)?.contains("amanhã") == true && openWhen(turn.state.draft)?.contains("8h") == true)
        assertNull(turn.state.shownPriceCents)
    }

    @Test
    fun `uma mensagem so com dia e hora fecha, grava e traz o valor`() {
        listOf(arrayOf("quero uma moto amanhã às 8h", "centro", "hospital"), arrayOf(*order, "amanhã às 8h"), arrayOf("quero uma moto amanhã", "amanhã às 8h", "centro", "hospital"),
            arrayOf("quero uma moto", "centro", "hospital, de noite", "amanhã às 8h"), arrayOf(*order, "quero marcar pra amanhã às 8h"), arrayOf(*order, "3", "amanhã às 8h"),
        ).forEach {
            val turn = say(*it)
            assertEquals("${it.toList()}: ${turn.reply}", listOf(TalkStep.REVIEW, "31 8:0", 1000L, null), listOf(turn.state.step, turn.day(), turn.state.shownPriceCents, openWhen(turn.state.draft)))
            assertTrue(turn.reply, "📅 Amanhã, quinta, às 08:00" in turn.reply!!.lines())
        }
    }

    @Test
    fun `e pra agora fecha so com a mensagem inteira`() {
        listOf("é pra agora", "agora", "já", "agora mesmo").forEach {
            val turn = say("quero uma moto", "centro", "hospital, de noite", it)
            assertEquals("$it: ${turn.reply}", listOf(TalkStep.REVIEW, null, 1000L, null), listOf(turn.state.step, turn.day(), turn.state.shownPriceCents, openWhen(turn.state.draft)))
            assertFalse(turn.reply, "Você falou" in turn.reply!!)
        }
        assertOpen(say("quero uma moto", "centro", "hospital, de noite", "agora to no centro"), "de noite")
        assertOpen(say("quero uma moto amanhã às 8h", "centro", "hospital, pode mandar agora"), "agora")
    }

    private val notNow = listOf("agora sim", "já é", "e agora?", "sim já", "sim agora", "já", "pode mandar já", "agora é só esperar?")

    @Test
    fun `agora solto com a data gravada nunca apaga a data`() = notNow.forEach {
        listOf(arrayOf(*order, "amanhã às 8h", it), arrayOf("quero uma moto amanhã às 8h", it), arrayOf("quero uma moto amanhã às 8h", "centro", it)).forEach { said ->
            val turn = say(*said)
            assertEquals("${said.toList()}: ${turn.reply}", "31 8:0", turn.day())
        }
        val sent = say(*order, "amanhã às 8h", it, "1", "1").effects.filterIsInstance<TalkEffect.CreateRides>()
        assertTrue("$it: $sent", sent.all { made -> made.priceCents == null || made.draft.scheduledAt != null })
    }

    @Test
    fun `agora sim e e agora deixam o resumo com o valor`() = listOf("agora sim", "já é", "e agora?").forEach {
        val turn = say(*order, "amanhã às 8h", it)
        assertEquals("$it: ${turn.reply}", listOf("31 8:0", 1000L, null), listOf(turn.day(), turn.state.shownPriceCents, openWhen(turn.state.draft)))
    }

    @Test
    fun `agora solto com a duvida aberta nao fecha a duvida`() = (notNow - "já").forEach {
        assertEquals(it, "de noite", openWhen(say("quero uma moto", "centro", "hospital, de noite", it).state.draft)?.substringBefore(" / "))
    }

    @Test
    fun `e pra agora com todas as letras troca a data gravada, e o resumo mostra`() = listOf("é pra agora", "quero pra agora", "quero uma moto agora", "quero agora mesmo").forEach {
        val turn = say(*order, "amanhã às 8h", it)
        assertEquals("$it: ${turn.reply}", listOf(TalkStep.REVIEW, null, 1000L), listOf(turn.state.step, turn.day(), turn.state.shownPriceCents))
        assertTrue(turn.reply, "é para agora" in turn.reply!! && "08:00" !in turn.reply!!)
    }

    @Test
    fun `corrida comum continua com valor e sem aviso`() = listOf(
        arrayOf("boa noite, quero uma moto", "centro", "hospital"), arrayOf("quero uma moto pra hoje", "hoje às 18h", "centro", "hospital"), arrayOf("quero uma moto agora", "centro", "hospital"),
        arrayOf("quero uma moto", "centro", "bar da noite"), arrayOf("bom dia", "1", "centro", "hospital"), arrayOf("quero uma moto às 18h", "centro", "hospital"),
        arrayOf("quero uma moto daqui 1 hora", "centro", "hospital"), arrayOf("quero marcar uma moto", "18h", "centro", "hospital"),
    ).forEach {
        val turn = say(*it)
        assertEquals("${it.toList()}: ${turn.reply}", listOf(TalkStep.REVIEW, null), listOf(turn.state.step, openWhen(turn.state.draft)))
        assertTrue("${it.toList()}: ${turn.reply}", turn.state.shownPriceCents != null)
    }

    @Test
    fun `nome de lugar, cumprimento e comentario nao sao data`() = listOf(
        "hospital, bom domingo", "15 de novembro", "rua 13 de maio 20", "lanchonete da manhã", "rua da noite 3", "hospital, a galera foi mais cedo", "casa do seu domingos", "segunda rua depois do hospital",
        "hospital, troco pra 50", "hospital, são 2 motos", "praça 7 de setembro", "rua 8, centro", "quinta das flores",
    ).forEach { assertNull("$it", openWhen(say("quero uma moto", "centro", it).state.draft)) }

    @Test
    fun `o preco perguntado antes do pedido nao esquece o dia`() {
        val asked = say("quanto fica do centro pra santa rita amanhã?")
        assertEquals(asked.reply, "amanhã", openWhen(asked.state.draft))
        assertOpen(talk(ctx, asked.state, "1", "centro"), "amanhã")
    }

    @Test
    fun `com a base fechada o 1 manda para a atendente`() {
        val turn = talk(closed, TalkState(), "quero uma moto hoje às 16h", "centro", "hospital, de noite")
        assertOpen(turn, "de noite", closed)
    }

    @Test
    fun `pedido parado que expirou passa o dia para o seguinte, e o encerrado nao`() {
        val late = ctx.copy(timedOut = true)
        val half = say("quero uma moto", "centro", "rua b 7, de noite")
        val again = talk(ctx, talk.handle(half.state, TalkInput("quero uma moto"), late).state, "centro", "hospital")
        assertOpen(again, "de noite")
        val dated = say("quero uma moto amanhã às 8h", "centro")
        assertEquals("amanhã, quinta, às 08:00", openWhen(talk.handle(dated.state, TalkInput("quero uma moto"), late).state.draft))
        val done = say("quero uma moto", "centro", "hospital, de noite", "1")
        assertNull(openWhen(talk.handle(done.state, TalkInput("quero uma moto"), late).state.draft))
        assertNull(openWhen(talk(ctx, say("quero uma moto", "centro", "hospital, de noite", "4").state, *order).state.draft))
    }

    @Test
    fun `logo depois de confirmar, outro dia chama a atendente, e recado comum nao`() {
        val ride = Ride(id = "r1", number = 14, status = RideStatus.WAITING, groupKey = "g1", pickup = "Centro", dropoff = "Hospital", priceCents = 1000, createdAt = now)
        val open = ctx.copy(openRides = listOf(OpenRide(ride, null)))
        fun calls(text: String, c: TalkContext = open) = talk.handle(TalkState(), TalkInput(text), c).effects.any { it is TalkEffect.CallAttendant }
        listOf("é pra amanhã às 8h", "é só de noite", "amanhã viu", "às 18h").forEach { assertTrue(it, calls(it)) }
        listOf("obrigado", "to na porta", "é pra agora", "boa noite", "vou estar de blusa azul").forEach { assertFalse(it, calls(it)) }
        val at = ZonedDateTime.of(2026, 12, 31, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertFalse(calls("amanhã às 8h ta", ctx.copy(openRides = listOf(OpenRide(ride.copy(status = RideStatus.SCHEDULED, scheduledAt = at), null)))))
    }

    @Test
    fun `tela nao entregue, voltar e estado guardado mantem a duvida`() {
        val turn = say("quero uma moto", "centro", "hospital, de noite")
        val blocked = talk.handle(turn.state, TalkInput("1"), ctx.copy(screenDelivered = false))
        assertTrue(blocked.effects.none { it is TalkEffect.CreateRides } && "Você falou em \"de noite\"" in blocked.reply!!)
        assertEquals("de noite", openWhen(talk(ctx, turn.state, "2", "voltar").state.draft))
        val stored = TalkStateCodec.fromMap(TalkStateCodec.toMap(turn.state))
        assertEquals(turn.state, stored)
    }

    @Test
    fun `encomenda so abre com dia ou hora ditos`() {
        val cake = say("quero mandar um bolo da tarde", "centro", "hospital", "maria", "1")
        assertNull(cake.reply, openWhen(cake.state.draft))
        val tomorrow = say("quero mandar um bolo", "centro", "hospital", "maria", "é pra amanhã")
        assertEquals(tomorrow.reply, "amanhã", openWhen(tomorrow.state.draft))
    }
}
