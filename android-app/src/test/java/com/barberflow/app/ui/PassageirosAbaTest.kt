package com.barberflow.app.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.DismissedConfirmationWarning
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.mototaxi.data.ANONYMIZED_CLIENT_NAME
import com.barberflow.app.mototaxi.data.ANONYMIZED_CONVERSATION_LABEL
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideEntity
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.ui.PassageiroAcoes
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.RideStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Integração da aba Passageiros ([com.barberflow.app.mototaxi.ui.PassageirosAba] + [com.barberflow.app.mototaxi.ui.PassageirosTela]
 * + [com.barberflow.app.mototaxi.ui.FichaPassageiroTela]) com banco Room real: lista, busca, ficha, edição preservando
 * endereço/LGPD, devolução de conversa esperando, chave do robô e apagamento LGPD com limpeza pós-commit.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class PassageirosAbaTest : ShellHarness() {

    private var now: Long = 0L

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .any { desc -> desc == description || desc.startsWith("$description, ") }
                }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$description' recusou o toque" }
        settle()
    }

    @Before
    fun seedBaseForPassengers() {
        now = System.currentTimeMillis()
        runBlocking {
            cadastrarLoja("Mototáxi Central")
            db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
        }
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 80) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.findTextFieldOrNull(label: String): SemanticsNode? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.findTextField(label: String): SemanticsNode =
        findTextFieldOrNull(label) ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = findTextField(label)
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun doneRide(id: String, number: Int, passengerId: String, passengerName: String, at: Long) = RideEntity(
        id = id, number = number, kind = "PASSENGER", status = RideStatus.DONE.name, groupKey = "g-$id", bikeIndex = 0,
        passengerId = passengerId, conversationId = null, passengerName = passengerName, passengerPhone = "34900004567",
        pickup = "Rua Goiás, 120, Centro", dropoff = "Rodoviária", priceCents = 1_000L, note = "", changeForCents = null,
        parcelWhat = "", parcelReceiver = "", parcelPayer = null, scheduledAt = null, createdAt = at, driverId = null,
        heldDriverId = null, askedAt = null, calledAt = at, driverPlaceBefore = null, outOfTurn = false,
        passengerNoticePending = false, toldDriverName = null, correctionPending = false, cancelAskedAt = null, finishedAt = at,
    )

    @Test
    fun `list shows confirmed passengers with ride count and hides anonymized and unconfirmed passengers, and ficha shows saved address`() {
        runBlocking {
            db.base().savePlaces(listOf(PlaceEntity("centro", "Centro", 800L, archived = false)))
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-ana",
                    name = "Ana Paula",
                    phone = "34900004567",
                    source = "whatsapp",
                    nameConfirmed = true,
                    savedAddress = "Rua Goiás, 120, Centro",
                    savedReference = "portão azul",
                    savedNeighborhoodId = "centro",
                    lgpdNoticeShownAt = now - 600_000L,
                    createdAt = now - 600_000L,
                    lastOrderAt = now - 60_000L,
                ),
            )
            db.rides().insert(listOf(doneRide("r-ana", 14, "cli-ana", "Ana Paula", now - 60_000L)))
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-bruno",
                    name = "Bruno Lima",
                    phone = "",
                    nameConfirmed = true,
                    lastOrderAt = null,
                ),
            )
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-provisorio",
                    name = "Sem Confirmar",
                    phone = "",
                    source = "whatsapp",
                    nameConfirmed = false,
                ),
            )
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-apagado",
                    name = ANONYMIZED_CLIENT_NAME,
                    phone = "",
                    nameConfirmed = false,
                    anonymizedAt = now - 10_000L,
                ),
            )
        }

        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Passageiros", "TODOS, DO MAIS RECENTE", "Ana Paula", "1 corrida", "Bruno Lima", "Ainda sem corridas")
        activity.doesNotShow(ANONYMIZED_CLIENT_NAME, "Sem Confirmar")

        val listTexts = texts(activity)
        assertTrue("a lista não repete o endereço; textos=$listTexts", listTexts.none { it.contains("Rua Goiás") })

        // Busca por nome sem acento e por dígitos do telefone.
        activity.setText("Procurar nome ou telefone", "4567")
        activity.shows("ENCONTRADOS: 1", "Ana Paula")
        activity.doesNotShow("Bruno Lima")
        activity.setText("Procurar nome ou telefone", "")
        activity.shows("Bruno Lima")

        // Abre ficha de Ana: mostra corridas, endereço salvo e telefone formatado.
        activity.click("Ana Paula")
        activity.shows(
            "Nova corrida para Ana Paula",
            "CORRIDAS: 1",
            "Rodoviária, R$ 10",
            "Endereço de costume",
            "Rua Goiás, 120, Centro",
            "Mudar nome ou telefone",
            "(34) 90000-4567",
            "Apagar os dados de Ana Paula",
        )
        val fichaTexts = texts(activity)
        assertTrue(
            "aba de passageiros não deve exibir termos de agendamento/barbearia; textos=$fichaTexts",
            (listTexts + fichaTexts).none {
                it.contains("Veio", ignoreCase = true) ||
                    it.contains("agendamento", ignoreCase = true) ||
                    it.contains("barbearia", ignoreCase = true) ||
                    it.contains("barbeiro", ignoreCase = true) ||
                    it.contains("horário", ignoreCase = true)
            },
        )
    }

    @Test
    fun `erase passenger asks confirmation cancels without erasing and confirms erasing with anonymizedAt and tombstone`() {
        val chatAna = "wa:" + "a".repeat(64)
        runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-ana",
                    name = "Ana Paula",
                    phone = "34900004567",
                    nameConfirmed = true,
                    savedAddress = "Rua Goiás, 120, Centro",
                    savedReference = "portão azul",
                    lgpdNoticeShownAt = now - 600_000L,
                    createdAt = now - 600_000L,
                    lastOrderAt = now - 60_000L,
                ),
            )
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-carlos",
                    name = "Carlos Silva",
                    phone = "34900000010",
                    nameConfirmed = true,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatAna,
                    displayLabel = "Ana Zap",
                    clientId = "cli-ana",
                    paused = false,
                    lastSeenAt = now,
                    detectedPhone = "5534900004567",
                ),
            )
        }

        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Ana Paula", "Carlos Silva")

        // Abrir ficha de Ana Paula mostra "Apagar os dados de Ana Paula" e pede confirmação.
        activity.click("Ana Paula")
        activity.shows("Apagar os dados de Ana Paula")
        activity.click("Apagar os dados de Ana Paula")
        activity.shows(
            "Apagar os dados de Ana Paula?",
            "Some nome, telefone e endereço. As corridas ficam na conta sem nome. Não tem volta.",
            "Apagar os dados",
            "Cancelar",
        )

        // Enquanto não confirmar, nada foi apagado no banco.
        val beforeCancel = runBlocking { db.passengers().client("cli-ana") }
        assertNull(beforeCancel?.anonymizedAt)
        assertEquals("Ana Paula", beforeCancel?.name)

        // Cancelar no diálogo mantém todos os dados intactos.
        activity.click("Cancelar")
        activity.doesNotShow("Apagar os dados de Ana Paula?")
        val afterCancel = runBlocking { db.passengers().client("cli-ana") }
        assertNull("cancelar não pode gravar anonymizedAt", afterCancel?.anonymizedAt)
        assertEquals("Ana Paula", afterCancel?.name)
        assertEquals("34900004567", afterCancel?.phone)

        // Confirmar anonimiza, grava lápide, limpa vínculo e remove da lista.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.click("Apagar os dados de Ana Paula")
        activity.shows("Apagar os dados de Ana Paula?", "Apagar os dados")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.click("Apagar os dados")

        val erased = awaitDb({ db.passengers().client("cli-ana") }) { it?.anonymizedAt != null }
        assertNotNull("esperava anonymizedAt preenchido após confirmar", erased?.anonymizedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, erased?.name)
        assertEquals("", erased?.phone)
        assertNull(erased?.savedAddress)
        assertNull(erased?.savedReference)
        assertNull(erased?.lgpdNoticeShownAt)
        assertTrue(
            "lápide em erased_clients deve registrar o passageiro apagado",
            runBlocking { db.passengers().erasedClients() }.any { it.clientId == "cli-ana" },
        )
        val bindingAfter = runBlocking { db.dao().messagingBinding(chatAna) }
        assertEquals(ANONYMIZED_CONVERSATION_LABEL, bindingAfter?.displayLabel)
        assertNull(bindingAfter?.detectedPhone)

        // Outro passageiro segue intacto e Ana Paula some da tela.
        val carlosAfter = runBlocking { db.passengers().client("cli-carlos") }
        assertNull(carlosAfter?.anonymizedAt)
        assertEquals("Carlos Silva", carlosAfter?.name)

        activity.shows("Dados apagados.", "Carlos Silva")
        activity.doesNotShow("Ana Paula", ANONYMIZED_CLIENT_NAME)
    }

    @Test
    fun `editing name and phone in ficha preserves saved address reference neighborhood lgpd and lastOrderAt`() {
        val lgpdAt = now - 86_500_000L
        val createdAt = now - 86_600_000L
        val lastOrderAt = now - 3_600_000L
        runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-ana",
                    name = "Ana Paula",
                    phone = "34900004567",
                    source = "whatsapp",
                    nameConfirmed = true,
                    savedAddress = "Av. Brasil, 400",
                    savedReference = "bloco B",
                    savedNeighborhoodId = "centro",
                    lgpdNoticeShownAt = lgpdAt,
                    createdAt = createdAt,
                    lastOrderAt = lastOrderAt,
                ),
            )
        }

        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Ana Paula")

        activity.click("Ana Paula")
        activity.shows("Endereço de costume", "Av. Brasil, 400", "Mudar nome ou telefone")
        activity.click("Mudar nome ou telefone")
        activity.setText("Nome", "Ana Silva")
        activity.setText("Telefone", "(34) 90000-7777")
        activity.click("Salvar")

        val updated = awaitDb({ db.passengers().client("cli-ana") }) { it?.name == "Ana Silva" }
        assertNotNull(updated)
        assertEquals("Ana Silva", updated?.name)
        assertEquals("(34) 90000-7777", updated?.phone)
        assertEquals("whatsapp", updated?.source)
        assertTrue(updated?.nameConfirmed == true)
        assertEquals("Av. Brasil, 400", updated?.savedAddress)
        assertEquals("bloco B", updated?.savedReference)
        assertEquals("centro", updated?.savedNeighborhoodId)
        assertEquals(lgpdAt, updated?.lgpdNoticeShownAt)
        assertEquals(createdAt, updated?.createdAt)
        assertEquals(lastOrderAt, updated?.lastOrderAt)
        assertNull(updated?.anonymizedAt)
        activity.shows("Ana Silva", "(34) 90000-7777")
    }

    @Test
    fun `erasing while ficha is open closes the ficha and direct contact edit refuses anonymized passenger`() {
        runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-ana",
                    name = "Ana Paula",
                    phone = "34900004567",
                    nameConfirmed = true,
                    savedAddress = "Rua Goiás, 120, Centro",
                ),
            )
        }

        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Ana Paula")

        // Abre a ficha e a janela de edição; enquanto está aberta, o passageiro é apagado.
        activity.click("Ana Paula")
        activity.click("Mudar nome ou telefone")
        activity.shows("Salvar")
        runBlocking { erasePassenger(db, "cli-ana", now, byOwner = true) }
        settle()

        // Como Ficha detecta anonymizedAt != null, a ficha fecha automaticamente.
        awaitDb({ activity.findTextFieldOrNull("Nome") }) { it == null }
        activity.doesNotShow("Mudar nome ou telefone", "Ana Paula", ANONYMIZED_CLIENT_NAME)
        val afterErase = runBlocking { db.passengers().client("cli-ana") }
        assertEquals(ANONYMIZED_CLIENT_NAME, afterErase?.name)
        assertEquals("", afterErase?.phone)
        assertEquals(now, afterErase?.anonymizedAt)

        // Mesmo chamando PassageiroAcoes.contact diretamente, editar passageiro anonimizado é recusado sem gravar.
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            runBlocking {
                PassageiroAcoes(db, context).contact("cli-ana", "Tentativa Direta", "(34) 90000-5555")
            }
            fail("PassageiroAcoes.contact deveria recusar passageiro anonimizado")
        } catch (expected: FeedbackNotice) {
            assertEquals("Este passageiro não está mais na lista.", expected.message)
        }
        val afterDirectAttempt = runBlocking { db.passengers().client("cli-ana") }
        assertEquals(ANONYMIZED_CLIENT_NAME, afterDirectAttempt?.name)
        assertEquals("", afterDirectAttempt?.phone)
        assertEquals(now, afterDirectAttempt?.anonymizedAt)
    }

    @Test
    fun `returning waiting conversation and toggling robot switch never touch passenger profile fields`() {
        val chat = "wa:" + "a".repeat(64)
        val original = ClientEntity(
            id = "cli-ana",
            name = "Ana Paula",
            phone = "34900004567",
            source = "whatsapp",
            nameConfirmed = true,
            savedAddress = "Rua Goiás, 120, Centro",
            savedReference = "portão azul",
            lgpdNoticeShownAt = now - 600_000L,
            createdAt = now - 900_000L,
            lastOrderAt = now - 300_000L,
        )
        runBlocking {
            db.dao().saveClient(original)
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    chat, "Ana Zap", "cli-ana", paused = false, lastSeenAt = now - 60_000L,
                    attentionReason = "HUMAN", attentionAt = now - 60_000L,
                ),
            )
            db.dao().saveConversation(ConversationSessionEntity(chat, "cli-ana", "HANDOFF", now - 60_000L, "k-ana"))
        }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("ESPERANDO VOCÊ RESPONDER: 1", "Ana Paula", "Já respondi")

        // Devolver ao robô pelo cartão "Já respondi".
        activity.click("Já respondi")
        awaitDb({ db.dao().conversation(chat) }) { it == null }
        assertEquals("devolver ao robô não toca o cadastro", original, runBlocking { db.passengers().client("cli-ana") })

        // Desligar e religar o robô para esta pessoa na ficha.
        activity.click("Ana Paula")
        activity.shows("Robô responde Ana Paula")
        activity.click("Robô responde Ana Paula")
        val bloqueada = awaitDb({ db.dao().messagingBinding(chat) }) { it?.blocked == true }
        assertTrue(bloqueada?.blocked == true)
        assertEquals("desligar o robô não toca o cadastro", original, runBlocking { db.passengers().client("cli-ana") })

        settle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.click("Robô responde Ana Paula")
        val desbloqueada = awaitDb({ db.dao().messagingBinding(chat) }) { it?.blocked == false }
        assertFalse(desbloqueada?.blocked ?: true)
        assertEquals("religar o robô não toca o cadastro", original, runBlocking { db.passengers().client("cli-ana") })
    }

    @Test
    fun `owner erase in ficha clears MessagingSettings warnings and diagnostic post-commit without touching homonyms`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val settings = MessagingSettings(context)
        val chatAna = "wa:" + "a".repeat(64)
        val chatOther = "wa:" + "b".repeat(64)
        val warningAna =
            "A resposta da corrida de Ana Paula já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        val warningCarlos =
            "A resposta da corrida de Carlos Silva já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."

        runBlocking {
            db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana Paula", phone = "34900004567", nameConfirmed = true))
            db.dao().saveClient(ClientEntity(id = "cli-carlos", name = "Carlos Silva", phone = "34900000010", nameConfirmed = true))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatAna,
                    displayLabel = "Ana Zap",
                    clientId = "cli-ana",
                    paused = false,
                    lastSeenAt = now,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatOther,
                    displayLabel = "Carlos Zap",
                    clientId = "cli-carlos",
                    paused = false,
                    lastSeenAt = now,
                ),
            )
        }

        try {
            settings.recordDismissedConfirmationWarning(
                message = warningAna,
                atEpochMs = now - 3_000L,
                clientId = "cli-ana",
                orderId = "g-ana",
                conversationId = chatAna,
                orderNumber = 1,
            )
            settings.recordDismissedConfirmationWarning(
                message = warningAna,
                atEpochMs = now - 2_000L,
                clientId = "cli-outra-ana",
                orderId = "g-outra-ana",
                conversationId = "wa:" + "c".repeat(64),
                orderNumber = 2,
            )
            settings.recordDismissedConfirmationWarning(
                message = warningCarlos,
                atEpochMs = now - 1_000L,
                clientId = "cli-carlos",
                orderId = "g-carlos",
                conversationId = chatOther,
                orderNumber = 3,
            )
            settings.diagnostic(warningAna, clientId = "cli-ana", conversationId = chatAna)

            val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
            activity.shows("Ana Paula", "Carlos Silva")
            activity.click("Ana Paula")
            activity.click("Apagar os dados de Ana Paula")
            activity.shows("Apagar os dados de Ana Paula?", "Apagar os dados")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
            activity.click("Apagar os dados")

            val erased = awaitDb({ db.passengers().client("cli-ana") }) { it?.anonymizedAt != null }
            assertNotNull(erased?.anonymizedAt)

            awaitDb({ settings.dismissedConfirmationWarnings }) { warnings -> warnings.size == 2 }
            assertEquals(
                listOf(
                    DismissedConfirmationWarning(warningCarlos, now - 1_000L, "cli-carlos", "g-carlos", chatOther, 3),
                    DismissedConfirmationWarning(
                        warningAna,
                        now - 2_000L,
                        "cli-outra-ana",
                        "g-outra-ana",
                        "wa:" + "c".repeat(64),
                        2,
                    ),
                ),
                settings.dismissedConfirmationWarnings,
            )
            assertEquals("Nenhum evento", settings.lastDiagnostic)
            assertFalse(prefs.contains("diagnostic_client_id"))
            assertFalse(prefs.contains("diagnostic_conversation_id"))
        } finally {
            prefs.edit().clear().commit()
        }
    }

    private fun semearSemCadastro() = runBlocking {
        db.dao().saveClient(ClientEntity(id = "cli-bruno", name = "Bruno Lima", phone = "", nameConfirmed = true))
        // Veio dos contatos do celular: é passageiro, mesmo sem ter dito o nome ao robô.
        db.dao().saveClient(ClientEntity(id = "cli-celia", name = "Célia Contato", phone = "34900000012", source = "contatos", nameConfirmed = false))
        db.dao().saveClient(ClientEntity(id = "cli-novo", name = "Cliente", phone = "", source = "whatsapp", nameConfirmed = false))
        db.dao().saveMessagingBinding(MessagingBindingEntity("wa:" + "a".repeat(64), "Paulo Entregas", "cli-novo", paused = false, lastSeenAt = now - 60_000L))
        db.dao().saveMessagingBinding(MessagingBindingEntity("wa:" + "b".repeat(64), "Marta Doces", null, paused = false, lastSeenAt = now - 7_200_000L))
        db.dao().saveMessagingBinding(MessagingBindingEntity("wa:" + "c".repeat(64), "Bruno Zap", "cli-bruno", paused = false, lastSeenAt = now))
    }

    @Test
    fun `who only wrote stays in a card and page of their own and blocking there comes back to the approved list`() {
        semearSemCadastro()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Pessoas sem cadastro", "2 escreveram no WhatsApp", "Bruno Lima", "Célia Contato")
        activity.doesNotShow("Paulo Entregas", "Marta Doces")

        activity.click("Pessoas sem cadastro")
        settle()
        activity.shows("Paulo Entregas", "Marta Doces")
        activity.doesNotShow("Bruno Lima", "Célia Contato", "Novo passageiro", "Quem o robô não atende")
        activity.clickByContentDescription("Bloquear Marta Doces")
        activity.shows("Bloquear Marta Doces?")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.click("Bloquear")
        awaitDb({ db.dao().messagingBinding("wa:" + "b".repeat(64)) }) { it?.blocked == true }
        settle()
        activity.shows("Marta Doces bloqueado.", "Desfazer", "Paulo Entregas")
        assertEquals("só ela foi bloqueada", false, runBlocking { db.dao().messagingBinding("wa:" + "a".repeat(64)) }?.blocked)

        activity.clickByContentDescription("Voltar")
        activity.shows("TODOS, DO MAIS RECENTE", "1 escreveu no WhatsApp", "Bruno Lima")
    }

    @Test
    fun `search finds who only wrote under a title and opens the person`() {
        semearSemCadastro()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.setText("Procurar nome ou telefone", "paulo")
        activity.shows("PESSOAS SEM CADASTRO: 1", "Paulo Entregas")
        activity.doesNotShow("Ninguém com esse nome ou telefone", "Marta Doces", "Bruno Lima", "escreveram no WhatsApp")
        activity.click("Paulo Entregas")
        settle()
        activity.shows("É um passageiro que já tenho")
        activity.semBusca()
    }

    /** A ficha abriu por cima da página: a busca da aba não está mais na tela. */
    private fun ShellTestActivity.semBusca() = assertNull(findTextFieldOrNull("Procurar nome ou telefone"))

    @Test
    fun `the back button of the phone leaves the page and not the app`() {
        semearSemCadastro()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.click("Pessoas sem cadastro")
        settle()
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        activity.shows("TODOS, DO MAIS RECENTE", "2 escreveram no WhatsApp")
        assertFalse(activity.isFinishing)
    }

    @Test
    fun `a driver of the base is never a person without registration`() {
        semearSemCadastro()
        runBlocking {
            db.rides().saveDrivers(
                listOf(
                    DriverEntity("d-paulo", "Paulo", "34900000077", "AWAY", null, now, archived = false),
                    DriverEntity("d-marta", "Marta", "", "AWAY", null, now, archived = false),
                ),
            )
            db.passengers().setDetectedPhone("wa:" + "a".repeat(64), "5534900000077")
            // Salva na agenda, chega sem número: "Marta Moto" é a motoqueira; "Marta Doces" continua sendo outra pessoa.
            db.dao().saveMessagingBinding(MessagingBindingEntity("wa:" + "d".repeat(64), "Marta Moto", null, paused = false, lastSeenAt = now))
        }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PASSAGEIROS)))
        activity.shows("Pessoas sem cadastro", "1 escreveu no WhatsApp")
        activity.click("Pessoas sem cadastro")
        settle()
        activity.shows("Marta Doces")
        activity.doesNotShow("Paulo Entregas", "Marta Moto")
    }
}
