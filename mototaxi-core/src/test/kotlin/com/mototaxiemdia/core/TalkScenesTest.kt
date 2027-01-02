package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Cenas completas de docs/desenho/conversa.txt, conferindo o texto inteiro e os efeitos emitidos. */
class TalkScenesTest {

    private val talk = RideTalk()
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val settings = BaseSettings(
        name = "Mototáxi Central",
        zoneId = "America/Sao_Paulo",
        acceptsParcels = true,
        acceptsCash = true,
        acceptsPix = true,
        city = "Monte Carmelo, MG",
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
    )

    private fun at(day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun ctx(
        now: Long = at(30, 14, 0),
        passenger: Passenger = Passenger(id = "p-1", name = "Ana"),
        openRides: List<OpenRide> = emptyList(),
        freeDrivers: Int = 2,
        nextKey: String = "key-1",
    ): TalkContext = TalkContext(
        settings = settings,
        hours = hours,
        places = places,
        passenger = passenger,
        openRides = openRides,
        freeDrivers = freeDrivers,
        now = now,
        newKey = { nextKey },
    )

    @Test
    fun `cena 1 pedir uma moto passageiro novo`() {
        val nightBeforeExtra = at(30, 19, 30)
        var passenger = Passenger(id = "p-nova")
        var state = TalkState()

        val t1 = talk.handle(state, TalkInput("Boa noite"), ctx(now = nightBeforeExtra, passenger = passenger))
        assertEquals(
            """
            🌙 *Boa noite! Aqui é a Mototáxi Central.*
            Do que você precisa?
            1. 🏍️ Pedir uma moto
            2. 📦 Mandar uma encomenda
            3. 💰 Saber o preço
            4. 💬 Falar com a atendente
            ✍️ Responda o número ou escreva do seu jeito.
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val t2 = talk.handle(state, TalkInput("1"), ctx(now = nightBeforeExtra, passenger = passenger))
        assertEquals("👤 *Qual é o seu nome?*", t2.reply)
        state = t2.state

        val t3 = talk.handle(state, TalkInput("Ana"), ctx(now = nightBeforeExtra, passenger = passenger))
        assertEquals(listOf(TalkEffect.SaveName("Ana")), t3.effects)
        assertEquals(
            """
            📍 *Ana, onde a moto te busca?*
            Escreva a rua, o número e o bairro.
            """.trimIndent(),
            t3.reply,
        )
        passenger = passenger.copy(name = "Ana")
        state = t3.state

        val t4 = talk.handle(state, TalkInput("rua goias 120 centro"), ctx(now = nightBeforeExtra, passenger = passenger))
        assertEquals(
            """
            🏁 *Para onde você vai?*
            Escreva o endereço ou o nome do lugar.
            """.trimIndent(),
            t4.reply,
        )
        state = t4.state

        val t5 = talk.handle(state, TalkInput("rodoviaria"), ctx(now = nightBeforeExtra, passenger = passenger))
        val pickupFormatted = RideUnderstanding.address("rua goias 120 centro", places).text
        assertEquals(
            """
            📋 *Confira a corrida:*
            📍 Buscar em: $pickupFormatted
            🏁 Ir para: Rodoviária
            💰 Valor: R$ 10,00
            💵 Você paga ao motoqueiro, em dinheiro ou Pix.
            1. ✅ Confirmar
            2. ✏️ Mudar alguma coisa
            3. 📅 Marcar para outra hora
            4. ❌ Desistir
            """.trimIndent(),
            t5.reply,
        )
        state = t5.state

        val c6 = ctx(now = nightBeforeExtra, passenger = passenger, freeDrivers = 2, nextKey = "k-14")
        val t6 = talk.handle(state, TalkInput("sim"), c6)
        assertEquals(TalkStep.START, t6.state.step)
        val created = t6.effects.single() as TalkEffect.CreateRides
        assertEquals(1000L, created.priceCents)

        val final6 = talk.afterCreate(t6, CreateResult.Created(numbers = listOf(14), freeDrivers = 2), c6)
        assertEquals(
            """
            📝 *Corrida 14 anotada!*
            🏍️ A atendente vai chamar o próximo motoqueiro livre.
            ❌ Para desistir, escreva *cancelar*.
            """.trimIndent(),
            final6.reply,
        )
    }

    @Test
    fun `cena 2 do jeito solto quem ja e da casa e cade a moto`() {
        val ana = Passenger(
            id = "p-ana",
            name = "Ana",
            lastPickup = "Rua Goiás, 120, Centro",
            lastPickupPlaceId = "centro",
        )
        val now = at(30, 14, 9)
        var state = TalkState()

        val t1 = talk.handle(
            state,
            TalkInput("manda uma moto aqui em casa pra ir no hospital"),
            ctx(now = now, passenger = ana, freeDrivers = 0),
        )
        assertEquals(
            """
            📋 *Ana, confira a corrida:*
            📍 Buscar em: Rua Goiás, 120, Centro (o da última vez)
            🏁 Ir para: Hospital
            💰 Valor: R$ 10,00
            💵 Você paga ao motoqueiro, em dinheiro ou Pix.
            1. ✅ Confirmar
            2. ✏️ Mudar alguma coisa
            3. 📅 Marcar para outra hora
            4. ❌ Desistir
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val c2 = ctx(now = now, passenger = ana, freeDrivers = 0, nextKey = "k-27")
        val t2 = talk.handle(state, TalkInput("isso"), c2)
        assertEquals(TalkStep.START, t2.state.step)
        val final2 = talk.afterCreate(t2, CreateResult.Created(numbers = listOf(27), freeDrivers = 0), c2)
        assertEquals(
            """
            📝 *Corrida 27 anotada!*
            ⏳ Agora não tem motoqueiro livre no ponto. A atendente chama assim que um voltar.
            ❌ Para desistir, escreva *cancelar*.
            """.trimIndent(),
            final2.reply,
        )
        state = final2.state

        val rideWaiting = Ride(
            id = "r-27",
            number = 27,
            status = RideStatus.WAITING,
            groupKey = "k-27",
            passengerId = ana.id,
            passengerName = "Ana",
            pickup = "Rua Goiás, 120, Centro",
            dropoff = "Hospital",
            priceCents = 1000L,
            createdAt = now,
        )
        val t3 = talk.handle(
            state,
            TalkInput("cade a moto?"),
            ctx(now = at(30, 14, 11), passenger = ana, openRides = listOf(OpenRide(rideWaiting))),
        )
        assertTrue(t3.effects.isEmpty())
        assertEquals(
            """
            ⏳ *Sua corrida 27 está na lista.*
            Nenhum motoqueiro foi chamado ainda.
            1. 💬 Falar com a atendente
            2. ❌ Desistir da corrida
            """.trimIndent(),
            t3.reply,
        )
        state = t3.state

        val rideCalled = rideWaiting.copy(
            status = RideStatus.ON_ROAD,
            driverId = "d-joao",
            calledAt = at(30, 14, 12),
        )
        val t4 = talk.handle(
            state,
            TalkInput("e agora?"),
            ctx(now = at(30, 14, 13), passenger = ana, openRides = listOf(OpenRide(rideCalled, driverName = "João"))),
        )
        // Sem artigo antes do nome do motoqueiro e com emissão obrigatória de ToldDriver.
        assertEquals(listOf(TalkEffect.ToldDriver("r-27", "João")), t4.effects)
        assertEquals(
            """
            🏍️ *A base chamou João às 14:12 para te buscar.*
            1. 💬 Falar com a atendente
            2. ❌ Desistir da corrida
            """.trimIndent(),
            t4.reply,
        )
    }

    @Test
    fun `cena 3 mandar uma encomenda`() {
        val ana = Passenger(id = "p-ana", name = "Ana")
        var state = TalkState(step = TalkStep.MENU)

        val t1 = talk.handle(state, TalkInput("2"), ctx(passenger = ana))
        assertEquals(
            """
            📦 *O que é a encomenda?*
            Precisa caber na moto. Não levamos gás, combustível nem nada inflamável.
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val t2 = talk.handle(state, TalkInput("um documento"), ctx(passenger = ana))
        assertEquals(
            """
            📍 *Onde o motoqueiro pega?*
            Escreva a rua, o número e o bairro.
            """.trimIndent(),
            t2.reply,
        )
        state = t2.state

        val t3 = talk.handle(state, TalkInput("av brasil 300 centro"), ctx(passenger = ana))
        assertEquals(
            """
            🏁 *Onde ele entrega?*
            Escreva a rua, o número e o bairro.
            """.trimIndent(),
            t3.reply,
        )
        state = t3.state

        val t4 = talk.handle(state, TalkInput("rua bahia 45 santa rita"), ctx(passenger = ana))
        assertEquals(
            """
            👤 *Quem vai receber lá?*
            Escreva o nome e, se tiver, o telefone.
            """.trimIndent(),
            t4.reply,
        )
        state = t4.state

        val t5 = talk.handle(state, TalkInput("Paulo"), ctx(passenger = ana))
        assertEquals(
            """
            💵 *Quem paga o motoqueiro?*
            1. 🙋 Quem manda
            2. 🏠 Quem recebe
            """.trimIndent(),
            t5.reply,
        )
        state = t5.state

        val t6 = talk.handle(state, TalkInput("1"), ctx(passenger = ana))
        val pickupFormatted = RideUnderstanding.address("av brasil 300 centro", places).text
        val dropoffFormatted = RideUnderstanding.address("rua bahia 45 santa rita", places).text
        assertEquals(
            """
            📋 *Confira a entrega:*
            📦 Documento
            📍 Pegar em: $pickupFormatted
            🏁 Entregar em: $dropoffFormatted
            👤 Quem recebe: Paulo
            💰 Valor: R$ 10,00, pago por quem manda
            1. ✅ Confirmar
            2. ✏️ Mudar alguma coisa
            3. 📅 Marcar para outra hora
            4. ❌ Desistir
            """.trimIndent(),
            t6.reply,
        )
    }

    @Test
    fun `cena 4 marcar para outra hora e desistir`() {
        val ana = Passenger(
            id = "p-ana",
            name = "Ana",
            lastPickup = "Rua Goiás, 120, Centro",
            lastPickupPlaceId = "centro",
        )
        val wednesday = at(30, 14, 0)
        var state = TalkState()

        val t1 = talk.handle(state, TalkInput("quero uma moto amanha 7 da manha"), ctx(now = wednesday, passenger = ana))
        assertEquals(
            """
            📅 *Amanhã, quinta, às 07:00.*
            📍 Onde a moto te busca?
            Escreva a rua, o número e o bairro, ou responda 1.
            1. 📍 Rua Goiás, 120, Centro
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val t2 = talk.handle(state, TalkInput("1"), ctx(now = wednesday, passenger = ana))
        assertEquals(
            """
            🏁 *Para onde você vai?*
            Escreva o endereço ou o nome do lugar.
            """.trimIndent(),
            t2.reply,
        )
        state = t2.state

        val t3 = talk.handle(state, TalkInput("rua das flores 80 boa vista"), ctx(now = wednesday, passenger = ana))
        val dropoffFormatted = RideUnderstanding.address("rua das flores 80 boa vista", places).text
        assertEquals(
            """
            📋 *Confira a corrida:*
            📅 Amanhã, quinta, às 07:00
            📍 Buscar em: Rua Goiás, 120, Centro
            🏁 Ir para: $dropoffFormatted
            💰 Valor: R$ 12,00
            💵 Você paga ao motoqueiro, em dinheiro ou Pix.
            1. ✅ Confirmar
            2. ✏️ Mudar alguma coisa
            3. 📅 Trocar o dia e a hora
            4. ❌ Desistir
            """.trimIndent(),
            t3.reply,
        )
        state = t3.state

        val c4 = ctx(now = wednesday, passenger = ana, nextKey = "k-31")
        val t4 = talk.handle(state, TalkInput("1"), c4)
        val final4 = talk.afterCreate(t4, CreateResult.Created(numbers = listOf(31), freeDrivers = 2), c4)
        assertEquals(
            """
            📝 *Corrida 31 marcada: amanhã, quinta, às 07:00.*
            🔔 A atendente recebe um aviso antes dessa hora.
            ❌ Para desistir, escreva *cancelar*.
            """.trimIndent(),
            final4.reply,
        )
        state = final4.state

        val scheduledRide = Ride(
            id = "r-31",
            number = 31,
            status = RideStatus.SCHEDULED,
            groupKey = "k-31",
            passengerId = ana.id,
            passengerName = "Ana",
            pickup = "Rua Goiás, 120, Centro",
            dropoff = dropoffFormatted,
            priceCents = 1200L,
            scheduledAt = at(31, 7, 0),
            createdAt = wednesday,
        )
        val c5 = ctx(now = wednesday, passenger = ana, openRides = listOf(OpenRide(scheduledRide)))
        val t5 = talk.handle(state, TalkInput("cancelar"), c5)
        assertEquals(
            """
            ⚠️ *Cancelar a corrida de amanhã, às 07:00?*
            1. ❌ Sim, cancelar
            2. ↩️ Não, deixar marcada
            """.trimIndent(),
            t5.reply,
        )
        state = t5.state

        val t6 = talk.handle(state, TalkInput("1"), c5)
        assertEquals(listOf(TalkEffect.CancelRides("k-31")), t6.effects)
        assertEquals(TalkStep.START, t6.state.step)
        assertEquals(
            """
            ✅ *Corrida cancelada.*
            Quando precisar, é só chamar.
            """.trimIndent(),
            t6.reply,
        )
    }

    @Test
    fun `cena 5 preco lugar fora da lista e atendente`() {
        val ana = Passenger(id = "p-ana", name = "Ana")
        var state = TalkState()

        val t1 = talk.handle(state, TalkInput("quanto fica do centro no santa rita"), ctx(passenger = ana))
        assertEquals(
            """
            💰 *Do Centro para Santa Rita: R$ 10,00.*
            🌙 Das 22h às 6h: R$ 13,00.
            1. 🏍️ Pedir essa corrida
            2. 💬 Falar com a atendente
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val t2 = talk.handle(state, TalkInput("1"), ctx(passenger = ana))
        assertEquals(
            """
            📍 *Onde a moto te busca, no Centro?*
            Escreva a rua e o número.
            """.trimIndent(),
            t2.reply,
        )
        state = t2.state

        val t3 = talk.handle(
            state,
            TalkInput("rua goias 120, e na verdade vou pra fazenda do seu ze"),
            ctx(passenger = ana),
        )
        assertEquals(TalkStep.REVIEW, t3.state.step)
        assertNull(t3.state.shownPriceCents)
        assertEquals(
            """
            🏁 *Destino agora: Fazenda do Seu Ze. Antes era: Santa Rita.*
            📋 *Confira a corrida:*
            📍 Buscar em: ${t3.state.draft.pickup}
            🏁 Ir para: ${t3.state.draft.dropoff}
            💰 Valor: a atendente vai combinar com você
            1. 📩 Mandar para a atendente
            2. ✏️ Mudar alguma coisa
            3. 📅 Marcar para outra hora
            4. ❌ Desistir
            """.trimIndent(),
            t3.reply,
        )
        assertTrue(t3.state.draft.pickup.contains("120"))
        assertTrue(t3.state.draft.pickup.contains("Centro"))
        assertTrue(t3.state.draft.dropoff.lowercase().contains("fazenda"))
        state = t3.state

        val c4 = ctx(passenger = ana, nextKey = "k-quote")
        val t4 = talk.handle(state, TalkInput("1"), c4)
        val created = t4.effects.single() as TalkEffect.CreateRides
        assertNull(created.priceCents)
        val final4 = talk.afterCreate(t4, CreateResult.Created(numbers = listOf(40), freeDrivers = 2), c4)
        assertEquals(
            """
            💬 *Pronto, passei o seu pedido para a atendente.*
            Ela combina o valor com você por aqui. A moto só sai depois disso.
            """.trimIndent(),
            final4.reply,
        )
    }

    @Test
    fun `cena 6 coisas que aparecem no meio`() {
        val ana = Passenger(id = "p-ana", name = "Ana")
        var state = TalkState()

        val t1 = talk.handle(state, TalkInput("preciso de 2 motos, eu e minha filha"), ctx(passenger = ana))
        assertEquals(2, t1.state.draft.bikes)
        assertEquals(
            """
            🏍️🏍️ *São 2 motos, uma pessoa em cada.*
            📍 Onde elas buscam vocês?
            Escreva a rua, o número e o bairro.
            """.trimIndent(),
            t1.reply,
        )
        state = t1.state

        val t2 = talk.handle(state, TalkInput("to na frente da padaria do ze"), ctx(passenger = ana))
        assertEquals(TalkStep.ASK_PICKUP_AREA, t2.state.step)
        val expectedPickup = t2.state.draft.pickup.trimEnd('.')
        assertTrue(expectedPickup.lowercase().contains("padaria"))
        assertEquals(
            """
            📍 *$expectedPickup.*
            Qual é o bairro?
            """.trimIndent(),
            t2.reply,
        )
        state = t2.state

        val t3 = talk.handle(state, TalkInput("centro. tem troco pra 50?"), ctx(passenger = ana))
        assertEquals("centro", t3.state.draft.pickupPlaceId)
        assertEquals(5000L, t3.state.draft.changeForCents)
        assertTrue(t3.state.draft.pickup.lowercase().contains("padaria"))
        assertEquals(
            """
            💵 *Anotei: troco para R$ 50.*
            🏁 Para onde vocês vão?
            Escreva o endereço ou o nome do lugar.
            """.trimIndent(),
            t3.reply,
        )
        state = t3.state

        val t4 = talk.handle(state, TalkInput("banco, espera 5 min e volta"), ctx(passenger = ana))
        assertEquals(TalkStep.ROUND_TRIP, t4.state.step)
        assertEquals(
            """
            ⏳ *Com espera e volta, a atendente combina o valor.*
            1. 📩 Mandar para a atendente
            2. 🏍️ Só a ida ao banco
            3. 📅 Marcar para outra hora
            4. ❌ Desistir
            """.trimIndent(),
            t4.reply,
        )
    }

    @Test
    fun `cena 7 quando o motoqueiro ja foi chamado`() {
        val ana = Passenger(id = "p-ana", name = "Ana")
        val rideOnRoad = Ride(
            id = "r-14",
            number = 14,
            status = RideStatus.ON_ROAD,
            groupKey = "k-14",
            passengerId = ana.id,
            passengerName = "Ana",
            pickup = "Rua Goiás, 120, Centro",
            dropoff = "Rodoviária",
            priceCents = 1000L,
            createdAt = at(30, 14, 9),
            driverId = "d-joao",
            calledAt = at(30, 14, 12),
        )
        val open = listOf(OpenRide(rideOnRoad, driverName = "João"))
        val state0 = TalkState(step = TalkStep.RIDE_OPEN)

        val t1 = talk.handle(state0, TalkInput("cancela, peguei carona"), ctx(passenger = ana, openRides = open))
        assertEquals(listOf(TalkEffect.AskCancel("k-14")), t1.effects)
        assertEquals(
            """
            ⚠️ *João já foi chamado.*
            Passei o seu cancelamento para a atendente.
            """.trimIndent(),
            t1.reply,
        )

        val openAfterAsk = listOf(OpenRide(rideOnRoad.copy(cancelAskedAt = at(30, 14, 15)), driverName = "João"))
        val t2 = talk.handle(t1.state, TalkInput("ok"), ctx(passenger = ana, openRides = openAfterAsk))
        assertEquals("👍 *Certo.* A atendente continua com você por aqui.", t2.reply)
    }

    @Test
    fun `cena 8 audio e mensagem que nao entende`() {
        val state0 = TalkState()

        val t1 = talk.handle(state0, TalkInput("", InputKind.AUDIO), ctx(passenger = Passenger(id = "p-1")))
        assertEquals(TalkStep.MENU, t1.state.step)
        assertEquals(
            """
            🔇 *Ainda não consigo ouvir áudio.*
            Escreva para mim ou responda o número:
            1. 🏍️ Pedir uma moto
            2. 📦 Mandar uma encomenda
            3. 💰 Saber o preço
            4. 💬 Falar com a atendente
            """.trimIndent(),
            t1.reply,
        )

        val t2 = talk.handle(t1.state, TalkInput("kkkk"), ctx(passenger = Passenger(id = "p-1")))
        assertEquals(TalkStep.MENU, t2.state.step)
        assertEquals(
            """
            🤔 *Não entendi. Do que você precisa?*
            1. 🏍️ Pedir uma moto
            2. 📦 Mandar uma encomenda
            3. 💰 Saber o preço
            4. 💬 Falar com a atendente
            """.trimIndent(),
            t2.reply,
        )
    }

    @Test
    fun `cena 9 fora do horario base fechada`() {
        val twoAm = at(30, 2, 0)
        val t1 = talk.handle(TalkState(), TalkInput("oi"), ctx(now = twoAm, passenger = Passenger(id = "p-1")))
        assertEquals(TalkStep.CLOSED_MENU, t1.state.step)
        assertEquals(
            """
            🌙 *Boa noite! A Mototáxi Central está fechada agora.*
            🕕 Abrimos às 06:00.
            1. 📅 Marcar uma corrida para depois das 06:00
            2. 💰 Saber o preço
            """.trimIndent(),
            t1.reply,
        )
    }

    @Test
    fun `mensagens prontas para motoqueiro passageira e correcao`() {
        val ride = Ride(
            id = "r-14",
            number = 14,
            kind = RideKind.PASSENGER,
            status = RideStatus.ON_ROAD,
            groupKey = "k-14",
            passengerName = "Ana",
            passengerPhone = "(34) 90000-0014",
            pickup = "Rua Goiás, 120, Centro",
            dropoff = "Rodoviária",
            priceCents = 1000L,
            createdAt = at(30, 14, 9),
            driverId = "d-joao",
            calledAt = at(30, 14, 12),
            toldDriverName = "João",
        )

        val driverMsg = TalkTexts.driverMessage(ride, "João", settings)
        assertEquals(
            """
            🏍️ *João, corrida 14*
            📍 Buscar em: Rua Goiás, 120, Centro
            🏁 Levar para: Rodoviária
            👤 Quem vai: Ana
            📱 (34) 90000-0014
            💰 Receber: R$ 10,00 (dinheiro ou Pix)
            🗺️ Mapa: https://maps.google.com/?q=Rua+Goi%C3%A1s%2C+120%2C+Centro%2C+Monte+Carmelo%2C+MG
            """.trimIndent(),
            driverMsg,
        )

        val passengerMsg = TalkTexts.passengerMessage(ride, "João", settings)
        assertEquals(
            """
            🏍️ *Ana, a base chamou João para te buscar!*
            📍 Rua Goiás, 120, Centro
            💰 R$ 10,00, em dinheiro ou Pix
            """.trimIndent(),
            passengerMsg,
        )

        val correctionWaiting = TalkTexts.correctionMessage(ride.copy(status = RideStatus.WAITING), settings)
        assertTrue(correctionWaiting.contains("João não pôde ir"))
        assertTrue(!correctionWaiting.contains("o João"))

        assertEquals("R$ 10,00", TalkTexts.money(1000L))
        assertEquals("R$ 1.234,56", TalkTexts.money(123456L))
        assertEquals("R$ 0,00", TalkTexts.money(0L))
    }
}
