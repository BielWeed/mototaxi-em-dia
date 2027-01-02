package com.barberflow.app.mototaxi.ui

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.rapidTapClock
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp-xhdpi")
class CorridaTelaTest : ClientesHarness() {
    private val zoneId = "America/Sao_Paulo"
    private val zone = ZoneId.of(zoneId)

    private fun ms(iso: String): Long = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()

    private val joao = Driver("d-joao", "João", "34900000001", DriverState.ON_ROAD, place = null, since = ms("2026-12-30T14:12:00"))

    private fun corrida(
        status: RideStatus = RideStatus.ON_ROAD,
        kind: RideKind = RideKind.PASSENGER,
        phone: String = "34900000014",
        conversationId: String? = "wa:conv-1",
        priceCents: Long? = 1_000L,
        note: String = "",
        changeForCents: Long? = null,
        parcelWhat: String = "",
        parcelReceiver: String = "",
        parcelPayer: ParcelPayer? = null,
        scheduledAt: Long? = null,
        driverId: String? = joao.id,
        calledAt: Long? = ms("2026-12-30T14:12:00"),
        driverPlaceBefore: Int? = 1,
        outOfTurn: Boolean = false,
        finishedAt: Long? = null,
    ) = Ride(
        id = "r-14",
        number = 14,
        kind = kind,
        status = status,
        groupKey = "g-14",
        conversationId = conversationId,
        passengerName = "Ana",
        passengerPhone = phone,
        pickup = "Rua Goiás, 120, Centro",
        dropoff = "Rodoviária",
        priceCents = priceCents,
        note = note,
        changeForCents = changeForCents,
        parcelWhat = parcelWhat,
        parcelReceiver = parcelReceiver,
        parcelPayer = parcelPayer,
        scheduledAt = scheduledAt,
        createdAt = ms("2026-12-30T14:09:00"),
        driverId = driverId,
        calledAt = calledAt,
        driverPlaceBefore = driverPlaceBefore,
        outOfTurn = outOfTurn,
        finishedAt = finishedAt,
    )

    private fun findTextField(label: String): SemanticsNode =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.EditableText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts()}")

    private fun setText(label: String, value: String) {
        val node = findTextField(label)
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou '$value'"
        }
        settle()
    }

    private fun editableText(label: String): String =
        findTextField(label).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @After
    fun restaurarRelogio() {
        rapidTapClock = SystemClock::uptimeMillis
    }

    @Test
    fun `mostra estado ON_ROAD encomenda troco observacao hora marcada e fora da vez`() {
        val ride = corrida(
            status = RideStatus.ON_ROAD,
            kind = RideKind.PARCEL,
            note = "Portão azul",
            changeForCents = 5_000L,
            parcelWhat = "Documento",
            parcelReceiver = "Paulo",
            parcelPayer = ParcelPayer.RECEIVER,
            scheduledAt = ms("2026-12-30T17:30:00"),
            outOfTurn = true,
        )

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        mostra(
            "Corrida de Ana",
            "João foi chamado às 14:12",
            "Fora da vez",
            "Rua Goiás, 120, Centro",
            "Rodoviária",
            "Hora marcada: 30/12 às 17:30",
            "Encomenda: Documento",
            "Quem recebe: Paulo",
            "Quem paga: quem recebe",
            "Troco para R$ 50",
            "Observação: Portão azul",
            "Corrida 14, pedida às 14:09",
        )
    }

    @Test
    fun `corrida QUOTE pede valor em destaque e salva em centavos`() {
        val ride = corrida(status = RideStatus.QUOTE, priceCents = null, driverId = null, calledAt = null)
        var salvo: Triple<String, String, Long?>? = null

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = null,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { de, para, cents -> salvo = Triple(de, para, cents) },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        mostra("Falta combinar o valor", "Qual valor foi combinado?", "A combinar")
        setText("Valor combinado (R$)", "12,50")
        clicar("Salvar valor")
        assertEquals(Triple("Rua Goiás, 120, Centro", "Rodoviária", 1_250L), salvo)
    }

    private fun mostrarDiaEmAberto(agora: String, onSalvar: () -> Unit = {}, onCombinar: (Long, AgreedWhen) -> Unit) {
        val ride = corrida(
            status = RideStatus.QUOTE, priceCents = null, driverId = null, calledAt = null, note = "FALTA COMBINAR O DIA E A HORA: \"sábado de noite\"",
        )
        mostrar {
            CorridaTela(
                ride = ride, motoqueiro = null, zoneId = zoneId, onWhats = {}, onLigar = {}, onVoltou = {}, onAvisarDeNovo = {}, onTrocar = {},
                onSalvar = { _, _, _ -> onSalvar() }, onCancelar = {}, onEscolherMoto = {}, onVoltar = {}, onCombinar = onCombinar, relogio = { ms(agora) },
            )
        }
    }

    @Test
    fun `com o dia em aberto o valor so salva depois de dizer para quando`() {
        var salvo: Pair<Long, AgreedWhen>? = null
        var direto = false
        mostrarDiaEmAberto("2026-12-30T14:15:00", { direto = true }) { cents, quando -> salvo = cents to quando }
        mostra("Falta combinar o dia, a hora e o valor", "Para quando é a corrida?", "Observação: FALTA COMBINAR O DIA E A HORA: \"sábado de noite\"")
        setText("Valor combinado (R$)", "15")
        clicar("Salvar valor")
        mostra("Escolha para quando é a corrida")
        clicar("Hoje")
        clicar("Salvar valor")
        mostra("Digite a hora assim: 17:30")
        setText("Hora", "13:00")
        clicar("Salvar valor")
        mostra("Essa hora já passou. Confira o dia e a hora")
        clicar("Outro dia")
        clicar("Salvar valor")
        mostra("Digite o dia e a hora assim: 05/01 e 17:30")
        assertNull(salvo)
        setText("Dia", "02/01")
        setText("Hora", "20:00")
        mostra("Fica marcada para sábado, 02/01 às 20:00")
        girar()
        clicar("Salvar valor")
        assertEquals(1_500L to AgreedWhen(ms("2027-01-02T20:00:00")), salvo)
        assertEquals(false, direto)
    }

    @Test
    fun `com o dia em aberto e para agora salva sem data`() {
        var salvo: Pair<Long, AgreedWhen>? = null
        mostrarDiaEmAberto("2026-12-30T14:15:00") { cents, quando -> salvo = cents to quando }
        clicar("É para agora")
        naoMostra("Hora")
        setText("Valor combinado (R$)", "15")
        clicar("Salvar valor")
        assertEquals(1_500L to AgreedWhen(null), salvo)
    }

    @Test
    fun `cancelar pede confirmacao dizendo o que acontece com o motoqueiro`() {
        val ride = corrida(status = RideStatus.ON_ROAD, driverPlaceBefore = 1)
        var cancelou = 0

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = { cancelou++ },
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        mostra("João volta para o 1º lugar")
        clicar("Cancelar a corrida")
        mostra(
            "Cancelar a corrida?",
            "João volta para o 1º lugar na fila. Se já falou com Ana, lembre de avisar pelo WhatsApp.",
            "Sim, cancelar",
        )
        assertEquals("não cancela antes da confirmação", 0, cancelou)
        clicar("Sim, cancelar")
        assertEquals(1, cancelou)
    }

    @Test
    fun `corrida SCHEDULED mostra botao chamar agora e chama onChamarAgora`() {
        val ride = corrida(
            status = RideStatus.SCHEDULED,
            driverId = null,
            calledAt = null,
            scheduledAt = ms("2026-12-30T17:30:00"),
        )
        var chamouAgora = 0

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = null,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
                onChamarAgora = { chamouAgora++ },
            )
        }

        mostra("Marcada para 30/12 às 17:30", "Chamar agora")
        clicar("Chamar agora")
        assertEquals(1, chamouAgora)
    }

    @Test
    fun `corrida DONE mostra botao ainda esta na rua e chama onReabrir`() {
        val ride = corrida(
            status = RideStatus.DONE,
            finishedAt = ms("2026-12-30T14:25:00"),
        )
        var reabriu = 0

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
                onReabrir = { reabriu++ },
            )
        }

        mostra("Terminada às 14:25", "Ainda está na rua")
        naoMostra("Cancelar a corrida")
        clicar("Ainda está na rua")
        assertEquals(1, reabriu)
    }

    @Test
    fun `sem telefone do passageiro o botao ligar some mantendo whatsapp`() {
        val ride = corrida(phone = "", conversationId = "wa:conv-1")

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        mostra("WhatsApp de Ana")
        naoMostra("Ligar para Ana")
    }

    @Test
    fun `com telefone mostra whatsapp e ligar sem artigo e dispara toques`() {
        var whats = 0
        var ligou = 0

        mostrar {
            CorridaTela(
                ride = corrida(),
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = { whats++ },
                onLigar = { ligou++ },
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        clicar("WhatsApp de Ana")
        clicar("Ligar para Ana")
        assertEquals(1, whats)
        assertEquals(1, ligou)
    }

    @Test
    fun `corrida WAITING oferece escolher motoqueiro`() {
        val ride = corrida(status = RideStatus.WAITING, driverId = null, calledAt = null)
        var escolheu = 0

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = null,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = { escolheu++ },
                onVoltar = {},
            )
        }

        mostra("Precisando de moto", "Escolher motoqueiro")
        clicar("Escolher motoqueiro")
        assertEquals(1, escolheu)
    }

    @Test
    fun `mudar endereco ou valor salva e aceita valor vazio para combinar`() {
        var salvo: Triple<String, String, Long?>? = null

        mostrar {
            CorridaTela(
                ride = corrida(status = RideStatus.WAITING, priceCents = null, driverId = null, calledAt = null),
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { de, para, cents -> salvo = Triple(de, para, cents) },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        clicar("Mudar endereço ou valor")
        setText("Onde buscar", "Av. Brasil, 300")
        setText("Para onde vai", "Hospital")
        setText("Valor por moto (R$)", "")
        clicar("Salvar")

        assertEquals("Av. Brasil, 300", salvo?.first)
        assertEquals("Hospital", salvo?.second)
        assertNull(salvo?.third)
    }

    @Test
    fun `acoes de ON_ROAD chamam voltou avisar de novo e trocar`() {
        var voltou = 0
        var avisou = 0
        var trocou = 0

        mostrar {
            CorridaTela(
                ride = corrida(),
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = { voltou++ },
                onAvisarDeNovo = { avisou++ },
                onTrocar = { trocou++ },
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        clicar("João voltou")
        clicar("Avisar Ana de novo")
        clicar("Trocar motoqueiro")
        assertEquals(1, voltou)
        assertEquals(1, avisou)
        assertEquals(1, trocou)
    }

    @Test
    fun `apagar os dados da corrida so aparece quando pode e pede confirmacao`() {
        var apagou = 0
        var pode by mutableStateOf(false)

        mostrar {
            CorridaTela(
                ride = corrida(status = RideStatus.DONE),
                motoqueiro = joao,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onApagarDados = if (pode) ({ apagou++ }) else null,
                onVoltar = {},
            )
        }

        naoMostra("Apagar dados desta corrida")
        pode = true
        settle()
        clicar("Apagar dados desta corrida")
        assertEquals("sem confirmar nada sai", 0, apagou)
        clicar("Sim, apagar")
        assertEquals(1, apagou)
    }

    @Test
    fun `rotacao preserva o valor digitado em corrida QUOTE`() {
        val ride = corrida(status = RideStatus.QUOTE, priceCents = null, driverId = null, calledAt = null)

        mostrar {
            CorridaTela(
                ride = ride,
                motoqueiro = null,
                zoneId = zoneId,
                onWhats = {},
                onLigar = {},
                onVoltou = {},
                onAvisarDeNovo = {},
                onTrocar = {},
                onSalvar = { _, _, _ -> },
                onCancelar = {},
                onEscolherMoto = {},
                onVoltar = {},
            )
        }

        setText("Valor combinado (R$)", "18,50")
        girar()
        assertEquals("18,50", editableText("Valor combinado (R$)"))
    }
}
