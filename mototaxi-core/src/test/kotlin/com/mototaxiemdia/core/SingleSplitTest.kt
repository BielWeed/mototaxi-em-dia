package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Busca e destino só se separam com ligação clara: vírgula, "no", "em" e "ao" nunca separam, e nenhum pedaço some. */
class SingleSplitTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG")
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(
        Place("centro", "Centro", 800),
        Place("santa-rita", "Santa Rita", 1000),
        Place("boa-vista", "Boa Vista", 1500),
        Place("rodoviaria", "Rodoviária", 1000),
        Place("hospital", "Hospital", 1000),
    )
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }

    private fun assertRide(turn: TalkTurn, pickup: String, dropoff: String, price: Long) =
        assertEquals(turn.reply, Triple(pickup, dropoff, price), turn.state.run { Triple(draft.pickup, draft.dropoff, shownPriceCents) })

    private val home = "casa da minha tia, boa vista, em frente ao hospital"
    private val tia = "Casa da Minha Tia, Boa Vista, Em Frente ao Hospital"

    @Test
    fun `destino com parente, bairro e referencia fica inteiro`() {
        assertRide(say("quero uma moto", "rua c 30, santa rita", "vou pra $home"), "Rua C, 30, Santa Rita", tia, 1500)
        assertRide(say("quero ir pra $home", "rua c 30, santa rita"), "Rua C, 30, Santa Rita", tia, 1500)
    }

    @Test
    fun `no, em e virgula nunca separam`() {
        assertRide(say("quero uma moto", "to na rua b 10, no centro", "boa vista"), "Na Rua B, 10, No Centro", "Boa Vista", 1500)
        val market = say("quero uma moto", "mercado do ze centro em frente ao hospital").state.draft
        assertEquals("Mercado do Ze Centro em Frente ao Hospital", market.pickup)
        assertEquals("", market.dropoff)
    }

    @Test
    fun `endereco com bairro no meio nunca e jogado fora`() {
        listOf("quero uma moto da rua das flores 10 no centro", "moto da padaria do ze no centro", "da rua das flores 10 no hospital").forEach { said ->
            val draft = say(said).state.draft
            assertTrue("$said -> [${draft.pickup}]", draft.pickup.lowercase().endsWith(said.substringAfterLast(" no ")))
            assertEquals(said, "", draft.dropoff)
        }
        val first = say("to na rua b 10, no centro").state.draft
        assertEquals("Rua B, 10, No Centro" to "", first.pickup to first.dropoff)
        val go = say("quero ir do mercado do ze na boa vista").state.draft
        assertEquals("Mercado do Ze" to "Boa Vista", go.pickup to go.dropoff)
    }

    @Test
    fun `pedido antes do destino nao vira busca`() {
        val asked = say("quero uma moto", "preciso de uma moto pro hospital")
        assertEquals(TalkStep.ASK_PICKUP, asked.state.step)
        assertEquals("", asked.state.draft.pickup)
        assertEquals("Hospital", asked.state.draft.dropoff)
        assertRide(say("quero uma moto", "preciso de uma moto pro hospital", "centro"), "Centro", "Hospital", 1000)
    }

    @Test
    fun `pra de referencia nao separa`() {
        val street = "na avenida brasil 100, subindo pro posto, vila nova"
        val pickup = say("quero uma moto", street).state.draft
        assertTrue(pickup.pickup, "Posto" in pickup.pickup)
        assertEquals("", pickup.dropoff)
        val side = say("quero uma moto", "me busca na casa do joao, em frente ao posto, centro").state.draft
        assertTrue(side.pickup, "Posto" in side.pickup)
        assertEquals("", side.dropoff)
    }

    @Test
    fun `ida com origem dita separa mesmo depois de entrada`() {
        val turn = say("quero uma moto", "quero ir da rodoviaria na entrada pro bar vai quem quer")
        assertEquals(turn.reply, "Rodoviária, na Entrada", turn.state.draft.pickup)
        assertEquals("Bar Vai Quem Quer", turn.state.draft.dropoff)
    }

    @Test
    fun `parar em nao e destino`() {
        val turn = say("quero uma moto", "rua c 30, santa rita", "boa vista, para em 2 lugares")
        assertTrue(turn.state.draft.dropoff, "Boa Vista" in turn.state.draft.dropoff)
    }

    @Test
    fun `encomenda com levar na nao e frase de dois enderecos`() {
        assertTrue(!leftUndivided("Levar Um Documento na Rua Bahia, 45, Santa Rita"))
    }

    @Test
    fun `troco e ida e volta saem sem levar o que vem depois`() {
        assertEquals("no hospital, vou pro centro", stripChangeClause("no hospital, troco pra 50, vou pro centro").replace(",,", ","))
        assertEquals("rua b 10, santa rita", stripChangeClause("rua b 10, santa rita, troco pra cinquenta"))
        assertEquals("me espera na porta", stripRoundTripClause("me espera na porta"))
        assertEquals("boa vista", stripRoundTripClause("boa vista, espera e volta"))
    }

    @Test
    fun `o que nao deu para dividir nao some na resposta seguinte`() {
        val asked = say("quero uma moto", "rua c 30, santa rita", "vou na padaria da rua b 10 boa vista, leva na casa em frente ao meu trabalho")
        assertEquals(asked.reply, TalkStep.ASK_DROPOFF, asked.state.step)
        assertTrue(asked.reply, "Escreva só o destino" in asked.reply!!)
        val area = talk.handle(asked.state, TalkInput("boa vista"), ctx)
        assertEquals(area.reply, TalkStep.REVIEW, area.state.step)
        assertNull(area.reply, area.state.shownPriceCents)
    }

    @Test
    fun `onde outra pessoa fica nao da preco a rua da busca`() {
        listOf("eu fico no hospital", "moro no hospital", "ela tem consulta no hospital").forEach { tail ->
            val turn = say("quero uma moto", "rua c 30, santa rita", "rodoviaria", "busca minha mae no rua b 10, $tail")
            assertEquals(turn.reply, TalkStep.ASK_WHICH, turn.state.step)
        }
    }

    @Test
    fun `pede um endereco por vez so uma vez e nunca fica rodando`() {
        val asked = say("quero uma moto", "rua c 30, santa rita", "vou na padaria da rua b 10 boa vista, leva na casa em frente ao meu trabalho")
        val again = talk.handle(asked.state, TalkInput("casa da minha tia, deixar na portaria"), ctx)
        assertTrue(again.reply, "portaria" in again.state.draft.dropoff.lowercase())
        assertNull(again.reply, again.state.shownPriceCents)
    }

    @Test
    fun `sem dar para dividir e o que o endereco tem um vou ou leva no meio`() {
        assertTrue(leftUndivided("Hospital, Vou pro Centro"))
        assertTrue(leftUndivided("Casa do Joao, Leva Ela no Centro"))
        listOf("Hospital, Vou Pagar no Pix", "Casa da Minha Tia, Deixar na Portaria", "Hospital, Minha Mae Ta no Quarto 5", "Bar Vai Quem Quer", "Casa da Minha Tia, Boa Vista, Em Frente ao Hospital", "Ponto de Entrega")
            .forEach { assertTrue(it, !leftUndivided(it)) }
    }

    @Test
    fun `destino trocado e avisado na mesma resposta`() {
        val turn = say("quero uma moto", "rua c 30, santa rita", "boa vista", "na verdade é pro hospital")
        assertTrue(turn.reply, turn.reply!!.startsWith("🏁 *Destino agora: Hospital. Antes era: Boa Vista.*"))
        val kept = say("quero uma moto", "rua c 30, santa rita", "boa vista", "troco pra 50")
        assertTrue(kept.reply, "Destino agora" !in kept.reply!!)
    }
}
