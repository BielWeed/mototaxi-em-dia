package com.barberflow.app.messaging

import com.barberflow.app.mototaxi.data.toEntity
import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.mototaxi.data.RideEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId

/**
 * Base dos testes dos avisos ao dono (plano 18/12, "cliente quer falar com a loja" e "pedido novo"): banco de verdade
 * (Room), o motor da adega de verdade e o processador de verdade; só o WhatsApp e a bandeja de avisos são simulados.
 * Só nomes e telefones inventados.
 */
abstract class OwnerNoticeHarness {
    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val app: Application get() = context as Application
    protected val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    protected val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Quinta 17/12/2026 21:00 em São Paulo: a loja de exemplo está aberta.
    protected val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    protected val chat: String = "wa:" + "a".repeat(64)
    protected val otherChat: String = "wa:" + "b".repeat(64)

    protected lateinit var db: AppDatabase
    protected lateinit var bindings: ConversationBindings
    protected lateinit var fake: FakeMessagingAdapter
    protected var delivered = 0
    protected var eventSeq = 0

    /** Para o teste que precisa ver os comandos do banco. */
    protected open fun prepare(builder: RoomDatabase.Builder<AppDatabase>) = Unit

    private fun open(): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).also(::prepare).build()

    protected fun event(id: String, body: String, time: Long = clock, own: Boolean = false, mediaKind: MediaKind = MediaKind.TEXT) =
        OperationalEvent(
            eventKey = id, body = body, timestamp = time, own = own,
            media = mediaKind != MediaKind.TEXT, mediaKind = mediaKind,
        )

    protected fun batch(chatId: String, vararg events: OperationalEvent) =
        OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, "Contato", events.toList())

    protected fun processor(
        now: () -> Long = { clock },
        adapter: MessagingAdapter = fake,
        snapshotCurrent: suspend () -> Boolean = { true },
        sink: suspend (OwnerNotice) -> Unit = { notice ->
            delivered++
            OwnerNoticeDelivery.deliver(context, db, notice)
        },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { true },
        now = now,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = rideRoomEngine(),
        onOwnerNotice = sink,
    )

    /** Aviso "cliente quer falar com a loja" desta conversa, se estiver na bandeja. */
    protected fun storeRequestPosted(chatId: String = chat): Notification? =
        shadowOf(manager).getNotification(chatId, StoreRequestAlerts.NOTIFICATION_ID)

    protected fun orderPosted(tag: String): Notification? = shadowOf(manager).getNotification(tag, RideAlerts.NOTIFICATION_ID)

    protected fun Notification.title(): String = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    protected fun Notification.bigText(): String = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()

    protected fun receive(id: String = chat) =
        ReturnToRobotReceiver().onReceive(context, ReturnToRobotReceiver.intentFor(context, id))

    protected suspend fun allRides(): List<RideEntity> = db.rides().all()

    /**
     * Cliente já cadastrado e ligado à conversa, como o robô deixa depois do primeiro pedido (nome confirmado, 18+ e
     * aviso de dados já respondidos), para o roteiro ir direto ao assunto.
     */
    protected suspend fun registerLinkedClient(conversationId: String, clientId: String, name: String) {
        val registeredAt = clock - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = clientId, name = name, phone = "", source = "whatsapp", nameConfirmed = true, lgpdNoticeShownAt = registeredAt, createdAt = registeredAt,
            ),
        )
        bindings.observe(conversationId, name, clock)
        assertTrue(bindings.link(conversationId, clientId))
        assertTrue(bindings.resume(conversationId, 0))
    }

    // Relógio das falas de `say`: cada fala é 1 s depois da anterior, ENTRE chamadas também (duas chamadas seguidas na
    // mesma conversa nunca podem repetir a hora da última mensagem: o robô trata hora igual como edição e ignora).
    private var sayClock: Long = clock

    /** Telas que gravam, cancelam ou apagam: resposta em menos de 3 s não foi lida, e o robô mostra a tela de novo. */
    private val confirmationScreens = setOf("REVIEW", "CANCEL_CONFIRM", "ERASE_CONFIRM")

    /** Manda cada texto, um por vez, e confere que o robô respondeu a todos. */
    protected suspend fun say(chatId: String, vararg texts: String) {
        for (text in texts) {
            sayClock += if (db.dao().conversation(chatId)?.step in confirmationScreens) READING_TIME else 1_000L
            val at = sayClock
            assertEquals(SendResult.Sent, processor(now = { at }).process(batch(chatId, event("say-${++eventSeq}", text, time = at))))
        }
    }

    /** Quem o robô já conhece pede tudo numa mensagem; o próximo "1" grava a corrida. */
    protected val untilReview: Array<String> = arrayOf("Oi", "moto da rua Goiás 120 Centro para a Rodoviária")

    @Before
    fun setupOwnerNotices() = runBlocking<Unit> {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        context.deleteDatabase(DB_NAME)
        db = open()
        bindings = ConversationBindings(db, onLeftWaiting = { StoreRequestAlerts(context).ownerReturned(it) })
        fake = FakeMessagingAdapter()
        delivered = 0
        eventSeq = 0
        sayClock = clock
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ReturnToRobotReceiver.databaseProvider = { db }
        ReturnToRobotReceiver.background = { it.run() }
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedBase(db)
        registerLinkedClient(chat, "client", "Lucas Teste")
        registerLinkedClient(otherChat, "client2", "Marina Teste")
    }

    @After
    fun teardownOwnerNotices() {
        ReturnToRobotReceiver.resetForTest()
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private companion object {
        const val DB_NAME = "owner-notices-test.db"
        const val READING_TIME = 4_000L
    }
}
