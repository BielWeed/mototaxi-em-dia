package com.barberflow.app.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.mototaxi.data.BASE_ZONE
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.FeePaymentEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.PriceRule
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Instant
import java.time.ZoneId

private const val W320 = "w320dp-h640dp-xhdpi"
private const val W360 = "w360dp-h740dp-xhdpi"

/**
 * Abre cada tela com dados inventados, rola até o fim e reprova qualquer texto com reticências, linha cortada ou palavra partida.
 * Nasceu de cortes medidos em 26/12/2026: "Bai…" nos ajustes, "08:" no horário e o total vendido sem os últimos números.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = W320)
class TelasSemCorteTest : ShellHarness() {
    override val semAnimacao = true
    private val agora = System.currentTimeMillis()
    private var onde = ""
    private val cortes = linkedSetOf<String>()
    private val falhas = mutableListOf<String>()
    private var telasLidas = 0

    @Before
    fun dados() = runBlocking<Unit> {
        val hoje = Instant.ofEpochMilli(agora).atZone(BASE_ZONE).toLocalDate()
        val inicioDoDia = hoje.atStartOfDay(BASE_ZONE).toInstant().toEpochMilli()
        val concluidaHoje = maxOf(agora - 600_000L, inicioDoDia + 60_000L)

        // Robô desligado deixa "Primeiros passos" (1 passo faltando) visível em Ajustes para ser aberto e verificado.
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = ZoneId.systemDefault().id))
        db.base().saveSettings(
            BaseSettings(
                name = "Mototáxi Central",
                city = "Monte Carmelo, MG",
                acceptsParcels = true,
                acceptsCash = true,
                acceptsPix = true,
                priceRule = PriceRule.HIGHEST,
                nightExtraCents = 200L,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                dailyFeeCents = 2_000L,
                scheduledAlertMinutes = 15,
            ).toEntity(nextRideNumber = 20),
        )
        db.base().saveHours(
            (1..5).map { dia -> BaseHoursEntity(dayOfWeek = dia, open = true, openMinute = 360, closeMinute = 1380) } +
                listOf(
                    BaseHoursEntity(dayOfWeek = 6, open = true, openMinute = 1080, closeMinute = 120),
                    BaseHoursEntity(dayOfWeek = 7, open = false, openMinute = 360, closeMinute = 1380),
                ),
        )
        db.base().savePlaces(
            listOf(
                PlaceEntity("p1", "Centro", 1_000L, archived = false),
                PlaceEntity("p2", "Jardim América", 1_200L, archived = false),
                PlaceEntity("p3", "Jardim Independência", 1_500L, archived = false),
                PlaceEntity("p4", "Rodoviária", 1_200L, archived = false),
            ),
        )
        db.rides().saveDrivers(
            listOf(
                Driver("joao", "João", "(34) 90000-0901", DriverState.AT_BASE, place = 1, since = agora - 3_600_000L),
                Driver("pedro", "Pedro Henrique", "(34) 90000-0902", DriverState.AT_BASE, place = 2, since = agora - 1_800_000L),
                Driver("lucas", "Lucas", "(34) 90000-0903", DriverState.ON_ROAD, place = null, since = agora - 600_000L),
                Driver("marcelo", "Marcelo", "(34) 90000-0904", DriverState.AWAY, place = null, since = agora - 7_200_000L),
            ).map { it.toEntity() },
        )
        db.rides().receiveFee(FeePaymentEntity("joao", hoje.toString(), 2_000L, concluidaHoje))

        val passageiros = listOf(
            Triple("ana", "Ana Paula", "34900000000") to "Rua das Flores, 120, Centro",
            Triple("marcos", "Marcos Silva", "34900000001") to "Av. Brasil, 450, Jardim América",
            Triple("carlos", "Carlos Albuquerque", "34900000002") to "Rua Goiás, 88, Jardim Independência",
        )
        for ((pessoa, endereco) in passageiros) {
            val (id, nome, fone) = pessoa
            db.dao().saveClient(
                ClientEntity(
                    id = id,
                    name = nome,
                    phone = fone,
                    nameConfirmed = true,
                    savedAddress = endereco,
                    lgpdNoticeShownAt = agora,
                    createdAt = agora - 86_400_000L,
                    lastOrderAt = agora - 300_000L,
                ),
            )
        }
        val chatAna = "wa:" + "a".repeat(64)
        val chatMarcos = "wa:" + "m".repeat(64)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAna,
                displayLabel = "Ana Paula",
                clientId = "ana",
                paused = false,
                lastSeenAt = agora - 300_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMarcos,
                displayLabel = "Marcos Silva",
                clientId = "marcos",
                paused = false,
                lastSeenAt = agora - 180_000L,
                attentionReason = "HUMAN",
                attentionAt = agora - 180_000L,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatMarcos, "marcos", "HANDOFF", agora - 180_000L, "g-handoff"))

        db.rides().insert(
            listOf(
                Ride(
                    id = "r1",
                    number = 11,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.WAITING,
                    groupKey = "g1",
                    passengerId = "ana",
                    conversationId = chatAna,
                    passengerName = "Ana Paula",
                    passengerPhone = "(34) 90000-0000",
                    pickup = "Rua das Flores, 120, Centro",
                    dropoff = "Rodoviária",
                    priceCents = 1_200L,
                    changeForCents = 5_000L,
                    createdAt = agora - 300_000L,
                ),
                Ride(
                    id = "r2",
                    number = 12,
                    kind = RideKind.PARCEL,
                    status = RideStatus.WAITING,
                    groupKey = "g2",
                    passengerId = "marcos",
                    conversationId = chatMarcos,
                    passengerName = "Marcos Silva",
                    passengerPhone = "(34) 90000-0001",
                    pickup = "Av. Brasil, 450, Jardim América",
                    dropoff = "Centro",
                    priceCents = 1_200L,
                    parcelWhat = "Chave da oficina",
                    parcelReceiver = "Fernanda",
                    parcelPayer = ParcelPayer.RECEIVER,
                    createdAt = agora - 240_000L,
                ),
                Ride(
                    id = "r3",
                    number = 13,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.QUOTE,
                    groupKey = "g3",
                    passengerId = "carlos",
                    conversationId = null,
                    passengerName = "Carlos Albuquerque",
                    passengerPhone = "(34) 90000-0002",
                    pickup = "Rua Goiás, 88, Jardim Independência",
                    dropoff = "Fazenda Santa Rita",
                    priceCents = null,
                    createdAt = agora - 180_000L,
                ),
                Ride(
                    id = "r4",
                    number = 14,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.ON_ROAD,
                    groupKey = "g4",
                    passengerId = "ana",
                    conversationId = chatAna,
                    passengerName = "Ana Paula",
                    passengerPhone = "(34) 90000-0000",
                    pickup = "Rua das Flores, 120, Centro",
                    dropoff = "Jardim Independência",
                    priceCents = 1_500L,
                    driverId = "lucas",
                    calledAt = agora - 600_000L,
                    createdAt = agora - 60_000L,
                ),
                Ride(
                    id = "r5",
                    number = 15,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.SCHEDULED,
                    groupKey = "g5",
                    passengerId = "marcos",
                    conversationId = chatMarcos,
                    passengerName = "Marcos Silva",
                    passengerPhone = "(34) 90000-0001",
                    pickup = "Av. Brasil, 450, Jardim América",
                    dropoff = "Rodoviária",
                    priceCents = 1_200L,
                    scheduledAt = agora + 7_200_000L,
                    createdAt = agora - 400_000L,
                ),
                Ride(
                    id = "r6",
                    number = 16,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.DONE,
                    groupKey = "g6",
                    passengerId = "ana",
                    conversationId = chatAna,
                    passengerName = "Ana Paula",
                    passengerPhone = "(34) 90000-0000",
                    pickup = "Centro",
                    dropoff = "Jardim América",
                    priceCents = 1_200L,
                    driverId = "joao",
                    calledAt = concluidaHoje - 60_000L,
                    finishedAt = concluidaHoje,
                    createdAt = concluidaHoje - 120_000L,
                ),
                Ride(
                    id = "r7",
                    number = 17,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.DONE,
                    groupKey = "g7",
                    passengerId = "carlos",
                    conversationId = null,
                    passengerName = "Carlos Albuquerque",
                    passengerPhone = "(34) 90000-0002",
                    pickup = "Jardim Independência",
                    dropoff = "Centro",
                    priceCents = 1_500L,
                    driverId = "joao",
                    calledAt = concluidaHoje - 60_000L,
                    finishedAt = concluidaHoje,
                    createdAt = concluidaHoje - 120_000L,
                ),
                Ride(
                    id = "r8",
                    number = 18,
                    kind = RideKind.PASSENGER,
                    status = RideStatus.CANCELLED,
                    groupKey = "g8",
                    passengerId = "carlos",
                    conversationId = null,
                    passengerName = "Carlos Albuquerque",
                    passengerPhone = "(34) 90000-0002",
                    pickup = "Centro",
                    dropoff = "Rodoviária",
                    priceCents = 1_200L,
                    finishedAt = concluidaHoje,
                    createdAt = concluidaHoje - 180_000L,
                ),
            ).map { it.toEntity(bikeIndex = 0) },
        )
    }

    // ---- Leitura ----

    @OptIn(InternalComposeUiApi::class)
    private fun janela(): SemanticsNode {
        val aberta = checkNotNull(controller).get()
        val views = listOf(aberta.window.decorView) + ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return views.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.last().semanticsOwner.unmergedRootSemanticsNode
    }

    private fun leTela() {
        val raiz = janela()
        for (no in raiz.walk()) {
            val texto = no.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text ?: continue
            val saida = mutableListOf<TextLayoutResult>()
            no.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(saida)
            val l = saida.firstOrNull() ?: continue
            val linhas = 0 until l.lineCount
            val maior = linhas.maxOfOrNull { l.getLineRight(it) - l.getLineLeft(it) } ?: 0f
            val motivos = mutableListOf<String>()
            if (linhas.any { l.isLineEllipsized(it) }) motivos += "RETICENCIAS"
            if (l.didOverflowHeight) motivos += "ALTURA"
            if (maior > l.size.width + 1f) motivos += "LARGURA"
            if (l.lineCount > 0 && l.getLineEnd(l.lineCount - 1) < texto.length) motivos += "FIM"
            for (i in 0 until l.lineCount - 1) {
                val f = l.getLineEnd(i)
                if (f in 1 until texto.length) {
                    val a = texto[f - 1]
                    val b = texto[f]
                    if ((a.isLetterOrDigit() && b.isLetterOrDigit()) || (a.isDigit() && b in ":,.") || (a in ":,." && b.isDigit())) motivos += "PARTIDA@$f"
                }
            }
            // Número dentro de bolinha, inicial de nome e marca de visto cabem na caixa desenhada, mas a fonte pede uma linha mais alta que ela.
            if (motivos == listOf("ALTURA") && ((texto.length <= 2 && texto.all { it.isLetterOrDigit() }) || texto == "✓")) continue
            if (motivos.isNotEmpty()) cortes += "$onde: '$texto' ${motivos.distinct()} caixa=${l.size} linhas=${l.lineCount}"
        }
    }

    private fun varre(tela: String) {
        val base = onde
        onde = "$base $tela"
        var passos = 0
        var chegouAoFim = false
        repeat(2) { settle() }
        while (passos++ < 35) {
            leTela()
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            }.maxByOrNull { it.size.height }
            if (rolavel == null) {
                chegouAoFim = true
                break
            }
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            if (eixo.maxValue() - eixo.value() <= 0.5f) {
                chegouAoFim = true
                break
            }
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, rolavel.size.height * 0.6f)
            settle()
        }
        assertTrue("rolagem não chegou ao fim em $onde", chegouAoFim)
        telasLidas++
        onde = base
    }

    private fun passo(nome: String, estado: AppNavigationState?, abre: (ShellTestActivity) -> Unit = {}) {
        try {
            val tela = relaunch(estado)
            repeat(12) { Thread.sleep(25); settle() }
            abre(tela)
            repeat(12) { Thread.sleep(25); settle() }
            varre(nome)
        } catch (falha: Throwable) {
            falhas += "$onde $nome não abriu: ${falha.message?.take(300)}"
        }
    }

    /** Espera a tela carregar, rola até o rótulo existir e toca nele. */
    private fun ShellTestActivity.vai(rotulo: String) {
        for (espera in 0 until 40) {
            if (texts(this).isNotEmpty()) break
            Thread.sleep(25)
            settle()
        }
        for (i in 0 until 20) {
            if (texts(this).any { it == rotulo }) { click(rotulo); return }
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            }.maxByOrNull { it.size.height } ?: break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, rolavel.size.height * 0.5f)
            settle()
        }
        error("sem '$rotulo'; tem ${texts(this).take(40)}")
    }

    private fun aba(aba: MainTab) = AppNavigationState(destination = Destination.Tab(aba))

    private fun mede(escala: Float) {
        val largura = org.robolectric.RuntimeEnvironment.getApplication().resources.configuration.screenWidthDp
        onde = "$largura@$escala"
        ShellTestActivity.fontScale = escala

        // Aba Base e telas abertas a partir dela
        passo("base", null)
        passo("corrida esperando", null) { it.vai("Ana Paula") }
        passo("corrida combinar", null) { it.vai("Combinar valor") }
        passo("corrida encomenda", null) { it.vai("📦 Encomenda: Chave da oficina") }
        passo("nova corrida", null) { it.vai("+ Nova corrida") }
        passo("quem vai", null) { it.vai("Mandar outro") }
        passo("chegou", null) { it.vai("+ Chegou alguém") }
        passo("motoqueiro na fila", null) { it.vai("João") }
        passo("motoqueiro na rua", null) { it.vai("Lucas") }

        // Aba Corridas e subtelas
        passo("corridas", aba(MainTab.CORRIDAS))
        passo("corrida marcada", aba(MainTab.CORRIDAS)) { it.vai("Marcos Silva") }
        passo("todas corridas", aba(MainTab.CORRIDAS)) { it.vai("Ver todas as corridas") }
        passo("corrida na rua", aba(MainTab.CORRIDAS)) { it.vai("Ver todas as corridas"); it.vai("Na rua") }

        // Aba Passageiros e ficha
        passo("passageiros", aba(MainTab.PASSAGEIROS))
        passo("ficha", aba(MainTab.PASSAGEIROS)) { it.vai("Ana Paula") }

        // Aba Ajustes e cada tela aberta a partir de Ajustes
        passo("ajustes", aba(MainTab.AJUSTES))
        for (linha in listOf(
            "Primeiros passos",
            "Motoqueiros",
            "Bairros e preços",
            "Horário da base",
            "Pagamento da corrida",
            "Diária que o motoqueiro paga",
            "Nome da base e cidade",
            "Quem o robô não atende",
        )) {
            passo(linha, aba(MainTab.AJUSTES)) { it.vai(linha) }
        }
        passo("lugar", aba(MainTab.AJUSTES)) { it.vai("Bairros e preços"); it.vai("Jardim Independência") }
        passo("preço normal", aba(MainTab.AJUSTES)) { it.vai("Bairros e preços"); it.vai("Preço normal da corrida") }
        passo("preço da noite", aba(MainTab.AJUSTES)) { it.vai("Bairros e preços"); it.vai("Preço da noite") }
        passo("turno", aba(MainTab.AJUSTES)) { it.vai("Horário da base"); it.vai("Segunda") }
        passo("turno madrugada", aba(MainTab.AJUSTES)) { it.vai("Horário da base"); it.vai("Sábado") }

        // Instalação e subtelas
        passo("instalacao", AppNavigationState(destination = Destination.Instalacao))
        passo("copia", AppNavigationState(destination = Destination.InstalacaoItem(InstallItem.COPIA)))
        passo("funcionamento", AppNavigationState(destination = Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        passo("Ajuda", AppNavigationState(destination = Destination.InstalacaoItem(InstallItem.AJUDA)))

        assertEquals("telas que não abriram", emptyList<String>(), falhas)
        assertTrue("poucas telas lidas: $telasLidas", telasLidas >= 32)
        assertEquals("textos cortados", emptyList<String>(), cortes.toList())
    }

    @Test fun `nada cortado em 320dp com a letra comum`() = mede(1f)

    @Test fun `nada cortado em 320dp com a letra 2x`() = mede(2f)

    @Test @Config(sdk = [34], qualifiers = W360) fun `nada cortado em 360dp com a letra 1_3x`() = mede(1.3f)

    @Test @Config(sdk = [34], qualifiers = W360) fun `nada cortado em 360dp com a letra 2x`() = mede(2f)
}
