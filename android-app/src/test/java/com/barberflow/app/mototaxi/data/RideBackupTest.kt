package com.barberflow.app.mototaxi.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.BackupValidationError
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.contatos.SOLTA_EVENT_PREFIX
import com.barberflow.app.conversation.AttentionReason
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.PriceRule
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RideBackupTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val dayMs = 24L * 60L * 60L * 1_000L
    private val baseNow = LocalDate.of(2026, 12, 30)
        .atTime(15, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)
    private val chatNormal = "wa:" + "c".repeat(64)

    @Test
    fun `ida e volta completa restaura fila corridas configuracoes diarias e atendimento humano`() = runBlocking {
        withPair { source, target ->
            source.base().saveSettings(
                BaseSettingsEntity(
                    singleton = 1,
                    name = "Base Central",
                    city = "Monte Carmelo, MG",
                    acceptsParcels = true,
                    acceptsCash = true,
                    acceptsPix = true,
                    priceRule = PriceRule.DESTINATION.name,
                    nightExtraCents = 200L,
                    nightStartMinute = 22 * 60,
                    nightEndMinute = 6 * 60,
                    dailyFeeCents = 2_500L,
                    scheduledAlertMinutes = 20,
                    nextRideNumber = 12,
                ),
            )
            source.base().saveHours(
                listOf(
                    BaseHoursEntity(dayOfWeek = 1, open = true, openMinute = 0, closeMinute = 1440),
                    BaseHoursEntity(dayOfWeek = 2, open = true, openMinute = 6 * 60, closeMinute = 23 * 60),
                    BaseHoursEntity(dayOfWeek = 7, open = false, openMinute = 0, closeMinute = 0),
                ),
            )
            source.base().savePlaces(
                listOf(
                    PlaceEntity(id = "p-centro", name = "Centro", priceCents = 800L, archived = false),
                    PlaceEntity(id = "p-antigo", name = "Chacara", priceCents = 1_500L, archived = true),
                ),
            )
            source.rides().saveDrivers(
                listOf(
                    DriverEntity("d-carlos", "Carlos", "+5534900000011", DriverState.ON_ROAD.name, null, baseNow - 600_000L, false),
                    DriverEntity("d-joao", "Joao", "+5534900000012", DriverState.AT_BASE.name, 1, baseNow - 500_000L, false),
                    DriverEntity("d-pedro", "Pedro", "+5534900000013", DriverState.AT_BASE.name, 2, baseNow - 400_000L, false),
                    DriverEntity("d-away", "Lucas", "+5534900000014", DriverState.AWAY.name, null, baseNow - 300_000L, false),
                    DriverEntity("d-old", "Antigo", "", DriverState.AWAY.name, null, baseNow - 900_000L, true),
                ),
            )
            source.dao().saveClient(
                ClientEntity(
                    id = "c-maria",
                    name = "Maria",
                    phone = "+5534900000001",
                    savedAddress = "Rua Goias, 120",
                    savedNeighborhoodId = "p-centro",
                    createdAt = baseNow - 10_000L,
                    lastOrderAt = baseNow - 5_000L,
                ),
            )
            source.dao().saveClient(
                ClientEntity(
                    id = "c-normal",
                    name = "Ana",
                    phone = "+5534900000002",
                    createdAt = baseNow - 20_000L,
                ),
            )
            val rideOnRoad = sampleRide(
                id = "r-1",
                number = 10,
                status = RideStatus.ON_ROAD,
                groupKey = "g-1",
                passengerId = "c-maria",
                conversationId = chatMaria,
                passengerName = "Maria",
                passengerPhone = "+5534900000001",
                driverId = "d-carlos",
                calledAt = baseNow - 120_000L,
                driverPlaceBefore = 1,
                toldDriverName = "Carlos",
                createdAt = baseNow - 180_000L,
            )
            val rideWaitingHolding = sampleRide(
                id = "r-2",
                number = 11,
                kind = RideKind.PARCEL,
                status = RideStatus.WAITING,
                groupKey = "g-2",
                passengerId = "c-normal",
                passengerName = "Ana",
                passengerPhone = "+5534900000002",
                priceCents = 1_200L,
                changeForCents = 5_000L,
                parcelWhat = "Chave da loja",
                parcelReceiver = "Jose",
                parcelPayer = ParcelPayer.RECEIVER,
                heldDriverId = "d-carlos",
                askedAt = baseNow - 30_000L,
                outOfTurn = true,
                passengerNoticePending = true,
                correctionPending = true,
                createdAt = baseNow - 60_000L,
            )
            val rideDoneOldDriver = sampleRide(
                id = "r-3",
                number = 9,
                status = RideStatus.DONE,
                groupKey = "g-3",
                driverId = "d-old",
                finishedAt = baseNow - dayMs,
                createdAt = baseNow - dayMs - 300_000L,
            )
            source.rides().insert(listOf(rideOnRoad, rideWaitingHolding, rideDoneOldDriver))
            source.rides().receiveFee(FeePaymentEntity("d-carlos", "2026-12-30", 2_500L, baseNow - 10_000L))
            source.rides().receiveFee(FeePaymentEntity("d-old", "2026-12-20", 2_000L, baseNow - 10 * dayMs))
            source.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatMaria,
                    displayLabel = "Maria",
                    clientId = "c-maria",
                    paused = false,
                    lastSeenAt = baseNow - 1_000L,
                    attentionReason = AttentionReason.HUMAN.name,
                    attentionAt = baseNow - 5_000L,
                ),
            )
            source.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatNormal,
                    displayLabel = "Ana",
                    clientId = "c-normal",
                    paused = false,
                    lastSeenAt = baseNow - 2_000L,
                ),
            )
            source.dao().saveConversation(ConversationSessionEntity(chatNormal, "c-normal", TalkStep.ASK_DROPOFF.name, baseNow - 2_000L, "k1"))
            source.menus().save(ConversationMenuEntity(chatNormal, RoomTalkStore.KIND, """{"state":{}}""", baseNow - 2_000L))
            source.dao().enqueue(OutboxEntity("out-1", chatNormal, "Oi", "dedup-1"))
            source.dao().insertEvent(InboundEventEntity("${SOLTA_EVENT_PREFIX}$chatMaria", baseNow - 4_000L))
            source.dao().saveConversationPreferences(ConversationPreferencesEntity(singleton = 1, timeoutMinutes = 45, stylePresetId = "ENXUTO"))
            source.dao().saveSettings(BotSettingsEntity(singleton = 1, paused = false, timezone = "America/Manaus"))
            source.passengers().insertErasedClient(ErasedClientEntity("c-ghost", baseNow - 50_000L))

            val output = ByteArrayOutputStream()
            val summary = LocalDataTransfer(source, now = { baseNow }).exportToStream(output)
            assertTrue(summary.supportsRestore)
            assertNull(summary.ridesFromEpochMs)
            assertNull(summary.lastLeftOutEpochMs)

            val restoredAt = baseNow + 60_000L
            LocalDataTransfer(target, now = { restoredAt }).restoreStream(ByteArrayInputStream(output.toByteArray()))

            assertEquals("Base Central", target.base().settings()?.name)
            assertEquals(12, target.base().settings()?.nextRideNumber)
            assertEquals(3, target.base().hours().size)
            assertEquals(1440, target.base().hours().first { it.dayOfWeek == 1 }.closeMinute)
            assertEquals(2, target.base().allPlaces().size)
            assertEquals(5, target.rides().allDrivers().size)
            assertEquals(listOf(rideDoneOldDriver, rideOnRoad, rideWaitingHolding), target.rides().all())
            assertEquals(2, target.rides().allFees().size)
            assertEquals("p-centro", target.dao().client("c-maria")?.savedNeighborhoodId)
            assertEquals(listOf(ErasedClientEntity("c-ghost", baseNow - 50_000L)), target.passengers().erasedClients())
            assertEquals(BotSettingsEntity(singleton = 1, paused = true, timezone = "America/Manaus"), target.dao().settingsValue())
            assertEquals(45, target.dao().conversationPreferences()?.timeoutMinutes)
            assertEquals("ENXUTO", target.dao().conversationPreferences()?.stylePresetId)
            assertEquals(baseNow - 4_000L, target.dao().inboundEventAt("${SOLTA_EVENT_PREFIX}$chatMaria"))
            // Só sessões em atendimento humano voltam; fluxo normal e fila de saída ficam limpos.
            assertTrue(target.dao().outboxMessages().isEmpty())
            assertNull(target.dao().conversation(chatNormal))
            val handoffSession = target.dao().conversation(chatMaria)
            assertNotNull(handoffSession)
            assertEquals(TalkStep.HANDOFF.name, handoffSession!!.step)
            assertEquals("c-maria", handoffSession.clientId)
            val handoffMenu = target.menus().get(chatMaria)
            assertNotNull(handoffMenu)
            assertEquals(RoomTalkStore.KIND, handoffMenu!!.kind)
            assertEquals(TalkStep.HANDOFF, RoomTalkStore.decode(handoffMenu.itemsJson)?.first?.step)
        }
    }

    @Test
    fun `poda leva grupos inteiros protege ultima do passageiro e informa janela`() = runBlocking {
        withPair { source, target ->
            seedMinimalBase(source)
            source.dao().saveClient(ClientEntity("c-ana", "Ana", "+5534900000001", createdAt = baseNow - 200 * dayMs))
            source.dao().saveClient(ClientEntity("c-bia", "Bia", "+5534900000002", createdAt = baseNow - 200 * dayMs))
            val notePad = "Observacao longa para ocupar bytes na copia ".repeat(8)
            val old1 = baseNow - 150 * dayMs
            val old2 = baseNow - 140 * dayMs
            val old3 = baseNow - 130 * dayMs
            val old4 = baseNow - 120 * dayMs
            val recentAt = baseNow - 2 * dayMs
            val rides = listOf(
                // Grupo 1 (2 motos antigas encerradas): podável, deve sair inteiro.
                sampleRide(
                    "r-1a", 1, status = RideStatus.DONE, groupKey = "g-old-1", bikeIndex = 0,
                    passengerId = "c-ana", note = notePad, createdAt = old1, finishedAt = old1 + 60_000L,
                ),
                sampleRide(
                    "r-1b", 2, status = RideStatus.DONE, groupKey = "g-old-1", bikeIndex = 1,
                    passengerId = "c-ana", note = notePad, createdAt = old1, finishedAt = old1 + 60_000L,
                ),
                // Grupo 2 (2 motos antigas encerradas): podável.
                sampleRide(
                    "r-2a", 3, status = RideStatus.DONE, groupKey = "g-old-2", bikeIndex = 0,
                    passengerId = "c-ana", note = notePad, createdAt = old2, finishedAt = old2 + 60_000L,
                ),
                sampleRide(
                    "r-2b", 4, status = RideStatus.DONE, groupKey = "g-old-2", bikeIndex = 1,
                    passengerId = "c-ana", note = notePad, createdAt = old2, finishedAt = old2 + 60_000L,
                ),
                // Grupo 3 (2 motos, última corrida de Bia): uma moto protegida protege o grupo inteiro.
                sampleRide(
                    "r-3a", 5, status = RideStatus.DONE, groupKey = "g-bia-last", bikeIndex = 0,
                    passengerId = "c-bia", note = notePad, createdAt = old3, finishedAt = old3 + 60_000L,
                ),
                sampleRide(
                    "r-3b", 6, status = RideStatus.DONE, groupKey = "g-bia-last", bikeIndex = 1,
                    passengerId = "c-bia", note = notePad, createdAt = old3, finishedAt = old3 + 60_000L,
                ),
                // Grupo 4 (misto: uma DONE antiga + uma WAITING): grupo vivo nunca é partido.
                sampleRide(
                    "r-4a", 7, status = RideStatus.DONE, groupKey = "g-mixed", bikeIndex = 0,
                    passengerId = "c-ana", note = notePad, createdAt = old4, finishedAt = old4 + 60_000L,
                ),
                sampleRide(
                    "r-4b", 8, status = RideStatus.WAITING, groupKey = "g-mixed", bikeIndex = 1,
                    passengerId = "c-ana", note = notePad, createdAt = old4,
                ),
                // Grupo 5 (recente): dentro da janela de 90 dias.
                sampleRide(
                    "r-5a", 9, status = RideStatus.DONE, groupKey = "g-recent", bikeIndex = 0,
                    passengerId = "c-ana", note = notePad, createdAt = recentAt, finishedAt = recentAt + 60_000L,
                ),
            )
            source.rides().insert(rides)

            val fullBytes = LocalDataTransfer(source, now = { baseNow }).exportJson().toByteArray(Charsets.UTF_8).size
            // Teto menor que o total mas suficiente após tirar os grupos antigos g-old-1 e g-old-2.
            val tightBytes = fullBytes - 200
            val transfer = LocalDataTransfer(source, now = { baseNow }, context = null, maxRestoreBytes = tightBytes, maxRestoreRecords = 10_000)
            val out = ByteArrayOutputStream()
            val summary = transfer.exportToStream(out)

            assertTrue(summary.supportsRestore)
            assertNotNull(summary.ridesFromEpochMs)
            assertNotNull(summary.lastLeftOutEpochMs)
            assertTrue(summary.byteCount <= tightBytes.toLong())
            // O banco original nunca é alterado pela poda.
            assertEquals(9, source.rides().all().size)

            LocalDataTransfer(target, now = { baseNow }).restoreStream(ByteArrayInputStream(out.toByteArray()))
            val restoredIds = target.rides().all().map { it.id }.toSet()
            // Nenhum grupo pode aparecer pela metade.
            assertEquals("r-1a" in restoredIds, "r-1b" in restoredIds)
            assertEquals("r-2a" in restoredIds, "r-2b" in restoredIds)
            assertFalse("r-1a" in restoredIds)
            assertTrue(setOf("r-3a", "r-3b", "r-4a", "r-4b", "r-5a").all { it in restoredIds })
        }
    }

    @Test
    fun `poda reduz janela para caber e leva tudo sem suporte quando nem protegidas cabem`() = runBlocking {
        withDb { db ->
            seedMinimalBase(db)
            val notePad = "Texto para testar reducao de janela ".repeat(10)
            val d60 = baseNow - 60 * dayMs
            val d20 = baseNow - 20 * dayMs
            val d2 = baseNow - 2 * dayMs
            val rides = listOf(
                sampleRide(
                    "r-60d-a", 1, status = RideStatus.DONE, groupKey = "g-60d", bikeIndex = 0,
                    note = notePad, createdAt = d60, finishedAt = d60 + 1_000L,
                ),
                sampleRide(
                    "r-60d-b", 2, status = RideStatus.DONE, groupKey = "g-60d", bikeIndex = 1,
                    note = notePad, createdAt = d60, finishedAt = d60 + 1_000L,
                ),
                sampleRide(
                    "r-20d", 3, status = RideStatus.DONE, groupKey = "g-20d", bikeIndex = 0,
                    note = notePad, createdAt = d20, finishedAt = d20 + 1_000L,
                ),
                sampleRide(
                    "r-2d", 4, status = RideStatus.DONE, groupKey = "g-2d", bikeIndex = 0,
                    note = notePad, createdAt = d2, finishedAt = d2 + 1_000L,
                ),
            )
            db.rides().insert(rides)

            // Com 90 dias nada é podável; encolhendo para 30 dias o grupo g-60d sai inteiro.
            val fullSummary = LocalDataTransfer(db, now = { baseNow }).exportToStream(ByteArrayOutputStream())
            val shrinkTransfer = LocalDataTransfer(
                db = db,
                now = { baseNow },
                context = null,
                maxRestoreBytes = (fullSummary.byteCount - 200L).toInt(),
                maxRestoreRecords = 10_000,
            )
            val shrunkReport = shrinkTransfer.exportReport()
            assertTrue(shrunkReport.supportsRestore)
            assertNotNull(shrunkReport.ridesFromEpochMs)
            val exportedIds = exportedRideIds(shrunkReport.json)
            assertEquals(setOf("r-20d", "r-2d"), exportedIds)

            // Quando nem o núcleo protegido cabe, leva tudo e sinaliza supportsRestore = false.
            val impossibleTransfer = LocalDataTransfer(db, now = { baseNow }, context = null, maxRestoreBytes = 100, maxRestoreRecords = 10_000)
            val impossibleReport = impossibleTransfer.exportReport()
            assertFalse(impossibleReport.supportsRestore)
            assertNull(impossibleReport.ridesFromEpochMs)
            assertEquals(setOf("r-60d-a", "r-60d-b", "r-20d", "r-2d"), exportedRideIds(impossibleReport.json))
        }
    }

    @Test
    fun `numero de corrida invalido ou repetido e par grupo moto repetido falham sem mudar banco`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val cases = listOf(
                buildBackupJson(rides = listOf(rideJson("r-1", number = 0))),
                buildBackupJson(rides = listOf(rideJson("r-1", number = -3))),
                buildBackupJson(
                    rides = listOf(
                        rideJson("r-1", number = 5, groupKey = "g-1", bikeIndex = 0),
                        rideJson("r-2", number = 5, groupKey = "g-2", bikeIndex = 0),
                    ),
                ),
                buildBackupJson(
                    rides = listOf(
                        rideJson("r-1", number = 5, groupKey = "g-dup", bikeIndex = 0),
                        rideJson("r-2", number = 6, groupKey = "g-dup", bikeIndex = 0),
                    ),
                ),
            )
            for (json in cases) {
                assertRestoreError(db, json, BackupValidationError.CORRUPTED_DATA)
                assertEquals("Base Sentinela", db.base().settings()?.name)
            }
        }
    }

    @Test
    fun `proximo numero de corrida ajusta para o maior numero mais um e assume padrao sem configuracao`() = runBlocking {
        withDb { db ->
            val withLowCounter = buildBackupJson(
                baseSettings = listOf(baseSettingsJson(name = "Base A", nextRideNumber = 3)),
                rides = listOf(rideJson("r-1", number = 42, groupKey = "g-1")),
            )
            LocalDataTransfer(db, now = { baseNow }).restoreJson(withLowCounter)
            assertEquals(43, db.base().settings()?.nextRideNumber)

            val withHigherCounter = buildBackupJson(
                baseSettings = listOf(baseSettingsJson(name = "Base B", nextRideNumber = 100)),
                rides = listOf(rideJson("r-2", number = 10, groupKey = "g-2")),
            )
            LocalDataTransfer(db, now = { baseNow }).restoreJson(withHigherCounter)
            assertEquals(100, db.base().settings()?.nextRideNumber)

            val withoutSettings = buildBackupJson(
                baseSettings = null,
                rides = listOf(rideJson("r-3", number = 7, groupKey = "g-3")),
            )
            LocalDataTransfer(db, now = { baseNow }).restoreJson(withoutSettings)
            assertEquals(8, db.base().settings()?.nextRideNumber)
        }
    }

    @Test
    fun `motoqueiro em duas corridas na rua ou segurado duas vezes falha sem mudar banco`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val driverOnRoad = driverJson("d-1", "Carlos", DriverState.ON_ROAD, place = null)
            val driverAtBase = driverJson("d-2", "Joao", DriverState.AT_BASE, place = 1)

            val twoOnRoadSameDriver = buildBackupJson(
                drivers = listOf(driverOnRoad),
                rides = listOf(
                    rideJson("r-1", number = 1, status = RideStatus.ON_ROAD, groupKey = "g-1", driverId = "d-1"),
                    rideJson("r-2", number = 2, status = RideStatus.ON_ROAD, groupKey = "g-2", driverId = "d-1"),
                ),
            )
            assertRestoreError(db, twoOnRoadSameDriver, BackupValidationError.CORRUPTED_DATA)

            val twoHeldSameDriver = buildBackupJson(
                drivers = listOf(driverAtBase),
                rides = listOf(
                    rideJson("r-1", number = 1, status = RideStatus.WAITING, groupKey = "g-1", heldDriverId = "d-2"),
                    rideJson("r-2", number = 2, status = RideStatus.WAITING, groupKey = "g-2", heldDriverId = "d-2"),
                ),
            )
            assertRestoreError(db, twoHeldSameDriver, BackupValidationError.CORRUPTED_DATA)
            assertEquals("Base Sentinela", db.base().settings()?.name)
        }
    }

    @Test
    fun `corrida na rua exige motoqueiro na rua existente e permite motoqueiro na rua livre`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val driverAtBase = driverJson("d-base", "Joao", DriverState.AT_BASE, place = 1)
            val driverOnRoad = driverJson("d-road", "Carlos", DriverState.ON_ROAD, place = null)

            val invalidCases = listOf(
                buildBackupJson(
                    drivers = listOf(driverOnRoad),
                    rides = listOf(rideJson("r-1", number = 1, status = RideStatus.ON_ROAD, driverId = null)),
                ),
                buildBackupJson(
                    drivers = listOf(driverAtBase),
                    rides = listOf(rideJson("r-1", number = 1, status = RideStatus.ON_ROAD, driverId = "d-base")),
                ),
                buildBackupJson(
                    drivers = listOf(driverOnRoad),
                    rides = listOf(rideJson("r-1", number = 1, status = RideStatus.ON_ROAD, driverId = "d-inexistente")),
                ),
                buildBackupJson(
                    drivers = listOf(driverAtBase),
                    rides = listOf(rideJson("r-1", number = 1, status = RideStatus.WAITING, heldDriverId = "d-inexistente")),
                ),
                buildBackupJson(
                    drivers = listOf(driverAtBase),
                    rides = listOf(rideJson("r-1", number = 1, status = RideStatus.DONE, driverId = "d-inexistente")),
                ),
            )
            for (json in invalidCases) {
                assertRestoreError(db, json, BackupValidationError.CORRUPTED_DATA)
                assertEquals("Base Sentinela", db.base().settings()?.name)
            }

            // Motoqueiro ON_ROAD sem corrida é permitido (voltando para a base ou corrida já encerrada).
            val validFreeOnRoad = buildBackupJson(drivers = listOf(driverOnRoad), rides = emptyList())
            LocalDataTransfer(db, now = { baseNow }).restoreJson(validFreeOnRoad)
            assertEquals(DriverState.ON_ROAD.name, db.rides().driver("d-road")?.state)
            assertNull(db.rides().driver("d-road")?.place)
        }
    }

    @Test
    fun `lugares da fila furados ou empatados sao recompactados e quem saiu perde o lugar`() = runBlocking {
        withDb { db ->
            val json = buildBackupJson(
                drivers = listOf(
                    driverJson("d-5", "Quinto", DriverState.AT_BASE, place = 9, since = 100L),
                    driverJson("d-b", "Empate B", DriverState.AT_BASE, place = 3, since = 200L),
                    driverJson("d-a", "Empate A", DriverState.AT_BASE, place = 3, since = 200L),
                    driverJson("d-early", "Mais cedo", DriverState.AT_BASE, place = 3, since = 100L),
                    driverJson("d-null", "Sem lugar", DriverState.AT_BASE, place = null, since = 50L),
                    driverJson("d-road", "Na rua", DriverState.ON_ROAD, place = 1, since = 10L),
                    driverJson("d-away", "Fora", DriverState.AWAY, place = 2, since = 10L),
                ),
            )
            LocalDataTransfer(db, now = { baseNow }).restoreJson(json)

            val byId = db.rides().allDrivers().associateBy { it.id }
            assertEquals(1, byId.getValue("d-early").place)
            assertEquals(2, byId.getValue("d-a").place)
            assertEquals(3, byId.getValue("d-b").place)
            assertEquals(4, byId.getValue("d-5").place)
            assertEquals(5, byId.getValue("d-null").place)
            assertNull(byId.getValue("d-road").place)
            assertNull(byId.getValue("d-away").place)
        }
    }

    @Test
    fun `corrida com passageiro inexistente e cliente com bairro inexistente limpam referencia`() = runBlocking {
        withDb { db ->
            val json = buildBackupJson(
                clients = listOf(
                    JSONObject()
                        .put("id", "c-1")
                        .put("name", "Maria")
                        .put("phone", "+5534900000001")
                        .put("savedNeighborhoodId", "p-sumiu")
                        .put("createdAt", baseNow - 5_000L),
                ),
                rides = listOf(
                    rideJson("r-1", number = 1, status = RideStatus.WAITING, passengerId = "c-fantasma"),
                ),
            )
            LocalDataTransfer(db, now = { baseNow }).restoreJson(json)

            assertNull(db.rides().ride("r-1")?.passengerId)
            assertNull(db.dao().client("c-1")?.savedNeighborhoodId)
        }
    }

    @Test
    fun `passageiro apagado nao volta e corrida ja encerrada nao reabre pela copia antiga`() = runBlocking {
        withDb { db ->
            seedMinimalBase(db)
            db.base().savePlaces(listOf(PlaceEntity("p-centro", "Centro", 800L, false)))
            db.dao().saveClient(
                ClientEntity(
                    id = "c-maria",
                    name = "Maria Silva",
                    phone = "+5534900000001",
                    savedAddress = "Rua das Flores, 50",
                    savedNeighborhoodId = "p-centro",
                    createdAt = baseNow - 100_000L,
                ),
            )
            db.dao().saveClient(
                ClientEntity(
                    id = "c-joao",
                    name = "Joao Souza",
                    phone = "+5534900000002",
                    savedAddress = "Av Brasil, 10",
                    createdAt = baseNow - 100_000L,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatMaria,
                    displayLabel = "Maria Silva",
                    clientId = "c-maria",
                    paused = false,
                    lastSeenAt = baseNow - 5_000L,
                    detectedPhone = "5534900000001",
                    attentionReason = AttentionReason.HUMAN.name,
                    attentionAt = baseNow - 4_000L,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatJoao,
                    displayLabel = "Joao Souza",
                    clientId = "c-joao",
                    paused = false,
                    lastSeenAt = baseNow - 5_000L,
                ),
            )
            // Cópia antiga tirada com r-fecha ainda WAITING e r-velha já DONE.
            db.rides().insert(
                listOf(
                    sampleRide(
                        id = "r-fecha",
                        number = 1,
                        status = RideStatus.WAITING,
                        groupKey = "g-1",
                        passengerId = "c-maria",
                        conversationId = chatMaria,
                        passengerName = "Maria Silva",
                        passengerPhone = "+5534900000001",
                        pickup = "Rua das Flores, 50",
                        dropoff = "Praca",
                        createdAt = baseNow - 50_000L,
                    ),
                    sampleRide(
                        id = "r-velha",
                        number = 2,
                        status = RideStatus.DONE,
                        groupKey = "g-2",
                        passengerId = "c-maria",
                        conversationId = chatMaria,
                        passengerName = "Maria Silva",
                        passengerPhone = "+5534900000001",
                        pickup = "Rua das Flores, 50",
                        dropoff = "Centro",
                        createdAt = baseNow - 80_000L,
                        finishedAt = baseNow - 70_000L,
                    ),
                ),
            )
            val backupTombstoneAt = baseNow - 500_000L
            db.passengers().insertErasedClient(ErasedClientEntity("c-antigo", backupTombstoneAt))
            val oldBackup = LocalDataTransfer(db, now = { baseNow }).exportJson()

            // Neste celular, r-fecha terminou e Maria pediu para apagar os dados.
            val finishedAt = baseNow + 10_000L
            db.rides().save(
                listOf(
                    db.rides().ride("r-fecha")!!.copy(status = RideStatus.DONE.name, finishedAt = finishedAt),
                ),
            )
            val erasedAt = baseNow + 20_000L
            val outcome = erasePassenger(db, "c-maria", erasedAt, byOwner = true)
            assertTrue(outcome.erased)

            // Restaura a cópia antiga duas vezes para garantir idempotência da proteção e união das lápides.
            val transfer = LocalDataTransfer(db, now = { baseNow + 30_000L })
            transfer.restoreJson(oldBackup)
            transfer.restoreJson(oldBackup)

            val maria = db.dao().client("c-maria")
            assertNotNull(maria)
            assertEquals(ANONYMIZED_CLIENT_NAME, maria!!.name)
            assertEquals("", maria.phone)
            assertNull(maria.savedAddress)
            assertNull(maria.savedNeighborhoodId)
            assertEquals(erasedAt, maria.anonymizedAt)

            val mariaBinding = db.dao().messagingBinding(chatMaria)
            assertEquals(ANONYMIZED_CONVERSATION_LABEL, mariaBinding?.displayLabel)
            assertNull(mariaBinding?.detectedPhone)
            assertNull(mariaBinding?.attentionReason)
            assertNull(db.dao().conversation(chatMaria))
            assertNull(db.menus().get(chatMaria))

            val rideClosed = db.rides().ride("r-fecha")!!
            assertEquals(RideStatus.DONE.name, rideClosed.status)
            assertNull(rideClosed.passengerId)
            assertEquals(ANONYMIZED_CLIENT_NAME, rideClosed.passengerName)
            assertEquals("", rideClosed.pickup)
            assertEquals("", rideClosed.dropoff)

            val rideOld = db.rides().ride("r-velha")!!
            assertEquals(RideStatus.DONE.name, rideOld.status)
            assertNull(rideOld.passengerId)
            assertEquals(ANONYMIZED_CLIENT_NAME, rideOld.passengerName)
            assertEquals("", rideOld.pickup)

            // Quem não foi apagado volta normalmente; as lápides da cópia e deste celular se somam.
            assertEquals("Joao Souza", db.dao().client("c-joao")?.name)
            assertEquals(
                listOf(
                    ErasedClientEntity("c-antigo", backupTombstoneAt),
                    ErasedClientEntity("c-maria", erasedAt),
                ),
                db.passengers().erasedClients(),
            )
        }
    }

    @Test
    fun `corrida sem cadastro limpa aqui nao volta com nome e endereco por uma copia antiga`() = runBlocking {
        withDb { db ->
            seedMinimalBase(db)
            db.rides().insert(
                listOf(
                    sampleRide(
                        id = "r-14", number = 14, status = RideStatus.CANCELLED, groupKey = "g-14", passengerId = null, conversationId = null,
                        passengerName = "Bia", passengerPhone = "+5534900000077", pickup = "Rua Bahia, 45", dropoff = "Hospital", createdAt = baseNow - 50_000L,
                    ).copy(finishedAt = baseNow - 40_000L),
                ),
            )
            val old = LocalDataTransfer(db, now = { baseNow }).exportJson()
            assertTrue(RideStore(db, now = { baseNow }).eraseRide("r-14"))

            LocalDataTransfer(db, now = { baseNow }).restoreJson(old)

            val row = db.rides().ride("r-14")!!
            assertEquals(ANONYMIZED_CLIENT_NAME, row.passengerName)
            assertEquals("", row.passengerPhone + row.pickup + row.dropoff)
            assertEquals(14, row.number)
        }
    }

    @Test
    fun `copia truncada de outro app sem tabela obrigatoria ou com tabela antiga nao muda banco`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val valid = buildBackupJson(baseSettings = listOf(baseSettingsJson(name = "Outra")))
            val truncated = valid.dropLast(15)
            assertRestoreError(db, truncated, BackupValidationError.CORRUPTED_DATA)

            val otherApp = JSONObject(valid).put("application", "Outro App").toString()
            assertRestoreError(db, otherApp, BackupValidationError.NOT_MOTOTAXI_EM_DIA)

            val missingRides = JSONObject(valid).apply { getJSONObject("tables").remove("rides") }.toString()
            assertRestoreError(db, missingRides, BackupValidationError.CORRUPTED_DATA)

            val legacyTable = JSONObject(valid).apply { getJSONObject("tables").put("orders", JSONArray()) }.toString()
            assertRestoreError(db, legacyTable, BackupValidationError.CORRUPTED_DATA)

            assertEquals("Base Sentinela", db.base().settings()?.name)
        }
    }

    @Test
    fun `preco ou valor negativo em qualquer tabela falha sem mudar banco`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val driver = driverJson("d-1", "Carlos", DriverState.AWAY, place = null)
            val cases = listOf(
                buildBackupJson(places = listOf(placeJson("p-1", "Centro", priceCents = -1L))),
                buildBackupJson(rides = listOf(rideJson("r-1", number = 1, priceCents = -100L))),
                buildBackupJson(rides = listOf(rideJson("r-1", number = 1, changeForCents = -50L))),
                buildBackupJson(baseSettings = listOf(baseSettingsJson(nightExtraCents = -1L))),
                buildBackupJson(baseSettings = listOf(baseSettingsJson(dailyFeeCents = -1L))),
                buildBackupJson(baseSettings = listOf(baseSettingsJson().put("normalPriceCents", -1L))),
                buildBackupJson(drivers = listOf(driver), feePayments = listOf(feeJson("d-1", "2026-12-30", cents = -10L))),
            )
            for (json in cases) {
                assertRestoreError(db, json, BackupValidationError.CORRUPTED_DATA)
                assertEquals("Base Sentinela", db.base().settings()?.name)
            }
        }
    }

    @Test
    fun `enum desconhecido minuto fora da faixa dia invalido e data de diaria invalida falham`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            val driver = driverJson("d-1", "Carlos", DriverState.AWAY, place = null)
            val cases = listOf(
                buildBackupJson(rides = listOf(rideJson("r-1", number = 1).put("status", "UNKNOWN"))),
                buildBackupJson(rides = listOf(rideJson("r-1", number = 1).put("kind", "TAXI"))),
                buildBackupJson(rides = listOf(rideJson("r-1", number = 1).put("parcelPayer", "NOBODY"))),
                buildBackupJson(drivers = listOf(driverJson("d-1", "Carlos", DriverState.AWAY, null).put("state", "FLYING"))),
                buildBackupJson(baseSettings = listOf(baseSettingsJson().put("priceRule", "RANDOM"))),
                buildBackupJson(baseSettings = listOf(baseSettingsJson(nightStartMinute = 1440))),
                buildBackupJson(baseHours = listOf(hoursJson(dayOfWeek = 0, openMinute = 0, closeMinute = 600))),
                buildBackupJson(baseHours = listOf(hoursJson(dayOfWeek = 8, openMinute = 0, closeMinute = 600))),
                buildBackupJson(baseHours = listOf(hoursJson(dayOfWeek = 1, openMinute = 1440, closeMinute = 1440))),
                buildBackupJson(baseHours = listOf(hoursJson(dayOfWeek = 1, openMinute = 0, closeMinute = 1441))),
                buildBackupJson(drivers = listOf(driver), feePayments = listOf(feeJson("d-1", "2026-02-30", cents = 1_000L))),
            )
            for (json in cases) {
                assertRestoreError(db, json, BackupValidationError.CORRUPTED_DATA)
                assertEquals("Base Sentinela", db.base().settings()?.name)
            }
        }
    }

    @Test
    fun `versao mais nova recusa inclusive numeros antigos de teste e versao zero recusa como antiga`() = runBlocking {
        withDb { db ->
            seedSentinelBase(db)
            for (newer in listOf(2, 13, 14)) {
                val json = buildBackupJson(databaseVersion = newer)
                assertRestoreError(db, json, BackupValidationError.NEWER_APP_VERSION)
            }
            assertRestoreError(db, buildBackupJson(databaseVersion = 0), BackupValidationError.OLDER_UNSUPPORTED_VERSION)
            assertEquals("Base Sentinela", db.base().settings()?.name)
        }
    }

    @Test
    fun `apagar dados limpa tabelas da base e mantem lapides`() = runBlocking {
        withDb { db ->
            seedMinimalBase(db)
            db.base().savePlaces(listOf(PlaceEntity("p-1", "Centro", 800L, false)))
            db.rides().saveDrivers(listOf(DriverEntity("d-1", "Carlos", "+5534900000011", DriverState.AT_BASE.name, 1, baseNow, false)))
            db.rides().insert(listOf(sampleRide("r-1", 1, status = RideStatus.WAITING)))
            db.rides().receiveFee(FeePaymentEntity("d-1", "2026-12-30", 2_000L, baseNow))
            db.passengers().insertErasedClient(ErasedClientEntity("c-erased", baseNow - 5_000L))

            LocalDataTransfer(db, now = { baseNow }).erase()

            assertNull(db.base().settings())
            assertTrue(db.base().hours().isEmpty())
            assertTrue(db.base().allPlaces().isEmpty())
            assertTrue(db.rides().allDrivers().isEmpty())
            assertTrue(db.rides().all().isEmpty())
            assertTrue(db.rides().allFees().isEmpty())
            assertEquals(listOf(ErasedClientEntity("c-erased", baseNow - 5_000L)), db.passengers().erasedClients())
        }
    }

    private suspend fun withDb(block: suspend (AppDatabase) -> Unit) {
        val db = openInMemoryDb()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private suspend fun withPair(block: suspend (AppDatabase, AppDatabase) -> Unit) {
        val source = openInMemoryDb()
        val target = openInMemoryDb()
        try {
            block(source, target)
        } finally {
            source.close()
            target.close()
        }
    }

    private fun openInMemoryDb(): AppDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    private suspend fun seedMinimalBase(db: AppDatabase) {
        db.base().saveSettings(
            BaseSettingsEntity(
                singleton = 1,
                name = "Base Teste",
                city = "Monte Carmelo, MG",
                acceptsParcels = true,
                acceptsCash = true,
                acceptsPix = true,
                priceRule = PriceRule.HIGHEST.name,
                nightExtraCents = 0L,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                dailyFeeCents = 0L,
                scheduledAlertMinutes = 15,
                nextRideNumber = 1,
            ),
        )
        db.base().saveHours(listOf(BaseHoursEntity(1, true, 0, 1440)))
    }

    private suspend fun seedSentinelBase(db: AppDatabase) {
        db.base().saveSettings(
            BaseSettingsEntity(
                singleton = 1,
                name = "Base Sentinela",
                city = "Monte Carmelo, MG",
                acceptsParcels = true,
                acceptsCash = true,
                acceptsPix = true,
                priceRule = PriceRule.HIGHEST.name,
                nightExtraCents = 0L,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                dailyFeeCents = 0L,
                scheduledAlertMinutes = 15,
                nextRideNumber = 1,
            ),
        )
    }

    private suspend fun assertRestoreError(db: AppDatabase, json: String, expected: BackupValidationError) {
        try {
            LocalDataTransfer(db, now = { baseNow }).restoreJson(json)
            fail("Esperava erro $expected")
        } catch (e: BackupValidationException) {
            assertEquals(expected, e.error)
        }
    }

    private fun exportedRideIds(json: String): Set<String> {
        val array = JSONObject(json).getJSONObject("tables").getJSONArray("rides")
        return buildSet {
            for (index in 0 until array.length()) {
                add(array.getJSONObject(index).getString("id"))
            }
        }
    }

    private fun sampleRide(
        id: String,
        number: Int,
        kind: RideKind = RideKind.PASSENGER,
        status: RideStatus = RideStatus.WAITING,
        groupKey: String = "g-$id",
        bikeIndex: Int = 0,
        passengerId: String? = null,
        conversationId: String? = null,
        passengerName: String = "",
        passengerPhone: String = "",
        pickup: String = "Rua Goias, 120",
        dropoff: String = "Rodoviaria",
        priceCents: Long? = 800L,
        note: String = "",
        changeForCents: Long? = null,
        parcelWhat: String = "",
        parcelReceiver: String = "",
        parcelPayer: ParcelPayer? = null,
        driverId: String? = null,
        heldDriverId: String? = null,
        askedAt: Long? = null,
        calledAt: Long? = null,
        driverPlaceBefore: Int? = null,
        outOfTurn: Boolean = false,
        passengerNoticePending: Boolean = false,
        toldDriverName: String? = null,
        correctionPending: Boolean = false,
        createdAt: Long = baseNow - 60_000L,
        finishedAt: Long? = null,
    ) = RideEntity(
        id = id,
        number = number,
        kind = kind.name,
        status = status.name,
        groupKey = groupKey,
        bikeIndex = bikeIndex,
        passengerId = passengerId,
        conversationId = conversationId,
        passengerName = passengerName,
        passengerPhone = passengerPhone,
        pickup = pickup,
        dropoff = dropoff,
        priceCents = priceCents,
        note = note,
        changeForCents = changeForCents,
        parcelWhat = parcelWhat,
        parcelReceiver = parcelReceiver,
        parcelPayer = parcelPayer?.name,
        scheduledAt = null,
        createdAt = createdAt,
        driverId = driverId,
        heldDriverId = heldDriverId,
        askedAt = askedAt,
        calledAt = calledAt,
        driverPlaceBefore = driverPlaceBefore,
        outOfTurn = outOfTurn,
        passengerNoticePending = passengerNoticePending,
        toldDriverName = toldDriverName,
        correctionPending = correctionPending,
        cancelAskedAt = null,
        finishedAt = finishedAt,
    )

    private fun buildBackupJson(
        databaseVersion: Int = LocalDataTransfer.BACKUP_FORMAT_VERSION,
        clients: List<JSONObject> = emptyList(),
        erasedClients: List<JSONObject> = emptyList(),
        drivers: List<JSONObject> = emptyList(),
        places: List<JSONObject> = emptyList(),
        baseSettings: List<JSONObject>? = listOf(baseSettingsJson()),
        baseHours: List<JSONObject> = emptyList(),
        rides: List<JSONObject> = emptyList(),
        feePayments: List<JSONObject> = emptyList(),
    ): String {
        val tables = JSONObject()
            .put("clients", JSONArray(clients))
            .put("erased_clients", JSONArray(erasedClients))
            .put("drivers", JSONArray(drivers))
            .put("places", JSONArray(places))
            .put("base_hours", JSONArray(baseHours))
            .put("rides", JSONArray(rides))
            .put("fee_payments", JSONArray(feePayments))
            .put("messaging_bindings", JSONArray())
            .put("bot_settings", JSONArray())
            .put("conversation_preferences", JSONArray())
        if (baseSettings != null) {
            tables.put("base_settings", JSONArray(baseSettings))
        }
        return JSONObject()
            .put("application", "Mototáxi em Dia")
            .put("databaseVersion", databaseVersion)
            .put("exportedAt", "2026-12-30T18:00:00Z")
            .put("tables", tables)
            .put("ownerMarks", JSONArray())
            .toString()
    }

    private fun baseSettingsJson(
        name: String = "Base Teste",
        nightExtraCents: Long = 0L,
        nightStartMinute: Int = 22 * 60,
        dailyFeeCents: Long = 0L,
        nextRideNumber: Int = 1,
    ): JSONObject = JSONObject()
        .put("singleton", 1)
        .put("name", name)
        .put("city", "Monte Carmelo, MG")
        .put("acceptsParcels", 1)
        .put("acceptsCash", 1)
        .put("acceptsPix", 1)
        .put("priceRule", PriceRule.HIGHEST.name)
        .put("nightExtraCents", nightExtraCents)
        .put("nightStartMinute", nightStartMinute)
        .put("nightEndMinute", 6 * 60)
        .put("dailyFeeCents", dailyFeeCents)
        .put("scheduledAlertMinutes", 15)
        .put("nextRideNumber", nextRideNumber)

    private fun hoursJson(dayOfWeek: Int, openMinute: Int, closeMinute: Int): JSONObject = JSONObject()
        .put("dayOfWeek", dayOfWeek)
        .put("open", 1)
        .put("openMinute", openMinute)
        .put("closeMinute", closeMinute)

    private fun placeJson(id: String, name: String, priceCents: Long): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("priceCents", priceCents)
        .put("archived", 0)

    private fun driverJson(
        id: String,
        name: String,
        state: DriverState,
        place: Int?,
        since: Long = baseNow - 60_000L,
        archived: Boolean = false,
    ): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("phone", "+5534900000099")
        .put("state", state.name)
        .put("place", place ?: JSONObject.NULL)
        .put("since", since)
        .put("archived", if (archived) 1 else 0)

    private fun rideJson(
        id: String,
        number: Int,
        status: RideStatus = RideStatus.WAITING,
        groupKey: String = "g-$id",
        bikeIndex: Int = 0,
        passengerId: String? = null,
        priceCents: Long? = 800L,
        changeForCents: Long? = null,
        driverId: String? = null,
        heldDriverId: String? = null,
    ): JSONObject = JSONObject()
        .put("id", id)
        .put("number", number)
        .put("kind", RideKind.PASSENGER.name)
        .put("status", status.name)
        .put("groupKey", groupKey)
        .put("bikeIndex", bikeIndex)
        .put("passengerId", passengerId ?: JSONObject.NULL)
        .put("conversationId", JSONObject.NULL)
        .put("passengerName", "")
        .put("passengerPhone", "")
        .put("pickup", "Rua Goias, 120")
        .put("dropoff", "Rodoviaria")
        .put("priceCents", priceCents ?: JSONObject.NULL)
        .put("note", "")
        .put("changeForCents", changeForCents ?: JSONObject.NULL)
        .put("parcelWhat", "")
        .put("parcelReceiver", "")
        .put("parcelPayer", JSONObject.NULL)
        .put("scheduledAt", JSONObject.NULL)
        .put("createdAt", baseNow - 60_000L)
        .put("driverId", driverId ?: JSONObject.NULL)
        .put("heldDriverId", heldDriverId ?: JSONObject.NULL)
        .put("askedAt", JSONObject.NULL)
        .put("calledAt", JSONObject.NULL)
        .put("driverPlaceBefore", JSONObject.NULL)
        .put("outOfTurn", 0)
        .put("passengerNoticePending", 0)
        .put("toldDriverName", JSONObject.NULL)
        .put("correctionPending", 0)
        .put("cancelAskedAt", JSONObject.NULL)
        .put("finishedAt", JSONObject.NULL)

    private fun feeJson(driverId: String, day: String, cents: Long): JSONObject = JSONObject()
        .put("driverId", driverId)
        .put("day", day)
        .put("cents", cents)
        .put("receivedAt", baseNow - 10_000L)
}
