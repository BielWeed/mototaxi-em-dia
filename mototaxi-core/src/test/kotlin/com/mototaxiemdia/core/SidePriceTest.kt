package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Preço perguntado no meio do pedido é respondido à parte: o pedido em andamento não muda. */
class SidePriceTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(
        Place("centro", "Centro", 800),
        Place("santa-rita", "Santa Rita", 1000),
        Place("boa-vista", "Boa Vista", 1500),
        Place("hospital", "Hospital", 1000),
    )
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }

    private val order = arrayOf("quero uma moto", "rua e 7, centro", "hospital")
    private fun places(turn: TalkTurn) = turn.state.draft.pickup to turn.state.draft.dropoff
    private val same = "Rua e, 7, Centro" to "Hospital"

    @Test
    fun `com o resumo na tela a pergunta nao troca a viagem`() {
        listOf(
            "quanto fica pra boa vista?", "e pra boa vista quanto é?", "quanto custa do centro pra boa vista?", "qual o valor pra boa vista?",
            "e se for pra boa vista, quanto fica?", "vc cobra quanto pra boa vista", "pra ir la na boa vista ta dando qts conto", "vlr da corrida ate a boa vista", "quanto fica se eu for pra boa vista?",
        ).forEach {
            val turn = say(*order, it)
            assertEquals("$it: ${turn.reply}", same, places(turn))
            assertTrue("$it: ${turn.reply}", "Do Centro para Boa Vista: R$ 15,00" in turn.reply!!)
            assertTrue("$it: ${turn.reply}", "Ir para: Hospital" in turn.reply!!)
            assertEquals("$it: ${turn.reply}", TalkStep.REVIEW to 1000L, turn.state.step to turn.state.shownPriceCents)
            val made = say(*order, it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
            assertEquals(it, Triple("Hospital", 1000L, ""), Triple(made.draft.dropoff, made.priceCents, originalMessageNote(made.draft)))
        }
        val plain = say(*order, "quanto fica?")
        assertTrue(plain.reply, "Não entendi" !in plain.reply!! && plain.state.shownPriceCents == 1000L && places(plain) == same)
        val both = say(*order, "quanto fica da boa vista pro centro?")
        assertEquals(both.reply, same, places(both))
        assertTrue(both.reply, "De Boa Vista para Centro: R$ 15,00" in both.reply!!)
    }

    @Test
    fun `o ok solto depois do preco nao confirma a viagem antiga sem mostrar o resumo de novo`() {
        listOf("pode ser", "ok", "sim").forEach {
            val turn = say(*order, "quanto fica pra boa vista?", it)
            assertTrue("$it: ${turn.reply}", turn.effects.isEmpty() && turn.state.step == TalkStep.REVIEW && "Ir para: Hospital" in turn.reply!!)
            assertEquals(1, say(*order, "quanto fica pra boa vista?", it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().size)
        }
    }

    @Test
    fun `no meio das perguntas o pedido continua de onde estava`() {
        val first = say("quero uma moto", "rua e 7, centro", "quanto sai do hospital pra boa vista?")
        assertEquals(first.reply, TalkStep.ASK_DROPOFF to "Rua e, 7, Centro", first.state.step to first.state.draft.pickup)
        assertTrue(first.reply, "Do Hospital para Boa Vista: R$ 15,00" in first.reply!! && "Para onde você vai?" in first.reply!!)
        assertEquals(1000L, say("quero uma moto", "rua e 7, centro", "quanto sai do hospital pra boa vista?", "hospital").state.shownPriceCents)
        val area = say("quero uma moto", "rua e 7, centro", "rua f 9", "quanto fica pra boa vista?", "santa rita")
        assertEquals(area.reply, 1000L, area.state.shownPriceCents)
        val menu = say(*order, "2", "quanto fica pra boa vista?")
        assertEquals(menu.reply, TalkStep.EDIT_MENU to same, menu.state.step to places(menu))
        val asked = say("quero uma moto", "centro", "rua f 9", "batuque", "quanto fica pro hospital?")
        assertEquals(asked.reply, TalkStep.CONFIRM_AREA, asked.state.step)
        assertEquals(900L, say("quero uma moto", "centro", "rua f 9", "batuque", "quanto fica pro hospital?", "1").state.shownPriceCents)
    }

    @Test
    fun `a hora marcada nao se perde com a pergunta`() {
        val turn = say("quero uma moto amanhã às 8h", "quanto fica do centro pra boa vista?", "centro", "hospital")
        assertEquals(turn.reply, TalkStep.REVIEW, turn.state.step)
        assertTrue(turn.reply, turn.state.draft.scheduledAt != null)
    }

    @Test
    fun `sem saber de qual viagem a pessoa fala nada troca e o valor fica com a atendente`() {
        listOf("tô na boa vista, quanto fica pro hospital?", "vou pra boa vista, quanto fica?", "é pra boa vista, quanto fica?", "boa vista mesmo, quanto fica?", "indo pra boa vista, quanto fica?", "quanto fica pra boa vista com 2 malas?", "quanto fica pra boa vista amanhã?").forEach {
            val turn = say(*order, it)
            assertEquals("$it: ${turn.reply}", same, places(turn))
            assertEquals("$it: ${turn.reply}", null, turn.state.shownPriceCents)
            val made = say(*order, it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
            assertTrue("$it: ${originalMessageNote(made.draft)}", "boa vista" in originalMessageNote(made.draft))
        }
        listOf("quanto fica pro hospital amanhã cedo?", "quanto fica pro hospital? me busca na porta", "se for no hospital quanto muda com 2 malas?").forEach {
            val made = say("quero uma moto", "rua e 7, centro", it, "hospital", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
            assertTrue("$it: ${originalMessageNote(made.draft)}", it in originalMessageNote(made.draft))
        }
        val early = say("quero uma moto", "rua e 7, centro", "to na boa vista quanto fica pro centro?", "centro")
        assertEquals(early.reply, null, early.state.shownPriceCents)
    }

    @Test
    fun `bairro fora da lista nao ganha valor na resposta a parte`() {
        val turn = say(*order, "quanto fica pra batuque?")
        assertEquals(turn.reply, same, places(turn))
        assertFalse(turn.reply, "9,00" in turn.reply!!)
    }

    @Test
    fun `pedido claro de troca com a pergunta junto continua valendo`() {
        val turn = say(*order, "muda pra boa vista, quanto fica?")
        assertEquals(turn.reply, "Boa Vista", turn.state.draft.dropoff)
        assertTrue(turn.reply, "Antes era: Hospital" in turn.reply!!)
        val address = say("quero uma moto", "centro", "rua d 5, santa rita, quanto fica?")
        assertEquals(address.reply, "Rua D, 5, Santa Rita", address.state.draft.dropoff)
    }
}
