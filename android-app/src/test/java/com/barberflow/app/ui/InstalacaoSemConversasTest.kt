package com.barberflow.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * T17 F3: a Instalação perde a linha Conversas e ganha o cartão que leva a Clientes. Aqui está o app inteiro (OperationalApp),
 * para provar o caminho de verdade: toque, navegação, tela de destino. Também guarda o que o painel apagado
 * (OperationalConversationsPanel) fazia e que continua valendo na tela Clientes. A Adega não tem as telas Hoje nem a
 * Orientação do Barber Flow: o pedido "abrir Clientes em Com você" fica coberto pelo estado de navegação.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class InstalacaoSemConversasTest : ShellHarness() {

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.abaEscolhida(): String? = roots(this).flatMap { it.walk().toList() }
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .flatMap { node -> node.walk().toList() }
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        .firstOrNull { it in barLabels }

    /** Dois toques no mesmo quadro, antes de a tela recompor. Pega o botão do diálogo de cima (o último na árvore). */
    private fun ShellTestActivity.tocarDuasVezes(rotulo: String) {
        val no = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum botão '$rotulo' na tela; tem: ${texts(this)}")
        val acao = no.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        acao.invoke()
        settle()
    }

    /** Carlos pediu atendimento (HANDOFF + HUMAN: Com você, "Pediu atendimento"); Diego é atendido normalmente pelo robô. */
    private fun semearUmaConversaQuePrecisaDeVoce() {
        val idEspera = "wa:" + "3".repeat(56) + "cafebabe"
        val idAtiva = "wa:" + "1".repeat(56) + "0314adc9"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Carlos Mendes", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveClient(ClientEntity("c2", "Diego Costa", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    idEspera, "Carlos Zap", "c1", paused = false, lastSeenAt = System.currentTimeMillis() - 60_000L, attentionReason = "HUMAN",
                ),
            )
            db.dao().saveConversation(ConversationSessionEntity(idEspera, "c1", "HANDOFF", System.currentTimeMillis() - 60_000L, "k-espera"))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(idAtiva, "Diego Zap", "c2", paused = false, lastSeenAt = System.currentTimeMillis() - 120_000L),
            )
        }
    }

    // ---- Instalação ---------------------------------------------------------------------------------------------------

    @Test
    fun `instalacao has no conversas row`() {
        runBlocking { db.dao().saveClient(ClientEntity("c1", "André Souza", "(34) 90000-2020")) }
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows("Para o robô funcionar", "ESTE APARELHO", "Funcionamento", "Cópia de segurança")
        val todos = texts(activity)
        assertTrue("as conversas ficam em Passageiros e em Ajustes; tem: $todos", todos.none { it.contains("Conversas") })
    }

    // ---- Com você: o pedido de abrir Clientes já no filtro ----------------------------------------------------------------

    @Test
    fun `com voce request opens passageiros with who is waiting on top`() {
        semearUmaConversaQuePrecisaDeVoce()
        val activity = launch(AppNavigationState().openClientesComVoce())
        activity.shows("ESPERANDO VOCÊ RESPONDER: 1", "WhatsApp de Carlos Mendes", "Já respondi", "Diego Costa")
        activity.doesNotShow("WhatsApp de Diego Costa")
        assertEquals("Passageiros", activity.abaEscolhida())
    }

    // ---- O que o painel Conversas fazia e continua valendo em Clientes ------------------------------------------------

    @Test
    fun `resolver in clientes with the device not activated goes to ativacao and does not loop back`() {
        // Era o teste "Ativar o aparelho do guia aberto pela Conversas vai à Ativação em vez de girar".
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        try {
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            settings.operationalEnabled = true
            settings.setListenerConnected(true)

            val activity = launchContatos()
            activity.shows("Falta ativar este aparelho na Instalação.", "Resolver")
            activity.click("Resolver")
            activity.shows("Ativação", "Código deste aparelho")
            activity.doesNotShow("Falta ativar este aparelho na Instalação.")
            activity.doesNotShow(*barLabels.toTypedArray())
        } finally {
            settings.setListenerConnected(false)
        }
    }

    @Test
    fun `clientes shows conferindo before the first activation read, reads off the main thread and refreshes on resume`() {
        // Era o teste "Conversas mostra Conferindo antes da primeira leitura e atualiza na hora ao voltar".
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val leituraComecou = CountDownLatch(1)
        val podeTerminar = CountDownLatch(1)
        val leituraNaThreadPrincipal = AtomicBoolean(false)
        var pastaDeChaves: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            pastaDeChaves = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val chaves = TestKeys(pastaDeChaves)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val token = chaves.issuer().issue(deviceId)
            val controlador = ActivationController(
                store = object : ActivationStore {
                    override fun read(): String? {
                        leituraNaThreadPrincipal.set(Looper.getMainLooper().thread == Thread.currentThread())
                        leituraComecou.countDown()
                        podeTerminar.await(5, TimeUnit.SECONDS)
                        return token
                    }

                    override fun write(value: String) = Unit
                    override fun clear() = Unit
                },
                verifier = chaves.verifier,
                deviceId = { deviceId },
            )
            ActivationRuntime.setForTest(controlador)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            val info = PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            }
            shadowOf(context.packageManager).installPackage(info)
            settings.operationalEnabled = true
            settings.paused = false
            settings.setListenerConnected(true)
            cadastrarLoja()

            val activity = launchContatos()
            assertTrue("a primeira leitura da ativação começa em segundo plano", leituraComecou.await(2, TimeUnit.SECONDS))
            assertFalse("a leitura da ativação não pode rodar na thread principal", leituraNaThreadPrincipal.get())

            // Enquanto a 1ª leitura não termina: estado neutro, sem piscar "falta ativar" nem "Robô ligado".
            activity.shows("Conferindo…")
            activity.doesNotShow("Falta ativar este aparelho na Instalação.", "Resolver", "Robô ligado", "Desligar o robô")
            val chaveEnquantoConfere = roots(activity).flatMap { it.walk().toList() }.first { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(ToggleableState.Off, chaveEnquantoConfere.config[SemanticsProperties.ToggleableState])
            assertTrue(chaveEnquantoConfere.config.contains(SemanticsProperties.Disabled))

            podeTerminar.countDown()
            activity.shows("Robô ligado")
            activity.doesNotShow("Conferindo…", "Falta ativar este aparelho na Instalação.")
            val chaveLigada = roots(activity).flatMap { it.walk().toList() }.first { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(ToggleableState.On, chaveLigada.config[SemanticsProperties.ToggleableState])
            assertFalse(chaveLigada.config.contains(SemanticsProperties.Disabled))

            // Ao voltar do segundo plano (RESUMED) relê na hora, sem esperar o ciclo de 1,5 s.
            controller!!.pause(); settle()
            settings.paused = true
            controller!!.resume(); settle()
            var tentativas = 0
            while (texts(activity).none { it.contains("Robô desligado para todos") } && tentativas++ < 20) {
                Thread.sleep(25)
                settle()
            }
            assertTrue(
                "ao voltar para RESUMED o estado do robô atualiza na hora; tem: ${texts(activity)}",
                texts(activity).any { it.contains("Robô desligado para todos") },
            )
        } finally {
            podeTerminar.countDown()
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            pastaDeChaves?.deleteRecursively()
        }
    }

    @Test
    fun `double tap on the confirmations of corrigir and bloquear in clientes acts once and does not crash`() {
        // Era o teste "toque duplo nos diálogos Trocar cliente, Separar e Bloquear não derruba". O trava-toque agora é o
        // `execute` do host (OperationalApp), que descarta a segunda gravação enquanto a primeira roda.
        val idChat = "wa:" + "7".repeat(56) + "aaaaaaaa"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Carlos Mendes", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveClient(ClientEntity("c2", "Diego Costa", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveMessagingBinding(MessagingBindingEntity(idChat, "Carlos Zap", "c1", paused = false, lastSeenAt = System.currentTimeMillis() - 60_000L))
        }
        val activity = launchContatos()
        activity.shows("Carlos Mendes", "Diego Costa")

        // 1) Toque duplo em "Confirmar" do É outro cliente.
        activity.click("Carlos Mendes")
        activity.shows("Aparece como")
        activity.click("Corrigir")
        activity.click("É outro passageiro")
        activity.shows("Diego Costa", "Confirmar")
        activity.click("Diego Costa")
        activity.tocarDuasVezes("Confirmar")
        val religada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.clientId == "c2" })
        assertEquals("c2", religada?.clientId)
        assertEquals("o passageiro antigo continua existindo", true, runBlocking { db.dao().client("c1") != null })

        // 2) Toque duplo em "Separar".
        var tentativas = 0
        while (texts(activity).any { it == "Corrigir conversa" } && tentativas++ < 40) { Thread.sleep(25); settle() }
        activity.click("Diego Costa")
        activity.shows("Aparece como")
        activity.click("Corrigir")
        activity.click("Separar de Diego Costa")
        activity.shows("Separar")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.tocarDuasVezes("Separar")
        val separada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.clientId == null })
        assertNull(separada?.clientId)
        assertFalse(separada?.blocked == true)

        // 3) Toque duplo em "Bloquear" (agora é alguém que não é cliente).
        tentativas = 0
        while (texts(activity).any { it == "Corrigir conversa" || it == "Separar" } && tentativas++ < 40) { Thread.sleep(25); settle() }
        activity.shows("Pessoas sem cadastro")
        activity.click("Pessoas sem cadastro")
        repeat(2) { settle() }
        activity.shows("Carlos Zap")
        activity.click("Carlos Zap")
        activity.shows("Bloquear")
        activity.click("Bloquear")
        activity.shows("Bloquear Carlos Zap?")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.tocarDuasVezes("Bloquear")
        val bloqueada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.blocked == true })
        assertTrue(bloqueada?.blocked == true)
    }
}
