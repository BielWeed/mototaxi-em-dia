package com.barberflow.app

import android.content.Context
import android.database.Cursor
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.util.MalformedJsonException
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import com.barberflow.app.contatos.DEVOLVIDA_EVENT_PREFIX
import com.barberflow.app.contatos.JUNTO_EVENT_PREFIX
import com.barberflow.app.contatos.MARCADO_EVENT_PREFIX
import com.barberflow.app.contatos.OUTRA_EVENT_PREFIX
import com.barberflow.app.contatos.SEPARADA_EVENT_PREFIX
import com.barberflow.app.contatos.SOLTA_EVENT_PREFIX
import com.barberflow.app.contatos.VARIOS_EVENT_PREFIX
import com.barberflow.app.contatos.devolvidaEventKey
import com.barberflow.app.contatos.ehConversaDaDonaSemCliente
import com.barberflow.app.contatos.ehConversaDevolvidaReconhecivel
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.takeCodePointsSafe
import com.barberflow.app.conversation.AttentionReason
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.withContextExactVm
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.mototaxi.data.ANONYMIZED_CLIENT_NAME
import com.barberflow.app.mototaxi.data.BaseHoursEntity
import com.barberflow.app.mototaxi.data.BaseSettingsEntity
import com.barberflow.app.mototaxi.data.DriverEntity
import com.barberflow.app.mototaxi.data.ErasedClientEntity
import com.barberflow.app.mototaxi.data.FeePaymentEntity
import com.barberflow.app.mototaxi.data.PlaceEntity
import com.barberflow.app.mototaxi.data.RideEntity
import com.barberflow.app.mototaxi.data.applyErasure
import com.barberflow.app.mototaxi.data.toEntity
import com.barberflow.app.mototaxi.talk.RoomTalkStore
import com.barberflow.app.mototaxi.talk.StoredTalk
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.PriceRule
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkState
import com.mototaxiemdia.core.TalkStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Reader
import java.io.StringReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

enum class BackupValidationError(val userMessage: String) {
    FILE_TOO_LARGE("Arquivo grande demais para restaurar (limite de 25 MB)."),
    TOO_MANY_RECORDS("Esta cópia passa do limite de 60 mil registros e não pode ser restaurada nesta versão."),
    NOT_MOTOTAXI_EM_DIA("Arquivo não é uma cópia do Mototáxi em Dia."),
    NEWER_APP_VERSION("Esta cópia foi feita numa versão mais nova do app."),
    OLDER_UNSUPPORTED_VERSION("Esta cópia é de uma versão antiga demais e não pode ser restaurada."),
    CORRUPTED_DATA("Arquivo de cópia inválido ou corrompido. Nada foi alterado."),
    READ_FAILED("Não foi possível ler o arquivo escolhido. Nada foi alterado."),
    OUT_OF_MEMORY("Faltou memória no celular para restaurar esta cópia. Feche outros apps e tente novamente. Nada foi alterado."),
}

class BackupValidationException(
    val error: BackupValidationError,
    detail: String = error.userMessage,
    cause: Throwable? = null,
) : IllegalArgumentException(detail, cause) {
    val userMessage: String get() = error.userMessage
}

class LocalDataTransfer internal constructor(
    private val db: AppDatabase,
    private val now: () -> Long = { Instant.now().toEpochMilli() },
    private val context: Context? = null,
    private val maxRestoreBytes: Int = MAX_RESTORE_BYTES,
    private val maxRestoreRecords: Int = MAX_RESTORE_RECORDS,
) {
    constructor(
        db: AppDatabase,
        now: () -> Long = { Instant.now().toEpochMilli() },
        context: Context? = null,
    ) : this(db, now, context, MAX_RESTORE_BYTES, MAX_RESTORE_RECORDS)

    init {
        require(maxRestoreBytes > 0 && maxRestoreRecords > 0)
    }

    companion object {
        const val BACKUP_FORMAT_VERSION = 1
        const val MAX_RESTORE_BYTES = 25 * 1024 * 1024
        const val MAX_RESTORE_RECORDS = 60_000
        /** Corridas recentes que a cópia leva sempre. A janela só encolhe na base que faz tantas corridas que nem 90 dias cabem. */
        internal val RECENT_RIDES_WINDOWS_MS = listOf(90L, 30L, 7L).map { it * 24L * 60L * 60L * 1_000L }
        private const val PRUNE_TARGET_PERCENT = 90L
        private const val APPLICATION_NAME = "Mototáxi em Dia"
        private const val MIN_SUPPORTED_SCHEMA_VERSION = BACKUP_FORMAT_VERSION.toLong()
        private const val MAX_SUPPORTED_SCHEMA_VERSION = BACKUP_FORMAT_VERSION.toLong()
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        // 2100-01-01T00:00:00Z: hora além disso é absurda e faria `ultima + 1` estourar em gravarEscolhaDoDono.
        private const val MAX_OWNER_MARK_AT_MS = 4_102_444_800_000L
        // Tetos bem acima do que cabe numa mensagem do WhatsApp (65.536): só barram arquivo adulterado. Um teto justo faria
        // o app gravar uma cópia que ele mesmo recusaria na hora de restaurar.
        private const val MAX_ID_LENGTH = 100_000
        private const val MAX_SHORT_TEXT_LENGTH = 100_000
        private const val MAX_PHONE_LENGTH = 100_000
        private const val MAX_LONG_TEXT_LENGTH = 100_000
        private const val MAX_ALERT_MINUTES = 1_440
        private val WA_CONVERSATION_ID = Regex("wa:[0-9a-f]{64}")
        private val ISO_DAY = Regex("\\d{4}-\\d{2}-\\d{2}")
        private val RIDE_STATUS_NAMES = RideStatus.entries.mapTo(HashSet()) { it.name }
        private val RIDE_KIND_NAMES = RideKind.entries.mapTo(HashSet()) { it.name }
        private val DRIVER_STATE_NAMES = DriverState.entries.mapTo(HashSet()) { it.name }
        private val PRICE_RULE_NAMES = PriceRule.entries.mapTo(HashSet()) { it.name }
        private val PARCEL_PAYER_NAMES = ParcelPayer.entries.mapTo(HashSet()) { it.name }

        private val EXPORT_TABLES = listOf(
            "clients",
            "erased_clients",
            "drivers",
            "places",
            "base_settings",
            "base_hours",
            "rides",
            "fee_payments",
            "messaging_bindings",
            "bot_settings",
            "conversation_preferences",
        )
        private val REQUIRED_TABLES = setOf(
            "clients",
            "drivers",
            "places",
            "base_hours",
            "rides",
            "fee_payments",
        )
        private val ALLOWED_TABLES = EXPORT_TABLES.toSet()

        // Os dois motivos que levam a sessão a HANDOFF (`humanHandoff` e `loopBreaker`): o robô só se cala por causa da sessão.
        private val HANDOFF_ATTENTION_REASONS = setOf(AttentionReason.HUMAN.name, AttentionReason.LOOP.name)

        /**
         * As escolhas da dona que moram em `inbound_events` (desbloqueio à mão, bloqueio pedido, conversa separada ou devolvida)
         * e vão na cópia, no campo `ownerMarks` da raiz. Cópia sem o campo continua valendo, e intervalos
         * [prefixo, prefixo com ';' no lugar de ':') usam o índice da chave sem varrer as mensagens.
         */
        private val OWNER_MARK_KEY_RANGES = listOf(
            SOLTA_EVENT_PREFIX,
            MARCADO_EVENT_PREFIX,
            VARIOS_EVENT_PREFIX,
            JUNTO_EVENT_PREFIX,
            OUTRA_EVENT_PREFIX,
            SEPARADA_EVENT_PREFIX,
            DEVOLVIDA_EVENT_PREFIX,
        ).map { prefix ->
            require(prefix.endsWith(':'))
            prefix to (prefix.dropLast(1) + ';')
        }

        // Ordem de exclusão na restauração respeitando dependências lógicas (filhas antes de mães).
        private val RESTORE_REQUIRED_WIPE_TABLES = listOf(
            "conversation_menus",
            "conversation_sessions",
            "outbox",
            "inbound_events",
            "fee_payments",
            "rides",
            "drivers",
            "places",
            "base_hours",
            "base_settings",
            "messaging_bindings",
            "conversation_preferences",
            "clients",
            "erased_clients",
            "bot_settings",
        )

        private fun strictUtf8Decoder(): CharsetDecoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        private fun skipSingleLeadingBom(reader: Reader): Reader {
            val buffered = if (reader.markSupported()) reader else BufferedReader(reader, STREAM_BUFFER_BYTES)
            buffered.mark(2)
            val first = buffered.read()
            if (first == '\uFEFF'.code) {
                val second = buffered.read()
                // android.util.JsonReader também ignora um BOM no início do próprio buffer; barra BOM duplo explicitamente.
                if (second == '\uFEFF'.code) {
                    throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA)
                }
                if (second != -1) {
                    buffered.reset()
                    buffered.read()
                }
            } else if (first != -1) {
                buffered.reset()
            }
            return buffered
        }

        private class BoundedInputStream(
            private val delegate: InputStream,
            private val maxBytes: Int,
        ) : InputStream() {
            private var bytesRead: Long = 0L

            override fun read(): Int {
                // Falha do stream vira READ_FAILED aqui para não se confundir com o IOException do JsonReader estrito.
                val value = try {
                    delegate.read()
                } catch (e: java.io.IOException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                } catch (e: SecurityException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                }
                if (value != -1) {
                    bytesRead += 1L
                    if (bytesRead > maxBytes.toLong()) {
                        throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                    }
                }
                return value
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val count = try {
                    delegate.read(b, off, len)
                } catch (e: java.io.IOException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                } catch (e: SecurityException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                }
                if (count > 0) {
                    bytesRead += count.toLong()
                    if (bytesRead > maxBytes.toLong()) {
                        throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                    }
                }
                return count
            }

            override fun close() {
                try {
                    delegate.close()
                } catch (e: java.io.IOException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                } catch (e: SecurityException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                }
            }
        }

        /** Lê o arquivo de cópia respeitando o teto de 25 MB e decodificação UTF-8 estrita antes de qualquer alteração local. */
        fun readBackupStream(input: InputStream): String = try {
            val bounded = BoundedInputStream(input, MAX_RESTORE_BYTES)
            BufferedReader(InputStreamReader(bounded, strictUtf8Decoder()), STREAM_BUFFER_BYTES).use { reader ->
                val first = reader.read()
                if (first == -1) return@use ""
                val result = StringBuilder()
                if (first != '\uFEFF'.code) {
                    result.append(first.toChar())
                }
                val buffer = CharArray(STREAM_BUFFER_BYTES)
                while (true) {
                    val count = reader.read(buffer)
                    if (count == -1) break
                    result.append(buffer, 0, count)
                }
                result.toString()
            }
        } catch (e: BackupValidationException) {
            throw e
        } catch (e: CharacterCodingException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: java.io.IOException) {
            throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
        } catch (e: SecurityException) {
            throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
        } catch (oom: OutOfMemoryError) {
            throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
        }
    }

    /** Size/record eligibility for streaming export; restore still validates row contents before changing any data. */
    data class ExportSummary(
        val byteCount: Long,
        val restorableRecordCount: Long,
        val supportsRestore: Boolean,
        /** Data (epoch ms) a partir da qual as corridas foram levadas; null = todas as corridas. */
        val ridesFromEpochMs: Long? = null,
        /** A corrida mais nova que ficou de fora; o dia dela não está inteiro na cópia. */
        val lastLeftOutEpochMs: Long? = null,
    )

    /** Size/record eligibility only; restore still validates row contents before changing any data. */
    data class ExportReport(
        val json: String,
        val supportsRestore: Boolean,
        val ridesFromEpochMs: Long? = null,
    )

    class ValidatedBackup internal constructor(
        internal val clients: List<ClientEntity>,
        internal val erasedClients: List<ErasedClientEntity>,
        internal val drivers: List<DriverEntity>,
        internal val places: List<PlaceEntity>,
        internal val baseSettings: BaseSettingsEntity,
        internal val baseHours: List<BaseHoursEntity>,
        internal val rides: List<RideEntity>,
        internal val feePayments: List<FeePaymentEntity>,
        internal val bindings: List<MessagingBindingEntity>,
        internal val handoffSessions: List<ConversationSessionEntity>,
        internal val handoffMenus: List<ConversationMenuEntity>,
        internal val ownerMarkEvents: List<InboundEventEntity>,
        internal val restoredPreferences: ConversationPreferencesEntity?,
        internal val botSettings: BotSettingsEntity,
    )

    private enum class OwnerMarkKind { SOLTA, MARCADO, VARIOS, JUNTO, OUTRA, SEPARADA, DEVOLVIDA }

    private data class RawOwnerMark(
        val key: String,
        val kind: OwnerMarkKind,
        val targetId: String,
        val at: Long,
    )

    private data class RawBinding(
        val conversationId: String,
        val displayLabel: String,
        val clientId: String?,
        val wasPaused: Boolean,
        val blocked: Boolean,
        val lastSeenAt: Long,
        val automationSince: Long = 0L,
        val lastProcessedAt: Long = 0L,
        val invalidStreak: Int = 0,
        val detectedPhone: String? = null,
        val attentionReason: String? = null,
        val attentionAt: Long? = null,
        /** null = cópia anterior à pausa de 1 hora (sem o campo); 0 = pausa que só sai com "Devolver"; > 0 = pausa de 1 hora. */
        val pausedAt: Long? = null,
    )

    private class ParsedTables(
        val clients: List<ClientEntity>,
        val clientIds: Set<String>,
        val erasedClients: List<ErasedClientEntity>,
        val drivers: List<DriverEntity>,
        val places: List<PlaceEntity>,
        val placeIds: Set<String>,
        val baseSettings: BaseSettingsEntity?,
        val baseHours: List<BaseHoursEntity>,
        val rides: List<RideEntity>,
        val feePayments: List<FeePaymentEntity>,
        val rawBindings: List<RawBinding>,
        val restoredPreferences: ConversationPreferencesEntity?,
        val botSettings: BotSettingsEntity?,
    )

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var byteCount: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            byteCount += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            byteCount += len.toLong()
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }
    }

    /** Conta bytes UTF-8 sem guardar nada em memória (passada de medição antes de gravar). */
    private class CountingNullOutputStream : OutputStream() {
        var byteCount: Long = 0L
            private set

        override fun write(b: Int) {
            byteCount += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            byteCount += len.toLong()
        }
    }

    private class PrunableGroup(
        val groupKey: String,
        var minNumber: Int,
        var minCreatedAt: Long,
        var maxCreatedAt: Long,
        val rideIds: ArrayList<String> = ArrayList(),
        val rideCreatedAts: ArrayList<Long> = ArrayList(),
        var recordCount: Long = 0L,
        var byteCount: Long = 0L,
    )

    private class PruningPlan(
        val excludedRideIds: Set<String>,
        val ridesFromEpochMs: Long?,
        val lastLeftOutEpochMs: Long? = null,
    )

    private class JsonStream(private val reader: JsonReader) {
        var depth: Int = 0
            private set

        fun peek(): JsonToken = reader.peek()
        fun hasNext(): Boolean = reader.hasNext()
        fun nextName(): String = reader.nextName()
        fun nextString(): String = reader.nextString()
        fun nextBoolean(): Boolean = reader.nextBoolean()
        fun nextNull() = reader.nextNull()
        fun skipValue() = reader.skipValue()

        fun beginObject() {
            reader.beginObject()
            depth += 1
        }

        fun endObject() {
            reader.endObject()
            depth -= 1
        }

        fun beginArray() {
            reader.beginArray()
            depth += 1
        }

        fun endArray() {
            reader.endArray()
            depth -= 1
        }

        fun drainToDepth(targetDepth: Int) {
            while (depth > targetDepth) {
                when (reader.peek()) {
                    JsonToken.BEGIN_OBJECT -> beginObject()
                    JsonToken.END_OBJECT -> endObject()
                    JsonToken.BEGIN_ARRAY -> beginArray()
                    JsonToken.END_ARRAY -> endArray()
                    JsonToken.NAME -> reader.nextName()
                    JsonToken.END_DOCUMENT -> return
                    else -> reader.skipValue()
                }
            }
        }
    }

    /** Explicit export contains customer data; caller must use a user-selected destination. */
    suspend fun exportJson(context: Context? = null): String = exportReport(context).json

    /** Exports all data even when the report must warn that restoration limits are exceeded. */
    suspend fun exportReport(context: Context? = null): ExportReport {
        val buffer = ByteArrayOutputStream()
        val summary = exportToStream(buffer, context)
        return ExportReport(
            json = buffer.toString("UTF-8"),
            supportsRestore = summary.supportsRestore,
            ridesFromEpochMs = summary.ridesFromEpochMs,
        )
    }

    /**
     * Grava a cópia v1 compacta em streaming no [output] dentro de uma única transação consistente.
     * Se tudo couber, leva tudo; se passar dos limites, deixa de fora os grupos encerrados mais velhos
     * (sempre o grupo inteiro) até caber com folga de 10%, preservando sempre o que é protegido.
     */
    suspend fun exportToStream(
        output: OutputStream,
        @Suppress("UNUSED_PARAMETER") context: Context? = null,
    ): ExportSummary {
        coroutineContext.ensureActive()
        return withContextExactVm(Dispatchers.IO + NonCancellable) {
            val exportNowMs = now().coerceAtLeast(0L)
            val exportedAt = Instant.ofEpochMilli(exportNowMs).toString()
            val counting = CountingOutputStream(output)
            val (restorableRecordCount, cut) = db.withTransaction {
                val readable = db.openHelper.readableDatabase
                // Passada 1: mede registros e bytes reais em streaming, sem montar o JSON em memória.
                val measureOut = CountingNullOutputStream()
                val fullRecords = writeBackupStream(readable, measureOut, exportedAt, emptySet())
                val fullBytes = measureOut.byteCount
                val plan = if (fullRecords > maxRestoreRecords.toLong() || fullBytes > maxRestoreBytes.toLong()) {
                    // Nem na menor janela coube: leva tudo e avisa que passa do limite.
                    RECENT_RIDES_WINDOWS_MS.firstNotNullOfOrNull {
                        planRidePruning(readable, exportNowMs, fullRecords, fullBytes, it)
                    } ?: PruningPlan(excludedRideIds = emptySet(), ridesFromEpochMs = null)
                } else {
                    PruningPlan(excludedRideIds = emptySet(), ridesFromEpochMs = null)
                }
                // Passada 2: grava no destino já com o corte decidido, no mesmo retrato do banco.
                val writtenRecords = writeBackupStream(readable, counting, exportedAt, plan.excludedRideIds)
                writtenRecords to plan
            }
            val totalBytes = counting.byteCount
            ExportSummary(
                byteCount = totalBytes,
                restorableRecordCount = restorableRecordCount,
                supportsRestore = restorableRecordCount <= maxRestoreRecords.toLong() &&
                    totalBytes <= maxRestoreBytes.toLong(),
                ridesFromEpochMs = cut.ridesFromEpochMs,
                lastLeftOutEpochMs = cut.lastLeftOutEpochMs,
            )
        }
    }

    private fun writeCursorRow(writer: JsonWriter, cursor: Cursor, columns: Array<String>) {
        writer.beginObject()
        for (index in columns.indices) {
            writer.name(columns[index])
            when (cursor.getType(index)) {
                Cursor.FIELD_TYPE_NULL -> writer.nullValue()
                Cursor.FIELD_TYPE_INTEGER -> writer.value(cursor.getLong(index))
                Cursor.FIELD_TYPE_FLOAT -> {
                    val value = cursor.getDouble(index)
                    if (value.isFinite()) writer.value(value) else writer.nullValue()
                }
                else -> writer.value(cursor.getString(index))
            }
        }
        writer.endObject()
    }

    /** Escreve o JSON compacto v1 no [destination], pulando as corridas em [excludedRideIds]. */
    private fun writeBackupStream(
        readable: SupportSQLiteDatabase,
        destination: OutputStream,
        exportedAt: String,
        excludedRideIds: Set<String>,
    ): Long {
        val buffered = BufferedOutputStream(destination, STREAM_BUFFER_BYTES)
        val writer = JsonWriter(OutputStreamWriter(buffered, Charsets.UTF_8))
        var restorableCount = 0L
        writer.beginObject()
        writer.name("application").value(APPLICATION_NAME)
        writer.name("databaseVersion").value(BACKUP_FORMAT_VERSION.toLong())
        writer.name("exportedAt").value(exportedAt)
        writer.name("tables").beginObject()
        for (name in EXPORT_TABLES) {
            writer.name(name).beginArray()
            val filterColumn = if (excludedRideIds.isNotEmpty() && name == "rides") "id" else null
            readable.query("SELECT * FROM $name").use { cursor ->
                val columns = cursor.columnNames
                val filterColIndex = filterColumn?.let { cursor.getColumnIndexOrThrow(it) } ?: -1
                while (cursor.moveToNext()) {
                    if (filterColIndex >= 0 && !cursor.isNull(filterColIndex) &&
                        cursor.getString(filterColIndex) in excludedRideIds
                    ) {
                        continue
                    }
                    writeCursorRow(writer, cursor, columns)
                    restorableCount += 1L
                }
            }
            writer.endArray()
        }
        writer.endObject()
        writer.name("ownerMarks").beginArray()
        for ((lower, upper) in OWNER_MARK_KEY_RANGES) {
            readable.query(
                SimpleSQLiteQuery(
                    "SELECT eventKey, receivedAt FROM inbound_events WHERE eventKey >= ? AND eventKey < ? ORDER BY eventKey",
                    arrayOf<Any>(lower, upper),
                ),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    writer.beginObject()
                    writer.name("key").value(cursor.getString(0))
                    writer.name("at").value(cursor.getLong(1))
                    writer.endObject()
                    restorableCount += 1L
                }
            }
        }
        writer.endArray()
        writer.endObject()
        writer.flush()
        buffered.flush()
        return restorableCount
    }

    /**
     * Escolhe os grupos encerrados mais velhos para deixar de fora até caber com folga de 10%, sempre por grupo inteiro.
     * Nunca ficam de fora: grupos com alguma corrida viva, na janela [recentWindowMs] ou que seja a última corrida não cancelada
     * ou última concluída de algum passageiro. `null` = com esta janela não cabe.
     */
    private fun planRidePruning(
        readable: SupportSQLiteDatabase,
        exportNowMs: Long,
        fullRecords: Long,
        fullBytes: Long,
        recentWindowMs: Long,
    ): PruningPlan? {
        // Ancora a janela no histórico real quando o relógio do celular está adiantado ou atrás de todas as corridas.
        var minActivityMs = Long.MAX_VALUE
        var maxActivityMs = Long.MIN_VALUE
        var hasRides = false
        readable.query(
            "SELECT createdAt, askedAt, calledAt, cancelAskedAt, finishedAt FROM rides",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                hasRides = true
                var activity = cursor.getLong(0)
                for (col in 1..4) {
                    if (!cursor.isNull(col)) {
                        val ts = cursor.getLong(col)
                        if (ts > activity) activity = ts
                    }
                }
                if (activity < minActivityMs) minActivityMs = activity
                if (activity > maxActivityMs) maxActivityMs = activity
            }
        }
        if (!hasRides) return null
        val referenceNowMs = if (exportNowMs > maxActivityMs || exportNowMs < minActivityMs) maxActivityMs else exportNowMs
        val recentCutoff = (referenceNowMs - recentWindowMs).coerceAtLeast(0L)

        // Corrida criada com o relógio atrasado depois de uma corrida recente tem número maior e também fica protegida.
        val minRecentRideNumber = readable.query(
            SimpleSQLiteQuery(
                "SELECT MIN(number) FROM rides WHERE createdAt >= ? AND createdAt <= ?",
                arrayOf<Any>(recentCutoff, referenceNowMs),
            ),
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else null
        }

        // Última corrida não cancelada e última concluída de cada passageiro, sem window functions (SQLite 3.18 / API 26).
        val protectedLastRideIds = HashSet<String>()
        readable.query(
            "SELECT id, passengerId, status FROM rides " +
                "WHERE passengerId IS NOT NULL AND status != 'CANCELLED' " +
                "ORDER BY passengerId, createdAt DESC, number DESC, id DESC",
        ).use { cursor ->
            var lastPassengerId: String? = null
            var doneFound = false
            while (cursor.moveToNext()) {
                val passengerId = cursor.getString(1)
                val done = cursor.getString(2) == RideStatus.DONE.name
                val firstOfPassenger = passengerId != lastPassengerId
                if (firstOfPassenger) {
                    lastPassengerId = passengerId
                    doneFound = false
                }
                if (firstOfPassenger || (done && !doneFound)) protectedLastRideIds.add(cursor.getString(0))
                if (done) doneFound = true
            }
        }

        // Agrupa todas as corridas por groupKey: basta uma protegida no grupo para proteger o grupo inteiro.
        val protectedGroups = HashSet<String>()
        val prunableByGroup = LinkedHashMap<String, PrunableGroup>()
        val rideMeterOut = CountingNullOutputStream()
        val rideMeterWriter = JsonWriter(OutputStreamWriter(rideMeterOut, Charsets.UTF_8))
        rideMeterWriter.beginArray()
        rideMeterWriter.nullValue()
        rideMeterWriter.flush()
        readable.query(
            "SELECT * FROM rides ORDER BY number ASC, createdAt ASC, id ASC",
        ).use { cursor ->
            val columns = cursor.columnNames
            val idIdx = cursor.getColumnIndexOrThrow("id")
            val numberIdx = cursor.getColumnIndexOrThrow("number")
            val statusIdx = cursor.getColumnIndexOrThrow("status")
            val groupKeyIdx = cursor.getColumnIndexOrThrow("groupKey")
            val createdAtIdx = cursor.getColumnIndexOrThrow("createdAt")
            val askedAtIdx = cursor.getColumnIndexOrThrow("askedAt")
            val calledAtIdx = cursor.getColumnIndexOrThrow("calledAt")
            val cancelAskedAtIdx = cursor.getColumnIndexOrThrow("cancelAskedAt")
            val finishedAtIdx = cursor.getColumnIndexOrThrow("finishedAt")
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx)
                val number = cursor.getInt(numberIdx)
                val status = cursor.getString(statusIdx)
                val groupKey = cursor.getString(groupKeyIdx)
                val createdAt = cursor.getLong(createdAtIdx)
                val isFinal = status == RideStatus.DONE.name || status == RideStatus.CANCELLED.name
                val recent = createdAt >= recentCutoff ||
                    (!cursor.isNull(askedAtIdx) && cursor.getLong(askedAtIdx) >= recentCutoff) ||
                    (!cursor.isNull(calledAtIdx) && cursor.getLong(calledAtIdx) >= recentCutoff) ||
                    (!cursor.isNull(cancelAskedAtIdx) && cursor.getLong(cancelAskedAtIdx) >= recentCutoff) ||
                    (!cursor.isNull(finishedAtIdx) && cursor.getLong(finishedAtIdx) >= recentCutoff)
                val rowProtected = !isFinal ||
                    id in protectedLastRideIds ||
                    (minRecentRideNumber != null && number >= minRecentRideNumber) ||
                    recent
                if (rowProtected) {
                    protectedGroups.add(groupKey)
                    prunableByGroup.remove(groupKey)
                    continue
                }
                if (groupKey in protectedGroups) continue
                val before = rideMeterOut.byteCount
                writeCursorRow(rideMeterWriter, cursor, columns)
                rideMeterWriter.flush()
                val rowBytes = rideMeterOut.byteCount - before
                val group = prunableByGroup.getOrPut(groupKey) {
                    PrunableGroup(
                        groupKey = groupKey,
                        minNumber = number,
                        minCreatedAt = createdAt,
                        maxCreatedAt = createdAt,
                    )
                }
                if (number < group.minNumber) group.minNumber = number
                if (createdAt < group.minCreatedAt) group.minCreatedAt = createdAt
                if (createdAt > group.maxCreatedAt) group.maxCreatedAt = createdAt
                group.rideIds.add(id)
                group.rideCreatedAts.add(createdAt)
                group.recordCount += 1L
                group.byteCount += rowBytes
            }
        }
        rideMeterWriter.endArray()
        rideMeterWriter.flush()

        if (prunableByGroup.isEmpty()) return null

        val prunableGroups = prunableByGroup.values.sortedWith(
            compareBy<PrunableGroup>({ it.minNumber }, { it.minCreatedAt }, { it.groupKey }),
        )
        val targetRecords = (maxRestoreRecords.toLong() * PRUNE_TARGET_PERCENT) / 100L
        val targetBytes = (maxRestoreBytes.toLong() * PRUNE_TARGET_PERCENT) / 100L
        var estRecords = fullRecords
        // Folga de 1 byte caso rides fique vazio (sem a última vírgula).
        var estBytes = fullBytes + 1L
        val excludedRideIds = HashSet<String>()
        var cutIndex = 0
        while (cutIndex < prunableGroups.size && (estRecords > targetRecords || estBytes > targetBytes)) {
            val group = prunableGroups[cutIndex]
            excludedRideIds.addAll(group.rideIds)
            estRecords -= group.recordCount
            estBytes -= group.byteCount
            cutIndex += 1
        }

        if (cutIndex == 0 || estRecords > maxRestoreRecords.toLong() || estBytes > maxRestoreBytes.toLong()) {
            return null
        }

        val lastLeftOutEpochMs = (0 until cutIndex).maxOf { prunableGroups[it].maxCreatedAt }
        val ridesFromEpochMs = (cutIndex until prunableGroups.size)
            .asSequence()
            .flatMap { prunableGroups[it].rideCreatedAts.asSequence() }
            .filter { it >= lastLeftOutEpochMs }
            .minOrNull()
            ?: readable.query(
                SimpleSQLiteQuery(
                    "SELECT MIN(createdAt) FROM rides WHERE createdAt >= ?",
                    arrayOf<Any>(recentCutoff),
                ),
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else recentCutoff
            }
        return PruningPlan(excludedRideIds, ridesFromEpochMs, lastLeftOutEpochMs = lastLeftOutEpochMs)
    }

    /** Valida a cópia inteira sem alterar o banco nem pausar nada. Lança [BackupValidationException] se inválida. */
    fun validateBackup(json: String) {
        parseAndValidate(json)
    }

    /**
     * Valida a cópia diretamente de [input] em streaming (sem carregar a string inteira em memória)
     * e devolve o resultado pronto para [restoreValidated] sem precisar fazer parse uma segunda vez.
     */
    internal fun validateBackupStream(input: InputStream): ValidatedBackup = try {
        val bounded = BoundedInputStream(input, maxRestoreBytes)
        val reader = BufferedReader(InputStreamReader(bounded, strictUtf8Decoder()), STREAM_BUFFER_BYTES)
        parseAndValidateReader(reader)
    } catch (oom: OutOfMemoryError) {
        throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
    }

    /** Replaces business data atomically from a stream in a single parse pass. */
    suspend fun restoreStream(input: InputStream, context: Context? = null) {
        withContextExactVm(Dispatchers.IO) {
            val validated = validateBackupStream(input)
            restoreValidated(validated, context)
        }
    }

    /** Replaces business data atomically. Runtime delivery state is never replayed from a backup. */
    suspend fun restoreJson(json: String, context: Context? = null) {
        withContextExactVm(Dispatchers.IO) {
            val validated = parseAndValidate(json)
            restoreValidated(validated, context)
        }
    }

    internal suspend fun restoreValidated(
        validated: ValidatedBackup,
        context: Context? = null,
        beforeTransactionCommit: () -> Unit = {},
    ): RestoreCompletion = withContextExactVm(Dispatchers.IO) {
        DataMaintenanceLock.withMaintenance {
            val targetContext = resolveContext(context)
            try {
                db.withTransaction {
                    val writable = db.openHelper.writableDatabase
                    val passengersDao = db.passengers()
                    val ridesDao = db.rides()
                    val baseDao = db.base()
                    val dao = db.dao()
                    val menusDao = db.menus()

                    // Lê as lápides atuais ANTES de limpar para nunca desfazer um APAGAR já concluído.
                    val currentTombstones = passengersDao.erasedClients()
                    val mergedTombstones = mergeTombstones(currentTombstones, validated.erasedClients)
                    val erasedClientIds = mergedTombstones.mapTo(HashSet()) { it.clientId }
                    // Lidos também antes de limpar: uma cópia antiga não reabre corrida já encerrada de passageiro apagado.
                    // Nem devolve nome e endereço à corrida que já foi limpa aqui.
                    val currentClosedRidesById = validated.rides
                        .filter { it.passengerId != null && it.passengerId in erasedClientIds }
                        .mapNotNull { ridesDao.ride(it.id) }
                        .filter { it.status == RideStatus.DONE.name || it.status == RideStatus.CANCELLED.name }
                        .plus(ridesDao.alreadyErased(ANONYMIZED_CLIENT_NAME))
                        .associateBy { it.id }

                    // Table identifiers are fixed in code; no SQL is ever assembled from backup keys.
                    for (name in RESTORE_REQUIRED_WIPE_TABLES) {
                        writable.execSQL("DELETE FROM ${quoteIdentifier(name)}")
                    }

                    if (validated.drivers.isNotEmpty()) ridesDao.saveDrivers(validated.drivers)
                    if (validated.places.isNotEmpty()) baseDao.savePlaces(validated.places)
                    baseDao.saveSettings(validated.baseSettings)
                    if (validated.baseHours.isNotEmpty()) baseDao.saveHours(validated.baseHours)
                    validated.clients.forEach { dao.saveClient(it) }
                    val restoredDriverIds = validated.drivers.mapTo(HashSet()) { it.id }
                    val ridesToInsert = validated.rides.map { ride ->
                        val closed = currentClosedRidesById[ride.id]
                        if (closed != null) {
                            closed.copy(
                                number = ride.number,
                                groupKey = ride.groupKey,
                                bikeIndex = ride.bikeIndex,
                                passengerId = null,
                                conversationId = null,
                                passengerName = ANONYMIZED_CLIENT_NAME,
                                passengerPhone = "",
                                pickup = "",
                                dropoff = "",
                                note = "",
                                parcelWhat = "",
                                parcelReceiver = "",
                                driverId = closed.driverId?.takeIf { it in restoredDriverIds },
                                heldDriverId = null,
                                askedAt = null,
                                toldDriverName = null,
                                passengerNoticePending = false,
                                correctionPending = false,
                            )
                        } else {
                            ride
                        }
                    }
                    if (ridesToInsert.isNotEmpty()) ridesDao.insert(ridesToInsert)
                    validated.feePayments.forEach { ridesDao.receiveFee(it) }
                    validated.bindings.forEach { dao.saveMessagingBinding(it) }
                    val activeHandoffIds = validated.handoffSessions.asSequence()
                        .filter { it.clientId !in erasedClientIds }
                        .mapTo(HashSet()) { it.conversationId }
                    validated.handoffSessions.forEach { session ->
                        if (session.conversationId in activeHandoffIds) dao.saveConversation(session)
                    }
                    validated.handoffMenus.forEach { menu ->
                        if (menu.conversationId in activeHandoffIds) menusDao.save(menu)
                    }
                    validated.ownerMarkEvents.forEach { dao.insertEvent(it) }
                    validated.restoredPreferences?.let { dao.saveConversationPreferences(it) }
                    dao.saveSettings(validated.botSettings)

                    // União de lápides (atuais ∪ cópia), grava todas e reaplica a anonimização.
                    for (tombstone in mergedTombstones) {
                        passengersDao.insertErasedClient(tombstone)
                    }
                    for (tombstone in mergedTombstones) {
                        applyErasure(db, tombstone.clientId, tombstone.erasedAt)
                    }

                    beforeTransactionCommit()
                }
            } catch (oom: OutOfMemoryError) {
                throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
            }
            if (targetContext != null) {
                // Esvaziou `outbox`: registra o corte em "robot_watch" para ecos velhos do robô não pausarem conversas novas.
                // O banco já foi trocado: qualquer erro aqui não desfaz nem finge falha antes de gravar.
                val cutoffSaved = try {
                    RobotWatchState(targetContext).recordOwnSpeechCutoff(now().coerceAtLeast(0L))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    false
                }
                if (cutoffSaved) RestoreCompletion.COMPLETE else RestoreCompletion.PREFERENCES_CLEANUP_PENDING
            } else {
                RestoreCompletion.COMPLETE
            }
        }
    }

    private fun parseAndValidate(json: String): ValidatedBackup {
        if (json.length > maxRestoreBytes || utf8ByteLength(json) > maxRestoreBytes.toLong()) {
            throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
        }
        return parseAndValidateReader(StringReader(json))
    }

    private fun parseAndValidateReader(inputReader: Reader): ValidatedBackup {
        var identifiedMototaxiEmDia = false
        try {
            val cleanReader = try {
                skipSingleLeadingBom(inputReader)
            } catch (e: CharacterCodingException) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            }
            val stream = JsonStream(JsonReader(cleanReader))
            val firstToken = try {
                stream.peek()
            } catch (e: CharacterCodingException) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            } catch (e: MalformedJsonException) {
                throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA, cause = e)
            } catch (e: EOFException) {
                throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA, cause = e)
            } catch (e: java.io.IOException) {
                // android.util.JsonReader (modo estrito) recusa documento que não começa com { ou [
                // ("null", número, texto) com IOException simples, não MalformedJsonException.
                throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA, cause = e)
            }
            if (firstToken != JsonToken.BEGIN_OBJECT) {
                throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA)
            }

            val nowMs = now().coerceAtLeast(0L)
            var seenApplication = false
            var application: String? = null
            var seenVersion = false
            var databaseVersion: Long? = null
            var versionInvalid = false
            var seenExportedAt = false
            var exportedAt: String? = null
            var exportedAtInvalid = false
            var seenTables = false
            var tablesData: ParsedTables? = null
            var deferredTablesError: BackupValidationException? = null
            var ownerMarks: List<RawOwnerMark> = emptyList()
            var deferredOwnerMarksError: BackupValidationException? = null
            var restorableCount = 0
            val seenRootKeys = HashSet<String>(8)

            fun countRestorableRow() {
                restorableCount += 1
                if (restorableCount > maxRestoreRecords) {
                    throw BackupValidationException(BackupValidationError.TOO_MANY_RECORDS)
                }
            }

            fun headerKnownInvalid(): Boolean {
                val version = databaseVersion
                return (seenApplication && application != APPLICATION_NAME) ||
                    (seenVersion && (versionInvalid || version == null ||
                        version > MAX_SUPPORTED_SCHEMA_VERSION ||
                        version < MIN_SUPPORTED_SCHEMA_VERSION))
            }

            fun headerKnownValid(): Boolean {
                val version = databaseVersion
                return seenApplication && application == APPLICATION_NAME &&
                    seenVersion && !versionInvalid && version != null &&
                    version in MIN_SUPPORTED_SCHEMA_VERSION..MAX_SUPPORTED_SCHEMA_VERSION
            }

            stream.beginObject()
            while (stream.hasNext()) {
                val key = stream.nextName()
                if (!seenRootKeys.add(key)) {
                    if (headerKnownValid()) {
                        throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
                    }
                    if (deferredTablesError == null) {
                        deferredTablesError = BackupValidationException(BackupValidationError.CORRUPTED_DATA)
                    }
                    stream.skipValue()
                    continue
                }
                when (key) {
                    "application" -> {
                        seenApplication = true
                        if (stream.peek() == JsonToken.STRING) {
                            application = stream.nextString()
                            if (application == APPLICATION_NAME) {
                                identifiedMototaxiEmDia = true
                            }
                        } else {
                            stream.skipValue()
                            application = null
                        }
                    }
                    "databaseVersion" -> {
                        seenVersion = true
                        if (stream.peek() == JsonToken.NUMBER) {
                            val parsed = stream.nextString().toLongOrNull()
                            if (parsed != null) {
                                databaseVersion = parsed
                            } else {
                                versionInvalid = true
                            }
                        } else {
                            stream.skipValue()
                            versionInvalid = true
                        }
                    }
                    "exportedAt" -> {
                        seenExportedAt = true
                        if (stream.peek() == JsonToken.STRING) {
                            exportedAt = stream.nextString()
                        } else {
                            stream.skipValue()
                            exportedAtInvalid = true
                        }
                    }
                    "tables" -> {
                        seenTables = true
                        if (headerKnownInvalid()) {
                            stream.skipValue()
                        } else {
                            try {
                                tablesData = readTables(stream, nowMs, ::countRestorableRow)
                            } catch (e: BackupValidationException) {
                                if (e.error == BackupValidationError.FILE_TOO_LARGE ||
                                    e.error == BackupValidationError.OUT_OF_MEMORY ||
                                    e.error == BackupValidationError.READ_FAILED ||
                                    headerKnownValid()
                                ) {
                                    throw e
                                }
                                deferredTablesError = e
                                finishSkippedPropertyValue(stream)
                            } catch (e: IllegalArgumentException) {
                                val wrapped = BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
                                if (headerKnownValid()) {
                                    throw wrapped
                                }
                                deferredTablesError = wrapped
                                finishSkippedPropertyValue(stream)
                            } catch (e: ArithmeticException) {
                                val wrapped = BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
                                if (headerKnownValid()) {
                                    throw wrapped
                                }
                                deferredTablesError = wrapped
                                finishSkippedPropertyValue(stream)
                            }
                        }
                    }
                    "ownerMarks" -> {
                        if (headerKnownInvalid()) {
                            stream.skipValue()
                        } else {
                            try {
                                ownerMarks = readOwnerMarks(stream, ::countRestorableRow)
                            } catch (e: BackupValidationException) {
                                if (e.error == BackupValidationError.FILE_TOO_LARGE ||
                                    e.error == BackupValidationError.OUT_OF_MEMORY ||
                                    e.error == BackupValidationError.READ_FAILED ||
                                    headerKnownValid()
                                ) {
                                    throw e
                                }
                                deferredOwnerMarksError = e
                                finishSkippedPropertyValue(stream)
                            } catch (e: IllegalArgumentException) {
                                val wrapped = BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
                                if (headerKnownValid()) {
                                    throw wrapped
                                }
                                deferredOwnerMarksError = wrapped
                                finishSkippedPropertyValue(stream)
                            }
                        }
                    }
                    else -> stream.skipValue()
                }
            }
            stream.endObject()

            val trailingError = if (identifiedMototaxiEmDia) {
                BackupValidationError.CORRUPTED_DATA
            } else {
                BackupValidationError.NOT_MOTOTAXI_EM_DIA
            }
            val trailing = try {
                stream.peek()
            } catch (e: BackupValidationException) {
                throw e
            } catch (e: CharacterCodingException) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            } catch (e: MalformedJsonException) {
                throw BackupValidationException(trailingError, cause = e)
            } catch (e: java.io.IOException) {
                // android.util.JsonReader estrito lança IOException simples quando há lixo após o }.
                throw BackupValidationException(trailingError, cause = e)
            }
            if (trailing != JsonToken.END_DOCUMENT) {
                throw BackupValidationException(trailingError)
            }

            if (application != APPLICATION_NAME) {
                throw BackupValidationException(BackupValidationError.NOT_MOTOTAXI_EM_DIA)
            }
            val resolvedVersion = if (!seenVersion || versionInvalid) null else databaseVersion
            if (resolvedVersion == null) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }
            when {
                resolvedVersion > MAX_SUPPORTED_SCHEMA_VERSION ->
                    throw BackupValidationException(BackupValidationError.NEWER_APP_VERSION)
                resolvedVersion < MIN_SUPPORTED_SCHEMA_VERSION ->
                    throw BackupValidationException(BackupValidationError.OLDER_UNSUPPORTED_VERSION)
            }
            val resolvedExportedAt = exportedAt
            if (!seenExportedAt || exportedAtInvalid || resolvedExportedAt.isNullOrBlank()) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }
            val exportedAtMs = try {
                Instant.parse(resolvedExportedAt).toEpochMilli()
            } catch (e: DateTimeException) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            } catch (e: ArithmeticException) {
                // Data válida para o Instant mas fora da faixa de milissegundos (ex.: "+300000000-01-01T00:00:00Z").
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            }
            deferredTablesError?.let { throw it }
            val parsedTables = tablesData
            if (!seenTables || parsedTables == null) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }

            deferredOwnerMarksError?.let { throw it }

            return buildValidatedBackup(parsedTables, ownerMarks, nowMs, exportedAtMs)
        } catch (e: BackupValidationException) {
            throw e
        } catch (oom: OutOfMemoryError) {
            throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
        } catch (e: CharacterCodingException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: MalformedJsonException) {
            throw BackupValidationException(
                if (identifiedMototaxiEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_MOTOTAXI_EM_DIA,
                cause = e,
            )
        } catch (e: EOFException) {
            throw BackupValidationException(
                if (identifiedMototaxiEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_MOTOTAXI_EM_DIA,
                cause = e,
            )
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: ArithmeticException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: IllegalStateException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        }
    }

    private fun finishSkippedPropertyValue(stream: JsonStream) {
        if (stream.depth > 1) {
            stream.drainToDepth(1)
        } else {
            val next = stream.peek()
            if (next != JsonToken.NAME && next != JsonToken.END_OBJECT && next != JsonToken.END_DOCUMENT) {
                stream.skipValue()
            }
        }
    }

    private fun readTables(stream: JsonStream, nowMs: Long, countRestorableRow: () -> Unit): ParsedTables {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup tables" }
        val seenTables = HashSet<String>(EXPORT_TABLES.size)
        val clients = ArrayList<ClientEntity>()
        val clientIds = HashSet<String>()
        val erasedClients = ArrayList<ErasedClientEntity>()
        val erasedClientIds = HashSet<String>()
        val drivers = ArrayList<DriverEntity>()
        val driverIds = HashSet<String>()
        val places = ArrayList<PlaceEntity>()
        val placeIds = HashSet<String>()
        var baseSettings: BaseSettingsEntity? = null
        val baseHours = ArrayList<BaseHoursEntity>()
        val baseHoursDays = HashSet<Int>()
        val rides = ArrayList<RideEntity>()
        val rideIds = HashSet<String>()
        val rideNumbers = HashSet<Int>()
        val rideGroupSlots = HashSet<Pair<String, Int>>()
        val feePayments = ArrayList<FeePaymentEntity>()
        val feePaymentKeys = HashSet<Pair<String, String>>()
        val rawBindings = ArrayList<RawBinding>()
        var restoredPreferences: ConversationPreferencesEntity? = null
        var botSettings: BotSettingsEntity? = null

        stream.beginObject()
        while (stream.hasNext()) {
            val tableName = stream.nextName()
            require(tableName in ALLOWED_TABLES) { "Invalid backup tables" }
            require(seenTables.add(tableName)) { "Duplicate backup table" }
            require(stream.peek() == JsonToken.BEGIN_ARRAY) { "Invalid backup table" }
            when (tableName) {
                "clients" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readClientRow(stream)
                        require(clientIds.add(item.id)) { "Duplicate backup identity" }
                        clients.add(item)
                    }
                    stream.endArray()
                }
                "erased_clients" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readErasedClientRow(stream)
                        require(erasedClientIds.add(item.clientId)) { "Duplicate backup identity" }
                        erasedClients.add(item)
                    }
                    stream.endArray()
                }
                "drivers" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readDriverRow(stream)
                        require(driverIds.add(item.id)) { "Duplicate backup identity" }
                        drivers.add(item)
                    }
                    stream.endArray()
                }
                "places" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readPlaceRow(stream)
                        require(placeIds.add(item.id)) { "Duplicate backup identity" }
                        places.add(item)
                    }
                    stream.endArray()
                }
                "base_settings" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(baseSettings == null) { "Duplicate base settings" }
                        baseSettings = readBaseSettingsRow(stream)
                    }
                    stream.endArray()
                }
                "base_hours" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readBaseHoursRow(stream)
                        require(baseHoursDays.add(item.dayOfWeek)) { "Duplicate backup identity" }
                        baseHours.add(item)
                    }
                    stream.endArray()
                }
                "rides" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readRideRow(stream)
                        require(rideIds.add(item.id)) { "Duplicate backup identity" }
                        require(rideNumbers.add(item.number)) { "Duplicate ride number" }
                        require(rideGroupSlots.add(item.groupKey to item.bikeIndex)) { "Duplicate ride group slot" }
                        rides.add(item)
                    }
                    stream.endArray()
                }
                "fee_payments" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readFeePaymentRow(stream)
                        require(feePaymentKeys.add(item.driverId to item.day)) { "Duplicate backup identity" }
                        feePayments.add(item)
                    }
                    stream.endArray()
                }
                "messaging_bindings" -> {
                    val seenConversationIds = HashSet<String>()
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        readMessagingBindingRow(stream, seenConversationIds, nowMs)?.let { rawBindings.add(it) }
                    }
                    stream.endArray()
                }
                "bot_settings" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(botSettings == null) { "Duplicate bot settings" }
                        botSettings = readBotSettingsRow(stream)
                    }
                    stream.endArray()
                }
                "conversation_preferences" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(restoredPreferences == null) { "Duplicate conversation preferences" }
                        restoredPreferences = readConversationPreferencesRow(stream)
                    }
                    stream.endArray()
                }
                else -> throw IllegalArgumentException("Invalid backup table")
            }
        }
        stream.endObject()
        require(seenTables.containsAll(REQUIRED_TABLES)) { "Invalid backup tables" }
        return ParsedTables(
            clients = clients,
            clientIds = clientIds,
            erasedClients = erasedClients,
            drivers = drivers,
            places = places,
            placeIds = placeIds,
            baseSettings = baseSettings,
            baseHours = baseHours,
            rides = rides,
            feePayments = feePayments,
            rawBindings = rawBindings,
            restoredPreferences = restoredPreferences,
            botSettings = botSettings,
        )
    }

    private fun buildValidatedBackup(
        parsed: ParsedTables,
        ownerMarks: List<RawOwnerMark>,
        nowMs: Long,
        exportedAtMs: Long,
    ): ValidatedBackup {
        val clientIds = parsed.clientIds
        val placeIds = parsed.placeIds
        val driversById = parsed.drivers.associateBy { it.id }

        require(parsed.feePayments.all { it.driverId in driversById }) { "Missing fee payment driver reference" }

        val onRoadDriverIds = HashSet<String>()
        val heldDriverIds = HashSet<String>()
        val resolvedRides = parsed.rides.map { ride ->
            val driverId = ride.driverId
            if (driverId != null) {
                require(driverId in driversById) { "Missing ride driver reference" }
            }
            if (ride.status == RideStatus.ON_ROAD.name) {
                require(driverId != null) { "ON_ROAD ride missing driverId" }
                val driver = driversById.getValue(driverId)
                require(!driver.archived && driver.state == DriverState.ON_ROAD.name) {
                    "ON_ROAD ride driver is not ON_ROAD"
                }
                require(onRoadDriverIds.add(driverId)) { "Driver assigned to multiple ON_ROAD rides" }
            }
            val heldDriverId = ride.heldDriverId
            if (heldDriverId != null) {
                val heldDriver = driversById[heldDriverId]
                    ?: throw IllegalArgumentException("Missing heldDriverId reference")
                require(!heldDriver.archived) { "Held driver is archived" }
                require(heldDriverIds.add(heldDriverId)) { "Driver held by multiple rides" }
            }
            val resolvedPassenger = ride.passengerId?.takeIf { it in clientIds }
            if (resolvedPassenger == ride.passengerId) ride else ride.copy(passengerId = resolvedPassenger)
        }

        // Recompacta os lugares da fila em 1..n (lugar gravado, empate por since e id); fora do ponto fica null.
        val compactedPlaceById = HashMap<String, Int>()
        parsed.drivers
            .filter { it.state == DriverState.AT_BASE.name }
            .sortedWith(compareBy<DriverEntity>({ it.place == null }, { it.place ?: 0 }, { it.since }, { it.id }))
            .forEachIndexed { index, driver -> compactedPlaceById[driver.id] = index + 1 }
        val resolvedDrivers = parsed.drivers.map { driver ->
            val targetPlace = compactedPlaceById[driver.id]
            if (driver.place == targetPlace) driver else driver.copy(place = targetPlace)
        }

        val resolvedClients = parsed.clients.map { client ->
            val resolvedPlace = client.savedNeighborhoodId?.takeIf { it in placeIds }
            if (resolvedPlace == client.savedNeighborhoodId) client else client.copy(savedNeighborhoodId = resolvedPlace)
        }

        val maxRideNumber = resolvedRides.maxOfOrNull { it.number } ?: 0
        require(maxRideNumber in 0 until (Int.MAX_VALUE - 1)) { "Ride number overflow" }
        val minNextRideNumber = maxRideNumber + 1
        val resolvedBaseSettings = when (val existing = parsed.baseSettings) {
            null -> BaseSettings().toEntity(nextRideNumber = minNextRideNumber)
            else -> {
                require(existing.nextRideNumber in 1 until Int.MAX_VALUE) { "Invalid nextRideNumber" }
                if (existing.nextRideNumber < minNextRideNumber) {
                    existing.copy(nextRideNumber = minNextRideNumber)
                } else {
                    existing
                }
            }
        }

        val backupDevolvidaKeys = ownerMarks.asSequence()
            .filter { it.kind == OwnerMarkKind.DEVOLVIDA }
            .mapTo(HashSet()) { it.key }
        val erasedOrAnonymizedClientIds = buildSet {
            parsed.erasedClients.forEach { add(it.clientId) }
            resolvedClients.forEach { if (it.anonymizedAt != null) add(it.id) }
        }
        val ownerMarkEvents = ArrayList<InboundEventEntity>()
        val handoffSessions = ArrayList<ConversationSessionEntity>()
        val handoffMenus = ArrayList<ConversationMenuEntity>()
        val bindings = parsed.rawBindings.mapNotNull { raw ->
            val resolvedClientId = raw.clientId?.takeIf { id -> id in clientIds }
            val hasHandoffAttention = !raw.blocked &&
                resolvedClientId != null &&
                resolvedClientId !in erasedOrAnonymizedClientIds &&
                raw.attentionReason in HANDOFF_ATTENTION_REASONS
            // Pausa de 1 hora que já tinha vencido quando a cópia foi feita: na tela ela já aparecia como "robô ativo"
            // (a volta no banco só acontece quando o cliente escreve). Restaurar não pode pausar de novo por mais 1 hora.
            // Bloqueada, pausa sem prazo (pausedAt = 0) e cópia antiga sem o campo (null) seguem como estavam.
            val pauseAlreadyExpired = !raw.blocked && raw.wasPaused && raw.pausedAt != null && raw.pausedAt > 0L &&
                exportedAtMs - raw.pausedAt >= PAUSE_AUTO_RESUME_MS
            val wasPaused = raw.wasPaused && !pauseAlreadyExpired
            // Cópia antiga sem `pausedAt`: limite sobre pedido de atenção humana ainda sem resposta nunca expira.
            // Anti-laço não é pedido: a pausa dele sempre tem hora.
            val legacyHandoffLimitPause = hasHandoffAttention &&
                raw.attentionReason != AttentionReason.LOOP.name &&
                wasPaused &&
                raw.pausedAt == null &&
                raw.invalidStreak >= OperationalMessageProcessor.LOOP_BREAKER_LIMIT
            val restoreHandoff = hasHandoffAttention && !pauseAlreadyExpired
            val safeHandoffAt = if (restoreHandoff) {
                val at = raw.attentionAt
                // O anti-laço volta sozinho 1 hora depois desta hora: sem uma hora que valha, conta da restauração.
                val unusable = if (raw.attentionReason == AttentionReason.LOOP.name) nowMs else 0L
                when {
                    at == null || at <= 0L -> unusable
                    at - nowMs > FUTURE_GENERATION_TOLERANCE_MS -> unusable
                    at > nowMs -> nowMs
                    else -> at
                }
            } else {
                0L
            }
            val rawEntity = MessagingBindingEntity(
                conversationId = raw.conversationId,
                displayLabel = raw.displayLabel,
                clientId = raw.clientId,
                paused = raw.wasPaused,
                lastSeenAt = raw.lastSeenAt,
                automationSince = raw.automationSince,
                lastProcessedAt = raw.lastProcessedAt,
                blocked = raw.blocked,
                pausedAt = raw.pausedAt ?: 0L,
            )
            // Conversa da dona já devolvida ao robô (`paused = false`, `automationSince > 0`) segue reconhecível se trouxer
            // a marca `devolvida:` da mesma geração no backup; sem essa marca, é descartada como conversa solta.
            val returnedUnlinkedRecognizable = ehConversaDevolvidaReconhecivel(rawEntity) &&
                devolvidaEventKey(raw.conversationId, raw.automationSince) in backupDevolvidaKeys
            val manuallyPausedUnlinked = resolvedClientId == null && wasPaused
            if (!raw.blocked && resolvedClientId == null && !manuallyPausedUnlinked && !returnedUnlinkedRecognizable) {
                return@mapNotNull null
            }
            val restored = MessagingBindingEntity(
                conversationId = raw.conversationId,
                displayLabel = raw.displayLabel,
                clientId = resolvedClientId,
                // Troca de celular: guarda o estado salvo sem forçar pausa em HANDOFF (a sessão + menu RIDE_STATE restaurados
                // abaixo mantêm o robô calado e preservam espera, lembretes e volta com "0"). Pausa já vencida volta ativa.
                paused = raw.blocked || wasPaused,
                lastSeenAt = raw.lastSeenAt,
                // Nunca herda automationSince no futuro (relógio adiantado) nem reprocessa histórico anterior ao restore.
                automationSince = nowMs,
                lastProcessedAt = 0L,
                blocked = raw.blocked,
                // Preserva o motivo "O robô não entendeu" só quando o vínculo restaurado continua pausado.
                invalidStreak = if (!raw.blocked && wasPaused && raw.invalidStreak >= OperationalMessageProcessor.LOOP_BREAKER_LIMIT) {
                    OperationalMessageProcessor.LOOP_BREAKER_LIMIT
                } else {
                    0
                },
                detectedPhone = raw.detectedPhone,
                attentionReason = if (pauseAlreadyExpired) null else raw.attentionReason,
                attentionAt = when {
                    pauseAlreadyExpired -> null
                    restoreHandoff -> safeHandoffAt.takeIf { it > 0L }
                    else -> raw.attentionAt
                },
                // Pausa de 1 hora restaurada recomeça o prazo a partir da restauração; pausa que só sai com "Devolver"
                // (pausedAt = 0 na cópia, limite em HANDOFF sem `pausedAt`, ou conversa não pausada) continua assim;
                // cópia antiga sem o campo trata pausa comum como de 1 hora; conversa bloqueada nunca expira.
                pausedAt = if (!raw.blocked && wasPaused && !legacyHandoffLimitPause && (raw.pausedAt == null || raw.pausedAt > 0L)) {
                    nowMs
                } else {
                    0L
                },
            )
            if (restoreHandoff && resolvedClientId != null) {
                val handoffTalk = StoredTalk(
                    state = TalkState(step = TalkStep.HANDOFF),
                    screenOutboxId = null,
                    updatedAt = safeHandoffAt,
                )
                handoffSessions.add(
                    ConversationSessionEntity(
                        conversationId = raw.conversationId,
                        clientId = resolvedClientId,
                        step = TalkStep.HANDOFF.name,
                        updatedAt = safeHandoffAt,
                        orderKey = handoffTalk.state.orderKey,
                    ),
                )
                handoffMenus.add(
                    ConversationMenuEntity(
                        conversationId = raw.conversationId,
                        kind = RoomTalkStore.KIND,
                        itemsJson = RoomTalkStore.encode(handoffTalk),
                        createdAt = safeHandoffAt,
                    ),
                )
            }
            // Conversa criada só pela fala da dona (ou já devolvida antes, com marca devolvida: da mesma geração) volta com
            // automationSince = nowMs para não reprocessar histórico; a marca preserva o reconhecimento na primeira mensagem sem
            // confundir com conversa separada (automationSince > 0 sem marca devolvida: da geração).
            val wasOwnerOnlyUnlinked = ehConversaDaDonaSemCliente(rawEntity) || returnedUnlinkedRecognizable
            if (wasOwnerOnlyUnlinked && nowMs > 0L) {
                ownerMarkEvents.add(InboundEventEntity(devolvidaEventKey(raw.conversationId, nowMs), nowMs))
            }
            restored
        }
        val restoredPreBlockIds = bindings.asSequence()
            .filter { isContactPreBlock(it) }
            .mapTo(HashSet()) { it.conversationId }
        for (mark in ownerMarks) {
            when (mark.kind) {
                // Hora original mantida sem limitar ao relógio local: o que vale é a ordem entre solta: e marcado:.
                OwnerMarkKind.SOLTA, OwnerMarkKind.SEPARADA ->
                    ownerMarkEvents.add(InboundEventEntity(mark.key, mark.at))
                OwnerMarkKind.MARCADO, OwnerMarkKind.VARIOS, OwnerMarkKind.JUNTO, OwnerMarkKind.OUTRA ->
                    if (mark.targetId in restoredPreBlockIds) {
                        ownerMarkEvents.add(InboundEventEntity(mark.key, mark.at))
                    }
                // A geração muda na restauração; a marca nova já foi gerada acima quando a conversa ainda era reconhecível.
                OwnerMarkKind.DEVOLVIDA -> Unit
            }
        }

        return ValidatedBackup(
            clients = resolvedClients,
            erasedClients = parsed.erasedClients,
            drivers = resolvedDrivers,
            places = parsed.places,
            baseSettings = resolvedBaseSettings,
            baseHours = parsed.baseHours,
            rides = resolvedRides,
            feePayments = parsed.feePayments,
            bindings = bindings,
            handoffSessions = handoffSessions,
            handoffMenus = handoffMenus,
            ownerMarkEvents = ownerMarkEvents,
            restoredPreferences = parsed.restoredPreferences,
            botSettings = parsed.botSettings ?: BotSettingsEntity(paused = true),
        )
    }

    private fun readClientRow(stream: JsonStream): ClientEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var phone: String? = null
        var source: String? = null
        var nameConfirmed = true
        var savedAddress: String? = null
        var savedReference: String? = null
        var savedNeighborhoodId: String? = null
        var lgpdNoticeShownAt: Long? = null
        var createdAt = 0L
        var lastOrderAt: Long? = null
        var anonymizedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "name" -> name = readStrictString(stream, "name")
                "phone" -> phone = readStrictString(stream, "phone", allowBlank = true)
                "source" -> source = readOptionalText(stream, "source")
                "nameConfirmed" -> {
                    nameConfirmed = if (skipIfNull(stream)) true else readStrictFlag(stream, "nameConfirmed")
                }
                "savedAddress" -> savedAddress = readOptionalText(stream, "savedAddress")
                "savedReference" -> savedReference = readOptionalText(stream, "savedReference")
                "savedNeighborhoodId" -> savedNeighborhoodId = readOptionalText(stream, "savedNeighborhoodId")
                "lgpdNoticeShownAt" -> lgpdNoticeShownAt = readOptionalEpoch(stream, "lgpdNoticeShownAt")
                "createdAt" -> createdAt = readOptionalEpoch(stream, "createdAt") ?: 0L
                "lastOrderAt" -> lastOrderAt = readOptionalEpoch(stream, "lastOrderAt")
                "anonymizedAt" -> anonymizedAt = readOptionalEpoch(stream, "anonymizedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return ClientEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            phone = requireField(phone, "phone"),
            source = source,
            nameConfirmed = nameConfirmed,
            savedAddress = savedAddress,
            savedReference = savedReference,
            savedNeighborhoodId = savedNeighborhoodId,
            lgpdNoticeShownAt = lgpdNoticeShownAt,
            createdAt = createdAt,
            lastOrderAt = lastOrderAt,
            anonymizedAt = anonymizedAt,
        )
    }

    private fun readErasedClientRow(stream: JsonStream): ErasedClientEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var clientId: String? = null
        var erasedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "clientId" -> clientId = readStrictString(stream, "clientId", maxLength = MAX_ID_LENGTH)
                "erasedAt" -> erasedAt = readStrictEpoch(stream, "erasedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return ErasedClientEntity(
            clientId = requireField(clientId, "clientId"),
            erasedAt = requireField(erasedAt, "erasedAt"),
        )
    }

    private fun readDriverRow(stream: JsonStream): DriverEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var phone: String? = null
        var state: String? = null
        var place: Int? = null
        var since: Long? = null
        var archived: Boolean? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id", maxLength = MAX_ID_LENGTH)
                "name" -> name = readStrictString(stream, "name", maxLength = MAX_SHORT_TEXT_LENGTH)
                "phone" -> phone = readStrictString(stream, "phone", allowBlank = true, maxLength = MAX_PHONE_LENGTH)
                "state" -> state = readEnumName(stream, "state", DRIVER_STATE_NAMES)
                "place" -> {
                    place = if (skipIfNull(stream)) {
                        null
                    } else {
                        readStrictInt(stream, "place").also { require(it >= 1) { "Invalid driver place" } }
                    }
                }
                "since" -> since = readStrictEpoch(stream, "since")
                "archived" -> archived = readStrictFlag(stream, "archived")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        val resolvedState = requireField(state, "state")
        val resolvedArchived = requireField(archived, "archived")
        // Motoqueiro arquivado fica fora da lista da fila; aceitar AT_BASE ou ON_ROAD aqui quebraria a fila viva.
        require(!resolvedArchived || resolvedState == DriverState.AWAY.name) { "Archived driver must be AWAY" }
        return DriverEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            phone = requireField(phone, "phone"),
            state = resolvedState,
            place = place,
            since = requireField(since, "since"),
            archived = resolvedArchived,
        )
    }

    private fun readPlaceRow(stream: JsonStream): PlaceEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var priceCents: Long? = null
        var archived: Boolean? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id", maxLength = MAX_ID_LENGTH)
                "name" -> name = readStrictString(stream, "name", maxLength = MAX_SHORT_TEXT_LENGTH)
                "priceCents" -> priceCents = readNonNegativeMoney(stream, "priceCents")
                "archived" -> archived = readStrictFlag(stream, "archived")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return PlaceEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            priceCents = requireField(priceCents, "priceCents"),
            archived = requireField(archived, "archived"),
        )
    }

    private fun readBaseSettingsRow(stream: JsonStream): BaseSettingsEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var singleton: Int? = null
        var name: String? = null
        var city: String? = null
        var acceptsParcels: Boolean? = null
        var acceptsCash: Boolean? = null
        var acceptsPix: Boolean? = null
        var priceRule: String? = null
        var nightExtraCents: Long? = null
        var nightStartMinute: Int? = null
        var nightEndMinute: Int? = null
        var dailyFeeCents: Long? = null
        var scheduledAlertMinutes: Int? = null
        var nextRideNumber: Int? = null
        // Cópia feita antes de existir o preço normal: fica "não cadastrado", nunca um valor inventado.
        var normalPriceCents = 0L
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictInt(stream, "singleton")
                "name" -> name = readStrictString(stream, "name", allowBlank = true, maxLength = MAX_SHORT_TEXT_LENGTH)
                "city" -> city = readStrictString(stream, "city", allowBlank = true, maxLength = MAX_SHORT_TEXT_LENGTH)
                "acceptsParcels" -> acceptsParcels = readStrictFlag(stream, "acceptsParcels")
                "acceptsCash" -> acceptsCash = readStrictFlag(stream, "acceptsCash")
                "acceptsPix" -> acceptsPix = readStrictFlag(stream, "acceptsPix")
                "priceRule" -> priceRule = readEnumName(stream, "priceRule", PRICE_RULE_NAMES)
                "nightExtraCents" -> nightExtraCents = readNonNegativeMoney(stream, "nightExtraCents")
                "nightStartMinute" -> nightStartMinute = readStrictInt(stream, "nightStartMinute")
                "nightEndMinute" -> nightEndMinute = readStrictInt(stream, "nightEndMinute")
                "dailyFeeCents" -> dailyFeeCents = readNonNegativeMoney(stream, "dailyFeeCents")
                "scheduledAlertMinutes" -> scheduledAlertMinutes = readStrictInt(stream, "scheduledAlertMinutes")
                "nextRideNumber" -> nextRideNumber = readStrictInt(stream, "nextRideNumber")
                "normalPriceCents" -> normalPriceCents = readNonNegativeMoney(stream, "normalPriceCents")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        // Só a linha 1 é lida pelo app (BaseDao: WHERE singleton = 1); outra chave é arquivo adulterado.
        require(requireField(singleton, "singleton") == 1) { "Invalid base settings identity" }
        val resolvedNightStart = requireField(nightStartMinute, "nightStartMinute")
        val resolvedNightEnd = requireField(nightEndMinute, "nightEndMinute")
        require(resolvedNightStart in 0..1439 && resolvedNightEnd in 0..1439) { "Invalid night minutes" }
        val resolvedAlertMinutes = requireField(scheduledAlertMinutes, "scheduledAlertMinutes")
        require(resolvedAlertMinutes in 0..MAX_ALERT_MINUTES) { "Invalid scheduledAlertMinutes" }
        val resolvedNextRideNumber = requireField(nextRideNumber, "nextRideNumber")
        require(resolvedNextRideNumber in 1 until Int.MAX_VALUE) { "Invalid nextRideNumber" }
        return BaseSettingsEntity(
            singleton = 1,
            name = requireField(name, "name"),
            city = requireField(city, "city"),
            acceptsParcels = requireField(acceptsParcels, "acceptsParcels"),
            acceptsCash = requireField(acceptsCash, "acceptsCash"),
            acceptsPix = requireField(acceptsPix, "acceptsPix"),
            priceRule = requireField(priceRule, "priceRule"),
            nightExtraCents = requireField(nightExtraCents, "nightExtraCents"),
            nightStartMinute = resolvedNightStart,
            nightEndMinute = resolvedNightEnd,
            dailyFeeCents = requireField(dailyFeeCents, "dailyFeeCents"),
            scheduledAlertMinutes = resolvedAlertMinutes,
            nextRideNumber = resolvedNextRideNumber,
            normalPriceCents = normalPriceCents,
        )
    }

    private fun readBaseHoursRow(stream: JsonStream): BaseHoursEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var dayOfWeek: Int? = null
        var open: Boolean? = null
        var openMinute: Int? = null
        var closeMinute: Int? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "dayOfWeek" -> dayOfWeek = readStrictInt(stream, "dayOfWeek")
                "open" -> open = readStrictFlag(stream, "open")
                "openMinute" -> openMinute = readStrictInt(stream, "openMinute")
                "closeMinute" -> closeMinute = readStrictInt(stream, "closeMinute")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        val resolvedDay = requireField(dayOfWeek, "dayOfWeek")
        val resolvedOpen = requireField(openMinute, "openMinute")
        val resolvedClose = requireField(closeMinute, "closeMinute")
        require(resolvedDay in 1..7) { "Invalid dayOfWeek" }
        // DayHours documenta 0..1440 para funcionamento 24 horas (closeMinute = 1440).
        require(resolvedOpen in 0..1439 && resolvedClose in 0..1440) { "Invalid base hours minutes" }
        return BaseHoursEntity(
            dayOfWeek = resolvedDay,
            open = requireField(open, "open"),
            openMinute = resolvedOpen,
            closeMinute = resolvedClose,
        )
    }

    private fun readRideRow(stream: JsonStream): RideEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var number: Int? = null
        var kind: String? = null
        var status: String? = null
        var groupKey: String? = null
        var bikeIndex: Int? = null
        var passengerId: String? = null
        var conversationId: String? = null
        var passengerName: String? = null
        var passengerPhone: String? = null
        var pickup: String? = null
        var dropoff: String? = null
        var priceCents: Long? = null
        var note: String? = null
        var changeForCents: Long? = null
        var parcelWhat: String? = null
        var parcelReceiver: String? = null
        var parcelPayer: String? = null
        var scheduledAt: Long? = null
        var createdAt: Long? = null
        var driverId: String? = null
        var heldDriverId: String? = null
        var askedAt: Long? = null
        var calledAt: Long? = null
        var driverPlaceBefore: Int? = null
        var outOfTurn: Boolean? = null
        var passengerNoticePending: Boolean? = null
        var toldDriverName: String? = null
        var correctionPending: Boolean? = null
        var cancelAskedAt: Long? = null
        var finishedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id", maxLength = MAX_ID_LENGTH)
                "number" -> number = readStrictInt(stream, "number")
                "kind" -> kind = readEnumName(stream, "kind", RIDE_KIND_NAMES)
                "status" -> status = readEnumName(stream, "status", RIDE_STATUS_NAMES)
                "groupKey" -> groupKey = readStrictString(stream, "groupKey", maxLength = MAX_ID_LENGTH)
                "bikeIndex" -> bikeIndex = readStrictInt(stream, "bikeIndex")
                "passengerId" -> passengerId = readOptionalText(stream, "passengerId", maxLength = MAX_ID_LENGTH)
                "conversationId" -> conversationId = readOptionalText(stream, "conversationId", maxLength = MAX_ID_LENGTH)
                "passengerName" -> {
                    passengerName = readStrictString(stream, "passengerName", allowBlank = true, maxLength = MAX_SHORT_TEXT_LENGTH)
                }
                "passengerPhone" -> {
                    passengerPhone = readStrictString(stream, "passengerPhone", allowBlank = true, maxLength = MAX_PHONE_LENGTH)
                }
                "pickup" -> pickup = readStrictString(stream, "pickup", allowBlank = true, maxLength = MAX_LONG_TEXT_LENGTH)
                "dropoff" -> dropoff = readStrictString(stream, "dropoff", allowBlank = true, maxLength = MAX_LONG_TEXT_LENGTH)
                "priceCents" -> priceCents = if (skipIfNull(stream)) null else readNonNegativeMoney(stream, "priceCents")
                "note" -> note = readStrictString(stream, "note", allowBlank = true, maxLength = MAX_LONG_TEXT_LENGTH)
                "changeForCents" -> changeForCents = if (skipIfNull(stream)) null else readNonNegativeMoney(stream, "changeForCents")
                "parcelWhat" -> parcelWhat = readStrictString(stream, "parcelWhat", allowBlank = true, maxLength = MAX_LONG_TEXT_LENGTH)
                "parcelReceiver" -> {
                    parcelReceiver = readStrictString(stream, "parcelReceiver", allowBlank = true, maxLength = MAX_SHORT_TEXT_LENGTH)
                }
                "parcelPayer" -> {
                    parcelPayer = if (skipIfNull(stream)) null else readEnumName(stream, "parcelPayer", PARCEL_PAYER_NAMES)
                }
                "scheduledAt" -> scheduledAt = readOptionalEpoch(stream, "scheduledAt")
                "createdAt" -> createdAt = readStrictEpoch(stream, "createdAt")
                "driverId" -> driverId = readOptionalText(stream, "driverId", maxLength = MAX_ID_LENGTH)
                "heldDriverId" -> heldDriverId = readOptionalText(stream, "heldDriverId", maxLength = MAX_ID_LENGTH)
                "askedAt" -> askedAt = readOptionalEpoch(stream, "askedAt")
                "calledAt" -> calledAt = readOptionalEpoch(stream, "calledAt")
                "driverPlaceBefore" -> {
                    driverPlaceBefore = if (skipIfNull(stream)) {
                        null
                    } else {
                        readStrictInt(stream, "driverPlaceBefore").also { require(it >= 1) { "Invalid driverPlaceBefore" } }
                    }
                }
                "outOfTurn" -> outOfTurn = readStrictFlag(stream, "outOfTurn")
                "passengerNoticePending" -> passengerNoticePending = readStrictFlag(stream, "passengerNoticePending")
                "toldDriverName" -> toldDriverName = readOptionalText(stream, "toldDriverName", maxLength = MAX_SHORT_TEXT_LENGTH)
                "correctionPending" -> correctionPending = readStrictFlag(stream, "correctionPending")
                "cancelAskedAt" -> cancelAskedAt = readOptionalEpoch(stream, "cancelAskedAt")
                "finishedAt" -> finishedAt = readOptionalEpoch(stream, "finishedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        val resolvedNumber = requireField(number, "number")
        val resolvedBikeIndex = requireField(bikeIndex, "bikeIndex")
        require(resolvedNumber >= 1) { "Invalid ride number" }
        require(resolvedBikeIndex >= 0) { "Invalid ride bikeIndex" }
        return RideEntity(
            id = requireField(id, "id"),
            number = resolvedNumber,
            kind = requireField(kind, "kind"),
            status = requireField(status, "status"),
            groupKey = requireField(groupKey, "groupKey"),
            bikeIndex = resolvedBikeIndex,
            passengerId = passengerId,
            conversationId = conversationId,
            passengerName = requireField(passengerName, "passengerName"),
            passengerPhone = requireField(passengerPhone, "passengerPhone"),
            pickup = requireField(pickup, "pickup"),
            dropoff = requireField(dropoff, "dropoff"),
            priceCents = priceCents,
            note = requireField(note, "note"),
            changeForCents = changeForCents,
            parcelWhat = requireField(parcelWhat, "parcelWhat"),
            parcelReceiver = requireField(parcelReceiver, "parcelReceiver"),
            parcelPayer = parcelPayer,
            scheduledAt = scheduledAt,
            createdAt = requireField(createdAt, "createdAt"),
            driverId = driverId,
            heldDriverId = heldDriverId,
            askedAt = askedAt,
            calledAt = calledAt,
            driverPlaceBefore = driverPlaceBefore,
            outOfTurn = requireField(outOfTurn, "outOfTurn"),
            passengerNoticePending = requireField(passengerNoticePending, "passengerNoticePending"),
            toldDriverName = toldDriverName,
            correctionPending = requireField(correctionPending, "correctionPending"),
            cancelAskedAt = cancelAskedAt,
            finishedAt = finishedAt,
        )
    }

    private fun readFeePaymentRow(stream: JsonStream): FeePaymentEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var driverId: String? = null
        var day: String? = null
        var cents: Long? = null
        var receivedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "driverId" -> driverId = readStrictString(stream, "driverId", maxLength = MAX_ID_LENGTH)
                "day" -> day = readStrictIsoDay(stream, "day")
                "cents" -> cents = readNonNegativeMoney(stream, "cents")
                "receivedAt" -> receivedAt = readStrictEpoch(stream, "receivedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return FeePaymentEntity(
            driverId = requireField(driverId, "driverId"),
            day = requireField(day, "day"),
            cents = requireField(cents, "cents"),
            receivedAt = requireField(receivedAt, "receivedAt"),
        )
    }

    private fun readBotSettingsRow(stream: JsonStream): BotSettingsEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var singleton: Long? = null
        var pausedPresent = false
        var timezone: String? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictLong(stream, "singleton")
                "paused" -> {
                    readStrictFlag(stream, "paused") // Validate stored value even though restored automation always stays paused.
                    pausedPresent = true
                }
                "timezone" -> timezone = readStrictString(stream, "timezone")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        require(requireField(singleton, "singleton") == 1L) { "Invalid settings identity" }
        require(pausedPresent) { "Invalid boolean field: paused" }
        val resolvedTimezone = requireField(timezone, "timezone")
        try {
            ZoneId.of(resolvedTimezone)
        } catch (_: DateTimeException) {
            throw IllegalArgumentException("Invalid business timezone")
        }
        return BotSettingsEntity(paused = true, timezone = resolvedTimezone)
    }

    private fun readMessagingBindingRow(
        stream: JsonStream,
        seenConversationIds: MutableSet<String>,
        nowMs: Long,
    ): RawBinding? {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var conversationId: String? = null
        var displayLabel: String? = null
        var clientId: String? = null
        var wasPaused = false
        var blocked = false
        var lastSeenAt = 0L
        var automationSince = 0L
        var lastProcessedAt = 0L
        var invalidStreak = 0
        var detectedPhone: String? = null
        var attentionReason: String? = null
        var attentionAt: Long? = null
        var pausedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "conversationId" -> conversationId = readStrictString(stream, "conversationId")
                "displayLabel" -> displayLabel = takeCodePointsSafe(readStrictString(stream, "displayLabel", allowBlank = true), 120)
                "clientId" -> clientId = readOptionalText(stream, "clientId")
                "paused" -> wasPaused = if (skipIfNull(stream)) false else readStrictFlag(stream, "paused")
                "blocked" -> blocked = if (skipIfNull(stream)) false else readStrictFlag(stream, "blocked")
                "lastSeenAt" -> {
                    if (skipIfNull(stream)) {
                        lastSeenAt = 0L
                    } else {
                        val parsedLastSeenAt = readStrictLong(stream, "lastSeenAt")
                        require(parsedLastSeenAt >= 0L) { "Invalid lastSeenAt" }
                        lastSeenAt = parsedLastSeenAt.coerceAtMost(nowMs)
                    }
                }
                "automationSince" -> automationSince = if (skipIfNull(stream)) 0L else readStrictLong(stream, "automationSince")
                "lastProcessedAt" -> lastProcessedAt = if (skipIfNull(stream)) 0L else readStrictLong(stream, "lastProcessedAt")
                "invalidStreak" -> invalidStreak = if (skipIfNull(stream)) 0 else readStrictInt(stream, "invalidStreak")
                "detectedPhone" -> detectedPhone = readOptionalText(stream, "detectedPhone")
                // Motivo desconhecido (versão futura) vira "sem atenção" em vez de recusar a cópia inteira.
                "attentionReason" -> attentionReason = readOptionalText(stream, "attentionReason")
                    ?.takeIf { reason -> AttentionReason.entries.any { it.name == reason } }
                "attentionAt" -> attentionAt = readOptionalEpoch(stream, "attentionAt")
                "pausedAt" -> {
                    if (skipIfNull(stream)) {
                        pausedAt = null
                    } else {
                        val parsedPausedAt = readStrictLong(stream, "pausedAt")
                        require(parsedPausedAt >= 0L) { "Invalid pausedAt" }
                        pausedAt = parsedPausedAt
                    }
                }
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        val resolvedId = requireField(conversationId, "conversationId")
        require(seenConversationIds.add(resolvedId)) { "Duplicate backup identity" }
        if (!WA_CONVERSATION_ID.matches(resolvedId)) return null
        return RawBinding(
            conversationId = resolvedId,
            displayLabel = requireField(displayLabel, "displayLabel"),
            clientId = clientId,
            wasPaused = wasPaused,
            blocked = blocked,
            lastSeenAt = lastSeenAt,
            automationSince = automationSince,
            lastProcessedAt = lastProcessedAt,
            invalidStreak = invalidStreak,
            detectedPhone = detectedPhone,
            attentionReason = attentionReason,
            attentionAt = if (attentionReason == null) null else attentionAt,
            pausedAt = pausedAt,
        )
    }

    private fun readConversationPreferencesRow(stream: JsonStream): ConversationPreferencesEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        val defaults = ConversationPreferencesEntity()
        var singleton: Long? = null
        var timeoutMinutes = defaults.timeoutMinutes
        var stylePresetId = defaults.stylePresetId
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictLong(stream, "singleton")
                "timeoutMinutes" -> if (!skipIfNull(stream)) timeoutMinutes = readStrictInt(stream, "timeoutMinutes")
                "stylePresetId" -> if (!skipIfNull(stream)) stylePresetId = readStrictString(stream, "stylePresetId")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        require(requireField(singleton, "singleton") == 1L) { "Invalid conversation preferences identity" }
        return ConversationPreferencesEntity(
            singleton = 1,
            timeoutMinutes = timeoutMinutes,
            stylePresetId = stylePresetId,
        )
    }

    private fun readOwnerMarks(
        stream: JsonStream,
        countRestorableRow: () -> Unit,
    ): List<RawOwnerMark> {
        if (skipIfNull(stream)) return emptyList()
        require(stream.peek() == JsonToken.BEGIN_ARRAY) { "Invalid backup ownerMarks" }
        val seenKeys = HashSet<String>()
        val marks = ArrayList<RawOwnerMark>()
        stream.beginArray()
        while (stream.hasNext()) {
            countRestorableRow()
            require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup ownerMark row" }
            stream.beginObject()
            var key: String? = null
            var at: Long? = null
            while (stream.hasNext()) {
                when (stream.nextName()) {
                    "key" -> key = readStrictString(stream, "key")
                    "at" -> {
                        val parsedAt = readStrictLong(stream, "at")
                        require(parsedAt >= 0L) { "Invalid ownerMark timestamp" }
                        at = parsedAt
                    }
                    else -> stream.skipValue()
                }
            }
            stream.endObject()
            val resolvedKey = requireField(key, "key")
            val resolvedAt = requireField(at, "at")
            require(seenKeys.add(resolvedKey)) { "Duplicate backup identity" }
            parseOwnerMark(resolvedKey, resolvedAt)?.let { marks.add(it) }
        }
        stream.endArray()
        return marks
    }

    /** Só as chaves que o app grava, com o id de conversa no formato dele; o resto é ignorado e nunca vira linha no banco. */
    private fun parseOwnerMark(key: String, at: Long): RawOwnerMark? {
        if (at > MAX_OWNER_MARK_AT_MS) return null
        fun singleId(prefix: String, kind: OwnerMarkKind): RawOwnerMark? {
            val id = key.removePrefix(prefix)
            return if (WA_CONVERSATION_ID.matches(id)) RawOwnerMark(key, kind, id, at) else null
        }
        fun pairId(prefix: String, kind: OwnerMarkKind): RawOwnerMark? {
            val rest = key.removePrefix(prefix)
            val sep = rest.lastIndexOf(":wa:")
            if (sep <= 0) return null
            val marcadorId = rest.substring(0, sep)
            if (!WA_CONVERSATION_ID.matches(marcadorId) || !WA_CONVERSATION_ID.matches(rest.substring(sep + 1))) return null
            return RawOwnerMark(key, kind, marcadorId, at)
        }
        return when {
            key.startsWith(SOLTA_EVENT_PREFIX) -> singleId(SOLTA_EVENT_PREFIX, OwnerMarkKind.SOLTA)
            key.startsWith(MARCADO_EVENT_PREFIX) -> singleId(MARCADO_EVENT_PREFIX, OwnerMarkKind.MARCADO)
            key.startsWith(VARIOS_EVENT_PREFIX) -> singleId(VARIOS_EVENT_PREFIX, OwnerMarkKind.VARIOS)
            key.startsWith(JUNTO_EVENT_PREFIX) -> pairId(JUNTO_EVENT_PREFIX, OwnerMarkKind.JUNTO)
            key.startsWith(OUTRA_EVENT_PREFIX) -> pairId(OUTRA_EVENT_PREFIX, OwnerMarkKind.OUTRA)
            key.startsWith(SEPARADA_EVENT_PREFIX) -> singleId(SEPARADA_EVENT_PREFIX, OwnerMarkKind.SEPARADA)
            key.startsWith(DEVOLVIDA_EVENT_PREFIX) -> {
                val rest = key.removePrefix(DEVOLVIDA_EVENT_PREFIX)
                val sep = rest.lastIndexOf(':')
                if (sep <= 0) return null
                val conversationId = rest.substring(0, sep)
                val generationText = rest.substring(sep + 1)
                val generation = generationText.toLongOrNull() ?: return null
                if (generation <= 0L || generation.toString() != generationText) return null
                if (!WA_CONVERSATION_ID.matches(conversationId)) return null
                RawOwnerMark(key, OwnerMarkKind.DEVOLVIDA, conversationId, at)
            }
            else -> null
        }
    }

    private fun mergeTombstones(
        current: List<ErasedClientEntity>,
        imported: List<ErasedClientEntity>,
    ): List<ErasedClientEntity> {
        if (current.isEmpty() && imported.isEmpty()) return emptyList()
        val byClient = LinkedHashMap<String, ErasedClientEntity>(current.size + imported.size)
        for (item in current) {
            byClient[item.clientId] = item
        }
        for (item in imported) {
            val existing = byClient[item.clientId]
            if (existing == null || item.erasedAt < existing.erasedAt) {
                byClient[item.clientId] = item
            }
        }
        return byClient.values.toList()
    }

    private fun queryUserTables(sqlite: SupportSQLiteDatabase): List<String> {
        val tables = ArrayList<String>()
        sqlite.query(
            "SELECT name FROM sqlite_master " +
                "WHERE type = 'table' " +
                "AND name NOT IN ('android_metadata', 'room_master_table', 'sqlite_sequence') " +
                "AND name NOT LIKE 'sqlite_%' " +
                "ORDER BY name",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        return tables
    }

    private fun quoteIdentifier(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    /** Ordena tabelas para exclusão garantindo que toda tabela filha (com FK) seja limpa ANTES da tabela pai. */
    private fun sortTablesForDeletion(sqlite: SupportSQLiteDatabase, tables: List<String>): List<String> {
        val tableSet = tables.toSet()
        val childrenByParent = HashMap<String, ArrayList<String>>()
        for (table in tables) {
            sqlite.query("PRAGMA foreign_key_list(${quoteIdentifier(table)})").use { cursor ->
                val parentCol = cursor.getColumnIndex("table")
                if (parentCol >= 0) {
                    while (cursor.moveToNext()) {
                        val parent = cursor.getString(parentCol)
                        if (parent != null && parent != table && parent in tableSet) {
                            childrenByParent.getOrPut(parent) { ArrayList() }.add(table)
                        }
                    }
                }
            }
        }
        val visited = HashSet<String>(tables.size)
        val ordered = ArrayList<String>(tables.size)
        fun visit(table: String) {
            if (!visited.add(table)) return
            val children = childrenByParent[table]
            if (children != null) {
                for (child in children) {
                    visit(child)
                }
            }
            ordered.add(table)
        }
        for (table in tables) {
            visit(table)
        }
        return ordered
    }

    private fun skipIfNull(stream: JsonStream): Boolean {
        if (stream.peek() == JsonToken.NULL) {
            stream.nextNull()
            return true
        }
        return false
    }

    private fun <T> requireField(value: T?, fieldName: String): T =
        value ?: throw IllegalArgumentException("Missing field: $fieldName")

    private fun readStrictString(
        stream: JsonStream,
        fieldName: String,
        allowBlank: Boolean = false,
        maxLength: Int = Int.MAX_VALUE,
    ): String {
        if (stream.peek() != JsonToken.STRING) {
            throw IllegalArgumentException("Invalid text field: $fieldName")
        }
        val value = stream.nextString()
        require(!hasNulOrUnpairedSurrogate(value)) { "Invalid text field: $fieldName" }
        require(allowBlank || value.isNotBlank()) { "Invalid text field: $fieldName" }
        require(value.length <= maxLength) { "Text field too long: $fieldName" }
        return value
    }

    private fun readEnumName(stream: JsonStream, fieldName: String, allowed: Set<String>): String {
        val value = readStrictString(stream, fieldName)
        require(value in allowed) { "Invalid enum field: $fieldName" }
        return value
    }

    private fun readStrictIsoDay(stream: JsonStream, fieldName: String): String {
        val value = readStrictString(stream, fieldName, maxLength = 10)
        require(ISO_DAY.matches(value)) { "Invalid day field: $fieldName" }
        try {
            LocalDate.parse(value)
        } catch (e: DateTimeException) {
            throw IllegalArgumentException("Invalid day field: $fieldName", e)
        }
        return value
    }

    private fun hasNulOrUnpairedSurrogate(text: String): Boolean {
        var i = 0
        val length = text.length
        while (i < length) {
            val ch = text[i]
            if (ch == '\u0000') {
                return true
            } else if (ch.isHighSurrogate()) {
                if (i + 1 >= length || !text[i + 1].isLowSurrogate()) {
                    return true
                }
                i += 2
            } else if (ch.isLowSurrogate()) {
                return true
            } else {
                i += 1
            }
        }
        return false
    }

    private fun readOptionalText(stream: JsonStream, fieldName: String, maxLength: Int = Int.MAX_VALUE): String? =
        if (skipIfNull(stream)) {
            null
        } else {
            readStrictString(stream, fieldName, allowBlank = true, maxLength = maxLength).takeIf { it.isNotBlank() }
        }

    private fun readStrictEpoch(stream: JsonStream, fieldName: String): Long {
        val value = readStrictLong(stream, fieldName)
        require(value >= 0L) { "Invalid date field: $fieldName" }
        return value
    }

    private fun readNonNegativeMoney(stream: JsonStream, fieldName: String): Long {
        val value = readStrictLong(stream, fieldName)
        require(value >= 0L) { "Invalid money field: $fieldName" }
        return value
    }

    private fun readOptionalEpoch(stream: JsonStream, fieldName: String): Long? =
        if (skipIfNull(stream)) null else readStrictEpoch(stream, fieldName)

    private fun readStrictLong(stream: JsonStream, fieldName: String): Long {
        if (stream.peek() != JsonToken.NUMBER) {
            throw IllegalArgumentException("Invalid integer field: $fieldName")
        }
        return stream.nextString().toLongOrNull()
            ?: throw IllegalArgumentException("Invalid integer field: $fieldName")
    }

    private fun readStrictInt(stream: JsonStream, fieldName: String): Int {
        val value = readStrictLong(stream, fieldName)
        require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Integer out of range: $fieldName" }
        return value.toInt()
    }

    private fun readStrictFlag(stream: JsonStream, fieldName: String): Boolean = when (stream.peek()) {
        JsonToken.BOOLEAN -> stream.nextBoolean()
        JsonToken.NUMBER -> {
            val number = readStrictLong(stream, fieldName)
            require(number == 0L || number == 1L) { "Invalid boolean field: $fieldName" }
            number == 1L
        }
        else -> throw IllegalArgumentException("Invalid boolean field: $fieldName")
    }

    private fun utf8ByteLength(text: String): Long {
        var bytes = 0L
        var i = 0
        val length = text.length
        while (i < length) {
            val c = text[i].code
            when {
                c < 0x80 -> bytes += 1L
                c < 0x800 -> bytes += 2L
                c in 0xD800..0xDBFF && i + 1 < length && text[i + 1].code in 0xDC00..0xDFFF -> {
                    bytes += 4L
                    i += 1
                }
                else -> bytes += 3L
            }
            i += 1
        }
        return bytes
    }

    private fun resolveContext(context: Context?): Context? =
        (context ?: this.context ?: AppDatabase.appContextFor(db))?.let { it.applicationContext ?: it }

    internal suspend fun erase(
        context: Context? = null,
        manterGuardados: Boolean = false,
        beforeTransactionCommit: () -> Unit = {},
    ): RestoreCompletion = withContextExactVm(Dispatchers.IO) {
        DataMaintenanceLock.withMaintenance {
            // "Apagar dados" leva também os arquivos danificados já guardados; a foto é de ANTES, para não levar um que nasça agora.
            val alvo = resolveContext(context)
            val nome = db.openHelper.databaseName
            val guardados = if (manterGuardados || alvo == null || nome == null) {
                emptyList()
            } else {
                BancoDanificado.guardados(alvo, nome)
            }
            db.withTransaction {
                val writable = db.openHelper.writableDatabase
                val tables = queryUserTables(writable)
                // A lápide do APAGAR fica: guarda só um id e uma data, e sem ela uma cópia antiga
                // restaurada depois do "Apagar dados" devolveria o cliente que pediu para ser apagado.
                for (name in sortTablesForDeletion(writable, tables).filter { it != "erased_clients" }) {
                    writable.execSQL("DELETE FROM ${quoteIdentifier(name)}")
                }
                beforeTransactionCommit()
            }
            // Rebuild the file and then fold the write-ahead log into it, so deleted client data does not
            // linger in old pages. The rows are already gone at this point: a failure here (database busy)
            // must not surface as "your data was preserved", so it is best effort.
            // Must not be called from inside a caller's transaction (VACUUM would wait on its connection).
            val file = try {
                db.openHelper.writableDatabase
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (vm: VirtualMachineError) {
                throw vm
            } catch (_: Throwable) {
                null
            }
            if (file != null) {
                try {
                    if (!file.inTransaction()) file.execSQL("VACUUM")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (vm: VirtualMachineError) {
                    throw vm
                } catch (_: Throwable) {
                    // Melhor esforço após o commit do DELETE.
                }
            }
            if (file != null) {
                try {
                    file.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (vm: VirtualMachineError) {
                    throw vm
                } catch (_: Throwable) {
                    // Melhor esforço após o commit do DELETE.
                }
            }
            val sobrou = guardados.count { !it.delete() && it.exists() } > 0
            // Esvaziou `outbox`: registra o corte em "robot_watch" para ecos velhos do robô não pausarem conversas novas.
            // O banco já foi apagado: qualquer erro aqui vira limpeza pendente, nunca "falhou antes de apagar".
            val cutoffGravado = if (alvo != null) {
                try {
                    RobotWatchState(alvo).recordOwnSpeechCutoff(now().coerceAtLeast(0L))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    false
                }
            } else {
                true
            }
            if (sobrou || !cutoffGravado) RestoreCompletion.PREFERENCES_CLEANUP_PENDING else RestoreCompletion.COMPLETE
        }
    }
}
