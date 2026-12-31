package com.barberflow.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.clientesconversas.ConversaEstado
import com.barberflow.app.clientesconversas.estadoDaConversa
import com.barberflow.app.clientesconversas.seloComVoce
import com.barberflow.app.contatos.devolvidaEventKey
import com.barberflow.app.contatos.ehConversaDaDonaSemCliente
import com.barberflow.app.contatos.ehConversaReconhecivel
import com.barberflow.app.conversas.waitingForStore
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.BrokenDisk
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import com.barberflow.app.messaging.isWaitingForStore
import com.barberflow.app.messaging.rideRoomEngine
import com.barberflow.app.messaging.seedBase
import com.barberflow.app.messaging.testRide
import com.barberflow.app.mototaxi.data.ANONYMIZED_CLIENT_NAME
import com.barberflow.app.mototaxi.data.ANONYMIZED_CONVERSATION_LABEL
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.ErasedClientEntity
import com.barberflow.app.mototaxi.data.FeePaymentEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.barberflow.app.mototaxi.talk.StoredTalk
import com.barberflow.app.ui.FeedbackKind
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.PriceRule
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkState
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LocalDataTransferTest {
    private val saoPauloZone = ZoneId.of("America/Sao_Paulo")

    // Sexta-feira 18/12/2026 às 20:00 (horário de São Paulo; 19:00 em Manaus), dentro do expediente 15:00–03:00.
    private val baseNow = LocalDate.of(2026, 12, 18)
        .atTime(20, 0)
        .atZone(saoPauloZone)
        .toInstant()
        .toEpochMilli()

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)
    private val chatBlocked = "wa:" + "c".repeat(64)
    private val chatOrphan = "wa:" + "d".repeat(64)
    private val chatManualPaused = "wa:" + "e".repeat(64)
    private val chatUnknown = "wa:" + "f".repeat(64)

    private val centro = PlaceEntity("p-centro", "Centro", priceCents = 800L, archived = false)
    private val jardins = PlaceEntity("p-jardins", "Jardins", priceCents = 1_200L, archived = false)

    private val driverJoao = DriverEntity(
        id = "mot-1",
        name = "João Moto",
        phone = "(34) 90000-0101",
        state = DriverState.AT_BASE.name,
        place = 1,
        since = baseNow - 600_000L,
        archived = false,
    )
    private val driverCarlos = DriverEntity(
        id = "mot-2",
        name = "Carlos Moto",
        phone = "(34) 90000-0102",
        state = DriverState.AT_BASE.name,
        place = 2,
        since = baseNow - 500_000L,
        archived = false,
    )
    private val driverPedro = DriverEntity(
        id = "mot-3",
        name = "Pedro Moto",
        phone = "(34) 90000-0103",
        state = DriverState.AT_BASE.name,
        place = 3,
        since = baseNow - 400_000L,
        archived = false,
    )

    private val baseSettings = BaseSettings(
        name = "Base Central",
        city = "Monte Carmelo, MG",
        acceptsParcels = true,
        acceptsCash = true,
        acceptsPix = true,
        priceRule = PriceRule.HIGHEST,
        nightExtraCents = 200L,
        nightStartMinute = 22 * 60,
        nightEndMinute = 6 * 60,
        dailyFeeCents = 2_500L,
        scheduledAlertMinutes = 15,
    )

    private val fridayHours = BaseHoursEntity(dayOfWeek = 5, open = true, openMinute = 900, closeMinute = 180)
    private val saturdayHours = BaseHoursEntity(dayOfWeek = 6, open = true, openMinute = 840, closeMinute = 120)

    /** Sequência do primeiro "oi" até REVIEW para um passageiro novo (sem nome confirmado). */
    private val rideFlowUntilReview = listOf("Oi, boa noite", "1", "Lucas", "Rua Goiás, 120, Centro", "Rodoviária")

    @Test
    fun restoreOldBackupAfterEraseKeepsClientAnonymous() = withDatabase { db ->
        seedRichBase(db)
        val rideStore = RideStore(db, now = { baseNow + 10_000L }, newId = { "ride-maria-open" })

        // Cria também uma corrida ABERTA para a mesma passageira antes de exportar o arquivo antigo.
        val createdOpen = rideStore.create(
            RideRequest(
                draft = RideDraft(
                    pickup = "Rua das Flores, 123, Centro",
                    pickupPlaceId = centro.id,
                    dropoff = "Jardins",
                    dropoffPlaceId = jardins.id,
                ),
                priceCents = 1_200L,
                groupKey = "ride-maria-open",
                passengerId = "cli-1",
                conversationId = chatMaria,
                name = "Maria Teste",
                phone = "(34) 90000-0001",
                note = "Portão azul",
            ),
        )
        assertTrue(createdOpen is CreateResult.Created)

        val closedBefore = requireNotNull(db.rides().ride("ride-closed"))
        val transfer = LocalDataTransfer(db, now = { baseNow + 20_000L })
        val oldBackup = transfer.exportJson()

        val eraseAt = baseNow + 30_000L
        val eraseOutcome = erasePassenger(db, "cli-1", eraseAt, byOwner = true)
        assertTrue(eraseOutcome.erased)
        assertTrue(eraseOutcome.openRidesKept)

        // Restaura o arquivo ANTIGO (de antes do APAGAR) sobre o banco que tem a lápide.
        LocalDataTransfer(db, now = { baseNow + 40_000L }).restoreJson(oldBackup)

        val client = requireNotNull(db.dao().client("cli-1"))
        assertEquals(eraseAt, client.anonymizedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, client.name)
        assertEquals("", client.phone)
        assertFalse(client.nameConfirmed)
        assertNull(client.savedAddress)
        assertNull(client.savedReference)
        assertNull(client.savedNeighborhoodId)
        assertNull(client.lgpdNoticeShownAt)

        val closedAfter = requireNotNull(db.rides().ride("ride-closed"))
        assertEquals(ANONYMIZED_CLIENT_NAME, closedAfter.passengerName)
        assertEquals("", closedAfter.passengerPhone)
        assertEquals("", closedAfter.pickup)
        assertEquals("", closedAfter.dropoff)
        assertEquals("", closedAfter.note)
        assertNull(closedAfter.passengerId)
        assertNull(closedAfter.conversationId)
        assertEquals(closedBefore.priceCents, closedAfter.priceCents)

        // Corrida em aberto segue a regra do erasePassenger: mantém endereço até fechar e anonimiza ao terminar.
        val openAfterRestore = requireNotNull(db.rides().ride("ride-maria-open"))
        assertEquals("cli-1", openAfterRestore.passengerId)
        assertEquals("Rua das Flores, 123, Centro", openAfterRestore.pickup)
        assertTrue(rideStore.act { QueueRules.called(it, openAfterRestore.id, driverJoao.id, baseNow + 41_000L) } is QueueResult.Ok)
        assertTrue(rideStore.act { QueueRules.back(it, driverJoao.id, baseNow + 42_000L) } is QueueResult.Ok)
        val finishedOpen = requireNotNull(db.rides().ride("ride-maria-open"))
        assertEquals(RideStatus.DONE.name, finishedOpen.status)
        assertEquals(ANONYMIZED_CLIENT_NAME, finishedOpen.passengerName)
        assertEquals("", finishedOpen.pickup)
        assertEquals("", finishedOpen.dropoff)
        assertNull(finishedOpen.passengerId)

        val binding = requireNotNull(db.dao().messagingBinding(chatMaria))
        assertEquals(ANONYMIZED_CONVERSATION_LABEL, binding.displayLabel)
        assertNull(binding.detectedPhone)
        assertFalse("conversa que não estava pausada volta respondendo", binding.paused)

        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = eraseAt)),
            db.passengers().erasedClients(),
        )
        assertTrue(rideRoomEngine().clientRetired(db, "cli-1"))

        // Outro passageiro (não apagado) permanece intacto.
        assertEquals("Joao Teste", db.dao().client("cli-2")?.name)
        assertNull(db.dao().client("cli-2")?.anonymizedAt)
    }

    @Test
    fun eraseThenExportThenRestoreStaysAnonymous() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val closedBefore = requireNotNull(sourceDb.rides().ride("ride-closed"))
        val eraseAt = baseNow + 30_000L

        val outcome = erasePassenger(sourceDb, "cli-1", eraseAt, byOwner = true)
        assertTrue(outcome.erased)
        assertFalse(outcome.openRidesKept)

        val backup = LocalDataTransfer(sourceDb, now = { baseNow + 40_000L }).exportJson()
        val exportedTombstones = JSONObject(backup).getJSONObject("tables").getJSONArray("erased_clients")
        assertEquals(1, exportedTombstones.length())
        assertEquals("cli-1", exportedTombstones.getJSONObject(0).getString("clientId"))

        LocalDataTransfer(targetDb, now = { baseNow + 50_000L }).restoreJson(backup)

        val client = requireNotNull(targetDb.dao().client("cli-1"))
        assertEquals(eraseAt, client.anonymizedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, client.name)
        assertEquals("", client.phone)
        assertNull(client.savedAddress)
        assertNull(client.savedReference)
        assertNull(client.savedNeighborhoodId)

        val closedAfter = requireNotNull(targetDb.rides().ride("ride-closed"))
        assertEquals(ANONYMIZED_CLIENT_NAME, closedAfter.passengerName)
        assertEquals("", closedAfter.passengerPhone)
        assertEquals("", closedAfter.pickup)
        assertEquals("", closedAfter.dropoff)
        assertEquals("", closedAfter.note)
        assertNull(closedAfter.passengerId)
        assertNull(closedAfter.conversationId)
        assertEquals(closedBefore.priceCents, closedAfter.priceCents)

        val binding = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertEquals(ANONYMIZED_CONVERSATION_LABEL, binding.displayLabel)
        assertNull(binding.detectedPhone)
        assertFalse("conversa que não estava pausada volta respondendo", binding.paused)

        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = eraseAt)),
            targetDb.passengers().erasedClients(),
        )
        assertTrue(rideRoomEngine().clientRetired(targetDb, "cli-1"))
    }

    @Test
    fun rejectsTruncatedJsonWithoutTouchingDb() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val valid = transfer.exportJson()
        val truncated = valid.substring(0, valid.length / 2)

        val truncatedError = runCatching { transfer.restoreJson(truncated) }.exceptionOrNull() as? BackupValidationException
        assertNotNull("Esperava BackupValidationException para JSON truncado", truncatedError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, truncatedError!!.error)

        for (malformed in listOf("", "{", "[]", "null", "nao-e-json")) {
            val error = runCatching { transfer.restoreJson(malformed) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("Esperava BackupValidationException para: $malformed", error)
            assertEquals(BackupValidationError.NOT_MOTOTAXI_EM_DIA, error!!.error)
        }

        assertNotNull(db.rides().ride("ride-closed"))
        assertNotNull(db.rides().ride("ride-open"))
    }

    @Test
    fun restoredBindingKeepsSavedPauseAndOrphanClientDropped() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val futureClock = baseNow + 86_400_000L
        val restoreNow = baseNow + 50_000L

        val dao = sourceDb.dao()
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMaria,
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = futureClock,
                automationSince = futureClock,
                lastProcessedAt = baseNow,
                blocked = false,
                invalidStreak = 3,
                detectedPhone = "5534900000001",
                attentionReason = "PIX_RECEIPT",
                attentionAt = baseNow + 2_000L,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatBlocked,
                displayLabel = "Bloqueado Órfão",
                clientId = "cli-inexistente",
                paused = false,
                lastSeenAt = baseNow,
                automationSince = 100L,
                lastProcessedAt = 200L,
                blocked = true,
                invalidStreak = 2,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatOrphan,
                displayLabel = "Não Bloqueado Órfão",
                clientId = "cli-inexistente",
                paused = true,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatManualPaused,
                displayLabel = "Pausado Manual",
                clientId = null,
                paused = true,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatUnknown,
                displayLabel = "Desconhecido",
                clientId = null,
                paused = false,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )

        val backupRoot = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        // Aponta savedNeighborhoodId de cli-1 para lugar inexistente e rides[ride-closed].passengerId para passageiro inexistente.
        val clientsArr = backupRoot.getJSONObject("tables").getJSONArray("clients")
        for (i in 0 until clientsArr.length()) {
            val row = clientsArr.getJSONObject(i)
            if (row.getString("id") == "cli-1") {
                row.put("savedNeighborhoodId", "lugar-inexistente")
            }
        }
        val ridesArr = backupRoot.getJSONObject("tables").getJSONArray("rides")
        for (i in 0 until ridesArr.length()) {
            val row = ridesArr.getJSONObject(i)
            if (row.getString("id") == "ride-closed") {
                row.put("passengerId", "cli-inexistente")
            }
        }

        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(backupRoot.toString())

        val linked = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertEquals("cli-1", linked.clientId)
        assertEquals("5534900000001", linked.detectedPhone)
        assertEquals("PIX_RECEIPT", linked.attentionReason)
        assertEquals(baseNow + 2_000L, linked.attentionAt)
        assertFalse("conversa ligada que não estava pausada volta respondendo", linked.paused)
        assertEquals(restoreNow, linked.automationSince)
        assertEquals(restoreNow, linked.lastSeenAt)
        assertEquals(0L, linked.lastProcessedAt)
        assertEquals(0, linked.invalidStreak)

        val blockedOrphan = requireNotNull(targetDb.dao().messagingBinding(chatBlocked))
        assertNull(blockedOrphan.clientId)
        assertTrue(blockedOrphan.blocked)
        assertTrue(blockedOrphan.paused)
        assertEquals(restoreNow, blockedOrphan.automationSince)
        assertEquals(0L, blockedOrphan.lastProcessedAt)
        assertEquals(0, blockedOrphan.invalidStreak)

        val pausedOrphan = requireNotNull(targetDb.dao().messagingBinding(chatOrphan))
        assertNull(pausedOrphan.clientId)
        assertTrue(pausedOrphan.paused)
        assertFalse(pausedOrphan.blocked)
        assertEquals(restoreNow, pausedOrphan.automationSince)
        assertEquals(0L, pausedOrphan.lastProcessedAt)
        assertEquals(0, pausedOrphan.invalidStreak)
        assertEquals(0L, pausedOrphan.pausedAt)
        assertNull(targetDb.dao().messagingBinding(chatUnknown))

        val manualPaused = requireNotNull(targetDb.dao().messagingBinding(chatManualPaused))
        assertNull(manualPaused.clientId)
        assertTrue(manualPaused.paused)
        assertFalse(manualPaused.blocked)

        assertNull(targetDb.dao().client("cli-1")?.savedNeighborhoodId)
        assertNull(targetDb.rides().ride("ride-closed")?.passengerId)
    }

    @Test
    fun missingBotSettingsRestoresPaused() = withDatabase { db ->
        seedRichBase(db)
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val baseJson = transfer.exportJson()

        // 1) Array vazio em bot_settings.
        val emptySettings = JSONObject(baseJson)
        emptySettings.getJSONObject("tables").put("bot_settings", JSONArray())
        transfer.restoreJson(emptySettings.toString())
        assertEquals(BotSettingsEntity(paused = true), db.dao().settingsValue())

        // 2) Chave bot_settings ausente da cópia.
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        val removedSettings = JSONObject(baseJson)
        removedSettings.getJSONObject("tables").remove("bot_settings")
        transfer.restoreJson(removedSettings.toString())
        assertEquals(BotSettingsEntity(paused = true), db.dao().settingsValue())
    }

    @Test
    fun restoreClearsConversationState() = withDatabase { db ->
        seedRichBase(db)
        val backup = LocalDataTransfer(db, now = { baseNow }).exportJson()

        db.dao().insertEvent(InboundEventEntity("ev-1", baseNow))
        db.dao().enqueue(OutboxEntity("out-1", chatMaria, "Resposta pendente", "reply:ev-1"))
        RoomTalkStore(db).save(
            conversationId = chatMaria,
            clientId = "cli-1",
            talk = StoredTalk(
                state = TalkState(orderKey = "ride-em-curso"),
                screenOutboxId = null,
                updatedAt = baseNow,
            ),
            now = baseNow,
        )

        assertEquals(1, countTableRows(db, "inbound_events"))
        assertEquals(1, countTableRows(db, "outbox"))
        assertEquals(1, countTableRows(db, "conversation_sessions"))
        assertEquals(1, countTableRows(db, "conversation_menus"))

        LocalDataTransfer(db, now = { baseNow + 10_000L }).restoreJson(backup)

        assertEquals(0, countTableRows(db, "inbound_events"))
        assertEquals(0, countTableRows(db, "outbox"))
        assertEquals(0, countTableRows(db, "conversation_sessions"))
        assertEquals(0, countTableRows(db, "conversation_menus"))
    }

    @Test
    fun nextRideNumberBehindRidesIsRepaired() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val exported = transfer.exportJson()

        // 1) nextRideNumber menor que o maior number (5) -> acertado para 6.
        val behind = JSONObject(exported)
        setRideNumber(behind, "ride-open", 5)
        behind.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0)
            .put("nextRideNumber", 3)
        transfer.restoreJson(behind.toString())
        assertEquals(6, db.base().settings()!!.nextRideNumber)

        // Uma corrida nova criada logo depois recebe o número 6 sem colidir com a corrida #5.
        val created = RideStore(db, now = { baseNow + 20_000L }).create(
            RideRequest(
                draft = RideDraft(
                    pickup = "Rua Nova, 10, Centro",
                    pickupPlaceId = centro.id,
                    dropoff = "Jardins",
                    dropoffPlaceId = jardins.id,
                ),
                priceCents = 1_200L,
                groupKey = "ride-after-repair",
                passengerId = "cli-1",
                conversationId = chatMaria,
                name = "Maria Teste",
                phone = "(34) 90000-0001",
            ),
        ) as CreateResult.Created
        assertEquals(listOf(6), created.numbers)
        assertEquals(7, db.base().settings()!!.nextRideNumber)

        // 2) nextRideNumber igual ao maior number (5) -> acertado para 6.
        val equal = JSONObject(exported)
        setRideNumber(equal, "ride-open", 5)
        equal.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0)
            .put("nextRideNumber", 5)
        transfer.restoreJson(equal.toString())
        assertEquals(6, db.base().settings()!!.nextRideNumber)

        // 3) Sem base_settings na cópia (chave ausente e array vazio) -> linha padrão com nextRideNumber = 6.
        val missingKey = JSONObject(exported)
        setRideNumber(missingKey, "ride-open", 5)
        missingKey.getJSONObject("tables").remove("base_settings")
        transfer.restoreJson(missingKey.toString())
        assertEquals(BaseSettings().toEntity(nextRideNumber = 6), db.base().settings())

        val emptyArray = JSONObject(exported)
        setRideNumber(emptyArray, "ride-open", 5)
        emptyArray.getJSONObject("tables").put("base_settings", JSONArray())
        transfer.restoreJson(emptyArray.toString())
        assertEquals(BaseSettings().toEntity(nextRideNumber = 6), db.base().settings())
    }

    @Test
    fun conversationMetricsNotExported() = withDatabase { db ->
        seedRichBase(db)

        val exported = LocalDataTransfer(db, now = { baseNow }).exportJson()
        val tables = JSONObject(exported).getJSONObject("tables")
        assertFalse(tables.has("conversation_metrics"))
        assertFalse(tables.has("inbound_events"))
        assertFalse(tables.has("outbox"))
        assertFalse(tables.has("conversation_sessions"))
        assertFalse(tables.has("conversation_menus"))
        assertFalse(tables.has("message_templates"))
        assertFalse(tables.has("appointments"))
        assertFalse(tables.has("services"))
        assertFalse(tables.has("professionals"))
        assertFalse(tables.has("working_hours"))
        assertFalse(tables.has("time_blocks"))
        assertFalse(tables.has("reminders"))
        assertFalse(tables.has("booking_operations"))
        assertFalse(tables.has("local_audit_events"))
        assertFalse(tables.has("orders"))
        assertFalse(tables.has("order_items"))
        assertFalse(tables.has("order_events"))
        assertFalse(tables.has("categories"))
        assertFalse(tables.has("products"))
        assertFalse(tables.has("product_variants"))
        assertFalse(tables.has("neighborhoods"))
        assertFalse(tables.has("store_settings"))
        assertFalse(tables.has("store_hours"))
        assertEquals(11, tables.length())

        val prefsRow = tables.getJSONArray("conversation_preferences").getJSONObject(0)
        assertEquals(
            setOf("singleton", "timeoutMinutes", "stylePresetId"),
            prefsRow.keys().asSequence().toSet(),
        )

        // Mesmo que um arquivo editado tente incluir conversation_metrics, é recusado.
        val injected = JSONObject(exported)
        injected.getJSONObject("tables").put("conversation_metrics", JSONArray())
        val error = runCatching { LocalDataTransfer(db).restoreJson(injected.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
    }

    @Test
    fun unknownColumnInConversationPreferencesIsIgnoredOnRestore() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val exported = LocalDataTransfer(sourceDb, now = { baseNow }).exportJson()

        val withExtraColumn = JSONObject(exported)
        withExtraColumn.getJSONObject("tables")
            .getJSONArray("conversation_preferences")
            .getJSONObject(0)
            .put("frameStyle", "CLASSICA")
            .put("futureFlag", true)

        LocalDataTransfer(targetDb, now = { baseNow + 10_000L }).restoreJson(withExtraColumn.toString())

        val restoredPrefs = requireNotNull(targetDb.dao().conversationPreferences())
        assertEquals(45, restoredPrefs.timeoutMinutes)
        assertEquals("ENXUTO", restoredPrefs.stylePresetId)
        assertNotNull(targetDb.rides().ride("ride-closed"))
        assertNotNull(targetDb.rides().ride("ride-open"))
    }

    @Test
    fun eraseLeavesEveryTableEmpty() = withDatabase { db ->
        seedRichBase(db)
        db.passengers().insertErasedClient(ErasedClientEntity("cli-erased", baseNow))
        db.dao().insertEvent(InboundEventEntity("ev-1", baseNow))
        db.dao().enqueue(OutboxEntity("out-1", chatMaria, "Oi", "reply:ev-1"))
        RoomTalkStore(db).save(
            conversationId = chatMaria,
            clientId = "cli-1",
            talk = StoredTalk(
                state = TalkState(orderKey = "ride-sess"),
                screenOutboxId = null,
                updatedAt = baseNow,
            ),
            now = baseNow,
        )

        LocalDataTransfer(db).erase()

        val userTables = listUserTables(db)
        assertTrue("Esperava tabelas de usuário em sqlite_master", userTables.isNotEmpty())
        for (table in userTables.filter { it != "erased_clients" }) {
            assertEquals("Tabela $table deveria estar vazia após erase()", 0, countTableRows(db, table))
        }
        // A lápide sobrevive ao "Apagar dados": só id e data, sem dado pessoal.
        assertEquals(listOf("cli-erased"), db.passengers().erasedClients().map { it.clientId })
    }

    @Test
    fun baseSettingsWithOtherSingletonIsRejectedWithoutTouchingDb() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val tampered = JSONObject(transfer.exportJson())
        tampered.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0).put("singleton", 2)
        val error = runCatching { transfer.restoreJson(tampered.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
        assertNotNull(db.rides().ride("ride-closed"))
        assertNotNull(db.base().settings())
    }

    @Test
    fun tombstoneOfClientMissingFromBackupSurvivesRestore() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val backup = transfer.exportJson()
        db.passengers().insertErasedClient(ErasedClientEntity("cli-fora-da-copia", baseNow))
        transfer.restoreJson(backup)
        assertTrue(db.passengers().erasedClients().any { it.clientId == "cli-fora-da-copia" })
    }

    @Test
    fun insertionFailureRollsBackDeletionAndTombstones() = withDatabase { db ->
        seedRichBase(db)
        db.passengers().insertErasedClient(ErasedClientEntity("cli-tombstone", baseNow))
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        db.dao().enqueue(OutboxEntity("old-out", chatMaria, "Preservar", "k-old"))

        val backup = JSONObject(LocalDataTransfer(db, now = { baseNow }).exportJson())
        backup.getJSONObject("tables").getJSONArray("clients").getJSONObject(0).put("name", "Rejected fixture")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_restore BEFORE INSERT ON clients " +
                "WHEN NEW.name='Rejected fixture' BEGIN SELECT RAISE(ABORT, 'restore fixture failure'); END",
        )

        val failure = runCatching { LocalDataTransfer(db, now = { baseNow }).restoreJson(backup.toString()) }
            .exceptionOrNull()
        assertTrue("Falha deliberada na inserção deve propagar", failure is SQLiteConstraintException)
        assertEquals("Maria Teste", db.dao().client("cli-1")?.name)
        assertNotNull(db.rides().ride("ride-closed"))
        assertEquals(false, db.dao().settingsValue()?.paused)
        assertEquals("old-out", db.dao().outboxMessages().single().id)
        assertEquals(
            listOf(ErasedClientEntity("cli-tombstone", baseNow)),
            db.passengers().erasedClients(),
        )
    }

    @Test(timeout = 30_000)
    fun streamingValidationRejectsLimitsAndConvertsOutOfMemoryError() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val valid = transfer.exportJson()

        // 1) Stream acima de 25 MB.
        // Um único texto gigante: o limite de bytes tem de disparar antes de qualquer validação de linha.
        val prefix = """{"application":"Mototáxi em Dia","databaseVersion":1,"exportedAt":"2026-12-18T23:00:00Z","tables":{"clients":[{"id":"c","name":"""".toByteArray(Charsets.UTF_8)
        val chunk = "a".repeat(4000).toByteArray(Charsets.UTF_8)
        val oversizedStream = object : InputStream() {
            private var emitted = 0L
            private var prefixPos = 0
            private var chunkPos = 0

            override fun read(): Int {
                val single = ByteArray(1)
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (emitted > LocalDataTransfer.MAX_RESTORE_BYTES.toLong() + 1024L) return -1
                if (prefixPos < prefix.size) {
                    val n = minOf(len, prefix.size - prefixPos)
                    System.arraycopy(prefix, prefixPos, b, off, n)
                    prefixPos += n
                    emitted += n
                    return n
                }
                val n = minOf(len, chunk.size - chunkPos)
                System.arraycopy(chunk, chunkPos, b, off, n)
                chunkPos = (chunkPos + n) % chunk.size
                emitted += n
                return n
            }
        }
        val sizeError = runCatching { transfer.validateBackupStream(oversizedStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(sizeError)
        assertEquals(BackupValidationError.FILE_TOO_LARGE, sizeError!!.error)

        // 2) Excesso de registros (> 60.000).
        val many = buildBackupWithManyClients(valid, LocalDataTransfer.MAX_RESTORE_RECORDS + 1)
        val recordsError = runCatching { transfer.validateBackup(many) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(recordsError)
        assertEquals(BackupValidationError.TOO_MANY_RECORDS, recordsError!!.error)

        // 3) OutOfMemoryError no stream vira BackupValidationException(OUT_OF_MEMORY).
        val oomStream = object : InputStream() {
            override fun read(): Int = throw OutOfMemoryError("simulated OOM")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw OutOfMemoryError("simulated OOM")
        }
        val oomError = runCatching { transfer.validateBackupStream(oomStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(oomError)
        assertEquals(BackupValidationError.OUT_OF_MEMORY, oomError!!.error)

        val readOomError = runCatching { LocalDataTransfer.readBackupStream(oomStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(readOomError)
        assertEquals(BackupValidationError.OUT_OF_MEMORY, readOomError!!.error)

        assertEquals(EXPORT_OUT_OF_MEMORY_MESSAGE, exportBackupFailureMessage(OutOfMemoryError("oom")))
        assertEquals(EXPORT_ERROR_MESSAGE, exportBackupFailureMessage(IOException("disk")))

        // Nada foi alterado no banco.
        assertNotNull(db.rides().ride("ride-closed"))
        assertNotNull(db.rides().ride("ride-open"))
    }

    @Test(timeout = 30_000)
    fun restoreAndEraseHoldMaintenanceLockEvenIfCallerIsCancelled() = withDatabase { db ->
        withTimeout(15_000) {
            seedRichBase(db)
            val transfer = LocalDataTransfer(db, now = { baseNow })
            val backup = transfer.exportJson()
            transfer.erase()
            assertNull(db.dao().client("cli-1"))

            DataMaintenanceLock.processingMutex.lock()
            val restoreJob = launch(Dispatchers.IO) { transfer.restoreJson(backup) }
            try {
                var tries = 0
                while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                    Thread.sleep(5)
                }
                assertTrue(DataMaintenanceLock.isMaintenanceActive)
                assertNull(DataMaintenanceLock.withProcessingIfIdle { "nao-deve-rodar" })
                restoreJob.cancel()
            } finally {
                DataMaintenanceLock.processingMutex.unlock()
            }
            restoreJob.join()
            assertFalse(DataMaintenanceLock.isMaintenanceActive)
            assertNotNull(db.dao().client("cli-1"))
            assertNotNull(db.rides().ride("ride-closed"))

            DataMaintenanceLock.processingMutex.lock()
            val eraseJob = launch(Dispatchers.IO) { transfer.erase() }
            try {
                var tries = 0
                while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                    Thread.sleep(5)
                }
                assertTrue(DataMaintenanceLock.isMaintenanceActive)
                assertNull(DataMaintenanceLock.withProcessingIfIdle { "nao-deve-rodar" })
                eraseJob.cancel()
            } finally {
                DataMaintenanceLock.processingMutex.unlock()
            }
            eraseJob.join()
            assertFalse(DataMaintenanceLock.isMaintenanceActive)
            assertNull(db.dao().client("cli-1"))
            assertNull(db.rides().ride("ride-closed"))
        }
    }

    @Test(timeout = 30_000)
    fun exportAndRestoreUriHelpersHandleFailuresAndOomSafely() = withDatabase { db ->
        seedRichBase(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val existingContent = """{"application":"Mototáxi em Dia","existing":"copia-antiga"}"""
        val existingFile = File(context.cacheDir, "existing-v1-${System.nanoTime()}.json")
        existingFile.writeText(existingContent, Charsets.UTF_8)
        val existingUri = Uri.fromFile(existingFile)

        try {
            // Falha real do SQLite durante exportToStream não abre nem apaga o arquivo existente.
            val brokenDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            try {
                seedRichBase(brokenDb)
                brokenDb.openHelper.writableDatabase.execSQL("DROP TABLE rides")
                val failure = runCatching {
                    exportBackupToUri(
                        context = context,
                        db = brokenDb,
                        uri = existingUri,
                        openOutputStream = { _, _ -> error("não deveria abrir o destino") },
                        deleteDocument = { _, _ -> error("não deveria apagar o arquivo antigo") },
                    )
                }.exceptionOrNull()
                assertTrue(failure is SQLiteException)
                assertEquals(existingContent, existingFile.readText(Charsets.UTF_8))
            } finally {
                brokenDb.close()
            }

            // Exportação bem-sucedida grava o arquivo v1.
            val summary = exportBackupToUri(
                context = context,
                db = db,
                uri = existingUri,
                openOutputStream = { _, _ -> FileOutputStream(existingFile) },
                deleteDocument = { _, _ -> error("sucesso não pode apagar o destino") },
            )
            assertTrue(summary.supportsRestore)
            assertNull(summary.ridesFromEpochMs)
            val written = JSONObject(existingFile.readText(Charsets.UTF_8))
            assertEquals("Mototáxi em Dia", written.getString("application"))
            assertEquals(1, written.getInt("databaseVersion"))

            // OOM dentro da transação de restoreBackupFromUri faz rollback e mantém o banco intacto.
            val bytes = existingFile.readBytes()
            val targetUri = Uri.parse("content://barberflow.test/document/v1-restore.json")
            var paused = false
            var cleared = false
            val txOom = runCatching {
                restoreBackupFromUri(
                    context = context,
                    db = db,
                    uri = targetUri,
                    openInputStream = { _, _ -> ByteArrayInputStream(bytes) },
                    pauseBeforeWrite = { paused = true },
                    restoreValidated = { validated ->
                        LocalDataTransfer(db, context = context).restoreValidated(
                            validated = validated,
                            beforeTransactionCommit = { throw OutOfMemoryError("oom na transação") },
                        )
                    },
                    clearPreferences = { cleared = true },
                )
            }.exceptionOrNull() as? BackupValidationException
            assertNotNull(txOom)
            assertEquals(BackupValidationError.OUT_OF_MEMORY, txOom!!.error)
            assertTrue(paused)
            assertFalse(cleared)
            assertFalse(DataMaintenanceLock.isMaintenanceActive)

            // Falha de escrita após abrir destino já truncado apaga o documento.
            val deletedUris = mutableListOf<Uri>()
            val writeFailure = runCatching {
                exportBackupToUri(
                    context = context,
                    db = db,
                    uri = targetUri,
                    openOutputStream = { _, _ ->
                        object : OutputStream() {
                            override fun write(b: Int) = throw IOException("No space left")
                            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("No space left")
                        }
                    },
                    deleteDocument = { _, uri ->
                        deletedUris += uri
                        true
                    },
                )
            }.exceptionOrNull()
            assertTrue(writeFailure is IOException)
            assertEquals(listOf(targetUri), deletedUris)
        } finally {
            existingFile.delete()
        }
    }

    @Test(timeout = 30_000)
    fun eraseAllLocalDataWaitsForLockAndClearsMessagingSettings() = withDatabase { db ->
        withTimeout(15_000) {
            seedRichBase(db)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val messaging = MessagingSettings(context)
            try {
                messaging.clearLocalData()
                messaging.operationalEnabled = true
                messaging.paused = false
                assertTrue(messaging.claimOperationalReply(chatMaria, 100_000L, generation = 1L))

                DataMaintenanceLock.processingMutex.lock()
                val eraseJob = async(Dispatchers.IO) {
                    eraseAllLocalData(
                        pauseBeforeWrite = { messaging.paused = true },
                        erase = { LocalDataTransfer(db).erase(context) },
                        clearPreferences = { messaging.clearLocalData() },
                    )
                }
                try {
                    var tries = 0
                    while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                        Thread.sleep(5)
                    }
                    assertTrue(DataMaintenanceLock.isMaintenanceActive)
                    assertTrue(messaging.operationalEnabled)
                    assertFalse(messaging.paused)
                    messaging.recordOperationalResult(SendResult.Sent)
                } finally {
                    DataMaintenanceLock.processingMutex.unlock()
                }

                assertEquals(RestoreCompletion.COMPLETE, eraseJob.await())
                assertFalse(DataMaintenanceLock.isMaintenanceActive)
                assertNull(db.dao().client("cli-1"))
                assertNull(db.rides().ride("ride-closed"))
                assertTrue(messaging.paused)
                assertFalse(messaging.operationalEnabled)
            } finally {
                messaging.clearLocalData()
            }
        }
    }

    @Test(timeout = 30_000)
    fun restoreAndEraseNotifyMaintenanceResetHooks() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val backup = transfer.exportJson()
        var resetCalls = 0
        val hook: () -> Unit = { resetCalls++ }
        DataMaintenanceLock.addMaintenanceHook(hook)
        try {
            // Validação que falha antes de entrar em manutenção não dispara reset de memória.
            val invalid = JSONObject(backup).put("application", "Barber Flow").toString()
            assertTrue(runCatching { transfer.restoreJson(invalid) }.exceptionOrNull() is BackupValidationException)
            assertEquals(0, resetCalls)

            transfer.restoreJson(backup)
            assertEquals("restoreJson deve notificar o gancho de reset", 1, resetCalls)

            transfer.erase()
            assertEquals("erase deve notificar o gancho de reset", 2, resetCalls)
        } finally {
            DataMaintenanceLock.removeMaintenanceHook(hook)
        }
    }

    @Test
    fun exportCarriesPausedAtAndRestoreRestartsTheHourOnlyForExpiringPauses() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val dao = sourceDb.dao()
        dao.saveClient(ClientEntity("cli-3", "Terceiro", ""))
        // Pausa de 1 hora (a base respondeu), pausa que só sai com "Devolver", bloqueada, pausa manual sem passageiro e
        // pedido da base ainda sem resposta (vínculo não pausado, motivo HUMAN).
        // pausedAt a 10 minutos da cópia: ainda é uma pausa de 1 hora em andamento (uma mais velha não é restaurada).
        dao.saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = baseNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatJoao, "João", "cli-2", paused = true, lastSeenAt = baseNow, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = baseNow, blocked = true, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatManualPaused, "Manual", null, paused = true, lastSeenAt = baseNow, pausedAt = baseNow - 300_000L))
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatOrphan, "Esperando", "cli-3", paused = false, lastSeenAt = baseNow, attentionReason = "HUMAN", attentionAt = baseNow - 1L, pausedAt = 0L),
        )

        val exported = LocalDataTransfer(sourceDb, now = { baseNow }).exportJson()
        val exportedBindings = JSONObject(exported).getJSONObject("tables").getJSONArray("messaging_bindings")
        assertEquals(5, exportedBindings.length())
        for (i in 0 until exportedBindings.length()) {
            assertTrue("pausedAt entra no arquivo de cópia", exportedBindings.getJSONObject(i).has("pausedAt"))
        }

        val restoreNow = baseNow + 50_000L
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(exported)

        val restoredTemp = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertTrue(restoredTemp.paused)
        assertEquals("pausa de 1 hora recomeça a hora na restauração", restoreNow, restoredTemp.pausedAt)

        val restoredPermanent = requireNotNull(targetDb.dao().messagingBinding(chatJoao))
        assertTrue(restoredPermanent.paused)
        assertEquals("pausa que só sai com Devolver continua sem prazo", 0L, restoredPermanent.pausedAt)

        val restoredBlocked = requireNotNull(targetDb.dao().messagingBinding(chatBlocked))
        assertTrue(restoredBlocked.blocked)
        assertEquals(0L, restoredBlocked.pausedAt)

        val restoredManual = requireNotNull(targetDb.dao().messagingBinding(chatManualPaused))
        assertNull(restoredManual.clientId)
        assertEquals(restoreNow, restoredManual.pausedAt)

        // Pedido da base sem resposta volta sem pausa forçada (paused = false) e com sessão HANDOFF + menu RIDE_STATE coerentes.
        val restoredWaiting = requireNotNull(targetDb.dao().messagingBinding(chatOrphan))
        val restoredWaitingSession = requireNotNull(targetDb.dao().conversation(chatOrphan))
        val restoredWaitingMenu = requireNotNull(targetDb.menus().get(chatOrphan))
        assertFalse(restoredWaiting.paused)
        assertEquals(0L, restoredWaiting.pausedAt)
        assertEquals("HUMAN", restoredWaiting.attentionReason)
        assertEquals(TalkStep.HANDOFF.name, restoredWaitingSession.step)
        assertEquals(RoomTalkStore.KIND, restoredWaitingMenu.kind)
        assertEquals(TalkStep.HANDOFF, RoomTalkStore.decode(restoredWaitingMenu.itemsJson)?.first?.step)
        assertTrue(isWaitingForStore(restoredWaiting, restoredWaitingSession))
    }

    @Test
    fun backupFromBeforeThePauseHourTurnsEveryUnblockedPauseIntoAOneHourPause() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val dao = sourceDb.dao()
        dao.saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatJoao, "João", "cli-2", paused = false, lastSeenAt = baseNow))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = baseNow, blocked = true))

        // Cópia antiga: o campo pausedAt nem existe no arquivo.
        val oldStyle = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        val rows = oldStyle.getJSONObject("tables").getJSONArray("messaging_bindings")
        for (i in 0 until rows.length()) rows.getJSONObject(i).remove("pausedAt")

        val restoreNow = baseNow + 90_000L
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(oldStyle.toString())

        assertEquals("pausa de cópia antiga vira pausa de 1 hora", restoreNow, requireNotNull(targetDb.dao().messagingBinding(chatMaria)).pausedAt)
        assertEquals("conversa que nem estava pausada continua sem prazo", 0L, requireNotNull(targetDb.dao().messagingBinding(chatJoao)).pausedAt)
        assertEquals(0L, requireNotNull(targetDb.dao().messagingBinding(chatBlocked)).pausedAt)
    }

    @Test
    fun pausedAtThatIsNotANumberRefusesTheWholeBackupAndChangesNothing() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        sourceDb.dao().saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = 5L))
        val broken = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        broken.getJSONObject("tables").getJSONArray("messaging_bindings").getJSONObject(0).put("pausedAt", "amanhã")

        val error = runCatching { LocalDataTransfer(targetDb, now = { baseNow }).restoreJson(broken.toString()) }.exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
        assertNull(targetDb.dao().messagingBinding(chatMaria))
    }

    @Test(timeout = 30_000)
    fun `restore preserves HUMAN waiting state across processor, reminders, return by zero, owner give back and UI without reviving old draft`() = withDatabase { db ->
        seedBase(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tStart = baseNow
        val chatPediu = "wa:" + "d1".repeat(32)
        val chatAtendido = "wa:" + "d2".repeat(32)
        val chatEmCurso = "wa:" + "d3".repeat(32)

        dao.saveClient(
            ClientEntity(
                id = "cli-2",
                name = "Joao Teste",
                phone = "(34) 90000-0002",
                source = "whatsapp",
                nameConfirmed = true,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatAtendido, "Joao Teste", "cli-2", paused = false, lastSeenAt = tStart - 1_000L),
        )

        val preFake = FakeMessagingAdapter()
        val preNotices = mutableListOf<OwnerNotice>()
        var preNow = tStart
        val preProcessor = OperationalMessageProcessor(
            db = db,
            adapter = preFake,
            enabled = { true },
            now = { preNow },
            conversationEngine = rideRoomEngine(),
            onOwnerNotice = { preNotices += it },
        )

        // chatPediu monta uma corrida completa até REVIEW e depois pede a atendente da base.
        rideFlowUntilReview.forEachIndexed { idx, body ->
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatPediu,
                        OperationalIdentitySource.SHORTCUT,
                        "Maria Teste",
                        listOf(OperationalEvent("pediu-draft-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        assertEquals(TalkStep.REVIEW.name, dao.conversation(chatPediu)?.step)

        // chatEmCurso fica no meio da corrida em REVIEW, sem pedir atendimento.
        rideFlowUntilReview.forEachIndexed { idx, body ->
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatEmCurso,
                        OperationalIdentitySource.SHORTCUT,
                        "Bruno Lima",
                        listOf(OperationalEvent("curso-draft-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        assertEquals(TalkStep.REVIEW.name, dao.conversation(chatEmCurso)?.step)
        assertEquals(0, countTableRows(db, "rides"))

        preNow += 1_000L
        val tAsk = preNow
        assertEquals(
            SendResult.Sent,
            preProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("ask-maria", "atendente", tAsk, own = false)),
                ),
            ),
        )
        assertEquals(
            SendResult.Sent,
            preProcessor.process(
                OperationalBatch(
                    chatAtendido,
                    OperationalIdentitySource.SHORTCUT,
                    "Joao Teste",
                    listOf(OperationalEvent("ask-joao", "atendente", tAsk, own = false)),
                ),
            ),
        )
        assertEquals(2, preNotices.count { it is OwnerNotice.StoreRequested })
        assertEquals(TalkStep.HANDOFF.name, dao.conversation(chatPediu)?.step)
        assertEquals(TalkStep.HANDOFF.name, dao.conversation(chatAtendido)?.step)
        val decodedBeforeExport = requireNotNull(RoomTalkStore.decode(requireNotNull(db.menus().get(chatPediu)).itemsJson)).first
        assertTrue(
            "antes da cópia, chatPediu ainda tinha rascunho na sessão HANDOFF",
            decodedBeforeExport.draft.pickup.isNotBlank() && decodedBeforeExport.draft.dropoff.isNotBlank(),
        )

        val tExport = tAsk + 120_000L
        val tRestore = tExport + 60_000L
        val exported = LocalDataTransfer(db, now = { tExport }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { tRestore })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        // Efeito observável no processador real: chatPediu continua esperando a base (lembrete uma vez, sem aviso repetido, sem retomar rascunho).
        val postFake = FakeMessagingAdapter()
        val postNotices = mutableListOf<OwnerNotice>()
        var postNow = tRestore + 20_000L
        val postProcessor = OperationalMessageProcessor(
            db = db,
            adapter = postFake,
            enabled = { true },
            now = { postNow },
            conversationEngine = rideRoomEngine(),
            onOwnerNotice = { postNotices += it },
        )
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-1", "tem alguém aí?", postNow, own = false)),
                ),
            ),
        )
        assertEquals(listOf(chatPediu to HumanWaiting.reminder(true)), postFake.sent)
        assertTrue("não pode avisar a dona de novo para atendimento já em andamento", postNotices.none { it is OwnerNotice.StoreRequested })
        assertEquals(tAsk, dao.conversation(chatPediu)?.updatedAt)
        assertEquals(tAsk, dao.messagingBinding(chatPediu)?.attentionAt)

        // Estado do vínculo, cartão "Esperando atendimento", selo e coerência sessão + menu RIDE_STATE.
        val restoredPediuBinding = requireNotNull(dao.messagingBinding(chatPediu))
        val restoredPediuSession = requireNotNull(dao.conversation(chatPediu))
        val restoredPediuMenu = requireNotNull(db.menus().get(chatPediu))
        assertFalse("vínculo não pausado na origem volta sem pausa forçada", restoredPediuBinding.paused)
        assertEquals(0L, restoredPediuBinding.pausedAt)
        assertEquals("HUMAN", restoredPediuBinding.attentionReason)
        assertEquals(TalkStep.HANDOFF.name, restoredPediuSession.step)
        assertEquals(RoomTalkStore.KIND, restoredPediuMenu.kind)
        val decodedPediu = requireNotNull(RoomTalkStore.decode(restoredPediuMenu.itemsJson)).first
        assertEquals(TalkStep.HANDOFF, decodedPediu.step)
        assertEquals(restoredPediuSession.orderKey, decodedPediu.orderKey)
        assertTrue("rascunho antigo não pode sobreviver dentro do HANDOFF restaurado", decodedPediu.draft.pickup.isEmpty() && decodedPediu.draft.dropoff.isEmpty())
        assertTrue(isWaitingForStore(restoredPediuBinding, restoredPediuSession))

        val waitingAfter = waitingForStore(
            bindings = dao.messagingBindings().first(),
            sessions = dao.conversations().first(),
            clients = dao.clients().first(),
            now = postNow,
        )
        assertEquals(setOf(chatPediu, chatAtendido), waitingAfter.map { it.conversationId }.toSet())
        assertEquals(tAsk, waitingAfter.first { it.conversationId == chatPediu }.requestedAt)
        val estadoPediu = estadoDaConversa(
            binding = restoredPediuBinding,
            session = restoredPediuSession,
            shared = emptySet(),
            now = postNow,
            roboGeralLigado = true,
        )
        assertEquals(ConversaEstado.PediuAtendimento(voltaEm = null), estadoPediu)
        assertEquals("Pediu atendimento", estadoPediu.seloComVoce())

        // Dentro dos 10 minutos, nova mensagem fica calada e não repete aviso ao dono.
        postNow += 5_000L
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-2", "atendente", postNow, own = false)),
                ),
            ),
        )
        assertEquals(1, postFake.sent.size)
        assertTrue("novo 'atendente' em HANDOFF não repete aviso ao dono", postNotices.none { it is OwnerNotice.StoreRequested })

        // "0" devolve ao robô, mostra o menu principal e "1" abre o pedido de corrida sem ressuscitar o rascunho antigo.
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-0", "0", postNow, own = false)),
                ),
            ),
        )
        assertEquals(2, postFake.sent.size)
        assertNotEquals(HumanWaiting.reminder(true), postFake.sent.last().second)
        assertEquals(TalkStep.MENU.name, dao.conversation(chatPediu)?.step)
        assertNull(dao.messagingBinding(chatPediu)?.attentionReason)
        assertTrue(postNotices.any { it is OwnerNotice.LeftWaiting && it.conversationId == chatPediu })
        assertTrue(postNotices.none { it is OwnerNotice.StoreRequested })

        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-ride", "1", postNow, own = false)),
                ),
            ),
        )
        assertEquals(TalkStep.ASK_PICKUP.name, dao.conversation(chatPediu)?.step)
        assertEquals("rascunho antigo nunca vira corrida", 0, countTableRows(db, "rides"))

        // "Já atendi, devolver ao robô" funciona na outra conversa restaurada em HANDOFF.
        assertEquals(
            ReturnToRobotResult.RETURNED,
            ConversationBindings(db).returnToRobot(chatAtendido, requireWaitingForStore = true, now = postNow + 1_000L),
        )
        assertNull(dao.conversation(chatAtendido))
        assertNull(db.menus().get(chatAtendido))
        assertTrue(
            waitingForStore(
                bindings = dao.messagingBindings().first(),
                sessions = dao.conversations().first(),
                clients = dao.clients().first(),
                now = postNow + 2_000L,
            ).isEmpty(),
        )

        // Rascunho em andamento antigo (REVIEW sem HANDOFF) não ressuscita: mandar "1" começa do menu, sem gravar corrida.
        assertNull(dao.conversation(chatEmCurso))
        assertNull(db.menus().get(chatEmCurso))
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatEmCurso,
                    OperationalIdentitySource.SHORTCUT,
                    "Bruno Lima",
                    listOf(OperationalEvent("curso-pos", "1", postNow, own = false)),
                ),
            ),
        )
        assertEquals(TalkStep.MENU.name, dao.conversation(chatEmCurso)?.step)
        assertEquals("corrida antiga em REVIEW não pode confirmar após restaurar", 0, countTableRows(db, "rides"))
    }

    @Test(timeout = 30_000)
    fun `restore preserves LOOP handoff state across processor, UI and owner return without reviving old draft`() = withDatabase { db ->
        seedBase(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tStart = baseNow
        val chatLoop = "wa:" + "d4".repeat(32)
        dao.saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "(34) 90000-0001",
                source = "whatsapp",
                nameConfirmed = true,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatLoop, "Maria Teste", "cli-1", paused = false, lastSeenAt = tStart - 1_000L),
        )

        val preFake = FakeMessagingAdapter()
        var preNow = tStart
        val preProcessor = OperationalMessageProcessor(
            db = db,
            adapter = preFake,
            enabled = { true },
            now = { preNow },
            conversationEngine = rideRoomEngine(),
        )
        for ((idx, body) in listOf("oi", "??", "???", "????").withIndex()) {
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatLoop,
                        OperationalIdentitySource.SHORTCUT,
                        "Maria Teste",
                        listOf(OperationalEvent("loop-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        val tLoop = preNow
        assertEquals(TalkStep.HANDOFF.name, dao.conversation(chatLoop)?.step)
        assertEquals("LOOP", dao.messagingBinding(chatLoop)?.attentionReason)
        assertFalse(requireNotNull(dao.messagingBinding(chatLoop)).paused)

        val tExport = tLoop + 60_000L
        val tRestore = tExport + 60_000L
        val exported = LocalDataTransfer(db, now = { tExport }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { tRestore })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        // Comportamento no processador real: robô fica calado (mesmo com paused = false, graças à sessão HANDOFF + menu RIDE_STATE).
        val postFake = FakeMessagingAdapter()
        var postNow = tRestore + 10_000L
        val postProcessor = OperationalMessageProcessor(
            db = db,
            adapter = postFake,
            enabled = { true },
            now = { postNow },
            conversationEngine = rideRoomEngine(),
        )
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-after-1", "oi", postNow, own = false)),
                ),
            ),
        )
        postNow += 5_000L
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-after-0", "0", postNow, own = false)),
                ),
            ),
        )
        assertTrue("LOOP restaurado mantém o robô calado dentro da hora", postFake.sent.isEmpty())

        val restoredBinding = requireNotNull(dao.messagingBinding(chatLoop))
        val restoredSession = requireNotNull(dao.conversation(chatLoop))
        val restoredMenu = requireNotNull(db.menus().get(chatLoop))
        assertFalse(restoredBinding.paused)
        assertEquals(0L, restoredBinding.pausedAt)
        assertEquals("LOOP", restoredBinding.attentionReason)
        assertEquals(tLoop, restoredBinding.attentionAt)
        assertEquals(TalkStep.HANDOFF.name, restoredSession.step)
        assertEquals(RoomTalkStore.KIND, restoredMenu.kind)
        assertEquals(TalkStep.HANDOFF, RoomTalkStore.decode(restoredMenu.itemsJson)?.first?.step)
        assertFalse(isWaitingForStore(restoredBinding, restoredSession))
        assertTrue(
            waitingForStore(
                bindings = dao.messagingBindings().first(),
                sessions = dao.conversations().first(),
                clients = dao.clients().first(),
                now = postNow,
            ).isEmpty(),
        )
        val estadoLoop = estadoDaConversa(restoredBinding, restoredSession, emptySet(), postNow, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(tLoop + PAUSE_AUTO_RESUME_MS), estadoLoop)
        assertEquals("O robô não entendeu", estadoLoop.seloComVoce())

        // Dona devolve a conversa ao robô e a próxima mensagem volta ao menu normal.
        assertEquals(
            ReturnToRobotResult.RETURNED,
            ConversationBindings(db).returnToRobot(chatLoop, requireWaitingForStore = false, now = postNow + 1_000L),
        )
        assertNull(dao.conversation(chatLoop))
        assertNull(db.menus().get(chatLoop))
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-resumed", "oi", postNow, own = false)),
                ),
            ),
        )
        assertEquals(1, postFake.sent.size)
        assertEquals(TalkStep.MENU.name, dao.conversation(chatLoop)?.step)
    }

    @Test(timeout = 30_000)
    fun `restored old loop breaker answers the next message and never the ones from before the restore`() = withDatabase { db ->
        seedBase(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))
        val t0 = baseNow
        val chatOld = "wa:" + "e7".repeat(32)
        dao.saveClient(
            ClientEntity("cli-old", "Marina Teste", "(34) 90000-0001", nameConfirmed = true),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatOld, "Marina Teste", "cli-old", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        val tRestore = t0 + 3 * PAUSE_AUTO_RESUME_MS
        val exported = LocalDataTransfer(db, now = { tRestore - 10 * 60_000L }).exportJson()
        LocalDataTransfer(db, now = { tRestore }).restoreJson(exported)

        val fake = FakeMessagingAdapter()
        var now = tRestore + 10_000L
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { now },
            conversationEngine = rideRoomEngine(),
        )
        suspend fun arrives(vararg events: OperationalEvent) = processor.process(
            OperationalBatch(chatOld, OperationalIdentitySource.SHORTCUT, "Marina Teste", events.toList()),
        )
        val before = OperationalEvent("old-1", "oi", tRestore - 120_000L, own = false)
        arrives(before)
        assertTrue("mensagem de antes da restauração: ${fake.sent}", fake.sent.isEmpty())

        now += 5_000L
        assertEquals(SendResult.Sent, arrives(before, OperationalEvent("old-2", "oi", now, own = false)))
        assertEquals(1, fake.sent.size)
    }

    @Test(timeout = 30_000)
    fun `restore handles HANDOFF edge cases for legacy backups without pausedAt, expired pauses, blocked chats, future timestamps and erased clients`() = withDatabase { db ->
        seedBase(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val t0 = baseNow
        val exportNow = t0 + 2 * PAUSE_AUTO_RESUME_MS
        val restoreNow = exportNow + 60_000L

        val clients = listOf(
            ClientEntity("c-maria", "Maria Teste", "(34) 90000-0001", nameConfirmed = true),
            ClientEntity("c-joao", "Joao Teste", "(34) 90000-0002", nameConfirmed = true),
            ClientEntity("c-bruno", "Bruno Lima", "", nameConfirmed = true),
            ClientEntity("c-renato", "Renato Dias", "", nameConfirmed = true),
            ClientEntity("c-rodrigo", "Rodrigo Alves", "", nameConfirmed = true),
            ClientEntity("c-felipe", "Felipe Ramos", "", nameConfirmed = true),
            ClientEntity("c-diego", "Diego Costa", "", nameConfirmed = true),
        )
        clients.forEach { dao.saveClient(it) }

        val chatLegadoAberto = "wa:" + "d5".repeat(32)
        val chatLegadoLimite = "wa:" + "d6".repeat(32)
        val chatLegadoRespondido = "wa:" + "d7".repeat(32)
        val chatVencida = "wa:" + "d8".repeat(32)
        val chatBloqueado = "wa:" + "d9".repeat(32)
        val chatFuturo = "wa:" + "da".repeat(32)
        val chatApagadoDepois = "wa:" + "db".repeat(32)

        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoAberto, "Maria Teste", "c-maria", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoLimite, "Joao Teste", "c-joao", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoRespondido, "Bruno Lima", "c-bruno", paused = true, lastSeenAt = t0, invalidStreak = 0, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatVencida, "Renato Dias", "c-renato", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBloqueado, "Rodrigo Alves", "c-rodrigo", paused = true, lastSeenAt = t0, blocked = true, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatFuturo, "Felipe Ramos", "c-felipe", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = restoreNow + 3_600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatApagadoDepois, "Diego Costa", "c-diego", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0))

        // Cópia antiga: remove `pausedAt` nas três conversas legadas (sem exportar `conversation_sessions`).
        val root = JSONObject(LocalDataTransfer(db, now = { exportNow }).exportJson())
        val bindingsArr = root.getJSONObject("tables").getJSONArray("messaging_bindings")
        for (i in 0 until bindingsArr.length()) {
            val row = bindingsArr.getJSONObject(i)
            if (row.getString("conversationId") in setOf(chatLegadoAberto, chatLegadoLimite, chatLegadoRespondido)) {
                row.remove("pausedAt")
            }
        }

        // Passageiro apagado por LGPD no aparelho DEPOIS da cópia: lápide sobrevive e nunca cria sessão HANDOFF fantasma.
        erasePassenger(db, "c-diego", exportNow + 10_000L, byOwner = true)
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(root.toString())

        // 1) Cópia antiga sem pausedAt: HUMAN aberto volta esperando com paused = false e devolve com "0".
        val legadoAberto = requireNotNull(dao.messagingBinding(chatLegadoAberto))
        val legadoAbertoSession = requireNotNull(dao.conversation(chatLegadoAberto))
        assertFalse(legadoAberto.paused)
        assertEquals(0L, legadoAberto.pausedAt)
        assertEquals(TalkStep.HANDOFF.name, legadoAbertoSession.step)
        assertNotNull(db.menus().get(chatLegadoAberto))
        assertTrue(isWaitingForStore(legadoAberto, legadoAbertoSession))

        // 2) Cópia antiga sem pausedAt: pedido de atendimento pausado por limite (invalidStreak >= 3) continua sem prazo (pausedAt = 0).
        val legadoLimite = requireNotNull(dao.messagingBinding(chatLegadoLimite))
        val legadoLimiteSession = requireNotNull(dao.conversation(chatLegadoLimite))
        assertTrue(legadoLimite.paused)
        assertEquals(0L, legadoLimite.pausedAt)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, legadoLimite.invalidStreak)
        assertEquals(TalkStep.HANDOFF.name, legadoLimiteSession.step)
        assertEquals(
            ConversaEstado.PediuAtendimento(voltaEm = null),
            estadoDaConversa(legadoLimite, legadoLimiteSession, emptySet(), restoreNow + 1_000L, roboGeralLigado = true),
        )

        // 3) Cópia antiga sem pausedAt: pausa comum sobre atendimento vira pausa de 1 hora a partir da restauração.
        val legadoRespondido = requireNotNull(dao.messagingBinding(chatLegadoRespondido))
        assertTrue(legadoRespondido.paused)
        assertEquals(restoreNow, legadoRespondido.pausedAt)
        assertEquals(TalkStep.HANDOFF.name, dao.conversation(chatLegadoRespondido)?.step)

        // 4) Pausa já vencida volta ao robô sem sessão/menu e o processador responde com o menu normal.
        val vencida = requireNotNull(dao.messagingBinding(chatVencida))
        assertFalse(vencida.paused)
        assertEquals(0L, vencida.pausedAt)
        assertEquals(0, vencida.invalidStreak)
        assertNull(vencida.attentionReason)
        assertNull(dao.conversation(chatVencida))
        assertNull(db.menus().get(chatVencida))

        // 5) Bloqueada continua bloqueada, sem sessão HANDOFF nem menu RIDE_STATE, e fica calada mesmo em "0".
        val bloqueado = requireNotNull(dao.messagingBinding(chatBloqueado))
        assertTrue(bloqueado.blocked)
        assertTrue(bloqueado.paused)
        assertNull(dao.conversation(chatBloqueado))
        assertNull(db.menus().get(chatBloqueado))
        assertFalse(isWaitingForStore(bloqueado, dao.conversation(chatBloqueado)))

        // 6) Hora muito no futuro cai para 0 / null em vez de mentir "Pediu agora".
        assertNull(requireNotNull(dao.messagingBinding(chatFuturo)).attentionAt)
        assertEquals(0L, requireNotNull(dao.conversation(chatFuturo)).updatedAt)

        // 7) Passageiro apagado por LGPD não ganha sessão/menu HANDOFF fantasma.
        assertNull(dao.conversation(chatApagadoDepois))
        assertNull(db.menus().get(chatApagadoDepois))
        assertNull(requireNotNull(dao.messagingBinding(chatApagadoDepois)).attentionReason)

        // Prova no processador real: vencida responde menu, bloqueada fica calada em "0", legada devolve com "0".
        val fake = FakeMessagingAdapter()
        val tMsg = restoreNow + 10_000L
        val processor = OperationalMessageProcessor(db, fake, { true }, now = { tMsg }, conversationEngine = rideRoomEngine())
        assertEquals(
            SendResult.Sent,
            processor.process(OperationalBatch(chatVencida, OperationalIdentitySource.SHORTCUT, "Renato Dias", listOf(OperationalEvent("venc-oi", "oi", tMsg, own = false)))),
        )
        assertEquals(TalkStep.MENU.name, dao.conversation(chatVencida)?.step)
        assertNotEquals(HumanWaiting.reminder(true), fake.sent.single().second)

        assertNull(
            processor.process(OperationalBatch(chatBloqueado, OperationalIdentitySource.SHORTCUT, "Rodrigo Alves", listOf(OperationalEvent("bloq-0", "0", tMsg, own = false)))),
        )
        assertEquals("bloqueada nunca responde", 1, fake.sent.size)

        assertEquals(
            SendResult.Sent,
            processor.process(OperationalBatch(chatLegadoAberto, OperationalIdentitySource.SHORTCUT, "Maria Teste", listOf(OperationalEvent("leg-0", "0", tMsg, own = false)))),
        )
        assertEquals(TalkStep.MENU.name, dao.conversation(chatLegadoAberto)?.step)
    }

    @Test(timeout = 30_000)
    fun `restore preserves loop-breaker pause reason only when binding remains paused`() = withDatabase { db ->
        seedRichBase(db)
        val dao = db.dao()
        dao.saveClient(ClientEntity("c-lucas", "Lucas Andrade", ""))
        dao.saveClient(ClientEntity("c-renato", "Renato Dias", ""))
        dao.saveClient(ClientEntity("c-bruno", "Bruno Lima", ""))
        dao.saveClient(ClientEntity("c-andre", "André Souza", ""))
        dao.saveClient(ClientEntity("c-marcos", "Marcos Silva", ""))
        dao.saveClient(ClientEntity("c-rodrigo", "Rodrigo Alves", ""))

        val t0 = baseNow
        val exportNow = t0 + 2 * PAUSE_AUTO_RESUME_MS
        val restoreNow = exportNow + 60_000L

        val chatLoop = "wa:" + "f1".repeat(32)
        val chatLoopFixo = "wa:" + "f2".repeat(32)
        val chatLoopVencido = "wa:" + "f3".repeat(32)
        val chatAtivo = "wa:" + "f4".repeat(32)
        val chatDono = "wa:" + "f5".repeat(32)
        val chatBloqueado = "wa:" + "f6".repeat(32)

        dao.saveMessagingBinding(MessagingBindingEntity(chatLoop, "Lucas Andrade", "c-lucas", paused = true, lastSeenAt = exportNow, invalidStreak = 3, pausedAt = exportNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLoopFixo, "Renato Dias", "c-renato", paused = true, lastSeenAt = exportNow, invalidStreak = 3, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLoopVencido, "Bruno Lima", "c-bruno", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatAtivo, "André Souza", "c-andre", paused = false, lastSeenAt = exportNow, invalidStreak = 2, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatDono, "Marcos Silva", "c-marcos", paused = true, lastSeenAt = exportNow, invalidStreak = 2, pausedAt = exportNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBloqueado, "Rodrigo Alves", "c-rodrigo", paused = true, lastSeenAt = exportNow, blocked = true, invalidStreak = 3, pausedAt = 0L))

        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { restoreNow })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        val loop = requireNotNull(dao.messagingBinding(chatLoop))
        assertTrue(loop.paused)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, loop.invalidStreak)
        assertEquals(restoreNow, loop.pausedAt)
        val estadoLoop = estadoDaConversa(loop, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(restoreNow + PAUSE_AUTO_RESUME_MS), estadoLoop)
        assertEquals("O robô não entendeu", estadoLoop.seloComVoce())

        val loopFixo = requireNotNull(dao.messagingBinding(chatLoopFixo))
        assertTrue(loopFixo.paused)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, loopFixo.invalidStreak)
        assertEquals(0L, loopFixo.pausedAt)
        val estadoFixo = estadoDaConversa(loopFixo, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(null), estadoFixo)
        assertEquals("O robô não entendeu", estadoFixo.seloComVoce())

        val vencido = requireNotNull(dao.messagingBinding(chatLoopVencido))
        assertFalse(vencido.paused)
        assertEquals(0, vencido.invalidStreak)
        assertEquals(0L, vencido.pausedAt)

        val ativo = requireNotNull(dao.messagingBinding(chatAtivo))
        assertFalse(ativo.paused)
        assertEquals(0, ativo.invalidStreak)

        val dono = requireNotNull(dao.messagingBinding(chatDono))
        assertTrue(dono.paused)
        assertEquals(0, dono.invalidStreak)
        assertEquals("Você respondeu", estadoDaConversa(dono, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true).seloComVoce())

        val bloqueado = requireNotNull(dao.messagingBinding(chatBloqueado))
        assertTrue(bloqueado.blocked)
        assertEquals(0, bloqueado.invalidStreak)
    }

    @Test(timeout = 30_000)
    fun `restore protects new conversations from old robot echoes after preference cleanup and app reopen while still pausing on owner speech after cutoff`() = withDatabase { db ->
        seedBase(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tBackup = baseNow
        val tBefore = tBackup + 60_000L
        val tRestore = tBackup + 180_000L
        val chatNovo = "wa:" + "e1".repeat(32)
        val chatNovoPausado = "wa:" + "e2".repeat(32)
        val chatDona = "wa:" + "e3".repeat(32)
        val chatStale = "wa:" + "e4".repeat(32)

        try {
            // Exporta uma cópia MAIS VELHA, antes das conversas novas existirem.
            val olderBackup = LocalDataTransfer(db, now = { tBackup }, context = context).exportJson()

            // Antes de restaurar, o robô responde à conversa nova (o texto fica na notificação como fala própria).
            val beforeFake = FakeMessagingAdapter()
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, beforeFake, { true }, now = { tBefore }, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(chatNovo, OperationalIdentitySource.SHORTCUT, "Lucas Andrade", listOf(OperationalEvent("pre-in", "oi", tBefore, own = false))),
                ),
            )
            val robotReply = beforeFake.sent.single().second

            // Restaura a cópia mais velha e roda a limpeza real das preferências do robô.
            LocalDataTransfer(db, now = { tRestore }, context = context).restoreJson(olderBackup)
            clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }
            assertNull(dao.messagingBinding(chatNovo))
            assertTrue(dao.outboxMessages().isEmpty())

            // Mesmo com o robô ainda pausado logo após restaurar, eco anterior ao corte não pré-pausa conversa nova.
            val pausedSettings = MessagingSettings(context)
            assertTrue(pausedSettings.paused)
            val tWhilePaused = tRestore + 10_000L
            OperationalMessageProcessor(db, FakeMessagingAdapter(), { false }, now = { tWhilePaused }, settings = pausedSettings, conversationEngine = rideRoomEngine()).process(
                OperationalBatch(
                    chatNovoPausado,
                    OperationalIdentitySource.SHORTCUT,
                    "Bruno Lima",
                    listOf(
                        OperationalEvent("old-echo-paused", robotReply, tBefore, own = true),
                        OperationalEvent("in-while-paused", "oi", tWhilePaused, own = false),
                    ),
                ),
            )
            assertNull("eco velho com robô pausado não pode criar vínculo pausado", dao.messagingBinding(chatNovoPausado))

            // Controle: fala da dona DEPOIS do corte com robô pausado cria vínculo pausado preservando automationSince = 0.
            val tOwnerPaused = tRestore + 15_000L
            OperationalMessageProcessor(db, FakeMessagingAdapter(), { false }, now = { tOwnerPaused }, settings = pausedSettings, conversationEngine = rideRoomEngine()).process(
                OperationalBatch(
                    chatDona,
                    OperationalIdentitySource.SHORTCUT,
                    "Felipe Ramos",
                    listOf(OperationalEvent("owner-after-paused", "Já te respondo", tOwnerPaused, own = true)),
                ),
            )
            val donaBinding = requireNotNull(dao.messagingBinding(chatDona))
            assertTrue(donaBinding.paused)
            assertEquals("automationSince = 0 precisa continuar intacto para reconhecimento", 0L, donaBinding.automationSince)
            assertTrue(ehConversaDaDonaSemCliente(donaBinding))

            // Simula reabrir o app com novas instâncias de MessagingSettings e OperationalMessageProcessor e religar o robô.
            val reopenedSettings = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }
            val afterFake = FakeMessagingAdapter()
            val tMsg = tRestore + 30_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg }, settings = reopenedSettings, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(
                        chatNovo,
                        OperationalIdentitySource.SHORTCUT,
                        "Lucas Andrade",
                        listOf(
                            OperationalEvent("old-robot-echo", robotReply, tBefore, own = true),
                            OperationalEvent("new-client-msg", "oi", tMsg, own = false),
                        ),
                    ),
                ),
            )
            assertEquals("eco anterior à restauração não pode pausar a conversa nova", 1, afterFake.sent.size)
            assertFalse(requireNotNull(dao.messagingBinding(chatNovo)).paused)

            // Caminho de lote dispensado (recordOwnerSpeechOfStaleBatch) também respeita o corte.
            ConversationBindings(db).observe(chatStale, "Diego Costa", tMsg)
            val staleProcessor = OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg + 5_000L }, settings = reopenedSettings, conversationEngine = rideRoomEngine())
            staleProcessor.recordOwnerSpeechOfStaleBatch(
                OperationalBatch(
                    chatStale,
                    OperationalIdentitySource.SHORTCUT,
                    "Diego Costa",
                    listOf(OperationalEvent("stale-old-echo", robotReply, tBefore, own = true)),
                ),
            )
            assertFalse("eco velho em lote dispensado não pode pausar", requireNotNull(dao.messagingBinding(chatStale)).paused)
            staleProcessor.recordOwnerSpeechOfStaleBatch(
                OperationalBatch(
                    chatStale,
                    OperationalIdentitySource.SHORTCUT,
                    "Diego Costa",
                    listOf(OperationalEvent("stale-owner-after", "Já chamo o motoqueiro", tMsg + 4_000L, own = true)),
                ),
            )
            assertTrue("fala real da dona em lote dispensado depois do corte continua pausando", requireNotNull(dao.messagingBinding(chatStale)).paused)

            // Controle: fala real da dona DEPOIS do corte continua pausando normalmente no fluxo ativo.
            val tOwnerAfter = tRestore + 50_000L
            assertNull(
                OperationalMessageProcessor(db, afterFake, { true }, now = { tOwnerAfter + 1_000L }, settings = reopenedSettings, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(
                        chatNovo,
                        OperationalIdentitySource.SHORTCUT,
                        "Lucas Andrade",
                        listOf(
                            OperationalEvent("owner-after-restore", "Já vou mandar o motoqueiro", tOwnerAfter, own = true),
                            OperationalEvent("client-after-owner", "fechado", tOwnerAfter + 1_000L, own = false),
                        ),
                    ),
                ),
            )
            val pausedAfterOwner = requireNotNull(dao.messagingBinding(chatNovo))
            assertTrue("fala da dona depois do corte precisa pausar a conversa", pausedAfterOwner.paused)
            assertEquals(tOwnerAfter, pausedAfterOwner.pausedAt)
        } finally {
            MessagingSettings(context).clearLocalData()
            RobotWatchState(context).recordOwnSpeechCutoff(0L)
        }
    }

    @Test(timeout = 30_000)
    fun `erase records own-speech cutoff, clock correction discards future cutoff, and cutoff storage failure after commit keeps committed data`() = withDatabase { db ->
        seedBase(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tBefore = baseNow
        val tErase = tBefore + 60_000L
        val chatApagar = "wa:" + "e5".repeat(32)
        val chatRelogio = "wa:" + "e6".repeat(32)

        try {
            val preFake = FakeMessagingAdapter()
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, preFake, { true }, now = { tBefore }, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(chatApagar, OperationalIdentitySource.SHORTCUT, "André Souza", listOf(OperationalEvent("erase-pre", "oi", tBefore, own = false))),
                ),
            )
            val oldRobotReply = preFake.sent.single().second

            // Apagar todos os dados + limpeza real das preferências do robô grava o corte.
            assertEquals(RestoreCompletion.COMPLETE, LocalDataTransfer(db, now = { tErase }).erase(context))
            clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }

            // Reconfigura base mínima para o robô responder depois de apagar.
            seedBase(db)
            dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))
            val settingsAfterErase = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }

            val afterFake = FakeMessagingAdapter()
            val tMsg = tErase + 30_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg }, settings = settingsAfterErase, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(
                        chatApagar,
                        OperationalIdentitySource.SHORTCUT,
                        "André Souza",
                        listOf(
                            OperationalEvent("erase-old-echo", oldRobotReply, tBefore, own = true),
                            OperationalEvent("erase-new-in", "oi", tMsg, own = false),
                        ),
                    ),
                ),
            )
            assertEquals("eco anterior ao apagar tudo não pode pausar conversa nova", 1, afterFake.sent.size)
            assertFalse(requireNotNull(dao.messagingBinding(chatApagar)).paused)

            // Controle: fala da dona depois do corte de apagar tudo pausa normalmente.
            val tOwner = tErase + 45_000L
            assertNull(
                OperationalMessageProcessor(db, afterFake, { true }, now = { tOwner }, settings = settingsAfterErase, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(
                        chatApagar,
                        OperationalIdentitySource.SHORTCUT,
                        "André Souza",
                        listOf(OperationalEvent("erase-owner-after", "Oi, já te atendo", tOwner, own = true)),
                    ),
                ),
            )
            assertTrue(requireNotNull(dao.messagingBinding(chatApagar)).paused)

            // Relógio 2 horas adiantado ao apagar e depois corrigido: o corte no futuro é descartado e a fala da dona pausa.
            val tReal = tErase + 120_000L
            val tAhead = tReal + 2 * 3_600_000L
            assertEquals(RestoreCompletion.COMPLETE, LocalDataTransfer(db, now = { tAhead }).erase(context))
            seedBase(db)
            dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

            val clockSettings = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }
            val clockFake = FakeMessagingAdapter()
            val tAfterFix = tReal + 60_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, clockFake, { true }, now = { tAfterFix }, settings = clockSettings, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(chatRelogio, OperationalIdentitySource.SHORTCUT, "Renato Dias", listOf(OperationalEvent("clock-in", "oi", tAfterFix, own = false))),
                ),
            )
            val tOwnerCorrected = tAfterFix + 10_000L
            assertNull(
                OperationalMessageProcessor(db, clockFake, { true }, now = { tOwnerCorrected }, settings = clockSettings, conversationEngine = rideRoomEngine()).process(
                    OperationalBatch(
                        chatRelogio,
                        OperationalIdentitySource.SHORTCUT,
                        "Renato Dias",
                        listOf(OperationalEvent("clock-owner", "O motoqueiro já saiu", tOwnerCorrected, own = true)),
                    ),
                ),
            )
            assertTrue("corte gravado com relógio adiantado não pode ignorar fala da dona após corrigir", requireNotNull(dao.messagingBinding(chatRelogio)).paused)
            assertEquals("corte no futuro removido do disco não pode acordar quando o relógio real alcançá-lo", 0L, RobotWatchState(context).activeOwnSpeechCutoff(tAhead - 60_000L))

            // Falha ao gravar o corte DEPOIS que o banco já trocou não desfaz, não finge falha de restauração nem desfaz a pausa do robô.
            dao.saveClient(ClientEntity("c-maria", "Maria Teste", "(34) 90000-0001"))
            val backupBytes = LocalDataTransfer(db, now = { tReal + 200_000L }).exportJson().toByteArray(Charsets.UTF_8)
            dao.saveClient(ClientEntity("c-extra", "Carlos", ""))

            val watchPrefs = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
            val brokenWatch = BrokenDisk(watchPrefs)
            var undoCalled = false
            brokenWatch.breakIt()
            try {
                val restoreCompletion = restoreBackupFromUri(
                    context = context,
                    db = db,
                    uri = Uri.parse("content://barberflow.test/document/cutoff-fail.json"),
                    openInputStream = { _, _ -> ByteArrayInputStream(backupBytes) },
                    undoPauseOnFailure = { undoCalled = true },
                )
                assertEquals(RestoreCompletion.PREFERENCES_CLEANUP_PENDING, restoreCompletion)
                assertFalse("banco já trocou: nunca desfaz a pausa de manutenção", undoCalled)
                assertTrue("robô permanece pausado após restauração gravada", MessagingSettings(context).paused)
                assertNotNull("dados da cópia continuam gravados no banco", dao.client("c-maria"))
                assertNull("dado anterior foi substituído de verdade", dao.client("c-extra"))

                val eraseCompletion = LocalDataTransfer(db, now = { tReal + 210_000L }).erase(context)
                assertEquals(RestoreCompletion.PREFERENCES_CLEANUP_PENDING, eraseCompletion)
                assertNull("banco continua apagado mesmo se gravar o corte falhar", dao.client("c-maria"))
            } finally {
                brokenWatch.heal()
            }

            // Também sobrevive se a gravação do corte lançar Error (ex.: OutOfMemoryError) após o commit.
            val throwingContext = object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
                override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                    if (name == "robot_watch") throw OutOfMemoryError("oom ao gravar corte")
                    return super.getSharedPreferences(name, mode)
                }
            }
            val validated = LocalDataTransfer(db, now = { tReal + 220_000L }).validateBackupStream(ByteArrayInputStream(backupBytes))
            assertEquals(
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING,
                LocalDataTransfer(db, now = { tReal + 220_000L }).restoreValidated(validated, throwingContext),
            )
            assertNotNull(dao.client("c-maria"))
            assertEquals(
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING,
                LocalDataTransfer(db, now = { tReal + 230_000L }).erase(throwingContext),
            )
            assertNull(dao.client("c-maria"))
        } finally {
            MessagingSettings(context).clearLocalData()
            RobotWatchState(context).recordOwnSpeechCutoff(0L)
        }
    }

    @Test(timeout = 30_000)
    fun `trailing garbage after an Mototáxi em Dia backup reports corrupted data without swallowing read failure or size limit`() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val valid = transfer.exportJson()

        for (corrupted in listOf(valid + "lixo", valid + "{}", valid + " 123")) {
            val fromJson = runCatching { transfer.restoreJson(corrupted) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava BackupValidationException para lixo no fim", fromJson)
            assertEquals(BackupValidationError.CORRUPTED_DATA, fromJson!!.error)
            assertTrue(fromJson.userMessage.contains("Nada foi alterado"))

            val fromStream = runCatching {
                transfer.validateBackupStream(ByteArrayInputStream(corrupted.toByteArray(Charsets.UTF_8)))
            }.exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava BackupValidationException em streaming para lixo no fim", fromStream)
            assertEquals(BackupValidationError.CORRUPTED_DATA, fromStream!!.error)
        }
        assertEquals("Maria Teste", db.dao().client("cli-1")?.name)
        assertNotNull(db.rides().ride("ride-closed"))

        for (foreign in listOf("""{"application":"Outro App"}lixo""", """{}lixo""")) {
            val error = runCatching { transfer.validateBackup(foreign) }.exceptionOrNull() as? BackupValidationException
            assertNotNull(error)
            assertEquals(BackupValidationError.NOT_MOTOTAXI_EM_DIA, error!!.error)
        }

        // Falha de leitura após o } continua READ_FAILED (não vira CORRUPTED_DATA).
        val validBytes = valid.toByteArray(Charsets.UTF_8)
        val failingAfterEnd = object : InputStream() {
            private var pos = 0
            override fun read(): Int {
                if (pos < validBytes.size) return validBytes[pos++].toInt() and 0xFF
                throw IOException("disco caiu após o fim do JSON")
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos < validBytes.size) {
                    val n = minOf(len, validBytes.size - pos)
                    System.arraycopy(validBytes, pos, b, off, n)
                    pos += n
                    return n
                }
                throw IOException("disco caiu após o fim do JSON")
            }
        }
        val readError = runCatching { transfer.validateBackupStream(failingAfterEnd) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(readError)
        assertEquals(BackupValidationError.READ_FAILED, readError!!.error)

        // Excesso de bytes em espaços após o } continua FILE_TOO_LARGE (não vira CORRUPTED_DATA).
        val spacesChunk = ByteArray(4096) { ' '.code.toByte() }
        val oversizedAfterEnd = object : InputStream() {
            private var validPos = 0
            private var emitted = 0L
            override fun read(): Int {
                val single = ByteArray(1)
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (emitted > LocalDataTransfer.MAX_RESTORE_BYTES.toLong() + 1024L) return -1
                if (validPos < validBytes.size) {
                    val n = minOf(len, validBytes.size - validPos)
                    System.arraycopy(validBytes, validPos, b, off, n)
                    validPos += n
                    emitted += n
                    return n
                }
                val n = minOf(len, spacesChunk.size)
                System.arraycopy(spacesChunk, 0, b, off, n)
                emitted += n
                return n
            }
        }
        val sizeError = runCatching { transfer.validateBackupStream(oversizedAfterEnd) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(sizeError)
        assertEquals(BackupValidationError.FILE_TOO_LARGE, sizeError!!.error)
    }

    @Test
    fun compactJsonIsExportedAndLegacyIndentedBackupStillRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val exportNow = baseNow + 60_000L
        val restoreNow = baseNow + 120_000L

        val report = LocalDataTransfer(sourceDb, now = { exportNow }).exportReport()
        assertTrue(report.supportsRestore)
        assertNull("cópia pequena leva todas as corridas", report.ridesFromEpochMs)
        assertFalse("JSON exportado deve ser compacto, sem quebras de linha", report.json.contains('\n'))

        val indented = JSONObject(report.json).toString(2)
        assertTrue(
            "JSON compacto precisa ser menor que a versão indentada antiga",
            report.json.toByteArray(Charsets.UTF_8).size < indented.toByteArray(Charsets.UTF_8).size,
        )

        // Cópia pequena compacta restaura com o mesmo conteúdo de sempre.
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(report.json)
        assertEquals(sourceDb.base().settings(), targetDb.base().settings())
        assertEquals(sourceDb.base().hours(), targetDb.base().hours())
        assertEquals(sourceDb.base().allPlaces(), targetDb.base().allPlaces())
        assertEquals(sourceDb.rides().allDrivers(), targetDb.rides().allDrivers())
        assertEquals(sourceDb.rides().allFees(), targetDb.rides().allFees())
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.rides().ride("ride-closed"), targetDb.rides().ride("ride-closed"))
        assertEquals(sourceDb.rides().ride("ride-open"), targetDb.rides().ride("ride-open"))

        // Cópia velha indentada continua restaurando normalmente.
        val restoreTransfer = LocalDataTransfer(targetDb, now = { restoreNow + 1_000L })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(indented)
        assertEquals(sourceDb.base().allPlaces(), targetDb.base().allPlaces())
        assertEquals(sourceDb.rides().allDrivers(), targetDb.rides().allDrivers())
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.rides().ride("ride-closed"), targetDb.rides().ride("ride-closed"))
        assertEquals(sourceDb.rides().ride("ride-open"), targetDb.rides().ride("ride-open"))
    }

    @Test(timeout = 30_000)
    fun oversizedBackupByRecordsPrunesOldClosedRidesWithTenPercentHeadroomAndRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        bumpSeededRideNumbers(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        // Dados protegidos fora de rides: passageiro antigo, lápide, bloqueado e marca da dona.
        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Marcos Silva", "(34) 90000-0010"))
        sourceDb.passengers().insertErasedClient(ErasedClientEntity("cli-apagado-antigo", exportNow - 200L * dayMs))
        sourceDb.dao().saveMessagingBinding(
            MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = exportNow, blocked = true),
        )
        sourceDb.dao().insertEvent(InboundEventEntity("solta:$chatMaria", exportNow - 10_000L))

        // 20 grupos antigos encerrados de cli-1 (2 motos cada = 40 registros podáveis, de 180d até 123d atrás).
        for (i in 0 until 20) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            val status = if (i % 2 == 0) RideStatus.DONE.name else RideStatus.CANCELLED.name
            for (bikeIndex in 0..1) {
                insertRawRide(
                    db = sourceDb,
                    id = "ride-old-$i-$bikeIndex",
                    number = 10 + i * 2 + bikeIndex,
                    groupKey = "g-old-$i",
                    bikeIndex = bikeIndex,
                    passengerId = "cli-1",
                    status = status,
                    createdAt = createdAt,
                    finishedAt = createdAt,
                )
            }
        }

        // Corridas protegidas: aberta antiga, última não cancelada de cli-antigo, e recentes por finishedAt, calledAt e createdAt.
        insertRawRide(
            db = sourceDb,
            id = "ride-open-old",
            number = 50,
            passengerId = "cli-1",
            status = RideStatus.WAITING.name,
            createdAt = exportNow - 150L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-last-antigo",
            number = 51,
            passengerId = "cli-antigo",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 130L * dayMs,
            finishedAt = exportNow - 130L * dayMs,
        )
        // Cancelada de 110 dias atrás para cli-antigo: NÃO substitui a última não cancelada (130d) e pode ser podada.
        insertRawRide(
            db = sourceDb,
            id = "ride-cancelled-antigo",
            number = 52,
            passengerId = "cli-antigo",
            status = RideStatus.CANCELLED.name,
            createdAt = exportNow - 110L * dayMs,
            finishedAt = exportNow - 110L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-finished-85d",
            number = 53,
            passengerId = "cli-1",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 95L * dayMs,
            finishedAt = exportNow - 85L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-called-88d",
            number = 54,
            passengerId = "cli-1",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 96L * dayMs,
            calledAt = exportNow - 88L * dayMs,
            finishedAt = exportNow - 94L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-recent-89d",
            number = 55,
            passengerId = "cli-1",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 89L * dayMs,
            finishedAt = exportNow - 89L * dayMs,
        )

        val sourceRidesBefore = countTableRows(sourceDb, "rides")

        // 26 protegidos + 41 podáveis = 67 registros; alvo 90% de 50 = 45 -> precisa podar 11 grupos de 2 motos (22 registros).
        val maxRecords = 50
        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreRecords = maxRecords,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        // O encolhimento é só no arquivo: nada é apagado do celular.
        assertEquals(sourceRidesBefore, countTableRows(sourceDb, "rides"))

        assertTrue("cópia podada deve caber na restauração", summary.supportsRestore)
        assertTrue(
            "deve sobrar ao menos 10% de folga em registros (veio ${summary.restorableRecordCount})",
            summary.restorableRecordCount <= (maxRecords * 9L) / 10L,
        )
        assertEquals(exportNow - (180L - 11L * 3L) * dayMs, summary.ridesFromEpochMs)

        // Restaura respeitando o mesmo limite reduzido.
        LocalDataTransfer(targetDb, now = { restoreNow }, maxRestoreRecords = maxRecords).restoreJson(json)

        // Os 11 grupos mais velhos saíram inteiros (ambas as motos).
        for (i in 0 until 11) {
            assertNull("ride-old-$i-0 devia ter sido podada", targetDb.rides().ride("ride-old-$i-0"))
            assertNull("ride-old-$i-1 devia ter sido podada", targetDb.rides().ride("ride-old-$i-1"))
        }
        // Os 9 grupos mais novos do lote e a cancelada de 110 dias ficaram intactos.
        for (i in 11 until 20) {
            assertNotNull("ride-old-$i-0 devia ter ficado", targetDb.rides().ride("ride-old-$i-0"))
            assertNotNull("ride-old-$i-1 devia ter ficado", targetDb.rides().ride("ride-old-$i-1"))
        }
        assertNotNull(targetDb.rides().ride("ride-cancelled-antigo"))

        // A data mostrada à base é verdadeira: toda corrida que ficou de fora é de antes desse dia.
        val shownDate = LocalDate.parse(
            Regex("\\d{2}/\\d{2}/\\d{4}").find(exportBackupFeedback(summary, saoPauloZone).first)!!.value,
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        )
        for (i in 0 until 11) {
            val createdAt = requireNotNull(sourceDb.rides().ride("ride-old-$i-0")).createdAt
            assertTrue(Instant.ofEpochMilli(createdAt).atZone(saoPauloZone).toLocalDate().isBefore(shownDate))
        }

        // Nada protegido ficou de fora.
        assertEquals(sourceDb.base().allPlaces(), targetDb.base().allPlaces())
        assertEquals(sourceDb.base().hours(), targetDb.base().hours())
        assertEquals(sourceDb.rides().allDrivers(), targetDb.rides().allDrivers())
        assertEquals(sourceDb.rides().allFees(), targetDb.rides().allFees())
        assertEquals(500, targetDb.base().settings()?.nextRideNumber)
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.passengers().erasedClients(), targetDb.passengers().erasedClients())
        assertTrue(requireNotNull(targetDb.dao().messagingBinding(chatBlocked)).blocked)
        assertEquals(1, targetDb.dao().inboundEventCount("solta:$chatMaria"))
        assertNotNull(targetDb.rides().ride("ride-open-old"))
        assertNotNull(targetDb.rides().ride("ride-last-antigo"))
        assertNotNull(targetDb.rides().ride("ride-recent-89d"))
        assertNotNull(targetDb.rides().ride("ride-finished-85d"))
        assertNotNull(targetDb.rides().ride("ride-called-88d"))
        assertNotNull(targetDb.rides().ride("ride-closed"))
        assertNotNull(targetDb.rides().ride("ride-open"))
    }

    @Test(timeout = 30_000)
    fun oversizedBackupByBytesPrunesOldClosedRidesWithTenPercentHeadroomAndRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        bumpSeededRideNumbers(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Marcos Silva", "(34) 90000-0010"))
        insertRawRide(
            db = sourceDb,
            id = "ride-open-old",
            number = 50,
            passengerId = "cli-1",
            status = RideStatus.WAITING.name,
            createdAt = exportNow - 150L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-last-antigo",
            number = 51,
            passengerId = "cli-antigo",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 130L * dayMs,
            finishedAt = exportNow - 130L * dayMs,
        )

        val semOLote = LocalDataTransfer(sourceDb, now = { exportNow }).exportJson().toByteArray(Charsets.UTF_8).size
        // Poucos registros, mas cada corrida antiga ocupa ~1,5 KB (estoura o limite de bytes, não o de registros).
        for (i in 0 until 15) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            insertRawRide(
                db = sourceDb,
                id = "ride-bytes-$i",
                number = 10 + i,
                passengerId = "cli-1",
                status = RideStatus.DONE.name,
                createdAt = createdAt,
                finishedAt = createdAt,
                pickup = "Rua das Flores, " + "a".repeat(400),
                note = "Obs " + "b".repeat(800),
            )
        }

        val sourceRidesBefore = countTableRows(sourceDb, "rides")
        val fullSize = LocalDataTransfer(sourceDb, now = { exportNow }).exportJson().toByteArray(Charsets.UTF_8).size
        // Com a folga de 10%, cabe perto de metade do lote.
        val maxBytes = (semOLote + (fullSize - semOLote) / 2) * 10 / 9
        assertTrue("massa de teste precisa estourar $maxBytes bytes (tinha $fullSize)", fullSize > maxBytes)

        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreBytes = maxBytes,
            maxRestoreRecords = LocalDataTransfer.MAX_RESTORE_RECORDS,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        assertEquals("exportar não apaga nada do aparelho", sourceRidesBefore, countTableRows(sourceDb, "rides"))
        assertTrue(summary.supportsRestore)
        assertTrue(
            "deve caber com folga de 10% em bytes (veio ${summary.byteCount})",
            summary.byteCount <= (maxBytes * 9L) / 10L,
        )
        assertNotNull(summary.ridesFromEpochMs)

        LocalDataTransfer(
            db = targetDb,
            now = { restoreNow },
            maxRestoreBytes = maxBytes,
            maxRestoreRecords = LocalDataTransfer.MAX_RESTORE_RECORDS,
        ).restoreJson(json)

        assertNull("corrida encerrada mais velha devia ter saído", targetDb.rides().ride("ride-bytes-0"))
        assertNotNull("corrida encerrada mais nova do lote devia ter ficado", targetDb.rides().ride("ride-bytes-14"))
        assertNotNull("corrida aberta antiga nunca sai", targetDb.rides().ride("ride-open-old"))
        assertNotNull("última corrida do passageiro nunca sai", targetDb.rides().ride("ride-last-antigo"))
    }

    @Test(timeout = 30_000)
    fun whenAllPrunableRidesAreDroppedRidesFromUsesRecentWindowAndProtectedStay() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        bumpSeededRideNumbers(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Marcos Silva", "(34) 90000-0010"))
        for (i in 0 until 10) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            insertRawRide(
                db = sourceDb,
                id = "ride-drop-$i",
                number = 10 + i,
                passengerId = "cli-1",
                status = RideStatus.DONE.name,
                createdAt = createdAt,
                finishedAt = createdAt,
            )
        }
        insertRawRide(
            db = sourceDb,
            id = "ride-last-antigo",
            number = 50,
            passengerId = "cli-antigo",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 130L * dayMs,
            finishedAt = exportNow - 130L * dayMs,
        )
        insertRawRide(
            db = sourceDb,
            id = "ride-cancelled-antigo",
            number = 51,
            passengerId = "cli-antigo",
            status = RideStatus.CANCELLED.name,
            createdAt = exportNow - 110L * dayMs,
            finishedAt = exportNow - 110L * dayMs,
        )

        // Protegidos = 19 registros; alvo 90% de 22 = 19 -> precisa tirar todos os 11 podáveis.
        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreRecords = 22,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        assertTrue(summary.supportsRestore)
        assertEquals(19L, summary.restorableRecordCount)
        assertEquals("com todos os podáveis fora, a data parte da primeira corrida da janela de 90 dias", baseNow, summary.ridesFromEpochMs)

        LocalDataTransfer(targetDb, now = { restoreNow }, maxRestoreRecords = 22).restoreJson(json)
        assertNotNull("última corrida não cancelada de cli-antigo fica", targetDb.rides().ride("ride-last-antigo"))
        assertNull("cancelada antiga de cli-antigo sai", targetDb.rides().ride("ride-cancelled-antigo"))
        for (i in 0 until 10) {
            assertNull(targetDb.rides().ride("ride-drop-$i"))
        }
        assertNotNull(targetDb.rides().ride("ride-closed"))
        assertNotNull(targetDb.rides().ride("ride-open"))
    }

    @Test
    fun lastDoneRideStaysWhenThePassengerHasANewerOpenRide() = withDatabase { db ->
        seedRichBase(db)
        bumpSeededRideNumbers(db)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        db.dao().saveClient(ClientEntity("cli-antigo", "Marcos Silva", "(34) 90000-0010"))
        for (i in 0 until 10) {
            val at = exportNow - (180L - i) * dayMs
            insertRawRide(
                db = db,
                id = "feita-$i",
                number = 10 + i,
                passengerId = "cli-antigo",
                status = RideStatus.DONE.name,
                createdAt = at,
                finishedAt = at,
            )
        }
        insertRawRide(
            db = db,
            id = "aberta-nova",
            number = 410,
            passengerId = "cli-antigo",
            status = RideStatus.WAITING.name,
            createdAt = exportNow - 1_000L,
        )
        val full = LocalDataTransfer(db, now = { exportNow }).exportToStream(ByteArrayOutputStream()).restorableRecordCount.toInt()

        // As 9 podáveis somam 9 registros e o limite é justo o que sobra: a folga de 10% tenta cortar também a última feita, mas ela é protegida.
        val report = LocalDataTransfer(db, now = { exportNow }, maxRestoreRecords = full - 9).exportReport()

        assertTrue(report.supportsRestore)
        val ids = JSONObject(report.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("última corrida concluída do passageiro precisa ficar", "feita-9" in ids)
        assertTrue("aberta-nova" in ids)
        assertTrue("as mais velhas saem", (0..8).none { "feita-$it" in ids })
    }

    @Test
    fun whenProtectedDataAloneExceedsRecordLimitExportKeepsAllDataAndMarksUnsupported() = withDatabase { db ->
        seedRichBase(db)
        bumpSeededRideNumbers(db)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L

        insertRawRide(
            db = db,
            id = "ride-old-extra",
            number = 10,
            passengerId = "cli-1",
            status = RideStatus.DONE.name,
            createdAt = exportNow - 180L * dayMs,
            finishedAt = exportNow - 180L * dayMs,
        )

        // Nem com 7 dias os dados protegidos cabem em 10 registros: leva tudo e avisa que excede o limite.
        val report = LocalDataTransfer(db, now = { exportNow }, maxRestoreRecords = 10).exportReport()
        assertFalse(report.supportsRestore)
        assertNull(report.ridesFromEpochMs)
        val exportedRideIds = JSONObject(report.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("sem conseguir caber na restauração, leva tudo como antes", "ride-old-extra" in exportedRideIds)
    }

    @Test
    fun busyBaseShrinksProtectedWindowFrom90To30AndTo7DaysInsteadOfGivingUp() = withTwoDatabases { db30, db7 ->
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L

        // 1) 90 dias não cabem -> cai para 30 dias.
        seedRichBase(db30)
        bumpSeededRideNumbers(db30)
        val fixos30 = LocalDataTransfer(db30, now = { exportNow }).exportToStream(ByteArrayOutputStream()).restorableRecordCount.toInt()
        repeat(25) { i ->
            val at = exportNow - (if (i < 20) 60L else 10L) * dayMs + i
            insertRawRide(
                db = db30,
                id = "cheia-$i",
                number = 100 + i,
                passengerId = null,
                status = RideStatus.DONE.name,
                createdAt = at,
                finishedAt = at,
            )
        }
        val report30 = LocalDataTransfer(db30, now = { exportNow }, maxRestoreRecords = (fixos30 + 10) * 10 / 9 + 1).exportReport()
        assertTrue("a cópia tem de abrir no celular novo", report30.supportsRestore)
        val levados30 = JSONObject(report30.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("as dos últimos 30 dias vão todas", (20..24).all { "cheia-$it" in levados30 })
        assertFalse("sai da mais velha para a mais nova", "cheia-0" in levados30)
        assertNotNull("a base fica sabendo desde quando", report30.ridesFromEpochMs)

        // 2) Nem 30 dias cabem -> cai para 7 dias.
        seedRichBase(db7)
        bumpSeededRideNumbers(db7)
        repeat(23) { i ->
            val at = exportNow - (if (i < 20) 20L else 2L) * dayMs + i
            insertRawRide(
                db = db7,
                id = "pico-$i",
                number = 100 + i,
                passengerId = null,
                status = RideStatus.DONE.name,
                createdAt = at,
                finishedAt = at,
            )
        }
        val report7 = LocalDataTransfer(db7, now = { exportNow }, maxRestoreRecords = 25).exportReport()
        assertTrue("com janela de 7 dias ainda precisa caber", report7.supportsRestore)
        val levados7 = JSONObject(report7.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("as dos últimos 7 dias vão todas", (20..22).all { "pico-$it" in levados7 })
        assertFalse("corridas de 20 dias atrás saem quando cai para 7 dias", "pico-0" in levados7)
        assertNotNull(report7.ridesFromEpochMs)
    }

    @Test(timeout = 30_000)
    fun clockAheadOrBehindNeverDropsRecentRidesFromPrunedBackup() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        bumpSeededRideNumbers(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L

        for (i in 0 until 20) {
            val createdAt = baseNow - (180L - i * 3L) * dayMs
            insertRawRide(
                db = sourceDb,
                id = "ride-velho-$i",
                number = 10 + i,
                passengerId = "cli-1",
                status = RideStatus.DONE.name,
                createdAt = createdAt,
                finishedAt = createdAt,
            )
        }
        for (i in 0 until 3) {
            val createdAt = baseNow - (2L - i) * dayMs
            insertRawRide(
                db = sourceDb,
                id = "ride-recente-$i",
                number = 300 + i,
                passengerId = "cli-1",
                status = RideStatus.DONE.name,
                createdAt = createdAt,
                finishedAt = createdAt,
            )
        }

        // 1) Relógio 1 ano adiantado na exportação: as corridas recentes ficam protegidas e a cópia ainda cabe.
        val aheadReport = LocalDataTransfer(
            db = sourceDb,
            now = { baseNow + 365L * dayMs },
            maxRestoreRecords = 28,
        ).exportReport()
        assertTrue(aheadReport.supportsRestore)
        val aheadIds = JSONObject(aheadReport.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("relógio adiantado não pode tirar corridas recentes", (0..2).all { "ride-recente-$it" in aheadIds })
        assertTrue("ride-closed" in aheadIds && "ride-open" in aheadIds)
        assertFalse("ride-velho-0" in aheadIds)

        // 2) Relógio 1 ano atrasado na exportação (antes de todas as corridas): recentes ficam e cópia ainda cabe.
        val behindReport = LocalDataTransfer(
            db = sourceDb,
            now = { baseNow - 365L * dayMs },
            maxRestoreRecords = 28,
        ).exportReport()
        assertTrue(behindReport.supportsRestore)
        val behindIds = JSONObject(behindReport.json).getJSONObject("tables").getJSONArray("rides").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("relógio atrasado não pode tirar corridas recentes", (0..2).all { "ride-recente-$it" in behindIds })
        assertTrue("ride-closed" in behindIds && "ride-open" in behindIds)
        assertFalse("ride-velho-0" in behindIds)

        // 3) Corrida recente gravada com o relógio atrasado (data de 400 dias atrás, mas number mais alto) continua protegida após corrigir a hora.
        insertRawRide(
            db = sourceDb,
            id = "ride-relogio-atrasado",
            number = 402,
            passengerId = "cli-1",
            status = RideStatus.DONE.name,
            createdAt = baseNow - 400L * dayMs,
            finishedAt = baseNow - 400L * dayMs,
        )
        val fixedClockReport = LocalDataTransfer(
            db = sourceDb,
            now = { baseNow + 60_000L },
            maxRestoreRecords = 28,
        ).exportReport()
        assertTrue(fixedClockReport.supportsRestore)
        LocalDataTransfer(targetDb, now = { baseNow + 120_000L }, maxRestoreRecords = 28).restoreJson(fixedClockReport.json)
        assertNotNull("corrida criada por último com relógio atrasado não pode sair da cópia", targetDb.rides().ride("ride-relogio-atrasado"))
        assertTrue((0..2).all { targetDb.rides().ride("ride-recente-$it") != null })
        assertNull(targetDb.rides().ride("ride-velho-0"))
    }

    @Test
    fun exportBackupFeedbackFormatsFullPartialAndLimitWarningMessages() {
        val full = LocalDataTransfer.ExportSummary(
            byteCount = 1_000L,
            restorableRecordCount = 30L,
            supportsRestore = true,
            ridesFromEpochMs = null,
        )
        assertEquals(EXPORT_COMPLETE_MESSAGE to FeedbackKind.SUCCESS, exportBackupFeedback(full, saoPauloZone))

        // 2026-06-05T02:30:00Z = 04/06/2026 23:30 em São Paulo e 05/06/2026 02:30 em UTC.
        val cutoffMs = Instant.parse("2026-06-05T02:30:00Z").toEpochMilli()
        val partial = LocalDataTransfer.ExportSummary(
            byteCount = 20_000_000L,
            restorableRecordCount = 50_000L,
            supportsRestore = true,
            ridesFromEpochMs = cutoffMs,
        )
        assertEquals(
            "Cópia salva. Parte das corridas de antes de 04/06/2026 ficou de fora e continua só neste celular." to FeedbackKind.WARNING,
            exportBackupFeedback(partial, saoPauloZone),
        )
        assertEquals(
            "Cópia salva. Parte das corridas de antes de 05/06/2026 ficou de fora e continua só neste celular." to FeedbackKind.WARNING,
            exportBackupFeedback(partial, ZoneId.of("UTC")),
        )
        // O corte caiu no meio do dia 04: a manhã dele ficou de fora, então o que falta é de antes do dia 05.
        assertEquals(
            "Cópia salva. Parte das corridas de antes de 05/06/2026 ficou de fora e continua só neste celular." to FeedbackKind.WARNING,
            exportBackupFeedback(partial.copy(lastLeftOutEpochMs = cutoffMs - 3_600_000L), saoPauloZone),
        )

        val unsupported = LocalDataTransfer.ExportSummary(
            byteCount = 30_000_000L,
            restorableRecordCount = 70_000L,
            supportsRestore = false,
            ridesFromEpochMs = null,
        )
        assertEquals(EXPORT_LIMIT_WARNING_MESSAGE to FeedbackKind.WARNING, exportBackupFeedback(unsupported, saoPauloZone))
    }

    @Test
    fun restoreOldBackupNeverReopensRideClosedBeforeOrAfterPassengerErasure() = withDatabase { db ->
        seedRichBase(db)
        val chatAna = "wa:" + "1".repeat(64)
        val chatMarcos = "wa:" + "2".repeat(64)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana",
                name = "Ana Paula",
                phone = "(34) 90000-0000",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Rua das Flores, 120",
                savedReference = "Portão azul",
                savedNeighborhoodId = centro.id,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-marcos",
                name = "Marcos Silva",
                phone = "(34) 90000-0010",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Av. Central, 45",
                savedReference = "Base 2",
                savedNeighborhoodId = centro.id,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chatAna, "Ana Paula", "cli-ana", paused = false, lastSeenAt = baseNow),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chatMarcos, "Marcos Silva", "cli-marcos", paused = false, lastSeenAt = baseNow),
        )

        suspend fun createAnaRide(id: String, note: String, at: Long) {
            val store = RideStore(db, now = { at }, newId = { id })
            assertTrue(
                store.create(
                    RideRequest(
                        draft = RideDraft(
                            pickup = "Rua das Flores, 120, Centro",
                            pickupPlaceId = centro.id,
                            dropoff = "Jardins",
                            dropoffPlaceId = jardins.id,
                        ),
                        priceCents = 1_200L,
                        groupKey = id,
                        passengerId = "cli-ana",
                        conversationId = chatAna,
                        name = "Ana Paula",
                        phone = "(34) 90000-0000",
                        note = note,
                    ),
                ) is CreateResult.Created,
            )
        }

        val store = RideStore(db, now = { baseNow })

        // Uma corrida anterior já encerrada da Ana.
        createAnaRide("ride-ana-prev", "Portão azul", baseNow + 6_000L)
        assertTrue(store.act { QueueRules.called(it, "ride-ana-prev", driverJoao.id, baseNow + 6_500L) } is QueueResult.Ok)
        assertTrue(store.act { QueueRules.back(it, driverJoao.id, baseNow + 7_500L) } is QueueResult.Ok)

        // Na hora da cópia antiga, as 4 corridas abaixo estão ABERTAS.
        createAnaRide("ride-ana-done", "Portão azul", baseNow + 10_000L)
        assertTrue(store.act { QueueRules.called(it, "ride-ana-done", driverJoao.id, baseNow + 11_000L) } is QueueResult.Ok)
        createAnaRide("ride-ana-cancelled", "Casa dos fundos", baseNow + 12_000L)
        createAnaRide("ride-ana-still-open", "Esquina", baseNow + 13_000L)
        assertTrue(store.act { QueueRules.called(it, "ride-ana-still-open", driverCarlos.id, baseNow + 14_000L) } is QueueResult.Ok)

        val marcosStore = RideStore(db, now = { baseNow + 15_000L }, newId = { "ride-marcos-closed" })
        assertTrue(
            marcosStore.create(
                RideRequest(
                    draft = RideDraft(
                        pickup = "Av. Central, 45, Centro",
                        pickupPlaceId = centro.id,
                        dropoff = "Jardins",
                        dropoffPlaceId = jardins.id,
                    ),
                    priceCents = 1_200L,
                    groupKey = "ride-marcos-closed",
                    passengerId = "cli-marcos",
                    conversationId = chatMarcos,
                    name = "Marcos Silva",
                    phone = "(34) 90000-0010",
                    note = "Base 2",
                ),
            ) is CreateResult.Created,
        )
        assertTrue(store.act { QueueRules.called(it, "ride-marcos-closed", driverPedro.id, baseNow + 16_000L) } is QueueResult.Ok)

        val oldBackup = LocalDataTransfer(db, now = { baseNow + 20_000L }).exportJson()

        // Depois da cópia: termina uma corrida da Ana, ela pede APAGAR, outra corrida dela é cancelada e uma terceira segue aberta.
        val doneAt = baseNow + 25_000L
        assertTrue(store.act { QueueRules.back(it, driverJoao.id, doneAt) } is QueueResult.Ok)

        val eraseAt = baseNow + 30_000L
        val eraseOutcome = erasePassenger(db, "cli-ana", eraseAt, byOwner = true)
        assertTrue(eraseOutcome.erased)
        assertTrue(eraseOutcome.openRidesKept)

        val cancelledAt = baseNow + 35_000L
        assertTrue(store.act { QueueRules.cancel(it, "ride-ana-cancelled", cancelledAt) } is QueueResult.Ok)

        // Marcos não pediu para apagar: a corrida dele também terminou depois da cópia.
        assertTrue(store.act { QueueRules.back(it, driverPedro.id, baseNow + 37_000L) } is QueueResult.Ok)

        // Restaura a cópia antiga no mesmo celular.
        LocalDataTransfer(db, now = { baseNow + 40_000L }).restoreJson(oldBackup)

        val anaDone = requireNotNull(db.rides().ride("ride-ana-done"))
        assertEquals(RideStatus.DONE.name, anaDone.status)
        assertEquals(doneAt, anaDone.finishedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, anaDone.passengerName)
        assertEquals("", anaDone.passengerPhone)
        assertEquals("", anaDone.pickup)
        assertEquals("", anaDone.dropoff)
        assertEquals("", anaDone.note)
        assertNull(anaDone.passengerId)
        assertNull(anaDone.conversationId)
        assertEquals(1_200L, anaDone.priceCents)

        val anaCancelled = requireNotNull(db.rides().ride("ride-ana-cancelled"))
        assertEquals(RideStatus.CANCELLED.name, anaCancelled.status)
        assertEquals(cancelledAt, anaCancelled.finishedAt)
        assertEquals(ANONYMIZED_CLIENT_NAME, anaCancelled.passengerName)
        assertEquals("", anaCancelled.passengerPhone)
        assertEquals("", anaCancelled.pickup)
        assertEquals("", anaCancelled.dropoff)
        assertEquals("", anaCancelled.note)
        assertNull(anaCancelled.passengerId)
        assertNull(anaCancelled.conversationId)

        // Corrida que ainda estava aberta no aparelho continua aberta (mesma regra do erasePassenger).
        val anaStillOpen = requireNotNull(db.rides().ride("ride-ana-still-open"))
        assertEquals(RideStatus.ON_ROAD.name, anaStillOpen.status)
        assertEquals("cli-ana", anaStillOpen.passengerId)
        assertEquals("Rua das Flores, 120, Centro", anaStillOpen.pickup)
        assertEquals("Esquina", anaStillOpen.note)

        // Passageiro que não pediu para apagar segue voltando ao estado da cópia.
        val marcosAfter = requireNotNull(db.rides().ride("ride-marcos-closed"))
        assertEquals(RideStatus.ON_ROAD.name, marcosAfter.status)
        assertEquals("cli-marcos", marcosAfter.passengerId)
        assertEquals("Marcos Silva", marcosAfter.passengerName)
        assertEquals("(34) 90000-0010", marcosAfter.passengerPhone)
        assertEquals("Av. Central, 45, Centro", marcosAfter.pickup)
        assertEquals("Base 2", marcosAfter.note)

        // Restaurar a mesma cópia antiga uma segunda vez mantém as fechadas fechadas e anônimas.
        LocalDataTransfer(db, now = { baseNow + 50_000L }).restoreJson(oldBackup)
        val anaDoneAgain = requireNotNull(db.rides().ride("ride-ana-done"))
        assertEquals(RideStatus.DONE.name, anaDoneAgain.status)
        assertEquals(ANONYMIZED_CLIENT_NAME, anaDoneAgain.passengerName)
        assertEquals("", anaDoneAgain.passengerPhone)
        assertEquals("", anaDoneAgain.pickup)
        assertEquals("", anaDoneAgain.dropoff)
        assertEquals("", anaDoneAgain.note)
        assertNull(anaDoneAgain.passengerId)
    }

    @Test(timeout = 30_000)
    fun `restore keeps returned owner-only conversation with devolvida mark and drops one without mark`() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val src = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dst = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val tGen = 1_800_000_000_000L
            val tRestore = tGen + 60_000L
            val chatComMarca = "wa:" + "1".repeat(64)
            val chatSemMarca = "wa:" + "2".repeat(64)
            src.dao().saveSettings(BotSettingsEntity())
            src.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatComMarca,
                    displayLabel = "Ana Devolvida",
                    clientId = null,
                    paused = false,
                    lastSeenAt = tGen,
                    automationSince = tGen,
                    lastProcessedAt = 0L,
                    blocked = false,
                    pausedAt = 0L,
                ),
            )
            src.dao().insertEvent(InboundEventEntity(devolvidaEventKey(chatComMarca, tGen), tGen))
            src.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatSemMarca,
                    displayLabel = "Sem Marca",
                    clientId = null,
                    paused = false,
                    lastSeenAt = tGen,
                    automationSince = tGen,
                    lastProcessedAt = 0L,
                    blocked = false,
                    pausedAt = 0L,
                ),
            )

            val bytes = LocalDataTransfer(src, context = context, now = { tGen }).exportJson().toByteArray(Charsets.UTF_8)
            val validated = LocalDataTransfer(dst, context = context, now = { tRestore })
                .validateBackupStream(ByteArrayInputStream(bytes))
            LocalDataTransfer(dst, context = context, now = { tRestore }).restoreValidated(validated, context)

            val restored = dst.dao().messagingBinding(chatComMarca)
            assertNotNull("conversa devolvida com marca devolvida: deve ser restaurada", restored)
            assertFalse(restored!!.paused)
            assertEquals(tRestore, restored.automationSince)
            assertTrue("deve seguir reconhecivel na proxima mensagem", ehConversaReconhecivel(dst, restored))
            assertEquals(1, dst.dao().inboundEventCount(devolvidaEventKey(chatComMarca, tRestore)))
            assertNull("conversa sem passageiro e sem marca devolvida: continua descartada", dst.dao().messagingBinding(chatSemMarca))
        } finally {
            src.close()
            dst.close()
        }
    }

    @Test
    fun utf8InvalidoRecusadoEBomUtf8Aceito() = withTwoDatabases { sourceDb, targetDb ->
        val context = ApplicationProvider.getApplicationContext<Context>()
        seedRichBase(sourceDb)
        val valid = LocalDataTransfer(sourceDb, context = context, now = { baseNow }).exportJson()
        val validBytes = valid.toByteArray(Charsets.UTF_8)
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val bomBytes = bom + validBytes

        assertEquals("", LocalDataTransfer.readBackupStream(ByteArrayInputStream(bom)))
        assertEquals(valid, LocalDataTransfer.readBackupStream(ByteArrayInputStream(bomBytes)))
        val transfer = LocalDataTransfer(targetDb, context = context, now = { baseNow + 10_000L })
        transfer.validateBackup("\uFEFF$valid")
        val validatedFromBom = transfer.validateBackupStream(ByteArrayInputStream(bomBytes))
        transfer.restoreValidated(validatedFromBom, context)
        assertEquals("Maria Teste", targetDb.dao().client("cli-1")?.name)

        // BOM duplo: só o primeiro é removido; o segundo continua recusado como NOT_MOTOTAXI_EM_DIA.
        val doubleBom = bom + bomBytes
        val strippedOnce = LocalDataTransfer.readBackupStream(ByteArrayInputStream(doubleBom))
        assertTrue(strippedOnce.startsWith('\uFEFF'))
        val doubleBomError = runCatching { transfer.validateBackupStream(ByteArrayInputStream(doubleBom)) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(doubleBomError)
        assertEquals(BackupValidationError.NOT_MOTOTAXI_EM_DIA, doubleBomError!!.error)

        // UTF-8 inválido no início, BOM truncado, byte inválido no nome do passageiro e sequência incompleta no fim.
        val mariaBytes = "Maria Teste".toByteArray(Charsets.UTF_8)
        val mariaIndex = (0..validBytes.size - mariaBytes.size).firstOrNull { start ->
            mariaBytes.indices.all { offset -> validBytes[start + offset] == mariaBytes[offset] }
        } ?: -1
        assertTrue(mariaIndex >= 0)
        val invalidInsideName = validBytes.copyOf().also { it[mariaIndex] = 0xFF.toByte() }
        val invalidCases = listOf(
            byteArrayOf(0xFF.toByte()) + validBytes,
            byteArrayOf(0xEF.toByte(), 0xBB.toByte()),
            invalidInsideName,
            validBytes + byteArrayOf(0xC3.toByte()),
        )
        for (badBytes in invalidCases) {
            val readError = runCatching { LocalDataTransfer.readBackupStream(ByteArrayInputStream(badBytes)) }
                .exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava CORRUPTED_DATA em readBackupStream", readError)
            assertEquals(BackupValidationError.CORRUPTED_DATA, readError!!.error)

            val streamError = runCatching { transfer.validateBackupStream(ByteArrayInputStream(badBytes)) }
                .exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava CORRUPTED_DATA em validateBackupStream", streamError)
            assertEquals(BackupValidationError.CORRUPTED_DATA, streamError!!.error)
        }
        assertEquals("Maria Teste", targetDb.dao().client("cli-1")?.name)

        // readBackupStream respeita o teto de 25 MB sem ler além do limite.
        val oversizedStream = object : InputStream() {
            private var remaining = LocalDataTransfer.MAX_RESTORE_BYTES.toLong() + 1L
            override fun read(): Int {
                if (remaining <= 0L) return -1
                remaining -= 1L
                return ' '.code
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0L) return -1
                val count = minOf(len.toLong(), remaining).toInt()
                b.fill(' '.code.toByte(), off, off + count)
                remaining -= count.toLong()
                return count
            }
        }
        val sizeError = runCatching { LocalDataTransfer.readBackupStream(oversizedStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(sizeError)
        assertEquals(BackupValidationError.FILE_TOO_LARGE, sizeError!!.error)
    }

    @Test
    fun nextRideNumberLimiteOuInvalidoRecusado() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val exported = transfer.exportJson()

        for (badNext in listOf(Int.MAX_VALUE, 0, -1)) {
            val root = JSONObject(exported)
            root.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0)
                .put("nextRideNumber", badNext)
            val error = runCatching { transfer.validateBackup(root.toString()) }
                .exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava CORRUPTED_DATA para nextRideNumber=$badNext", error)
            assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
        }

        // maxRideNumber == Int.MAX_VALUE - 1 também levaria nextRideNumber a Int.MAX_VALUE.
        val overflowByRide = JSONObject(exported)
        setRideNumber(overflowByRide, "ride-open", Int.MAX_VALUE - 1)
        overflowByRide.getJSONObject("tables").remove("base_settings")
        val rideOverflowError = runCatching { transfer.validateBackup(overflowByRide.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(rideOverflowError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, rideOverflowError!!.error)

        // Nada foi alterado no banco.
        assertNotNull(db.rides().ride("ride-closed"))
        assertTrue(db.base().settings()!!.nextRideNumber in 1 until Int.MAX_VALUE)

        // Limite imediatamente válido (Int.MAX_VALUE - 1) continua sendo aceito.
        val validLimit = JSONObject(exported)
        validLimit.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0)
            .put("nextRideNumber", Int.MAX_VALUE - 1)
        transfer.restoreJson(validLimit.toString())
        assertEquals(Int.MAX_VALUE - 1, db.base().settings()!!.nextRideNumber)
    }

    @Test
    fun conversaPausadaComClientIdOrfaoPreservaPausaMasNaoPausadaOuVencidaDescarta() = withTwoDatabases { sourceDb, targetDb ->
        seedRichBase(sourceDb)
        val restoreNow = baseNow + 60_000L
        val chatPausedActive = "wa:" + "11".repeat(32)
        val chatPausedExpired = "wa:" + "22".repeat(32)
        val chatUnpausedOrphan = "wa:" + "33".repeat(32)
        val dao = sourceDb.dao()
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatPausedActive,
                displayLabel = "Pausada Órfã Ativa",
                clientId = "cli-inexistente",
                paused = true,
                lastSeenAt = baseNow,
                blocked = false,
                pausedAt = baseNow,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatPausedExpired,
                displayLabel = "Pausada Órfã Vencida",
                clientId = "cli-inexistente",
                paused = true,
                lastSeenAt = baseNow - PAUSE_AUTO_RESUME_MS,
                blocked = false,
                pausedAt = baseNow - PAUSE_AUTO_RESUME_MS,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatUnpausedOrphan,
                displayLabel = "Ativa Órfã",
                clientId = "cli-inexistente",
                paused = false,
                lastSeenAt = baseNow,
                blocked = false,
                pausedAt = 0L,
            ),
        )

        val exported = LocalDataTransfer(sourceDb, now = { baseNow }).exportJson()
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(exported)

        val active = requireNotNull(targetDb.dao().messagingBinding(chatPausedActive))
        assertNull(active.clientId)
        assertTrue(active.paused)
        assertFalse(active.blocked)
        assertEquals(restoreNow, active.pausedAt)
        assertEquals(restoreNow, active.automationSince)
        assertNull(targetDb.dao().messagingBinding(chatPausedExpired))
        assertNull(targetDb.dao().messagingBinding(chatUnpausedOrphan))
    }

    @Test
    fun displayLabelComEmojiNoLimite120NaoParteSurrogatePair() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val exported = JSONObject(transfer.exportJson())
        val label121 = "a".repeat(119) + "\uD83C\uDFCD"
        val label120 = "b".repeat(118) + "\uD83C\uDFCD"
        val chat121 = "wa:" + "44".repeat(32)
        val chat120 = "wa:" + "55".repeat(32)
        val bindings = exported.getJSONObject("tables").getJSONArray("messaging_bindings")
        bindings.put(
            JSONObject()
                .put("conversationId", chat121)
                .put("displayLabel", label121)
                .put("paused", true)
                .put("blocked", true)
                .put("lastSeenAt", baseNow),
        )
        bindings.put(
            JSONObject()
                .put("conversationId", chat120)
                .put("displayLabel", label120)
                .put("paused", true)
                .put("blocked", true)
                .put("lastSeenAt", baseNow),
        )

        transfer.restoreJson(exported.toString())

        val restored121 = requireNotNull(db.dao().messagingBinding(chat121))
        assertEquals("a".repeat(119), restored121.displayLabel)
        assertFalse(Character.isHighSurrogate(restored121.displayLabel.last()))
        val restored120 = requireNotNull(db.dao().messagingBinding(chat120))
        assertEquals(label120, restored120.displayLabel)
    }

    @Test
    fun mergeTombstonesKeepsEarlierErasedAtInBothDirections() = withDatabase { db ->
        seedRichBase(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val baseBackupJson = transfer.exportJson()

        // Direção 1: banco local tem 1000 e backup traz 5000 -> permanece 1000.
        val newerBackup = JSONObject(baseBackupJson)
        newerBackup.getJSONObject("tables").put(
            "erased_clients",
            JSONArray().put(JSONObject().put("clientId", "cli-1").put("erasedAt", 5_000L)),
        )
        db.passengers().insertErasedClient(ErasedClientEntity("cli-1", 1_000L))
        transfer.restoreJson(newerBackup.toString())
        assertEquals(1_000L, db.passengers().erasedClients().single { it.clientId == "cli-1" }.erasedAt)
        assertEquals(1_000L, requireNotNull(db.dao().client("cli-1")).anonymizedAt)

        // Direção 2: banco local tem 5000 e backup traz 1000 -> reduz para 1000.
        val olderBackup = JSONObject(baseBackupJson)
        olderBackup.getJSONObject("tables").put(
            "erased_clients",
            JSONArray().put(JSONObject().put("clientId", "cli-1").put("erasedAt", 1_000L)),
        )
        db.openHelper.writableDatabase.execSQL("DELETE FROM erased_clients")
        db.passengers().insertErasedClient(ErasedClientEntity("cli-1", 5_000L))
        transfer.restoreJson(olderBackup.toString())
        assertEquals(1_000L, db.passengers().erasedClients().single { it.clientId == "cli-1" }.erasedAt)
        assertEquals(1_000L, requireNotNull(db.dao().client("cli-1")).anonymizedAt)
    }

    private suspend fun bumpSeededRideNumbers(
        db: AppDatabase,
        firstNumber: Int = 400,
        nextNumber: Int = 500,
    ) {
        // Mantém as corridas recentes de seedRichBase com number maior que as antigas, como em produção.
        db.openHelper.writableDatabase.execSQL("UPDATE rides SET number = $firstNumber WHERE id = 'ride-closed'")
        db.openHelper.writableDatabase.execSQL("UPDATE rides SET number = ${firstNumber + 1} WHERE id = 'ride-open'")
        db.base().saveSettings(baseSettings.toEntity(nextRideNumber = nextNumber))
    }

    private suspend fun insertRawRide(
        db: AppDatabase,
        id: String,
        number: Int,
        passengerId: String?,
        status: String,
        createdAt: Long,
        groupKey: String = "grupo-$id",
        bikeIndex: Int = 0,
        askedAt: Long? = null,
        calledAt: Long? = null,
        finishedAt: Long? = null,
        pickup: String = "Rua das Flores, 120, Centro",
        dropoff: String = "Jardins",
        note: String = "",
    ) {
        val ride = testRide(
            id = id,
            number = number,
            passengerId = passengerId,
            status = status,
            createdAt = createdAt,
            groupKey = groupKey,
        ).copy(
            bikeIndex = bikeIndex,
            passengerName = "Ana Paula",
            passengerPhone = "(34) 90000-0000",
            pickup = pickup,
            dropoff = dropoff,
            note = note,
            askedAt = askedAt,
            calledAt = calledAt,
            finishedAt = finishedAt,
        )
        db.rides().insert(listOf(ride))
    }

    private suspend fun seedRichBase(db: AppDatabase) {
        db.base().saveSettings(baseSettings.toEntity(nextRideNumber = 1))
        db.base().saveHours(listOf(fridayHours, saturdayHours))
        db.base().savePlaces(listOf(centro, jardins))
        db.rides().saveDrivers(listOf(driverJoao, driverCarlos, driverPedro))
        db.rides().receiveFee(FeePaymentEntity(driverJoao.id, "2026-12-18", 2_500L, baseNow - 10_000L))

        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        db.dao().saveConversationPreferences(
            ConversationPreferencesEntity(
                timeoutMinutes = 45,
                stylePresetId = "ENXUTO",
            ),
        )

        db.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "(34) 90000-0001",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Rua das Flores, 123",
                savedReference = "Portão azul",
                savedNeighborhoodId = centro.id,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-2",
                name = "Joao Teste",
                phone = "(34) 90000-0002",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Av. Brasil, 500",
                savedReference = "Casa 2",
                savedNeighborhoodId = jardins.id,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 100_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMaria,
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = baseNow + 2_000L,
                automationSince = baseNow - 10_000L,
                lastProcessedAt = baseNow + 1_000L,
                blocked = false,
                invalidStreak = 1,
                detectedPhone = "5534900000001",
                attentionReason = "PIX_RECEIPT",
                attentionAt = baseNow + 2_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatJoao,
                displayLabel = "Joao Teste",
                clientId = "cli-2",
                paused = false,
                lastSeenAt = baseNow + 3_000L,
                detectedPhone = "5534900000002",
            ),
        )

        val closedStore = RideStore(db, now = { baseNow }, newId = { "ride-closed" })
        assertTrue(
            closedStore.create(
                RideRequest(
                    draft = RideDraft(
                        pickup = "Rua das Flores, 123, Centro",
                        pickupPlaceId = centro.id,
                        dropoff = "Jardins",
                        dropoffPlaceId = jardins.id,
                    ),
                    priceCents = 1_200L,
                    groupKey = "ride-closed",
                    passengerId = "cli-1",
                    conversationId = chatMaria,
                    name = "Maria Teste",
                    phone = "(34) 90000-0001",
                    note = "Portão azul",
                ),
            ) is CreateResult.Created,
        )
        assertTrue(closedStore.act { QueueRules.called(it, "ride-closed", driverJoao.id, baseNow + 1_000L) } is QueueResult.Ok)
        assertTrue(closedStore.act { QueueRules.back(it, driverJoao.id, baseNow + 3_000L) } is QueueResult.Ok)

        val openStore = RideStore(db, now = { baseNow + 4_000L }, newId = { "ride-open" })
        assertTrue(
            openStore.create(
                RideRequest(
                    draft = RideDraft(
                        pickup = "Av. Brasil, 500, Jardins",
                        pickupPlaceId = jardins.id,
                        dropoff = "Centro",
                        dropoffPlaceId = centro.id,
                        changeForCents = 5_000L,
                    ),
                    priceCents = 1_200L,
                    groupKey = "ride-open",
                    passengerId = "cli-2",
                    conversationId = chatJoao,
                    name = "Joao Teste",
                    phone = "(34) 90000-0002",
                    note = "Casa 2",
                ),
            ) is CreateResult.Created,
        )
    }

    private fun setRideNumber(root: JSONObject, rideId: String, newNumber: Int) {
        val rides = root.getJSONObject("tables").getJSONArray("rides")
        for (i in 0 until rides.length()) {
            val row = rides.getJSONObject(i)
            if (row.getString("id") == rideId) {
                row.put("number", newNumber)
                return
            }
        }
        error("Corrida $rideId não encontrada no JSON")
    }

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun withTwoDatabases(block: suspend (AppDatabase, AppDatabase) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val second = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            block(first, second)
        } finally {
            first.close()
            second.close()
        }
    }

    private fun countTableRows(db: AppDatabase, tableName: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM \"$tableName\"").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }

    private fun listUserTables(db: AppDatabase): List<String> {
        val result = ArrayList<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master " +
                "WHERE type = 'table' " +
                "AND name NOT IN ('android_metadata', 'room_master_table', 'sqlite_sequence') " +
                "AND name NOT LIKE 'sqlite_%' " +
                "ORDER BY name",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.getString(0))
            }
        }
        return result
    }

    private fun buildBackupWithManyClients(baseJson: String, clientCount: Int): String {
        val root = JSONObject(baseJson)
        root.getJSONObject("tables").put("clients", JSONArray().put("__CLIENTS_PLACEHOLDER__"))
        val template = root.toString()
        val marker = "\"__CLIENTS_PLACEHOLDER__\""
        val index = template.indexOf(marker)
        require(index >= 0) { "Placeholder not found" }
        val sb = StringBuilder(template.length + clientCount * 42)
        sb.append(template, 0, index)
        for (i in 0 until clientCount) {
            if (i > 0) sb.append(',')
            sb.append("{\"id\":\"c").append(i).append("\",\"name\":\"C\",\"phone\":\"\"}")
        }
        sb.append(template, index + marker.length, template.length)
        return sb.toString()
    }
}
