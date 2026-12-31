package com.barberflow.app.mototaxi.ui

import com.barberflow.app.ui.FreshSandboxRunner
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
internal class AjustesTelaTest : MototaxiUiTestBase() {

    @Test
    fun `ajustes mostra todas as linhas da tela 10 e dispara os toques`() {
        val events = mutableListOf<String>()
        val ui = AjustesUi(
            roboLigado = true,
            motoqueiros = 7,
            lugares = 5,
            resumoHorario = "Todo dia, das 6h às 23h",
            encomendas = true,
            aceitaDinheiro = true,
            aceitaPix = true,
            diariaCents = 2000L,
            nomeDaBase = "Mototáxi Central",
            cidade = "Monte Carmelo, MG",
        )
        val taps = AjustesToques(
            onRobo = { events += "robo:$it" },
            onMotoqueiros = { events += "motoqueiros" },
            onPrecos = { events += "precos" },
            onHorario = { events += "horario" },
            onEncomendas = { events += "encomendas:$it" },
            onPagamento = { events += "pagamento" },
            onDiaria = { events += "diaria" },
            onRoboParou = { events += "parou" },
            onNomeDaBase = { events += "nome" },
            onContatos = { events += "contatos" },
            onMaisAjustes = { events += "mais" },
        )
        show { AjustesTela(ui, taps) }

        shows(
            "Ajustes",
            "Robô responde no WhatsApp",
            "7 cadastrados",
            "5 lugares",
            "Todo dia, das 6h às 23h",
            "O robô aceita",
            "Dinheiro e Pix",
            "R$ 20",
            "Mototáxi Central, Monte Carmelo, MG",
            "O robô parou?",
            "Mais ajustes",
        )

        toggleSwitch("Robô responde no WhatsApp")
        click("Motoqueiros")
        click("Bairros e preços")
        click("Horário da base")
        toggleSwitch("Encomendas")
        click("Pagamento da corrida")
        click("Diária que o motoqueiro paga")
        click("Nome da base e cidade")
        click("Quem o robô não atende")
        click("O robô parou?")
        click("Mais ajustes")

        assertEquals(
            listOf(
                "robo:false",
                "motoqueiros",
                "precos",
                "horario",
                "encomendas:false",
                "pagamento",
                "diaria",
                "nome",
                "contatos",
                "parou",
                "mais",
            ),
            events,
        )
    }

    @Test
    fun `diaria desligada salva zero e ligada recusa valor invalido`() {
        val saved = mutableListOf<Long>()
        show { DiariaTela(cents = 2000L, onSalvar = { saved += it }, onVoltar = {}) }

        shows("A base cobra diária do motoqueiro")
        typeInto("Valor da diária", "abc")
        click("Salvar")
        shows("Valor inválido. Ex.: 20 ou 20,00")
        assertEquals(0, saved.size)

        typeInto("Valor da diária", "25,50")
        click("Salvar")
        assertEquals(listOf(2550L), saved)

        toggleSwitch("A base cobra diária do motoqueiro")
        doesNotShow("Valor da diária")
        click("Salvar")
        assertEquals(listOf(2550L, 0L), saved)
    }

    @Test
    fun `horario depois da meia noite aparece fecha no dia seguinte`() {
        val initial = listOf(
            DayHours(1, open = true, openMinute = 6 * 60, closeMinute = 23 * 60),
            DayHours(5, open = true, openMinute = 18 * 60, closeMinute = 2 * 60),
        )
        show { HorarioTela(hours = initial, onSalvar = {}, onVoltar = {}) }

        shows("Sexta", "18:00 às 02:00 (fecha no dia seguinte)")

        click("Segunda")
        typeInto("Abre", "20:00")
        typeInto("Fecha", "01:00")
        shows("Esse horário fecha no dia seguinte.")
        click("Salvar")
        shows("20:00 às 01:00 (fecha no dia seguinte)")
    }

    @Test
    fun `horario permite marcar 24 horas e copiar para todos os dias`() {
        var saved: List<DayHours>? = null
        show { HorarioTela(hours = emptyList(), onSalvar = { saved = it }, onVoltar = {}) }

        click("Segunda")
        toggleSwitch("24 horas")
        click("Copiar para todos os dias")
        shows("24 horas")

        click("Pronto")
        val result = requireNotNull(saved)
        assertEquals((1..7).toList(), result.map { it.dayOfWeek })
        assertTrue(result.all { it.open && it.openMinute == 0 && it.closeMinute == 24 * 60 })
    }

    @Test
    fun `pagamento mantem ao menos uma forma ligada`() {
        val saved = mutableListOf<Pair<Boolean, Boolean>>()
        show { PagamentoTela(dinheiro = true, pix = false, onSalvar = { d, p -> saved += d to p }, onVoltar = {}) }

        toggleSwitch("Dinheiro")
        shows("Deixe pelo menos uma forma de pagamento ligada.")

        click("Salvar")
        assertEquals(listOf(true to false), saved)
    }

    @Test
    fun `motoqueiros mostra lista abre ficha e cadastra novo validando nome`() {
        val opened = mutableListOf<String>()
        val created = mutableListOf<Pair<String, String>>()
        val drivers = listOf(
            Driver("d1", "João", "34900000001", DriverState.AT_BASE, place = 1),
        )
        show { MotoqueirosTela(drivers = drivers, onAbrir = { opened += it }, onNovo = { n, t -> created += n to t }, onVoltar = {}) }

        shows("João", "1º da fila")
        click("João")
        assertEquals(listOf("d1"), opened)

        click("+ Novo motoqueiro")
        click("Salvar")
        shows("Digite o nome do motoqueiro.")
        assertEquals(0, created.size)

        typeInto("Nome", "Carlos")
        typeInto("Telefone", "34900000002")
        click("Salvar")
        assertEquals(listOf("Carlos" to "34900000002"), created)
    }

    @Test
    fun `nome da base mostra ajuda da cidade e salva nome e cidade`() {
        val saved = mutableListOf<Pair<String, String>>()
        show { NomeDaBaseTela(nome = "", cidade = "", onSalvar = { n, c -> saved += n to c }, onVoltar = {}) }

        shows("Serve para o mapa abrir na cidade certa")
        click("Salvar")
        shows("Digite o nome da base.")
        assertEquals(0, saved.size)

        typeInto("Nome da base", "Mototáxi Central")
        typeInto("Cidade", "Monte Carmelo, MG")
        click("Salvar")
        assertEquals(listOf("Mototáxi Central" to "Monte Carmelo, MG"), saved)
    }

    @Test
    fun `nome da base preserva o que foi digitado apos girar a tela`() {
        val saved = mutableListOf<Pair<String, String>>()
        show { NomeDaBaseTela(nome = "", cidade = "", onSalvar = { n, c -> saved += n to c }, onVoltar = {}) }

        typeInto("Nome da base", "Base do Centro")
        typeInto("Cidade", "Uberlândia, MG")
        rotate()
        click("Salvar")

        assertEquals(listOf("Base do Centro" to "Uberlândia, MG"), saved)
    }

    @Test
    fun `primeiros passos mostra o que foi feito e botao principal para o proximo`() {
        val opened = mutableListOf<Passo>()
        show {
            PrimeirosPassosTela(
                feitos = setOf(Passo.NOME, Passo.HORARIO),
                onAbrir = { opened += it },
            )
        }

        shows("Primeiros passos", "2 de 5 passos feitos", "✓", "Cadastrar motoqueiros")
        click("Cadastrar motoqueiros")
        assertEquals(listOf(Passo.MOTOQUEIROS), opened)
    }

    @Test
    fun `primeiros passos concluido mostra tudo pronto`() {
        show {
            PrimeirosPassosTela(
                feitos = Passo.entries.toSet(),
                onAbrir = {},
            )
        }

        shows("Tudo pronto para atender", "A base já pode receber corridas no WhatsApp.")
    }
}
