package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Minha mãe vai comigo" nunca some, e o robô não conclui quantas motos são. */
class CompanyTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(Place("centro", "Centro", 800), Place("santa-rita", "Santa Rita", 1000), Place("hospital", "Hospital", 1000))
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }
    private val order = arrayOf("quero uma moto", "centro", "hospital")
    private val phrases = listOf("minha mãe vai comigo", "minha filha vai também junto", "meu marido vem junto", "minha amiga vai cmg", "tem mais uma pessoa cmg", "to levando minha filha")

    @Test
    fun `com o resumo na tela a frase vai na observacao e o valor de uma moto sai`() = phrases.forEach {
        val turn = say(*order, it)
        assertEquals("$it: ${turn.reply}", Triple(TalkStep.REVIEW, null, 1), Triple(turn.state.step, turn.state.shownPriceCents, turn.state.draft.bikes))
        assertFalse("$it: ${turn.reply}", "Não entendi" in turn.reply!!)
        val made = say(*order, it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertTrue("$it: ${originalMessageNote(made.draft)}", it in originalMessageNote(made.draft))
    }

    @Test
    fun `no lugar do endereco a frase nao vira endereco nem se perde`() = phrases.forEach {
        listOf(listOf(it, "centro", "hospital"), listOf("centro", it, "hospital"), listOf("centro", "rua f 9", it, "santa rita")).forEach { rest ->
            val turn = say("quero uma moto", *rest.toTypedArray())
            val plain = say("quero uma moto", *(rest - it).toTypedArray())
            assertEquals("$rest: ${turn.reply}", plain.state.draft.pickup to plain.state.draft.dropoff, turn.state.draft.pickup to turn.state.draft.dropoff)
            assertEquals("$rest: ${turn.reply}", TalkStep.REVIEW to null, turn.state.step to turn.state.shownPriceCents)
            assertTrue("$rest: ${turn.state.draft.said}", it in originalMessageNote(turn.state.draft))
        }
    }

    @Test
    fun `dizer quantas motos devolve o valor`() {
        val two = say(*order, "minha mãe vai comigo", "2 motos")
        assertEquals(two.reply, 2 to 1000L, two.state.draft.bikes to two.state.shownPriceCents)
        val one = say(*order, "minha mãe vai comigo", "uma moto só")
        assertEquals(one.reply, 1 to 1000L, one.state.draft.bikes to one.state.shownPriceCents)
        assertEquals(2, say(*order, "vou com minha mãe").state.draft.bikes)
    }

    @Test
    fun `quem so paga ou espera nao conta como passageiro`() = listOf("minha mãe vai pagar", "vou sozinha", "meu pai não vai mais").forEach {
        assertFalse(it, mentionsCompany(it))
    }
}
