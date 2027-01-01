package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Tô no centro vou pro hospital": os dois lugares na mesma frase, do jeito que se escreve no WhatsApp. */
class SpokenRouteTest {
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
    fun `busca e destino na mesma frase sem virgula`() {
        assertRide(say("quero uma moto", "to no centro vou pro hospital"), "Centro", "Hospital", 1000)
        assertRide(say("quero uma moto", "to aki no centro vo pra santa rita"), "Centro", "Santa Rita", 1000)
        assertRide(say("quero uma moto", "busca minha vo na santa rita e deixa no hospital"), "Santa Rita", "Hospital", 1000)
        assertRide(say("quero uma moto", "to na rua b 10, no centro vou pro hospital"), "Rua B, 10, No Centro", "Hospital", 1000)
    }

    @Test
    fun `destino dito antes da busca`() {
        assertRide(say("quero uma moto", "vou pra rodoviaria me busca no hospital"), "Hospital", "Rodoviária", 1000)
        assertRide(say("quero uma moto", "me deixa no hospital to saindo da boa vista"), "Boa Vista", "Hospital", 1500)
    }

    @Test
    fun `so divide com uma ligacao clara`() {
        listOf(
            "to no centro", "vou pro hospital", "to no centro vou na padaria depois vou pro hospital", "nao to no centro vou pro hospital",
            "to no centro vou pagar no pix", "to na casa da vo no centro", "to na loja leva e traz no centro", "vou pro hospital to na portaria",
            "tenho consulta to no centro vou pro hospital",
        ).forEach { assertNull(it, spokenRoute(it)) }
    }

    @Test
    fun `correcao da busca feita na pergunta do destino nao da preco da busca velha`() {
        listOf("pera escrevi errado to no centro", "nao pera ja cheguei no hospital to aqui no hospital").forEach { fix ->
            val turn = say("quero uma moto", "to na santa rita", fix, "vou pro mercado da boa vista")
            assertNull(turn.reply, turn.state.shownPriceCents)
        }
    }

    @Test
    fun `pergunta de preco guarda para onde a pessoa vai`() {
        listOf("to no centro", "centro", "do centro").forEach { from ->
            val turn = say("quanto fica pra boa vista", from)
            assertTrue("$from: ${turn.reply}", "*Do Centro para Boa Vista: R$ 15,00.*" in turn.reply!!)
        }
    }

    @Test
    fun `pergunta de preco que traz outro endereco tambem e conferida`() {
        val turn = say("quero uma moto", "rua c 30, santa rita", "pega meu irmao no mercado do ze, quanto fica pro centro")
        assertNull(turn.reply, turn.state.shownPriceCents)
    }

    @Test
    fun `recado na hora do destino nao vira destino`() {
        listOf("traz troco pra 20 pfv", "vou pagar no pix ta", "e so uma moto msm").forEach { note ->
            val asked = say("quero uma moto", "to na boa vista", note)
            assertEquals(note, TalkStep.ASK_DROPOFF, asked.state.step)
            assertRide(say("quero uma moto", "to na boa vista", note, "vou pra santa rita"), "Boa Vista", "Santa Rita", 1500)
        }
    }

    @Test
    fun `pergunta de preco no meio da frase nao inverte a viagem`() {
        listOf(
            "to no centro quanto fica pra boa vista?", "me busca no centro quanto fica pra boa vista?",
            "quero ir pra boa vista me busca no centro, qual o valor?", "vou pra boa vista to no centro quanto fica?",
        ).forEach { asked ->
            val turn = say(asked)
            assertTrue("$asked: ${turn.reply}", "*Do Centro para Boa Vista: R$ 15,00.*" in turn.reply!!)
        }
    }

    @Test
    fun `valor de outro bairro nao passa quando o endereco diz um lugar da lista`() {
        listOf("boa vista, somos 2", "boa vista, me liga no (34) 90000-1234", "boa vista, tenho 2 malas", "hospital, quarto 12").forEach { to ->
            val asked = say("quero uma moto", "centro", to)
            val turn = if (asked.state.step == TalkStep.REVIEW) asked else talk.handle(asked.state, TalkInput("sim"), ctx)
            val right = if (to.startsWith("boa")) 1500L else 1000L
            assertTrue("$to: ${turn.reply}", turn.state.shownPriceCents == null || turn.state.shownPriceCents == right)
        }
    }

    @Test
    fun `rua dita na pergunta de preco vai com o pedido`() {
        val turn = say("to no centro quanto fica pra rua d 5, boa vista?", "1", "rua b 10, centro")
        assertRide(turn, "Rua B, 10, Centro", "Rua D, 5, Boa Vista", 1500)
    }

    @Test
    fun `destino fora da tabela na pergunta de preco nao vira o lugar da busca`() {
        listOf(
            "quanto fica pro mercado do ze na boa vista? to no centro",
            "quanto fica pra casa da minha mae na boa vista? to no centro",
            "quero ir pro mercado do ze, to no centro, quanto fica?",
            "quero ir pro mercado do ze me busca no centro, quanto fica?",
        ).forEach {
            val turn = say(it)
            assertTrue("$it: ${turn.reply}", "para Centro" !in turn.reply!!)
            assertTrue("$it: ${turn.reply}", "R\$ 8,00" !in turn.reply!!)
        }
        val twice = say("quanto q fica pro centro saindo do hospital?")
        assertTrue(twice.reply, "para Hospital" !in twice.reply!!)
        val inside = say("quanto fica do centro pro centro?")
        assertTrue(inside.reply, "R\$ 8,00" in inside.reply!!)
        val hospital = say("quanto fica pro hospital saindo da casa da minha mae no centro?")
        assertTrue(hospital.reply, "para Centro" !in hospital.reply!!)
    }

    @Test
    fun `destino dito no resumo que so entrou na busca fica sem valor`() {
        val turn = say("quero uma moto", "centro", "boa vista", "qual o valor pro centro saindo da casa da minha mae no centro?")
        assertNull(turn.reply, turn.state.shownPriceCents)
        assertRide(say("quero uma moto", "centro", "vou pro hospital", "muda o destino pra boa vista"), "Centro", "Boa Vista", 1500)
    }

    @Test
    fun `conversa nao e nome de bairro`() {
        listOf("mercado do ze, somos 2", "salao da lia, quanto fica?").forEach {
            val turn = say("quero uma moto", "centro", it)
            assertTrue("$it: ${turn.reply}", "O bairro é" !in turn.reply!!)
        }
    }

    @Test
    fun `dois destinos ou destino desdito ficam sem valor`() {
        listOf("vou no hospital, depois na boa vista", "hospital, depois boa vista", "centro, nao, mercado do ze", "vou pra rua d 5, mas primeiro no centro").forEach {
            val turn = say("quero uma moto", "rua c 30, santa rita", it)
            assertNull("$it: ${turn.reply}", turn.state.shownPriceCents)
        }
        assertRide(say("quero uma moto", "centro", "santa rita, depois da boa vista"), "Centro", "Santa Rita, Depois da Boa Vista", 1000)
    }

    @Test
    fun `quem vai na moto nao vira destino`() {
        assertRide(say("quero uma moto", "e pro meu pai", "ele ta no centro", "vai pra boa vista"), "Ele Ta no Centro", "Boa Vista", 1500)
    }

    @Test
    fun `ponto de entrega e lugar e a conversa anda`() {
        val turn = say("quero uma moto", "to no centro", "ponto de entrega do mercado")
        assertEquals(turn.reply, TalkStep.ASK_DROPOFF_AREA, turn.state.step)
        assertTrue(turn.reply, "Entrega" in turn.state.draft.dropoff)
    }
}
