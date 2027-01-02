package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.barberflow.app.mototaxi.agenda.ScheduledRideAlarm
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Aviso no celular de corrida nova, corrida cancelada pelo passageiro e hora marcada: só quando o robô de verdade GRAVA
 * a corrida ou o cancelamento, uma vez, depois que a transação do lote gravou. Corrida recusada, repetida ou desfeita não avisa.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RideAlertsTest : OwnerNoticeHarness() {

    private suspend fun confirm(chatId: String = chat, eventKey: String = "confirm-${++eventSeq}", at: Long = clock + 60_000L) =
        processor(now = { at }).process(batch(chatId, event(eventKey, "1", time = at)))

    private suspend fun placeRide(chatId: String = chat): String {
        say(chatId, *untilReview)
        assertEquals(TalkStep.REVIEW, RoomTalkStore(db).load(chatId)?.state?.step)
        assertEquals(SendResult.Sent, confirm(chatId))
        return allRides().last { it.conversationId == chatId }.groupKey
    }

    // ---------- corrida nova ----------

    @Test fun `a confirmed ride posts one notice with the passenger, the route, the value and the approved channel`() = runBlocking {
        val groupKey = placeRide()
        val ride = allRides().single()
        assertEquals(groupKey, ride.groupKey)
        assertEquals(1, delivered)

        val notification = requireNotNull(orderPosted("nova:$groupKey"))
        assertEquals("Nova corrida de Lucas Teste", notification.title())
        assertEquals(1_000L, ride.priceCents)
        assertEquals("Rua Goiás, 120, Centro para Rodoviária. R$ 10,00", notification.bigText())
        assertEquals(RideAlerts.CHANNEL_ID, notification.channelId)
        assertEquals(R.drawable.ic_stat_robo, notification.icon)
        val channel = requireNotNull(manager.getNotificationChannel(RideAlerts.CHANNEL_ID))
        assertEquals(RideAlerts.CHANNEL_NAME, channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(Notification.VISIBILITY_PRIVATE, channel.lockscreenVisibility)

        val open = shadowOf(requireNotNull(notification.contentIntent))
        assertTrue(open.isActivityIntent)
        assertEquals(MainActivity::class.java.name, open.savedIntent.component!!.className)
        assertEquals(MainTab.BASE.name, open.savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertTrue("FLAG_IMMUTABLE", open.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertNotNull("intenção com data única por corrida", open.savedIntent.data)
    }

    @Test fun `the lock screen shows no name, route or value`() = runBlocking {
        val groupKey = placeRide()
        val notification = requireNotNull(orderPosted("nova:$groupKey"))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val publicVersion = requireNotNull(notification.publicVersion)
        val publicTitle = publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        assertEquals("Corrida nova", publicTitle)
        assertFalse(publicTitle.contains("Lucas") || publicTitle.contains("R$") || publicTitle.contains("Rua"))
        assertNull(publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertEquals("Corrida cancelada", RideAlerts.publicTitle(RideNoticeKind.CANCELLED))
        assertEquals("Está chegando a hora de uma corrida", RideAlerts.publicTitle(RideNoticeKind.DUE))
    }

    @Test fun `the same confirmation arriving again never posts a second notice`() = runBlocking {
        say(chat, *untilReview)
        val same = batch(chat, event("confirm-dup", "1", time = clock + 60_000L))
        processor(now = { clock + 60_000L }).process(same)
        processor(now = { clock + 60_000L }).process(same)
        assertEquals(1, allRides().size)
        assertEquals(1, delivered)
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test fun `two rides get two notices and the same ride raised twice replaces itself`() = runBlocking {
        val first = placeRide(chat)
        val second = placeRide(otherChat)
        assertEquals(2, shadowOf(manager).allNotifications.size)
        assertNotNull(orderPosted("nova:$first"))
        assertNotNull(orderPosted("nova:$second"))
        val notice = RideNotice(RideNoticeKind.NEW, first, "Nova corrida de Lucas Teste", "Centro para Rodoviária. R$ 10,00")
        assertTrue(RideAlerts(context).raise(notice))
        assertEquals(2, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a ride that is not confirmed yet never notifies`() = runBlocking {
        say(chat, *untilReview)
        assertEquals(TalkStep.REVIEW, RoomTalkStore(db).load(chat)?.state?.step)
        assertTrue(allRides().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a passenger who finishes the route and sends 1 in the same burst stops at review until the summary is sent`() = runBlocking {
        // Até o destino (ASK_DROPOFF): "Rodoviária" monta o resumo (REVIEW), e um "1" no mesmo lote não pode gravar.
        say(chat, "Oi", "1", "Rua Goiás, 120, Centro")
        assertEquals(TalkStep.ASK_DROPOFF, RoomTalkStore(db).load(chat)?.state?.step)
        val at = clock + 60_000L
        assertEquals(
            SendResult.Sent,
            processor(now = { at }).process(
                batch(
                    chat,
                    event("burst-dropoff", "Rodoviária", time = at - 1),
                    event("burst-confirm", "1", time = at),
                ),
            ),
        )
        assertEquals("a corrida não pode gravar antes de o resumo sair", TalkStep.REVIEW, RoomTalkStore(db).load(chat)?.state?.step)
        assertTrue(allRides().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
        assertTrue(fake.sent.last().second.contains("confira a corrida", ignoreCase = true))

        // Depois que o resumo saiu, confirmar "1" grava a corrida de verdade e avisa a base.
        assertEquals(SendResult.Sent, confirm(chat, eventKey = "confirm-after-review", at = at + 4_000L))
        val ride = allRides().single()
        assertEquals(1, delivered)
        assertNotNull(orderPosted("nova:${ride.groupKey}"))
    }

    @Test fun `a ride the base refuses because it closed never notifies`() = runBlocking {
        say(chat, *untilReview)
        // A base fecha entre o resumo e o "1": a corrida é recusada e nada é gravado.
        db.base().saveHours((1..7).map { BaseHoursEntity(it, open = false, openMinute = 0, closeMinute = 0) })
        confirm()
        assertTrue(allRides().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a batch that rolls back after the ride was written never notifies`() = runBlocking {
        say(chat, *untilReview)
        // Depois da corrida gravada dentro do lote, o lote é desfeito (a notificação do WhatsApp mudou): nada fica.
        val at = clock + 60_000L
        processor(now = { at }, snapshotCurrent = { allRides().isEmpty() }).process(batch(chat, event("roll", "1", time = at)))
        assertTrue("a corrida foi desfeita junto", allRides().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the notice is delivered after the ride is committed, never inside the transaction`() = runBlocking {
        say(chat, *untilReview)
        var ridesWhenDelivered = -1
        var inTransaction = true
        val at = clock + 60_000L
        processor(
            now = { at },
            sink = { _ ->
                ridesWhenDelivered = allRides().size
                inTransaction = db.inTransaction()
            },
        ).process(batch(chat, event("c", "1", time = at)))
        assertEquals(1, ridesWhenDelivered)
        assertFalse("o aviso não pode sair de dentro da transação", inTransaction)
    }

    @Test fun `a failing sink never breaks the robot and the ride stays recorded`() = runBlocking {
        say(chat, *untilReview)
        val at = clock + 60_000L
        val result = processor(now = { at }, sink = { throw IllegalStateException("sistema falhou") })
            .process(batch(chat, event("c", "1", time = at)))
        assertEquals(SendResult.Sent, result)
        assertEquals(1, allRides().size)
    }

    @Test fun `a new ride notice is skipped when the base already sent a driver`() = runBlocking {
        val groupKey = placeRide()
        val rideId = allRides().single().id
        manager.cancelAll()
        assertTrue(RideStore(db, now = { clock }).act { QueueRules.called(it, rideId, "joao", clock) } is QueueResult.Ok)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCreated(groupKey))
        assertNull(orderPosted("nova:$groupKey"))
        // E uma corrida que não existe mais não derruba nada.
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCreated("nao-existe"))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the notice follows the denied permission rule and never throws`() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notice = RideNotice(RideNoticeKind.NEW, "g1", "Nova corrida de Lucas Teste", "Centro para Rodoviária. R$ 10,00")
        assertFalse(RideAlerts(context).raise(notice))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(RideAlerts(context) { _, _, _ -> throw SecurityException("negado") }.raise(notice))
    }

    @Test fun `the alerts-enabled check also sees a blocked ride channel`() {
        RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, "g1", "Nova corrida de Lucas Teste", "Centro para Rodoviária. R$ 10,00"))
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        manager.deleteNotificationChannel(RideAlerts.CHANNEL_ID)
        manager.createNotificationChannel(NotificationChannel(RideAlerts.CHANNEL_ID, "x", NotificationManager.IMPORTANCE_NONE))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
    }

    // ---------- o texto ----------

    @Test fun `RideAlerts notice formats passenger, quote, parcel, multi-bike, cancel and due notices`() {
        val scheduledAt = LocalDate.of(2026, 12, 18).atTime(17, 30).atZone(zone).toInstant().toEpochMilli()
        val baseRide = Ride(
            id = "r1", number = 14, kind = RideKind.PASSENGER, status = RideStatus.WAITING, groupKey = "g1",
            passengerName = "Marina", pickup = "Rua Goiás, 120, Centro", dropoff = "Rodoviária",
            priceCents = 128_490L, createdAt = clock,
        )

        val simple = RideAlerts.notice(RideNoticeKind.NEW, listOf(baseRide))
        assertEquals("Nova corrida de Marina", simple.title)
        assertEquals("Rua Goiás, 120, Centro para Rodoviária. R$ 1.284,90", simple.text)

        val quote = RideAlerts.notice(RideNoticeKind.NEW, listOf(baseRide.copy(status = RideStatus.QUOTE, priceCents = null)))
        assertEquals("Combine o valor com Marina", quote.title)
        assertEquals("Rua Goiás, 120, Centro para Rodoviária. Valor a combinar", quote.text)

        val noDay = baseRide.copy(status = RideStatus.QUOTE, priceCents = null, note = "FALTA COMBINAR O DIA E A HORA: \"amanhã\"")
        assertEquals("Combine o dia e o valor com Marina", RideAlerts.notice(RideNoticeKind.NEW, listOf(noDay)).title)

        val parcel = RideAlerts.notice(RideNoticeKind.NEW, listOf(baseRide.copy(kind = RideKind.PARCEL, priceCents = 5L)))
        assertEquals("Nova encomenda de Marina", parcel.title)
        assertEquals("Rua Goiás, 120, Centro para Rodoviária. R$ 0,05", parcel.text)

        val twoBikes = RideAlerts.notice(RideNoticeKind.NEW, listOf(baseRide, baseRide.copy(id = "r2", number = 15)))
        assertEquals("2 motos de Marina", twoBikes.title)

        val cancelled = RideAlerts.notice(RideNoticeKind.CANCELLED, listOf(baseRide.copy(status = RideStatus.CANCELLED)))
        assertEquals("Marina cancelou", cancelled.title)

        val askedCancel = RideAlerts.notice(
            RideNoticeKind.CANCELLED,
            listOf(baseRide.copy(status = RideStatus.ON_ROAD, driverId = "joao", cancelAskedAt = clock + 1_000L)),
        )
        assertEquals("Marina desistiu, e o motoqueiro já foi chamado", askedCancel.title)

        val scheduledNew = RideAlerts.notice(
            RideNoticeKind.NEW,
            listOf(baseRide.copy(status = RideStatus.SCHEDULED, scheduledAt = scheduledAt, priceCents = 1_000L)),
        )
        assertEquals("18/12 às 17:30. Rua Goiás, 120, Centro para Rodoviária. R$ 10,00", scheduledNew.text)

        val due = RideAlerts.notice(
            RideNoticeKind.DUE,
            listOf(baseRide.copy(status = RideStatus.SCHEDULED, scheduledAt = scheduledAt, priceCents = 1_000L)),
        )
        assertEquals("Marina, às 17:30", due.title)
        assertEquals("Rua Goiás, 120, Centro para Rodoviária. R$ 10,00", due.text)
    }

    // ---------- corrida cancelada ----------

    @Test fun `passenger cancel via WhatsApp notifies once after commit and sits beside the new ride notice`() = runBlocking {
        val groupKey = placeRide()
        val notices = mutableListOf<OwnerNotice>()
        var inTransaction = true

        val at1 = clock + 120_000L
        assertEquals(SendResult.Sent, processor(now = { at1 }).process(batch(chat, event("cancel-ask", "cancelar", time = at1))))
        assertEquals(TalkStep.CANCEL_CONFIRM, RoomTalkStore(db).load(chat)?.state?.step)

        val at2 = clock + 124_000L
        assertEquals(
            SendResult.Sent,
            processor(
                now = { at2 },
                sink = { notice ->
                    notices += notice
                    inTransaction = db.inTransaction()
                    OwnerNoticeDelivery.deliver(context, db, notice)
                },
            ).process(batch(chat, event("cancel-yes", "1", time = at2))),
        )

        assertEquals(listOf(OwnerNotice.RideCancelled(groupKey)), notices)
        assertFalse("aviso de cancelamento sai fora da transação", inTransaction)
        val cancelled = requireNotNull(orderPosted("cancelada:$groupKey"))
        assertEquals("Lucas Teste cancelou", cancelled.title())
        assertNotNull("o aviso de corrida nova continua", orderPosted("nova:$groupKey"))
        assertEquals(2, shadowOf(manager).allNotifications.size)
        assertEquals("Corrida cancelada", requireNotNull(cancelled.publicVersion).extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun `passenger asking to cancel after driver was called posts the already-called notice`() = runBlocking {
        val groupKey = placeRide()
        val rideId = allRides().single().id
        assertTrue(RideStore(db, now = { clock + 70_000L }).act { QueueRules.called(it, rideId, "joao", clock + 70_000L) } is QueueResult.Ok)
        manager.cancelAll()

        val at = clock + 120_000L
        assertEquals(SendResult.Sent, processor(now = { at }).process(batch(chat, event("cancel-on-road", "cancelar", time = at))))

        val cancelled = requireNotNull(orderPosted("cancelada:$groupKey"))
        assertEquals("Lucas Teste desistiu, e o motoqueiro já foi chamado", cancelled.title())
    }

    @Test fun `the base own cancel in the screens stays silent`() = runBlocking {
        val groupKey = placeRide()
        val rideId = allRides().single().id
        manager.cancelAll()
        assertTrue(RideStore(db, now = { clock + 1 }).act { QueueRules.cancel(it, rideId, clock + 1) } is QueueResult.Ok)
        assertNull(orderPosted("cancelada:$groupKey"))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a cancelled notice is skipped when the ride is still open or does not exist`() = runBlocking {
        val groupKey = placeRide()
        manager.cancelAll()
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCancelled(groupKey)) // ainda WAITING sem cancelAskedAt
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCancelled("nao-existe"))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test(timeout = 30_000)
    fun `deliverRideNotice works reentrantly inside withProcessingIfIdle without deadlock`() = runBlocking {
        withTimeout(10_000) {
            val groupKey = placeRide()
            manager.cancelAll()

            DataMaintenanceLock.withProcessingIfIdle {
                deliverRideNotice(context, db, groupKey, RideNoticeKind.NEW)
            }

            assertNotNull(orderPosted("nova:$groupKey"))
        }
    }

    /** O robô grava uma corrida (segurando a vez dele) no mesmo instante em que toca o alarme de outra. */
    @Test(timeout = 60_000)
    fun `the alarm of a scheduled ride and the robot saving another ride never freeze each other`() = runBlocking {
        withTimeout(30_000) {
            val groupKey = placeRide()
            db.rides().insert(listOf(testRide(id = "marcada", number = 90, status = "SCHEDULED").copy(scheduledAt = clock)))
            manager.cancelAll()

            coroutineScope {
                val robotHasTheTurn = CompletableDeferred<Unit>()
                launch(Dispatchers.IO) {
                    robotHasTheTurn.await()
                    ScheduledRideAlarm.refresh(context, db, clock)
                }
                launch(Dispatchers.IO) {
                    DataMaintenanceLock.withProcessingLock {
                        robotHasTheTurn.complete(Unit)
                        delay(500)
                        deliverRideNotice(context, db, groupKey, RideNoticeKind.NEW)
                    }
                }
            }

            assertEquals("WAITING", db.rides().ride("marcada")!!.status)
            assertNotNull(orderPosted("nova:$groupKey"))
            assertNotNull("a marcada avisa", orderPosted("hora:marcada"))
        }
    }

    @Test fun `cancelForGroups cancels nova, cancelada and hora notices for listed groups only`() {
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, "g-1", "Nova corrida de Ana", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.CANCELLED, "g-1", "Ana cancelou", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.DUE, "g-1", "Ana, às 17:30", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, "g-2", "Nova corrida de Ana", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.NEW, "g-other", "Nova corrida de Bia", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(RideAlerts(context).raise(RideNotice(RideNoticeKind.CANCELLED, "g-other", "Bia cancelou", "Centro para Rodoviária. R$ 10,00")))
        assertTrue(StoreRequestAlerts(context).raise(chat, "Lucas Teste"))

        // Lista vazia não toca em nada.
        RideAlerts.cancelForGroups(context, emptyList())
        assertNotNull(orderPosted("nova:g-1"))
        assertNotNull(orderPosted("cancelada:g-1"))
        assertNotNull(orderPosted("hora:g-1"))
        assertNotNull(orderPosted("nova:g-2"))
        assertNotNull(orderPosted("nova:g-other"))
        assertNotNull(orderPosted("cancelada:g-other"))
        assertNotNull(storeRequestPosted(chat))

        // Cancela os grupos indicados (com duplicatas), sem tocar nos demais avisos.
        RideAlerts.cancelForGroups(context, listOf("g-1", "g-1", "g-2"))
        assertNull(orderPosted("nova:g-1"))
        assertNull(orderPosted("cancelada:g-1"))
        assertNull(orderPosted("hora:g-1"))
        assertNull(orderPosted("nova:g-2"))
        assertNull(orderPosted("cancelada:g-2"))
        assertNotNull(orderPosted("nova:g-other"))
        assertNotNull(orderPosted("cancelada:g-other"))
        assertNotNull(storeRequestPosted(chat))
    }

    @Test fun `the hour of a ride still rings after the passenger was erased, with nothing about the person`() = runBlocking {
        val groupKey = placeRide(chat)
        val row = allRides().first { it.groupKey == groupKey }
        db.rides().save(listOf(row.copy(scheduledAt = clock)))
        assertTrue(erasePassenger(db, "client", clock, byOwner = true).erased)
        manager.cancelAll()
        deliverRideNotice(context, db, groupKey, RideNoticeKind.DUE)
        val notice = requireNotNull(orderPosted("hora:$groupKey"))
        val shown = notice.extras.getCharSequence(Notification.EXTRA_TITLE).toString() + notice.extras.getCharSequence(Notification.EXTRA_TEXT)
        assertTrue(shown, shown.startsWith("Corrida ${row.number}, às "))
        assertFalse(shown, shown.contains(row.pickup) || shown.contains(row.passengerName))
    }

    @Test fun `deliverRideNotice skips open and cancelled notices when passenger is anonymized or maintenance is active`() = runBlocking {
        val openGroup = placeRide(chat)
        val otherGroup = placeRide(otherChat)
        manager.cancelAll()

        // Passageiro apagado com corrida aberta: deliverRideNotice nunca posta nome real (nem NEW nem CANCELLED).
        assertTrue(erasePassenger(db, "client", clock + 120_000L, byOwner = true).erased)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCreated(openGroup))
        assertNull(orderPosted("nova:$openGroup"))

        // Corrida aberta de passageiro apagado forçada para CANCELLED sem limpar passengerId: também não vaza nome real.
        val openRow = allRides().first { it.groupKey == openGroup }
        db.rides().save(listOf(openRow.copy(status = RideStatus.CANCELLED.name, finishedAt = clock + 121_000L)))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCancelled(openGroup))
        assertNull(orderPosted("cancelada:$openGroup"))

        // Durante manutenção ativa, deliverRideNotice não posta nem para passageiro ativo.
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val maintenance = async(Dispatchers.IO) {
            DataMaintenanceLock.withMaintenance {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        try {
            OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RideCreated(otherGroup))
            assertNull(orderPosted("nova:$otherGroup"))
        } finally {
            release.complete(Unit)
            maintenance.await()
        }
    }
}
