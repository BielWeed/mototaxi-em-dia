package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** A corrida sai com preço para qualquer bairro da cidade; outra cidade, roça e viagem nunca saem pelo preço normal. */
class NormalPriceTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(
        name = "Base", city = "Monte Carmelo, MG", normalPriceCents = 900, nightExtraCents = 300, nightStartMinute = 22 * 60, nightEndMinute = 6 * 60,
    )
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
    private val places = listOf(
        Place("centro", "Centro", 800),
        Place("santa-rita", "Santa Rita", 1000),
        Place("boa-vista", "Boa Vista", 1500),
        Place("rodoviaria", "Rodoviária", 1000),
    )

    private fun at(hour: Int) =
        ZonedDateTime.of(2026, 12, 31, hour, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()

    private fun ctx(base: BaseSettings = settings, list: List<Place> = places, now: Long = at(14)) =
        TalkContext(base, hours, list, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun price(pickup: String, dropoff: String, base: BaseSettings = settings, now: Long = at(14)): Long? {
        fun id(text: String) = RideUnderstanding.address(text, places).place?.id.orEmpty()
        return Prices.quoteAddresses(pickup, id(pickup), dropoff, id(dropoff), now, places, base)
    }

    private val inTown = "Rua das Acácias, 1207, Bairro Vila Nova"

    @Test
    fun `conversa do print sai com preco e congela na confirmacao`() {
        val c = ctx()
        val t1 = talk.handle(TalkState(TalkStep.ASK_PICKUP), TalkInput("Rua das Acácias número 1207, bairro vila nova"), c)
        assertEquals(TalkStep.ASK_DROPOFF, t1.state.step)
        val t2 = talk.handle(t1.state, TalkInput("Centro"), c)
        assertEquals(900L, t2.state.shownPriceCents)
        assertTrue(t2.reply!!, t2.reply!!.contains("Valor: R$ 9"))
        assertFalse(t2.reply!!, t2.reply!!.contains("combinar"))

        // A base muda o preço enquanto a pessoa lê: vale o que o resumo mostrou.
        val t3 = talk.handle(t2.state, TalkInput("1"), ctx(settings.copy(normalPriceCents = 2000)))
        assertEquals(900L, t3.effects.filterIsInstance<TalkEffect.CreateRides>().single().priceCents)
    }

    @Test
    fun `regra do mais caro do destino e da noite valem com o preco normal`() {
        assertEquals(900L, price(inTown, "Centro"))
        assertEquals(1500L, price(inTown, "Boa Vista"))
        assertEquals(900L, price(inTown, "Rua B, 10, Jardim América"))
        assertEquals(1200L, price(inTown, "Centro", now = at(23)))
        val destination = settings.copy(priceRule = PriceRule.DESTINATION)
        assertEquals(800L, price(inTown, "Centro", destination))
        assertEquals(900L, price("Centro", inTown, destination))
    }

    @Test
    fun `sem preco normal cadastrado o robo nunca inventa`() {
        assertNull(price(inTown, "Centro", settings.copy(normalPriceCents = 0)))
        assertEquals(1000L, price("Centro", "Santa Rita", settings.copy(normalPriceCents = 0)))
    }

    @Test
    fun `outra cidade roca e viagem ficam com a atendente`() {
        for (far in listOf(
            "Araguari", "araguari mg", "Araguari, MG", "Uberlândia", "uberlandea", "Patrocínio", "Catalão GO", "catalão", "São Paulo",
            "Rua Goiás, 45, Araguari", "Rua Goiás, 45, Centro, Uberlândia", "rua goias 45 araguari", "rua goias 45 centro uberlandia",
            "rodoviaria de araguari", "Rodoviária, Uberlândia", "centro de patrocinio", "hospital de uberlandia", "viagem para brasilia",
            "Curitiba PR", "Salvador, Bahia", "Fazenda Boa Sorte", "Sítio do Zé, bairro Vila Nova", "chacara 3 irmaos", "zona rural, vila nova",
            "Rodovia MG-190, km 5", "MG 190, vila nova", "povoado do salto", "outra cidade", "cidade vizinha, vila nova",
        )) {
            assertNull("ida '$far'", price(inTown, far))
            assertNull("volta '$far'", price(far, "Centro"))
        }
    }

    @Test
    fun `bairro ou rua com nome de cidade continua dentro da cidade`() {
        for (near in listOf(
            "Rua Patrocínio, 45, Vila Nova", "Avenida Uberlândia, 300, Jardim América", "rua araguari 45 bairro vila nova",
            "Rua B, 10, Bairro Boa Esperança", "bairro boa esperança", "Vila Nova", "Jardim América", "b. vila nova", "b vila nova",
            "Rua B, 10, b. vila nova", "bairro vila nova, rua b 10", "vila nova, rua b 10", "vila nova rua b, 10", "Rua B, 10, Vila Nova, Monte Carmelo",
            "Rua B, 10, Vila Nova, Monte Carmelo MG", "Rua B, 10, Vila Nova, Monte Carmelo, MG", "mercado do João, vila nova",
        )) {
            assertEquals("'$near'", 900L, price("Centro", near))
        }
    }

    @Test
    fun `cidade que a base cadastrou na lista tem o preco dela`() {
        val withCity = places + Place("araguari", "Araguari", 15000)
        val quote = Prices.quoteAddresses("Centro", "centro", "Araguari", "araguari", at(14), withCity, settings)
        assertEquals(15000L, quote)
    }

    @Test
    fun `lugar da lista dito antes da rua ou quase igual nunca cai no preco normal`() {
        assertEquals(1500L, price("Centro", "bairro boa vista, rua b 10"))
        assertEquals(1500L, price("Centro", "Rua B, 10, b. boa vista"))
        for (doubt in listOf("Rua B, 10, bairro Boa Vsta", "Rua B, 10, bairro Residencial Boa Vista Dois")) {
            val cents = price("Centro", doubt)
            assertTrue("'$doubt' = $cents", cents == null || cents == 1500L)
        }
    }

    @Test
    fun `endereco sem bairro conhecido pergunta e so entao da preco`() {
        val order = RideDraft(pickup = "Centro", pickupPlaceId = "centro")
        val asked = talk.handle(TalkState(TalkStep.ASK_DROPOFF, order), TalkInput("rua b 10"), ctx())
        assertEquals(TalkStep.ASK_DROPOFF_AREA, asked.state.step)
        assertEquals(900L, talk.handle(asked.state, TalkInput("esperança"), ctx()).state.shownPriceCents)
        assertEquals(1500L, talk.handle(asked.state, TalkInput("boa vista"), ctx()).state.shownPriceCents)
        for (unknown in listOf("não sei", "araguari", "perto da igreja", "monte carmelo")) {
            val t = talk.handle(asked.state, TalkInput(unknown), ctx())
            assertEquals("'$unknown'", TalkStep.REVIEW, t.state.step)
            assertNull("'$unknown'", t.state.shownPriceCents)
        }

        // Só o nome do bairro como destino: confirma uma vez e não perde o preço.
        val bare = talk.handle(TalkState(TalkStep.ASK_DROPOFF, order), TalkInput("esperança"), ctx())
        val done = if (bare.state.step == TalkStep.REVIEW) bare else talk.handle(bare.state, TalkInput("esperança"), ctx())
        assertEquals(900L, done.state.shownPriceCents)
        assertEquals("Bairro Esperança", done.state.draft.dropoff)
    }

    @Test
    fun `outra cidade vai direto ao resumo sem perguntar bairro`() {
        val t = talk.handle(TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Centro", pickupPlaceId = "centro")), TalkInput("araguari"), ctx())
        assertEquals(TalkStep.REVIEW, t.state.step)
        assertNull(t.state.shownPriceCents)
    }

    @Test
    fun `quem so pergunta o preco tambem recebe o normal`() {
        val c = ctx()
        val t = talk.handle(TalkState(), TalkInput("quanto custa da vila nova pro centro?"), c)
        assertEquals(t.reply, TalkStep.PRICE_SHOWN, t.state.step)
        assertTrue(t.reply!!, t.reply!!.contains("R$ 9"))
        assertTrue(t.reply!!, t.reply!!.contains("R$ 12"))

        val one = talk.handle(TalkState(TalkStep.PRICE_ASK), TalkInput("esperança"), c)
        assertEquals(one.reply, TalkStep.PRICE_ASK, one.state.step)
        assertTrue(one.reply!!, one.reply!!.contains("além de Bairro Esperança"))
        val two = talk.handle(one.state, TalkInput("boa vista"), c)
        assertEquals(two.reply, TalkStep.PRICE_SHOWN, two.state.step)
        assertTrue(two.reply!!, two.reply!!.contains("R$ 15"))

        val order = talk.handle(two.state, TalkInput("1"), c)
        assertEquals(order.reply, TalkStep.ASK_PICKUP, order.state.step)
        assertEquals("", order.state.draft.pickup)

        for (far in listOf("quanto custa do centro pra araguari?", "quanto custa da vila nova pra uberlandia?")) {
            val out = talk.handle(TalkState(), TalkInput(far), c)
            assertTrue("'$far': ${out.reply}", out.reply!!.contains("A atendente combina o valor"))
        }
    }

    @Test
    fun `estado antigo sem a marca continua abrindo e sem inventar preco`() {
        assertEquals(0L, BaseSettings().normalPriceCents)
        assertNull(Prices.quoteAddresses("", "", "", "", at(14), places, settings))
    }
}
