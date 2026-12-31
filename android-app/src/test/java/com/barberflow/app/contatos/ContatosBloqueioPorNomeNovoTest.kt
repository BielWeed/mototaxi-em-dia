package com.barberflow.app.contatos

import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.messaging.rideRoomEngine
import com.barberflow.app.messaging.seedBase
import com.barberflow.app.messaging.testRide
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.isWaitingForStoreNow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * A dona bloqueou pelos contatos quem já conversa com o robô, e a conversa muda para o nome bloqueado: o que é só da Adega.
 * O pedido em aberto fica, o aviso "pediu atendimento" sai do celular e o cliente apagado (LGPD) não conta como cadastro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ContatosBloqueioPorNomeNovoTest {
    private lateinit var db: AppDatabase
    private val enviado = FakeMessagingAdapter()
    private val avisos = mutableListOf<OwnerNotice>()
    private val agora = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val chat = "wa:" + "a".repeat(64)
    private val numero = "+55 34 90000-1203"

    @Before fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedBase(db)
    }

    @After fun tearDown() = db.close()

    private suspend fun conversa(clientId: String?, rotulo: String = numero, atencao: String? = null) = db.dao().saveMessagingBinding(
        MessagingBindingEntity(
            conversationId = chat, displayLabel = rotulo, clientId = clientId, paused = false, lastSeenAt = agora - 5_000L,
            automationSince = agora - 10_000L, lastProcessedAt = agora - 5_000L, attentionReason = atencao,
            attentionAt = atencao?.let { agora - 5_000L },
        ),
    )

    private suspend fun marcadorDeJoao(clientId: String? = null): String {
        val id = preBlockId("contato-joao")
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, "João", clientId, paused = true, lastSeenAt = 0, blocked = true, pausedAt = 0),
        )
        return id
    }

    private suspend fun escreveComoJoao() = OperationalMessageProcessor(
        db, enviado, { true }, now = { agora }, conversationEngine = rideRoomEngine(), onOwnerNotice = { avisos += it },
    ).process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "João", listOf(OperationalEvent("e1", "Oi", agora, false))))

    @Test fun `robot client with a confirmed name and an open order is blocked, keeps the order and gets no reply`() = runBlocking {
        // O caso mais comum: a pessoa já respondeu o nome ao robô e já pediu.
        db.dao().saveClient(ClientEntity("c-robo", "João Pedro", "", source = "whatsapp", nameConfirmed = true, savedAddress = "Rua das Flores, 120"))
        db.rides().insert(listOf(testRide(id = "p-1", passengerId = "c-robo", status = "WAITING")))
        val antes = db.dao().client("c-robo")!!
        conversa("c-robo")
        val marcador = marcadorDeJoao()

        assertNull(escreveComoJoao())

        val depois = db.dao().messagingBinding(chat)!!
        assertTrue(depois.blocked)
        assertEquals("c-robo", depois.clientId)
        assertNull("o marcador é consumido", db.dao().messagingBinding(marcador))
        assertTrue("NENHUMA resposta sai", enviado.sent.isEmpty())
        assertTrue(db.dao().outboxMessages().isEmpty())
        assertEquals("o cadastro fica como estava", antes, db.dao().client("c-robo"))
        assertEquals("WAITING", db.rides().ride("p-1")?.status)
        assertEquals(1, db.clientesDao().orderRowCount("c-robo"))
    }

    @Test fun `a conversation waiting for the store takes its phone notice away when the new name blocks it`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-robo", "João Pedro", "", source = "whatsapp", nameConfirmed = true))
        conversa("c-robo", atencao = "HUMAN")
        db.dao().saveConversation(ConversationSessionEntity(chat, "c-robo", "HANDOFF", agora - 5_000L, "k"))
        assertTrue("premissa: esperando a base", isWaitingForStoreNow(db, chat))
        marcadorDeJoao()

        assertNull(escreveComoJoao())

        assertTrue(db.dao().messagingBinding(chat)!!.blocked)
        assertNull(db.dao().conversation(chat))
        assertEquals("o aviso do celular sai", listOf<OwnerNotice>(OwnerNotice.LeftWaiting(chat, resetThrottle = true)), avisos)
        assertTrue(enviado.sent.isEmpty())
    }

    @Test fun `a conversation of an erased client is not a registered customer and the new name still blocks it`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-diego", "Diego Costa", "(34) 90000-1203"))
        db.dao().saveClient(ClientEntity("c-joao", "João", "(34) 90004-0000"))
        conversa("c-diego")
        erasePassenger(db, "c-diego", agora - 30_000L, byOwner = true)
        conversa("c-diego")
        val deOutro = marcadorDeJoao(clientId = "c-joao")

        assertNull(escreveComoJoao())

        val depois = db.dao().messagingBinding(chat)!!
        assertTrue(depois.blocked)
        assertEquals("nunca passa ao passageiro do marcador", "c-diego", depois.clientId)
        assertNotNull("marcador de outro passageiro fica", db.dao().messagingBinding(deOutro))
        assertTrue(enviado.sent.isEmpty())
    }
}
