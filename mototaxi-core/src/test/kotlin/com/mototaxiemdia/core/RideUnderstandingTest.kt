package com.mototaxiemdia.core

import com.mototaxiemdia.core.Understanding.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class RideUnderstandingTest {

    private val centro = Place("p-centro", "Centro", 800L)
    private val santaRita = Place("p-santa-rita", "Santa Rita", 1_000L)
    private val rodoviaria = Place("p-rodoviaria", "Rodoviária", 1_000L)
    private val hospital = Place("p-hospital", "Hospital", 1_000L)
    private val boaVista = Place("p-boa-vista", "Boa Vista", 1_200L)
    private val places = listOf(centro, santaRita, rodoviaria, hospital, boaVista)

    private val zone = "America/Sao_Paulo"

    private fun epochAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.of(zone)).toInstant().toEpochMilli()

    // Quarta-feira 30/12/2026 14:00 (America/Sao_Paulo).
    private val now = epochAt(2026, 12, 30, 14, 0)

    private fun fp(text: String, place: Place? = null) = FoundPlace(text, place)

    @Test
    fun `dinheiro le reais e centavos e recusa zero negativo e telefone`() {
        assertEquals(5_000L, RideUnderstanding.money("50"))
        assertEquals(5_000L, RideUnderstanding.money("50,00"))
        assertEquals(5_000L, RideUnderstanding.money("50.00"))
        assertEquals(5_000L, RideUnderstanding.money("R$ 50"))
        assertEquals(5_000L, RideUnderstanding.money("r$50,00"))
        assertEquals(5_000L, RideUnderstanding.money("50 reais"))
        assertEquals(5_000L, RideUnderstanding.money("cinquenta"))
        assertEquals(10_000L, RideUnderstanding.money("cem reais"))
        assertEquals(2_000L, RideUnderstanding.money("vinte conto"))
        assertEquals(1_250L, RideUnderstanding.money("R$ 12,50"))
        assertEquals(1_250L, RideUnderstanding.money("12,5"))
        assertEquals(100_000L, RideUnderstanding.money("1.000,00"))

        for (bad in listOf("", "0", "0,00", "-50", "rua 50", "2 motos", "17:30", "90000-0014", "R$", "50,000", "abc")) {
            assertNull("'$bad' não devia virar dinheiro", RideUnderstanding.money(bad))
        }
    }

    @Test
    fun `quantidade de motos entende numero extenso e acompanhantes sem confundir artigo`() {
        assertEquals(2, RideUnderstanding.bikes("2 motos"))
        assertEquals(2, RideUnderstanding.bikes("duas motos"))
        assertEquals(2, RideUnderstanding.bikes("eu e minha filha"))
        assertEquals(2, RideUnderstanding.bikes("preciso de 2 motos, eu e minha filha"))
        assertEquals(3, RideUnderstanding.bikes("eu, minha esposa e meu filho"))
        assertEquals(3, RideUnderstanding.bikes("eu e meus 2 filhos"))
        assertEquals(2, RideUnderstanding.bikes("eu e mais um"))
        assertEquals(3, RideUnderstanding.bikes("somos 3"))
        assertEquals(2, RideUnderstanding.bikes("to com minha mae"))
        assertEquals(5, RideUnderstanding.bikes("preciso de 5 motos"))
        assertEquals(1, RideUnderstanding.bikes("1 moto"))
        assertEquals(1, RideUnderstanding.bikes("so uma moto"))

        for (none in listOf("quero uma moto", "manda uma moto", "falar com uma pessoa", "eu e minha mala", "nao quero 2 motos", "2", "casa 2")) {
            assertNull("'$none' não devia marcar quantidade de motos", RideUnderstanding.bikes(none))
        }
    }

    @Test
    fun `endereco pega o ultimo lugar depois do numero e nunca inventa palavra nem acento`() {
        assertEquals(fp("Rua Goias, 120, Centro", centro), RideUnderstanding.address("rua goias 120 centro", places))
        assertEquals(fp("Rua Goiás, 120, Centro", centro), RideUnderstanding.address("rua goiás 120 centro", places))
        assertEquals(fp("Av Brasil, 300, Centro", centro), RideUnderstanding.address("av brasil 300 centro", places))
        assertEquals(fp("Av. Brasil, 300, Centro", centro), RideUnderstanding.address("av. brasil 300 centro", places))
        assertEquals(fp("Rua Bahia, 45, Santa Rita", santaRita), RideUnderstanding.address("rua bahia 45 santa rita", places))
        assertEquals(fp("Rua das Flores, 80, Boa Vista", boaVista), RideUnderstanding.address("rua das flores 80 boa vista", places))
        assertEquals(fp("Rodoviária", rodoviaria), RideUnderstanding.address("rodoviaria", places))
        assertEquals(fp("Hospital", hospital), RideUnderstanding.address("no hospital", places))
        assertEquals(fp("Centro", centro), RideUnderstanding.address("centro. tem troco pra 50?", places))
        assertEquals(fp("Banco", null), RideUnderstanding.address("banco, espera 5 min e volta", places))
        assertEquals(fp("Na Frente da Padaria do Ze", null), RideUnderstanding.address("to na frente da padaria do ze", places))
        assertEquals(fp("Em Frente ao Hospital", hospital), RideUnderstanding.address("em frente ao hospital", places))

        // Foco da revisão: nome de rua igual a lugar da lista nunca define o bairro antes do número.
        assertEquals(fp("Rua Rodoviaria, 10", null), RideUnderstanding.address("rua rodoviaria 10", places))
        assertEquals(fp("Rua Rodoviaria, 10, Centro", centro), RideUnderstanding.address("rua rodoviaria 10, centro", places))
        assertEquals(fp("Rua Hospital, 55", null), RideUnderstanding.address("rua hospital 55", places))
        assertEquals(fp("Rua Rodoviaria", null), RideUnderstanding.address("rua rodoviaria", places))
        assertEquals(
            fp("Rua Rodoviaria, 10, Perto do Hospital, Centro", centro),
            RideUnderstanding.address("rua rodoviaria 10, perto do hospital, centro", places),
        )
        assertEquals(fp("Rua 7 de Setembro, 120, Centro", centro), RideUnderstanding.address("rua 7 de setembro 120 centro", places))
        assertEquals(fp("Rua Bahia, 45, Santa Rita, Casa 2", santaRita), RideUnderstanding.address("rua bahia 45 santa rita casa 2", places))
        assertEquals(fp("Rua Goias, 120, Rodoviária", rodoviaria), RideUnderstanding.address("RUA GOIAS 120 - RODOVIARIA", places))
    }

    @Test
    fun `tabela com mais de oitenta frases reais de WhatsApp e todas as falas de passageiro de conversa`() {
        val cases: List<Pair<String, Understanding>> = listOf(
            // Todas as falas de PASSAGEIRO de docs/desenho/conversa.txt.
            "Boa noite" to Understanding(),
            "1" to Understanding(),
            "Ana" to Understanding(),
            "rua goias 120 centro" to Understanding(),
            "rodoviaria" to Understanding(),
            "sim" to Understanding(),
            "manda uma moto aqui em casa pra ir no hospital" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Hospital", hospital),
            ),
            "isso" to Understanding(),
            "cade a moto?" to Understanding(intent = Intent.WHERE_IS_IT),
            "e agora?" to Understanding(intent = Intent.WHERE_IS_IT),
            "2" to Understanding(),
            "um documento" to Understanding(),
            "av brasil 300 centro" to Understanding(),
            "rua bahia 45 santa rita" to Understanding(),
            "Paulo" to Understanding(),
            "quero uma moto amanha 7 da manha" to Understanding(
                intent = Intent.RIDE,
                scheduledAt = epochAt(2026, 12, 31, 7, 0),
            ),
            "rua das flores 80 boa vista" to Understanding(),
            "cancelar" to Understanding(intent = Intent.CANCEL),
            "quanto fica do centro no santa rita" to Understanding(
                intent = Intent.PRICE,
                pickup = fp("Centro", centro),
                dropoff = fp("Santa Rita", santaRita),
            ),
            "rua goias 120, e na verdade vou pra fazenda do seu ze" to Understanding(
                pickup = fp("Rua Goias, 120", null),
                dropoff = fp("Fazenda do Seu Ze", null),
            ),
            "preciso de 2 motos, eu e minha filha" to Understanding(intent = Intent.RIDE, bikes = 2),
            "to na frente da padaria do ze" to Understanding(pickup = fp("Na Frente da Padaria do Ze", null)),
            "centro. tem troco pra 50?" to Understanding(changeForCents = 5_000L),
            "banco, espera 5 min e volta" to Understanding(roundTrip = true),
            "cancela, peguei carona" to Understanding(intent = Intent.CANCEL),
            "ok" to Understanding(),
            "kkkk" to Understanding(),
            "oi" to Understanding(),

            // Pedir moto no jeito mineiro do WhatsApp: com/sem acento, erro de digitação, abreviação, tudo junto.
            "opa, manda uma moto pro centro" to Understanding(intent = Intent.RIDE, dropoff = fp("Centro", centro)),
            "boa noite, quero uma moto pra rodoviaria" to Understanding(intent = Intent.RIDE, dropoff = fp("Rodoviária", rodoviaria)),
            "uai, manda uma moto pro sentro" to Understanding(intent = Intent.RIDE, dropoff = fp("Centro", centro)),
            "manda moto pra rodiviaria pfv" to Understanding(intent = Intent.RIDE, dropoff = fp("Rodoviária", rodoviaria)),
            "preciso de uma moto pro hospitl" to Understanding(intent = Intent.RIDE, dropoff = fp("Hospital", hospital)),
            "quero ir no boa vista" to Understanding(intent = Intent.RIDE, dropoff = fp("Boa Vista", boaVista)),
            "preciso ir pra santa rita" to Understanding(intent = Intent.RIDE, dropoff = fp("Santa Rita", santaRita)),
            "me busca no centro" to Understanding(intent = Intent.RIDE, pickup = fp("Centro", centro)),
            "vem me pegar na rodoviaria" to Understanding(intent = Intent.RIDE, pickup = fp("Rodoviária", rodoviaria)),
            "me busca na rua goias 120 centro e leva pro hospital" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Rua Goias, 120, Centro", centro),
                dropoff = fp("Hospital", hospital),
            ),
            "quero uma moto da rua goias 120 centro pra rodoviaria" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Rua Goias, 120, Centro", centro),
                dropoff = fp("Rodoviária", rodoviaria),
            ),
            "manda uma moto da rua rodoviaria 10 pro hospital" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Rua Rodoviaria, 10", null),
                dropoff = fp("Hospital", hospital),
            ),
            "manda uma moto da rua rodoviaria 10, centro pro hospital" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Rua Rodoviaria, 10, Centro", centro),
                dropoff = fp("Hospital", hospital),
            ),
            "quero uma moto no centro" to Understanding(intent = Intent.RIDE),
            "manda uma moto em casa pra ir pro boa vista" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Boa Vista", boaVista),
            ),
            "quero uma moto no mesmo lugar pra rodoviaria" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Rodoviária", rodoviaria),
            ),
            "daqui de casa pro hospital, manda uma moto" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Hospital", hospital),
            ),
            "oi, mototaxi pro hospital" to Understanding(intent = Intent.RIDE, dropoff = fp("Hospital", hospital)),
            "me leva do hospital pra casa" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Hospital", hospital),
                pickupIsHome = false,
            ),
            "bom dia! manda 2 motos aqui em casa pro hospital as 17:30, troco pra 50" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Hospital", hospital),
                scheduledAt = epochAt(2026, 12, 30, 17, 30),
                bikes = 2,
                changeForCents = 5_000L,
            ),
            "quero uma moto pro centro ida e volta" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Centro", centro),
                roundTrip = true,
            ),
            "manda duas motos do centro pro boa vista" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Centro", centro),
                dropoff = fp("Boa Vista", boaVista),
                bikes = 2,
            ),
            "quero 3 motos pra rodoviaria, troco pra 100" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Rodoviária", rodoviaria),
                bikes = 3,
                changeForCents = 10_000L,
            ),
            "preciso de moto pro centro, eu e minha esposa e meu filho" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Centro", centro),
                bikes = 3,
            ),
            "manda uma moto pra santarita, troco pra vinte" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Santa Rita", santaRita),
                changeForCents = 2_000L,
            ),
            "quero ir do centro pra fazenda do seu ze" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Centro", centro),
                dropoff = fp("Fazenda do Seu Ze", null),
            ),
            "oi, tem moto disponivel?" to Understanding(intent = Intent.RIDE),
            "moto do centro pro boa vista" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Centro", centro),
                dropoff = fp("Boa Vista", boaVista),
            ),
            "manda uma moto da rua bahia 45 santa rita ate a rodoviaria" to Understanding(
                intent = Intent.RIDE,
                pickup = fp("Rua Bahia, 45, Santa Rita", santaRita),
                dropoff = fp("Rodoviária", rodoviaria),
            ),

            // Encomendas.
            "quero mandar uma encomenda" to Understanding(intent = Intent.PARCEL),
            "preciso entregar um documento" to Understanding(intent = Intent.PARCEL, parcelWhat = "documento"),
            "levar um documento na rua bahia 45 santa rita" to Understanding(
                intent = Intent.PARCEL,
                dropoff = fp("Rua Bahia, 45, Santa Rita", santaRita),
                parcelWhat = "documento",
            ),
            "buscar um remedio no centro" to Understanding(
                intent = Intent.PARCEL,
                pickup = fp("Centro", centro),
                parcelWhat = "remedio",
            ),
            "buscar um remedio na farmacia do centro" to Understanding(
                intent = Intent.PARCEL,
                pickup = fp("Farmacia do Centro", centro),
                parcelWhat = "remedio",
            ),
            "levar um documento da av brasil 300 centro pra rua bahia 45 santa rita" to Understanding(
                intent = Intent.PARCEL,
                pickup = fp("Av Brasil, 300, Centro", centro),
                dropoff = fp("Rua Bahia, 45, Santa Rita", santaRita),
                parcelWhat = "documento",
            ),
            "entregar uma chave do centro pro hospital" to Understanding(
                intent = Intent.PARCEL,
                pickup = fp("Centro", centro),
                dropoff = fp("Hospital", hospital),
                parcelWhat = "chave",
            ),
            "preciso mandar uma sacola pra rodoviaria" to Understanding(
                intent = Intent.PARCEL,
                dropoff = fp("Rodoviária", rodoviaria),
                parcelWhat = "sacola",
            ),
            "tem motofrete pro boa vista?" to Understanding(
                intent = Intent.PARCEL,
                dropoff = fp("Boa Vista", boaVista),
            ),
            "levar uma marmita pro centro, troco pra 20" to Understanding(
                intent = Intent.PARCEL,
                dropoff = fp("Centro", centro),
                changeForCents = 2_000L,
                parcelWhat = "marmita",
            ),

            // Preço.
            "quanto fica pro hospital?" to Understanding(intent = Intent.PRICE, dropoff = fp("Hospital", hospital)),
            "qto fica do centro pra rodoviaria?" to Understanding(
                intent = Intent.PRICE,
                pickup = fp("Centro", centro),
                dropoff = fp("Rodoviária", rodoviaria),
            ),
            "qual o valor da santa rita pro boa vista?" to Understanding(
                intent = Intent.PRICE,
                pickup = fp("Santa Rita", santaRita),
                dropoff = fp("Boa Vista", boaVista),
            ),
            "quanto custa do sentro pro hospitl" to Understanding(
                intent = Intent.PRICE,
                pickup = fp("Centro", centro),
                dropoff = fp("Hospital", hospital),
            ),
            "quanto e da rua rodoviaria 10 pro centro?" to Understanding(
                intent = Intent.PRICE,
                pickup = fp("Rua Rodoviaria, 10", null),
                dropoff = fp("Centro", centro),
            ),
            "quanto fica no centro?" to Understanding(intent = Intent.PRICE),
            "qual o preco da corrida?" to Understanding(intent = Intent.PRICE),
            "saber o preco" to Understanding(intent = Intent.PRICE),
            "preciso de uma moto, mas antes quanto fica pro boa vista?" to Understanding(
                intent = Intent.PRICE,
                dropoff = fp("Boa Vista", boaVista),
            ),

            // Hora marcada (clara e unclear).
            "quero uma moto hoje as 5 da tarde pro centro" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Centro", centro),
                scheduledAt = epochAt(2026, 12, 30, 17, 0),
            ),
            "manda uma moto as 17:30 pra rodoviaria" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Rodoviária", rodoviaria),
                scheduledAt = epochAt(2026, 12, 30, 17, 30),
            ),
            "quero uma moto as 17h" to Understanding(
                intent = Intent.RIDE,
                scheduledAt = epochAt(2026, 12, 30, 17, 0),
            ),
            "manda uma moto daqui 30 minutos pro hospital" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Hospital", hospital),
                scheduledAt = epochAt(2026, 12, 30, 14, 30),
            ),
            "quero marcar uma moto sexta 8h pra rodoviaria" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Rodoviária", rodoviaria),
                scheduledAt = epochAt(2027, 1, 1, 8, 0),
            ),
            "quero uma moto as 7 pro centro" to Understanding(
                intent = Intent.RIDE,
                dropoff = fp("Centro", centro),
                whenUnclear = true,
            ),
            "quero uma moto amanha 7" to Understanding(intent = Intent.RIDE, whenUnclear = true),
            "quero uma moto hoje as 10 da manha" to Understanding(intent = Intent.RIDE, whenUnclear = true),
            "quero marcar uma moto pra amanha" to Understanding(intent = Intent.RIDE, whenUnclear = true),
            "manda uma moto daqui meia hora aqui em casa pro centro" to Understanding(
                intent = Intent.RIDE,
                pickupIsHome = true,
                dropoff = fp("Centro", centro),
                scheduledAt = epochAt(2026, 12, 30, 14, 30),
            ),

            // Cadê a moto, cancelar, atendente e apagar dados.
            "ta vindo?" to Understanding(intent = Intent.WHERE_IS_IT),
            "vai demorar?" to Understanding(intent = Intent.WHERE_IS_IT),
            "opa, kd o motoqueiro?" to Understanding(intent = Intent.WHERE_IS_IT),
            "ja chamou alguem?" to Understanding(intent = Intent.WHERE_IS_IT),
            "a moto nao chegou ainda" to Understanding(intent = Intent.WHERE_IS_IT),
            "desisto da corrida" to Understanding(intent = Intent.CANCEL),
            "nao preciso mais, obrigado" to Understanding(intent = Intent.CANCEL),
            "cancela a corrida de amanha 7h" to Understanding(intent = Intent.CANCEL),
            "quero falar com a atendente" to Understanding(intent = Intent.ATTENDANT),
            "opa, atendente" to Understanding(intent = Intent.ATTENDANT),
            "passa pra secretaria por favor" to Understanding(intent = Intent.ATTENDANT),
            "apagar meus dados" to Understanding(intent = Intent.ERASE),
            "quero excluir meu cadastro" to Understanding(intent = Intent.ERASE),
        )

        assertTrue("tabela precisa ter pelo menos 80 frases (tem ${cases.size})", cases.size >= 80)
        for ((phrase, expected) in cases) {
            assertEquals("frase: '$phrase'", expected, RideUnderstanding.read(phrase, places, now, zone))
        }
    }

    @Test
    fun `vinte e cinco frases ou mais que nao podem virar endereco intencao nem confirmacao`() {
        val nothing = listOf(
            "kkkk", "hahaha", "rsrs", "???", "...", "", "   ",
            "sim?", "pode ser", "ok, mas...", "acho que sim", "talvez",
            "nao quero moto", "nao preciso de moto", "nao quero uma moto pro hospital",
            "nao quero encomenda", "nao cancela", "nao, deixar marcada", "nao quero apagar meus dados",
            "rua rodoviaria 10", "Ana", "Paulo", "1", "2",
            "boa sorte", "to esperando o onibus", "que calor hoje", "mandei errado",
            "vou pensar", "https://exemplo.com/123", "90000-0014",
            "santa cruz", "boa esperanca", "fazenda do seu ze", "depois eu vejo",
        )

        assertTrue("tabela precisa ter pelo menos 25 frases (tem ${nothing.size})", nothing.size >= 25)
        for (phrase in nothing) {
            assertFalse("'$phrase' não pode virar confirmação", isClearYes(phrase))
            assertEquals("'$phrase' não pode casar lugar", PlaceSearch.Match.None, PlaceSearch.find(phrase, places))
            assertEquals("'$phrase' não pode virar nada em read", Understanding(), RideUnderstanding.read(phrase, places, now, zone))
        }
    }
}
