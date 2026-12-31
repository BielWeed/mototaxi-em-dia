package com.barberflow.app.mototaxi.ui

import com.barberflow.app.ui.FreshSandboxRunner
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
internal class PassageirosTelaTest : MototaxiUiTestBase() {
    private val nowMs = epochMs("15:00", "2026-12-30")

    private fun sampleFicha(
        phone: String = "34900000011",
        robotOn: Boolean = true,
        hasConversation: Boolean = true,
    ) = FichaUi(
        id = "p-ana",
        nome = "Ana",
        telefone = phone,
        endereco = "Rua Goiás, 120, Centro",
        totalCorridas = 12,
        recentes = listOf(
            Ride(
                id = "r1",
                number = 14,
                status = RideStatus.DONE,
                groupKey = "g1",
                passengerId = "p-ana",
                passengerName = "Ana",
                pickup = "Rua Goiás, 120, Centro",
                dropoff = "Rodoviária",
                priceCents = 1000L,
                createdAt = epochMs("14:09", "2026-12-30"),
                driverId = "d1",
            ),
        ),
        nomesMotoqueiros = mapOf("d1" to "João"),
        roboLigado = robotOn,
        zoneId = testZoneId,
        agora = nowMs,
        temConversa = hasConversation,
    )

    @Test
    fun `passageiros mostra esperando responder sem artigo e dispara acoes`() {
        val whatsIds = mutableListOf<String>()
        val repliedIds = mutableListOf<String>()
        val ui = PassageirosUi(
            busca = "",
            esperando = listOf(EsperandoResposta("conv-1", "Marta", nowMs - 120_000L)),
            lista = listOf(LinhaPassageiro("p1", "Ana", 12, epochMs("14:09", "2026-12-30"))),
            zoneId = testZoneId,
            agora = nowMs,
        )
        show { PassageirosTela(ui, {}, {}, {}, { whatsIds += it }, { repliedIds += it }) }

        shows("ESPERANDO VOCÊ RESPONDER: 1", "Marta", "há 2 min", "WhatsApp de Marta", "Já respondi")
        doesNotShow("da Marta")
        click("WhatsApp de Marta")
        click("Já respondi")
        assertEquals(listOf("conv-1"), whatsIds)
        assertEquals(listOf("conv-1"), repliedIds)
    }

    @Test
    fun `busca sem resultado mostra aviso de ninguem encontrado`() {
        val ui = PassageirosUi(
            busca = "Zeca",
            esperando = emptyList(),
            lista = emptyList(),
            zoneId = testZoneId,
            agora = nowMs,
        )
        show { PassageirosTela(ui, {}, {}, {}, {}, {}) }

        shows("Ninguém com esse nome ou telefone")
    }

    @Test
    fun `digitar na busca abrir passageiro e nova corrida disparam callbacks`() {
        val queries = mutableListOf<String>()
        val opened = mutableListOf<String>()
        var newRideClicks = 0
        val ui = PassageirosUi(
            busca = "",
            esperando = emptyList(),
            lista = listOf(LinhaPassageiro("p1", "Ana", 12, epochMs("14:09", "2026-12-30"))),
            zoneId = testZoneId,
            agora = nowMs,
        )
        show { PassageirosTela(ui, { queries += it }, { opened += it }, { newRideClicks++ }, {}, {}) }

        typeInto("Procurar nome ou telefone", "ana")
        click("Ana")
        click("+ Nova corrida")
        assertEquals(listOf("ana"), queries)
        assertEquals(listOf("p1"), opened)
        assertEquals(1, newRideClicks)
    }

    @Test
    fun `lista mostra corridas ultima data e aviso de robo desligado`() {
        val ui = PassageirosUi(
            busca = "",
            esperando = emptyList(),
            lista = listOf(
                LinhaPassageiro("p1", "Ana", 12, epochMs("14:09", "2026-12-30"), roboDesligado = false),
                LinhaPassageiro("p2", "Paulo", 4, epochMs("18:00", "2026-12-29"), roboDesligado = true),
            ),
            zoneId = testZoneId,
            agora = nowMs,
        )
        show { PassageirosTela(ui, {}, {}, {}, {}, {}) }

        shows("12 corridas, última hoje", "4 corridas, última ontem. Robô desligado")
    }

    @Test
    fun `ficha sem telefone esconde botao ligar e mantem texto sem artigo`() {
        show {
            FichaPassageiroTela(
                ficha = sampleFicha(phone = "", hasConversation = true),
                onNovaCorrida = {},
                onWhats = {},
                onLigar = {},
                onAbrirCorrida = {},
                onVerTodas = {},
                onRobo = {},
                onSalvarEndereco = {},
                onSalvarContato = { _, _ -> },
                onApagar = {},
                onVoltar = {},
            )
        }

        shows("Nova corrida para Ana", "WhatsApp de Ana", "Sem telefone", "Endereço de costume")
        doesNotShow("Ligar para Ana", "da Ana")
    }

    @Test
    fun `ficha com telefone mostra ligar e dispara acoes e chave do robo`() {
        var newRide = 0
        var whats = 0
        var dialCalls = 0
        val robotChanges = mutableListOf<Boolean>()
        show {
            FichaPassageiroTela(
                ficha = sampleFicha(phone = "34900000011", robotOn = true),
                onNovaCorrida = { newRide++ },
                onWhats = { whats++ },
                onLigar = { dialCalls++ },
                onAbrirCorrida = {},
                onVerTodas = {},
                onRobo = { robotChanges += it },
                onSalvarEndereco = {},
                onSalvarContato = { _, _ -> },
                onApagar = {},
                onVoltar = {},
            )
        }

        shows("Rodoviária, R$ 10", "Hoje às 14:09, com João", "Ligar para Ana")
        click("Nova corrida para Ana")
        click("WhatsApp de Ana")
        click("Ligar para Ana")
        toggleSwitch("Robô responde Ana")

        assertEquals(1, newRide)
        assertEquals(1, whats)
        assertEquals(1, dialCalls)
        assertEquals(listOf(false), robotChanges)
    }

    @Test
    fun `apagar pede confirmacao com aviso completo e so apaga ao confirmar`() {
        var erased = 0
        show {
            FichaPassageiroTela(
                ficha = sampleFicha(),
                onNovaCorrida = {},
                onWhats = {},
                onLigar = {},
                onAbrirCorrida = {},
                onVerTodas = {},
                onRobo = {},
                onSalvarEndereco = {},
                onSalvarContato = { _, _ -> },
                onApagar = { erased++ },
                onVoltar = {},
            )
        }

        click("Apagar os dados de Ana")
        assertEquals(0, erased)
        shows(
            "Apagar os dados de Ana?",
            "Some nome, telefone e endereço. As corridas ficam na conta sem nome. Não tem volta.",
        )

        click("Cancelar")
        assertEquals(0, erased)
        doesNotShow("Apagar os dados de Ana?")

        click("Apagar os dados de Ana")
        click("Apagar os dados")
        assertEquals(1, erased)
    }

    @Test
    fun `editar contato recusa nome vazio e preserva digitacao apos girar`() {
        val saved = mutableListOf<Pair<String, String>>()
        show {
            FichaPassageiroTela(
                ficha = sampleFicha(),
                onNovaCorrida = {},
                onWhats = {},
                onLigar = {},
                onAbrirCorrida = {},
                onVerTodas = {},
                onRobo = {},
                onSalvarEndereco = {},
                onSalvarContato = { nome, tel -> saved += nome to tel },
                onApagar = {},
                onVoltar = {},
            )
        }

        click("Mudar nome ou telefone")
        typeInto("Nome", "   ")
        click("Salvar")
        shows("Digite o nome.")
        assertEquals(0, saved.size)

        typeInto("Nome", "Ana Paula")
        typeInto("Telefone", "34900000012")
        rotate()
        shows("Mudar nome ou telefone")
        click("Salvar")
        assertEquals(listOf("Ana Paula" to "34900000012"), saved)
    }
}
