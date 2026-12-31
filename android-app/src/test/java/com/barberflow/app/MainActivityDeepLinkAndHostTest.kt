package com.barberflow.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.ui.FeedbackKind
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.theme.BarberTheme
import com.mototaxiemdia.core.BaseSettings
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

class DeepLinkHostTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(contentProvider)
        setContent { BarberTheme { content() } }
    }

    companion object {
        var contentProvider: (@Composable () -> Unit)? = null
    }
}

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class MainActivityDeepLinkAndHostTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<out ComponentActivity>? = null
    private var inMemoryDb: AppDatabase? = null

    @Before
    fun setUp() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)
            .edit().clear().putBoolean("completed", true).commit()
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idle()
        controller = null
        DeepLinkHostTestActivity.contentProvider = null
        inMemoryDb?.close()
        inMemoryDb = null
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
            inMemoryDb = it
        }

    private fun executionStateOf(activity: ComponentActivity): OperationalExecutionState =
        ViewModelProvider(
            activity,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    OperationalExecutionViewModel() as T
            },
        )[OperationalExecutionViewModel::class.java].state

    @Test(timeout = 30_000)
    fun `OperationalApp busy queue navigates to Updates when Tab PEDIDOS arrives before Updates`() {
        val db = openInMemoryDb()
        var openUpdatesRequest by mutableIntStateOf(0)
        var openTabRequest by mutableIntStateOf(0)
        var openTab by mutableStateOf<MainTab?>(null)

        val activity = launchHost {
            OperationalApp(
                db = db,
                openUpdatesRequest = openUpdatesRequest,
                openTabRequest = openTabRequest,
                openTab = openTab,
            )
        }
        activity.shows("Primeiros passos")

        val execState = executionStateOf(activity)
        execState.onBusyChange(true)
        settle()

        // 1º pedido: aba PEDIDOS; 2º pedido: Atualizações. Ao liberar busy, Atualizações precisa vencer.
        openTab = MainTab.BASE
        openTabRequest = 1
        Snapshot.sendApplyNotifications()
        settle()

        openUpdatesRequest = 2
        Snapshot.sendApplyNotifications()
        settle()

        activity.shows("Primeiros passos")
        activity.doesNotShow("Versão do app")

        execState.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        activity.shows("Atualizações", "Versão do app")
        activity.doesNotShow("Primeiros passos")
    }

    @Test(timeout = 30_000)
    fun `OperationalApp busy queue navigates to CLIENTES when Updates arrives before Tab CLIENTES`() {
        val db = openInMemoryDb()
        var openUpdatesRequest by mutableIntStateOf(0)
        var openTabRequest by mutableIntStateOf(0)
        var openTab by mutableStateOf<MainTab?>(null)

        val activity = launchHost {
            OperationalApp(
                db = db,
                openUpdatesRequest = openUpdatesRequest,
                openTabRequest = openTabRequest,
                openTab = openTab,
            )
        }
        activity.shows("Primeiros passos")

        val execState = executionStateOf(activity)
        execState.onBusyChange(true)
        settle()

        // 1º pedido: Atualizações; 2º pedido: aba CLIENTES. Ao liberar busy, Clientes precisa vencer.
        openUpdatesRequest = 1
        Snapshot.sendApplyNotifications()
        settle()

        openTab = MainTab.PASSAGEIROS
        openTabRequest = 2
        Snapshot.sendApplyNotifications()
        settle()

        activity.shows("Primeiros passos")
        activity.doesNotShow("Versão do app", "Nenhum passageiro cadastrado ainda.")

        execState.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        activity.shows("Nenhum passageiro cadastrado ainda.")
        activity.doesNotShow("Versão do app", "Primeiros passos")
    }

    @Test(timeout = 30_000)
    fun `OperationalApp preserves deferred error feedback arriving while notification waits for busy`() {
        val db = openInMemoryDb()
        var openUpdatesRequest by mutableIntStateOf(0)

        val activity = launchHost {
            OperationalApp(
                db = db,
                openUpdatesRequest = openUpdatesRequest,
            )
        }
        activity.shows("Primeiros passos")

        val execState = executionStateOf(activity)
        execState.onBusyChange(true)
        settle()

        openUpdatesRequest = 1
        Snapshot.sendApplyNotifications()
        settle()

        val errorMsg = "Falha simulada durante gravação"
        execState.deliverFeedback(originTelaId = Any(), message = errorMsg, kind = FeedbackKind.ERROR)
        Snapshot.sendApplyNotifications()
        settle()

        execState.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        activity.shows("Atualizações", "Versão do app", errorMsg)
    }

    @Test(timeout = 30_000)
    fun `MainActivity back-to-back onNewIntent preserves arrival order in both directions and across state save`() {
        val started = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = started
        val activity = started.get()
        activity.shows("Primeiros passos")

        // Mesmo quadro (sem recomposição intermediária): Tab(PEDIDOS) seguido de Updates -> Updates vence.
        started.newIntent(MainActivity.openTabIntent(context, MainTab.BASE))
        started.newIntent(MainActivity.openUpdatesIntent(context))
        settle()
        activity.shows("Atualizações", "Versão do app")
        activity.doesNotShow("Primeiros passos")

        // Inverso no mesmo quadro: Updates seguido de Tab(CLIENTES) -> Clientes vence.
        started.newIntent(MainActivity.openUpdatesIntent(context))
        started.newIntent(MainActivity.openTabIntent(context, MainTab.PASSAGEIROS))
        settle()
        activity.shows("Nenhum passageiro cadastrado ainda.")
        activity.doesNotShow("Versão do app")

        // Após salvar e restaurar o estado, a sequência monotônica continua crescendo sem colisão.
        val savedState = Bundle()
        started.pause().stop().saveInstanceState(savedState).destroy()
        controller = null

        val recreatedController = Robolectric.buildActivity(MainActivity::class.java).setup(savedState)
        controller = recreatedController
        val recreated = recreatedController.get()
        recreated.shows("Nenhum passageiro cadastrado ainda.")

        recreatedController.newIntent(MainActivity.openTabIntent(context, MainTab.BASE))
        recreatedController.newIntent(MainActivity.openActivationIntent(context))
        settle()
        recreated.shows("Ativação", "Código deste aparelho")
        recreated.doesNotShow("Primeiros passos")
    }

    @Test(timeout = 30_000)
    fun `OpenRequestTrackerState orders same-frame monotonic seqs, independent frames, null tab fallback, and Saver round-trip`() {
        val sameFrameUpdatesWins = OpenRequestTrackerState().observe(
            openUpdatesRequest = 2,
            openActivationRequest = 0,
            openRoboGuiaRequest = 0,
            openBateriaRequest = 0,
            openTabRequest = 1,
        )
        assertEquals(
            Destination.InstalacaoItem(InstallItem.ATUALIZACOES),
            sameFrameUpdatesWins.latestPendingDestination(
                openUpdatesRequest = 2,
                handledOpenUpdatesRequest = 0,
                openActivationRequest = 0,
                handledOpenActivationRequest = 0,
                openRoboGuiaRequest = 0,
                handledOpenRoboGuiaRequest = 0,
                openBateriaRequest = 0,
                handledOpenBateriaRequest = 0,
                openTabRequest = 1,
                handledOpenTabRequest = 0,
                openTab = MainTab.BASE,
            ),
        )

        val afterTab = OpenRequestTrackerState().observe(0, 0, 0, 0, 1)
        val afterBateria = afterTab.observe(0, 0, 0, 1, 1)
        assertEquals(
            Destination.Bateria,
            afterBateria.latestPendingDestination(
                openUpdatesRequest = 0,
                handledOpenUpdatesRequest = 0,
                openActivationRequest = 0,
                handledOpenActivationRequest = 0,
                openRoboGuiaRequest = 0,
                handledOpenRoboGuiaRequest = 0,
                openBateriaRequest = 1,
                handledOpenBateriaRequest = 0,
                openTabRequest = 1,
                handledOpenTabRequest = 0,
                openTab = MainTab.PASSAGEIROS,
            ),
        )

        // Se o pedido mais recente é TAB com openTab == null, cai no próximo pedido pendente válido.
        val nullTabFallback = OpenRequestTrackerState().observe(1, 0, 0, 0, 2)
        assertEquals(
            Destination.InstalacaoItem(InstallItem.ATUALIZACOES),
            nullTabFallback.latestPendingDestination(
                openUpdatesRequest = 1,
                handledOpenUpdatesRequest = 0,
                openActivationRequest = 0,
                handledOpenActivationRequest = 0,
                openRoboGuiaRequest = 0,
                handledOpenRoboGuiaRequest = 0,
                openBateriaRequest = 0,
                handledOpenBateriaRequest = 0,
                openTabRequest = 2,
                handledOpenTabRequest = 0,
                openTab = null,
            ),
        )

        val encoded = afterBateria.encode()
        assertEquals(afterBateria, OpenRequestTrackerState.decode(encoded))
        assertEquals(OpenRequestTrackerState(), OpenRequestTrackerState.decode(null))
        assertEquals(OpenRequestTrackerState(), OpenRequestTrackerState.decode(intArrayOf(1, 2)))
    }

    @Test(timeout = 60_000)
    fun `16 oversized onNewIntents store only fixed SHA-256 hashes under 4 KB and still block u1 replay`() {
        val u1 = MainActivity.openUpdatesIntent(context)
            .setData(Uri.parse("mototaxiemdia://notif/u1-" + "u".repeat(32 * 1024)))
            .putExtra(MainActivity.EXTRA_DELIVERY_NONCE, "u1-" + "v".repeat(32 * 1024))
        assertEquals(0, u1.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        val started = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup()
        controller = started
        val activity = started.get()
        activity.shows("Atualizações", "Versão do app")
        assertFalse(MainActivity.wantsOpenUpdates(activity.intent))

        for (index in 2..17) {
            val oversized = MainActivity.openActivationIntent(context)
                .setData(Uri.parse("mototaxiemdia://notif/$index-" + "a".repeat(32 * 1024)))
                .putExtra(MainActivity.EXTRA_DELIVERY_NONCE, "$index-" + "b".repeat(32 * 1024))
            started.newIntent(oversized)
            settle()
        }
        activity.shows("Ativação", "Código deste aparelho")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        activity.shows("Para o robô funcionar")

        val savedState = Bundle()
        started.pause().stop().saveInstanceState(savedState).destroy()
        controller = null

        val savedLaunch = requireNotNull(savedState.getString("state_launch_notification_key"))
        val savedKeys = requireNotNull(savedState.getStringArrayList("state_consumed_notification_keys"))
        assertEquals(64, savedLaunch.length)
        assertTrue(savedLaunch.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(16, savedKeys.size)
        assertTrue(savedKeys.all { key -> key.length == 64 && key.all { c -> c in '0'..'9' || c in 'a'..'f' } })
        assertTrue(savedLaunch in savedKeys)
        assertFalse("não deve persistir chave crua legada", savedState.containsKey("state_consumed_nonces"))

        val notifOnlyBundle = Bundle().apply {
            putString("state_launch_notification_key", savedLaunch)
            putStringArrayList("state_consumed_notification_keys", savedKeys)
        }
        val notifOnlyBytes = parcelSize(notifOnlyBundle)
        assertTrue(
            "chaves de notificação salvas após 16 intents de 64 KB devem ficar < 4096 bytes, mas tiveram $notifOnlyBytes bytes",
            notifOnlyBytes < 4_096,
        )
        val totalSavedBytes = parcelSize(savedState)
        assertTrue(
            "Bundle total salvo após 16 intents de 64 KB deve ficar < 16384 bytes, mas teve $totalSavedBytes bytes",
            totalSavedBytes < 16_384,
        )

        val recreatedController = Robolectric.buildActivity(
            MainActivity::class.java,
            Intent(u1),
        ).setup(savedState)
        controller = recreatedController
        val recreated = recreatedController.get()

        recreated.shows("Para o robô funcionar")
        recreated.doesNotShow("Versão do app")
        assertFalse("extra reapresentado em u1 deve ser limpo", MainActivity.wantsOpenUpdates(recreated.intent))
        assertNull(recreated.intent.getStringExtra(MainActivity.EXTRA_DELIVERY_NONCE))
    }

    @Test(timeout = 30_000)
    fun `legacy state_consumed_nonces bundle is hashed on restore and still blocks replay`() {
        val legacyNonce = "legacy-uuid-0447"
        val replayIntent = MainActivity.openTabIntent(context, MainTab.PASSAGEIROS, Uri.parse("mototaxiemdia://pedido-loja/leg"))
            .putExtra(MainActivity.EXTRA_DELIVERY_NONCE, legacyNonce)
        val legacyState = Bundle().apply {
            putStringArrayList("state_consumed_nonces", arrayListOf(legacyNonce))
        }

        val recreatedController = Robolectric.buildActivity(
            MainActivity::class.java,
            replayIntent,
        ).setup(legacyState)
        controller = recreatedController
        val activity = recreatedController.get()

        activity.shows("Primeiros passos")
        activity.doesNotShow("Nenhum passageiro cadastrado ainda.")
        assertFalse(activity.intent.hasExtra(MainActivity.EXTRA_OPEN_TAB))
        assertNull(activity.intent.getStringExtra(MainActivity.EXTRA_DELIVERY_NONCE))

        val resaved = Bundle()
        recreatedController.pause().stop().saveInstanceState(resaved).destroy()
        controller = null
        assertFalse(resaved.containsKey("state_consumed_nonces"))
        val savedKeys = requireNotNull(resaved.getStringArrayList("state_consumed_notification_keys"))
        assertEquals(1, savedKeys.size)
        assertEquals(64, savedKeys[0].length)
        assertTrue(savedKeys[0].all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test(timeout = 30_000)
    fun `distinctSafeDatabaseFlow suppresses identical consecutive emissions and preserves real changes and errors`() = runBlocking {
        val maria = ClientEntity("c1", "Maria", "34900004567")
        val joao = ClientEntity("c2", "João", "34900004568")

        val emittedLists = distinctSafeDatabaseFlow(
            create = {
                flow {
                    emit(listOf(maria))
                    emit(listOf(maria.copy()))
                    emit(listOf(maria, joao))
                    emit(listOf(maria.copy(), joao.copy()))
                    emit(listOf(maria))
                }
            },
        ).toList()
        assertEquals(
            listOf(listOf(maria), listOf(maria, joao), listOf(maria)),
            emittedLists,
        )

        val settingsA = BotSettingsEntity(singleton = 1, paused = false, timezone = "America/Sao_Paulo")
        val settingsB = BotSettingsEntity(singleton = 1, paused = true, timezone = "America/Manaus")
        val emittedSettings = distinctSafeDatabaseFlow<BotSettingsEntity?>(
            create = {
                flow {
                    emit(null)
                    emit(null)
                    emit(settingsA)
                    emit(settingsA.copy())
                    emit(settingsB)
                    emit(null)
                    emit(null)
                }
            },
        ).toList()
        assertEquals(listOf(null, settingsA, settingsB, null), emittedSettings)

        val failures = AtomicInteger(0)
        val afterFailure = distinctSafeDatabaseFlow<List<ClientEntity>>(
            create = {
                flow {
                    emit(listOf(maria))
                    throw IllegalStateException("falha de leitura")
                }
            },
            onFailure = { failures.incrementAndGet() },
        ).toList()
        assertEquals(listOf(listOf(maria)), afterFailure)
        assertEquals(1, failures.get())

        var cancelled = false
        try {
            distinctSafeDatabaseFlow<List<ClientEntity>>(
                create = { flow { throw CancellationException("cancelado") } },
                onFailure = { failures.incrementAndGet() },
            ).toList()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException precisa ser relançada", cancelled)
        assertEquals(1, failures.get())
    }

    @Test(timeout = 30_000)
    fun `OperationalApp updates UI when real change arrives after duplicate emissions in root flows`() {
        val db = openInMemoryDb()
        val clientsFlow = MutableSharedFlow<List<ClientEntity>>(replay = 1, extraBufferCapacity = 4)
        val settingsFlow = MutableSharedFlow<BotSettingsEntity?>(replay = 1, extraBufferCapacity = 4)
        val flows = OperationalDataFlows(
            clients = { clientsFlow },
            messagingBindings = { db.dao().messagingBindings() },
            settings = { settingsFlow },
            conversations = { db.dao().conversations() },
        )
        val maria = ClientEntity("c1", "Maria Silva", "34900004567")
        val joao = ClientEntity("c2", "João Souza", "34900004568")
        assertTrue(clientsFlow.tryEmit(listOf(maria)))
        assertTrue(settingsFlow.tryEmit(BotSettingsEntity(singleton = 1, paused = true, timezone = "America/Sao_Paulo")))

        val activity = launchHost {
            OperationalApp(
                db = db,
                initialState = com.barberflow.app.ui.shell.AppNavigationState().navigate(Destination.Tab(MainTab.AJUSTES)),
                dataFlows = flows,
            )
        }
        // A lista que lê estes fluxos mora em Ajustes; a aba Passageiros lê o banco direto.
        activity.click("Quem o robô não atende")
        activity.shows("Maria Silva")

        assertTrue(clientsFlow.tryEmit(listOf(maria.copy())))
        val updatedSettings = BotSettingsEntity(singleton = 1, paused = false, timezone = "America/Sao_Paulo")
        assertTrue(settingsFlow.tryEmit(updatedSettings))
        assertTrue(settingsFlow.tryEmit(updatedSettings.copy()))
        assertTrue(clientsFlow.tryEmit(listOf(maria, joao)))
        settle()
        activity.shows("Maria Silva", "João Souza")
    }

    /** Cada aba guarda o que a pessoa fazia; só o aviso tocado (ou "esperando você responder") fecha o que estava por cima. */
    @Test(timeout = 30_000)
    fun `an alert that asks for a tab closes what was open over it, even when that tab was in the background`() {
        val db = openInMemoryDb()
        val agora = System.currentTimeMillis()
        runBlocking {
            db.base().saveSettings(BaseSettings(name = "Base Teste").toEntity(nextRideNumber = 1))
            db.rides().saveDrivers(listOf(DriverEntity("d-joao", "João", "", "AT_BASE", 1, agora, archived = false)))
            db.dao().saveMessagingBinding(MessagingBindingEntity("wa:vera", "Vera", null, paused = false, lastSeenAt = agora))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity("wa:nilo", "Nilo", null, paused = false, lastSeenAt = agora, attentionReason = "HUMAN", attentionAt = agora),
            )
            db.dao().saveConversation(ConversationSessionEntity("wa:nilo", "c-nilo", "HANDOFF", agora, "k"))
        }
        var openTabRequest by mutableIntStateOf(0)
        var openTab by mutableStateOf<MainTab?>(null)
        fun aviso(aba: MainTab) {
            openTab = aba
            openTabRequest += 1
            Snapshot.sendApplyNotifications()
            settle()
        }
        val activity = launchHost { OperationalApp(db = db, openTabRequest = openTabRequest, openTab = openTab) }
        val novaCorrida = "Para quem ligou ou veio até o ponto."
        activity.shows("+ Nova corrida")
        activity.click("+ Nova corrida")
        activity.shows(novaCorrida)

        aviso(MainTab.PASSAGEIROS)
        activity.shows("Procurar nome ou telefone", "Pessoas sem cadastro")
        activity.click("Pessoas sem cadastro")
        activity.shows("Vera")
        activity.doesNotShow("Procurar nome ou telefone")

        aviso(MainTab.BASE)
        activity.shows("1 pessoa esperando você responder")
        activity.doesNotShow(novaCorrida)

        activity.click("1 pessoa esperando você responder")
        activity.shows("Procurar nome ou telefone", "Nilo")
    }

    private fun parcelSize(bundle: Bundle): Int {
        val parcel = Parcel.obtain()
        return try {
            bundle.writeToParcel(parcel, 0)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    private fun launchHost(content: @Composable () -> Unit): DeepLinkHostTestActivity {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        DeepLinkHostTestActivity.contentProvider = content
        val started = Robolectric.buildActivity(DeepLinkHostTestActivity::class.java).setup()
        controller = started
        settle()
        return started.get()
    }

    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout() {
        val activity = controller?.get() ?: return
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        windows.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRoot(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun roots(activity: ComponentActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.rootSemanticsNode }
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun texts(activity: ComponentActivity): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun ComponentActivity.click(texto: String) {
        val botao = roots(this).flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }
        } ?: error("nenhum botão '$texto' na tela; tem: ${texts(this)}")
        check(botao.config[SemanticsActions.OnClick].action!!.invoke()) { "o botão '$texto' recusou o toque" }
        settle()
    }

    private fun ComponentActivity.shows(vararg expected: String) {
        var on = texts(this)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 400) {
            Thread.sleep(25)
            settle()
            on = texts(this)
        }
        for (text in expected) {
            assertTrue("esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
        }
    }

    private fun ComponentActivity.doesNotShow(vararg unexpected: String) {
        val on = texts(this)
        for (text in unexpected) {
            assertFalse("não esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
        }
    }
}
