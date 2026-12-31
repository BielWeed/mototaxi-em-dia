package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Casos em que errar manda a moto errada, cobra o preço errado ou promete o que ninguém fez. */
class RideTalkCareTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG")
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 6 * 60, closeMinute = 23 * 60) }
    private val places = listOf(
        Place("centro", "Centro", 800),
        Place("santa-rita", "Santa Rita", 1000),
        Place("rodoviaria", "Rodoviária", 1000),
        Place("hospital", "Hospital", 1000),
        Place("boa-vista", "Boa Vista", 1200),
    )
    private val home = "Rua Goiás, 120, Centro"
    private val ana = Passenger("p-ana", "Ana", home, "centro")

    private fun at(hour: Int, minute: Int = 0, day: Int = 30) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()

    private fun ctx(vararg open: OpenRide, now: Long = at(14), passenger: Passenger = ana) =
        TalkContext(settings, hours, places, passenger, open.toList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun ride(number: Int, group: String = "g$number", dropoff: String = "Hospital", status: RideStatus = RideStatus.WAITING) = Ride(
        id = "r$number", number = number, status = status, groupKey = group, passengerId = "p-ana", passengerName = "Ana",
        pickup = home, dropoff = dropoff, priceCents = 1000, createdAt = at(13, number),
    )

    private fun onRoad(number: Int, group: String = "g$number") =
        ride(number, group, status = RideStatus.ON_ROAD).copy(driverId = "d1", calledAt = at(13, 50))

    private fun say(state: TalkState, text: String, ctx: TalkContext) = talk.handle(state, TalkInput(text), ctx)

    @Test
    fun `ponto de referencia nunca vira bairro`() {
        val cases = mapOf(
            "rua goias 120 perto do hospital" to null,
            "perto do hospital" to null,
            "em frente ao hospital" to "hospital",
            "rua goias em frente ao hospital" to null,
            "rua goias 120, em frente a rodoviaria" to null,
            "rua goias 120 atras do hospital" to null,
            "rua goias 120 ao lado da rodoviaria" to null,
            "rua goias 120, centro, perto do hospital" to "centro",
            "rua goias 120 centro em frente ao hospital" to "centro",
            "padaria da rua santa rita" to null,
            "mercado santa rita" to null,
            "rua do hospital" to null,
            "avenida santa rita 300" to null,
            "avenida santa rita 300 centro" to "centro",
            "rua goias, centro" to "centro",
            "padaria do ze, centro" to "centro",
            "hospital" to "hospital",
            "no hospital" to "hospital",
        )
        for ((text, expected) in cases) {
            assertEquals("'$text'", expected, RideUnderstanding.address(text, places).place?.id)
        }
    }

    @Test
    fun `segundo toque no 1 depois de confirmar nao chama a atendente nem cria outra corrida`() {
        val asked = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx())
        assertEquals(TalkStep.REVIEW, asked.state.step)
        val confirmed = say(asked.state, "1", ctx())
        assertEquals(1, confirmed.effects.filterIsInstance<TalkEffect.CreateRides>().size)

        val again = say(confirmed.state, "1", ctx(OpenRide(ride(14))))
        assertTrue(again.effects.isEmpty())
        assertTrue(again.reply, again.reply!!.contains("Sua corrida 14 está na lista."))
    }

    @Test
    fun `mudar o destino com o resumo na tela mostra o resumo de novo antes de gravar`() {
        val asked = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx())
        val changed = say(asked.state, "na verdade é pra boa vista", ctx())
        assertTrue(changed.effects.isEmpty())
        assertEquals(TalkStep.REVIEW, changed.state.step)
        assertEquals("boa-vista", changed.state.draft.dropoffPlaceId)
        assertEquals(1200L, changed.state.shownPriceCents)
    }

    @Test
    fun `hora dita junto com o endereco nao se perde`() {
        val pickup = TalkState(step = TalkStep.ASK_PICKUP)
        val turn = say(pickup, "rua goias 120 centro, as 17:30", ctx(passenger = Passenger("p-ana", "Ana")))
        assertEquals(at(17, 30), turn.state.draft.scheduledAt)
        assertEquals("centro", turn.state.draft.pickupPlaceId)
        assertFalse(turn.state.draft.pickup, "17" in turn.state.draft.pickup)
        val to = say(TalkState(step = TalkStep.ASK_DROPOFF, draft = turn.state.draft.copy(scheduledAt = null)), "rodoviaria as 17:30", ctx())
        assertEquals(at(17, 30), to.state.draft.scheduledAt)
        assertEquals("Rodoviária", to.state.draft.dropoff)
    }

    @Test
    fun `com duas corridas abertas pergunta qual cancelar`() {
        val open = ctx(OpenRide(ride(14)), OpenRide(ride(15, dropoff = "Rodoviária")))
        val which = say(TalkState(), "cancelar", open)
        assertTrue(which.effects.isEmpty())
        assertTrue(which.reply, which.reply!!.contains("1. 🏍️ Corrida 14, para Hospital"))
        assertTrue(which.reply!!.contains("2. 🏍️ Corrida 15, para Rodoviária"))

        val sure = say(which.state, "2", open)
        assertTrue(sure.effects.isEmpty())
        val done = say(sure.state, "1", open)
        assertEquals(listOf(TalkEffect.CancelRides("g15")), done.effects)

        val none = say(which.state, "3", open)
        assertTrue(none.effects.isEmpty())
        assertEquals("👍 *Certo, nada foi cancelado.*", none.reply)
    }

    @Test
    fun `nao quero cancelar nunca cancela`() {
        val open = ctx(OpenRide(ride(14)))
        val sure = say(TalkState(), "cancelar", open)
        for (text in listOf("não quero cancelar", "nao", "não cancela", "sim?", "talvez")) {
            val turn = say(sure.state, text, open)
            assertTrue("'$text'", turn.effects.none { it is TalkEffect.CancelRides || it is TalkEffect.AskCancel })
        }
    }

    @Test
    fun `mensagem para o motoqueiro ja aberta passa o cancelamento para a atendente`() {
        val asked = ride(14).copy(heldDriverId = "d1", askedAt = at(13, 55))
        val turn = say(TalkState(), "cancelar", ctx(OpenRide(asked)))
        assertEquals(listOf(TalkEffect.AskCancel("g14")), turn.effects)
        assertTrue(turn.reply, turn.reply!!.contains("A base já estava chamando um motoqueiro."))
        assertFalse(turn.reply!!.contains("cancelada"))
    }

    @Test
    fun `de duas motos com uma na rua o robo conta o que aconteceu com cada uma`() {
        val open = ctx(OpenRide(onRoad(14, "g"), "João"), OpenRide(ride(15, "g")))
        val turn = say(TalkState(), "cancelar", open)
        assertEquals(listOf(TalkEffect.AskCancel("g")), turn.effects)
        assertTrue(turn.reply, turn.reply!!.contains("João já foi chamado."))
        assertTrue(turn.reply!!.contains("A outra moto, que estava na lista, já foi cancelada."))
    }

    @Test
    fun `apagar os dados espera a corrida aberta terminar`() {
        val turn = say(TalkState(), "apagar meus dados", ctx(OpenRide(ride(14))))
        assertTrue(turn.effects.isEmpty())
        assertTrue(turn.reply, turn.reply!!.contains("Você tem uma corrida aberta."))

        val late = say(TalkState(step = TalkStep.ERASE_CONFIRM), "1", ctx(OpenRide(ride(14))))
        assertTrue(late.effects.isEmpty())
    }

    @Test
    fun `duas motos mostram o valor por moto e o total`() {
        val turn = say(TalkState(), "preciso de 2 motos aqui em casa pro hospital", ctx())
        assertTrue(turn.reply, turn.reply!!.contains("💰 Valor: R$ 10,00 por moto (2 motos: R$ 20,00)"))
    }

    @Test
    fun `base fechada ainda responde onde esta e deixa cancelar`() {
        val night = ctx(OpenRide(ride(14)), now = at(2))
        assertTrue(say(TalkState(), "cadê a moto?", night).reply!!.contains("Sua corrida 14 está na lista."))
        assertEquals(TalkStep.CANCEL_CONFIRM, say(TalkState(), "cancelar", night).state.step)
        val attendant = say(TalkState(), "atendente", ctx(now = at(2)))
        assertTrue(attendant.reply, attendant.reply!!.contains("Deixei o seu recado para a atendente."))
    }

    @Test
    fun `coisa de bicho vai na moto e bicho nao`() {
        for (ok in listOf("ração do cachorro", "remédio do gato", "água com gás", "uma garrafa pet", "documento")) {
            assertFalse("'$ok'", isForbiddenParcel(ok))
        }
        for (no in listOf("um cachorro", "botijão de gás", "galão de gasolina", "gato na caixa")) {
            assertTrue("'$no'", isForbiddenParcel(no))
        }
    }

    @Test
    fun `mapa so sai com a cidade e leva a cidade junto`() {
        val map = TalkTexts.driverMessage(ride(14), "João", settings).lines().single { "Mapa" in it }
        assertTrue(map, map.endsWith("Centro%2C+Monte+Carmelo%2C+MG"))
        assertFalse("Mapa" in TalkTexts.driverMessage(ride(14), "João", settings.copy(city = "")))
    }

    @Test
    fun `zero depois da atendente volta ao robo sem dizer que nao entendeu`() {
        val menu = say(TalkState(), "0", ctx())
        assertTrue(menu.understood)
        assertEquals(TalkStep.MENU, menu.state.step)
        assertFalse(menu.reply, "Não entendi" in menu.reply!!)
        assertEquals(TalkStep.RIDE_OPEN, say(TalkState(), "0", ctx(OpenRide(ride(14)))).state.step)
    }

    // ---------- achados da revisão ----------

    @Test
    fun `sim vago nunca cancela a corrida nem apaga os dados`() {
        val open = ctx(OpenRide(ride(14)))
        val cancel = say(TalkState(), "cancelar", open).state
        val erase = say(TalkState(), "apagar meus dados", ctx()).state
        assertEquals(TalkStep.CANCEL_CONFIRM, cancel.step)
        assertEquals(TalkStep.ERASE_CONFIRM, erase.step)
        for (vague in listOf("ok", "beleza", "certo", "isso", "fechado", "confirmo", "pode", "\uD83D\uDC4D", "sim?", "ok, mas espera")) {
            assertTrue("cancelar: $vague", say(cancel, vague, open).effects.none { it is TalkEffect.CancelRides })
            assertTrue("apagar: $vague", say(erase, vague, ctx()).effects.none { it == TalkEffect.ErasePassenger })
        }
        for (clear in listOf("1", "sim", "Sim, cancelar", "pode cancelar", "sim por favor")) {
            assertEquals(clear, listOf(TalkEffect.CancelRides("g14")), say(cancel, clear, open).effects)
        }
        for (clear in listOf("1", "sim", "Sim, apagar meus dados", "pode apagar")) {
            assertEquals(clear, listOf(TalkEffect.ErasePassenger), say(erase, clear, ctx()).effects)
        }
    }

    @Test
    fun `o sim de uma corrida que a base ja fechou nao cai em outra`() {
        val both = ctx(OpenRide(ride(14)), OpenRide(ride(15, dropoff = "Rodoviária")))
        val sure = say(say(TalkState(), "cancelar", both).state, "1", both)
        assertEquals("g14", sure.state.cancelGroupKey)

        val only15 = ctx(OpenRide(ride(15, dropoff = "Rodoviária")))
        val late = say(sure.state, "1", only15)
        assertTrue(late.effects.isEmpty())
        assertEquals(TalkStep.RIDE_OPEN, late.state.step)
        assertTrue(late.reply, late.reply!!.contains("Essa corrida não está mais aberta."))
        assertTrue(late.reply!!.contains("Sua corrida 15 está na lista."))

        val none = say(sure.state, "1", ctx())
        assertTrue(none.effects.isEmpty())
        assertEquals(TalkStep.MENU, none.state.step)

        val audio = talk.handle(sure.state, TalkInput("", InputKind.AUDIO), only15)
        assertFalse(audio.reply, audio.reply!!.contains("Cancelar a corrida"))
    }

    @Test
    fun `voltar no meio da troca de endereco nunca mostra resumo vazio`() {
        val review = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx()).state
        for ((option, field) in listOf("1" to "busca", "2" to "destino")) {
            val edit = say(say(review, "2", ctx()).state, option, ctx())
            val area = say(edit.state, "rua bahia 45", ctx())
            val back = say(area.state, "voltar", ctx())
            val again = say(back.state, "voltar", ctx())
            assertTrue("$field: ${again.state}", again.state.step != TalkStep.REVIEW)
            assertTrue(say(again.state, "1", ctx()).effects.none { it is TalkEffect.CreateRides })
        }
        // Mesmo que um rascunho vazio chegue ao resumo, "1" pergunta o que falta em vez de gravar.
        val broken = review.copy(draft = review.draft.copy(pickup = ""))
        val asked = say(broken, "1", ctx())
        assertTrue(asked.effects.isEmpty())
        assertEquals(TalkStep.ASK_PICKUP, asked.state.step)
    }

    @Test
    fun `hora que o robo nao entendeu ou que nao da pergunta de novo em vez de virar para ja`() {
        val draft = RideDraft(pickup = home, pickupPlaceId = "centro")
        val unclear = say(TalkState(TalkStep.ASK_DROPOFF, draft), "pra rodoviaria amanha 7", ctx())
        assertEquals(TalkStep.ASK_WHEN, unclear.state.step)
        assertEquals("rodoviaria", unclear.state.draft.dropoffPlaceId)
        val fixed = say(unclear.state, "amanhã 7 da manhã", ctx())
        assertEquals(TalkStep.REVIEW, fixed.state.step)
        assertEquals(at(7, day = 31), fixed.state.draft.scheduledAt)

        val closed = say(TalkState(TalkStep.ASK_DROPOFF, draft), "rodoviaria amanha as 3 da manha", ctx())
        assertEquals(TalkStep.ASK_WHEN, closed.state.step)
        assertTrue(closed.reply, closed.reply!!.contains("Nesse horário a base está fechada."))

        val late = say(fixed.state, "1", ctx(now = at(8, day = 31)))
        assertTrue("a hora passou com o resumo na tela", late.effects.isEmpty())
        assertEquals(TalkStep.ASK_WHEN, late.state.step)

        // Número de rua e nome com data não são hora.
        for (street in listOf("rua sete de setembro 7, centro", "rua 15 de novembro, 120, centro", "rua goias 7, centro")) {
            val turn = say(TalkState(TalkStep.ASK_DROPOFF, draft), street, ctx())
            assertEquals(street, TalkStep.REVIEW, turn.state.step)
        }
    }

    @Test
    fun `desistencia, pedido de atendente e pergunta de preco nao viram endereco`() {
        val order = RideDraft(pickup = home, pickupPlaceId = "centro")
        val steps = listOf(TalkState(TalkStep.ASK_PICKUP), TalkState(TalkStep.ASK_DROPOFF, order), TalkState(TalkStep.ASK_DROPOFF_AREA, order.copy(dropoff = "Rua Bahia, 45")))
        for (state in steps) {
            val quit = say(state, "não quero mais", ctx())
            assertEquals("${state.step}", TalkStep.START, quit.state.step)
            assertTrue(quit.reply!!.contains("desisti deste pedido"))
            assertEquals("${state.step}", TalkStep.HANDOFF, say(state, "quero falar com uma pessoa", ctx()).state.step)
            val price = say(state, "quanto fica?", ctx())
            assertEquals("a pergunta continua valendo", state.copy(misses = 0), price.state)
        }
        assertEquals(TalkStep.START, say(TalkState(TalkStep.PARCEL_WHAT, RideDraft(RideKind.PARCEL)), "não quero mais", ctx()).state.step)
        val address = say(TalkState(TalkStep.ASK_DROPOFF, order), "rua bahia 45 centro, chamar o dono no portao", ctx())
        assertTrue(address.state.draft.dropoff, address.state.draft.dropoff.startsWith("Rua Bahia"))
    }

    @Test
    fun `endereco escrito nunca e trocado pelo da ultima vez`() {
        for (text in listOf("Rua bahia 45, ultimo portao", "rua bahia 45, em casa", "rua bahia 45, no mesmo lugar da feira")) {
            val turn = say(TalkState(TalkStep.ASK_PICKUP), text, ctx())
            assertTrue("$text -> ${turn.state.draft.pickup}", turn.state.draft.pickup.startsWith("Rua Bahia"))
        }
        for (text in listOf("1", "o da última vez", "mesmo lugar", "aqui em casa", "no mesmo endereço")) {
            assertEquals(text, home, say(TalkState(TalkStep.ASK_PICKUP), text, ctx()).state.draft.pickup)
        }
        val toStreet = say(TalkState(TalkStep.ASK_PICKUP), "aqui em casa pra rua bahia 45", ctx())
        assertEquals(home, toStreet.state.draft.pickup)
        assertTrue(toStreet.state.draft.dropoff, toStreet.state.draft.dropoff.startsWith("Rua Bahia"))
    }

    @Test
    fun `se a base manteve a corrida o robo nao diz que o cancelamento continua`() {
        val asked = say(TalkState(), "cancelar", ctx(OpenRide(onRoad(14), "João")))
        assertEquals(listOf(TalkEffect.AskCancel("g14")), asked.effects)
        val pending = say(asked.state, "cadê a moto?", ctx(OpenRide(onRoad(14).copy(cancelAskedAt = at(14)), "João")))
        assertTrue(pending.reply, pending.reply!!.contains("Seu pedido de cancelamento já está com a atendente."))
        val kept = say(asked.state, "cadê a moto?", ctx(OpenRide(onRoad(14), "João")))
        assertTrue(kept.reply, kept.reply!!.contains("A base chamou João"))
        assertTrue(kept.reply!!.contains("Desistir da corrida"))
    }

    @Test
    fun `recado para quem vem buscar nao abre outro pedido`() {
        val open = ctx(OpenRide(onRoad(14), "João"))
        for (text in listOf("to na frente da padaria", "o motoqueiro pode buzinar", "estou no portão da escola")) {
            val turn = say(TalkState(), text, open)
            assertTrue("$text: ${turn.reply}", turn.state.step == TalkStep.RIDE_OPEN)
        }
        val another = say(TalkState(), "quero mais uma moto do centro pra rodoviaria", open)
        assertEquals(TalkStep.REVIEW, another.state.step)
    }

    @Test
    fun `frase com deixa no meio nao joga o pedido fora`() {
        val review = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx()).state
        val thinking = say(review, "deixa eu ver com minha mãe", ctx())
        assertEquals(TalkStep.REVIEW, thinking.state.step)
        assertEquals(review.draft, thinking.state.draft)
        for (quit in listOf("deixa pra lá", "não quero mais", "desistir", "cancela por favor")) {
            assertEquals(quit, TalkStep.START, say(review, quit, ctx()).state.step)
        }
    }

    @Test
    fun `encomenda proibida dentro da caixa tambem e recusada`() {
        for (text in listOf("quero levar uma caixa com gasolina pro centro", "mandar uma sacola com um cachorro pra rodoviaria")) {
            assertTrue(text, say(TalkState(), text, ctx()).reply!!.contains("Não podemos levar"))
        }
        for (safe in listOf("quero mandar uma caixa pro posto de gasolina", "quero levar uma caixa com agua com gas pro centro")) {
            val ok = say(TalkState(), safe, ctx())
            assertFalse(ok.reply, ok.reply!!.contains("Não podemos levar"))
        }
    }

    @Test
    fun `marcada para daqui a pouco nao promete aviso que ja passou`() {
        val soon = afterCreateReply(RideDraft(scheduledAt = at(14, 10)), 1000, listOf(14), 1, ctx())
        assertTrue(soon, soon.contains("A corrida já está na lista da atendente."))
        val later = afterCreateReply(RideDraft(scheduledAt = at(17, 30)), 1000, listOf(14), 1, ctx())
        assertTrue(later, later.contains("A atendente recebe um aviso antes dessa hora."))
    }

    @Test
    fun `cancela que e porteira e recado no endereco nao jogam o pedido fora`() {
        val order = RideDraft(pickup = home, pickupPlaceId = "centro")
        for (text in listOf("fazenda boa vista, perto da cancela", "rua bahia 45 centro, não precisa vir no portão", "rua bahia 45, centro, depois da cancela")) {
            for (state in listOf(TalkState(TalkStep.ASK_PICKUP), TalkState(TalkStep.ASK_DROPOFF, order))) {
                val turn = say(state, text, ctx())
                assertFalse("${state.step} $text: ${turn.reply}", turn.reply!!.contains("desisti deste pedido"))
                val written = if (state.step == TalkStep.ASK_PICKUP) turn.state.draft.pickup else turn.state.draft.dropoff
                assertTrue("${state.step} $text -> $written", written.contains("bahia", true) || written.contains("boa vista", true))
            }
        }
        for (text in listOf("cancela", "cancela a corrida", "quero cancelar", "não quero mais ir pra rua bahia 45", "não precisa mais")) {
            assertEquals(text, TalkStep.START, say(TalkState(TalkStep.ASK_DROPOFF, order), text, ctx()).state.step)
        }
        val review = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx()).state
        assertEquals(TalkStep.START, say(review, "quero cancelar meu pedido", ctx()).state.step)
    }

    @Test
    fun `nao precisa vir no portao nao e cancelar`() {
        val open = ctx(OpenRide(onRoad(14), "João"))
        val waiting = ctx(OpenRide(ride(14)))
        for (text in listOf("não precisa vir no portão, tô na esquina", "não precisa mandar troco", "não precisa vir até o portão", "não precisa vir, pode esperar na esquina", "não precisa vir me buscar na porta, tô na esquina")) {
            for (context in listOf(open, waiting)) {
                val turn = say(TalkState(), text, context)
                assertTrue("$text: ${turn.reply}", turn.effects.none { it is TalkEffect.AskCancel || it is TalkEffect.CancelRides })
                assertTrue("$text: ${turn.state.step}", turn.state.step != TalkStep.CANCEL_CONFIRM)
            }
        }
        val review = say(TalkState(), "manda uma moto aqui em casa pra ir no hospital", ctx()).state
        val note = say(review, "não precisa mandar troco", ctx())
        assertEquals(TalkStep.REVIEW, note.state.step)
        assertEquals(review.draft, note.state.draft)

        for (text in listOf("não precisa vir mais", "não precisa mandar a moto", "não precisa vir", "não precisa mandar mais ninguém", "não precisa vir me buscar",
            "não precisa vir, cansei de esperar", "não precisa vir mais, cansei de esperar", "não precisa mandar a moto, já tô na porta de casa")) {
            assertEquals(text, listOf(TalkEffect.AskCancel("g14")), say(TalkState(), text, open).effects)
            assertEquals(text, TalkStep.START, say(review, text, ctx()).state.step)
        }
        val order = TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = home, pickupPlaceId = "centro"))
        for (text in listOf("casa errada, cancela", "não precisa mandar, já tô em casa")) {
            assertEquals(text, TalkStep.START, say(order, text, ctx()).state.step)
        }
        val priced = say(order, "quanto fica pra 2 pessoas?", ctx())
        assertFalse(priced.reply, priced.reply!!.contains("Quanto Fica", true))
    }
}
