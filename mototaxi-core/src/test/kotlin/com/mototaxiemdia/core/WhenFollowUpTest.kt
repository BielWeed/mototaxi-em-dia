package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Dia e hora ditos em outra mensagem, junto do nome ou por extenso. Só nomes e endereços inventados. */
class WhenFollowUpTest {
    private val talk = RideTalk()
    private val zone = ZoneId.of("America/Sao_Paulo")
    /** Quarta-feira, 14:00. */
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", zoneId = zone.id, normalPriceCents = 900)
    private val places = listOf(Place("centro", "Centro", 800), Place("hospital", "Hospital", 1000), Place("bar", "Bar Sete da Noite", 1000))
    private val ctx = TalkContext(settings, (1..7).map { DayHours(it, true, 0, 1440) }, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    /** Conversa inteira; o nome salvo no caminho vale nas mensagens seguintes. */
    private fun talk(passenger: String, vararg said: String): TalkTurn {
        var c = ctx.copy(passenger = ctx.passenger.copy(name = passenger))
        var turn = TalkTurn(TalkState(), null)
        said.forEach { text ->
            turn = talk.handle(turn.state, TalkInput(text), c)
            turn.effects.filterIsInstance<TalkEffect.SaveName>().forEach { c = c.copy(passenger = c.passenger.copy(name = it.name)) }
        }
        return turn
    }
    private fun say(vararg said: String) = talk("Ana", *said)
    private fun TalkTurn.at() = state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone).let { z -> "%d %d:%02d".format(java.util.Locale.ROOT, z.dayOfMonth, z.hour, z.minute) } }
    private fun TalkTurn.saved() = effects.filterIsInstance<TalkEffect.SaveName>().singleOrNull()?.name
    private val dated = arrayOf("quero uma moto amanhã às 8h", "centro", "hospital")
    private val order = arrayOf("quero uma moto", "centro", "hospital")

    @Test
    fun `perguntar se e para agora nao apaga a data nem a duvida`() {
        listOf("é pra agora?", "agora?", "já?", "é agora ?", "pra agora mesmo?", "Mas é pra agora??").forEach {
            val turn = say(*dated, it)
            assertEquals(it, "31 8:00" to null, turn.at() to openWhen(turn.state.draft))
            assertEquals(it, TalkStep.REVIEW, turn.state.step)
            assertEquals(it, "de noite", openWhen(say("quero uma moto", "centro", "hospital, de noite", it).state.draft))
        }
        assertEquals(null to null, say(*dated, "é pra agora").let { it.at() to openWhen(it.state.draft) })
        listOf("pode vir agora?", "quero uma moto agora?").forEach {
            assertTrue(it, say(*dated, it).let { t -> t.at() != null || openWhen(t.state.draft) != null })
        }
    }

    @Test
    fun `so a hora depois da data marcada fica no dia marcado`() {
        mapOf("às 18h" to "31 18:00", "10h" to "31 10:00", "pode ser 9:30" to "31 9:30", "às 8 da noite" to "31 20:00", "hoje às 18h" to "30 18:00", "sexta às 9h" to "1 9:00").forEach { (said, at) ->
            val turn = say(*dated, said)
            assertEquals(said, at to null, turn.at() to openWhen(turn.state.draft))
            assertEquals(said, 1000L, turn.state.shownPriceCents)
        }
        assertEquals("31 18:00", say("quero uma moto amanhã às 8h", "às 18h").at())
        assertEquals("31 18:00", say("quero uma moto amanhã às 8h", "centro", "hospital às 18h").at())
        // Na pergunta do endereço a hora sozinha troca a hora, e a pergunta volta sem contar como erro.
        val asked = say("quero uma moto amanhã às 8h", "às 18h")
        assertEquals(listOf(TalkStep.ASK_PICKUP, 0, null), listOf(asked.state.step, asked.state.misses, openWhen(asked.state.draft)))
        assertEquals("30 18:00", say(*order, "às 18h").at())
    }

    @Test
    fun `hoje dito de outro jeito nao cai no dia marcado`() {
        listOf("essa noite às 20h" to "30 20:00", "esta tarde às 16h" to "30 16:00", "logo mais às 20h" to "30 20:00", "já já às 15h" to "30 15:00").forEach { (said, at) ->
            assertEquals(said, at, say(*dated, said).at())
        }
        listOf("mais tarde às 18h", "no outro dia às 18h", "nesse dia às 18h").forEach {
            val turn = say(*dated, it)
            assertTrue("$it: ${turn.reply}", turn.state.step == TalkStep.ASK_WHEN || turn.state.shownPriceCents == null)
        }
    }

    @Test
    fun `hora em duvida com a data marcada tira o valor`() = listOf("às 9", "quinze pras nove", "meia noite", "preciso chegar às 15h", "às 9h não").forEach {
        val turn = say(*dated, it)
        // Ou o robô pergunta o dia e a hora, ou o resumo sai com a dúvida e sem valor.
        assertTrue("$it: ${turn.reply}", turn.state.step == TalkStep.ASK_WHEN || (openWhen(turn.state.draft) != null && turn.state.shownPriceCents == null))
    }

    @Test
    fun `o dia dito junto do nome nao se perde`() {
        mapOf("Ana, é pra amanhã" to "Ana", "Ana, pra amanhã" to "Ana", "é pra amanhã, Ana Lima" to "Ana Lima", "me chamo João e é pra sábado" to "João", "Gilmar no sabado" to "Gilmar", "Ana sexta de manhã" to "Ana", "Ana sábado" to "Ana", "Rita, pode ser amanhã?" to "Rita").forEach { (said, name) ->
            val turn = talk("", "quero uma moto", said)
            assertEquals(said, name, turn.saved())
            assertTrue("$said: ${turn.state.draft}", openWhen(turn.state.draft) != null)
            assertNull(said, talk("", "quero uma moto", said, "centro", "hospital").state.shownPriceCents)
        }
        mapOf("Ana, é pra amanhã às 8h" to "31 8:00", "Ana, hoje às 18h por favor" to "30 18:00", "amanhã às oito da noite, Ana" to "31 20:00").forEach { (said, at) ->
            val turn = talk("", "quero uma moto", said)
            assertEquals(said, listOf("Ana", at, null), listOf(turn.saved(), turn.at(), openWhen(turn.state.draft)))
        }
    }

    @Test
    fun `so o dia na pergunta do nome pergunta o nome de novo e guarda o dia`() = listOf("é pra amanhã", "amanhã às 8h").forEach {
        val turn = talk("", "quero uma moto", it)
        assertEquals(it, TalkStep.ASK_NAME to null, turn.state.step to turn.saved())
        assertTrue(it, openWhen(turn.state.draft) != null || turn.at() != null)
    }

    @Test
    fun `nome comum e sobrenome de dia da semana continuam nome`() = listOf("Ana", "Sebastião Domingo", "Maria das Dores", "João Batista", "Ana Noite", "Seu Domingo").forEach {
        val turn = talk("", "quero uma moto", it)
        assertEquals(it, it to null, turn.saved() to openWhen(turn.state.draft))
        assertNull(it, turn.at())
    }

    @Test
    fun `hora por extenso e hora com e`() {
        mapOf(
            "sexta-feira 14 e 30" to "1 14:30", "amanhã às vinte horas" to "31 20:00", "às vinte horas" to "30 20:00", "dezoito horas" to "30 18:00", "amanhã dezoito e cinco" to "31 18:05",
            "sábado nove e dez da manhã" to "2 9:10", "amanhã às dezenove e quarenta e cinco" to "31 19:45", "amanhã às vinte e duas horas" to "31 22:00", "hoje oito da noite" to "30 20:00",
            "amanhã às duas da tarde" to "31 14:00", "hoje às 14 e 30" to "30 14:30", "às quinze e trinta" to "30 15:30", "dezenove e trinta" to "30 19:30",
        ).forEach { (said, at) ->
            val turn = say(*order, said)
            assertEquals("$said: ${turn.reply}", at to null, turn.at() to openWhen(turn.state.draft))
            assertEquals(said, 1000L, turn.state.shownPriceCents)
        }
        assertEquals("oito da noite", openWhen(say("quero uma moto", "centro", "hospital, sábado ou oito da noite").state.draft)?.substringAfter("ou "))
    }

    @Test
    fun `numero por extenso que nao e hora continua igual`() {
        listOf("hospital, as duas motos", "hospital, troco pra vinte", "hospital, são vinte reais?", "rua vinte e oito de setembro", "rua sete, casa nove", "15 e 50 tá caro", "15 e 30 rua b", "hospital, as duas", "Bar Sete da Noite").forEach {
            val turn = say("quero uma moto", "centro", it)
            assertEquals(it, null to null, turn.at() to openWhen(turn.state.draft))
        }
        assertNull(say("quero uma moto", "centro", "rua nove de noite").at())
        assertTrue(openWhen(say(*order, "às vinte e cinco").state.draft) != null)
        assertTrue(openWhen(say("quero uma moto amanhã às seis e quinze").state.draft) != null)
    }

    @Test
    fun `a hora por extenso sai inteira do endereco`() {
        val before = say("quero uma moto", "centro", "às dezoito rua b 20, santa rita")
        assertEquals("30 18:00" to "Rua B, 20, Santa Rita", before.at() to before.state.draft.dropoff)
        val turn = say("quero uma moto", "centro", "rua das flores 80 amanhã às vinte e duas horas")
        assertEquals("31 22:00" to "Rua das Flores, 80", turn.at() to turn.state.draft.dropoff)
    }
}
