package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Recado no meio do pedido ("tô de blusa azul", "pago no pix") não é endereço nem bairro. */
class RemarkTest {
    private val talk = SayingYes()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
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

    private val remarks = listOf(
        "tô de blusa azul", "to de blusa azul", "estou de blusa preta", "tô de camisa branca", "to de bermuda e chinelo",
        "tô de vermelho", "tô de boné", "tô de mochila", "tô de mala", "tô de capacete",
        "tô de uniforme da escola", "tô de máscara", "tô de óculos escuro", "tô de cabelo preso", "tô de saia",
        "estou de vestido verde", "sou o de blusa azul", "sou a de vestido verde", "blusa azul", "tô com blusa azul",
        "tô de pé aqui na frente", "tô com criança", "tô com pressa", "tô com uma caixa", "tô com minha filha",
        "tô com muita dor", "tô descendo", "tô na calçada", "tô aqui fora", "tô aqui na porta de blusa azul",
        "tô de blusa azul na porta", "tô de blusa azul na calçada", "tô esperando de blusa azul", "moça de blusa azul", "tô indo de blusa azul",
        "tô de folga", "tô de cadeira de rodas", "tô de muleta", "buzina quando chegar", "pode buzinar",
        "pago no pix", "vou pagar no pix", "somos 2", "é pra minha mãe", "portão azul",
        "casa de portão azul", "é uma casa amarela", "tô atrasado", "traz capacete", "leva troco",
    )

    private val notAreas = listOf(
        "somos 2", "somos dois", "2 pessoas", "pago no pix", "no pix",
        "pix", "dinheiro", "tem troco pra 50", "troco pra 50", "tô com pressa",
        "rápido", "urgente", "é rápido", "pode vir", "tô esperando",
        "tô de blusa azul", "casa amarela", "portão azul", "buzina", "minha mãe",
        "perto do mercado", "perto da escola", "não lembro", "aqui perto", "é aqui",
        "vc sabe onde é", "rua sem saída", "fundos", "cep 38500-000", "tô na calçada",
        "já falei", "te falei já", "bairro", "qual bairro?",
    )

    private fun created(turn: TalkTurn) = turn.effects.filterIsInstance<TalkEffect.CreateRides>().single()

    @Test
    fun `recado com o resumo na tela nunca apaga a rua nem o destino`() {
        remarks.forEach {
            val turn = say("quero uma moto", "rua goias 120, bairro vila nova", "hospital", it)
            assertEquals("$it: ${turn.reply}", TalkStep.REVIEW, turn.state.step)
            assertTrue("$it: ${turn.state.draft.pickup}", turn.state.draft.pickup.startsWith("Rua Goias, 120, Bairro Vila Nova"))
            assertEquals(it, "Hospital", turn.state.draft.dropoff)
        }
    }

    @Test
    fun `como a pessoa esta vai na observacao e o valor continua`() {
        listOf("tô de blusa azul", "tô de mochila", "tô de pé aqui na frente", "sou a de vestido verde", "é pra minha mãe").forEach {
            val ride = created(say("quero uma moto", "rua goias 120, bairro vila nova", "hospital", it, "1"))
            assertEquals(it, 1000L, ride.priceCents)
            assertTrue("$it: ${originalMessageNote(ride.draft)}", it in originalMessageNote(ride.draft))
        }
    }

    @Test
    fun `recado no lugar do bairro nunca da preco`() {
        notAreas.forEach {
            val turn = say("quero uma moto", "centro", "rua b 10", it)
            assertEquals("$it: ${turn.reply}", null, turn.state.shownPriceCents)
        }
    }

    @Test
    fun `onde a pessoa mora nao da o preco do lugar aonde ela vai`() {
        assertEquals(null, say("quero uma moto", "centro", "mercado bom dia, moro no hospital").state.shownPriceCents)
        assertEquals(1500L, say("quero uma moto", "moro na rua b 10, centro", "boa vista").state.shownPriceCents)
    }

    @Test
    fun `busca nova de verdade ainda troca a rua`() {
        val turn = say("quero uma moto", "rua goias 120, bairro vila nova", "hospital", "na verdade me busca na rua b 10", "centro")
        assertEquals("Rua B, 10, Bairro Centro", turn.state.draft.pickup)
        val inLaw = say("quero uma moto", "rua goias 120, bairro vila nova", "hospital", "to saindo do apartamento da minha sogra, vou pro centro")
        assertTrue(inLaw.reply, "Goias" !in inLaw.state.draft.pickup || inLaw.state.which != null)
    }
}
