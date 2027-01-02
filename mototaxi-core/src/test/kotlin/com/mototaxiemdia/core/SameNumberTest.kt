package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** No resumo e na ida e volta, 3 é sempre o dia e a hora, e 4 é sempre desistir: quem responde sem reler a lista não perde o pedido. */
class SameNumberTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(Place("centro", "Centro", 800), Place("hospital", "Hospital", 1000))
    private val zone = ZoneId.of(settings.zoneId)
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }
    private fun day(turn: TalkTurn) = turn.state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone) }?.let { "${it.dayOfMonth} ${it.hour}h" }

    private val summaries = listOf(
        listOf("quero uma moto", "centro", "hospital"),
        listOf("quero uma moto", "centro", "hospital", "minha mãe vai comigo"),
        listOf("quero uma moto", "centro", "fazenda do zé"),
        listOf("quero uma moto amanhã às 8h", "centro", "hospital"),
        listOf("quero uma moto amanhã às 8h", "centro", "hospital", "minha mãe vai comigo"),
    )

    @Test
    fun `no resumo o 3 pergunta o dia e a hora e o 4 desiste, com ou sem valor e com ou sem data`() = summaries.forEach { said ->
        val summary = say(*said.toTypedArray())
        assertEquals("$said: ${summary.reply}", TalkStep.REVIEW, summary.state.step)
        assertEquals("$said", TalkStep.ASK_WHEN, say(*said.toTypedArray(), "3").state.step)
        assertEquals("$said", TalkState(), say(*said.toTypedArray(), "4").state)
        assertEquals("$said", TalkState(), say(*said.toTypedArray(), "desistir").state)
    }

    @Test
    fun `a data marcada pelo 3 volta ao resumo com os mesmos enderecos`() = summaries.forEach { said ->
        val before = say(*said.toTypedArray()).state
        val after = say(*said.toTypedArray(), "3", "sexta às 9h")
        assertEquals("$said: ${after.reply}", Triple(TalkStep.REVIEW, "1 9h", before.draft.dropoff), Triple(after.state.step, day(after), after.state.draft.dropoff))
        assertEquals("$said", before.shownPriceCents, after.state.shownPriceCents)
    }

    @Test
    fun `na ida e volta o 3 pergunta o dia e a hora e nao perde a volta`() {
        val said = arrayOf("quero uma moto", "centro", "hospital, espera 5 min e volta")
        assertEquals(TalkStep.ROUND_TRIP, say(*said).state.step)
        assertEquals(TalkStep.ASK_WHEN, say(*said, "3").state.step)
        assertEquals(TalkState(), say(*said, "4").state)
        val after = say(*said, "3", "amanhã às 8h")
        assertEquals(after.reply, Triple(TalkStep.REVIEW, "31 8h", true), Triple(after.state.step, day(after), after.state.draft.roundTrip))
        assertEquals(null, after.state.shownPriceCents)
    }

    @Test
    fun `frase com data no resumo sem valor continua marcando direto`() {
        val turn = say("quero uma moto", "centro", "fazenda do zé", "quero marcar pra amanhã às 8h")
        assertEquals(turn.reply, TalkStep.REVIEW to "31 8h", turn.state.step to day(turn))
        assertTrue("fazenda" in turn.state.draft.dropoff.lowercase())
    }
}
