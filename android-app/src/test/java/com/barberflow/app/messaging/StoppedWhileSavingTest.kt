package com.barberflow.app.messaging

import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O serviço encerrado (`onDestroy`) no meio de uma gravação. O Room devolve o cancelamento na hora e a transação grava depois,
 * sozinha. A pausa de 300 ms dentro do bloco garante essa ordem. Vindo do Barber (31/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoppedWhileSavingTest : OwnerNoticeHarness() {
    private val events = CopyOnWriteArrayList<String>()

    /** Cancela o serviço e segura o fio da transação, para o cancelamento chegar a quem chamou antes do COMMIT. */
    private fun CoroutineScope.stopAndHold() {
        cancel()
        Thread.sleep(300)
    }

    private fun attempt(block: suspend (CoroutineScope) -> Unit) = runBlocking {
        val service = CoroutineScope(Job() + Dispatchers.IO)
        service.launch {
            try {
                db.runCommittedTransaction<Unit>({ true }, { events += "pos-commit" }) {
                    try {
                        block(service)
                    } finally {
                        events += "fim do bloco"
                    }
                }
                events += "seguiu"
            } catch (_: CancellationException) {
                events += "cancelado"
            }
        }.join()
    }

    /** Entra na fila do banco atrás da transação que ficou solta. */
    private suspend fun waitLooseTransaction() = db.runCommittedTransaction<Unit>({ false }, {}) { }

    @Test(timeout = 60_000)
    fun `cancelado no meio do bloco grava e roda o pos-commit antes de voltar`() {
        attempt { service ->
            service.stopAndHold()
            db.dao().saveClient(ClientEntity("gravado", "Gravado", ""))
        }
        runBlocking { waitLooseTransaction() }
        assertNotNull(runBlocking { db.dao().client("gravado") })
        assertEquals(listOf("fim do bloco", "pos-commit", "cancelado"), events.toList())
    }

    @Test(timeout = 60_000)
    fun `cancelado e desfeito nao roda o pos-commit`() {
        attempt { service ->
            db.dao().saveClient(ClientEntity("desfeito", "Desfeito", ""))
            service.stopAndHold()
            awaitCancellation()
        }
        runBlocking { waitLooseTransaction() }
        assertNull(runBlocking { db.dao().client("desfeito") })
        assertTrue(events.toString(), "pos-commit" !in events)
    }

    private fun dispatcher(pauseGate: suspend (String) -> Boolean = { false }) =
        OutboxDispatcher(db, fake, pauseGate = pauseGate, now = { clock })

    private suspend fun stopWhileClaiming(vararg confirmations: String) {
        val service = CoroutineScope(Job() + Dispatchers.IO)
        var held = false
        val stopping = dispatcher(pauseGate = {
            if (!held) {
                held = db.inTransaction()
                service.stopAndHold()
            }
            false
        })
        service.launch { stopping.dispatch("main", confirmations.toList()) }.join()
        assertTrue("o encerramento precisa cair dentro da reivindicacao", held)
        waitLooseTransaction()
        assertEquals("nada saiu", 0, fake.sent.size)
    }

    private suspend fun assertQueuedAgain(id: String) {
        val row = db.dao().outboxMessage(id)
        assertEquals("$id volta para a fila", "PENDING", row?.state)
        assertEquals("$id nao gasta tentativa", 0, row?.attempts)
    }

    @Test(timeout = 60_000)
    fun `encerrado na reivindicacao devolve a resposta e ela sai uma vez quando o robo volta`() {
        runBlocking {
            db.dao().enqueue(OutboxEntity("main", chat, "Resposta", "reply:main"))
            stopWhileClaiming()
            assertQueuedAgain("main")
            assertEquals(SendResult.Sent, dispatcher().dispatch("main"))
            assertNull(dispatcher().dispatch("main"))
            assertEquals(1, fake.sent.size)
        }
    }

    @Test(timeout = 60_000)
    fun `encerrado na reivindicacao devolve tambem a confirmacao que ia junto`() {
        runBlocking {
            db.dao().enqueue(OutboxEntity("main", chat, "Resposta", "reply:main"))
            db.dao().enqueue(OutboxEntity("conf", chat, "Corrida anotada!", "confirm:k1|o:o1"))
            stopWhileClaiming("conf")
            assertQueuedAgain("main")
            assertQueuedAgain("conf")
            assertEquals(SendResult.Sent, dispatcher().dispatch("main", listOf("conf")))
            assertEquals(1, fake.sent.size)
        }
    }

    @Test(timeout = 60_000)
    fun `quem pede a atendente avisa a base mesmo com o servico encerrado no meio da gravacao`() {
        runBlocking {
            say(chat, "Oi")
            assertNull(storeRequestPosted())
            val at = clock + 600_000L
            val service = CoroutineScope(Job() + Dispatchers.IO)
            var held = false
            val processor = processor(now = { at }, snapshotCurrent = {
                if (!held && db.inTransaction() && isWaitingForStoreNow(db, chat)) {
                    held = true
                    service.stopAndHold()
                }
                true
            })
            service.launch { processor.process(batch(chat, event("ask", "atendente", at))) }.join()
            waitLooseTransaction()
            assertTrue("o encerramento precisa cair dentro da gravacao, depois do pedido", held)
            assertTrue("o pedido foi gravado", isWaitingForStoreNow(db, chat))
            assertNotNull("e a base precisa do aviso", storeRequestPosted())
        }
    }
}
