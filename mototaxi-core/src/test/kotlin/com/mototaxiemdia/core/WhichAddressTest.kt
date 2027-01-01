package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Com a busca já dada, outro endereço ou uma encomenda na frase viram pergunta, e nunca um preço escolhido pelo robô. */
class WhichAddressTest {
    private val places = listOf(
        Place("centro", "Centro", 700), Place("santa-rita", "Santa Rita", 1000), Place("boa-vista", "Boa Vista", 1500),
        Place("rodoviaria", "Rodoviária", 1000), Place("hospital", "Hospital", 1000), Place("mercado", "Mercado Central", 2500),
    )
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900)
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val now = ZonedDateTime.of(2026, 12, 31, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()
    private val ctx = TalkContext(settings, hours, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })
    private val ride = arrayOf("quero uma moto", "rua c 30, santa rita")
    private val street = "Rua C, 30, Santa Rita"

    private fun last(vararg said: String): TalkTurn {
        var turn = TalkTurn(TalkState(), null)
        // O estado passa pelo banco entre uma mensagem e outra.
        for (text in said) turn = RideTalk().handle(TalkStateCodec.fromMap(TalkStateCodec.toMap(turn.state))!!, TalkInput(text), ctx)
        return turn
    }

    private fun after(vararg said: String) = last(*ride, *said)

    @Test
    fun `outro lugar de busca vira pergunta antes de qualquer preco`() {
        for (said in listOf(
            "to no mercado", "to no mercado da vila nova", "to na casa da minha mae", "to no trabalho",
            "ela ta la no mercado central", "minha mae ta na praca da matriz",
            "quero que busque minha mae na fazenda do joao e leve pra boa vista",
            "quero ir da fazenda do joao pra boa vista", "quero ir de araguari pra boa vista", "me leva da rodoviaria pra boa vista",
            "quero ir pra boa vista saindo da casa da maria",
            "busca ele no boa vista rua do cedro 3",
        )) {
            for (turn in listOf(after(said), after("boa vista", said))) {
                assertEquals(said, TalkStep.ASK_WHICH, turn.state.step)
                assertNull(said, turn.state.shownPriceCents)
                assertEquals(said, street, turn.state.draft.pickup)
                assertTrue(said, turn.reply!!.contains("Onde o motoqueiro busca?") && turn.reply!!.contains(street))
            }
        }
    }

    @Test
    fun `a escolha vale para a busca e o resto da frase nao some`() {
        val question = "quero 2 motos, quero ir da rodoviaria pra boa vista"
        val kept = after(question, "1").state
        assertEquals(listOf(street, "Boa Vista", 2), kept.draft.run { listOf(pickup, dropoff, bikes) })
        val changed = after(question, "2").state
        assertEquals(listOf("Rodoviária", "Boa Vista", 2), changed.draft.run { listOf(pickup, dropoff, bikes) })
        assertEquals(TalkStep.REVIEW, changed.step)
        assertNull(changed.which)
        assertEquals("Mercado Central", after("boa vista", "to no mercado", "no mercado central").state.draft.pickup)
        assertEquals(street, after("boa vista", "to no mercado", "voltar").state.draft.pickup)
    }

    @Test
    fun `fazenda e outra cidade escolhidas ficam sem preco`() {
        for (said in listOf("quero que busque minha mae na fazenda do joao e leve pra boa vista", "quero ir de araguari pra boa vista")) {
            val turn = after(said, "2")
            assertNull(said, turn.state.shownPriceCents)
            assertEquals(said, "Boa Vista", turn.state.draft.dropoff)
            assertTrue(said, turn.state.draft.pickup != street)
        }
    }

    @Test
    fun `resposta que nao escolhe repete a pergunta e depois chama a atendente`() {
        val first = after("to no mercado", "sei la moco")
        assertEquals(TalkStep.ASK_WHICH, first.state.step)
        assertEquals(TalkStep.HANDOFF, after("to no mercado", "hum hum", "hum hum", "hum hum").state.step)
        assertEquals(TalkStep.HANDOFF, after("to no mercado", "quero falar com a atendente").state.step)
        assertTrue(after("to no mercado", "cancelar").state.draft.pickup.isBlank())
    }

    @Test
    fun `busca dita com todas as letras troca sem perguntar`() {
        assertEquals("Centro", after("boa vista", "to no centro").state.draft.pickup)
        val brother = after("eh pra buscar meu irmao na rodoviaria e levar pra boa vista").state
        assertEquals(listOf("Rodoviária", "Boa Vista", TalkStep.REVIEW), listOf(brother.draft.pickup, brother.draft.dropoff, brother.step))
        assertEquals(TalkStep.ASK_WHICH, after("tem como buscar minha tia na praca da matriz?").state.step)
        // Na pergunta do destino, "tô no hospital" não pode virar o destino.
        assertEquals(TalkStep.ASK_WHICH, after("to no hospital").state.step)
        assertEquals(TalkStep.REVIEW, after("boa vista", "me busca na rodoviaria").state.step)
    }

    @Test
    fun `destino e recado nao viram pergunta de busca`() {
        for (said in listOf(
            "vou pegar minha filha no colegio da boa vista", "quero ir de moto pra boa vista", "to com pressa, vou pra boa vista", "to no aguardo", "to na boa", "quanto fica da rodoviaria pra boa vista?",
            "vem me buscar, vou na feira da boa vista", "boa vista, minha mae ta me esperando na porta", "fico esperando na porta", "mercado da vila nova",
        )) {
            assertTrue(said, after(said).state.step != TalkStep.ASK_WHICH)
        }
    }

    @Test
    fun `casa 2 sozinho pergunta de onde e`() {
        val asked = after("casa 2")
        assertEquals(TalkStep.ASK_WHICH, asked.state.step)
        val pickup = after("casa 2", "1").state
        assertEquals(listOf("$street, casa 2", "", TalkStep.ASK_DROPOFF), listOf(pickup.draft.pickup, pickup.draft.dropoff, pickup.step))
        val dropoff = after("casa 2", "2").state
        assertEquals(listOf(street, TalkStep.ASK_DROPOFF_AREA), listOf(dropoff.draft.pickup, dropoff.step))
        assertTrue(dropoff.draft.dropoff.equals("casa 2", ignoreCase = true))
    }

    @Test
    fun `encomenda no meio da corrida pergunta se a pessoa vai junto`() {
        for (said in listOf("quero mandar uma encomenda pra boa vista", "leva um documento pra boa vista", "preciso mandar um remedio pra boa vista")) {
            assertEquals(said, TalkStep.ASK_WHICH, after(said).state.step)
            val parcel = after(said, "1").state
            assertEquals(said, RideKind.PARCEL, parcel.draft.kind)
            assertEquals(said, listOf(street, "Boa Vista"), listOf(parcel.draft.pickup, parcel.draft.dropoff))
            val person = after(said, "2").state
            assertEquals(said, listOf(RideKind.PASSENGER, "Boa Vista", TalkStep.REVIEW), listOf(person.draft.kind, person.draft.dropoff, person.step))
        }
        val otherPlace = after("pega um remedio na farmacia do centro e leva pra boa vista", "1")
        assertEquals(WhichKind.PICKUP, otherPlace.state.which?.kind)
        assertEquals(TalkStep.ASK_WHICH, after("boa vista", "busque uma marmita no restaurante").state.step)
    }

    @Test
    fun `parada no caminho aparece no resumo e fica sem preco`() {
        for (said in listOf(
            "vou pra boa vista passando na usina", "boa vista, passa na padaria antes", "vou na usina e depois boa vista", "boa vista mas para na farmacia",
            "vou no centro e volto na boa vista", "vou pra boa vista. na volta passa no centro", "centro, na volta a gente para na padaria",
        )) {
            val turn = after(said)
            assertEquals(said, TalkStep.REVIEW, turn.state.step)
            assertNull(said, turn.state.shownPriceCents)
        }
        val added = after("boa vista", "passa na padaria antes")
        assertEquals("Boa Vista, passa na padaria antes", added.state.draft.dropoff)
        assertNull(added.state.shownPriceCents)
        assertNotNull(after("boa vista").state.shownPriceCents)
        assertNotNull(after("rua d 5 depois do mercado, boa vista").state.shownPriceCents)
    }

    @Test
    fun `rua para sem numero antes do bairro e o nome da rua`() {
        for (said in listOf("rua para bairro vila nova", "na rua para bairro vila nova", "to na rua para, bairro vila nova")) {
            val state = last("quero uma moto", said, "centro").state
            assertTrue(said, state.draft.pickup.contains("Rua Pará") && state.draft.pickup.contains("Vila Nova"))
            assertEquals(said, "Centro", state.draft.dropoff)
        }
        assertEquals("Centro", last("quero uma moto", "da minha rua para o centro").state.draft.dropoff)
        // A dúvida guardada também volta com o nome certo.
        val which = after("quero ir da casa do ze na rua para 50 pra boa vista")
        assertTrue(!which.toString().contains("Parah"))
    }

    @Test
    fun `povoado que cita a rodoviaria no caminho nao ganha o preco dela`() {
        assertNull(after("rua d 5", "no povoado do jatoba, passa a rodoviaria e segue mais 12 km").state.shownPriceCents)
        for (said in listOf("nao achei na lista", "nao tem bairro nessa opcao ai kkk")) assertEquals(said, TalkStep.ASK_DROPOFF, after(said).state.step)
        assertNull(after("vila da ponte, na cidadezinha vizinha").state.shownPriceCents)
    }

    @Test
    fun `hora motos volta e troco sobrevivem a pergunta`() {
        val house = "to na casa da maria, quero 2 motos pra boa vista amanha as 8h, troco pra 50"
        for (answer in listOf("1", "2")) {
            val draft = after(house, answer, "centro").state.draft
            assertEquals(answer, listOf(2, 5000L, "Boa Vista"), listOf(draft.bikes, draft.changeForCents, draft.dropoff))
            assertNotNull(answer, draft.scheduledAt)
        }
        assertTrue(after("to na casa da maria, vou pra boa vista ida e volta", "2", "centro").state.run { draft.roundTrip && shownPriceCents == null })
        for (said in listOf("busca minha mae na fazenda do joao hoje as 18h", "quero mandar uma encomenda hoje as 18h", "to no trabalho as 18h")) {
            for (answer in listOf("1", "2")) assertNotNull("$said $answer", after(said, answer).state.draft.scheduledAt)
        }
        // Hora que não deu para entender: pergunta, e nunca manda a moto para já.
        val unclear = after("busca minha mae na fazenda do joao amanha cedo", "2").state
        assertEquals(listOf(TalkStep.ASK_WHEN, "Fazenda do Joao"), listOf(unclear.step, unclear.draft.pickup))
    }

    @Test
    fun `pagamento hora e a propria casa nao sao parada`() {
        for (said in listOf("passa em 10 minutos", "passa em meia hora", "pode passar na minha casa as 18h")) {
            val state = after("boa vista", said).state
            assertEquals(said, listOf("Boa Vista", 1500L), listOf(state.draft.dropoff, state.shownPriceCents))
            assertNotNull(said, state.draft.scheduledAt)
        }
        for (said in listOf("passa no cartao", "passo no pix", "pode passar na maquininha")) assertEquals(said, "Boa Vista", after("boa vista", said).state.draft.dropoff)
        assertEquals("Boa Vista" to 1500L, after("passa aqui em casa e me leva na boa vista").state.run { draft.dropoff to shownPriceCents })
        for (said in listOf("vou parar no centro", "parada no centro")) assertEquals(said, "Centro", after(said).state.draft.dropoff)
    }

    @Test
    fun `parada avisada nunca grava o preco de ir direto`() {
        for (said in listOf("para na padaria", "para no mercado rapidinho", "para no centro antes de ir", "da uma parada no centro", "encosta na padaria", "passa na padaria antes, 2 motos")) {
            val shown = after("boa vista", said)
            assertTrue(said, shown.reply!!.contains("Com parada no caminho"))
            assertNull(said, shown.state.shownPriceCents)
            assertEquals(said, listOf<Long?>(null), after("boa vista", said, "1").effects.filterIsInstance<TalkEffect.CreateRides>().map { it.priceCents })
        }
        assertEquals("Boa Vista" to 1500L, after("boa vista", "passa na padaria antes", "nao precisa mais passar").state.run { draft.dropoff to shownPriceCents })
    }

    @Test
    fun `escolha dita do jeito de falar`() {
        for (said in listOf("o 2", "a de baixo", "a segunda", "mercado central")) assertEquals(said, "Mercado Central", after("boa vista", "to no mercado", said).state.draft.pickup)
        for (said in listOf("nao vou", "so ela", "nao, so a encomenda")) assertEquals(said, RideKind.PARCEL, after("boa vista", "quero mandar uma encomenda", said).state.draft.kind)
        assertEquals(RideKind.PASSENGER, after("boa vista", "quero mandar uma encomenda", "eu vou").state.draft.kind)
        assertEquals("Hospital", after("buscar minha mae no hospital", "3").state.draft.dropoff)
    }

    @Test
    fun `lugar da lista dito pela metade mostra o nome inteiro na pergunta`() {
        val withSquare = ctx.copy(places = places + Place("praca", "Praça da Matriz", 1200))
        for (before in listOf(listOf(*ride), listOf(*ride, "boa vista"))) {
            var turn = TalkTurn(TalkState(), null)
            for (text in before + "to na praca") turn = RideTalk().handle(turn.state, TalkInput(text), withSquare)
            assertEquals(TalkStep.ASK_WHICH, turn.state.step)
            assertTrue(turn.reply!!, turn.reply!!.contains("Praça da Matriz"))
        }
    }

    @Test
    fun `encomenda com outro lugar de busca pergunta tambem onde busca`() {
        for (said in listOf("busca um documento na fazenda do joao", "quero mandar uma encomenda pra boa vista, pega na fazenda do joao", "quero mandar um documento pra boa vista, busca na rua b 10")) {
            for (who in listOf("1", "2")) {
                val asked = after(said, who).state
                assertEquals("$said $who", WhichKind.PICKUP, asked.which?.kind)
                assertTrue("$said $who", after(said, who, "2").state.draft.pickup.contains(if ("rua b" in said) "Rua B, 10" else "Fazenda do Joao"))
                if ("boa vista" in said) assertEquals("$said $who", "Boa Vista", after(said, who, "1").state.draft.dropoff)
            }
        }
    }

    @Test
    fun `resposta escrita nao troca a busca por engano`() {
        val question = "to no trabalho, vou pra boa vista"
        assertEquals(street, after(question, "rua c").state.draft.pickup)
        // Endereço novo, recado ou rua sem nome não escolhem nada: a pergunta volta.
        for (said in listOf("rua b 10 as 18h", "rua b 10, 2 motos", "rua nao sei", "na rua de casa")) {
            val state = after(question, said).state
            assertEquals(said, listOf(TalkStep.ASK_WHICH, street), listOf(state.step, state.draft.pickup))
        }
        for (said in listOf("vou no hospital", "vou pro hospital", "quero ir no hospital", "e pra la que eu vou")) {
            val state = after("minha mae ta no hospital", said).state
            assertEquals(said, listOf(street, "Hospital"), listOf(state.draft.pickup, state.draft.dropoff))
        }
        for (said in listOf("nao, eu vou", "nao eu vou junto", "nao so a encomenda, eu tambem", "eu vou")) {
            assertEquals(said, RideKind.PASSENGER, after("boa vista", "quero mandar uma encomenda", said).state.draft.kind)
        }
        for (said in listOf("eu nao vou", "nao vou junto", "vou nao")) assertEquals(said, RideKind.PARCEL, after("boa vista", "quero mandar uma encomenda", said).state.draft.kind)
    }

    @Test
    fun `sobra da frase que nao e destino nao vira destino`() {
        for (said in listOf("to na casa da maria para 2 pessoas", "to na casa da maria, quero uma moto", "to na casa da maria, quero ir agora")) {
            assertEquals(said, listOf("", TalkStep.ASK_DROPOFF), after(said, "1").state.run { listOf(draft.dropoff, step) })
            assertEquals(said, "Boa Vista", after("boa vista", said, "1").state.draft.dropoff)
        }
    }

    @Test
    fun `lugar da encomenda aparece mesmo com troco volta ou motos na frase`() {
        val extras = listOf("", ", troco pra 50", ", ida e volta", ", 2 motos", ", 2 motos, troco pra 50", " amanha as 8h, troco pra 50")
        for (extra in extras) for (who in listOf("1", "2")) {
            val said = "busca um documento na fazenda do joao$extra"
            val name = "$said $who"
            val asked = after(said, who).state
            assertEquals(name, WhichKind.PICKUP, asked.which?.kind)
            val chosen = after(said, who, "2").state
            assertTrue(name, chosen.draft.pickup.startsWith("Fazenda do Joao"))
            if ("troco" in extra) assertEquals(name, 5000L, chosen.draft.changeForCents)
            if ("2 motos" in extra) assertEquals(name, 2, chosen.draft.bikes)
            if ("volta" in extra) assertTrue(name, chosen.draft.roundTrip)
            if ("amanha" in extra) assertNotNull(name, chosen.draft.scheduledAt)
        }
        // Com o resumo na tela, a busca nova aparece nele ou é perguntada: nunca some.
        for (extra in extras) for (thing in listOf("busca um documento na fazenda do joao", "pega um remedio na farmacia")) for (who in listOf("1", "2")) {
            val first = after("boa vista", thing + extra).state
            val state = if (first.step == TalkStep.REVIEW) first else after("boa vista", thing + extra, who).state
            assertTrue("$thing$extra $who", state.which?.kind == WhichKind.PICKUP || state.draft.pickup != street)
        }
        assertEquals(WhichKind.PICKUP, after("boa vista", "quero mandar um documento, to na casa da maria", "2").state.which?.kind)
    }

    @Test
    fun `quem diz que vai ao lugar nunca muda a busca`() {
        for (said in listOf("me leva no hospital", "me leva pro hospital", "vou ao hospital", "quero ir ao hospital", "to indo pro hospital", "ir no hospital", "ate o hospital")) {
            val draft = after("minha mae ta no hospital", said).state.draft
            assertEquals(said, listOf(street, "Hospital"), listOf(draft.pickup, draft.dropoff))
        }
        for (said in listOf("nao vou pra la", "nao e pra la", "vou buscar ela la", "vou ver ela no hospital", "nao e no hospital", "depois do hospital")) {
            val state = after("minha mae ta no hospital", said).state
            assertEquals(said, listOf(TalkStep.ASK_WHICH, street, ""), listOf(state.step, state.draft.pickup, state.draft.dropoff))
        }
        for (said in listOf("2", "2 por favor", "o segundo", "no hospital", "ela ta no hospital", "hospital")) assertEquals(said, "Hospital", after("minha mae ta no hospital", said).state.draft.pickup)
        for (said in listOf("1", "o primeiro", "na rua c", "rua c 30 santa rita")) assertEquals(said, street, after("minha mae ta no hospital", said).state.draft.pickup)
    }

    /** Varredura: outro lugar de busca dito na conversa nunca some com preço na tela, salvo se a pessoa escolheu a rua já dada. */
    @Test
    fun `outro lugar de busca nunca some em silencio`() {
        val phrases = listOf(
            "busca um documento na fazenda do joao", "quero mandar uma encomenda, pega na fazenda do joao", "quero mandar um documento, to na fazenda do joao",
            "tem uma encomenda na fazenda do joao", "leva um documento da fazenda do joao pra boa vista", "minha mae ta na fazenda do joao",
            "busca minha mae na fazenda do joao e leva pra boa vista", "to aqui na fazenda do joao esperando", "quero que busque na fazenda do joao", "to saindo da fazenda do joao",
            "quero ir da fazenda do joao pra boa vista",
        )
        val extras = listOf("", ", troco pra 50", ", ida e volta", ", 2 motos", " as 18h", ", vou pagar no pix", ". to com pressa", ", 2 motos as 18h, troco pra 50")
        for (phrase in phrases) for (extra in extras) for (before in listOf(emptyArray(), arrayOf("boa vista"))) {
            for (answers in listOf(listOf(), listOf("2"), listOf("2", "2"), listOf("1", "2"))) {
                var state = after(*before, phrase + extra).state
                val name = "${before.toList()} $phrase$extra $answers"
                var kept = false
                val said = mutableListOf(phrase + extra)
                for (answer in answers) {
                    kept = kept || (state.which?.kind == WhichKind.PICKUP && answer == "1")
                    said += answer
                    state = after(*before, *said.toTypedArray()).state
                }
                val seen = "${state.draft.pickup} ${state.draft.dropoff} ${state.draft.parcelWhat}"
                if (state.shownPriceCents != null && !kept) assertTrue(name, "Fazenda" in seen)
            }
        }
    }

    @Test
    fun `destino dito antes da virgula nao se perde`() {
        for (place in listOf("hospital", "vou pro hospital", "rua d 5", "mercado central", "boa vista")) {
            for (tail in listOf("minha mae ta no quarto 5", "minha mae ta na casa do joao", "to no centro", "minha filha ta na loja da maria", "to saindo do trabalho")) {
                for (answer in listOf("1", "2", "3")) {
                    val first = after("$place, $tail").state
                    val state = if (first.step == TalkStep.ASK_WHICH) after("$place, $tail", answer).state else first
                    if (state.step == TalkStep.ASK_WHICH) continue
                    val word = place.substringAfter("pro ").split(' ').first()
                    assertTrue("$place, $tail / $answer: ${state.draft.dropoff}", word in state.draft.dropoff.lowercase())
                }
            }
        }
    }

    @Test
    fun `encomenda num lugar e entrega em outro cobra pelos dois`() {
        for (said in listOf("ta um documento na boa vista, entrega no centro", "tem uma encomenda na boa vista pra levar no centro", "tem uma encomenda na boa vista, leva pro centro", "tem uma encomenda na boa vista pra levar pro centro")) {
            val draft = after(said, "1", "2").state.draft
            assertEquals(said, listOf("Boa Vista", "Centro"), listOf(draft.pickup, draft.dropoff))
        }
    }

    /** Onde alguém está, ou um recado, nunca apaga o destino já respondido. */
    @Test
    fun `destino respondido so muda com ir levar ou pra`() {
        val fetches = listOf("busca minha mae no hospital", "pega minha filha na escola", "pega um remedio na farmacia", "minha mae ta no hospital", "to no mercado")
        val tails = listOf(", to no centro", " e eu to no centro", ", ela ta na portaria", ", ela ta na recepcao", ", eu to no trabalho", ", me liga no zap", ", me avisa no celular", ", ta no nome da maria", ", ela fica na entrada")
        for (fetch in fetches) for (tail in tails) for (answers in listOf(listOf(), listOf("1"), listOf("2"), listOf("1", "1"), listOf("2", "2"), listOf("2", "1"))) {
            val said = listOf("boa vista", fetch + tail) + answers
            val turn = after(*said.toTypedArray())
            val ride = turn.effects.filterIsInstance<TalkEffect.CreateRides>().firstOrNull()
            if (ride == null && turn.state.draft.pickup.isBlank()) continue
            val dropoff = ride?.draft?.dropoff ?: turn.state.draft.dropoff
            if (turn.state.step == TalkStep.ASK_DROPOFF) continue
            assertEquals("$said", "Boa Vista", dropoff)
        }
        assertEquals("Hospital, Ela Ta na Portaria", after("boa vista", "busca minha mae no hospital, ela ta na portaria", "2").state.draft.pickup)
        assertEquals("Centro", after("boa vista", "busca minha mae no hospital e leva pro centro", "2").state.draft.dropoff)
    }

    @Test
    fun `pedido com lugar antes da virgula guarda o lugar`() {
        for (said in listOf("uma moto rua d 5, minha mae ta na casa do joao", "uma moto no hospital, minha mae ta na maternidade")) {
            for (answer in listOf("1", "3")) {
                val first = after(said).state
                val state = if (first.step == TalkStep.ASK_WHICH) after(said, answer).state else first
                assertTrue("$said: ${state.draft.dropoff}", (if ("hospital" in said) "hospital" else "rua d") in state.draft.dropoff.lowercase())
            }
        }
    }

    /** O texto da busca vai inteiro para o motoqueiro: um corte errado apagaria a rua ou o nome do lugar. */
    @Test
    fun `nada do lugar de busca e cortado`() {
        for ((said, kept) in listOf(
            "busca minha mae no centro, ela ta na rua b 10" to "Rua B 10", "to no centro, estou na rua b 10" to "Rua B 10",
            "busca minha mae no campo da liga operaria" to "Campo da Liga Operaria", "busca minha mae no clube liga velha" to "Clube Liga Velha",
        )) {
            val pickup = after("boa vista", said, "2").state.draft.pickup
            assertTrue("$said: $pickup", splitWords(pickup).joinToString(" ").contains(splitWords(kept).joinToString(" ")))
        }
    }

    @Test
    fun `busca com dois lugares nunca cobra pelo mais barato`() {
        for (tail in listOf("ela vai no centro", "ela vai ficar no centro", "vamos no centro", "ela desce no centro", "levando no centro", "ela quer ir no centro", "desco no centro", "chego no centro", "minha filha no centro", "ela trabalha no centro")) {
            for (start in listOf("busca minha mae na boa vista", "to na boa vista", "to saindo da boa vista")) for (before in listOf(emptyArray(), arrayOf("hospital"))) {
                for (answers in listOf(arrayOf("2"), arrayOf("2", "centro"))) {
                    val state = after(*before, "$start, $tail", *answers).state
                    if (state.draft.pickup == street) continue
                    val price = state.shownPriceCents ?: continue
                    assertTrue("$start, $tail: $price ${state.draft}", price >= 1500L)
                }
            }
        }
        // Endereço comum com dois nomes da lista continua com preço.
        val places = ctx.places
        for (address in listOf("Hospital, Centro", "Hospital no Centro", "Hospital, perto do Centro", "Hospital, Rua B, 10, Centro")) {
            assertNotNull(address, Prices.quoteAddresses(address, "hospital", "Boa Vista", "boa-vista", 0L, places, ctx.settings))
            assertNotNull(address, Prices.quoteAddresses("Boa Vista", "boa-vista", address, "hospital", 0L, places, ctx.settings))
        }
        assertNull(Prices.quoteAddresses("Santa Rita", "santa-rita", "Hospital, Minha Mae Ta no Centro", "centro", 0L, places, ctx.settings))
    }

    /** "Ela vai ficar na portaria" é onde ela espera: o destino já respondido fica, e o recado vai junto com a busca. */
    @Test
    fun `onde alguem espera nao vira destino`() {
        val home = "Rua E, 20, Boa Vista"
        for (wait in listOf(
            "ela vai ficar na portaria", "ela desce no portao", "quando chegar na portaria me liga", "vou ficar na portaria", "ela vai ficar na calcada", "entra e vai na recepcao",
            "chegar na portaria e perguntar por ela", "ela vai pra portaria", "ela vai ficar na rua b 10", "ela vai ficar na lanchonete da frente",
        )) {
            for ((answer, kept) in listOf("1" to false, "2" to true)) {
                val draft = after("rua e 20, boa vista", "busca minha mae no hospital, $wait", answer).state.draft
                assertEquals("$wait $answer", home.lowercase(), draft.dropoff.lowercase())
                if (kept) assertTrue("$wait: ${draft.pickup}", splitWords(draft.pickup).containsAll(splitWords(wait).takeLast(2)))
            }
        }
        for (said in listOf("to no centro, vou estar na rua b 10", "to no centro, vou ficar na rua b 10", "to no centro, vou esperar na rua b 10")) {
            for (before in listOf(emptyArray(), arrayOf("boa vista"))) {
                assertTrue(said, splitWords(after(*before, said, "2").state.draft.pickup).containsAll(listOf("centro", "rua", "b", "10")))
            }
        }
        // Mandar levar, ou "pra", continua trocando o destino.
        for (go in listOf("e leva no centro", "leva ela pro centro", "e deixa no centro")) {
            assertEquals(go, "Centro", after("boa vista", "busca minha mae no hospital $go", "2").state.draft.dropoff)
        }
    }

    @Test
    fun `portaria com ordem de levar e nome do lugar e destino`() {
        for ((said, to) in listOf(
            "leva um documento do centro pra recepcao do hospital" to "Recepcao do Hospital",
            "leva um documento da rodoviaria pra portaria do predio azul na boa vista" to "Portaria do Predio Azul na Boa Vista",
            "quero ir do centro pra portaria do hospital" to "Portaria do Hospital", "me leva da rodoviaria pra porta da escola na boa vista" to "Porta da Escola na Boa Vista",
            "busca minha mae no hospital, ela precisa ir na boa vista" to "Boa Vista", "busca minha mae no hospital, ela quer ir na boa vista" to "Boa Vista",
        )) {
            val parcel = if ("documento" in said) arrayOf("1") else emptyArray()
            for (answer in listOf("1", "2")) for (before in listOf(emptyArray(), arrayOf("rua e 20, centro"))) {
                assertEquals("$said $answer", to.lowercase(), after(*before, said, *parcel, answer).state.draft.dropoff.lowercase())
            }
        }
    }

    @Test
    fun `o destino dito depois da busca vale com qualquer comeco de frase`() {
        for (start in listOf("busca minha mae no hospital", "minha mae ta no hospital", "to no hospital", "to saindo do hospital")) {
            for (go in listOf("e leva pro centro", "levando no centro", ", ela quer ir no centro", ", vou pro centro", "e leva pra portaria do centro")) {
                for (answer in listOf("1", "2")) for (before in listOf(emptyArray(), arrayOf("boa vista"))) {
                    val first = after(*before, "$start $go").state
                    val state = if (first.step == TalkStep.ASK_WHICH) after(*before, "$start $go", answer).state else first
                    assertTrue("$start $go $answer: ${state.draft}", state.draft.dropoff.endsWith("Centro"))
                }
            }
        }
    }

    /** "Casa da minha mãe" é o nome do lugar: a separação nunca corta no "da" nem no "minha". */
    @Test
    fun `casa de parente fica inteira`() {
        val houses = listOf("casa da minha mae", "casa da minha vó", "casa da vó", "casa do vô", "casa do meu irmao", "salao da minha irma", "casa da vo")
        for (house in houses) for (start in listOf("to na", "minha filha ta na", "busca minha filha na", "to saindo da", "tem uma encomenda na")) {
            for ((end, dropoff) in listOf("" to "", ", vou pro centro" to "Centro", " e leva pro centro" to "Centro", " no centro" to "")) {
                val said = "$start $house$end"
                val first = after(said).state
                val parcel = first.which?.kind == WhichKind.PARCEL
                val state = if (parcel) after(said, "1", "2").state else after(said, "2").state
                val pickup = splitWords(state.draft.pickup)
                assertTrue("$said: ${state.draft}", pickup.containsAll(splitWords(house)))
                assertEquals(said, dropoff, state.draft.dropoff)
            }
        }
    }

    /** Toda palavra do lugar chega ao motoqueiro: "em frente a minha escola" não é quem vai, e "ponto de entrega" não é recado. */
    @Test
    fun `nenhuma palavra do lugar se perde`() {
        val places = listOf(
            "casa em frente a minha escola", "loja em frente ao meu predio", "casa junto a minha oficina", "casa do lado da nossa igreja", "loja minha vida", "mercado meu xodo",
            "ponto de entrega", "posto de entrega", "bar vai quem quer",
        )
        for (place in places) for (start in listOf("to na", "minha filha ta na", "busca minha filha na", "to saindo da", "tem uma encomenda na")) {
            for (go in listOf(", vou pro centro", ". vou pro centro", " vou pro centro", " e leva pro centro", ", minha mae vai pro centro")) {
                val said = "$start $place$go"
                val first = after(said).state
                val draft = (if (first.which?.kind == WhichKind.PARCEL) after(said, "1", "2").state else if (first.step == TalkStep.ASK_WHICH) after(said, "2").state else first).draft
                assertTrue("$said: $draft", splitWords(draft.pickup).containsAll(splitWords(place)))
                assertEquals(said, "Centro", draft.dropoff)
            }
        }
        assertEquals("Hospital", after("to no hospital, minha mae vai pro centro", "2").state.draft.pickup)
    }

    /** O recado no meio da frase não leva embora o destino que vem depois dele. */
    @Test
    fun `recado no meio da frase nao apaga o destino`() {
        for (remark in listOf(
            "sem troco", "troco pra 50", "preciso de troco pra 50 reais", "leva troco", "troco para 100,00", "ida e volta", "vai e volta", "troco pra 50, 2 motos", "2 motos, troco pra 50", "ida e volta, troco pra 50",
        )) {
            for (place in listOf("hospital", "casa da minha mae")) for (before in listOf(emptyArray(), arrayOf("rua g 20, boa vista"))) {
                val said = "to no $place, $remark, vou pro centro"
                val draft = after(*before, said, "2").state.draft
                assertEquals(said, "Centro", draft.dropoff)
                assertEquals(said, place, splitWords(draft.pickup).joinToString(" "))
            }
        }
        for (who in listOf("eu e minha mae", "eu e meus filhos", "eu e mais uma pessoa")) {
            val draft = after("rua g 20, boa vista", "to no hospital, $who vamos pro centro", "2").state.draft
            assertEquals(who, "Hospital > Centro", "${draft.pickup} > ${draft.dropoff}")
        }
    }

    @Test
    fun `a roupa dita no fim nao apaga o destino e vai junto com a busca`() {
        for (before in listOf(emptyArray(), arrayOf("rua g 20, boa vista"))) {
            val draft = after(*before, "minha mae ta na casa da minha tia, vou pro centro, to de blusa azul", "2").state.draft
            assertEquals("Centro", draft.dropoff)
            assertTrue(draft.pickup, splitWords(draft.pickup).containsAll(listOf("casa", "tia", "blusa", "azul")))
        }
    }

    @Test
    fun `parada na mesma frase nao esconde a busca nova`() {
        for (before in listOf(emptyArray(), arrayOf("rua g 20, boa vista"))) {
            val state = after(*before, "to no hospital, vou pro centro, passa na padaria antes").state
            val draft = (if (state.step == TalkStep.ASK_WHICH) after(*before, "to no hospital, vou pro centro, passa na padaria antes", "2").state else state).draft
            assertEquals("Hospital", draft.pickup)
            assertTrue(draft.dropoff, splitWords(draft.dropoff).containsAll(listOf("centro", "padaria")))
            assertTrue(draft.dropoff, hasStop(draft.dropoff))
        }
    }
}
