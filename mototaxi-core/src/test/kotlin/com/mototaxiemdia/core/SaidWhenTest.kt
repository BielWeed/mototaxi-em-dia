package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Quem falou de dia ou hora nunca fica com a corrida gravada para agora. */
class SaidWhenTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(Place("centro", "Centro", 800), Place("santa-rita", "Santa Rita", 1000), Place("boa-vista", "Boa Vista", 1500), Place("hospital", "Hospital", 1000))
    private val zone = ZoneId.of(settings.zoneId)
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }
    private fun at(turn: TalkTurn) = turn.state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone).let { z -> "${z.dayOfMonth} ${z.hour}:${z.minute}" } }

    @Test
    fun `so a data no lugar do endereco fica anotada e a pergunta volta`() {
        val first = say("quero uma moto", "amanhã às 23h")
        assertEquals(first.reply, TalkStep.ASK_PICKUP to "31 23:0", first.state.step to at(first))
        assertTrue(first.reply, "Anotei:" in first.reply!! && "Onde a moto te busca?" in first.reply!!)
        assertEquals("30 16:30", at(say("quero uma moto", "16:30")))
        assertEquals("30 23:0", at(say("quero uma moto", "23h")))
        val done = say("quero uma moto", "amanhã às 23h", "centro", "hospital", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertTrue(done.draft.scheduledAt != null)
        assertEquals("Centro" to "Hospital", done.draft.pickup to done.draft.dropoff)
        listOf(
            arrayOf("quero uma moto", "centro") to TalkStep.ASK_DROPOFF, arrayOf("quero uma moto", "rua e 7") to TalkStep.ASK_PICKUP_AREA,
            arrayOf("quero uma moto", "centro", "rua f 9") to TalkStep.ASK_DROPOFF_AREA,
        ).forEach { (before, step) ->
            val turn = say(*before, "amanhã 8 da manhã")
            assertEquals("$step: ${turn.reply}", step to "31 8:0", turn.state.step to at(turn))
            val old = say(*before).state.draft
            assertEquals("$step", old.pickup to old.dropoff, turn.state.draft.pickup to turn.state.draft.dropoff)
        }
    }

    @Test
    fun `dia sem hora pergunta a hora uma vez e junta as duas respostas`() {
        listOf("amanhã", "amnh cedo", "sete e dez da noite", "sexta", "dia 5", "hoje à noite", "segunda feira").forEach {
            val turn = say("quero uma moto", it)
            assertEquals("$it: ${turn.reply}", TalkStep.ASK_WHEN, turn.state.step)
            val next = say("quero uma moto", it, "amanhã às 9h", "centro", "hospital")
            assertEquals("$it: ${next.reply}", Triple(TalkStep.REVIEW, "31 9:0", 1000L), Triple(next.state.step, at(next), next.state.shownPriceCents))
        }
        // "23h" responde à pergunta sobre amanhã, e não sobre hoje.
        listOf("23h", "às 23h", "pode ser 23h").forEach { assertEquals(it, TalkStep.ASK_PICKUP to "31 23:0", say("quero uma moto", "amanhã", it).let { t -> t.state.step to at(t) }) }
        val area = say("quero uma moto", "centro", "rua f 9", "amanhã", "agora")
        assertEquals(area.reply, TalkStep.ASK_DROPOFF_AREA to null, area.state.step to at(area))
    }

    @Test
    fun `sem hora clara na resposta passa para a atendente e nada sai para agora`() {
        listOf("não sei", "só um minuto", "ok", "centro", "mais tarde", "8h ou 9h", "amanhã").forEach {
            val turn = say("quero uma moto", "centro", "amanhã", it)
            assertEquals("$it: ${turn.reply}", TalkStep.HANDOFF, turn.state.step)
            assertTrue("$it: ${turn.effects}", turn.effects.any { e -> e is TalkEffect.CallAttendant })
            assertTrue("$it: ${turn.state.draft.said}", turn.state.draft.said.lines().containsAll(listOf("amanhã", it)))
        }
        // "Voltar" não abre caminho para a corrida sair agora.
        val back = say("quero uma moto", "centro", "rua f 9", "amanhã", "voltar", "1")
        assertTrue(back.reply, back.effects.none { it is TalkEffect.CreateRides })
    }

    @Test
    fun `almoco feira e minuto nao sao data`() {
        val parcel = say("quero mandar uma encomenda", "almoço", "centro", "hospital", "maria", "1", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertEquals("Almoço", parcel.draft.parcelWhat)
        assertEquals(1000L, parcel.priceCents)
        listOf("só um minuto", "2 minutos", "hoje", "na hora").forEach {
            assertEquals(it, 1, say("quero uma moto", "centro", "hospital", it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().size)
        }
        listOf("feira", "na feira", "pra feira", "almoço", "minuto", "hoje", "pra hoje").forEach { assertTrue(it, say("quero uma moto", "centro", it).state.step != TalkStep.ASK_WHEN) }
    }

    @Test
    fun `rua com nome de data e cumprimento continuam como eram`() {
        assertEquals("15 de Novembro, 230", say("quero uma moto", "15 de novembro 230").state.draft.pickup)
        assertEquals(TalkStep.ASK_PICKUP to null, say("quero uma moto", "boa tarde").let { it.state.step to it.state.draft.scheduledAt })
        assertEquals(TalkStep.REVIEW, say("quero uma moto", "centro", "hospital").state.step)
    }
}
