package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class RideTalkTest {

    private val talk = RideTalk()
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val settings = BaseSettings(
        name = "Mototáxi Central",
        zoneId = "America/Sao_Paulo",
        acceptsParcels = true,
        acceptsCash = true,
        acceptsPix = true,
        priceRule = PriceRule.HIGHEST,
        nightExtraCents = 300L,
        nightStartMinute = 22 * 60,
        nightEndMinute = 6 * 60,
    )
    private val hours = (1..7).map { DayHours(dayOfWeek = it, open = true, openMinute = 6 * 60, closeMinute = 23 * 60) }
    private val places = listOf(
        Place(id = "centro", name = "Centro", priceCents = 800L),
        Place(id = "santa-rita", name = "Santa Rita", priceCents = 1000L),
        Place(id = "rodoviaria", name = "Rodoviária", priceCents = 1000L),
        Place(id = "hospital", name = "Hospital", priceCents = 1000L),
        Place(id = "boa-vista", name = "Boa Vista", priceCents = 1200L),
        Place(id = "arquivado", name = "Bairro Velho", priceCents = 500L, archived = true),
    )

    private fun at(day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun ctx(
        now: Long = at(30, 14, 0),
        baseSettings: BaseSettings = settings,
        baseHours: List<DayHours> = hours,
        basePlaces: List<Place> = places,
        passenger: Passenger = Passenger(id = "p-ana", name = "Ana"),
        openRides: List<OpenRide> = emptyList(),
        freeDrivers: Int = 2,
        timedOut: Boolean = false,
        screenDelivered: Boolean = true,
        key: String = "key-1",
    ): TalkContext = TalkContext(
        settings = baseSettings,
        hours = baseHours,
        places = basePlaces,
        passenger = passenger,
        openRides = openRides,
        freeDrivers = freeDrivers,
        now = now,
        timedOut = timedOut,
        screenDelivered = screenDelivered,
        newKey = { key },
    )

    private fun waitingRide(number: Int = 27, groupKey: String = "k-27", status: RideStatus = RideStatus.WAITING): Ride = Ride(
        id = "r-$number",
        number = number,
        status = status,
        groupKey = groupKey,
        passengerId = "p-ana",
        passengerName = "Ana",
        passengerPhone = "(34) 90000-0027",
        pickup = "Rua Goiás, 120, Centro",
        dropoff = "Hospital",
        priceCents = 1000L,
        createdAt = at(30, 14, 0),
    )

    private fun completeDraft(
        kind: RideKind = RideKind.PASSENGER,
        scheduledAt: Long? = null,
        roundTrip: Boolean = false,
    ): RideDraft = RideDraft(
        kind = kind,
        pickup = "Rua Goiás, 120, Centro",
        pickupPlaceId = "centro",
        dropoff = "Rodoviária",
        dropoffPlaceId = "rodoviaria",
        scheduledAt = scheduledAt,
        parcelWhat = if (kind == RideKind.PARCEL) "Documento" else "",
        parcelReceiver = if (kind == RideKind.PARCEL) "Paulo" else "",
        parcelPayer = if (kind == RideKind.PARCEL) ParcelPayer.SENDER else null,
        roundTrip = roundTrip,
    )

    private fun assertSequentialNumbers(reply: String?, contextLabel: String) {
        assertNotNull("$contextLabel deveria ter resposta", reply)
        val numbers = reply!!.lines().mapNotNull { line ->
            Regex("^(\\d+)\\. ").find(line)?.groupValues?.get(1)?.toInt()
        }
        if (numbers.isNotEmpty()) {
            assertEquals("Números fora de 1..N em $contextLabel: $reply", (1..numbers.size).toList(), numbers)
        }
    }

    @Test
    fun `toda tela com opcoes aceita numero e escrito e numera de 1 a N sem pulo`() {
        val baseCtx = ctx()

        // MENU com encomendas (1..4)
        val menuTurn = talk.handle(TalkState(), TalkInput("oi"), baseCtx)
        assertSequentialNumbers(menuTurn.reply, "MENU")
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(menuTurn.state, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(menuTurn.state, TalkInput("Pedir uma moto"), baseCtx).state.step)
        assertEquals(TalkStep.PARCEL_WHAT, talk.handle(menuTurn.state, TalkInput("2"), baseCtx).state.step)
        assertEquals(TalkStep.PARCEL_WHAT, talk.handle(menuTurn.state, TalkInput("Mandar uma encomenda"), baseCtx).state.step)
        assertEquals(TalkStep.PRICE_ASK, talk.handle(menuTurn.state, TalkInput("3"), baseCtx).state.step)
        assertEquals(TalkStep.PRICE_ASK, talk.handle(menuTurn.state, TalkInput("Saber o preço"), baseCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(menuTurn.state, TalkInput("4"), baseCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(menuTurn.state, TalkInput("Falar com a atendente"), baseCtx).state.step)

        // MENU sem encomendas (1..3 sem pulo)
        val noParcelCtx = ctx(baseSettings = settings.copy(acceptsParcels = false))
        val menuNoParcel = talk.handle(TalkState(), TalkInput("oi"), noParcelCtx)
        assertSequentialNumbers(menuNoParcel.reply, "MENU sem encomenda")
        assertEquals(TalkStep.PRICE_ASK, talk.handle(menuNoParcel.state, TalkInput("2"), noParcelCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(menuNoParcel.state, TalkInput("3"), noParcelCtx).state.step)

        // CLOSED_MENU (1..2)
        val closedCtx = ctx(now = at(30, 2, 0))
        val closedTurn = talk.handle(TalkState(), TalkInput("oi"), closedCtx)
        assertSequentialNumbers(closedTurn.reply, "CLOSED_MENU")
        assertEquals(TalkStep.ASK_WHEN, talk.handle(closedTurn.state, TalkInput("1"), closedCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(closedTurn.state, TalkInput("marcar corrida"), closedCtx).state.step)
        assertEquals(TalkStep.PRICE_ASK, talk.handle(closedTurn.state, TalkInput("2"), closedCtx).state.step)
        assertEquals(TalkStep.PRICE_ASK, talk.handle(closedTurn.state, TalkInput("Saber o preço"), closedCtx).state.step)

        // PARCEL_PAYER (1..2)
        val payerState = TalkState(step = TalkStep.PARCEL_PAYER, draft = completeDraft(RideKind.PARCEL).copy(parcelPayer = null))
        assertSequentialNumbers(parcelPayerPrompt(), "PARCEL_PAYER")
        assertEquals(ParcelPayer.SENDER, talk.handle(payerState, TalkInput("1"), baseCtx).state.draft.parcelPayer)
        assertEquals(ParcelPayer.SENDER, talk.handle(payerState, TalkInput("Quem manda"), baseCtx).state.draft.parcelPayer)
        assertEquals(ParcelPayer.RECEIVER, talk.handle(payerState, TalkInput("2"), baseCtx).state.draft.parcelPayer)
        assertEquals(ParcelPayer.RECEIVER, talk.handle(payerState, TalkInput("Quem recebe"), baseCtx).state.draft.parcelPayer)

        // REVIEW com preço (1..4)
        val reviewState = TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = 1000L, orderKey = "k-1")
        assertSequentialNumbers(reviewPrompt(reviewState.draft, 1000L, baseCtx), "REVIEW com preco")
        assertEquals(TalkStep.START, talk.handle(reviewState, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(reviewState, TalkInput("Confirmar"), baseCtx).state.step)
        assertEquals(TalkStep.EDIT_MENU, talk.handle(reviewState, TalkInput("2"), baseCtx).state.step)
        assertEquals(TalkStep.EDIT_MENU, talk.handle(reviewState, TalkInput("Mudar alguma coisa"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(reviewState, TalkInput("3"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(reviewState, TalkInput("Marcar para outra hora"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(reviewState, TalkInput("4"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(reviewState, TalkInput("Desistir"), baseCtx).state.step)

        // REVIEW sem preço (1..4)
        val quoteState = TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = null, orderKey = "k-q")
        assertSequentialNumbers(reviewPrompt(quoteState.draft, null, baseCtx), "REVIEW sem preco")
        assertEquals(TalkStep.START, talk.handle(quoteState, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(quoteState, TalkInput("Mandar para a atendente"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(quoteState, TalkInput("3"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(quoteState, TalkInput("Marcar para outra hora"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(quoteState, TalkInput("4"), baseCtx).state.step)

        // EDIT_MENU (1..4 passageiro, 1..7 encomenda)
        val editPass = TalkState(step = TalkStep.EDIT_MENU, draft = completeDraft())
        assertSequentialNumbers(editMenuPrompt(editPass.draft), "EDIT_MENU passageiro")
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(editPass, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(editPass, TalkInput("Onde buscar"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_DROPOFF, talk.handle(editPass, TalkInput("2"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_DROPOFF, talk.handle(editPass, TalkInput("Para onde vai"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(editPass, TalkInput("3"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(editPass, TalkInput("4"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(editPass, TalkInput("Voltar ao resumo"), baseCtx).state.step)

        val editParcel = TalkState(step = TalkStep.EDIT_MENU, draft = completeDraft(RideKind.PARCEL))
        assertSequentialNumbers(editMenuPrompt(editParcel.draft), "EDIT_MENU encomenda")
        assertEquals(TalkStep.PARCEL_WHAT, talk.handle(editParcel, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.PARCEL_RECEIVER, talk.handle(editParcel, TalkInput("4"), baseCtx).state.step)
        assertEquals(TalkStep.PARCEL_PAYER, talk.handle(editParcel, TalkInput("5"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(editParcel, TalkInput("7"), baseCtx).state.step)

        // ROUND_TRIP (1..4)
        val rtState = TalkState(step = TalkStep.ROUND_TRIP, draft = completeDraft(roundTrip = true).copy(dropoff = "Banco"))
        assertSequentialNumbers(roundTripPrompt("Banco"), "ROUND_TRIP")
        assertEquals(TalkStep.REVIEW, talk.handle(rtState, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(rtState, TalkInput("Mandar para a atendente"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(rtState, TalkInput("2"), baseCtx).state.step)
        assertEquals(TalkStep.REVIEW, talk.handle(rtState, TalkInput("Só a ida ao banco"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_WHEN, talk.handle(rtState, TalkInput("3"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(rtState, TalkInput("4"), baseCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(rtState, TalkInput("Desistir"), baseCtx).state.step)

        // PRICE_SHOWN (1..2)
        val priceState = TalkState(
            step = TalkStep.PRICE_SHOWN,
            draft = RideDraft(pickupPlaceId = "centro", dropoff = "Santa Rita", dropoffPlaceId = "santa-rita"),
        )
        assertSequentialNumbers(priceShownPrompt(places[0], places[1], baseCtx, isOpen = true), "PRICE_SHOWN")
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(priceState, TalkInput("1"), baseCtx).state.step)
        assertEquals(TalkStep.ASK_PICKUP, talk.handle(priceState, TalkInput("Pedir essa corrida"), baseCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(priceState, TalkInput("2"), baseCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(priceState, TalkInput("Falar com a atendente"), baseCtx).state.step)

        // RIDE_OPEN (1..2)
        val openCtx = ctx(openRides = listOf(OpenRide(waitingRide())))
        val openState = TalkState(step = TalkStep.RIDE_OPEN)
        assertSequentialNumbers(rideOpenStatus(openCtx.openRides, openCtx).text, "RIDE_OPEN")
        assertEquals(TalkStep.HANDOFF, talk.handle(openState, TalkInput("1"), openCtx).state.step)
        assertEquals(TalkStep.HANDOFF, talk.handle(openState, TalkInput("Falar com a atendente"), openCtx).state.step)
        assertEquals(TalkStep.CANCEL_CONFIRM, talk.handle(openState, TalkInput("2"), openCtx).state.step)
        assertEquals(TalkStep.CANCEL_CONFIRM, talk.handle(openState, TalkInput("Desistir da corrida"), openCtx).state.step)

        // CANCEL_CONFIRM (1..2)
        val cancelState = TalkState(step = TalkStep.CANCEL_CONFIRM, cancelGroupKey = "k-27")
        assertSequentialNumbers(cancelConfirmPrompt(openCtx.openRides, openCtx), "CANCEL_CONFIRM")
        assertEquals(listOf(TalkEffect.CancelRides("k-27")), talk.handle(cancelState, TalkInput("1"), openCtx).effects)
        assertEquals(listOf(TalkEffect.CancelRides("k-27")), talk.handle(cancelState, TalkInput("Sim, cancelar"), openCtx).effects)
        assertEquals(TalkStep.START, talk.handle(cancelState, TalkInput("2"), openCtx).state.step)
        assertEquals(TalkStep.START, talk.handle(cancelState, TalkInput("Não, manter a corrida"), openCtx).state.step)

        // ERASE_CONFIRM (1..2)
        val eraseState = TalkState(step = TalkStep.ERASE_CONFIRM)
        assertSequentialNumbers(eraseConfirmPrompt(), "ERASE_CONFIRM")
        assertEquals(listOf(TalkEffect.ErasePassenger), talk.handle(eraseState, TalkInput("1"), baseCtx).effects)
        assertEquals(listOf(TalkEffect.ErasePassenger), talk.handle(eraseState, TalkInput("Sim, apagar meus dados"), baseCtx).effects)
        assertTrue(talk.handle(eraseState, TalkInput("2"), baseCtx).effects.isEmpty())
        assertTrue(talk.handle(eraseState, TalkInput("Não, manter meus dados"), baseCtx).effects.isEmpty())
    }

    @Test
    fun `cumprimento em todo passo e entendido e nunca vira nome ou endereco`() {
        val openCtx = ctx(openRides = listOf(OpenRide(waitingRide())))
        val baseCtx = ctx(passenger = Passenger(id = "p-1", name = "Ana"))
        val closedCtx = ctx(now = at(30, 2, 0))

        val states = listOf(
            TalkState(step = TalkStep.START) to baseCtx,
            TalkState(step = TalkStep.MENU) to baseCtx,
            TalkState(step = TalkStep.CLOSED_MENU) to closedCtx,
            TalkState(step = TalkStep.ASK_NAME) to ctx(passenger = Passenger(id = "p-novo")),
            TalkState(step = TalkStep.ASK_PICKUP) to baseCtx,
            TalkState(step = TalkStep.ASK_PICKUP_AREA, draft = RideDraft(pickup = "Padaria do Zé")) to baseCtx,
            TalkState(step = TalkStep.ASK_DROPOFF, draft = RideDraft(pickup = "Centro", pickupPlaceId = "centro")) to baseCtx,
            TalkState(step = TalkStep.ASK_DROPOFF_AREA, draft = RideDraft(pickup = "Centro", dropoff = "Padaria")) to baseCtx,
            TalkState(step = TalkStep.PARCEL_WHAT, draft = RideDraft(kind = RideKind.PARCEL)) to baseCtx,
            TalkState(step = TalkStep.PARCEL_RECEIVER, draft = completeDraft(RideKind.PARCEL).copy(parcelReceiver = "")) to baseCtx,
            TalkState(step = TalkStep.PARCEL_PAYER, draft = completeDraft(RideKind.PARCEL).copy(parcelPayer = null)) to baseCtx,
            TalkState(step = TalkStep.ASK_WHEN) to baseCtx,
            TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = 1000L) to baseCtx,
            TalkState(step = TalkStep.EDIT_MENU, draft = completeDraft()) to baseCtx,
            TalkState(step = TalkStep.ROUND_TRIP, draft = completeDraft(roundTrip = true)) to baseCtx,
            TalkState(step = TalkStep.PRICE_ASK) to baseCtx,
            TalkState(
                step = TalkStep.PRICE_SHOWN,
                draft = RideDraft(pickupPlaceId = "centro", dropoff = "Hospital", dropoffPlaceId = "hospital"),
            ) to baseCtx,
            TalkState(step = TalkStep.RIDE_OPEN) to openCtx,
            TalkState(step = TalkStep.CANCEL_CONFIRM, cancelGroupKey = "k-27") to openCtx,
            TalkState(step = TalkStep.ERASE_CONFIRM) to baseCtx,
        )

        for ((st, c) in states) {
            val turn = talk.handle(st, TalkInput("bom dia"), c)
            assertTrue("Passo ${st.step} deveria entender cumprimento", turn.understood)
            assertEquals("Passo ${st.step} não deveria contar erro", 0, turn.state.misses)
            assertNotNull("Passo ${st.step} não pode ficar calado em cumprimento", turn.reply)
            assertFalse("Cumprimento não pode virar SaveName", turn.effects.any { it is TalkEffect.SaveName })
            assertFalse("Cumprimento não pode criar corrida", turn.effects.any { it is TalkEffect.CreateRides })
            assertFalse("Cumprimento não pode virar pickup", turn.state.draft.pickup.lowercase().contains("bom dia"))
            assertFalse("Cumprimento não pode virar dropoff", turn.state.draft.dropoff.lowercase().contains("bom dia"))
            if (st.step != TalkStep.START) {
                assertEquals("Passo ${st.step} deveria manter o passo", st.step, turn.state.step)
            }
        }
    }

    @Test
    fun `sim com interrogacao e ok mas nunca confirmam`() {
        val baseCtx = ctx()
        val openCtx = ctx(openRides = listOf(OpenRide(waitingRide())))
        val doubtful = listOf("sim?", "ok, mas...", "pode ser", "acho que sim", "confirmar?")

        val reviewState = TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = 1000L, orderKey = "k-1")
        val cancelState = TalkState(step = TalkStep.CANCEL_CONFIRM, cancelGroupKey = "k-27")
        val eraseState = TalkState(step = TalkStep.ERASE_CONFIRM)

        for (msg in doubtful) {
            val r = talk.handle(reviewState, TalkInput(msg), baseCtx)
            assertEquals("'$msg' não pode confirmar REVIEW", TalkStep.REVIEW, r.state.step)
            assertTrue("'$msg' não pode emitir CreateRides", r.effects.isEmpty())

            val c = talk.handle(cancelState, TalkInput(msg), openCtx)
            assertEquals("'$msg' não pode confirmar CANCEL_CONFIRM", TalkStep.CANCEL_CONFIRM, c.state.step)
            assertTrue("'$msg' não pode emitir CancelRides", c.effects.isEmpty())

            val e = talk.handle(eraseState, TalkInput(msg), baseCtx)
            assertEquals("'$msg' não pode confirmar ERASE_CONFIRM", TalkStep.ERASE_CONFIRM, e.state.step)
            assertTrue("'$msg' não pode emitir ErasePassenger", e.effects.isEmpty())
        }
    }

    @Test
    fun `perguntas abertas rejeitam sim numero solto cumprimento e comandos`() {
        val newCtx = ctx(passenger = Passenger(id = "p-novo"))
        val openSteps = listOf(
            TalkState(step = TalkStep.ASK_NAME),
            TalkState(step = TalkStep.ASK_PICKUP),
            TalkState(step = TalkStep.ASK_DROPOFF, draft = RideDraft(pickup = "Centro", pickupPlaceId = "centro")),
            TalkState(step = TalkStep.PARCEL_WHAT, draft = RideDraft(kind = RideKind.PARCEL)),
            TalkState(step = TalkStep.PARCEL_RECEIVER, draft = completeDraft(RideKind.PARCEL).copy(parcelReceiver = "")),
        )

        for (st in openSteps) {
            val c = if (st.step == TalkStep.ASK_NAME) newCtx else ctx()
            for (bad in listOf("sim", "1", "2", "ok", "kkkk")) {
                val turn = talk.handle(st, TalkInput(bad), c)
                assertEquals("'$bad' não pode avançar ${st.step}", st.step, turn.state.step)
                assertTrue("'$bad' não pode emitir efeito em ${st.step}", turn.effects.isEmpty())
            }
        }
    }

    @Test
    fun `endereco sem bairro pergunta uma vez e nunca substitui o texto escrito`() {
        val baseCtx = ctx()
        val t1 = talk.handle(TalkState(step = TalkStep.ASK_PICKUP), TalkInput("perto do mercado do joao"), baseCtx)
        assertEquals(TalkStep.ASK_PICKUP_AREA, t1.state.step)
        assertTrue(t1.state.draft.pickup.lowercase().contains("mercado"))

        // Bairro fora da lista: não pergunta uma segunda vez e segue para destino preservando o texto.
        val t2 = talk.handle(t1.state, TalkInput("Bairro Esperança"), baseCtx)
        assertEquals(TalkStep.ASK_DROPOFF, t2.state.step)
        assertEquals("", t2.state.draft.pickupPlaceId)
        assertTrue(t2.state.draft.pickup.lowercase().contains("mercado"))

        // Destino na lista -> vai ao resumo com valor a combinar (null).
        val t3 = talk.handle(t2.state, TalkInput("hospital"), baseCtx)
        assertEquals(TalkStep.REVIEW, t3.state.step)
        assertNull(t3.state.shownPriceCents)
        assertTrue(t3.reply!!.contains("a atendente vai combinar com você"))
        assertTrue(t3.reply!!.contains("1. 📩 Mandar para a atendente"))
    }

    @Test
    fun `CreateRides congela exatamente o valor mostrado no resumo`() {
        // Resumo mostrado às 21:55 (diurno: R$ 10,00).
        val beforeNight = ctx(now = at(30, 21, 55), key = "k-freeze")
        val review = talk.handle(
            TalkState(step = TalkStep.ASK_DROPOFF, draft = RideDraft(pickup = "Rua Goiás, 120, Centro", pickupPlaceId = "centro")),
            TalkInput("rodoviaria"),
            beforeNight,
        )
        assertEquals(TalkStep.REVIEW, review.state.step)
        assertEquals(1000L, review.state.shownPriceCents)

        // Confirmação chega às 22:05 (noturno R$ 13,00) e com tabela alterada para R$ 20,00.
        val changedPlaces = places.map { it.copy(priceCents = 2000L) }
        val afterNight = ctx(now = at(30, 22, 5), basePlaces = changedPlaces, key = "k-freeze")
        val confirmed = talk.handle(review.state, TalkInput("1"), afterNight)

        val effect = confirmed.effects.single() as TalkEffect.CreateRides
        assertEquals(1000L, effect.priceCents)
        assertEquals("k-freeze", effect.orderKey)
        assertEquals(TalkStep.START, confirmed.state.step)
    }

    @Test
    fun `sem corrida aberta passo RIDE_OPEN volta ao inicio`() {
        val turn = talk.handle(TalkState(step = TalkStep.RIDE_OPEN), TalkInput("oi"), ctx(openRides = emptyList()))
        assertEquals(TalkStep.MENU, turn.state.step)
        assertTrue(turn.reply!!.contains("Do que você precisa?"))
    }

    @Test
    fun `comandos globais funcionam em qualquer passo e voltar vai ao anterior`() {
        val baseCtx = ctx()

        // atendente em ASK_PICKUP
        val att = talk.handle(TalkState(step = TalkStep.ASK_PICKUP), TalkInput("atendente"), baseCtx)
        assertEquals(TalkStep.HANDOFF, att.state.step)
        assertEquals(listOf(TalkEffect.CallAttendant(gaveUp = false)), att.effects)

        // menu em ASK_DROPOFF
        val menu = talk.handle(TalkState(step = TalkStep.ASK_DROPOFF, draft = completeDraft()), TalkInput("menu"), baseCtx)
        assertEquals(TalkStep.MENU, menu.state.step)

        // cancelar rascunho em ASK_DROPOFF
        val canc = talk.handle(TalkState(step = TalkStep.ASK_DROPOFF, draft = completeDraft()), TalkInput("cancelar"), baseCtx)
        assertEquals(TalkStep.START, canc.state.step)

        // voltar em ASK_DROPOFF -> ASK_PICKUP
        val back1 = talk.handle(TalkState(step = TalkStep.ASK_DROPOFF, draft = completeDraft()), TalkInput("voltar"), baseCtx)
        assertEquals(TalkStep.ASK_PICKUP, back1.state.step)

        // voltar em ASK_PICKUP_AREA -> ASK_PICKUP
        val back2 = talk.handle(TalkState(step = TalkStep.ASK_PICKUP_AREA, draft = RideDraft(pickup = "Padaria")), TalkInput("voltar"), baseCtx)
        assertEquals(TalkStep.ASK_PICKUP, back2.state.step)

        // voltar durante edição restaura o resumo intacto
        val editingPickup = talk.handle(TalkState(step = TalkStep.EDIT_MENU, draft = completeDraft()), TalkInput("1"), baseCtx)
        assertEquals(TalkStep.ASK_PICKUP, editingPickup.state.step)
        assertTrue(editingPickup.state.editing)
        val backToReview = talk.handle(editingPickup.state, TalkInput("voltar"), baseCtx)
        assertEquals(TalkStep.REVIEW, backToReview.state.step)
        assertFalse(backToReview.state.editing)
        assertEquals("Rua Goiás, 120, Centro", backToReview.state.draft.pickup)
    }

    @Test
    fun `tela nao entregue bloqueia numero e sim sem confirmar nem cancelar`() {
        val undelivered = ctx(screenDelivered = false)
        val reviewState = TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = 1000L, orderKey = "k-1")

        val t1 = talk.handle(reviewState, TalkInput("1"), undelivered)
        assertEquals(TalkStep.REVIEW, t1.state.step)
        assertTrue(t1.effects.isEmpty())
        assertEquals(0, t1.state.misses)

        val t2 = talk.handle(reviewState, TalkInput("sim"), undelivered)
        assertEquals(TalkStep.REVIEW, t2.state.step)
        assertTrue(t2.effects.isEmpty())

        val openUndelivered = ctx(openRides = listOf(OpenRide(waitingRide())), screenDelivered = false)
        val cancelState = TalkState(step = TalkStep.CANCEL_CONFIRM, cancelGroupKey = "k-27")
        val t3 = talk.handle(cancelState, TalkInput("1"), openUndelivered)
        assertEquals(TalkStep.CANCEL_CONFIRM, t3.state.step)
        assertTrue(t3.effects.isEmpty())
    }

    @Test
    fun `ok depois de nao entendi ou de audio mostra o resumo de novo e o numero confirma`() {
        val review = TalkState(step = TalkStep.REVIEW, draft = completeDraft(), shownPriceCents = 1000L, orderKey = "k-1")
        for (other in listOf(TalkInput("xyz123"), TalkInput("", InputKind.AUDIO))) {
            val missed = talk.handle(review, other, ctx())
            assertEquals(TalkStep.REVIEW, missed.state.step)

            val again = talk.handle(missed.state, TalkInput("ok"), ctx())
            assertEquals(TalkStep.REVIEW, again.state.step)
            assertTrue(again.effects.isEmpty())
            assertTrue(again.reply, "onfira a corrida" in again.reply.orEmpty())
            assertTrue(talk.handle(again.state, TalkInput("ok"), ctx()).effects.any { it is TalkEffect.CreateRides })

            assertTrue(talk.handle(missed.state, TalkInput("1"), ctx()).effects.any { it is TalkEffect.CreateRides })
        }
    }

    @Test
    fun `terceira vez seguida sem entender passa para atendente e HANDOFF fica calado`() {
        val baseCtx = ctx()
        val t1 = talk.handle(TalkState(step = TalkStep.MENU), TalkInput("xyz123"), baseCtx)
        assertEquals(1, t1.state.misses)
        assertTrue(t1.effects.isEmpty())

        val t2 = talk.handle(t1.state, TalkInput("asdfg"), baseCtx)
        assertEquals(2, t2.state.misses)
        assertTrue(t2.effects.isEmpty())

        val t3 = talk.handle(t2.state, TalkInput("qwerty"), baseCtx)
        assertEquals(TalkStep.HANDOFF, t3.state.step)
        assertEquals(listOf(TalkEffect.CallAttendant(gaveUp = true)), t3.effects)

        // Em HANDOFF fica sempre calado.
        val silent1 = talk.handle(t3.state, TalkInput("oi"), baseCtx)
        assertNull(silent1.reply)
        assertEquals(TalkStep.HANDOFF, silent1.state.step)

        val silent2 = talk.handle(t3.state, TalkInput("", InputKind.AUDIO), baseCtx)
        assertNull(silent2.reply)
    }

    @Test
    fun `quem so manda audio ou figurinha passa para a atendente na terceira`() {
        val baseCtx = ctx()
        val t1 = talk.handle(TalkState(), TalkInput("", InputKind.AUDIO), baseCtx)
        assertEquals(TalkStep.MENU, t1.state.step)
        val t2 = talk.handle(t1.state, TalkInput("", InputKind.OTHER_MEDIA), baseCtx)
        assertEquals(TalkStep.MENU, t2.state.step)
        val t3 = talk.handle(t2.state, TalkInput("", InputKind.AUDIO), baseCtx)
        assertEquals(TalkStep.HANDOFF, t3.state.step)
        assertEquals(listOf(TalkEffect.CallAttendant(gaveUp = true)), t3.effects)
        assertNotNull(t3.reply)

        // Escreveu e foi entendido: a conta recomeça.
        val written = talk.handle(t2.state, TalkInput("1"), baseCtx)
        assertEquals(0, written.state.misses)
    }

    @Test
    fun `mais de 4 motos chama atendente e midias nao perdem o passo`() {
        val baseCtx = ctx()
        val many = talk.handle(TalkState(), TalkInput("preciso de 5 motos"), baseCtx)
        assertEquals(TalkStep.HANDOFF, many.state.step)
        assertEquals(listOf(TalkEffect.CallAttendant(gaveUp = false)), many.effects)

        val stepState = TalkState(step = TalkStep.ASK_DROPOFF, draft = RideDraft(pickup = "Centro", pickupPlaceId = "centro"))
        for (kind in listOf(InputKind.AUDIO, InputKind.IMAGE, InputKind.LOCATION, InputKind.OTHER_MEDIA)) {
            val mediaTurn = talk.handle(stepState, TalkInput("", kind), baseCtx)
            assertEquals(TalkStep.ASK_DROPOFF, mediaTurn.state.step)
            assertEquals("Centro", mediaTurn.state.draft.pickup)
            assertNotNull(mediaTurn.reply)
        }
    }

    @Test
    fun `encomenda proibida recusa com respeito e apagar dados pede confirmacao`() {
        val baseCtx = ctx()
        val forbiddenItems = listOf("um botijão de gás", "gasolina", "álcool inflamável", "uma arma", "droga", "um cachorro")
        for (item in forbiddenItems) {
            val parcelState = TalkState(step = TalkStep.PARCEL_WHAT, draft = RideDraft(kind = RideKind.PARCEL))
            val turn = talk.handle(parcelState, TalkInput(item), baseCtx)
            assertEquals("Item proibido '$item' deveria voltar ao menu", TalkStep.MENU, turn.state.step)
            assertTrue("Resposta deveria oferecer atendente para '$item'", turn.reply!!.contains("Falar com a atendente"))
        }

        val erase1 = talk.handle(TalkState(step = TalkStep.MENU), TalkInput("apagar meus dados"), baseCtx)
        assertEquals(TalkStep.ERASE_CONFIRM, erase1.state.step)
        val erase2 = talk.handle(erase1.state, TalkInput("1"), baseCtx)
        assertEquals(listOf(TalkEffect.ErasePassenger), erase2.effects)
    }

    @Test
    fun `base fechada rejeita horario fechado e aceita horario aberto`() {
        val twoAm = at(30, 2, 0)
        val closedCtx = ctx(now = twoAm)

        val askWhen = talk.handle(TalkState(step = TalkStep.CLOSED_MENU), TalkInput("1"), closedCtx)
        assertEquals(TalkStep.ASK_WHEN, askWhen.state.step)

        // 04:00 está fechado (abre às 06:00).
        val rejected = talk.handle(askWhen.state, TalkInput("hoje as 4 da manha"), closedCtx)
        assertEquals(TalkStep.ASK_WHEN, rejected.state.step)
        assertTrue(rejected.reply!!.contains("fechada"))

        // 07:00 está aberto.
        val accepted = talk.handle(rejected.state, TalkInput("hoje as 7 da manha"), closedCtx)
        assertEquals(TalkStep.ASK_PICKUP, accepted.state.step)
        assertNotNull(accepted.state.draft.scheduledAt)
    }

    @Test
    fun `motoqueiro apenas segurado sem calledAt nunca diz que a base chamou`() {
        val heldOnly = waitingRide().copy(heldDriverId = "d-joao", askedAt = at(30, 14, 10), calledAt = null)
        val openCtx = ctx(openRides = listOf(OpenRide(heldOnly, driverName = "João")))
        val turn = talk.handle(TalkState(step = TalkStep.RIDE_OPEN), TalkInput("cade a moto?"), openCtx)

        assertTrue(turn.effects.isEmpty())
        assertTrue(turn.reply!!.contains("Nenhum motoqueiro foi chamado ainda."))
        assertFalse(turn.reply!!.contains("A base chamou"))
    }

    @Test
    fun `pedido claro de outra corrida funciona mesmo com corrida aberta`() {
        val ana = Passenger(id = "p-ana", name = "Ana", lastPickup = "Rua Goiás, 120, Centro", lastPickupPlaceId = "centro")
        val openCtx = ctx(passenger = ana, openRides = listOf(OpenRide(waitingRide())))
        val turn = talk.handle(
            TalkState(step = TalkStep.RIDE_OPEN),
            TalkInput("manda uma moto aqui em casa pra ir no hospital"),
            openCtx,
        )
        assertEquals(TalkStep.REVIEW, turn.state.step)
        assertEquals(1000L, turn.state.shownPriceCents)
    }

    @Test
    fun `nenhum texto diz avisado a caminho chegando mensalidade ou usa travessao`() {
        val baseCtx = ctx()
        val openWaiting = ctx(openRides = listOf(OpenRide(waitingRide())))
        val onRoadRide = waitingRide(14, "k-14", RideStatus.ON_ROAD).copy(
            driverId = "d-joao",
            calledAt = at(30, 14, 12),
            toldDriverName = "João",
        )
        val openCalled = ctx(openRides = listOf(OpenRide(onRoadRide, driverName = "João")))

        val allTexts = buildList {
            for (step in TalkStep.entries) {
                if (step == TalkStep.HANDOFF) continue
                val st = TalkState(
                    step = step,
                    draft = completeDraft(),
                    shownPriceCents = 1000L,
                    cancelGroupKey = "k-27",
                )
                val c = when (step) {
                    TalkStep.CLOSED_MENU -> ctx(now = at(30, 2, 0))
                    TalkStep.RIDE_OPEN -> openCalled
                    TalkStep.CANCEL_CONFIRM -> openWaiting
                    else -> baseCtx
                }
                add(screenPromptFor(st, c).first)
            }
            add(afterCreateReply(completeDraft(), 1000L, listOf(14), 1, baseCtx))
            add(afterCreateReply(completeDraft(), 1000L, listOf(27), 0, baseCtx))
            add(afterCreateReply(completeDraft(scheduledAt = at(31, 7, 0)), 1200L, listOf(31), 1, baseCtx))
            add(afterCreateReply(completeDraft(), null, listOf(40), 1, baseCtx))
            add(TalkTexts.driverMessage(onRoadRide, "João", settings))
            add(TalkTexts.passengerMessage(onRoadRide, "João", settings))
            add(TalkTexts.correctionMessage(onRoadRide, settings))
            add(TalkTexts.correctionMessage(onRoadRide.copy(status = RideStatus.WAITING), settings))
            add(TalkTexts.correctionMessage(onRoadRide.copy(status = RideStatus.CANCELLED), settings))
        }

        val forbidden = listOf("avisado", "avisada", "a caminho", "chegando", "mensalidade", "—")
        for (text in allTexts) {
            val lower = text.lowercase()
            for (word in forbidden) {
                assertFalse("Texto contém palavra proibida '$word': $text", word in lower)
            }
        }
    }
}
