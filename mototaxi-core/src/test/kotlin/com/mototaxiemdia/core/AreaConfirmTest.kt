package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Bairro fora da lista só dá valor depois de um sim claro a "Bairro X, certo?". */
class AreaConfirmTest {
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

    private fun turnPrice(turn: TalkTurn) = turn.state.shownPriceCents

    @Test
    fun `bairro fora da lista pergunta antes de mostrar valor`() {
        val asked = say("quero uma moto", "centro", "mercado bom dia", "batuque")
        assertTrue(asked.reply, "Bairro Batuque, certo?" in asked.reply!!)
        assertEquals(null, turnPrice(asked))
        listOf("1", "sim", "ok", "isso", "é", "sim, batuque", "claro que sim", "blz").forEach {
            val yes = say("quero uma moto", "centro", "mercado bom dia", "batuque", it)
            assertEquals("$it: ${yes.reply}", TalkStep.REVIEW, yes.state.step)
            assertEquals("$it: ${yes.reply}", 900L, turnPrice(yes))
        }
    }

    @Test
    fun `bairro da lista segue sem pergunta`() {
        assertEquals(1500L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "boa vista")))
        assertEquals(1500L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "é na boa vista")))
        assertEquals(1000L, turnPrice(say("quero uma moto", "rua c 30, santa rita", "hospital")))
    }

    @Test
    fun `recado no lugar do bairro nunca vira valor`() {
        listOf("tenho 2 malas", "só tenho 50", "todo mundo conhece", "preciso de 2 capacetes", "pago 10").forEach { note ->
            val first = say("quero uma moto", "centro", "mercado bom dia", note)
            assertEquals("$note: ${first.reply}", null, turnPrice(first))
            listOf("oi?", "sou eu e minha filha", "to de blusa azul", note, "não", "acho que sim", "sim?").forEach { next ->
                val turn = say("quero uma moto", "centro", "mercado bom dia", note, next)
                assertEquals("$note | $next: ${turn.reply}", null, turnPrice(turn))
            }
        }
    }

    @Test
    fun `nao pergunta de novo uma vez e depois fica com a atendente`() {
        val no = say("quero uma moto", "centro", "mercado bom dia", "tenho 2 malas", "não")
        assertEquals(no.reply, TalkStep.ASK_DROPOFF_AREA, no.state.step)
        assertEquals(no.reply, "Mercado, 2 ref. Malas", no.state.draft.dropoff)
        assertEquals(1500L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "tenho 2 malas", "não", "boa vista")))
        assertEquals(900L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "tenho 2 malas", "não", "batuque", "sim")))
        val twice = say("quero uma moto", "centro", "mercado bom dia", "tenho 2 malas", "não", "batuque", "não")
        assertEquals(twice.reply, TalkStep.REVIEW, twice.state.step)
        assertEquals(twice.reply, null, turnPrice(twice))
    }

    @Test
    fun `outro nome troca o bairro e pergunta uma vez`() {
        assertEquals(1500L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "batuque", "não, é na boa vista")))
        val other = say("quero uma moto", "centro", "mercado bom dia", "batuque", "não, é vila esperança")
        assertTrue(other.reply, "Bairro Vila Esperança, certo?" in other.reply!!)
        assertTrue(other.state.draft.dropoff, "Batuque" !in other.state.draft.dropoff)
        assertEquals(900L, turnPrice(say("quero uma moto", "centro", "mercado bom dia", "batuque", "não, é vila esperança", "isso")))
    }

    @Test
    fun `a mensagem vai na observacao quando nao ha sim`() {
        val turn = say("quero uma moto", "centro", "mercado bom dia", "tenho 2 malas", "to de blusa azul")
        val note = originalMessageNote(turn.state.draft)
        assertEquals(turn.reply, TalkStep.REVIEW, turn.state.step)
        assertTrue(note, "to de blusa azul" in note)
        assertTrue(note, "#" !in note)
    }

    @Test
    fun `vale na busca na frase inteira e na encomenda`() {
        assertTrue("Bairro Batuque, certo?" in say("quero uma moto", "mercado bom dia", "batuque", "centro").reply!!)
        val both = say("quero uma moto", "rua goias 120, bairro vila nova", "rua d 5, bairro batuque")
        assertTrue(both.reply, "Bairro Vila Nova, certo?" in both.reply!!)
        val second = say("quero uma moto", "rua goias 120, bairro vila nova", "rua d 5, bairro batuque", "sim")
        assertTrue(second.reply, "Bairro Batuque, certo?" in second.reply!!)
        assertEquals(900L, turnPrice(say("quero uma moto", "rua goias 120, bairro vila nova", "rua d 5, bairro batuque", "sim", "sim")))
        // Confirmado uma vez, o mesmo bairro não se pergunta de novo.
        assertEquals(900L, turnPrice(say("quero uma moto", "rua goias 120, bairro vila nova", "rua d 5, bairro vila nova", "sim")))
    }

    @Test
    fun `vale na pergunta so de preco`() {
        val asked = say("quanto fica pro centro?", "tenho 2 malas")
        assertTrue(asked.reply, "R$" !in asked.reply!!)
        val yes = say("quanto fica pro centro?", "batuque", "sim")
        assertEquals(yes.reply, TalkStep.PRICE_SHOWN, yes.state.step)
        assertTrue(yes.reply, "R$" in yes.reply!!)
        assertTrue("R$" !in say("quanto fica pro centro?", "batuque", "acho que sim").reply!!)
        assertTrue("R$" !in say("quanto fica pro centro?", "batuque", "não").reply!!)
    }

    @Test
    fun `o nao com o bairro certo no meio da frase pergunta o bairro certo`() {
        listOf("errou, é no jardim américa", "não é esse não, é lá no jardim américa mesmo", "num é aí não, é no jardim américa").forEach {
            val turn = say("quero uma moto", "centro", "rua d 5, bairro batuque", it)
            assertTrue("$it: ${turn.reply}", "Bairro Jardim América, certo?" in turn.reply!!)
            assertEquals("$it: ${turn.state.draft.dropoff}", "Rua D, 5, Jardim América", turn.state.draft.dropoff)
        }
        // Lugar da lista no meio de outra conversa não dá valor sozinho.
        val mother = arrayOf("quero uma moto", "centro", "rua d 5, bairro batuque", "não, minha mãe mora na boa vista")
        assertEquals(null, turnPrice(say(*mother)))
        assertEquals(null, turnPrice(say(*mother, "acho que sim")))
    }

    @Test
    fun `insistir no recado nao e um sim`() {
        mapOf(
            "tenho duas malas" to listOf("é que tenho duas malas", "tenho duas malas mesmo", "que isso", "isso é o que", "certo só que", "por isso"),
            "todo mundo conhece" to listOf("é que todo mundo conhece", "claro que todo mundo conhece"),
            "é longe" to listOf("é longe"), "cachorro pequeno" to listOf("é cachorro pequeno"),
        ).forEach { (note, answers) ->
            answers.forEach {
                val turn = say("quero uma moto", "centro", "mercado", note, it)
                assertEquals("$note | $it: ${turn.reply}", null, turnPrice(turn))
                assertTrue("$note | $it: ${turn.reply}", "R$" !in say("quanto fica pro centro?", note, it).reply!!)
            }
        }
        assertTrue("R$" !in say("quanto fica pro centro?", "batuque", "que isso").reply!!)
        // "Socorroo é bairro daqui?" também não se responde repetindo o nome.
        val repeated = say("quero uma moto", "centro", "rua d 5", "socorroo", "é socorroo")
        assertEquals(repeated.reply, null, turnPrice(repeated))
        assertEquals(900L, turnPrice(say("quero uma moto", "centro", "rua d 5", "socorroo", "sim")))
    }

    @Test
    fun `recado curto durante a pergunta nao apaga o bairro certo`() {
        listOf("blusa azul", "cachorro pequeno", "capacete infantil", "de saia preta", "quanto tempo", "todo mundo conhece", "maria", "mariana",
            "leva um pacote grande", "não sei o nome", "não bate palma não", "não atendeu minha ligação").forEach { note ->
            val order = arrayOf("quero uma moto", "rua goias 120, vila nova", "boa vista", note)
            listOf(arrayOf("não"), arrayOf("acho que sim"), arrayOf("tenho 2 malas")).forEach { next ->
                val turn = generateSequence(say(*order, *next)) { talk.handle(it.state, TalkInput("não"), ctx) }.take(4).let { all ->
                    all.firstOrNull { it.state.step == TalkStep.REVIEW } ?: all.last()
                }
                val all = turn.state.draft.pickup + " " + originalMessageNote(turn.state.draft)
                assertTrue("$note | ${next.toList()}: $all", "vila nova" in all.lowercase())
                assertEquals("$note | ${next.toList()}: ${turn.reply}", null, turnPrice(turn))
            }
        }
    }

    @Test
    fun `bairro confirmado nao volta atras com recado nenhum`() {
        val order = arrayOf("quero uma moto", "centro", "rua d 5, bairro batuque", "não, é vila esperança", "sim")
        listOf("to do lado de fora", "leva no colo", "portao verde", "casa amarela", "perto da igreja", "to de blusa azul na boa vista", "não").forEach {
            val turn = say(*order, it)
            assertEquals("$it: ${turn.reply}", "Rua D, 5, Vila Esperança", turn.state.draft.dropoff)
        }
    }

    @Test
    fun `nome novo sem o sim vai na observacao com as palavras da pessoa`() {
        val order = arrayOf("quero uma moto", "centro", "rua d 5, bairro batuque")
        listOf("não, é vila esperança", "não bate palma não").forEach { said ->
            val turn = say(*order, said, "to do lado de fora").let { if (it.state.step == TalkStep.REVIEW) it else talk.handle(it.state, TalkInput("não"), ctx) }
            assertEquals("$said: ${turn.reply}", "Rua D, 5, Bairro Batuque" to null, turn.state.draft.dropoff to turnPrice(turn))
            assertTrue("$said: ${originalMessageNote(turn.state.draft)}", said in originalMessageNote(turn.state.draft))
        }
    }

    @Test
    fun `a resposta de um bairro nao mexe no outro endereco`() {
        listOf("entrega na portaria", "entrega na mao dela", "leva na mao", "leva no colo").forEach {
            val parcel = say("quero mandar uma encomenda", "documento", "rua goias 120, vila nova", "rua d 5, santa rita", "maria", "1", it)
            assertEquals("$it: ${parcel.reply}", "Rua Goias, 120, Vila Nova" to "Rua D, 5, Santa Rita", parcel.state.draft.pickup to parcel.state.draft.dropoff)
            assertEquals("$it: ${parcel.reply}", null, turnPrice(parcel))
            val note = originalMessageNote(parcel.state.draft)
            if (parcel.state.step == TalkStep.REVIEW) assertTrue("$it: $note", it in note)
        }
    }

    @Test
    fun `rua numero e complemento ditos com o bairro ficam depois do nao`() {
        listOf("rua d 5, bairro batuque" to "Rua D, 5", "casa 2, vila nova" to "casa 2", "apto 3, bairro vila nova" to "apto 3", "numero 80, bairro batuque" to "80").forEach { (answer, kept) ->
            listOf("não, é na boa vista", "não", "não, é vila esperança", "boa vista", "talvez", "errado").forEach { next ->
                val turn = say("quero uma moto", "centro", "mercado", answer, next)
                assertTrue("$answer | $next: ${turn.reply}", turn.state.draft.dropoff.let { it.contains(kept, ignoreCase = true) && it.startsWith("Mercado") })
                val from = say("quero uma moto", "mercado", answer, "centro", next)
                assertTrue("$answer | $next: ${from.reply}", from.state.draft.pickup.let { it.contains(kept, ignoreCase = true) && it.startsWith("Mercado") })
            }
        }
        val full = say("quero uma moto", "centro", "mercado", "rua d 5, bairro batuque", "não, é na boa vista")
        assertEquals(full.reply, "Mercado, Rua D, 5, Bairro Boa Vista" to 1500L, full.state.draft.dropoff to turnPrice(full))
    }

    @Test
    fun `o nao tira o nome do bairro e nunca o da rua`() {
        listOf(
            "bairro sao jose, rua sao jose 10" to "Rua Sao Jose, 10",
            "bairro batuque, rua batuque 10" to "Rua Batuque, 10",
            "bairro rosa, rua rosangela 10" to "Rua Rosangela, 10",
            "bairro b, rua bahia 10" to "Rua Bahia, 10",
            "rua batuque 10, bairro batuque" to "Rua Batuque, 10",
            "bairro batuque, rua d 5" to "Rua D, 5",
        ).forEach { (answer, street) ->
            val turn = say("quero uma moto", "centro", answer, "não, é na boa vista")
            assertEquals("$answer: ${turn.reply}", "$street, Bairro Boa Vista" to 1500L, turn.state.draft.dropoff to turnPrice(turn))
            val placed = say("quero uma moto", "centro", "mercado", answer, "não, é na boa vista")
            assertEquals("$answer: ${placed.reply}", "Mercado, $street, Bairro Boa Vista" to 1500L, placed.state.draft.dropoff to turnPrice(placed))
            val from = say("quero uma moto", answer, "centro", "não", "xaxim")
            assertEquals("$answer: ${from.reply}", "$street, Bairro Xaxim", from.state.draft.pickup)
            assertTrue("$answer: ${from.reply}", "Bairro Xaxim, certo?" in from.reply!!)
        }
    }

    @Test
    fun `quanto fica mostra o valor depois do sim nos dois sentidos`() {
        listOf(
            arrayOf("quanto fica do centro pra vila operaria?"), arrayOf("quanto fica da vila operaria pro centro?"),
            arrayOf("quanto fica pra jardim europa?", "centro"), arrayOf("menu", "3", "centro", "batuque"), arrayOf("menu", "3", "batuque", "centro"),
        ).forEach { asked ->
            listOf("1", "sim").forEach { yes ->
                val turn = say(*asked, yes)
                assertEquals("${asked.toList()}: ${turn.reply}", TalkStep.PRICE_SHOWN, turn.state.step)
                assertTrue("${asked.toList()}: ${turn.reply}", "R$ 9,00" in turn.reply!! && "Centro" in turn.reply!!)
            }
            listOf("não sei", "tenho 2 malas", "acho que sim").forEach { assertTrue("$it", "R$" !in say(*asked, it).reply.orEmpty()) }
        }
        // Os dois de fora da lista: um sim para cada.
        val two = arrayOf("quanto fica da vila operaria pra jardim europa?", "sim")
        assertTrue("R$" !in say(*two).reply!!)
        assertTrue(say(*two, "sim").reply!!, "R$ 9,00" in say(*two, "sim").reply!!)
    }

    @Test
    fun `sim inteiro so de confirmacao cortesia e risada da o valor`() {
        val order = arrayOf("quero uma moto", "centro", "rua b 7", "batuque")
        listOf(
            "1", "sim kkk", "tá bom", "ok obrigado", "isso mesmo", "pode ser", "pode mandar", "pode vir", "certinho", "é esse mesmo", "é lá mesmo", "fechou", "sim obrigada", "isso ai",
            "ta certo sim", "isso mesmo obrigada viu", "certinho valeu demais", "exato, pode mandar", "é esse mesmo kkk", "sim senhor, Deus abençoe", "perfeito", "opa, é sim", "sim, muito obrigada", "sim 🙏", "sim 😂😂", "com certeza", "pode mandar sim 👍🏽",
        ).forEach {
            val turn = say(*order, it)
            assertEquals("$it: ${turn.reply}", 900L, turnPrice(turn))
            assertEquals(it, "", originalMessageNote(turn.state.draft))
        }
    }

    @Test
    fun `sim com qualquer outra coisa junto fica sem valor e vai na observacao`() {
        val extras = listOf(
            "manda amanhã", "amanhã cedo", "hoje à noite", "de manhã", "daqui a pouco", "semana que vem", "às 18h", "agora", "já", "logo", "tô com pressa", "corre que tô atrasada",
            "minha filha também", "minha amiga também precisa", "2 motos", "7 motos", "só uma moto", "troco pra 50", "pago no pix", "sou cadeirante", "tô de muleta", "tem cachorro bravo",
            "traz capacete", "quero mandar uma encomenda", "traz minha mãe", "desculpa, é morro alto", "só que não sei", "mas é na boa vista", "na rua d 9", "na minha tia", "azul", "barro branco", "jajá", "com senhora", "mandar moça", "vir no senhor",
        )
        for (start in listOf("sim", "isso mesmo", "certinho", "1")) for (extra in extras) for (order in listOf(
            arrayOf("quero uma moto", "centro", "rua b 7", "batuque"), arrayOf("quero uma moto", "rua b 7", "batuque", "centro"), arrayOf("quero mandar uma encomenda", "um documento", "centro", "rua b 7", "batuque", "maria", "1"),
        )) {
            val before = say(*order)
            assertEquals(TalkStep.CONFIRM_AREA, before.state.step)
            val said = "$start, $extra"
            val turn = say(*order, said)
            assertTrue("$said: ${turn.reply}", turnPrice(turn) == null && "Valor: R$" !in turn.reply.orEmpty())
            // Nunca some calado: ou está na observação, ou entrou no pedido, ou o robô perguntou de novo.
            val d = turn.state.draft
            val kept = splitWords(extra).all { it in splitWords(originalMessageNote(d)) } || turn.state.step != TalkStep.REVIEW ||
                d.scheduledAt != null || d.pickup != before.state.draft.pickup || d.dropoff != before.state.draft.dropoff
            assertTrue("$said sumiu: ${turn.reply} / ${originalMessageNote(d)}", kept)
        }
        val order = arrayOf("quero uma moto", "centro", "rua b 7", "batuque")
        for (said in listOf("99", "18:30", "sim, mandar moça", "sim 👎", "isso com senhora", "mandar vir", "ah não", "não, querida", "não amigo", "não obrigada", "sim, não", "fechou não", "👎", "1 🚫", "5")) say(*order, said).let {
            assertNull(said, turnPrice(it))
            assertTrue("$said: ${originalMessageNote(it.state.draft)}", said in originalMessageNote(it.state.draft))
        }
        listOf("sim?", "sim ou não", "acho que sim", "pode repetir", "pode ser lá", "isso pesa muito", "sim, batuque não", "quase isso", "tá bom de chuva", "bom", "obrigada", "certo que não", "manda o motoqueiro ou não", "sim 👎", "sim 🐶", "sim jajá")
            .forEach { assertTrue("$it: ${say(*order, it).reply}", turnPrice(say(*order, it)) != 900L) }
    }

    @Test
    fun `recado inofensivo com o resumo na tela nao tira o valor`() {
        val order = arrayOf("quero uma moto", "rua c 30, santa rita", "boa vista")
        listOf(
            "vou sozinha", "tem desconto?", "a rua é de terra", "tá chovendo aqui", "portão verde", "a casa é amarela", "tem cachorro bravo", "traz capacete", "meu marido vai pagar",
            "tô com uma sacola", "meu celular tá sem bateria", "é a primeira vez que peço", "vem devagar",
        ).forEach {
            val turn = say(*order, it)
            assertEquals("$it: ${turn.reply}", Triple("Rua C, 30, Santa Rita", "Boa Vista", 1500L), Triple(turn.state.draft.pickup, turn.state.draft.dropoff, turnPrice(turn)))
            assertTrue("$it: ${originalMessageNote(turn.state.draft)}", it in originalMessageNote(turn.state.draft))
        }
    }

    @Test
    fun `com lugar ou duvida do endereco o recado continua tirando o valor`() {
        val order = arrayOf("quero uma moto", "rua c 30, santa rita", "boa vista")
        listOf(
            "tô com minha mãe na UPA", "errei, é na rua b 10", "não é lá não, é outra casa", "casa da maria", "na minha tia", "tô na casa da minha mãe", "batuque", "mercado do zé", "portão verde da oficina",
            "a rua é goias", "número 45", "antes passa na minha tia", "vila esperança", "morro azul", "fica no morro alto", "casa amarela", "é no barro preto", "paciência", "a rua é graça", "minha mochila tá no mercadinho", "tô no serviço",
        ).forEach {
            val turn = say(*order, it)
            assertTrue("$it: ${turn.reply}", turnPrice(turn) != 1500L || turn.state.draft.pickup != "Rua C, 30, Santa Rita" || turn.state.draft.dropoff != "Boa Vista")
        }
    }

    @Test
    fun `sim adiantado volta a pergunta`() {
        val asked = say("quero uma moto", "centro", "mercado", "batuque").state
        listOf("1", "isso mesmo", "é", "claro", "uhum", "s", "simm", "sim, batuque").forEach {
            val turn = talk.handle(asked, TalkInput(it), ctx.copy(screenDelivered = false))
            assertEquals("$it: ${turn.reply}", TalkStep.CONFIRM_AREA, turn.state.step)
        }
    }

    @Test
    fun `troca clara de endereco durante a pergunta vale e e avisada`() {
        val asked = arrayOf("quero uma moto", "rua goias 120, vila nova", "boa vista")
        val go = say(*asked, "vou pra rodoviaria")
        assertEquals(go.reply, "Rodoviária", go.state.draft.dropoff)
        assertTrue(go.reply, "Destino agora: Rodoviária" in go.reply!!)
        assertEquals(1000L, turnPrice(say(*asked, "vou pra rodoviaria", "sim")))
        val from = say(*asked, "me busca na rua b 10, santa rita")
        assertEquals(from.reply, "Rua B, 10, Santa Rita" to 1500L, from.state.draft.pickup to turnPrice(from))
        val detail = say(*asked, "to na casa 2")
        assertTrue(detail.state.draft.pickup, "casa 2" in detail.state.draft.pickup && "Vila Nova" in detail.state.draft.pickup)
        listOf("to de blusa azul", "to na porta de blusa azul", "to com minha mae na upa").forEach {
            val turn = say(*asked, it)
            assertEquals("$it: ${turn.reply}", "Rua Goias, 120, Vila Nova" to "Boa Vista", turn.state.draft.pickup to turn.state.draft.dropoff)
        }
    }

    @Test
    fun `desistir e chamar a atendente valem durante a pergunta`() {
        val asked = arrayOf("quero uma moto", "centro", "mercado bom dia", "batuque")
        assertEquals(TalkStep.START, say(*asked, "cancelar").state.step)
        assertEquals(TalkStep.START, say(*asked, "não quero mais").state.step)
        assertEquals(TalkStep.HANDOFF, say(*asked, "atendente").state.step)
        assertEquals(TalkStep.HANDOFF, say(*asked, "quero falar com uma pessoa").state.step)
        assertEquals(TalkStep.ASK_DROPOFF, say(*asked, "voltar").state.step)
    }

    @Test
    fun `cada lado tem uma segunda chance`() {
        val order = arrayOf("quero uma moto", "rua goias 120, bairro vila nova", "rua d 5, bairro batuque", "não", "vila esperança", "sim")
        assertTrue("Bairro Batuque, certo?" in say(*order).reply!!)
        val again = say(*order, "não")
        assertEquals(again.reply, TalkStep.ASK_DROPOFF_AREA, again.state.step)
        assertEquals(1500L, turnPrice(say(*order, "não", "boa vista")))
    }

    @Test
    fun `resposta que nao e bairro nao entra no endereco`() {
        listOf("talvez", "tá errado", "acho que sim", "pode repetir").forEach {
            val turn = say("quero uma moto", "centro", "rua d 5, bairro batuque", it)
            assertEquals("$it: ${turn.reply}", null, turnPrice(turn))
            assertTrue("$it: ${turn.state.draft.dropoff}", turn.state.draft.dropoff.startsWith("Rua D, 5") && it !in turn.state.draft.dropoff.lowercase())
            assertEquals("$it: ${turn.reply}", TalkStep.PRICE_ASK, say("quanto fica pro centro?", "batuque", it).state.step)
        }
    }

    @Test
    fun `quem nega de qualquer jeito deixa a negacao na observacao`() {
        listOf("esse não", "moça, não", "certo não", "é não", "tá certo não", "é esse não", "isso não", "bairro errado").forEach {
            val turn = say("quero uma moto", "centro", "mercado bom dia", "batuque", it)
            assertEquals("$it: ${turn.reply}", null, turnPrice(turn))
            if (turn.state.step == TalkStep.REVIEW) assertTrue("$it: ${originalMessageNote(turn.state.draft)}", it in originalMessageNote(turn.state.draft))
        }
        // O "não" claro continua perguntando o bairro outra vez.
        listOf("não", "não, moça", "2", "errado").forEach { assertEquals(it, TalkStep.ASK_DROPOFF_AREA, say("quero uma moto", "centro", "mercado bom dia", "batuque", it).state.step) }
    }

    @Test
    fun `o estado guardado continua a mesma pergunta`() {
        val asked = say("quero uma moto", "centro", "mercado bom dia", "batuque")
        assertEquals(asked.state, TalkStateCodec.fromMap(TalkStateCodec.toMap(asked.state)))
    }
}
