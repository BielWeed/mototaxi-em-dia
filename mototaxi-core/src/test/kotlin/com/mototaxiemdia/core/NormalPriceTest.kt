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
    private val talk = SayingYes()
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
        // O endereço chega aqui como a conversa o grava, já arrumado, e não como a pessoa digitou.
        val from = RideUnderstanding.address(pickup, places)
        val to = RideUnderstanding.address(dropoff, places)
        return Prices.quoteAddresses(from.text, from.place?.id.orEmpty(), to.text, to.place?.id.orEmpty(), now, places, base)
    }

    /** Diz o destino numa corrida que sai do Centro e responde às perguntas do bairro com [answers]. */
    private fun ride(dropoff: String, vararg answers: String, base: BaseSettings = settings, list: List<Place> = places): TalkState {
        val c = ctx(base, list)
        val start = TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Centro", pickupPlaceId = "centro"))
        return answers.fold(talk.handle(start, TalkInput(dropoff), c).state) { state, answer -> talk.handle(state, TalkInput(answer), c).state }
    }

    private fun assertAttendant(state: TalkState, message: String) {
        assertEquals(message, TalkStep.REVIEW, state.step)
        assertNull(message, state.shownPriceCents)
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
        for (unknown in listOf("não sei", "perto da igreja", "monte carmelo")) {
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
    fun `outra cidade com a sigla vai direto ao resumo sem perguntar bairro`() {
        val t = talk.handle(TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Centro", pickupPlaceId = "centro")), TalkInput("araguari mg"), ctx())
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

    @Test
    fun `cidade no meio da frase nunca sai pelo preco normal nem pelo da lista`() {
        for (far in listOf(
            "rua goias 45 vila nova uberlandia", "rua goias 45, bairro santa monica uberlandia mg", "jardim america araguari",
            "casa da minha mae em araguari", "uberlandia no centro", "clinica em uberlandia", "rua goias 45 centro uberlandia",
            "bairro santa monica, uberlandia mg", "b. santa monica uberlandia", "rua goias 45 casa 2 vila nova araguari",
        )) assertAttendant(ride(far), "'$far'")

        // Pode ser cidade ou bairro: pergunta uma vez. Dizer outro bairro no lugar da resposta não vira preço.
        for (doubt in listOf("rua goias 45 araguari", "araguari", "uberlandea", "Rua Goiás, 45, Araguari")) {
            assertEquals("'$doubt'", TalkStep.ASK_DROPOFF_AREA, ride(doubt).step)
            assertAttendant(ride(doubt, "2"), "'$doubt' 2")
            assertAttendant(ride(doubt, "é outra cidade"), "'$doubt' outra cidade")
            assertAttendant(ride(doubt, "vila nova"), "'$doubt' vila nova")
            assertAttendant(ride(doubt, "centro"), "'$doubt' centro")
        }
        for (answer in listOf("vila nova uberlandia", "araguari mg", "la em uberlandia mg", "centro de uberlandia")) {
            assertAttendant(ride("rua b 10", answer), "resposta '$answer'")
        }
    }

    @Test
    fun `bairro com nome de cidade se confirma uma vez e tem preco`() {
        for (answers in listOf(listOf("santa luzia", "1"), listOf("santa luzia", "sim"), listOf("bairro santa luzia"))) {
            val done = ride("rua b 10", *answers.toTypedArray())
            assertEquals("$answers", 900L, done.shownPriceCents)
            assertEquals("Rua B, 10, Bairro Santa Luzia", done.draft.dropoff)
        }
        assertEquals(900L, ride("santa luzia", "1").shownPriceCents)
        assertEquals(900L, ride("rua b, 10, santa luzia", "sim").shownPriceCents)
        assertEquals(900L, ride("rua b 10, bairro nossa senhora aparecida").shownPriceCents)
        assertEquals(900L, ride("rua b 10, jardim primavera").shownPriceCents)
        // Na lista não há dúvida.
        val listed = places + Place("sl", "Santa Luzia", 1300)
        assertEquals(1300L, ride("santa luzia", list = listed).shownPriceCents)
    }

    @Test
    fun `recado depois da virgula nao vira bairro`() {
        for (chat in listOf("obg", "valeu", "pode vir", "vem logo", "dona maria", "to esperando", "por favor", "é rapido")) {
            assertEquals("'$chat'", TalkStep.ASK_DROPOFF_AREA, ride("rua das flores 120, $chat").step)
            assertNull("'$chat'", areaSaidIn("Rua das Flores, 120, $chat", settings.city))
        }
        for (street in listOf("rua antonio b lima 45", "rua jose b. oliveira, 120")) {
            assertEquals("'$street'", TalkStep.ASK_DROPOFF_AREA, ride(street).step)
        }
        for (answer in listOf("nsei", "sla", "ja falei", "manda logo", "não lembro", "n sei", "sei nao")) {
            val done = ride("rua b 10", answer)
            assertAttendant(done, "'$answer'")
            assertEquals("'$answer'", "Rua B, 10", done.draft.dropoff)
        }
    }

    @Test
    fun `nome solto depois da rua se confirma com sim ou se corrige`() {
        val asked = talk.handle(
            TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Centro", pickupPlaceId = "centro")), TalkInput("rua b 10, esperança"), ctx(),
        )
        assertTrue(asked.reply!!, asked.reply!!.contains("O bairro é Esperança?"))
        assertEquals(900L, ride("rua b 10, esperança", "sim").shownPriceCents)
        assertEquals("Rua B, 10, Bairro Esperança", ride("rua b 10, esperança", "1").draft.dropoff)
        assertEquals(1500L, ride("rua b 10, esperança", "boa vista").shownPriceCents)
        assertEquals(1500L, ride("rua b 10, esperança", "não", "boa vista").shownPriceCents)
        assertEquals(900L, ride("rua b 10, condominio sol", "1").shownPriceCents)
    }

    @Test
    fun `nome do estabelecimento nao se perde no endereco`() {
        val market = ride("mercado do ze na vila nova")
        assertEquals("Mercado do Ze na Vila Nova", market.draft.dropoff)
        assertEquals(900L, market.shownPriceCents)
        assertEquals("Casa da Maria no Jardim Oriente", ride("casa da maria no jardim oriente").draft.dropoff)
        // Nome de clínica igual ao de cidade não é outra cidade; "de" diz que é.
        assertEquals(TalkStep.ASK_DROPOFF_AREA, ride("clinica santa luzia").step)
        assertAttendant(ride("clinica de patrocinio"), "clinica de patrocinio")
        assertEquals("Rua B, 10", ride("rua b 10", "bairro").draft.dropoff)
    }

    @Test
    fun `nome de cidade solto em qualquer ponto nunca vira preco`() {
        val phrases = listOf(
            "uberlandia bairro santa monica", "patos de minas bairro centro", "uberlandia rua goias 45 vila nova", "rua goias 45 vila nova udi",
            "rua goias 45 vila nova uberlandea", "clinica uberlandia", "hospital uberlandia", "shopping uberlandia", "consulta uberlandia",
            "rua goias em uberlandia", "uberlandia agora", "br365 posto trevo", "mg190 km5", "casa da maria araguari",
            "clinica uberlandia perto do mercado", "clinica uberlandia bairro santa monica", "araguari amanha as 8", "vila nova bh",
        )
        for (far in phrases) {
            assertNull("'$far'", ride(far).shownPriceCents)
            for (answer in listOf("centro", "vila nova", "bairro vila nova")) {
                val next = ride(far, answer)
                assertNull("'$far' => '$answer' ${next.draft}", next.shownPriceCents)
            }
        }
        // Nome de rua, de clínica ou de bairro que lembra cidade continua sendo daqui.
        for (local in listOf("rua patrocinio 45", "rua padre joao pinheiro", "rua nova uberlandia 45", "clinica santa luzia", "colegio nossa senhora aparecida", "av governador valadares 10")) {
            assertEquals("'$local'", 900L, ride(local, "vila nova").shownPriceCents)
        }
    }

    @Test
    fun `pergunta de preco com um lugar so pede o outro`() {
        for (text in listOf("quanto custa pro centro", "quanto fica pra boa vista", "quanto custa pra vila nova", "qual o valor pra vila nova", "quanto cobra pra ir no jardim america")) {
            val t = talk.handle(TalkState(), TalkInput(text), ctx())
            assertEquals("'$text' ${t.reply}", TalkStep.PRICE_ASK, t.state.step)
            assertTrue("'$text' ${t.reply}", t.reply!!.contains("Qual é o outro bairro além de"))
        }
        val asked = talk.handle(TalkState(), TalkInput("quanto custa pro centro"), ctx()).state
        assertTrue(talk.handle(asked, TalkInput("boa vista"), ctx()).reply!!.contains("R$ 15,00"))
        val both = talk.handle(TalkState(), TalkInput("quanto custa do centro pra boa vista?"), ctx())
        assertTrue(both.reply!!, both.reply!!.contains("R$ 15,00"))
        for (far in listOf("quanto custa do centro pra araguari bairro goias", "quanto custa do centro pra uberlandia vila nova")) {
            val t = talk.handle(TalkState(), TalkInput(far), ctx())
            assertTrue("'$far' ${t.reply}", !t.reply!!.contains("R$"))
        }
    }

    @Test
    fun `resposta a pergunta de sim ou nao nunca cai no sentido errado`() {
        val loose = "rua b 10, esperança"
        for (yes in listOf("1", "sim", "s", "exato", "aham", "claro", "correto", "é isso", "isso mesmo", "é sim", "é esperança", "bairro esperança")) {
            assertEquals("'$yes'", "Rua B, 10, Bairro Esperança", ride(loose, yes).draft.dropoff.replace("é ", ""))
            assertEquals("'$yes'", 900L, ride(loose, yes).shownPriceCents)
        }
        for (no in listOf("2", "não", "errado", "não é", "não é esse")) {
            assertEquals("'$no'", TalkStep.ASK_DROPOFF_AREA, ride(loose, no).step)
            for (after in listOf("ok", "sim")) assertNull("'$no' '$after'", ride(loose, no, after).shownPriceCents)
            assertEquals("'$no'", 1500L, ride(loose, no, "boa vista").shownPriceCents)
        }
        assertEquals(900L, ride(loose, "nao, é vila nova").shownPriceCents)
        assertTrue(ride(loose, "nao, é vila nova").draft.dropoff.endsWith("Vila Nova"))
        // Quem só diz "não" chega à atendente, e não a uma pergunta sem fim.
        assertEquals(TalkStep.HANDOFF, ride(loose, "não", "não", "não", "não").step)
        for (yes in listOf("é daqui", "sim, é bairro", "bairro santa luzia", "sim", "é bairro daqui")) {
            assertEquals("'$yes'", 900L, ride("santa luzia", yes).shownPriceCents)
        }
        for (no in listOf("2", "não", "é outra cidade", "é a cidade", "não é daqui")) assertNull("'$no'", ride("santa luzia", no).shownPriceCents)
    }

    @Test
    fun `endereco mudado com o resumo na tela passa pelas mesmas perguntas`() {
        val shown = ride("rua b 10 vila nova")
        assertEquals(900L, shown.shownPriceCents)
        fun say(vararg texts: String) = texts.fold(shown) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
        assertEquals(TalkStep.ASK_DROPOFF_AREA, say("vou pra santa luzia").step)
        assertEquals(900L, say("vou pra santa luzia", "1").shownPriceCents)
        assertAttendant(say("vou pra santa luzia", "2"), "santa luzia 2")
        for (city in listOf("e em uberlandia", "é em Uberlândia", "uberlandia")) {
            assertNull("'$city'", say(city).shownPriceCents)
            assertAttendant(say(city, "2"), "'$city' 2")
        }
        assertAttendant(say("uberlandia mg"), "uberlandia mg")
        assertEquals(TalkStep.ASK_DROPOFF_AREA, ride("araguari", "ok").step)
        for (chat in listOf("meu nome é santana", "obrigado", "bom dia", "pode mandar")) assertEquals("'$chat'", "Rua B, 10 Vila Nova", say(chat).draft.dropoff)
    }

    @Test
    fun `cidade com de no nome nao e cortada ao meio`() {
        val hospital = places + Place("h", "Hospital", 1000)
        for (far in listOf(
            "patos de minas no centro", "estrela do sul no centro", "carmo do paranaiba no centro", "patos de minas na rodoviaria", "patos de minas no hospital",
            "monte alegre de minas na vila nova", "shopping de uberlandia no centro", "fazenda do joao na boa vista", "roça do ze na boa vista",
        )) {
            val state = ride(far, list = hospital)
            assertNull("'$far' ${state.draft}", state.shownPriceCents)
            assertTrue("'$far' ${state.draft}", splitWords(state.draft.dropoff) == splitWords(far))
        }
        val first = listOf("quero ir pra patos de minas no centro", "rua b 10 vila nova").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
        assertNull("${first.draft}", first.shownPriceCents)
        assertNull(ride("vou pra patos", "centro").shownPriceCents)
        assertNull(ride("cidade uberlandia centro", "centro").shownPriceCents)
        // Origem e destino numa frase só continuam valendo.
        val both = talk.handle(TalkState(), TalkInput("quero uma moto do centro na boa vista"), ctx()).state
        assertEquals(1500L, both.shownPriceCents)
    }

    @Test
    fun `estabelecimento com nome de cidade pergunta se fica aqui e rua com bairro nao pergunta`() {
        for (local in listOf("rua quintino bocaiuva, centro", "rua carlos santos, centro", "rua santos dumont, centro", "rua antonio machado, bairro centro")) {
            assertEquals("'$local'", 800L, ride(local).shownPriceCents)
        }
        for (shop in listOf("farmacia central, centro", "farmacia central, bairro centro", "supermercado bela vista, centro", "clinica vitoria, centro", "loja da luz, centro", "rua b 10, centro, casa da vitoria")) {
            val asked = ride(shop)
            if (asked.shownPriceCents == 800L) continue
            assertEquals("'$shop'", TalkStep.ASK_DROPOFF_AREA, asked.step)
            for (yes in listOf("1", "sim", "simm", "sim senhor", "é aqui", "fica aqui", "aqui em monte carmelo", "isso")) assertEquals("'$shop' '$yes'", 800L, ride(shop, yes).shownPriceCents)
            for (no in listOf("2", "não", "é outra cidade")) assertAttendant(ride(shop, no), "'$shop' '$no'")
        }
        for (full in listOf("rua b 10, vila nova, perto do mercado oliveira", "rua b 10, bairro vila nova, casa da cristina")) {
            assertEquals("'$full'", 900L, ride(full).shownPriceCents)
        }
        assertEquals("Rua B, 10, ref. Portal, Bairro Alvorada", ride("rua b 10, portal", "nao o bairro é alvorada").draft.dropoff)
        assertNull(ride("cidade uberlandea centro", "centro").shownPriceCents)
        assertEquals(1500L, ride("farmacia central, boa vista", "1").shownPriceCents)
        assertEquals(800L, ride("farmacia central", "centro", "1").shownPriceCents)
        assertEquals(800L, ride("farmacia central", "1", "centro").shownPriceCents)
        assertEquals(900L, ride("casa da mariana, bairro vila nova", "1").shownPriceCents)
        val question = talk.handle(TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Centro", pickupPlaceId = "centro")), TalkInput("clinica uberlandia"), ctx()).reply!!
        assertTrue(question, question.contains("Clinica Uberlandia: fica aqui em Monte Carmelo?"))
        for (answer in listOf("não é cidade, é bairro", "nao e cidade")) assertEquals("'$answer'", 900L, ride("santa luzia", answer).shownPriceCents)
    }

    @Test
    fun `do X na Y e origem e destino depois de qualquer palavra`() {
        val hospital = places + Place("h", "Hospital", 1000)
        for (text in listOf(
            "me leva do centro na boa vista", "tem como me levar do centro na boa vista", "moto urgente do centro na boa vista", "moça, do centro na boa vista",
            "qto do centro na boa vista", "minha mae vai do centro na boa vista", "moto pra minha mae do centro na boa vista", "manda uma moto aqui do centro na boa vista",
        )) {
            val state = talk.handle(TalkState(), TalkInput(text), ctx(list = hospital)).state
            assertTrue("'$text' $state", state.shownPriceCents == 1500L || (state.draft.pickup == "Centro" && state.draft.dropoff == "Boa Vista"))
        }
        val parcel = talk.handle(TalkState(), TalkInput("levar uma encomenda do centro na boa vista"), ctx()).state.draft
        assertEquals("Centro" to "Boa Vista", parcel.pickup to parcel.dropoff)
        assertEquals("Farmacia do Centro na Boa Vista", ride("farmacia do centro na boa vista").draft.dropoff)
    }

    @Test
    fun `rua de outra cidade com bairro na mesma mensagem pergunta`() {
        for (far in listOf(
            "rua goias uberlandia, bairro santa monica", "avenida rondon pacheco uberlandia, jardim karaiba", "rua tiradentes araguari, bairro goias",
            "rua goias araguari, centro", "rua goias 45, centro, shopping uberlandia", "avenida joao naves de avila uberlandia, bairro santa monica",
            "avenida joao naves de avila uberlandia 45, bairro santa monica", "rua goias de araguari, centro", "rua goias de uberlandea, centro",
        )) {
            assertNull("'$far'", ride(far).shownPriceCents)
            assertAttendant(ride(far, "2"), "'$far' 2")
        }
    }

    @Test
    fun `destino dito na primeira mensagem tambem e perguntado`() {
        for (first in listOf("quero ir na farmacia central no centro", "quero ir no mercado oliveira no centro", "quero ir no posto ipiranga, centro")) {
            val said = listOf(first, "boa vista").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
            assertTrue("'$first' $said", said.shownPriceCents == 1500L || said.step == TalkStep.ASK_DROPOFF_AREA)
            if (said.step == TalkStep.ASK_DROPOFF_AREA) assertEquals(first, 1500L, talk.handle(said, TalkInput("1"), ctx()).state.shownPriceCents)
        }
        val street = listOf("quero ir na rua b 10", "rua c 5 centro").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
        assertEquals("$street", TalkStep.ASK_DROPOFF_AREA, street.step)
    }

    private fun first(text: String) = talk.handle(TalkState(), TalkInput(text), ctx()).state

    @Test
    fun `moto pedida num endereco guarda a busca`() {
        for (text in listOf(
            "quero uma moto na Rua B 10, bairro Vila Nova, para a Rodoviária", "preciso de uma moto na rua b 10, bairro vila nova, pra rodoviaria",
            "manda uma moto na rua b 10, vila nova, quero ir na rodoviaria", "manda uma moto urgente aqui na rua b 10, bairro vila nova pra rodoviaria",
            "quero um mototaxi na rua b 10 bairro vila nova, vou pra rodoviaria",
        )) {
            val state = first(text)
            assertEquals("'$text' $state", 1000L, state.shownPriceCents)
            assertTrue("'$text' ${state.draft}", state.draft.pickup.startsWith("Rua B, 10") && state.draft.pickup.endsWith("Vila Nova"))
        }
        for (text in listOf("quero uma moto na rua b 10, bairro vila nova", "manda uma moto na rua b 10 centro", "quero uma moto na padaria do ze, centro")) {
            val state = first(text)
            assertEquals("'$text' $state", TalkStep.ASK_DROPOFF, state.step)
            assertTrue("'$text' ${state.draft}", state.draft.pickup.isNotBlank() && state.draft.dropoff.isBlank())
        }
        assertEquals(1500L, first("preciso de uma moto no centro, vou pra boa vista").shownPriceCents)
        assertEquals("", first("quero uma moto no centro").draft.pickup)
        for (text in listOf("quero uma moto no momento", "quero uma moto na hora", "preciso de uma moto em dinheiro")) assertEquals("'$text'", "", first(text).draft.pickup)
        assertAttendant(listOf("quero uma moto na fazenda do joao pra boa vista", "sitio do joao").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }, "fazenda")
    }

    @Test
    fun `destino dito antes de saindo de`() {
        for ((text, price) in listOf(
            "quero ir pra boa vista saindo da rua b 45 no centro" to 1500L, "quero ir pra boa vista saindo do centro" to 1500L,
            "quero ir pra boa vista, saindo do centro" to 1500L, "vou pro centro, estou na boa vista" to 1500L, "me leva na boa vista, to no centro" to 1500L,
            "quero uma moto pra boa vista saindo do bairro vila nova" to 1500L, "quero ir pro centro saindo do bairro vila nova" to 900L,
        )) {
            val state = first(text)
            assertEquals("'$text' $state", price, state.shownPriceCents)
        }
        val home = first("quero ir pra boa vista saindo da casa da maria no centro")
        assertEquals("$home", "Casa da Maria no Centro" to "Boa Vista", home.draft.pickup to home.draft.dropoff)
        assertNull(first("quero ir em uberlandia saindo do centro").shownPriceCents)
    }

    private fun priceAfter(vararg said: String) = said.fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }.shownPriceCents

    /** Achado da revisão: na primeira frase, cidade ou roça em qualquer ponto não pode sumir e virar preço normal. */
    @Test
    fun `cidade ou roca dita na primeira frase nao some`() {
        val far = listOf("uberlandia", "araguari", "patos de minas", "bh", "mariana", "vitoria", "santos", "uberlandea", "fazenda do joao")
        for (go in listOf("quero ir", "quero ir p", "quero ir p/", "quero ir pra", "me leva pro shopping", "vou", "vou viajar", "vou viajar pra", "corrida")) for (city in far) {
            for (rest in listOf("do centro na boa vista", "da rodoviaria no centro", "da rua b 10 no centro")) assertNull("$go $city $rest", priceAfter("$go $city $rest"))
        }
        for (city in listOf("uberlandia", "araguari", "fazenda do joao")) {
            for (leaving in listOf("saindo do centro passando em", "saindo do centro e depois", "saindo agora de", "saindo de casa em", "saindo pra")) {
                assertNull("$leaving $city", priceAfter("quero ir pra boa vista $leaving $city", "centro"))
            }
            assertNull(city, priceAfter("quero uma moto em casa em $city pra boa vista", "centro"))
            assertNull(city, priceAfter("quero uma moto na $city pra boa vista", "centro"))
            assertNull(city, priceAfter("em $city preciso de uma moto no centro, vou pra boa vista"))
        }
    }

    @Test
    fun `busca nova dita na hora do destino nao some`() {
        fun answer(text: String) = listOf("to no centro, quero uma moto", text).fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
        for (text in listOf(
            "vou pra boa vista saindo da fazenda do joao", "vou pra boa vista, to na roca", "vou pra boa vista saindo do hospital de uberlandia",
            "vou pra boa vista saindo da rua b 10 em uberlandia", "me busca na roca e me leva na boa vista",
        )) assertNull("'$text' ${answer(text)}", answer(text).shownPriceCents)
        val moved = answer("vou pra boa vista saindo da santa rita")
        assertEquals("$moved", "Santa Rita" to "Boa Vista", moved.draft.pickup to moved.draft.dropoff)
        val same = answer("vou pra boa vista")
        assertEquals("$same", "Centro" to "Boa Vista", same.draft.pickup to same.draft.dropoff)
        assertEquals(1500L, same.shownPriceCents)
    }

    @Test
    fun `nome do destino nao apaga o endereco de busca`() {
        fun answer(pickup: String, text: String) = listOf("quero uma moto", pickup, text).fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx()).state }
        for (text in listOf(
            "vou na sorveteria do centro na boa vista", "laboratorio do hospital no centro", "de volta pra boa vista", "predio do hospital no centro", "feira da rodoviaria no centro",
            "pizzaria do centro na boa vista", "condominio da vila nova na boa vista", "de novo pra rodoviaria", "de preferencia pra rodoviaria", "vou pra boa vista, to na santa rita",
            "to na porta, vou pra boa vista", "to no portao, vou pra boa vista", "to na esquina, vou pra boa vista", "to aqui na frente, vou pra boa vista",
            "to indo no laboratorio do hospital no centro", "vou pegar minha filha no colegio do centro na boa vista", "me busca e me leva na sorveteria do centro na boa vista",
            "vem me buscar, vou na feira da rodoviaria no centro", "to de volta pra boa vista",
        )) {
            val state = answer("rua c 30, santa rita", text)
            assertEquals("'$text' $state", "Rua C, 30, Santa Rita", state.draft.pickup)
            assertTrue("'$text' $state", state.draft.dropoff.isNotBlank())
        }
        for (text in listOf("vou pra boa vista saindo do centro", "me busca no centro e me leva na boa vista", "me leva na boa vista, to no centro")) {
            assertEquals("'$text'", "Centro" to "Boa Vista", answer("rua c 30, santa rita", text).draft.let { it.pickup to it.dropoff })
        }
    }

    @Test
    fun `apresentacao e viagem depois da corrida nao atrapalham`() {
        for (text in listOf("meu nome é mariana quero ir do centro pra boa vista", "vou viajar, me leva do centro pra rodoviaria")) assertTrue("'$text'", first(text).shownPriceCents != null)
        assertNull(first("vou viajar pra vitoria, me leva do centro pra rodoviaria").shownPriceCents)
    }

    @Test
    fun `referencia povoado e cidade com nome de gente nao somem`() {
        for (text in listOf(
            "quero ir em frente a prefeitura da rodoviaria no centro", "me leva em frente a rodoviaria do centro na boa vista", "quero ir proximo ao trevo novo da rodoviaria no centro",
            "preciso ir em frente a prefeitura agora da rodoviaria no centro", "quero ir em frente a prefeitura e volto da rodoviaria no centro",
            "me leva a mariana da rodoviaria no centro", "corrida a santos do centro na boa vista", "moto a vitoria do centro na boa vista",
            "vou viajar uberlandia do centro pra rodoviaria", "quero ir p uberlandia da rodoviaria pro centro",
        )) assertNull("'$text'", first(text).shownPriceCents)
        for (stop in listOf("saindo do centro passando no povoado", "saindo agora do povoado celso bueno", "saindo do centro passando em outro municipio", "saindo agora de santa rita de minas", "saindo agora da go 139")) {
            assertNull(stop, priceAfter("quero ir na boa vista $stop", "centro"))
        }
        for (text in listOf("sou a mariana, quero ir do centro na boa vista", "aqui é a mariana, vou do centro na boa vista")) assertEquals("'$text'", 1500L, first(text).shownPriceCents)
    }

    @Test
    fun `moto na roca guarda a roca e fica com a atendente`() {
        for (place in listOf("roca", "fazenda do joao", "sitio")) {
            val state = first("quero uma moto na $place pra boa vista")
            assertNull("$place $state", state.shownPriceCents)
            assertTrue("$place ${state.draft}", state.draft.pickup.isNotBlank())
        }
    }

    @Test
    fun `referencia da busca nao vira destino nem o destino vira busca`() {
        for (text in listOf(
            "manda uma moto na rua b 10 centro em frente ao hospital", "preciso de uma moto na rua b 10 centro, proximo ao hospital", "quero uma moto no centro em frente ao hospital",
            "quero uma moto na rua b 10 ao lado do hospital, centro", "quero uma moto na rua b 10 centro de frente pro hospital", "manda uma moto na rua para 120, centro",
        )) assertEquals("'$text'", "", first(text).draft.dropoff.takeUnless { text.contains("pro hospital") || text.contains("para 120") } ?: "")
        for (text in listOf("quero ir de moto na rua b 10, bairro vila nova", "me leva de moto na rua b 10 bairro vila nova", "vou de moto na casa da maria no centro")) assertEquals("'$text'", "", first(text).draft.pickup)
        assertNull(first("nao quero ir pra boa vista, quero ir pro centro saindo da rodoviaria").shownPriceCents)
        assertNull(first("cheguei de viagem fui pra boa vista, me leva pra vila nova, to no centro").shownPriceCents)
    }

    @Test
    fun `cidade no comeco ou parada no caminho nao ganha preco direto`() {
        for (text in listOf("araguari, me leva do centro na boa vista", "leva a araguari do centro na boa vista", "quero ir pra boa vista saindo do centro passando na rodoviaria")) {
            assertNull("'$text'", first(text).shownPriceCents)
        }
    }

    @Test
    fun `o que vem depois de saindo nunca entra no destino`() {
        for (text in listOf(
            "quero ir pra boa vista saindo agora", "quero ir pra boa vista saindo as 18h", "quero ir pra boa vista saindo da santa rita passando no centro",
            "quero ir pra boa vista saindo do trabalho", "quero ir pra boa vista saindo agora da casa da maria no centro",
        )) {
            val state = first(text)
            assertTrue("'$text' ${state.draft}", state.draft.dropoff in listOf("", "Boa Vista"))
        }
    }

    @Test
    fun `nome de gente antes do pedido nao e cidade`() {
        for (text in listOf(
            "sou a mariana, me leva do centro na boa vista", "leva a aparecida do centro na boa vista", "antes das 8 me leva do centro na boa vista",
        )) {
            val state = first(text)
            assertEquals("'$text' $state", "Centro" to "Boa Vista", state.draft.pickup to state.draft.dropoff)
        }
    }

    @Test
    fun `cidade ou roca antes do ponto de referencia nao some`() {
        val list = places + Place("h", "Hospital", 1000)
        for (first in listOf(
            "quero ir em uberlandia perto da rodoviaria no centro", "vou pra araguari em frente do hospital no centro", "quero ir em uberlandia saindo do hospital no centro",
            "quero ir numa chacara perto da boa vista no centro", "quero ir em uberlandea perto da rodoviaria no centro", "quero ir pra patos perto do hospital no centro",
        )) {
            val state = listOf(first, "boa vista", "2").runningFold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), ctx(list = list)).state }
            assertTrue("'$first' $state", state.none { it.shownPriceCents != null })
        }
        for (far in listOf("uberlandia perto da rodoviaria no centro", "patrocinio, em frente da rodoviaria no centro", "sitio perto da boa vista no centro")) {
            assertNull("'$far'", ride(far, list = list).shownPriceCents)
        }
    }

    @Test
    fun `mesmo lugar de antes tambem confere o destino`() {
        val back = ctx().copy(passenger = Passenger("p-ana", "Ana", lastPickup = "Boa Vista", lastPickupPlaceId = "boa-vista"))
        for ((first, price) in listOf("quero ir na farmacia central no centro" to 1500L, "quero ir no posto ipiranga, centro" to 1500L, "quero ir no centro" to 1500L)) {
            var state = listOf(first, "1").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), back).state }
            if (state.step == TalkStep.ASK_DROPOFF_AREA) state = talk.handle(state, TalkInput("sim, no centro"), back).state
            assertEquals("'$first' $state", price, state.shownPriceCents)
        }
        val street = listOf("quero ir na rua goias 45", "1").fold(TalkState()) { s, t -> talk.handle(s, TalkInput(t), back).state }
        assertEquals("$street", TalkStep.ASK_DROPOFF_AREA, street.step)
    }

    @Test
    fun `perto ou fora da cidade nao e um sim`() {
        for (answer in listOf(
            "fica perto de monte carmelo", "perto de monte carmelo", "fica fora de monte carmelo", "na zona rural de monte carmelo", "na roça em monte carmelo",
            "fazenda em monte carmelo", "distrito de monte carmelo", "na estrada de monte carmelo", "é em uberlandia", "não, é na boa vista",
        )) for (shop in listOf("farmacia central, centro", "casa da mariana, vila nova")) assertNull("'$shop' '$answer'", ride(shop, answer).shownPriceCents)
        for (yes in listOf("fica em monte carmelo", "sim, aqui em monte carmelo", "com certeza", "claro que sim")) {
            assertEquals("'$yes'", 800L, ride("clinica vitoria, centro", yes).shownPriceCents)
        }
    }

    @Test
    fun `pergunta de preco nao inventa bairro`() {
        for (text in listOf(
            "quanto é daqui pro centro", "qual preço daqui pro centro", "quanto custa daqui ate o centro", "quanto fica daqui pra boa vista", "quanto ta dando pro centro",
            "quanto ta saindo pro centro", "quanto fica uma entrega pro centro", "quanto custa uma encomenda pro centro", "quanto fica mais ou menos pro centro",
            "moço quanto custa pro centro", "quanto fica ida e volta pro centro", "quanto fica ida e volta da boa vista pro centro",
        )) {
            val t = talk.handle(TalkState(), TalkInput(text), ctx())
            assertTrue("'$text' ${t.reply}", !t.reply!!.contains("R$"))
            assertTrue("'$text' ${t.reply}", t.state.step == TalkStep.PRICE_ASK || t.state.step == TalkStep.ASK_PICKUP)
        }
        val asked = talk.handle(TalkState(), TalkInput("quanto é daqui pro centro"), ctx())
        assertTrue(asked.reply!!, asked.reply!!.contains("Qual é o outro bairro além de Centro"))
        assertTrue(talk.handle(asked.state, TalkInput("batuque"), ctx()).reply!!.contains("R$ 9,00"))
        assertTrue(!talk.handle(asked.state, TalkInput("daqui"), ctx()).reply!!.contains("R$"))
    }

    @Test
    fun `lugar caro da lista escrito abreviado nunca sai pelo normal`() {
        val list = places + Place("cj", "Cidade Jardim", 1500) + Place("chs", "Conjunto Habitacional Sul", 1700)
        for (short in listOf("b. cid. jardim", "bairro cid jardim", "conj. hab. sul")) {
            val cents = Prices.quoteAddresses("Centro", "centro", "Rua B, 10, $short", "", at(14), list, settings)
            assertTrue("'$short' = $cents", cents == null || cents >= 1500L)
        }
    }

    @Test
    fun `endereco antigo guardado sem bairro pergunta uma vez`() {
        val old = ctx().copy(passenger = Passenger("p-ana", "Ana", "Rua das Acácias, 1207", ""))
        for (text in listOf("1", "me busca aqui em casa")) {
            val t = talk.handle(TalkState(TalkStep.ASK_PICKUP), TalkInput(text), old)
            assertEquals("'$text' ${t.reply}", TalkStep.ASK_PICKUP_AREA, t.state.step)
            assertEquals("Rua das Acácias, 1207, Vila Nova", talk.handle(t.state, TalkInput("vila nova"), old).state.draft.pickup)
        }
    }
}
