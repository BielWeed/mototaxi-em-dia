package com.barberflow.app.messaging

import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.barberflow.app.mototaxi.data.ANONYMIZED_CLIENT_NAME
import com.barberflow.app.mototaxi.data.ANONYMIZED_CONVERSATION_LABEL
import com.barberflow.app.mototaxi.data.EraseOutcome
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.mototaxi.talk.ProductionRideEngine
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EraseWhatsAppPostCommitAndBlindRaceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app: Application get() = context as Application
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private lateinit var db: AppDatabase

    private val minute = 60_000L
    private val baseClock = Instant.parse("2026-12-26T14:00:00Z").toEpochMilli()
    private var clock = baseClock

    private val chatAnaExclusive = "wa:" + "a".repeat(64)
    private val chatSharedOrder = "wa:" + "b".repeat(64)
    private val chatAnaOldOrder = "wa:" + "c".repeat(64)
    private val chatAnaEq = "wa:" + "d".repeat(64)
    private val chatBia = "wa:" + "e".repeat(64)

    private class RecordingAdapter : MessagingAdapter {
        val sent = mutableListOf<Pair<String, String>>()
        override suspend fun send(conversationId: String, body: String): SendResult {
            sent += conversationId to body
            return SendResult.Sent
        }
    }

    private fun settings() = MessagingSettings(context, now = { clock }).apply {
        setListenerConnected(true)
        operationalEnabled = true
        paused = false
    }

    private fun flushNotice() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BlindWindowNotice.POST_DELAY_MS))
    }

    private fun postedNoticeText(): String {
        val notification = shadowOf(manager).getNotification(BlindWindowNotice.NOTIFICATION_ID)
        assertNotNull("aviso de passageiros sem resposta deve estar ativo na bandeja", notification)
        return notification!!.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    }

    private fun sampleRide(
        id: String,
        rideNumber: Int,
        passengerId: String,
        conversationId: String,
        status: String = "DONE",
        groupKey: String = id,
    ) = testRide(
        id = id,
        number = rideNumber,
        passengerId = passengerId,
        status = status,
        createdAt = clock - 30 * minute,
        groupKey = groupKey,
        conversationId = conversationId,
    )

    private val originalBlindWindowBackground = BlindWindowNotice.background

    @Before
    fun setUp() {
        clock = baseClock
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(BlindWindowNotice.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        BlindWindowNotice(context).clear()
        BlindWindowNotice.background = { it.run() }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            db.base().saveSettings(BaseSettings(name = "base Teste").toEntity(nextRideNumber = 14))
        }
    }

    @After
    fun tearDown() {
        BlindWindowNotice(context).clear()
        BlindWindowNotice.background = originalBlindWindowBackground
        db.close()
    }

    @Test
    fun `whatsapp apagar commits and clears only exclusive blind window conversations post-commit`() = runBlocking {
        val blindFrom = clock - 120 * minute
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-bia", name = "Bia", phone = "11900010002", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedOrder,
                displayLabel = "Bia",
                clientId = "cli-bia",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-shared", 1, "cli-ana", chatSharedOrder)))
        db.rides().insert(listOf(sampleRide("ord-old", 2, "cli-ana", chatAnaOldOrder)))

        val notice = BlindWindowNotice(context)
        assertTrue(notice.record(blindFrom, chatAnaExclusive, "Ana"))
        assertTrue(notice.record(blindFrom, chatSharedOrder, "Bia"))
        assertTrue(notice.record(blindFrom, chatAnaOldOrder, "Ana Antiga"))
        flushNotice()
        assertTrue(postedNoticeText().contains("Ana"))
        assertTrue(postedNoticeText().contains("Bia"))

        val adapter = RecordingAdapter()
        val erasedCalls = mutableListOf<List<String>>()
        val sawInTransaction = AtomicBoolean(true)
        val sawProcessingMutexLocked = AtomicBoolean(false)
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = adapter,
            enabled = { true },
            now = { clock },
            settings = settings(),
            conversationEngine = ProductionRideEngine,
            onClientErasedConversations = { ids ->
                sawInTransaction.set(db.inTransaction())
                sawProcessingMutexLocked.set(DataMaintenanceLock.processingMutex.isLocked)
                erasedCalls += ids
                BlindWindowNotice(context).removeConversations(ids, now = clock)
            },
        )

        val askResult = processor.process(
            OperationalBatch(
                chatAnaExclusive,
                OperationalIdentitySource.SHORTCUT,
                "Ana",
                listOf(OperationalEvent("wa-er-1", "apagar", clock, own = false)),
            ),
        )
        assertEquals(SendResult.Sent, askResult)
        assertTrue("pedido de confirmação não pode apagar nem limpar aviso", erasedCalls.isEmpty())

        clock += 4_000L
        val confirmResult = processor.process(
            OperationalBatch(
                chatAnaExclusive,
                OperationalIdentitySource.SHORTCUT,
                "Ana",
                listOf(OperationalEvent("wa-er-2", "1", clock, own = false)),
            ),
        )
        assertEquals(SendResult.Sent, confirmResult)
        assertNotNull(db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, db.dao().client("cli-ana")?.name)
        assertEquals(1, erasedCalls.size)
        assertEquals(setOf(chatAnaExclusive, chatAnaOldOrder), erasedCalls.single().toSet())
        assertFalse("callback pós-commit deve rodar fora de db.withTransaction", sawInTransaction.get())
        assertTrue("callback pós-commit deve rodar sob processingMutex", sawProcessingMutexLocked.get())

        flushNotice()
        val updatedText = postedNoticeText()
        assertTrue("conversa compartilhada com Bia deve permanecer no aviso", updatedText.contains("Bia"))
        assertFalse("conversas exclusivas de Ana devem sair do aviso", updatedText.contains("Ana"))
    }

    @Test
    fun `whatsapp apagar rolled back by StaleBatchException does not clear blind window notice`() = runBlocking {
        val blindFrom = clock - 120 * minute
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        assertTrue(BlindWindowNotice(context).record(blindFrom, chatAnaExclusive, "Ana"))
        flushNotice()

        val stale = AtomicBoolean(false)
        val innerEngine = ProductionRideEngine
        val staleAfterEraseEngine = object : InboundConversationEngine by innerEngine {
            override fun open(
                db: AppDatabase,
                isBlocked: suspend (conversationId: String) -> Boolean,
            ): InboundConversationCoordinator {
                val delegate = innerEngine.open(db, isBlocked)
                return object : InboundConversationCoordinator {
                    override suspend fun process(
                        turn: InboundTurn,
                        preservePendingPrompt: Boolean,
                    ): InboundTurnResult {
                        val result = delegate.process(turn, preservePendingPrompt)
                        if (result.erasedExclusiveConversationIds.isNotEmpty()) {
                            stale.set(true)
                        }
                        return result
                    }
                }
            }
        }

        val adapter = RecordingAdapter()
        val erasedCalls = AtomicInteger(0)
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = adapter,
            enabled = { true },
            now = { clock },
            settings = settings(),
            snapshotCurrent = { !stale.get() },
            conversationEngine = staleAfterEraseEngine,
            onClientErasedConversations = {
                erasedCalls.incrementAndGet()
                BlindWindowNotice(context).removeConversations(it, now = clock)
            },
        )

        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("rb-er-1", "apagar", clock, own = false)),
                ),
            ),
        )

        clock += 4_000L
        val confirmResult = processor.process(
            OperationalBatch(
                chatAnaExclusive,
                OperationalIdentitySource.SHORTCUT,
                "Ana",
                listOf(OperationalEvent("rb-er-2", "1", clock, own = false)),
            ),
        )
        assertNull("StaleBatchException deve desfazer o lote", confirmResult)
        assertTrue("wrapper deve ter disparado staleness após erase", stale.get())
        assertNull("rollback deve manter o passageiro intacto", db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals("rollback não pode disparar limpeza de aviso", 0, erasedCalls.get())
        val rawEntries = context.getSharedPreferences(BlindWindowNotice.PREFS_FILE, Context.MODE_PRIVATE)
            .getString("entries", null)
            .orEmpty()
        assertTrue(
            "aviso de janela cega deve permanecer cifrado em repouso",
            rawEntries.startsWith(BlindWindowNotice.ENCRYPTED_PREFIX),
        )
        assertTrue(
            "aviso de janela cega deve preservar Ana após rollback",
            BlindWindowNotice(context).readEntries().any { it.second == "Ana" },
        )
    }

    @Test
    fun `erasePassenger handles missing client, shared session, and repeated call`() = runBlocking {
        val missing = erasePassenger(db, "nao-existe", clock, byOwner = false)
        assertFalse(missing.erased)
        assertTrue(missing.boundConversationIds.isEmpty())
        assertTrue(missing.exclusiveConversationIds.isEmpty())

        val chatSharedSession = "wa:" + "f".repeat(64)
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-bia", name = "Bia", phone = "11900010002", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedOrder,
                displayLabel = "Conversa",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-bia-shared", 10, "cli-bia", chatSharedOrder)))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedSession,
                displayLabel = "Conversa",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = chatSharedSession,
                clientId = "cli-bia",
                step = "MENU",
                updatedAt = clock,
                orderKey = "bia-key",
            ),
        )

        val first = erasePassenger(db, "cli-ana", clock, byOwner = false)
        assertTrue(first.erased)
        assertEquals(listOf(chatAnaExclusive), first.exclusiveConversationIds)
        assertEquals(setOf(chatAnaExclusive, chatSharedOrder, chatSharedSession), first.boundConversationIds.toSet())

        val second = erasePassenger(db, "cli-ana", clock + 1_000L, byOwner = false)
        assertEquals(EraseOutcome(erased = true), second)
        assertTrue("re-apagamento não deve devolver conversas vinculadas", second.boundConversationIds.isEmpty())
        assertTrue("re-apagamento não deve devolver conversas exclusivas", second.exclusiveConversationIds.isEmpty())
        assertEquals("re-apagamento não deve sobrescrever anonymizedAt", clock, db.dao().client("cli-ana")?.anonymizedAt)
        val tombstones = db.passengers().erasedClients().filter { it.clientId == "cli-ana" }
        assertEquals("re-apagamento não deve gravar novo registro em erased_clients", 1, tombstones.size)
        assertEquals("re-apagamento não deve alterar erasedAt", clock, tombstones.single().erasedAt)
    }

    @Test
    fun `erasePassenger byOwner and byClient isolate active other client in shared session both directions`() = runBlocking {
        val chatSharedSession = "wa:" + "f".repeat(64)
        val chatInverseSession = "wa:" + "1".repeat(64)
        val chatAnonOther = "wa:" + "2".repeat(64)
        val chatWaShared = "wa:" + "3".repeat(64)
        val chatWaInverse = "wa:" + "4".repeat(64)
        val chatWaAnonOther = "wa:" + "5".repeat(64)

        suspend fun seedSharedOutbox(prefix: String, chat: String, body: String) {
            db.dao().enqueue(OutboxEntity("$prefix-pend", chat, body, "k:$prefix-pend", state = "PENDING"))
            db.dao().enqueue(OutboxEntity("$prefix-unc", chat, body, "k:$prefix-unc", state = "UNCERTAIN"))
            db.dao().enqueue(OutboxEntity("$prefix-sent", chat, body, "k:$prefix-sent", state = "SENT"))
            db.dao().enqueue(OutboxEntity("$prefix-fail", chat, body, "k:$prefix-fail", state = "FAILED"))
            db.dao().enqueue(OutboxEntity("$prefix-canc", chat, body, "k:$prefix-canc", state = "CANCELLED"))
            db.dao().enqueue(OutboxEntity("$prefix-man", chat, body, "k:$prefix-man", state = "MANUAL_NOTIFY"))
        }

        suspend fun assertSharedOutboxUntouched(prefix: String, body: String) {
            assertEquals("PENDING", db.dao().outboxMessage("$prefix-pend")?.state)
            assertEquals(body, db.dao().outboxMessage("$prefix-pend")?.body)
            assertEquals("UNCERTAIN", db.dao().outboxMessage("$prefix-unc")?.state)
            assertEquals(body, db.dao().outboxMessage("$prefix-unc")?.body)
            assertEquals(body, db.dao().outboxMessage("$prefix-sent")?.body)
            assertEquals(body, db.dao().outboxMessage("$prefix-fail")?.body)
            assertEquals(body, db.dao().outboxMessage("$prefix-canc")?.body)
            assertEquals(body, db.dao().outboxMessage("$prefix-man")?.body)
        }

        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-bia", name = "Bia", phone = "11900010002", nameConfirmed = true))
        db.dao().saveClient(
            ClientEntity(
                id = "cli-bia-anon",
                name = ANONYMIZED_CLIENT_NAME,
                phone = "",
                nameConfirmed = false,
                anonymizedAt = clock - 1_000L,
            ),
        )

        // Direção 1 (binding = A, session = B ativo) + Direção 2 (binding = B ativo, session = A) + B já anonimizado
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedSession,
                displayLabel = "Bia Sessao",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900010002",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatSharedSession, "cli-bia", "MENU", clock, "k-s1"))
        db.menus().save(ConversationMenuEntity(chatSharedSession, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("own-s1", chatSharedSession, "Mensagem de Bia na sessao")

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatInverseSession,
                displayLabel = "Bia Vinculo",
                clientId = "cli-bia",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900010002",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatInverseSession, "cli-ana", "MENU", clock, "k-s2"))
        db.menus().save(ConversationMenuEntity(chatInverseSession, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("own-s2", chatInverseSession, "Mensagem de Bia no vinculo")

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnonOther,
                displayLabel = "Ana Com Anon",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900010001",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatAnonOther, "cli-bia-anon", "MENU", clock, "k-s3"))
        db.menus().save(ConversationMenuEntity(chatAnonOther, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("own-anon", chatAnonOther, "Mensagem antiga de Ana")

        assertTrue(erasePassenger(db, "cli-ana", clock, byOwner = true).erased)

        assertNotNull("sessão de Bia ativa deve sobreviver (binding=A, session=B)", db.dao().conversation(chatSharedSession))
        assertNotNull("menu de Bia ativa deve sobreviver (binding=A, session=B)", db.menus().get(chatSharedSession))
        val bindingS1 = requireNotNull(db.dao().messagingBinding(chatSharedSession))
        assertEquals("Bia Sessao", bindingS1.displayLabel)
        assertEquals("11900010002", bindingS1.detectedPhone)
        assertEquals("HUMAN", bindingS1.attentionReason)
        assertEquals(clock, bindingS1.attentionAt)
        assertSharedOutboxUntouched("own-s1", "Mensagem de Bia na sessao")

        assertNotNull("sessão em conversa com binding=B ativo deve sobreviver", db.dao().conversation(chatInverseSession))
        assertNotNull("menu em conversa com binding=B ativo deve sobreviver", db.menus().get(chatInverseSession))
        val bindingS2 = requireNotNull(db.dao().messagingBinding(chatInverseSession))
        assertEquals("Bia Vinculo", bindingS2.displayLabel)
        assertEquals("11900010002", bindingS2.detectedPhone)
        assertEquals("HUMAN", bindingS2.attentionReason)
        assertEquals(clock, bindingS2.attentionAt)
        assertSharedOutboxUntouched("own-s2", "Mensagem de Bia no vinculo")

        // Outro cliente já anonimizado não bloqueia a limpeza da conversa de Ana.
        assertNull(db.dao().conversation(chatAnonOther))
        assertNull(db.menus().get(chatAnonOther))
        val bindingAnon = requireNotNull(db.dao().messagingBinding(chatAnonOther))
        assertEquals(ANONYMIZED_CONVERSATION_LABEL, bindingAnon.displayLabel)
        assertNull(bindingAnon.detectedPhone)
        assertNull(bindingAnon.attentionReason)
        assertNull(bindingAnon.attentionAt)
        assertEquals("CANCELLED", db.dao().outboxMessage("own-anon-pend")?.state)
        assertEquals("", db.dao().outboxMessage("own-anon-pend")?.body)
        assertEquals("", db.dao().outboxMessage("own-anon-sent")?.body)

        // Repete os mesmos cenários pelo caminho do APAGAR via WhatsApp (byOwner = false).
        db.dao().saveClient(ClientEntity(id = "cli-cintia", name = "Cintia", phone = "11900000003", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-davi", name = "Davi", phone = "11900000004", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatWaShared,
                displayLabel = "Davi Sessao",
                clientId = "cli-cintia",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900000004",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatWaShared, "cli-davi", "MENU", clock, "k-w1"))
        db.menus().save(ConversationMenuEntity(chatWaShared, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("wa-s1", chatWaShared, "Mensagem de Davi na sessao")

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatWaInverse,
                displayLabel = "Davi Vinculo",
                clientId = "cli-davi",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900000004",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatWaInverse, "cli-cintia", "MENU", clock, "k-w2"))
        db.menus().save(ConversationMenuEntity(chatWaInverse, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("wa-s2", chatWaInverse, "Mensagem de Davi no vinculo")

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatWaAnonOther,
                displayLabel = "Cintia Com Anon",
                clientId = "cli-cintia",
                paused = false,
                lastSeenAt = clock,
                detectedPhone = "11900000003",
                attentionReason = "HUMAN",
                attentionAt = clock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chatWaAnonOther, "cli-bia-anon", "MENU", clock, "k-w3"))
        db.menus().save(ConversationMenuEntity(chatWaAnonOther, RoomTalkStore.KIND, "{}", clock))
        seedSharedOutbox("wa-anon", chatWaAnonOther, "Mensagem antiga de Cintia")

        assertTrue(erasePassenger(db, "cli-cintia", clock, byOwner = false).erased)

        assertNotNull(db.dao().conversation(chatWaShared))
        assertNotNull(db.menus().get(chatWaShared))
        assertEquals("Davi Sessao", db.dao().messagingBinding(chatWaShared)?.displayLabel)
        assertEquals("11900000004", db.dao().messagingBinding(chatWaShared)?.detectedPhone)
        assertSharedOutboxUntouched("wa-s1", "Mensagem de Davi na sessao")

        assertNotNull(db.dao().conversation(chatWaInverse))
        assertNotNull(db.menus().get(chatWaInverse))
        assertEquals("Davi Vinculo", db.dao().messagingBinding(chatWaInverse)?.displayLabel)
        assertEquals("11900000004", db.dao().messagingBinding(chatWaInverse)?.detectedPhone)
        assertSharedOutboxUntouched("wa-s2", "Mensagem de Davi no vinculo")

        assertNull(db.dao().conversation(chatWaAnonOther))
        assertNull(db.menus().get(chatWaAnonOther))
        assertEquals(ANONYMIZED_CONVERSATION_LABEL, db.dao().messagingBinding(chatWaAnonOther)?.displayLabel)
        assertNull(db.dao().messagingBinding(chatWaAnonOther)?.detectedPhone)
        assertEquals("PENDING", db.dao().outboxMessage("wa-anon-pend")?.state)
        assertEquals("", db.dao().outboxMessage("wa-anon-sent")?.body)
    }

    @Test
    fun `maybeCollectBlindOverdue keeps Conversa when unlinked binding is Conversa or blank without masking new chats`() = runBlocking {
        val blindFrom = clock - 120 * minute
        val blindUntil = clock - 5 * minute
        val overdueAt = clock - 70 * minute
        val chatUnlinkedLabel = "wa:" + "6".repeat(64)
        val chatUnlinkedBlank = "wa:" + "7".repeat(64)
        val chatNewUnlinked = "wa:" + "8".repeat(64)
        val chatActivePlaceholder = "wa:" + "9".repeat(64)

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatUnlinkedLabel,
                displayLabel = "Conversa",
                clientId = null,
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatUnlinkedBlank,
                displayLabel = "   ",
                clientId = null,
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-bia",
                name = "Bia Cadastro",
                phone = "11900010002",
                nameConfirmed = false,
                anonymizedAt = null,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatActivePlaceholder,
                displayLabel = "Conversa",
                clientId = "cli-bia",
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )

        val collected = mutableListOf<Pair<String, String>>()
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = settings(),
            conversationEngine = ProductionRideEngine,
            blindWindow = { _ -> blindFrom to blindUntil },
            onBlindOverdue = { conversationId, displayName, _ ->
                collected += conversationId to displayName
            },
        )

        processor.process(
            OperationalBatch(
                chatUnlinkedLabel,
                OperationalIdentitySource.SHORTCUT,
                "Ana Real",
                listOf(OperationalEvent("ov-u1", "oi", overdueAt, own = false)),
            ),
        )
        processor.process(
            OperationalBatch(
                chatUnlinkedBlank,
                OperationalIdentitySource.SHORTCUT,
                "Ana Real",
                listOf(OperationalEvent("ov-u2", "oi", overdueAt, own = false)),
            ),
        )
        processor.process(
            OperationalBatch(
                chatNewUnlinked,
                OperationalIdentitySource.SHORTCUT,
                "Carlos Novo",
                listOf(OperationalEvent("ov-new", "oi", overdueAt, own = false)),
            ),
        )
        processor.process(
            OperationalBatch(
                chatActivePlaceholder,
                OperationalIdentitySource.SHORTCUT,
                "Bia Zap",
                listOf(OperationalEvent("ov-act", "oi", overdueAt, own = false)),
            ),
        )

        assertEquals(
            listOf(
                chatUnlinkedLabel to "Conversa",
                chatUnlinkedBlank to "Conversa",
                chatNewUnlinked to "Carlos Novo",
                chatActivePlaceholder to "Bia Zap",
            ),
            collected,
        )
    }

    @Test
    fun `maybeCollectBlindOverdue skips pre-apagar snapshot for anonymized client including equal timestamp`() = runBlocking {
        val blindFrom = clock - 120 * minute
        val blindUntil = clock - 5 * minute
        val overdueAt = clock - 70 * minute

        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana",
                name = "Ana Real",
                phone = "11900010001",
                nameConfirmed = true,
                anonymizedAt = overdueAt + 10_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Conversa",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana-eq",
                name = "Ana Limite",
                phone = "11900000003",
                nameConfirmed = true,
                anonymizedAt = overdueAt,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaEq,
                displayLabel = "Conversa",
                clientId = "cli-ana-eq",
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-bia",
                name = "Bia Ativa",
                phone = "11900010002",
                nameConfirmed = true,
                anonymizedAt = null,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatBia,
                displayLabel = "Bia Ativa",
                clientId = "cli-bia",
                paused = false,
                lastSeenAt = overdueAt,
            ),
        )

        val collected = mutableListOf<Pair<String, String>>()
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = settings(),
            conversationEngine = ProductionRideEngine,
            blindWindow = { _ -> blindFrom to blindUntil },
            onBlindOverdue = { conversationId, displayName, _ ->
                collected += conversationId to displayName
            },
        )

        processor.process(
            OperationalBatch(
                chatAnaExclusive,
                OperationalIdentitySource.SHORTCUT,
                "Ana Real",
                listOf(OperationalEvent("ov-ana", "oi", overdueAt, own = false)),
            ),
        )
        processor.process(
            OperationalBatch(
                chatAnaEq,
                OperationalIdentitySource.SHORTCUT,
                "Ana Limite",
                listOf(OperationalEvent("ov-eq", "oi", overdueAt, own = false)),
            ),
        )
        processor.process(
            OperationalBatch(
                chatBia,
                OperationalIdentitySource.SHORTCUT,
                "Bia Ativa",
                listOf(OperationalEvent("ov-bia", "oi", overdueAt, own = false)),
            ),
        )

        assertEquals(
            "somente passageiro ativo deve ser coletado; snapshots <= anonymizedAt são ignorados",
            listOf(chatBia to "Bia Ativa"),
            collected,
        )
    }

    @Test
    fun `withProcessingLock serializes with withProcessingIfIdle without setting maintenance or firing hooks`() = runBlocking {
        val hookCalls = AtomicInteger(0)
        val hook: () -> Unit = { hookCalls.incrementAndGet() }
        DataMaintenanceLock.addMaintenanceHook(hook)
        try {
            val enteredLock = AtomicBoolean(false)
            val releaseLock = AtomicBoolean(false)
            val idleEnteredWhileHeld = AtomicBoolean(false)

            val ownerJob = async {
                DataMaintenanceLock.withProcessingLock {
                    enteredLock.set(true)
                    assertFalse(
                        "withProcessingLock não pode ligar isMaintenanceActive",
                        DataMaintenanceLock.isMaintenanceActive,
                    )
                    while (!releaseLock.get()) {
                        yield()
                    }
                    "dono-ok"
                }
            }
            while (!enteredLock.get()) {
                yield()
            }

            val idleJob = async {
                DataMaintenanceLock.withProcessingIfIdle {
                    if (!releaseLock.get()) idleEnteredWhileHeld.set(true)
                    "lote-ok"
                }
            }
            repeat(5) { yield() }
            assertFalse("withProcessingIfIdle não pode entrar enquanto withProcessingLock está ativo", idleEnteredWhileHeld.get())
            assertFalse(DataMaintenanceLock.isMaintenanceActive)

            releaseLock.set(true)
            assertEquals("dono-ok", ownerJob.await())
            assertEquals("lote-ok", idleJob.await())
            assertEquals("withProcessingLock não pode disparar hooks de manutenção", 0, hookCalls.get())
        } finally {
            DataMaintenanceLock.removeMaintenanceHook(hook)
        }
    }

    @Test
    fun `whatsapp apagar clears MessagingSettings warnings and diagnostic post-commit including shared chat by clientId`() = runBlocking {
        val ms = settings()
        val warningAna =
            "A resposta da corrida de Ana já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        val warningBia =
            "A resposta da corrida de Bia já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."

        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-bia", name = "Bia", phone = "11900010002", nameConfirmed = true))
        // Conversa compartilhada: binding = Ana, pedido histórico = Bia (logo chatSharedOrder NÃO entra em exclusiveConversationIds).
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedOrder,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-bia-shared", 1, "cli-bia", chatSharedOrder)))

        ms.recordDismissedConfirmationWarning(
            message = warningAna,
            atEpochMs = clock - 3_000L,
            clientId = "cli-ana",
            orderId = "ord-ana-1",
            conversationId = chatSharedOrder,
            orderNumber = 10,
        )
        ms.recordDismissedConfirmationWarning(
            message = warningBia,
            atEpochMs = clock - 2_000L,
            clientId = "cli-bia",
            orderId = "ord-bia-shared",
            conversationId = chatSharedOrder,
            orderNumber = 1,
        )
        ms.recordDismissedConfirmationWarning(message = warningAna, atEpochMs = clock - 1_000L)
        ms.diagnostic(warningAna, clientId = "cli-ana", conversationId = chatSharedOrder)

        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = ms,
            conversationEngine = ProductionRideEngine,
        )

        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatSharedOrder,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("ms-er-1", "apagar", clock, own = false)),
                ),
            ),
        )
        assertEquals(3, ms.dismissedConfirmationWarnings.size)
        assertEquals(warningAna, ms.lastDiagnostic)

        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatSharedOrder,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("ms-er-2", "1", clock, own = false)),
                ),
            ),
        )
        assertNotNull(db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals(
            listOf(
                DismissedConfirmationWarning(warningAna, clock - 2_000L),
                DismissedConfirmationWarning(warningBia, clock - 3_000L, "cli-bia", "ord-bia-shared", chatSharedOrder, 1),
            ),
            ms.dismissedConfirmationWarnings,
        )
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        assertEquals("Nenhum evento", ms.lastDiagnostic)
        assertFalse(prefs.contains("diagnostic_client_id"))
        assertFalse(prefs.contains("diagnostic_conversation_id"))
    }

    @Test
    fun `whatsapp apagar rolled back by StaleBatchException preserves MessagingSettings warnings and diagnostic`() = runBlocking {
        val ms = settings()
        val warningAna =
            "A resposta da corrida de Ana já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        ms.recordDismissedConfirmationWarning(
            message = warningAna,
            atEpochMs = clock - 1_000L,
            clientId = "cli-ana",
            orderId = "ord-ana-rb",
            conversationId = chatAnaExclusive,
            orderNumber = 7,
        )
        ms.diagnostic(warningAna, clientId = "cli-ana", conversationId = chatAnaExclusive)

        val stale = AtomicBoolean(false)
        val innerEngine = ProductionRideEngine
        val staleAfterEraseEngine = object : InboundConversationEngine by innerEngine {
            override fun open(
                db: AppDatabase,
                isBlocked: suspend (conversationId: String) -> Boolean,
            ): InboundConversationCoordinator {
                val delegate = innerEngine.open(db, isBlocked)
                return object : InboundConversationCoordinator {
                    override suspend fun process(
                        turn: InboundTurn,
                        preservePendingPrompt: Boolean,
                    ): InboundTurnResult {
                        val result = delegate.process(turn, preservePendingPrompt)
                        if (result.erasedClientId != null) {
                            stale.set(true)
                        }
                        return result
                    }
                }
            }
        }

        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = ms,
            snapshotCurrent = { !stale.get() },
            conversationEngine = staleAfterEraseEngine,
        )
        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("ms-rb-1", "apagar", clock, own = false)),
                ),
            ),
        )
        clock += 4_000L
        assertNull(
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("ms-rb-2", "1", clock, own = false)),
                ),
            ),
        )
        assertTrue(stale.get())
        assertNull(db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals(
            listOf(
                DismissedConfirmationWarning(warningAna, clock - 2_000L, "cli-ana", "ord-ana-rb", chatAnaExclusive, 7),
            ),
            ms.dismissedConfirmationWarnings,
        )
        assertEquals(warningAna, ms.lastDiagnostic)
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        assertEquals("cli-ana", prefs.getString("diagnostic_client_id", null))
        assertEquals(chatAnaExclusive, prefs.getString("diagnostic_conversation_id", null))
    }

    @Test
    fun `top-level recordUnsentConfirmationWarning warns anonymized client without name or client ids`() = runBlocking {
        val ms = settings()
        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana-anon",
                name = ANONYMIZED_CLIENT_NAME,
                phone = "",
                nameConfirmed = false,
                anonymizedAt = clock - 1_000L,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-open-anon", 9, "cli-ana-anon", chatAnaExclusive, status = "WAITING")))
        val row = OutboxEntity(
            id = "reply:anon-conf",
            conversationId = chatAnaExclusive,
            body = "Corrida 9 anotada!",
            deduplicationKey = "confirm:anon-conf|o:ord-open-anon",
            state = "CANCELLED",
        )
        db.dao().enqueue(row)

        recordUnsentConfirmationWarning(db, ms, "cli-ana-anon", listOf(row))

        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        val warning = ms.dismissedConfirmationWarnings.single()
        assertTrue(warning.message.contains(ANONYMIZED_CLIENT_NAME))
        assertTrue(warning.message.contains("não foi enviada"))
        assertNull(warning.clientId)
        assertNull(warning.conversationId)
        assertEquals("ord-open-anon", warning.orderId)
        assertEquals(9, warning.orderNumber)
        assertTrue(ms.lastDiagnostic.contains(ANONYMIZED_CLIENT_NAME))
        assertFalse(prefs.contains("diagnostic_client_id"))
        assertFalse(prefs.contains("diagnostic_conversation_id"))
        assertTrue(ms.isConfirmationWarningRecorded(row.id))
    }

    @Test
    fun `whatsapp apagar followed by DispatchGate Cancel never rewrites diagnostic with pre-erase name`() = runBlocking {
        seedBase(db)
        val ms = settings()
        val chatAna = chatAnaExclusive

        val setupProc = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = ms,
            conversationEngine = ProductionRideEngine,
        )
        RIDE_UNTIL_REVIEW.forEachIndexed { idx, body ->
            clock += 1_000L
            assertEquals(
                SendResult.Sent,
                setupProc.process(
                    OperationalBatch(
                        chatAna,
                        OperationalIdentitySource.SHORTCUT,
                        "Ana",
                        listOf(OperationalEvent("rev-setup-$idx", body, clock, own = false)),
                    ),
                ),
            )
        }
        assertEquals("REVIEW", db.dao().conversation(chatAna)?.step)
        // Confirma a corrida, encerra a corrida aberta (WhatsApp só libera "apagar" sem corrida aberta) e pede "apagar".
        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            setupProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("er-order-1", "1", clock, own = false)),
                ),
            ),
        )
        val anaClientId = requireNotNull(db.dao().messagingBinding(chatAna)?.clientId)
        val createdRide = db.rides().liveOf(anaClientId).single()
        assertTrue(RideStore(db, now = { clock }).act { QueueRules.cancel(it, createdRide.id, clock) } is QueueResult.Ok)
        clock += 1_000L
        assertEquals(
            SendResult.Sent,
            setupProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("er-ask-apagar", "apagar", clock, own = false)),
                ),
            ),
        )
        ms.diagnostic("Diagnóstico antigo de Ana", clientId = anaClientId, conversationId = chatAna)

        // Durante replyPacing da confirmação de APAGAR a dona pausa o robô, disparando DispatchGate.Cancel.
        val cancelProc = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { !ms.paused },
            now = { clock },
            settings = ms,
            replyPacing = ReplyPacing { ms.paused = true },
            conversationEngine = ProductionRideEngine,
        )
        clock += 4_000L
        val result = cancelProc.process(
            OperationalBatch(
                chatAna,
                OperationalIdentitySource.SHORTCUT,
                "Ana",
                listOf(OperationalEvent("er-gate-1", "1", clock, own = false)),
            ),
        )
        assertNull(result)
        assertNotNull(db.dao().client(anaClientId)?.anonymizedAt)
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        assertEquals("Nenhum evento", ms.lastDiagnostic)
        assertFalse(ms.lastDiagnostic.contains("Ana"))
        assertFalse(prefs.contains("diagnostic_client_id"))
        assertFalse(prefs.contains("diagnostic_conversation_id"))
        assertTrue(ms.dismissedConfirmationWarnings.none { it.message.contains("Ana") || it.clientId == anaClientId })
    }

    @Test
    fun `whatsapp apagar cancels RideAlerts for finished rides post-commit without touching other clients`() = runBlocking {
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveClient(ClientEntity(id = "cli-bia", name = "Bia", phone = "11900010002", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatSharedOrder,
                displayLabel = "Bia",
                clientId = "cli-bia",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-ana-done", 1, "cli-ana", chatAnaExclusive, status = "DONE")))
        db.rides().insert(listOf(sampleRide("ord-ana-cancelled", 2, "cli-ana", chatSharedOrder, status = "CANCELLED")))
        db.rides().insert(listOf(sampleRide("ord-bia-open", 3, "cli-bia", chatSharedOrder, status = "WAITING")))

        for (id in listOf("ord-ana-done", "ord-ana-cancelled", "ord-bia-open")) {
            val name = if (id.startsWith("ord-bia")) "Bia" else "Ana"
            assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, id, "Nova corrida de $name", "Rua Um, 10 para Rodoviária. R$ 15,00")))
            assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.CANCELLED, id, "$name cancelou", "Rua Um, 10 para Rodoviária. R$ 15,00")))
        }

        val erasedOrders = mutableListOf<List<String>>()
        val sawInTransaction = AtomicBoolean(true)
        val sawMutexLocked = AtomicBoolean(false)
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = settings(),
            conversationEngine = ProductionRideEngine,
            onClientErasedOrders = { ids ->
                sawInTransaction.set(db.inTransaction())
                sawMutexLocked.set(DataMaintenanceLock.processingMutex.isLocked)
                erasedOrders += ids
                RideAlerts.cancelForGroups(context, ids)
            },
        )

        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-er-1", "apagar", clock, own = false)),
                ),
            ),
        )
        assertTrue(erasedOrders.isEmpty())
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, "ord-ana-done"), RideAlerts.NOTIFICATION_ID))

        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-er-2", "1", clock, own = false)),
                ),
            ),
        )
        assertNotNull(db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals(1, erasedOrders.size)
        assertEquals(setOf("ord-ana-done", "ord-ana-cancelled"), erasedOrders.single().toSet())
        assertFalse("onClientErasedOrders deve rodar fora de db.withTransaction", sawInTransaction.get())
        assertTrue("onClientErasedOrders deve rodar sob processingMutex", sawMutexLocked.get())

        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, "ord-ana-done"), RideAlerts.NOTIFICATION_ID))
        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, "ord-ana-done"), RideAlerts.NOTIFICATION_ID))
        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, "ord-ana-cancelled"), RideAlerts.NOTIFICATION_ID))
        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, "ord-ana-cancelled"), RideAlerts.NOTIFICATION_ID))
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, "ord-bia-open"), RideAlerts.NOTIFICATION_ID))
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, "ord-bia-open"), RideAlerts.NOTIFICATION_ID))
    }

    @Test
    fun `whatsapp apagar rolled back by StaleBatchException preserves RideAlerts`() = runBlocking {
        db.dao().saveClient(ClientEntity(id = "cli-ana", name = "Ana", phone = "11900010001", nameConfirmed = true))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatAnaExclusive,
                displayLabel = "Ana",
                clientId = "cli-ana",
                paused = false,
                lastSeenAt = clock,
            ),
        )
        db.rides().insert(listOf(sampleRide("ord-ana-rb-done", 1, "cli-ana", chatAnaExclusive, status = "DONE")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, "ord-ana-rb-done", "Nova corrida de Ana", "Rua Um, 10 para Rodoviária. R$ 15,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.CANCELLED, "ord-ana-rb-done", "Ana cancelou", "Rua Um, 10 para Rodoviária. R$ 15,00")))

        val stale = AtomicBoolean(false)
        val innerEngine = ProductionRideEngine
        val staleAfterEraseEngine = object : InboundConversationEngine by innerEngine {
            override fun open(
                db: AppDatabase,
                isBlocked: suspend (conversationId: String) -> Boolean,
            ): InboundConversationCoordinator {
                val delegate = innerEngine.open(db, isBlocked)
                return object : InboundConversationCoordinator {
                    override suspend fun process(
                        turn: InboundTurn,
                        preservePendingPrompt: Boolean,
                    ): InboundTurnResult {
                        val result = delegate.process(turn, preservePendingPrompt)
                        if (result.erasedRideGroups.isNotEmpty()) {
                            stale.set(true)
                        }
                        return result
                    }
                }
            }
        }

        val erasedOrderCalls = AtomicInteger(0)
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = settings(),
            snapshotCurrent = { !stale.get() },
            conversationEngine = staleAfterEraseEngine,
            onClientErasedOrders = {
                erasedOrderCalls.incrementAndGet()
                RideAlerts.cancelForGroups(context, it)
            },
        )
        assertEquals(
            SendResult.Sent,
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-rb-1", "apagar", clock, own = false)),
                ),
            ),
        )
        clock += 4_000L
        assertNull(
            processor.process(
                OperationalBatch(
                    chatAnaExclusive,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-rb-2", "1", clock, own = false)),
                ),
            ),
        )
        assertTrue(stale.get())
        assertNull(db.dao().client("cli-ana")?.anonymizedAt)
        assertEquals(0, erasedOrderCalls.get())
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, "ord-ana-rb-done"), RideAlerts.NOTIFICATION_ID))
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, "ord-ana-rb-done"), RideAlerts.NOTIFICATION_ID))
    }

    @Test
    fun `whatsapp apagar after cancelling created ride cancels posted RideAlerts and reports erased groupKey`() = runBlocking {
        seedBase(db)
        val ms = settings()
        val chatAna = chatAnaExclusive
        val setupProc = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = ms,
            conversationEngine = ProductionRideEngine,
        )
        RIDE_UNTIL_REVIEW.forEachIndexed { idx, body ->
            clock += 1_000L
            assertEquals(
                SendResult.Sent,
                setupProc.process(
                    OperationalBatch(
                        chatAna,
                        OperationalIdentitySource.SHORTCUT,
                        "Ana",
                        listOf(OperationalEvent("oa-same-setup-$idx", body, clock, own = false)),
                    ),
                ),
            )
        }
        assertEquals("REVIEW", db.dao().conversation(chatAna)?.step)
        val anaClientId = requireNotNull(db.dao().messagingBinding(chatAna)?.clientId)
        val erasedOrders = mutableListOf<String>()
        val batchProc = OperationalMessageProcessor(
            db = db,
            adapter = RecordingAdapter(),
            enabled = { true },
            now = { clock },
            settings = ms,
            conversationEngine = ProductionRideEngine,
            onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
            onClientErasedOrders = { ids ->
                erasedOrders += ids
                RideAlerts.cancelForGroups(context, ids)
            },
        )
        // Sequência real: confirma corrida (posta RideAlerts), verifica bloqueio com corrida aberta, cancela pelo WhatsApp e apaga.
        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-1", "1", clock, own = false)),
                ),
            ),
        )
        val createdRide = db.rides().liveOf(anaClientId).single()
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, createdRide.groupKey), RideAlerts.NOTIFICATION_ID))
        clock += 1_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-open-apagar", "apagar", clock, own = false)),
                ),
            ),
        )
        assertNull(db.dao().client(anaClientId)?.anonymizedAt)
        assertTrue(erasedOrders.isEmpty())
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, createdRide.groupKey), RideAlerts.NOTIFICATION_ID))
        clock += 1_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-cancel-1", "cancelar", clock, own = false)),
                ),
            ),
        )
        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-cancel-2", "1", clock, own = false)),
                ),
            ),
        )
        assertNotNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, createdRide.groupKey), RideAlerts.NOTIFICATION_ID))
        clock += 1_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-2", "apagar", clock, own = false)),
                ),
            ),
        )
        clock += 4_000L
        assertEquals(
            SendResult.Sent,
            batchProc.process(
                OperationalBatch(
                    chatAna,
                    OperationalIdentitySource.SHORTCUT,
                    "Ana",
                    listOf(OperationalEvent("oa-same-3", "1", clock, own = false)),
                ),
            ),
        )
        assertNotNull(db.dao().client(anaClientId)?.anonymizedAt)
        assertEquals(listOf(createdRide.groupKey), erasedOrders)
        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.NEW, createdRide.groupKey), RideAlerts.NOTIFICATION_ID))
        assertNull(shadowOf(manager).getNotification(RideAlerts.tagFor(RideNoticeKind.CANCELLED, createdRide.groupKey), RideAlerts.NOTIFICATION_ID))
    }
}
