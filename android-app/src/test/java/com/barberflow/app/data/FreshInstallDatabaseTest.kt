package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataModule
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.RestoreCompletion
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.eraseAllLocalData
import com.barberflow.app.initializeStoreTimezoneIfEmpty
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import com.barberflow.app.messaging.testRide
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.FeePaymentEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.CreateResult
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.RideDraft
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FreshInstallDatabaseTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun openProductionDatabase(): AppDatabase = LocalDataModule.database(context)

    @Before
    fun setUp() {
        AppDatabase.closeForTest()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    @After
    fun tearDown() {
        AppDatabase.closeForTest()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    @Test
    fun newInstallOpensRecordsAndKeepsRide() = runBlocking<Unit> {
        val expectedDbFile = context.getDatabasePath("mototaxi-em-dia.db")
        assertFalse(expectedDbFile.exists())
        val now = 1_797_500_000_000L
        val conversationId = "wa:" + "a".repeat(64)

        val centro = PlaceEntity("p-centro", "Centro", priceCents = 800L, archived = false)
        val rodoviaria = PlaceEntity("p-rodoviaria", "Rodoviária", priceCents = 1_200L, archived = false)
        val driver = DriverEntity("mot-1", "João Moto", "(34) 90000-0101", DriverState.AT_BASE.name, place = 1, since = now, archived = false)
        val baseSettings = BaseSettings(name = "Base do Zé", city = "Monte Carmelo, MG", dailyFeeCents = 2_500L)

        val activeDb = openProductionDatabase()
        assertSame(AppDatabase.open(context), activeDb)
        assertEquals("mototaxi-em-dia.db", AppDatabase.DATABASE_NAME)
        assertEquals("mototaxi-em-dia.db", activeDb.openHelper.databaseName)

        activeDb.base().saveSettings(baseSettings.toEntity(nextRideNumber = 1))
        activeDb.base().savePlaces(listOf(centro, rodoviaria))
        activeDb.rides().saveDrivers(listOf(driver))
        activeDb.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Lucas Teste",
                phone = "(34) 90000-0000",
                createdAt = now - 120_000L,
            ),
        )

        val store = RideStore(activeDb, now = { now })
        val result = store.create(
            RideRequest(
                draft = RideDraft(
                    pickup = "Rua das Flores, 120, Centro",
                    pickupPlaceId = centro.id,
                    dropoff = "Rodoviária",
                    dropoffPlaceId = rodoviaria.id,
                ),
                priceCents = 1_200L,
                groupKey = "ride-fresh-1",
                passengerId = "cli-1",
                conversationId = conversationId,
                name = "Lucas Teste",
                phone = "(34) 90000-0000",
                note = "Portão azul",
            ),
        )
        assertTrue("Esperava CreateResult.Created, veio $result", result is CreateResult.Created)
        val createdNumbers = (result as CreateResult.Created).numbers
        assertEquals(listOf(1), createdNumbers)
        val createdRide = activeDb.rides().group("ride-fresh-1").single()
        assertEquals(1_200L, createdRide.priceCents)
        assertEquals(1, createdRide.number)
        val readableBeforeClose = activeDb.openHelper.readableDatabase
        assertEquals(1, readableBeforeClose.version)
        assertTrue("Esperava arquivo físico mototaxi-em-dia.db em ${expectedDbFile.absolutePath}", expectedDbFile.exists())
        assertEquals("mototaxi-em-dia.db", expectedDbFile.name)
        assertEquals("mototaxi-em-dia.db", File(requireNotNull(readableBeforeClose.path)).name)

        AppDatabase.closeForTest()

        val reopened = openProductionDatabase()
        assertNotSame(activeDb, reopened)
        assertEquals("mototaxi-em-dia.db", reopened.openHelper.databaseName)
        assertEquals(1, reopened.openHelper.readableDatabase.version)

        val persistedRide = reopened.rides().ride(createdRide.id)
        assertNotNull(persistedRide)
        assertEquals(createdRide, persistedRide)
        assertEquals("Base do Zé", reopened.base().settings()?.name)
        assertEquals(2, reopened.base().places().size)
        assertEquals(1, reopened.rides().drivers().size)
    }

    @Test
    fun schemaHasNoAgendaOrAdegaTables() {
        val db = openProductionDatabase()
        assertEquals("mototaxi-em-dia.db", db.openHelper.databaseName)
        val readable = db.openHelper.readableDatabase
        assertEquals(1, readable.version)
        val dbFile = context.getDatabasePath("mototaxi-em-dia.db")
        assertTrue("Esperava arquivo físico mototaxi-em-dia.db em ${dbFile.absolutePath}", dbFile.exists())
        assertEquals("mototaxi-em-dia.db", File(requireNotNull(readable.path)).name)

        val tables = mutableSetOf<String>()
        readable.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables += cursor.getString(0)
            }
        }

        val removedTables = listOf(
            "appointments",
            "reminders",
            "services",
            "professionals",
            "working_hours",
            "time_blocks",
            "booking_operations",
            "local_audit_events",
            "message_templates",
            "conversation_metrics",
            "categories",
            "products",
            "product_variants",
            "neighborhoods",
            "store_settings",
            "store_hours",
            "orders",
            "order_items",
            "order_events",
        )
        for (table in removedTables) {
            assertFalse("Tabela removida ainda presente em sqlite_master: $table", table in tables)
        }

        val expectedV1Tables = setOf(
            "inbound_events",
            "outbox",
            "bot_settings",
            "clients",
            "conversation_sessions",
            "messaging_bindings",
            "conversation_preferences",
            "conversation_menus",
            "rides",
            "drivers",
            "places",
            "base_settings",
            "base_hours",
            "fee_payments",
            "erased_clients",
        )
        for (table in expectedV1Tables) {
            assertTrue("Tabela v1 esperada ausente em sqlite_master: $table", table in tables)
        }

        assertEquals(
            setOf("conversationId", "clientId", "step", "updatedAt", "orderKey"),
            tableColumns(readable, "conversation_sessions"),
        )
        assertEquals(
            setOf("singleton", "timeoutMinutes", "stylePresetId"),
            tableColumns(readable, "conversation_preferences"),
        )
    }

    private fun tableColumns(db: SupportSQLiteDatabase, tableName: String): Set<String> {
        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                columns += cursor.getString(nameIdx)
            }
        }
        return columns
    }

    @Test
    fun `initializeStoreTimezoneIfEmpty adopts device Brazilian timezone on empty database without turning robot on`() = runBlocking<Unit> {
        val previousTimeZone = TimeZone.getDefault()
        val fixedNow = Instant.parse("2026-12-17T20:00:00Z")
        val messaging = MessagingSettings(context)
        try {
            messaging.clearLocalData()
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val db = openProductionDatabase()

            assertEquals("America/Manaus", initializeStoreTimezoneIfEmpty(db, now = fixedNow))
            assertEquals(BotSettingsEntity(paused = true, timezone = "America/Manaus"), db.dao().settingsValue())
            assertFalse("criar bot_settings nunca pode ligar o robô", messaging.operationalEnabled)
            assertTrue("criar bot_settings nunca pode despausar o robô", messaging.paused)

            // Com bot_settings já salvo, mudar o fuso do celular nunca sobrescreve o fuso da base.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Rio_Branco"))
            assertNull(initializeStoreTimezoneIfEmpty(db, now = fixedNow))
            assertEquals("America/Manaus", db.dao().settingsValue()?.timezone)

            // Celular fora do Brasil em banco vazio não grava linha em bot_settings.
            val foreignDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
                assertNull(initializeStoreTimezoneIfEmpty(foreignDb, now = fixedNow))
                assertNull(foreignDb.dao().settingsValue())
            } finally {
                foreignDb.close()
            }
        } finally {
            messaging.clearLocalData()
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `initializeStoreTimezoneIfEmpty never writes timezone when database already has any business data`() = runBlocking<Unit> {
        val previousTimeZone = TimeZone.getDefault()
        val fixedNow = Instant.parse("2026-12-17T20:00:00Z")
        val nowMs = fixedNow.toEpochMilli()
        val convId = "wa:" + "a".repeat(64)
        val cases: List<Pair<String, suspend (AppDatabase) -> Unit>> = listOf(
            "rides" to { d -> d.rides().insert(listOf(testRide("ride-1", createdAt = nowMs))) },
            "drivers" to { d ->
                d.rides().saveDrivers(
                    listOf(DriverEntity("mot-1", "João Moto", "(34) 90000-0101", DriverState.AT_BASE.name, place = 1, since = nowMs, archived = false)),
                )
            },
            "places" to { d -> d.base().savePlaces(listOf(PlaceEntity("p-centro", "Centro", 800L, archived = false))) },
            "base_settings" to { d -> d.base().saveSettings(BaseSettings(name = "Base do Zé").toEntity(nextRideNumber = 1)) },
            "base_hours" to { d -> d.base().saveHours(listOf(BaseHoursEntity(dayOfWeek = 5, open = true, openMinute = 420, closeMinute = 1320))) },
            "fee_payments" to { d -> d.rides().receiveFee(FeePaymentEntity("mot-1", "2026-12-17", 2_500L, nowMs)) },
            "clients" to { d -> d.dao().saveClient(ClientEntity("cli-1", "Lucas Teste", "(34) 90000-0000")) },
            "messaging_bindings" to { d ->
                d.dao().saveMessagingBinding(MessagingBindingEntity(convId, "Lucas Teste", null, paused = false, lastSeenAt = nowMs))
            },
            "conversation_sessions" to { d ->
                d.dao().saveConversation(ConversationSessionEntity(convId, "cli-1", "MENU", nowMs, "ride-1"))
            },
            "conversation_preferences" to { d ->
                d.dao().saveConversationPreferences(ConversationPreferencesEntity(stylePresetId = "ENXUTO"))
            },
            "conversation_menus" to { d ->
                d.menus().save(ConversationMenuEntity(convId, RoomTalkStore.KIND, "{}", nowMs))
            },
            "inbound_events" to { d -> d.dao().insertEvent(InboundEventEntity("ev-1", nowMs)) },
            "outbox" to { d -> d.dao().enqueue(OutboxEntity("out-1", convId, "Oi", "k-1")) },
        )
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            for ((label, seed) in cases) {
                val caseDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
                try {
                    seed(caseDb)
                    assertEquals("tabela $label deve contar como dado existente", 1, caseDb.dao().hasAnyBusinessData())
                    assertNull("tabela $label não pode deixar gravar fuso sozinho", initializeStoreTimezoneIfEmpty(caseDb, now = fixedNow))
                    assertNull("bot_settings deve continuar vazio para $label", caseDb.dao().settingsValue())
                } finally {
                    caseDb.close()
                }
            }
        } finally {
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `after erasing data with erased_clients tombstones kept the device behaves like fresh install without re-enabling robot`() = runBlocking<Unit> {
        val previousTimeZone = TimeZone.getDefault()
        val fixedNow = Instant.parse("2026-12-17T20:00:00Z")
        val nowMs = fixedNow.toEpochMilli()
        val messaging = MessagingSettings(context)
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val db = openProductionDatabase()
            db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
            db.base().saveSettings(BaseSettings(name = "Base do Zé").toEntity(nextRideNumber = 1))
            db.dao().saveClient(ClientEntity("cli-1", "Lucas Teste", "(34) 90000-0000", createdAt = nowMs - 60_000L))
            assertTrue(erasePassenger(db, "cli-1", nowMs, byOwner = true).erased)
            messaging.clearLocalData()
            messaging.operationalEnabled = true
            messaging.paused = false

            val completion = eraseAllLocalData(
                pauseBeforeWrite = { messaging.paused = true },
                erase = { LocalDataTransfer(db).erase(context) },
                clearPreferences = { clearLocalDataAndStopRobotExtras(context) { messaging.clearLocalData() } },
            )
            assertEquals(RestoreCompletion.COMPLETE, completion)
            assertEquals("lápide LGPD sobrevive ao Apagar dados", 1, db.passengers().erasedClients().size)
            assertEquals("erased_clients não pode impedir comportamento de aparelho novo", 0, db.dao().hasAnyBusinessData())
            assertNull(db.dao().settingsValue())

            assertEquals("America/Manaus", initializeStoreTimezoneIfEmpty(db, now = fixedNow))
            assertEquals(BotSettingsEntity(paused = true, timezone = "America/Manaus"), db.dao().settingsValue())
            assertFalse("robô continua desligado após Apagar dados e inicializar fuso", messaging.operationalEnabled)
            assertTrue("robô continua pausado após Apagar dados e inicializar fuso", messaging.paused)
        } finally {
            messaging.clearLocalData()
            TimeZone.setDefault(previousTimeZone)
        }
    }
}
