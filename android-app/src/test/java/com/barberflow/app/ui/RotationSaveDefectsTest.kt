package com.barberflow.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.room.RoomDatabase
import com.barberflow.app.ERASE_COMPLETE_MESSAGE
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideEntity
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.screens.MISSING_CLIENT_EDIT_REFUSED_MESSAGE
import com.barberflow.app.screens.clientesNowEpochMs
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * Recriação real da Activity durante gravações em andamento (giro do celular).
 * Cada teste segura a gravação no meio de modo determinístico (sem Thread.sleep como sincronização e
 * sempre com prazo), recria a Activity, solta a gravação e confere efeito no banco, fechamento da folha,
 * aviso exibido uma única vez e bloqueio contra duplicação.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class RotationSaveDefectsTest : ShellHarness() {
    override val semAnimacao = true

    private val zone: ZoneId = ZoneId.systemDefault()
    private val fixedNow: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 17),
        LocalTime.of(21, 40),
        zone,
    ).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L

    private val chatAna = "wa:" + "a".repeat(64)
    private val genericDbError = "Não foi possível salvar. Seus dados anteriores foram preservados."

    @Volatile
    private var queryHook: ((String) -> Unit)? = null

    override fun buildTestDatabase(context: Context): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setQueryCallback(
                object : RoomDatabase.QueryCallback {
                    override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                        if (Looper.myLooper() != Looper.getMainLooper()) {
                            queryHook?.invoke(sqlQuery)
                        }
                    }
                },
                Executor { it.run() },
            )
            .build()

    @After
    fun resetHooks() {
        queryHook = null
        clientesNowEpochMs = System::currentTimeMillis
    }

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

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
    }

    private fun openContatos(): ShellTestActivity {
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.AJUSTES)))
        activity.shows("Quem o robô não atende")
        activity.click("Quem o robô não atende")
        return activity
    }

    /** Espera o banco refletir a gravação sem avançar o relógio virtual (evita estourar o timer de 4s do aviso). */
    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!ok(value) && System.nanoTime() < deadline) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(15))
            value = runBlocking { read() }
        }
        return value
    }

    /** Prazo de relógio de parede, executando só o que a tela já tem na fila: o relógio virtual não anda. */
    private fun esperaSemAndarRelogio(pronto: suspend () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (runBlocking { withTimeoutOrNull(1_000) { pronto() } } == true) return true
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(15))
        }
        return false
    }

    private fun awaitCondition(maxVirtualMs: Long = 3_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        var settled = 0
        while (!predicate() && System.nanoTime() < deadline) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(15))
            shadowOf(Looper.getMainLooper()).idle()
            if (settled * 300L < maxVirtualMs) {
                settle()
                settled++
            }
        }
        return predicate()
    }

    private fun countExactText(activity: ShellTestActivity, text: String): Int =
        roots(activity).sumOf { root ->
            root.walk().count { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
        }

    /** Procura por EditableText, e não por SetText: o campo somente leitura não oferece a ação SetText. */
    private fun ShellTestActivity.findTextField(label: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.EditableText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = findTextField(label)
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou o texto '$value'"
        }
        settle()
    }

    private fun ShellTestActivity.editableText(label: String): String =
        findTextField(label).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun ShellTestActivity.findButtonOrNull(label: String): SemanticsNode? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.isButtonDisabled(label: String): Boolean =
        requireNotNull(findButtonOrNull(label)) { "nenhum botão '$label' na tela; tem: ${texts(this)}" }
            .config.contains(SemanticsProperties.Disabled)

    /** Arma um bloqueio único numa consulta SQL de background até a recriação da Activity soltar. */
    private fun armSqlHold(sqlSubstring: String): Pair<CountDownLatch, CountDownLatch> {
        val armed = AtomicBoolean(true)
        val gravando = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        queryHook = { sql ->
            if (sql.contains(sqlSubstring) && armed.compareAndSet(true, false)) {
                gravando.countDown()
                soltar.segura()
            }
        }
        return gravando to soltar
    }

    private fun seedAnaRide(
        groupKey: String = "ord-ana-1",
        status: RideStatus = RideStatus.WAITING,
        priceCents: Long? = 1_000L,
        enqueueConfirmation: Boolean = false,
    ): RideEntity = runBlocking {
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        db.base().saveSettings(BaseSettings(name = "Mototáxi Central", city = "Monte Carmelo, MG").toEntity(nextRideNumber = 15))
        db.base().savePlaces(
            listOf(
                PlaceEntity("p-centro", "Centro", 1_000L, archived = false),
                PlaceEntity("p-rodo", "Rodoviária", 1_200L, archived = false),
            ),
        )
        db.rides().saveDrivers(
            listOf(
                Driver(
                    id = "joao",
                    name = "João",
                    phone = "(34) 90000-0901",
                    state = DriverState.AT_BASE,
                    place = 1,
                    since = twoMinutesBeforeNow,
                ).toEntity(),
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana",
                name = "Ana Paula",
                phone = "34900000000",
                nameConfirmed = true,
                lgpdNoticeShownAt = fixedNow - 600_000L,
                createdAt = fixedNow - 600_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAna,
                displayLabel = "Ana Paula",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = twoMinutesBeforeNow,
            ),
        )
        val ride = Ride(
            id = "ride-ana-1",
            number = 14,
            kind = RideKind.PASSENGER,
            status = status,
            groupKey = groupKey,
            passengerId = "cli-ana",
            conversationId = chatAna,
            passengerName = "Ana Paula",
            passengerPhone = "(34) 90000-0000",
            pickup = "Rua das Flores, 120, Centro",
            dropoff = if (status == RideStatus.QUOTE) "Fazenda Boa Vista" else "Rodoviária",
            priceCents = priceCents,
            createdAt = twoMinutesBeforeNow,
        ).toEntity(bikeIndex = 0)
        db.rides().insert(listOf(ride))
        if (enqueueConfirmation) {
            db.dao().enqueue(
                OutboxEntity(
                    id = "out-confirm-$groupKey",
                    conversationId = chatAna,
                    body = "Corrida 14 anotada!",
                    deduplicationKey = "confirm:cli-ana|o:$groupKey",
                    state = "PENDING",
                ),
            )
        }
        ride
    }

    @Test
    fun `rotating while marking driver called on BaseTela finishes saving ON_ROAD and updates rotated screen`() {
        val created = seedAnaRide()
        val activity = launch(null)
        activity.shows("Ana Paula", "É a vez de João", "Já falei com ele")

        val (gravando, soltar) = armSqlHold("INTO `rides`")
        val rotated: ShellTestActivity
        try {
            activity.click("Já falei com ele")
            assertTrue("esperava a gravação de chamada entrar em execução", gravando.await(10, TimeUnit.SECONDS))
            rotated = recreateActivity()
        } finally {
            queryHook = null
            soltar.countDown()
        }

        val updated = awaitDb({ db.rides().ride(created.id) }) { it?.status == RideStatus.ON_ROAD.name }
        assertEquals(RideStatus.ON_ROAD.name, updated?.status)
        assertEquals("joao", updated?.driverId)
        val driver = runBlocking { db.rides().driver("joao") }
        assertEquals(DriverState.ON_ROAD.name, driver?.state)
        assertNull("motoqueiro na rua sai da fila da base", driver?.place)

        assertTrue(
            "tela recriada precisa mostrar João na rua com botão Voltou",
            awaitCondition {
                val on = texts(rotated)
                on.any { it == "NA RUA: 1" } && on.any { it == "Voltou" } && on.none { it == "Já falei com ele" }
            },
        )

        val duplicate = runBlocking {
            RideStore(db, now = { fixedNow }).act { QueueRules.called(it, created.id, "joao", fixedNow) }
        }
        assertEquals("o segundo toque não chama de novo", QueueResult.AlreadyDone, duplicate)
    }

    @Test
    fun `rotating while setting agreed price in CorridaTela finishes saving price moves ride to WAITING and keeps CorridaTela open`() {
        val created = seedAnaRide(status = RideStatus.QUOTE, priceCents = null)
        val activity = launch(null)
        activity.shows("Ana Paula", "Combinar valor")
        activity.click("Combinar valor")
        activity.shows("Corrida de Ana Paula", "Qual valor foi combinado?", "Salvar valor")
        activity.setText("Valor combinado (R$)", "15,00")

        val (gravando, soltar) = armSqlHold("INTO `rides`")
        val rotated: ShellTestActivity
        try {
            activity.click("Salvar valor")
            assertTrue("esperava a gravação do valor combinado entrar em execução", gravando.await(10, TimeUnit.SECONDS))
            rotated = recreateActivity()
        } finally {
            queryHook = null
            soltar.countDown()
        }

        val updated = awaitDb({ db.rides().ride(created.id) }) {
            it?.status == RideStatus.WAITING.name && it.priceCents == 1_500L
        }
        assertEquals(1_500L, updated?.priceCents)
        assertEquals(RideStatus.WAITING.name, updated?.status)

        assertTrue(
            "CorridaTela precisa continuar aberta com o valor salvo e Escolher motoqueiro",
            awaitCondition {
                val on = texts(rotated)
                on.any { it == "Corrida de Ana Paula" } &&
                    on.any { it == "R$ 15" } &&
                    on.any { it == "Escolher motoqueiro" } &&
                    on.none { it == "Qual valor foi combinado?" }
            },
        )
    }

    @Test
    fun `rotating while cancelling ride in CorridaTela saves CANCELLED and cancels pending confirmation outbox`() {
        val created = seedAnaRide(groupKey = "ord-ana-1", enqueueConfirmation = true)

        val activity = launch(null)
        activity.shows("Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Corrida de Ana Paula", "Cancelar a corrida")
        activity.click("Cancelar a corrida")
        activity.shows("Cancelar a corrida?", "Sim, cancelar")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))

        val (gravando, soltar) = armSqlHold("INTO `rides`")
        val rotated: ShellTestActivity
        try {
            activity.click("Sim, cancelar")
            assertTrue("esperava o cancelamento entrar em execução", gravando.await(10, TimeUnit.SECONDS))
            rotated = recreateActivity()
        } finally {
            queryHook = null
            soltar.countDown()
        }

        val cancelled = awaitDb({ db.rides().ride(created.id) }) { it?.status == RideStatus.CANCELLED.name }
        assertEquals(RideStatus.CANCELLED.name, cancelled?.status)
        assertEquals(
            "confirmação pendente na outbox precisa ter sido cancelada",
            "CANCELLED",
            runBlocking { db.dao().outboxMessages().single { it.id == "out-confirm-ord-ana-1" }.state },
        )

        assertTrue(
            "após cancelar no giro, a tela recriada volta para a Base sem a corrida cancelada",
            awaitCondition {
                val on = texts(rotated)
                on.none { it == "Cancelar a corrida" } &&
                    on.any { it.startsWith("Nenhuma corrida esperando.") }
            },
        )
    }

    @Test
    fun `rotating while saving new client closes sheet saves once blocks duplicate tap and shows notice once`() {
        val segurar = AtomicBoolean(false)
        val gravando = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        clientesNowEpochMs = {
            if (Looper.myLooper() != Looper.getMainLooper() && segurar.compareAndSet(true, false)) {
                gravando.countDown()
                soltar.segura()
            }
            fixedNow
        }
        try {
            runBlocking {
                db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
            }

            val activity = openContatos()
            activity.shows("Bruno Lima", "Novo passageiro")
            activity.click("Novo passageiro")
            activity.shows("Novo passageiro", "Nome", "Telefone", "Adicionar passageiro")

            activity.setText("Nome", "Ana Paula")
            activity.setText("Telefone", "34900000000")

            val rotated: ShellTestActivity
            try {
                segurar.set(true)
                activity.click("Adicionar passageiro")
                assertTrue("esperava a gravação do passageiro entrar em execução", gravando.await(10, TimeUnit.SECONDS))
                rotated = recreateActivity()
                assertTrue(
                    "Adicionar passageiro deve continuar desabilitado após o giro enquanto grava",
                    rotated.isButtonDisabled("Adicionar passageiro"),
                )
            } finally {
                soltar.countDown()
            }

            val clients = awaitDb({ db.dao().clients().first() }) { list -> list.any { it.name == "Ana Paula" } }
            assertEquals("passageiro novo não pode duplicar", 1, clients.count { it.name == "Ana Paula" })
            assertEquals("34900000000", clients.single { it.name == "Ana Paula" }.phone)

            assertTrue(
                "folha de passageiro precisa fechar sozinha após salvar e mostrar Passageiro salvo.",
                awaitCondition {
                    val on = texts(rotated)
                    on.none { it == "Adicionar passageiro" } && on.any { it == "Passageiro salvo." } && on.any { it == "Ana Paula" }
                },
            )
            assertEquals("Passageiro salvo. precisa aparecer uma única vez", 1, countExactText(rotated, "Passageiro salvo."))

            rotated.click("Passageiro salvo.")
            rotated.doesNotShow("Passageiro salvo.")
            val rotatedAgain = recreateActivity()
            rotatedAgain.shows("Ana Paula")
            rotatedAgain.doesNotShow("Passageiro salvo.", "Adicionar passageiro")
        } finally {
            soltar.countDown()
        }
    }

    /**
     * A gravação termina depois do giro e antes de a tela nova ler a lista: a pessoa da ficha já não existe quando a lista
     * chega, e a ação guardada no giro ficava para a próxima ficha aberta, de qualquer cliente, que se fechava sozinha.
     */
    @Test
    fun `linking a stranger to a client while rotating does not close the next client sheet`() {
        val estranho = "+55 34 90000-1203"
        val chatEstranho = "wa:" + "e".repeat(64)
        val segurar = AtomicBoolean(false)
        val gravando = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        val lendo = CountDownLatch(1)
        val soltarLeitura = CountDownLatch(1)
        clientesNowEpochMs = {
            if (Looper.myLooper() != Looper.getMainLooper() && segurar.compareAndSet(true, false)) {
                gravando.countDown()
                soltar.segura()
            }
            fixedNow
        }
        try {
            runBlocking {
                db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
                db.dao().saveMessagingBinding(
                    MessagingBindingEntity(
                        conversationId = chatEstranho,
                        displayLabel = estranho,
                        clientId = null,
                        paused = false,
                        lastSeenAt = twoMinutesBeforeNow,
                    ),
                )
            }

            val activity = openContatos()
            activity.shows("Pessoas sem cadastro", "Bruno Lima")
            activity.click("Pessoas sem cadastro")
            settle() // a pagina ignora o toque no primeiro meio segundo
            activity.shows(estranho)
            activity.click(estranho)
            activity.click("É um passageiro que já tenho")
            activity.click("Bruno Lima")
            segurar.set(true)
            activity.click("Confirmar")
            assertTrue("esperava o vínculo entrar em execução", gravando.await(10, TimeUnit.SECONDS))

            queryHook = { sql ->
                if (sql.contains("FROM messaging_bindings ORDER BY lastSeenAt")) {
                    lendo.countDown()
                    soltarLeitura.segura()
                }
            }
            val rotated = recreateActivity()
            assertTrue("a tela nova precisa estar esperando a lista", lendo.await(10, TimeUnit.SECONDS))
            soltar.countDown()
            val vinculo = awaitDb({ db.dao().messagingBinding(chatEstranho) }) { it?.clientId == "c-bruno" }
            assertEquals("girar não pode cancelar o vínculo", "c-bruno", vinculo?.clientId)
            soltarLeitura.countDown()

            assertTrue(
                "o aviso precisa aparecer na tela nova; tem: ${texts(rotated)}",
                awaitCondition { texts(rotated).any { it == "Ninguém sem cadastro" } && texts(rotated).any { it == "Passageiro da conversa atualizado." } },
            )
            rotated.clickByContentDescription("Voltar")
            rotated.shows("Bruno Lima")
            rotated.click("Bruno Lima")
            rotated.shows("ROBÔ PARA ESTA PESSOA")
            settle()
            rotated.shows("ROBÔ PARA ESTA PESSOA")
        } finally {
            soltar.countDown()
            soltarLeitura.countDown()
        }
    }

    /** Os dados já saíram do banco quando a tela gira: a dona precisa ver o resultado, e a base adotar o fuso do celular. */
    @Test
    fun `rotating while erasing all data still shows the result once and adopts the device timezone`() {
        val previousTimeZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            runBlocking {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
                db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
            }
            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.COPIA)))
            activity.shows("Apagar dados do aparelho")
            activity.click("Apagar dados do aparelho")
            activity.shows("Apagar dados deste aparelho?")

            val (apagando, soltar) = armSqlHold("VACUUM")
            val rotated: ShellTestActivity
            try {
                activity.click("Apagar dados")
                assertTrue("esperava a exclusão entrar em execução", apagando.await(10, TimeUnit.SECONDS))
                rotated = recreateActivity()
            } finally {
                // Celular lento: a exclusão ainda demora depois do giro, com a tela nova já viva.
                Thread { Thread.sleep(1_500); soltar.countDown() }.start()
            }
            // A exclusão leva tempo de verdade. O relógio da tela só anda depois dela: andando antes, o limite de awaitCondition
            // acabaria e a tela não redesenharia mais, mesmo com o resultado pronto.
            assertTrue("a exclusão precisa terminar depois do giro", esperaSemAndarRelogio { db.dao().settingsValue()?.timezone == "America/Manaus" })

            assertTrue(
                "o resultado da exclusão precisa aparecer na tela recriada; tem: ${texts(rotated)}",
                awaitCondition { texts(rotated).any { it == ERASE_COMPLETE_MESSAGE } },
            )
            assertEquals("aviso precisa aparecer uma única vez", 1, countExactText(rotated, ERASE_COMPLETE_MESSAGE))
            assertEquals("os passageiros saíram do banco", 0, runBlocking { db.dao().clients().first() }.size)
            assertEquals("America/Manaus", runBlocking { db.dao().settingsValue() }?.timezone)
        } finally {
            TimeZone.setDefault(previousTimeZone)
        }
    }

    /**
     * O Android fecha o app no meio de "Devolver ao robô", antes de gravar. Ao reabrir, a ficha não pode fechar como se tivesse
     * devolvido enquanto a lista de conversas ainda não chegou: o passageiro ficaria sem resposta e a dona acharia que resolveu.
     */
    @Test
    fun `app killed before returning a chat to the robot reopens the sheet still open and still waiting`() {
        val gravando = CountDownLatch(1)
        val morrer = CountDownLatch(1)
        val soltarLeitura = CountDownLatch(1)
        val umaVez = AtomicBoolean(true)
        clientesNowEpochMs = { fixedNow }
        try {
            runBlocking {
                db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
                db.dao().saveMessagingBinding(
                    MessagingBindingEntity(
                        conversationId = chatAna,
                        displayLabel = "Bruno Lima",
                        clientId = "c-bruno",
                        paused = false,
                        lastSeenAt = twoMinutesBeforeNow,
                        attentionReason = "HUMAN",
                        attentionAt = twoMinutesBeforeNow,
                    ),
                )
                db.dao().saveConversation(ConversationSessionEntity(chatAna, "c-bruno", "HANDOFF", twoMinutesBeforeNow, "ord-bruno"))
            }
            val activity = openContatos()
            activity.shows("Bruno Lima")
            activity.click("Bruno Lima")
            activity.shows("ROBÔ PARA ESTA PESSOA", "Devolver ao robô")

            queryHook = { sql ->
                if (sql.contains("FROM messaging_bindings WHERE conversationId=") && umaVez.compareAndSet(true, false)) {
                    gravando.countDown()
                    morrer.segura()
                    error("o app morreu antes de gravar")
                }
            }
            activity.click("Devolver ao robô")
            assertTrue("esperava a devolução entrar em execução", gravando.await(10, TimeUnit.SECONDS))

            val guardado = Bundle()
            val antigo = requireNotNull(controller)
            antigo.pause().stop().saveInstanceState(guardado)
            antigo.destroy()
            morrer.countDown()

            queryHook = { sql -> if (sql.contains("FROM conversation_sessions ORDER BY updatedAt")) soltarLeitura.segura() }
            ShellTestActivity.initial = null
            val novo = Robolectric.buildActivity(ShellTestActivity::class.java).setup(guardado)
            controller = novo
            settle()
            val reaberta = novo.get()
            reaberta.shows("ROBÔ PARA ESTA PESSOA")
            settle()
            reaberta.shows("ROBÔ PARA ESTA PESSOA")

            soltarLeitura.countDown()
            reaberta.shows("ROBÔ PARA ESTA PESSOA", "Devolver ao robô")
            reaberta.doesNotShow("Conversa devolvida ao robô.")
            assertEquals("nada foi gravado", "HANDOFF", runBlocking { db.dao().conversation(chatAna) }?.step)
        } finally {
            morrer.countDown()
            soltarLeitura.countDown()
        }
    }

    @Test
    fun `rotating during edit of deleted client with discarded sheet shows refusal once in host banner without claiming save`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
        }

        val activity = openContatos()
        activity.shows("Bruno Lima")
        activity.click("Bruno Lima")
        activity.shows("Editar")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Nome", "Bruno Novo")

        // Remove o passageiro direto no SQLite (sem notificar o Flow da tela atual):
        // na tela recriada, ClientesScreen descarta ClienteEditarSheet e a recusa vai ao aviso geral do host.
        db.openHelper.writableDatabase.execSQL("DELETE FROM clients WHERE id = 'c-bruno'")

        val (gravando, soltar) = armSqlHold("FROM clients WHERE id =")
        val rotated: ShellTestActivity
        try {
            activity.click("Salvar passageiro")
            assertTrue("esperava a gravação entrar na transação antes da recusa", gravando.await(10, TimeUnit.SECONDS))
            rotated = recreateActivity()
        } finally {
            queryHook = null
            soltar.countDown()
        }

        assertTrue(
            "recusa com folha descartada precisa aparecer no aviso geral",
            awaitCondition {
                val on = texts(rotated)
                on.none { it == "Editar passageiro" } && on.any { it == MISSING_CLIENT_EDIT_REFUSED_MESSAGE }
            },
        )
        assertTrue("nada pode ter sido salvo no banco", runBlocking { db.dao().clients().first() }.isEmpty())
        assertEquals("recusa precisa aparecer uma única vez", 1, countExactText(rotated, MISSING_CLIENT_EDIT_REFUSED_MESSAGE))
        rotated.doesNotShow("Passageiro salvo.", "Editar passageiro")

        repeat(15) { settle() }
        rotated.shows(MISSING_CLIENT_EDIT_REFUSED_MESSAGE)
        rotated.click(MISSING_CLIENT_EDIT_REFUSED_MESSAGE)
        rotated.doesNotShow(MISSING_CLIENT_EDIT_REFUSED_MESSAGE)
        val rotatedAgain = recreateActivity()
        rotatedAgain.doesNotShow(MISSING_CLIENT_EDIT_REFUSED_MESSAGE, "Passageiro salvo.")
    }

    @Test
    fun `rotating during database error with sheet alive preserves draft and shows error once inside sheet`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
        }
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER recusa_clients_update BEFORE UPDATE ON clients BEGIN SELECT RAISE(ABORT, 'falha'); END",
        )

        val activity = openContatos()
        activity.shows("Bruno Lima")
        activity.click("Bruno Lima")
        activity.shows("Editar")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Nome", "Bruno Novo")

        val (gravando, soltar) = armSqlHold("FROM clients WHERE id =")
        val rotated: ShellTestActivity
        try {
            activity.click("Salvar passageiro")
            assertTrue("esperava a gravação entrar na transação antes do erro", gravando.await(10, TimeUnit.SECONDS))
            rotated = recreateActivity()
        } finally {
            queryHook = null
            soltar.countDown()
        }

        assertTrue(
            "folha precisa continuar aberta e exibir o erro de banco dentro dela",
            awaitCondition {
                val on = texts(rotated)
                on.any { it == "Editar passageiro" } && on.any { it == genericDbError }
            },
        )
        assertEquals("banco precisa manter o nome anterior", "Bruno Lima", runBlocking { db.dao().client("c-bruno")?.name })
        assertEquals("o rascunho digitado na folha precisa ser preservado", "Bruno Novo", rotated.editableText("Nome"))
        assertEquals("erro não pode duplicar no aviso geral atrás da folha", 1, countExactText(rotated, genericDbError))
        rotated.doesNotShow("Passageiro salvo.")
    }

    @Test
    fun `client edit sheet fields stay read-only while saving and keep pending save intact across rotation`() {
        val segurar = AtomicBoolean(false)
        val gravando = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        clientesNowEpochMs = {
            if (Looper.myLooper() != Looper.getMainLooper() && segurar.compareAndSet(true, false)) {
                gravando.countDown()
                soltar.segura()
            }
            fixedNow
        }
        try {
            runBlocking {
                db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 90000-3344"))
            }

            val activity = openContatos()
            activity.shows("Bruno Lima", "Novo passageiro")
            activity.click("Novo passageiro")
            activity.shows("Novo passageiro", "Nome", "Telefone", "Adicionar passageiro")

            activity.setText("Nome", "Ana Paula")
            activity.setText("Telefone", "34900000000")

            val rotated: ShellTestActivity
            try {
                segurar.set(true)
                activity.click("Adicionar passageiro")
                assertTrue("esperava a gravação do passageiro entrar em execução", gravando.await(10, TimeUnit.SECONDS))

                // Enquanto grava (antes do giro), Nome e Telefone recusam texto e preservam o que foi enviado.
                assertFalse(
                    "campo Nome não pode aceitar texto enquanto grava",
                    activity.acceptsTyping("Nome", "Outro Nome"),
                )
                assertFalse(
                    "campo Telefone não pode aceitar texto enquanto grava",
                    activity.acceptsTyping("Telefone", "34900002222"),
                )
                settle()
                assertEquals("Ana Paula", activity.editableText("Nome"))
                assertEquals("34900000000", activity.editableText("Telefone"))

                // Após girar ainda gravando, os campos continuam somente leitura.
                rotated = recreateActivity()
                assertFalse(
                    "campo Nome deve continuar somente leitura após o giro enquanto grava",
                    rotated.acceptsTyping("Nome", "Outro Nome"),
                )
                assertFalse(
                    "campo Telefone deve continuar somente leitura após o giro enquanto grava",
                    rotated.acceptsTyping("Telefone", "34900002222"),
                )
                settle()
                assertEquals("Ana Paula", rotated.editableText("Nome"))
                assertEquals("34900000000", rotated.editableText("Telefone"))
            } finally {
                soltar.countDown()
            }

            val clients = awaitDb({ db.dao().clients().first() }) { list -> list.any { it.name == "Ana Paula" } }
            assertEquals("Ana Paula", clients.single { it.name == "Ana Paula" }.name)
            assertEquals("34900000000", clients.single { it.name == "Ana Paula" }.phone)
            assertTrue(
                "folha de passageiro precisa fechar sozinha após salvar",
                awaitCondition {
                    val on = texts(rotated)
                    on.none { it == "Adicionar passageiro" } && on.any { it == "Passageiro salvo." }
                },
            )
        } finally {
            soltar.countDown()
        }
    }

    /** Tenta digitar e diz se o campo aceitou: o somente leitura não oferece SetText (ou recusa). */
    private fun ShellTestActivity.acceptsTyping(label: String, value: String): Boolean =
        (findTextField(label).config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(value)) == true).also { settle() }
}
