package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.mototaxiemdia.core.TalkStep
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * Silêncio em reações de ponta a ponta: notificação real -> parser de produção ->
 * processador -> motor do mototáxi. Áudio e foto SÃO respondidos ("ainda não consigo ouvir áudio");
 * reação e mensagem apagada nunca podem cair nesse caminho nem criar vínculo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReactionSilenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val fake = FakeMessagingAdapter()
    private val t0 = Instant.parse("2026-12-18T15:00:00Z").toEpochMilli()

    // Contatos inventados (nunca número real de passageiro: o repositório é público).
    private val shortcutA = "5534900000001@s.whatsapp.net"
    private val shortcutB = "5534900000002@s.whatsapp.net"
    private val shortcutC = "5534900000003@s.whatsapp.net"
    private val shortcutD = "5534900000004@s.whatsapp.net"

    private fun processor(at: Long) = OperationalMessageProcessor(
        db = db,
        adapter = fake,
        enabled = { true },
        now = { at },
        conversationEngine = rideRoomEngine(),
    )

    private fun lines(shortcut: String, body: String, at: Long) =
        WhatsAppTestNotifications.parse(context, WhatsAppTestNotifications.customer(body, at), shortcut = shortcut)

    private suspend fun session(batch: OperationalBatch) = RoomTalkStore(db).load(batch.identityHash)

    @Before fun setup() = runBlocking<Unit> {
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedBase(db)
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test fun `a reaction from a known client gets no reply and never counts as invalid input`() = runBlocking<Unit> {
        val hello = lines(shortcutA, "Oi, boa noite", t0)
        assertEquals(SendResult.Sent, processor(t0).process(hello))
        val before = requireNotNull(session(hello)).state
        val bindingBefore = requireNotNull(bindings.get(hello.identityHash))
        val sentBefore = fake.sent.size
        val outboxBefore = db.dao().outboxMessages().size
        assertTrue("a saudação foi enviada", sentBefore >= 1)

        val reactions = listOf(
            "Reagiu com 👍 a: \"Olá! Aqui é Mototáxi Central\"",
            "Reagiu com ❤️ à \"Olá! Aqui é Mototáxi Central\"",
            "Reacted 👍 to \"Olá! Aqui é Mototáxi Central\"",
            "Reaccionó con 😂 a «Olá! Aqui é Mototáxi Central»",
            "Reagiu com 👍 a uma foto",
            "Reagiu com ❤️ a uma mensagem de voz",
        )
        reactions.forEachIndexed { i, text ->
            val at = t0 + 1_000L * (i + 1)
            val batch = lines(shortcutA, text, at)
            val event = batch.events.single()
            assertEquals("o parser de produção marca '$text' como REACTION", MediaKind.REACTION, event.mediaKind)
            assertNull("reação não recebe resposta", processor(at).process(batch))
        }

        assertEquals("nenhuma mensagem nova saiu", sentBefore, fake.sent.size)
        assertEquals("nenhuma linha nova na fila", outboxBefore, db.dao().outboxMessages().size)
        val after = requireNotNull(session(hello)).state
        val bindingAfter = requireNotNull(bindings.get(hello.identityHash))
        assertEquals("reação não conta como erro na conversa", before.misses, after.misses)
        assertEquals("reação não soma no anti-laço", bindingBefore.invalidStreak, bindingAfter.invalidStreak)
        assertEquals(before.step, after.step)
    }

    @Test fun `a voice note in the same spot IS answered (control for the reaction test)`() = runBlocking<Unit> {
        val hello = lines(shortcutA, "Oi, boa noite", t0)
        assertEquals(SendResult.Sent, processor(t0).process(hello))
        val sentBefore = fake.sent.size

        val voice = lines(shortcutA, "🎤 Mensagem de voz", t0 + 1_000L)
        assertEquals(MediaKind.AUDIO, voice.events.single().mediaKind)
        assertEquals(SendResult.Sent, processor(t0 + 1_000L).process(voice))

        assertEquals("o áudio recebe uma resposta explicando que o robô não ouve áudio", sentBefore + 1, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("Ainda não consigo ouvir áudio"))
    }

    @Test fun `a human sentence that only starts like a reaction is still read as text`() = runBlocking<Unit> {
        val hello = lines(shortcutA, "Oi, boa noite", t0)
        assertEquals(SendResult.Sent, processor(t0).process(hello))
        val sentBefore = fake.sent.size

        // Palavra no lugar do emoji: nenhum dos dois filtros de reação pega.
        val sentence = lines(shortcutA, "Reagiu com raiva a gente, quero uma moto", t0 + 1_000L)
        val event = sentence.events.single()
        assertFalse("frase de gente não é mídia", event.media)
        assertEquals(MediaKind.TEXT, event.mediaKind)
        assertEquals(SendResult.Sent, processor(t0 + 1_000L).process(sentence))
        assertTrue("a frase foi lida como texto e respondida", fake.sent.size > sentBefore)
    }

    @Test fun `first contact that is only a reaction or a deleted message creates no binding while text or voice still do`() = runBlocking<Unit> {
        val reaction = lines(shortcutB, "Reagiu com 👍 a: \"Oi\"", t0)
        assertNull(processor(t0).process(reaction))
        assertNull("contato que só reagiu não ocupa vínculo", bindings.get(reaction.identityHash))

        val deleted = lines(shortcutB, "🚫 Mensagem apagada", t0 + 100L)
        assertNull(processor(t0 + 100L).process(deleted))
        assertNull("contato que só apagou mensagem não ocupa vínculo", bindings.get(deleted.identityHash))
        assertTrue(fake.sent.isEmpty())

        // Primeiro contato por TEXTO: vínculo e resposta.
        val text = lines(shortcutC, "Oi, boa noite", t0 + 200L)
        assertEquals(SendResult.Sent, processor(t0 + 200L).process(text))
        assertNotNull(bindings.get(text.identityHash))

        // Primeiro contato por VOZ: o robô responde e abre o menu, então o vínculo TEM que nascer.
        val voice = lines(shortcutD, "🎤 Mensagem de voz", t0 + 300L)
        assertEquals(MediaKind.AUDIO, voice.events.single().mediaKind)
        assertEquals("áudio de primeiro contato é respondido na base", SendResult.Sent, processor(t0 + 300L).process(voice))
        assertNotNull("o contato do áudio ganhou vínculo", bindings.get(voice.identityHash))
        assertEquals(TalkStep.MENU, requireNotNull(session(voice)).state.step)
        assertTrue(fake.sent.last().second.contains("Ainda não consigo ouvir áudio"))
    }

    private companion object {
        const val DB_NAME = "reaction-silence.db"
    }
}
