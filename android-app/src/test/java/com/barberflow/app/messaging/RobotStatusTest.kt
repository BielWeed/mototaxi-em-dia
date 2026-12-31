package com.barberflow.app.messaging

import com.barberflow.app.conversationDisplayName
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O robô só aparece "ligado" quando todo sinal está a favor (Foco 2 da revisão). */
class RobotStatusTest {
    private val ok = RobotStatus(licensed = true, notificationPermission = true, listenerConnected = true, operationalConsent = true, paused = false)

    @Test fun `active only when every signal agrees`() {
        assertTrue(ok.isActive)
    }

    @Test fun `any single signal against it makes the robot inactive`() {
        assertFalse(ok.copy(licensed = false).isActive)
        assertFalse(ok.copy(notificationPermission = false).isActive)
        assertFalse(ok.copy(listenerConnected = false).isActive)
        assertFalse(ok.copy(operationalConsent = false).isActive)
        assertFalse(ok.copy(paused = true).isActive)
        assertFalse(ok.copy(whatsappBusinessInstalled = false).isActive)
    }

    @Test fun `robot is inactive without WhatsApp Business across all 64 signal combinations`() {
        var active = 0
        for (mask in 0 until 64) {
            val status = RobotStatus(
                licensed = mask and 1 != 0,
                notificationPermission = mask and 2 != 0,
                listenerConnected = mask and 4 != 0,
                operationalConsent = mask and 8 != 0,
                paused = mask and 16 != 0,
                whatsappBusinessInstalled = mask and 32 != 0,
            )
            if (status.isActive) active++
        }
        assertEquals("só licença+permissão+serviço+consentimento+WhatsApp Business sem pausa liga", 1, active)
    }

    @Test fun `every combination other than all-good is inactive`() {
        var active = 0
        for (mask in 0 until 32) {
            val status = RobotStatus(mask and 1 != 0, mask and 2 != 0, mask and 4 != 0, mask and 8 != 0, mask and 16 != 0)
            if (status.isActive) active++
        }
        assertEquals("só licença+permissão+serviço+consentimento sem pausa liga", 1, active)
    }

    @Test fun `status counts separate needs-you from blocked and never alert on unlinked or blocked`() {
        fun binding(id: String, client: String?, paused: Boolean, blocked: Boolean = false, streak: Int = 0) =
            MessagingBindingEntity(id, "x", client, paused, 0, blocked = blocked, invalidStreak = streak)
        fun session(id: String, step: String) = ConversationSessionEntity(id, "c", step, 0, "k")
        val bindings = listOf(
            binding("a", null, paused = false),                      // livre (sem alerta)
            binding("b", "c1", paused = true),                       // você assumiu -> needsYou
            binding("c", "c2", paused = false),                      // HUMAN -> needsYou
            binding("d", "c3", paused = true, streak = 3),           // corta-loop -> needsYou
            binding("e", "c4", paused = false),                      // robô atendendo
            binding("f", "c5", paused = true, blocked = true),       // bloqueado (não conta em needsYou)
            binding("g", null, paused = true, blocked = true),       // bloqueado sem cliente
        )
        val sessions = listOf(session("c", "HUMAN"), session("e", "SERVICE"))
        assertEquals(ConversationStatusCounts(needsYou = 3, blocked = 2), conversationStatusCounts(bindings, sessions))
        // Compatibilidade com InstalacaoLogic: bloqueados não entram como sem vínculo nem pausados.
        assertEquals(1 to 3, conversationAttention(bindings, sessions))
    }

    @Test fun `display state and display name reflect user-facing labels without internal codes`() {
        val active = MessagingBindingEntity("wa:" + "a".repeat(64), "João do Zap", "c1", paused = false, lastSeenAt = 1)
        val tookOver = active.copy(paused = true)
        val loopPaused = active.copy(paused = true, invalidStreak = 3)
        val blocked = active.copy(blocked = true, paused = true)
        val humanSession = ConversationSessionEntity(active.conversationId, "c1", "HUMAN", 1, "k")

        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(active, null))
        assertEquals(ConversationDisplayState.OWNER_TOOK_OVER, conversationDisplayState(tookOver, null))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(loopPaused, null))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(active, humanSession))
        assertEquals(ConversationDisplayState.BLOCKED, conversationDisplayState(blocked, humanSession))

        val provisional = ClientEntity("c1", "João do Zap", "", source = "whatsapp", nameConfirmed = false)
        val confirmed = ClientEntity("c1", "João Silva", "", source = "whatsapp", nameConfirmed = true)
        assertEquals("João do Zap", conversationDisplayName(active, provisional))
        assertEquals("João Silva", conversationDisplayName(active, confirmed))
        assertFalse(conversationDisplayName(active, confirmed).contains("aaaaaaaa"))
    }

    @Test fun `no conversations means nothing needs attention and unlinked or blocked do not trigger alert`() {
        assertEquals(ConversationStatusCounts(0, 0), conversationStatusCounts(emptyList(), emptyList()))
        assertFalse(ok.needsAttention)
        assertFalse(ok.copy(awaitingLink = 3).needsAttention)
        assertFalse(ok.copy(blockedConversations = 5).needsAttention)
        assertTrue(ok.copy(pausedConversations = 1).needsAttention)
    }

    @Test fun `shared client puts both non-blocked conversations in needs-you while a blocked duplicate does not`() {
        val first = MessagingBindingEntity("wa:" + "1".repeat(64), "Carlos", "c1", paused = false, lastSeenAt = 200)
        val second = MessagingBindingEntity("wa:" + "2".repeat(64), "João", "c1", paused = true, lastSeenAt = 100)
        val bothNonBlocked = listOf(first, second)
        val shared = sharedClientIds(bothNonBlocked)

        assertEquals(setOf("c1"), shared)
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(first, null, shared))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(second, null, shared))
        assertEquals(ConversationStatusCounts(needsYou = 2, blocked = 0), conversationStatusCounts(bothNonBlocked, emptyList()))
        assertEquals(0 to 2, conversationAttention(bothNonBlocked, emptyList()))

        val blockedDuplicate = second.copy(blocked = true, paused = true)
        val oneBlockedOneActive = listOf(first, blockedDuplicate)
        val sharedWithBlocked = sharedClientIds(oneBlockedOneActive)

        assertTrue(sharedWithBlocked.isEmpty())
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(first, null, sharedWithBlocked))
        assertEquals(ConversationDisplayState.BLOCKED, conversationDisplayState(blockedDuplicate, null, sharedWithBlocked))
        assertEquals(ConversationStatusCounts(needsYou = 0, blocked = 1), conversationStatusCounts(oneBlockedOneActive, emptyList()))
        assertEquals(0 to 0, conversationAttention(oneBlockedOneActive, emptyList()))

        val unlinkedA = first.copy(clientId = null)
        val unlinkedB = second.copy(clientId = null, paused = false)
        assertTrue(sharedClientIds(listOf(unlinkedA, unlinkedB)).isEmpty())
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(unlinkedA, null, sharedClientIds(listOf(unlinkedA, unlinkedB))))
    }

    @Test fun `android below 9 makes robot inactive and exposes unsupported android message`() {
        val unsupported = ok.copy(androidSupported = false)
        assertFalse(unsupported.isActive)
        assertEquals(
            "O robô precisa do Android 9 ou mais novo para responder. O resto do app funciona normalmente.",
            unsupported.unsupportedAndroidMessage,
        )
        assertNull(ok.unsupportedAndroidMessage)
        assertFalse(isAndroidSupportedForRobot(26))
        assertFalse(isAndroidSupportedForRobot(27))
        assertTrue(isAndroidSupportedForRobot(28))
    }

    @Test fun `HANDOFF session counts as needs-you across display state status counts and attention while REVIEW does not`() {
        assertTrue(stepNeedsOwner("HUMAN"))
        assertTrue(stepNeedsOwner("HANDOFF"))
        assertFalse(stepNeedsOwner("REVIEW"))
        assertFalse(stepNeedsOwner(null))

        val handoffBinding = MessagingBindingEntity("wa:" + "1".repeat(64), "Ana", "c1", paused = false, lastSeenAt = 200)
        val reviewBinding = MessagingBindingEntity("wa:" + "2".repeat(64), "Bruno", "c2", paused = false, lastSeenAt = 100)
        val blockedHandoffBinding = MessagingBindingEntity("wa:" + "3".repeat(64), "Spam", "c3", paused = true, lastSeenAt = 50, blocked = true)

        val handoffSession = ConversationSessionEntity(handoffBinding.conversationId, "c1", "HANDOFF", 200, "ord-1")
        val reviewSession = ConversationSessionEntity(reviewBinding.conversationId, "c2", "REVIEW", 100, "ord-2")
        val blockedHandoffSession = ConversationSessionEntity(blockedHandoffBinding.conversationId, "c3", "HANDOFF", 50, "ord-3")

        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(handoffBinding, handoffSession))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(reviewBinding, reviewSession))
        assertEquals(ConversationDisplayState.BLOCKED, conversationDisplayState(blockedHandoffBinding, blockedHandoffSession))

        assertEquals(
            ConversationStatusCounts(needsYou = 1, blocked = 0),
            conversationStatusCounts(listOf(handoffBinding), listOf(handoffSession)),
        )
        assertEquals(
            0 to 1,
            conversationAttention(listOf(handoffBinding), listOf(handoffSession)),
        )
        assertEquals(
            ConversationStatusCounts(needsYou = 0, blocked = 0),
            conversationStatusCounts(listOf(reviewBinding), listOf(reviewSession)),
        )
        assertEquals(
            0 to 0,
            conversationAttention(listOf(reviewBinding), listOf(reviewSession)),
        )
        assertEquals(
            ConversationStatusCounts(needsYou = 1, blocked = 1),
            conversationStatusCounts(
                listOf(handoffBinding, reviewBinding, blockedHandoffBinding),
                listOf(handoffSession, reviewSession, blockedHandoffSession),
            ),
        )
        assertEquals(
            0 to 1,
            conversationAttention(
                listOf(handoffBinding, reviewBinding, blockedHandoffBinding),
                listOf(handoffSession, reviewSession, blockedHandoffSession),
            ),
        )
    }

    @Test fun `expired pause shows as active and leaves the paused and attention counts while the exceptions stay stopped`() {
        val t0 = 1_700_000_000_000L
        val beforeExpiry = t0 + PAUSE_AUTO_RESUME_MS - 1L
        val atExpiry = t0 + PAUSE_AUTO_RESUME_MS

        val ownerPaused = MessagingBindingEntity("wa:1", "João", "c1", paused = true, lastSeenAt = t0, pausedAt = t0)
        val rateLimited = MessagingBindingEntity("wa:2", "Maria", "c2", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0)
        val storeAnswered = MessagingBindingEntity("wa:3", "Pedro", "c3", paused = true, lastSeenAt = t0, pausedAt = t0)
        val storeUnanswered = MessagingBindingEntity("wa:4", "Ana", "c4", paused = false, lastSeenAt = t0, pausedAt = 0L)
        val permanentPaused = MessagingBindingEntity("wa:5", "Lucas", "c5", paused = true, lastSeenAt = t0, pausedAt = 0L)
        val blocked = MessagingBindingEntity("wa:6", "Spam", "c6", paused = true, lastSeenAt = t0, blocked = true, pausedAt = 0L)
        val sharedA = MessagingBindingEntity("wa:7", "Dup A", "c-dup", paused = true, lastSeenAt = t0, pausedAt = t0)
        val sharedB = MessagingBindingEntity("wa:8", "Dup B", "c-dup", paused = false, lastSeenAt = t0, pausedAt = 0L)

        val sessions = listOf(
            ConversationSessionEntity("wa:3", "c3", "HANDOFF", t0, "k3"),
            ConversationSessionEntity("wa:4", "c4", "HANDOFF", t0, "k4"),
        )
        val all = listOf(ownerPaused, rateLimited, storeAnswered, storeUnanswered, permanentPaused, blocked, sharedA, sharedB)
        val shared = sharedClientIds(all)

        // 1 ms antes de completar 1 hora: tudo continua pausado / precisando do dono.
        assertEquals(ConversationDisplayState.OWNER_TOOK_OVER, conversationDisplayState(ownerPaused, null, shared, beforeExpiry))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(rateLimited, null, shared, beforeExpiry))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(storeAnswered, sessions[0], shared, beforeExpiry))
        assertEquals(ConversationStatusCounts(needsYou = 7, blocked = 1), conversationStatusCounts(all, sessions, beforeExpiry))
        assertEquals(0 to 7, conversationAttention(all, sessions, beforeExpiry))

        // Em 60 min exatos: quem a loja já respondeu e quem foi pausado por limite aparecem como ativos; as exceções ficam.
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(ownerPaused, null, shared, atExpiry))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(rateLimited, null, shared, atExpiry))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(storeAnswered, sessions[0], shared, atExpiry))
        assertEquals("pedido da base sem resposta nunca vence", ConversationDisplayState.NEEDS_YOU, conversationDisplayState(storeUnanswered, sessions[1], shared, atExpiry))
        assertEquals(ConversationDisplayState.OWNER_TOOK_OVER, conversationDisplayState(permanentPaused, null, shared, atExpiry))
        assertEquals(ConversationDisplayState.BLOCKED, conversationDisplayState(blocked, null, shared, atExpiry))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(sharedA, null, shared, atExpiry))
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(sharedB, null, shared, atExpiry))
        assertEquals(ConversationStatusCounts(needsYou = 4, blocked = 1), conversationStatusCounts(all, sessions, atExpiry))
        assertEquals(0 to 4, conversationAttention(all, sessions, atExpiry))
    }
}
