package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Tô na casa 2" completa a busca sem apagar a rua, e "Rua Pará" é nome de rua, não a palavra "para". */
class PickupDetailTest {
    private val talk = SayingYes()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(
        Place("centro", "Centro", 800), Place("santa-rita", "Santa Rita", 1000), Place("boa-vista", "Boa Vista", 1500), Place("rodoviaria", "Rodoviária", 1000),
    )
    private val now = ZonedDateTime.of(2026, 12, 31, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()

    private fun ctx(list: List<Place> = places, last: String = "") =
        TalkContext(settings, hours, list, Passenger("p-ana", "Ana", lastPickup = last), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun turns(vararg said: String, c: TalkContext = ctx()): List<TalkTurn> {
        var state = TalkState()
        return said.map { text -> talk.handle(state, TalkInput(text), c).also { state = it.state } }
    }

    private fun last(vararg said: String) = turns(*said).last()

    private val street = "rua goias 120, vila nova"
    private val details = listOf(
        "to na casa 2", "tô na casa 2", "estou no apartamento 3", "to aqui no bloco b", "to no mercado", "to na igreja", "to no bar do ze",
        "to na frente da padaria", "to perto da escola", "eu to no posto", "to na esquina da padaria",
    )

    @Test
    fun `detalhe na pergunta do destino completa a busca e nao vira destino`() {
        for (text in details) {
            val asked = last("quero uma moto", street, text)
            assertEquals(text, TalkStep.ASK_DROPOFF, asked.state.step)
            assertEquals(text, "", asked.state.draft.dropoff)
            assertTrue("$text ${asked.state.draft}", asked.state.draft.pickup.startsWith("Rua Goias, 120, Vila Nova, "))
            assertTrue(asked.reply!!, asked.reply!!.contains("Anotei na busca"))
            val review = last("quero uma moto", street, text, "centro")
            assertEquals(text, TalkStep.REVIEW to 900L, review.state.step to review.state.shownPriceCents)
        }
    }

    @Test
    fun `detalhe com o resumo na tela mantem a rua e o preco`() {
        for (text in details) {
            val before = last("quero uma moto", street, "boa vista").state
            val after = last("quero uma moto", street, "boa vista", text).state
            assertEquals(text, TalkStep.REVIEW to before.shownPriceCents, after.step to after.shownPriceCents)
            assertTrue("$text ${after.draft}", after.draft.pickup.startsWith("${before.draft.pickup}, "))
            assertEquals(text, before.draft.dropoff, after.draft.dropoff)
        }
    }

    @Test
    fun `parte da casa nao responde a pergunta do bairro`() {
        for (text in listOf("to na casa 2", "casa 2", "é na casa 2", "apto 3", "bloco b", "to no apartamento 3")) {
            val asked = last("quero uma moto", "rua goias 120", text)
            assertEquals(text, TalkStep.ASK_PICKUP_AREA, asked.state.step)
            val review = last("quero uma moto", "rua goias 120", text, "vila nova", "centro")
            assertEquals("$text ${review.state}", TalkStep.REVIEW to 900L, review.state.step to review.state.shownPriceCents)
        }
        // "Não sei" continua indo para a atendente.
        assertEquals(null, last("quero uma moto", "rua goias 120", "casa 2", "nao sei", "centro").state.shownPriceCents)
    }

    @Test
    fun `detalhe e destino na mesma frase`() {
        for (text in listOf("to na casa 2, vou pra boa vista", "to no mercado e quero ir pra boa vista", "to no bar do ze vou na boa vista")) {
            val state = last("quero uma moto", street, text).state
            assertEquals("$text $state", "Boa Vista" to 1500L, state.draft.dropoff to state.shownPriceCents)
            assertTrue("$text $state", state.draft.pickup.startsWith("Rua Goias, 120, Vila Nova, "))
        }
    }

    @Test
    fun `sem nada de novo a busca fica como esta`() {
        for (text in listOf("to na porta", "to em casa", "to na esquina", "to no portao esperando", "to na rua esperando")) {
            assertEquals(text, "Rua Goias, 120, Vila Nova", last("quero uma moto", street, text).state.draft.pickup)
            assertEquals(text, "Rua Goias, 120, Vila Nova", last("quero uma moto", street, "centro", text).state.draft.pickup)
        }
        assertEquals("Rua Goias, 120, Vila Nova, na casa 2", last("quero uma moto", street, "to na casa 2", "to na casa 2").state.draft.pickup)
    }

    @Test
    fun `endereco novo bairro cidade e roca nao viram detalhe`() {
        for (text in listOf(
            "to no centro", "to na rua bahia 50, santa rita", "to no mercado do centro", "to no posto no centro", "to em araguari", "to na igreja em araguari",
            "to na fazenda do joao", "to na rodoviaria", "to na escola do bairro planalto", "to no mercado, bairro planalto",
        )) {
            val state = last("quero uma moto", street, "boa vista", text).state
            assertFalse("$text ${state.draft}", state.draft.pickup.startsWith("Rua Goias, 120, Vila Nova, "))
            assertTrue("$text $state", state.step != TalkStep.REVIEW || state.misses > 0 || state.draft.pickup != "Rua Goias, 120, Vila Nova")
        }
    }

    @Test
    fun `desistencia motos hora volta e troco nunca viram detalhe`() {
        val given = "rua c 30, santa rita"
        for (text in listOf("to no mercado cancela a moto", "to no mercado nao precisa mais", "to no mercado e nao quero mais", "to na casa 2 cancela")) {
            val state = last("quero uma moto", given, "boa vista", text).state
            assertEquals("$text $state", TalkStep.START to null, state.step to state.shownPriceCents)
        }
        for (said in listOf(listOf("to na casa 2, 2 motos"), listOf("to na casa 2, quero 2 motos pra boa vista"))) {
            assertEquals("$said", 2, last("quero uma moto", given, *said.toTypedArray()).state.draft.bikes)
        }
        for (said in listOf(listOf("to na casa 2 as 18h"), listOf("to na casa 2, vou pra boa vista as 18h"), listOf("boa vista", "to no mercado amanha as 8h"))) {
            assertTrue("$said", last("quero uma moto", given, *said.toTypedArray()).state.draft.scheduledAt != null)
        }
        assertTrue(last("quero uma moto", given, "boa vista", "to no mercado, ida e volta").state.draft.roundTrip)
        assertTrue(last("quero uma moto", given, "to na casa 2, vou pra boa vista ida e volta").state.draft.roundTrip)
        for (text in listOf("to na casa 2, troco pra 50", "to na casa 2, vou pra boa vista, troco pra 50")) {
            assertEquals(text, 5000L, last("quero uma moto", given, text).state.draft.changeForCents)
        }
    }

    @Test
    fun `detalhe com outro endereco ou nome de lugar nao sai pelo preco da rua dada`() {
        for (place in listOf(
            "na casa 45 da rua b", "no mercado na rua b 10", "no mercado da vila nova", "na igreja de celso bueno", "no posto da 365", "no posto da br 365", "na casa da minha mae",
            "no mercado do planalto", "no bar da fazenda", "na escola do assentamento", "no posto na saida pra uberlandia", "na casa grande", "na casa de campo",
        )) assertEquals(place, null, last("quero uma moto", "rua c 30, santa rita", "to $place, vou na boa vista").state.shownPriceCents)
    }

    @Test
    fun `outra busca depois do detalhe nao some`() {
        for (rest in listOf("quero ir da fazenda do joao pra boa vista", "quero ir de araguari pra boa vista", "preciso ir da rua b 10 pra boa vista", "quero uma encomenda da rua b 10 pra boa vista")) {
            assertEquals(rest, null, last("quero uma moto", "rua c 30, santa rita", "to no mercado, $rest").state.shownPriceCents)
        }
        assertEquals("Rua C, 30, Santa Rita", last("quero uma moto", "rua c 30, santa rita", "rua d 5", "fico na esquina da padaria").state.draft.pickup)
    }

    @Test
    fun `referencia do destino nao vai para a busca e quem repete nao fica preso no bairro`() {
        val state = last("quero uma moto", "rua c 30, santa rita", "rua d 5", "ta perto da escola").state
        assertEquals("Rua C, 30, Santa Rita", state.draft.pickup)
        assertEquals(TalkStep.HANDOFF, last("quero uma moto", "rua c 30", "to na porta", "to na porta", "to na porta", "to na porta").state.step)
    }

    private val templates = listOf(
        "quero uma moto|@ 50, bairro vila nova|boa vista|1", "quero uma moto|centro|@ 50, bairro vila nova|1", "quero uma moto na @ 50, bairro vila nova, pra boa vista|1",
        "quero uma moto da @ 50, bairro vila nova pra boa vista|1", "me busca na @ 50, bairro vila nova e me leva na boa vista|1", "quero ir do centro pra @ 50, vila nova|1",
        "quero ir pra @, 50, to no centro|1", "to na @ 50 vila nova, quero ir pra boa vista|1", "quero uma moto|@|vila nova|centro|1", "@ 50 pra boa vista|vila nova|1",
        "leva um documento da @ 50, vila nova pra boa vista|1", "quero uma moto|@ 50, vila nova|boa vista|to na casa 2|1",
    )

    @Test
    fun `rua para da o mesmo resultado que qualquer outra rua`() {
        fun run(template: String, name: String) = turns(*template.replace("@", name).split("|").toTypedArray()).map { t ->
            listOf(t.state.copy(draft = RideDraft()), t.state.draft.pickup, t.state.draft.dropoff, t.reply, t.effects).toString()
        }
        for (template in templates) {
            for ((para, other) in listOf("rua pará" to "rua goiá", "Rua Pará" to "Rua Goiá", "avenida pará" to "avenida goiá", "rua do pará" to "rua do goiá")) {
                assertEquals(template, run(template, other).map { it.replace("Goiá", "Pará").replace("goiá", "pará") }, run(template, para))
            }
            if ("@ 50" in template) assertEquals(template, run(template, "rua pará"), run(template, "rua para"))
        }
    }

    @Test
    fun `nome protegido nunca aparece`() {
        for (template in templates) {
            for (turn in turns(*template.replace("@", "rua para").split("|").toTypedArray())) assertFalse("$template $turn", turn.toString().contains("parah", ignoreCase = true))
        }
        for (turn in turns("leva uma encomenda", "documento", "rua c 30 centro", "boa vista", "maria na rua pará 50", "1", "1")) {
            assertFalse("$turn", turn.toString().contains("parah", ignoreCase = true))
        }
        val listed = ctx(places + Place("para", "Rua Pará", 2000), last = "Rua Pará, 50, Centro")
        for (turn in turns("quero uma moto", "rua pará", "centro", c = listed)) assertFalse(turn.toString(), turn.toString().contains("parah", ignoreCase = true))
        assertEquals(2000L, turns("quero ir do centro pra rua pará", c = listed).last().state.shownPriceCents)
    }

    @Test
    fun `a palavra para continua separando busca e destino`() {
        for (text in listOf(
            "moto na minha rua para 2 pessoas", "me pega na rua para o centro", "me pega na rua pará o centro", "to na rua para 15h", "quero ir da santa rita para boa vista",
            "me busca nessa rua para 50", "moto na rua para 2 motos", "me busca na praça para 7 da noite", "na praca para 8 e meia", "moto na rua para 10 de janeiro", "na rua para 7 da manhã", "to na rua para 50 reais", "pará de minas", "vou parar na rua",
        )) assertEquals(text, guardStreetPara(text))
        for (text in listOf("rua para 50", "Rua Para, 50", "av. para n 50", "rua pará", "rua para pra boa vista", "rua pará centro", "rua para numero 50")) {
            assertTrue(text, guardStreetPara(text).contains("Parah"))
        }
    }
}
