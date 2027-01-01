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
        val done = say("quero uma moto", "amanhã às 23h", "centro", "hospital", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertTrue(done.draft.scheduledAt != null)
        assertEquals("Centro" to "Hospital", done.draft.pickup to done.draft.dropoff)
        listOf(
            arrayOf("quero uma moto", "centro") to TalkStep.ASK_DROPOFF, arrayOf("quero uma moto", "rua e 7") to TalkStep.ASK_PICKUP_AREA,
            arrayOf("quero uma moto", "centro", "rua f 9") to TalkStep.ASK_DROPOFF_AREA, arrayOf("quero uma moto", "centro", "rua f 9", "batuque") to TalkStep.CONFIRM_AREA,
            arrayOf("quero mandar uma encomenda", "um documento", "centro", "hospital") to TalkStep.PARCEL_RECEIVER,
        ).forEach { (before, step) ->
            val turn = say(*before, "amanhã 8 da manhã")
            assertEquals("$step: ${turn.reply}", step to "31 8:0", turn.state.step to at(turn))
            val old = say(*before).state.draft
            assertEquals("$step", listOf(old.pickup, old.dropoff, old.parcelReceiver), turn.state.draft.run { listOf(pickup, dropoff, parcelReceiver) })
        }
    }

    @Test
    fun `data que nao ficou clara vira a pergunta da hora`() {
        listOf("depois do almoço", "dia 15", "semana que vem", "08/05", "dez pras nove", "de tardinha", "segunda feira", "amanaha", "bem cedinho").forEach {
            val turn = say("quero uma moto", it)
            assertEquals("$it: ${turn.reply}", TalkStep.ASK_WHEN, turn.state.step)
            val next = say("quero uma moto", it, "amanhã às 9h", "centro", "hospital")
            assertEquals("$it: ${next.reply}", Triple(TalkStep.REVIEW, "31 9:0", 1000L), Triple(next.state.step, at(next), next.state.shownPriceCents))
        }
        val area = say("quero uma moto", "centro", "rua f 9", "depois do almoço", "agora")
        assertEquals(area.reply, TalkStep.ASK_DROPOFF_AREA, area.state.step)
    }

    @Test
    fun `data no meio de outra frase tambem nao vira corrida para agora`() {
        val asked = say("quero uma moto", "centro", "rua f 9", "batuque", "sim, manda amanhã")
        assertEquals(asked.reply, TalkStep.ASK_WHEN, asked.state.step)
        assertTrue(asked.reply, "Para quando é a corrida?" in asked.reply!!)
        val noted = say("quero uma moto", "centro", "rua f 9", "batuque", "sim, manda amanhã", "amanhã às 9h")
        assertEquals(noted.reply, TalkStep.REVIEW to "31 9:0", noted.state.step to at(noted))
        assertTrue("sim, manda amanhã" in originalMessageNote(noted.state.draft))
        val rightNow = say("quero uma moto", "centro", "rua f 9", "batuque", "sim, manda amanhã", "agora")
        assertEquals(rightNow.reply, TalkStep.REVIEW to null, rightNow.state.step to at(rightNow))
    }

    @Test
    fun `rua com nome de data e cumprimento continuam como eram`() {
        assertEquals("15 de Novembro, 230", say("quero uma moto", "15 de novembro 230").state.draft.pickup)
        assertEquals(TalkStep.ASK_PICKUP to null, say("quero uma moto", "boa tarde").let { it.state.step to it.state.draft.scheduledAt })
        assertEquals(TalkStep.REVIEW, say("quero uma moto", "centro", "hospital").state.step)
    }
}
