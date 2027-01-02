package com.barberflow.app.mototaxi.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs

private val DEFAULT_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")
private val REAIS_PREFIX = Regex("^[Rr]\\$[\\s\\u00A0]*")
private val PRICE_WITH_COMMA = Regex("^([0-9]+|[1-9][0-9]{0,2}(\\.[0-9]{3})+),([0-9]{1,2})$")
private val PRICE_WITH_DOT = Regex("^([0-9]+)\\.([0-9]{1,2})$")
private val PRICE_INTEGER = Regex("^[0-9]+$")
private val PRICE_THOUSANDS = Regex("^[1-9][0-9]{0,2}(\\.[0-9]{3})+$")
/** O teclado de números de muito celular não tem dois-pontos: "1730" também é hora. */
private val CLOCK_REGEX = Regex("^(\\d{1,2})(?:[:hH]?(\\d{2})|[hH])?$")
private const val MAX_MONEY_CENTS = 100_000_000L

/** Tempo decorrido em português curto: "agora", "há 3 min", "há 1 h", "há 1 h 10 min". */
fun haQuantoTempo(desde: Long, agora: Long): String {
    val diffMs = agora - desde
    if (diffMs < 60_000L) return "agora"
    val totalMinutes = diffMs / 60_000L
    if (totalMinutes < 60L) return "há $totalMinutes min"
    val hours = totalMinutes / 60L
    val remMinutes = totalMinutes % 60L
    return if (remMinutes == 0L) "há $hours h" else "há $hours h $remMinutes min"
}

/** Hora no fuso informado no formato "HH:mm" (ex.: "14:12"). */
fun hora(ms: Long, zoneId: String): String {
    val zdt = Instant.ofEpochMilli(ms).atZone(safeZone(zoneId))
    return "%02d:%02d".format(Locale.US, zdt.hour, zdt.minute)
}

/** Dinheiro em reais: "R$ 10" quando redondo e "R$ 10,50" quando tem centavos. */
fun dinheiro(cents: Long): String {
    val negative = cents < 0L
    val safeAbs = if (cents == Long.MIN_VALUE) Long.MAX_VALUE else abs(cents)
    val reais = formatThousands(safeAbs / 100L)
    val frac = safeAbs % 100L
    val prefix = if (negative) "-R$ " else "R$ "
    return if (frac == 0L) {
        "$prefix$reais"
    } else {
        "$prefix$reais,${frac.toString().padStart(2, '0')}"
    }
}

/** Formata telefone brasileiro para leitura na tela (ex.: "(34) 90000-0014"). */
fun telefoneBonito(digits: String): String {
    val trimmed = digits.trim()
    val raw = trimmed.filter { it.isDigit() }
    if (raw.isEmpty()) return trimmed
    // Número de outro país: partido como se fosse daqui, mostraria um DDD que não existe.
    if (trimmed.startsWith("+") and !raw.startsWith("55")) return trimmed
    val local = if (raw.startsWith("55") && (raw.length == 12 || raw.length == 13)) raw.drop(2) else raw
    return when (local.length) {
        11 -> "(${local.substring(0, 2)}) ${local.substring(2, 7)}-${local.substring(7)}"
        10 -> "(${local.substring(0, 2)}) ${local.substring(2, 6)}-${local.substring(6)}"
        9 -> "${local.substring(0, 5)}-${local.substring(5)}"
        8 -> "${local.substring(0, 4)}-${local.substring(4)}"
        else -> trimmed
    }
}

/** Converte entrada em reais ("10", "10,50", "R$ 10,50") para centavos não negativos. */
internal fun lerCentavos(raw: String): Long? {
    val trimmed = raw.trim { it.isWhitespace() || it == '\u00A0' }
    val cleaned = REAIS_PREFIX.replace(trimmed, "").trim { it.isWhitespace() || it == '\u00A0' }
    if (cleaned.isEmpty()) return null
    val (intPart, fracPart) = PRICE_WITH_COMMA.matchEntire(cleaned)?.let { m ->
        m.groupValues[1].replace(".", "") to m.groupValues[3]
    } ?: PRICE_WITH_DOT.matchEntire(cleaned)?.let { m ->
        m.groupValues[1] to m.groupValues[2]
    } ?: PRICE_THOUSANDS.matchEntire(cleaned)?.let {
        cleaned.replace(".", "") to "00"
    } ?: PRICE_INTEGER.matchEntire(cleaned)?.let {
        cleaned to "00"
    } ?: return null

    val normalizedInt = intPart.trimStart('0').ifEmpty { "0" }
    val reais = normalizedInt.toLongOrNull() ?: return null
    val frac = fracPart.padEnd(2, '0').toLongOrNull() ?: return null
    if (reais > MAX_MONEY_CENTS / 100L) return null
    val total = reais * 100L + frac
    return total.takeIf { it in 0L..MAX_MONEY_CENTS }
}

/** Valor enxuto para pré-preencher campo de edição ("10" ou "10,50"). */
internal fun textoParaCampoDinheiro(cents: Long): String {
    val safeAbs = if (cents < 0L) 0L else cents
    val reais = safeAbs / 100L
    val frac = safeAbs % 100L
    return if (frac == 0L) reais.toString() else "$reais,${frac.toString().padStart(2, '0')}"
}

internal fun mesmoDia(a: Long, b: Long, zoneId: String): Boolean {
    val zone = safeZone(zoneId)
    return Instant.ofEpochMilli(a).atZone(zone).toLocalDate() == Instant.ofEpochMilli(b).atZone(zone).toLocalDate()
}

internal fun dataEHora(ms: Long, zoneId: String): String {
    val zdt = Instant.ofEpochMilli(ms).atZone(safeZone(zoneId))
    return "%02d/%02d às %02d:%02d".format(Locale.US, zdt.dayOfMonth, zdt.monthValue, zdt.hour, zdt.minute)
}

internal fun horaMarcadaTexto(scheduledAt: Long, agora: Long, zoneId: String): String {
    val zone = safeZone(zoneId)
    val target = Instant.ofEpochMilli(scheduledAt).atZone(zone)
    val today = Instant.ofEpochMilli(agora).atZone(zone).toLocalDate()
    val timeText = "%02d:%02d".format(Locale.US, target.hour, target.minute)
    return when (target.toLocalDate()) {
        today -> "Hoje às $timeText"
        today.plusDays(1) -> "Amanhã às $timeText"
        else -> "%02d/%02d às %s".format(Locale.US, target.dayOfMonth, target.monthValue, timeText)
    }
}

internal fun parseHorarioNoDia(raw: String, amanha: Boolean, agora: Long, zoneId: String): Long? {
    val cleaned = raw.trim().replace(" ", "")
    val match = CLOCK_REGEX.matchEntire(cleaned) ?: return null
    val h = match.groupValues[1].toIntOrNull() ?: return null
    val minStr = match.groupValues[2]
    val m = if (minStr.isEmpty()) 0 else minStr.toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    val zone = safeZone(zoneId)
    val baseDate = Instant.ofEpochMilli(agora).atZone(zone).toLocalDate()
    val targetDate = if (amanha) baseDate.plusDays(1) else baseDate
    return ZonedDateTime.of(targetDate, LocalTime.of(h, m), zone).toInstant().toEpochMilli()
}

private val DAY_REGEX = Regex("^(\\d{1,2})[/. -](\\d{1,2})$|^(\\d{2})(\\d{2})$")
private const val FURTHEST_DAYS = 180L
private val WEEKDAYS = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")

/** "05/01", "5/1" ou "0501" com a hora ao lado. Dia que já passou só vale como o do ano que vem se estiver perto: fora disso é engano. */
internal fun parseDiaEHora(dia: String, horario: String, agora: Long, zoneId: String): Long? {
    val parts = DAY_REGEX.matchEntire(dia.trim())?.groupValues?.drop(1)?.filter { it.isNotEmpty() }?.map { it.toInt() } ?: return null
    val zone = safeZone(zoneId)
    val today = Instant.ofEpochMilli(agora).atZone(zone).toLocalDate()
    val date = listOf(today.year, today.year + 1).mapNotNull { runCatching { LocalDate.of(it, parts[1], parts[0]) }.getOrNull() }
        .firstOrNull { !it.isBefore(today) && !it.isAfter(today.plusDays(FURTHEST_DAYS)) } ?: return null
    val sameDay = parseHorarioNoDia(horario, amanha = false, agora = agora, zoneId = zoneId) ?: return null
    return ZonedDateTime.of(date, Instant.ofEpochMilli(sameDay).atZone(zone).toLocalTime(), zone).toInstant().toEpochMilli()
}

/** "sábado, 09/01 às 20:00": o dia da semana deixa a atendente ver na hora que errou a data. */
internal fun diaDaSemanaEHora(ms: Long, zoneId: String): String =
    "${WEEKDAYS[Instant.ofEpochMilli(ms).atZone(safeZone(zoneId)).dayOfWeek.value - 1]}, ${dataEHora(ms, zoneId)}"

internal fun horaSugeridaPadrao(agora: Long, zoneId: String): String {
    val next = Instant.ofEpochMilli(agora).atZone(safeZone(zoneId)).plusHours(1)
    return "%02d:00".format(Locale.US, next.hour)
}

internal fun isAmanha(scheduledAt: Long?, agora: Long, zoneId: String): Boolean {
    if (scheduledAt == null) return false
    val zone = safeZone(zoneId)
    val targetDate = Instant.ofEpochMilli(scheduledAt).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(agora).atZone(zone).toLocalDate()
    return targetDate.isAfter(today)
}

private fun safeZone(zoneId: String): ZoneId = runCatching { ZoneId.of(zoneId) }.getOrDefault(DEFAULT_ZONE)

private fun formatThousands(value: Long): String {
    val digits = value.toString()
    if (digits.length <= 3) return digits
    return buildString(digits.length + digits.length / 3) {
        val first = digits.length % 3
        if (first > 0) {
            append(digits, 0, first)
            append('.')
        }
        var i = first
        while (i < digits.length) {
            if (i > first) append('.')
            append(digits, i, i + 3)
            i += 3
        }
    }
}
