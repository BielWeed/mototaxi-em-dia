package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** A conferência antes do preço: palavra de lugar que sobrou, endereço misturado ou dois preços no mesmo endereço deixam o valor com a atendente. */
class ConferenceTest {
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
    private val ana = Passenger("p-ana", "Ana")
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, ana, emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.drop(1).fold(talk.handle(TalkState(), TalkInput(said.first()), ctx)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }

    private fun draft(said: String, pickup: String = "Rua C, 30, Santa Rita", dropoff: String = "Hospital", released: String = "") =
        RideDraft(pickup = pickup, dropoff = dropoff, said = said, released = released)

    private fun passes(draft: RideDraft) = conferencePasses(draft, ctx)

    private fun assertPasses(draft: RideDraft) = assertTrue("${draft.said} / ${unheard(draft, ctx)}", passes(draft))

    private fun assertStops(draft: RideDraft) = assertTrue("${draft.said} -> [${draft.pickup}] [${draft.dropoff}]", !passes(draft))

    @Test
    fun `palavra de lugar que ficou de fora para o preco`() {
        assertStops(draft("vou pra casa da minha tia, boa vista, em frente ao hospital"))
        assertPasses(draft("vou pra casa da minha tia, boa vista, em frente ao hospital", dropoff = "Casa da Minha Tia, Boa Vista, Em Frente ao Hospital"))
        // A letra depois de "rua" é o nome dela, e não conversa.
        assertStops(draft("to na rua e, vou pro centro", dropoff = "Centro"))
        assertStops(draft("to na rua a vou pro centro", dropoff = "Centro"))
        assertPasses(draft("to na rua e, vou pro centro", pickup = "Rua E", dropoff = "Centro"))
        // A palavra "rua" do outro endereço não vale por esta.
        assertStops(draft("to na rua b 10, vou pro centro", dropoff = "Centro"))
        assertStops(draft("to na minha casa, vou pro centro", dropoff = "Centro"))
        assertStops(draft("mercado do ze centro em frente ao hospital", pickup = "Ze Centro em Frente"))
    }

    @Test
    fun `recado, quem vai, troco, hora e motos nao sao lugar`() {
        val pickup = "Rua B, 10, Centro"
        listOf(
            "me busca na rua b 10 centro pro hospital, to com pressa, me liga quando chegar",
            "me busca na rua b 10 centro pro hospital, pago no pix, 2 motos, troco pra 50",
            "bom dia, quero uma moto agora por favor",
            "busca minha mae na rua b 10 centro e leva pro hospital",
            "eu e minha filha vamos pro hospital",
            "to em casa, pode vir",
            "amanha as 8 da manha, ida e volta",
            "aceita cartao de credito",
            "chego em 10 minutos",
            "rua b 10 centro pro hosptal",
        ).forEach { assertPasses(draft(it, pickup = pickup)) }
    }

    @Test
    fun `parente dentro do nome do lugar continua fazendo falta`() {
        assertStops(draft("vou na casa da minha mae", dropoff = "Casa da"))
        assertStops(draft("me leva pra minha tia", dropoff = "Hospital"))
    }

    @Test
    fun `endereco que traz o comeco de outro lugar nao tem preco`() {
        assertStops(draft("", pickup = "Preciso de Uma Moto, Bairro Centro"))
        assertStops(draft("", pickup = "Rua B 10, To na Boa Vista"))
        assertStops(draft("", dropoff = "Quero Ir da Rodoviária na Entrada"))
        assertStops(draft("", dropoff = "Hospital, Busca Minha Mae"))
        assertStops(draft("", dropoff = "Bairro Araguari, Ela Vai pro Hospital"))
        assertStops(draft("", dropoff = "Na Saida, Ela Quer Ir na Casa da Avó"))
        assertPasses(draft("", dropoff = "Bar Vai Quem Quer"))
        assertPasses(draft("", dropoff = "Ponto de Entrega"))
    }

    @Test
    fun `dois lugares de precos diferentes so valem se um e referencia`() {
        assertStops(draft("", dropoff = "Rua D 5 Centro, Boa Vista"))
        assertStops(draft("", dropoff = "Centro na Boa Vista"))
        assertPasses(draft("", dropoff = "Casa do Joao, Boa Vista, Em Frente ao Hospital"))
        assertPasses(draft("", dropoff = "Rua Santa Rita, 10, Boa Vista"))
        assertPasses(draft("", dropoff = "Mercado Santa Rita, Perto do Centro"))
        // Mesmo preço: tanto faz qual dos dois.
        assertPasses(draft("", dropoff = "Hospital, Santa Rita"))
    }

    @Test
    fun `o que a propria pessoa trocou nao faz falta, mas so nas mensagens de antes`() {
        assertPasses(draft("vou pro centro\nna verdade pro hospital", released = "1|Centro"))
        // A mensagem nova nao pode se esconder atras do que foi trocado.
        assertStops(draft("vou pro centro\nna verdade pro centro na boa vista", dropoff = "Hospital", released = "1|Centro na Boa Vista"))
    }

    @Test
    fun `o robo nunca mostra preco de um destino cortado`() {
        val turn = say("quero uma moto", "rua c 30, santa rita", "vou pra casa da minha tia, boa vista, em frente ao hospital")
        assertEquals(TalkStep.REVIEW, turn.state.step)
        val price = turn.state.shownPriceCents
        assertTrue(turn.reply, price == null || (price == 1500L && "Casa da Minha Tia" in turn.state.draft.dropoff))
    }

    @Test
    fun `preco caido fica caido na corrida gravada`() {
        val shown = say("quero uma moto", "rua c 30, santa rita", "hospital", "pera, tem a casa do ze tambem")
        assertEquals(TalkStep.REVIEW, shown.state.step)
        assertNull(shown.state.shownPriceCents)
        assertTrue(shown.reply, "a atendente vai combinar com você" in shown.reply!!)
        assertTrue(shown.reply, "Mandar para a atendente" in shown.reply!!)
        assertTrue(shown.reply, "Não entendi" in shown.reply!!)

        val confirmed = talk.handle(shown.state, TalkInput("1"), ctx)
        val ride = confirmed.effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertNull(ride.priceCents)
    }

    @Test
    fun `conversa depois do resumo nao derruba o preco`() {
        val first = say("quero uma moto", "rua c 30, santa rita", "hospital")
        assertNotNull(first.state.shownPriceCents)
        listOf("tá bom obrigado", "aceita pix?", "aceita cartao de credito", "vai demorar muito?", "to na porta", "quanto fica?", "deixa eu ver com minha mãe").forEach {
            val turn = talk.handle(first.state, TalkInput(it), ctx)
            assertEquals(it, first.state.shownPriceCents, turn.state.shownPriceCents)
        }
        val confirmed = talk.handle(first.state, TalkInput("ok"), ctx)
        assertEquals(first.state.shownPriceCents, confirmed.effects.filterIsInstance<TalkEffect.CreateRides>().single().priceCents)
    }

    @Test
    fun `pedido claro continua com preco`() {
        assertEquals(1000L, say("me busca no centro e me leva no hospital").state.shownPriceCents)
        assertEquals(1500L, say("quero uma moto", "rua c 30, santa rita", "boa vista").state.shownPriceCents)
        assertEquals(1000L, say("quero uma moto", "rua c 30, santa rita", "hospital", "na verdade é pro hospital").state.shownPriceCents)
    }

    @Test
    fun `frases comuns nao perdem o preco`() {
        assertEquals(1000L, say("me busca em casa e me leva no hospital", "rua c 30, santa rita").state.shownPriceCents)
        val first = say("quero uma moto", "rua c 30, santa rita", "hospital")
        listOf("somos eu e mais uma pessoa", "sao duas motos", "me liga quando chegar", "pode buzinar", "sem troco").forEach {
            assertEquals(it, first.state.shownPriceCents, talk.handle(first.state, TalkInput(it), ctx).state.shownPriceCents)
        }
    }

    @Test
    fun `pedido novo nao carrega o que foi dito no antigo`() {
        val old = say("quero uma moto", "rua c 30, santa rita", "boa vista")
        val late = talk.handle(old.state, TalkInput("me busca no centro e me leva no hospital"), ctx.copy(timedOut = true))
        assertEquals("me busca no centro e me leva no hospital", late.state.draft.said)
        assertEquals("", late.state.draft.released)
    }

    @Test
    fun `trocar o destino libera o destino antigo`() {
        val turn = say("quero uma moto", "rua c 30, santa rita", "boa vista", "na verdade é pro hospital")
        assertEquals("Hospital", turn.state.draft.dropoff)
        assertEquals(1000L, turn.state.shownPriceCents)
        assertTrue(turn.state.draft.released, "Boa Vista" in turn.state.draft.released)
    }

    @Test
    fun `o que foi dito e trocado passa pelo banco, e estado antigo continua valendo`() {
        val state = say("quero uma moto", "rua c 30, santa rita", "boa vista", "na verdade é pro hospital").state
        val map = TalkStateCodec.toMap(state)
        assertEquals(state, TalkStateCodec.fromMap(map))

        val old = TalkStateCodec.fromMap(map - "said" - "released")
        assertNotNull(old)
        assertEquals("", old!!.draft.said)
        assertEquals("", old.draft.released)
    }
}
