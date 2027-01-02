package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Endereço já entendido só muda com pedido claro, e a mudança aparece escrita. Na dúvida ele fica, sem valor, e o texto vai junto. */
class AddressLockTest {
    private val talk = RideTalk()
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

    private val loose = listOf(
        "to na porta de blusa azul", "to no portao com uma mala", "to na esquina de camisa preta", "to do lado de fora", "to do lado do portao",
        "to na recepcao de blusa azul", "to de salto", "to de camisa do cruzeiro", "to atrasada pro trabalho", "to atrasado pra consulta",
        "e pra uma amiga", "e pra um amigo", "e pra outra pessoa", "e pro joao", "to de blusa azul na upa", "to com minha mae na upa",
        "to com a perna quebrada", "leva no colo", "vou na garupa", "vou ao banheiro", "leva na mao", "na verdade e pra minha irma", "to de legging preta", "to de blusa azul no batuque", "to de blusa azul no centro", "to de carona na vila nova", "muda a busca pra rua b 10, centro",
    )

    private fun order() = arrayOf("quero uma moto", "rua c 30, santa rita", "hospital")

    @Test
    fun `frase solta nunca troca busca nem destino`() {
        loose.forEach {
            val turn = say(*order(), it)
            if (turn.state.step == TalkStep.ASK_WHICH) return@forEach
            val draft = turn.state.draft
            assertEquals("$it: ${turn.reply}", "Rua C, 30, Santa Rita" to "Hospital", draft.pickup to draft.dropoff)
            assertEquals("$it: ${turn.reply}", TalkStep.REVIEW, turn.state.step)
        }
    }

    @Test
    fun `lugar dito em frase solta tira o valor e vai na observacao`() {
        listOf("to na recepcao de blusa azul", "to com minha mae na upa", "to atrasado pra consulta", "e pro joao").forEach {
            val turn = say(*order(), it)
            assertEquals("$it: ${turn.reply}", null, turn.state.shownPriceCents)
            assertTrue("$it: ${originalMessageNote(turn.state.draft)}", it in originalMessageNote(turn.state.draft))
        }
    }

    @Test
    fun `a duvida dura ate o fim do pedido ou ate a troca clara`() {
        val route = arrayOf("quero uma moto", "rua e 7, centro", "rua f 9, santa rita")
        val doubt = "vou pro mercado bom dia to na boa vista quanto vc cobra?"
        val asked = say(*route, doubt, "boa vista")
        assertEquals(asked.reply, TalkStep.REVIEW, asked.state.step)
        assertEquals(asked.reply, null, asked.state.shownPriceCents)
        assertTrue(originalMessageNote(asked.state.draft), doubt in originalMessageNote(asked.state.draft))
        assertEquals(null, say(*route, doubt, "boa vista", "troco pra 50").state.shownPriceCents)
        assertEquals(null, say(*route, "não to mais na boa vista, to no centro vou pro salao da lia", "boa vista").state.shownPriceCents)
        // Com a pergunta de preço junto nada troca: o mercado que ela citou nunca entrou no pedido, e o valor fica com a atendente até o fim.
        assertEquals(null, say(*route, doubt, "boa vista", "me busca na rua d 5, boa vista").state.shownPriceCents)
        val cleared = say(*route, "vou pro mercado bom dia to na boa vista", "boa vista", "me busca na rua d 5, boa vista")
        assertEquals(cleared.reply, "Rua D, 5, Boa Vista", cleared.state.draft.pickup)
        assertEquals(cleared.reply, 1500L, cleared.state.shownPriceCents)
    }

    @Test
    fun `o aviso diz qual endereco continua`() {
        val turn = say(*order(), "to na recepcao de blusa azul, vou pra boa vista")
        assertTrue(turn.reply, "Destino agora: Boa Vista." in turn.reply!!)
        assertTrue(turn.reply, "A busca continua a mesma." in turn.reply!!)
    }

    @Test
    fun `troca pedida com clareza continua valendo e mostra o antigo e o novo`() {
        val pickup = say(*order(), "mudei, agora me busca na rua b 10, centro")
        assertEquals(pickup.reply, "Rua B, 10, Centro", pickup.state.draft.pickup)
        assertTrue(pickup.reply, "Busca agora: Rua B, 10, Centro. Antes era: Rua C, 30, Santa Rita." in pickup.reply!!)
        val fetch = say(*order(), "me busca na rua b 10, centro")
        assertEquals(fetch.reply, "Rua B, 10, Centro", fetch.state.draft.pickup)
        val going = say(*order(), "vou pra boa vista")
        assertEquals(going.reply, "Boa Vista", going.state.draft.dropoff)
        assertTrue(going.reply, "Destino agora: Boa Vista. Antes era: Hospital." in going.reply!!)
        val unknown = say(*order(), "na verdade quero ir pro batuque")
        assertTrue(unknown.reply, "Batuque" in unknown.state.draft.dropoff)
        val menu = say(*order(), "2", "1", "rua b 10, centro")
        assertEquals(menu.reply, "Rua B, 10, Centro", menu.state.draft.pickup)
    }
}
