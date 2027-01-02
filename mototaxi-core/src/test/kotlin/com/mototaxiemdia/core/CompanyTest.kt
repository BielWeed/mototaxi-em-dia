package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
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
        val made = say(*order, it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertEquals(it, null, made.priceCents)
        assertTrue("$it: ${originalMessageNote(made.draft)}", it in originalMessageNote(made.draft))
    }

    @Test
    fun `no lugar do endereco a frase fica guardada e o valor com a atendente`() = phrases.forEach {
        listOf(listOf(it, "centro", "hospital"), listOf("centro", it, "hospital"), listOf("centro", "rua f 9", it, "santa rita")).forEach { rest ->
            val turn = say("quero uma moto", *rest.toTypedArray())
            assertEquals("$rest: ${turn.reply}", null, turn.state.shownPriceCents)
            assertTrue("$rest: ${turn.state.draft.said}", it in turn.state.draft.said.lines())
        }
    }

    @Test
    fun `a frase que virou bairro e foi trocada continua na observacao`() = listOf("somos um casal indo", "a patroa vai junto comigo", "a carla vai comigo").forEach {
        val made = say("quero uma moto", "centro", "rua f 9", it, "santa rita", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertTrue("$it: ${originalMessageNote(made.draft)}", it in originalMessageNote(made.draft))
    }

    @Test
    fun `a trava nao responde e a data dita junto continua valendo`() {
        fun day(turn: TalkTurn) = turn.state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(settings.zoneId)).let { z -> "${z.dayOfMonth} ${z.hour}h" } }
        val both = say("quero uma moto", "centro", "eu e meu filho amanhã às 8h", "hospital")
        assertEquals(both.reply, Triple(TalkStep.REVIEW, "31 8h", 2), Triple(both.state.step, day(both), both.state.draft.bikes))
        val mother = say(*order, "minha mãe vai comigo amanhã às 8h")
        assertEquals(mother.reply, Triple(TalkStep.REVIEW, "31 8h", null), Triple(mother.state.step, day(mother), mother.state.shownPriceCents))
        assertTrue("minha mãe vai comigo amanhã às 8h" in originalMessageNote(mother.state.draft))
        val yes = say("quero uma moto", "centro", "rua b 7", "batuque", "sim, minha mãe vai comigo amanhã às 8h")
        assertEquals(yes.reply, Triple(TalkStep.REVIEW, "31 8h", null), Triple(yes.state.step, day(yes), yes.state.shownPriceCents))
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
