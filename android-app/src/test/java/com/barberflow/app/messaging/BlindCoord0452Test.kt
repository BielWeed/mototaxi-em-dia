package com.barberflow.app.messaging

import com.barberflow.app.mototaxi.talk.RideCoordinator
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.mototaxiemdia.core.TalkStep
import android.content.Context
import android.content.SharedPreferences
import com.barberflow.app.AppStartup
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Mototáxi em Dia 0.4.52 (Frente 2 - blind-coord):
 * - `RobotWatchState.clearBlindWindowIfExpired(at: Long? = null)` lê `now()` dentro de `BLIND_LOCK`
 *   quando chamado sem horário explícito (mantendo compatibilidade com `Long` explícito).
 * - `RideCoordinator` junta complemento de busca na rajada (`ASK_DROPOFF`) e segue normalmente
 *   para o destino informado no balão seguinte.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlindCoord0452Test : OwnerNoticeHarness() {
    @get:org.junit.Rule
    val closedDatabase = ClosedDatabaseRule()

    private val minute = 60_000L
    private lateinit var settings: MessagingSettings
    private var t: Long = 0L
    private var localSeq = 0
    private var localOrderKeySeq = 0

    private val originalLicense = robotLicenseProvider
    private val originalWatchdogClock = RobotWatchdog.clock
    private val originalRebinder = AppStartup.listenerRebinder
    private val originalKeepAlive = KeepAlive.enabled
    private var holdListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val watchPrefs: SharedPreferences
        get() = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)

    @Before
    fun configure() {
        watchPrefs.edit().clear().commit()
        t = clock
        localSeq = 0
        localOrderKeySeq = 0
        settings = MessagingSettings(context, now = { t }).apply {
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        robotLicenseProvider = { true }
        KeepAlive.enabled = { false }
        AppStartup.listenerRebinder = { }
        RobotWatchdog.clock = { t }
    }

    @After
    fun restore() {
        holdListener?.let { watchPrefs.unregisterOnSharedPreferenceChangeListener(it) }
        holdListener = null
        robotLicenseProvider = originalLicense
        RobotWatchdog.clock = originalWatchdogClock
        AppStartup.listenerRebinder = originalRebinder
        KeepAlive.enabled = originalKeepAlive
        WhatsAppNotificationService.activeInstance = null
        settings.setListenerConnected(false)
        watchPrefs.edit().clear().commit()
    }

    private fun watch() = RobotWatchState(context, now = { t })

    private fun coordinator(): RideCoordinator = RideCoordinator(
        db = db,
        isBlocked = { false },
        newKey = { "bc052-ord-${++localOrderKeySeq}" },
    )

    private fun turn(body: String, eventId: String, now: Long = clock): InboundTurn = InboundTurn(
        eventId = eventId,
        conversationId = chat,
        clientId = "client",
        body = body,
        mediaKind = MediaKind.TEXT,
        now = now,
    )

    private suspend fun markSent(outboxId: String, now: Long = clock) {
        assertEquals(1, db.dao().claimOutbox(outboxId, now))
        db.dao().finishOutbox(outboxId, "SENT")
    }

    private suspend fun advanceToAskPickup(coord: RideCoordinator) {
        for (input in listOf("Oi", "1")) {
            val res = coord.process(turn(input, eventId = "bc052-${++localSeq}"), preservePendingPrompt = false)
            assertNotNull(res.reply)
        }
        val stored = requireNotNull(RoomTalkStore(db).load(chat))
        assertEquals(TalkStep.ASK_PICKUP, stored.state.step)
        stored.screenOutboxId?.let { markSent(it) }
    }

    @Test(timeout = 30_000)
    fun `clearBlindWindowIfExpired reads now inside BLIND_LOCK instead of before acquiring it`() {
        val t0 = clock
        var current = t0
        val nowCalls = AtomicInteger(0)
        val state = RobotWatchState(
            context,
            now = {
                nowCalls.incrementAndGet()
                current
            },
        )
        state.recordAlive(t0 - 10 * minute, force = true)
        assertTrue(state.connectHeartbeat(at = t0).opened)
        nowCalls.set(0)

        val enteredLock = CountDownLatch(1)
        val releaseLock = CountDownLatch(1)
        val holder = RobotWatchState(
            context,
            now = {
                enteredLock.countDown()
                releaseLock.await(5, TimeUnit.SECONDS)
                current
            },
        )
        val threadError = AtomicReference<Throwable?>(null)
        val holderThread = Thread {
            try {
                holder.recordAlive(force = true)
            } catch (error: Throwable) {
                threadError.compareAndSet(null, error)
            }
        }
        val finished = CountDownLatch(1)
        val cleared = AtomicBoolean(false)
        val callerThread = Thread {
            try {
                cleared.set(state.clearBlindWindowIfExpired())
            } catch (error: Throwable) {
                threadError.compareAndSet(null, error)
            } finally {
                finished.countDown()
            }
        }

        try {
            holderThread.start()
            assertTrue("a thread dona da trava deve entrar em BLIND_LOCK", enteredLock.await(5, TimeUnit.SECONDS))

            callerThread.start()
            assertFalse("clearBlindWindowIfExpired deve aguardar BLIND_LOCK", finished.await(150, TimeUnit.MILLISECONDS))
            assertEquals("now() só pode ser lido dentro de BLIND_LOCK", 0, nowCalls.get())

            // Enquanto BLIND_LOCK está ocupada, o relógio avança além de BLIND_ANSWER_LIMIT_MS (60 min).
            current = t0 + 61 * minute
        } finally {
            releaseLock.countDown()
        }

        holderThread.join(5_000)
        callerThread.join(5_000)
        assertNull(threadError.get())
        assertTrue("clearBlindWindowIfExpired deve concluir após liberação da trava", finished.await(5, TimeUnit.SECONDS))
        assertEquals(1, nowCalls.get())
        assertTrue("deve usar o horário lido após adquirir BLIND_LOCK e limpar a janela vencida", cleared.get())
        assertEquals(0L to 0L, state.activeBlindWindow(current))
    }

    @Test(timeout = 30_000)
    fun `watchdog clearBlindWindowIfExpired preserves window opened after pause release mid-round`() {
        val t0 = clock
        t = t0 - 20 * minute
        assertTrue(settings.claimOperationalReply(chat, t))
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 5 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        t = t0 + 6 * minute
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)

        val service = Robolectric.buildService(WhatsAppNotificationService::class.java).create().get()
        WhatsAppNotificationService.activeInstance = service
        assertTrue(WhatsAppNotificationService.isLiveListenerConnected())

        watch().nextTickAt = t0 + 30 * minute
        val released = BooleanArray(1)
        val windowAfterRelease = AtomicReference<Pair<Long, Long>?>(null)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "watchdog_next_tick_at" && !released[0]) {
                released[0] = true
                // 12 min à frente do currentTime (30 min) capturado fora da trava (> FUTURE_GENERATION_TOLERANCE_MS).
                t = t0 + 42 * minute
                assertTrue("a pausa venceu: a leitura de paused a libera", !settings.paused)
                assertTrue(watch().onListenerConnectedHeartbeat(at = t, openWindow = true))
                windowAfterRelease.set(watch().blindFrom to watch().blindUntil)
            }
        }
        holdListener = listener
        watchPrefs.registerOnSharedPreferenceChangeListener(listener)

        t = t0 + 30 * minute
        RobotWatchdog.run(context)

        assertTrue("a corrida foi reproduzida no meio da rodada do vigia", released[0])
        val expectedWindow = requireNotNull(windowAfterRelease.get())
        assertTrue("a nova janela nasce após o fim da pausa", expectedWindow.first >= t0 + 40 * minute)
        assertEquals(t0 + 42 * minute, expectedWindow.second)
        assertEquals(
            "clearBlindWindowIfExpired() não pode apagar janela nova com horário velho capturado fora da trava",
            expectedWindow,
            watch().blindFrom to watch().blindUntil,
        )
        assertEquals(expectedWindow, watch().activeBlindWindow(t0 + 42 * minute))
    }

    @Test(timeout = 30_000)
    fun `clearBlindWindowIfExpired keeps explicit Long compatibility`() {
        val t0 = clock
        val state = RobotWatchState(context, now = { t0 })
        state.recordAlive(t0 - 30 * minute, force = true)
        assertTrue(state.connectHeartbeat(at = t0).opened)

        assertFalse(state.clearBlindWindowIfExpired(t0 + 30 * minute))
        assertEquals(t0 - 30 * minute to t0, state.activeBlindWindow(t0 + 30 * minute))

        assertTrue(state.clearBlindWindowIfExpired(t0 + 61 * minute))
        assertEquals(0L to 0L, state.activeBlindWindow(t0 + 61 * minute))

        // Janela no futuro além de FUTURE_GENERATION_TOLERANCE_MS continua sendo limpa com Long explícito.
        val ahead = t0 + 120 * minute
        state.recordAlive(ahead - 30 * minute, force = true)
        assertTrue(state.connectHeartbeat(at = ahead).opened)
        assertTrue(state.clearBlindWindowIfExpired(t0))
        assertEquals(0L to 0L, state.activeBlindWindow(ahead + 10 * minute))
    }

    @Test(timeout = 30_000)
    fun `caca 32 - pickup address plus complement burst advances cleanly on dropoff`() = runBlocking<Unit> {
        val coord = coordinator()
        advanceToAskPickup(coord)

        val addr = coord.process(
            turn("Rua Goiás, 120, Centro", eventId = "bc052-${++localSeq}", now = clock),
            preservePendingPrompt = true,
        )
        assertNotNull(addr.reply)
        assertEquals(TalkStep.ASK_DROPOFF, RoomTalkStore(db).load(chat)?.state?.step)

        val complement = coord.process(
            turn("portão azul", eventId = "bc052-${++localSeq}", now = clock + 1_000L),
            preservePendingPrompt = true,
        )
        assertNull("complemento deve juntar ao endereço de busca sem avançar para o destino", complement.reply)
        assertEquals(addr.outboxId, complement.outboxId)
        assertEquals("Rua Goiás, 120, Centro, portão azul", RoomTalkStore(db).load(chat)?.state?.draft?.pickup)

        val dropoff = coord.process(
            turn("Rodoviária", eventId = "bc052-${++localSeq}", now = clock + 2_000L),
            preservePendingPrompt = true,
        )
        assertNotNull("destino não pode ser engolido no endereço após complemento", dropoff.reply)
        val afterDropoff = requireNotNull(RoomTalkStore(db).load(chat)).state
        assertEquals(TalkStep.REVIEW, afterDropoff.step)
        assertEquals("Rua Goiás, 120, Centro, portão azul", afterDropoff.draft.pickup)
        assertEquals("Rodoviária", afterDropoff.draft.dropoff)
    }
}
