package com.mototaxiemdia.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private enum class DayPart { MORNING, DAWN, AFTERNOON, NIGHT }

private data class DaySpec(val date: LocalDate, val isToday: Boolean, val ambiguousSameDay: Boolean, val range: IntRange)

private data class TimeSpec(
    val hour: Int,
    val minute: Int,
    val is24h: Boolean,
    val hasMarker: Boolean,
    val isMidnight: Boolean,
    val range: IntRange,
)

internal data class WhenParse(val result: WhenReader.When, val ranges: List<IntRange>)

// Trechos com palavras ou números de tempo que NÃO são horário marcado da corrida.
internal val MASK_PATTERNS = listOf(
    Regex("\\b(?:bom|boa|boas|bons)\\s+(?:dia|tarde|noite|madruga|madrugada)\\b"),
    Regex("\\bate\\s+(?:amanha|mais\\s+tarde|logo|depois)\\b"),
    Regex(
        "\\b(?:espera|esperar|aguarda|aguardar|fica|ficar)\\s+(?:uns?\\s+|umas?\\s+)?" +
            "(?:\\d+|meia|um|uma|dois|duas|tres|cinco|dez|quinze|vinte|trinta)\\s*(?:min(?:uto)?s?|m|h(?:ora)?s?)\\b",
    ),
    Regex("\\b(?:funciona\\w*|abre\\w*|abert\\w*|atend\\w*|trabalh\\w*)\\s+24\\s*(?:h|hs|hrs|horas?)\\b"),
    Regex("\\b24\\s*(?:h|hs|hrs|horas?)\\b(?=\\s*(?:por\\s+dia|aberto|abertos|funcionando))"),
    Regex(
        "\\b(?:segunda|terca|quarta|quinta|sexta)\\s+" +
            "(?:rua|casa|esquina|porta|entrada|vez|moto|corrida|quadra|travessa|etapa|opcao|parte)\\b",
    ),
    Regex("\\b(?:rua|av\\.?|avenida|travessa|tv\\.?|praca|alameda|bairro)\\s+(?:segunda|terca|quarta|quinta|sexta|sabado|domingo)\\b"),
    Regex(
        "\\b(?:rua|av\\.?|avenida|travessa|tv\\.?|praca|alameda)\\s+\\d{1,2}\\s+de\\s+" +
            "(?:janeiro|fevereiro|marco|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro)\\b",
    ),
    Regex("\\b\\d{4,5}\\s*-\\s*\\d{4}\\b|\\b\\d{8,11}\\b"),
    Regex("\\br\\$\\s*\\d+(?:[.,]\\d+)?\\b|\\b\\d+(?:[.,]\\d+)?\\s*(?:reais|real|conto|contos|pila|pilas)\\b"),
    Regex("\\btroco\\s+(?:pra|para|p/|de)\\s+\\d+(?:[.,]\\d+)?\\b"),
    Regex("\\b\\d+\\s*(?:motos?|mototaxis?|mototaxistas?|motoqueiros?|pessoas?|passageiros?|vezes)\\b"),
    Regex("\\b(?:casa|cs|ap|apt|apto|apartamento|bloco|bl|sala|sl|lote|lt|quadra|qd|andar|km|numero|num|n[º°]?)\\s*\\d+\\b"),
    Regex("\\bdeixar\\s+marcad[ao]\\b"),
)

internal val REL_HALF_HOUR = Regex("\\b(?:(?:pra|para)\\s+)?(?:daqui\\s+(?:a\\s+)?|em\\s+)meia\\s+hora\\b")
internal val REL_HOURS = Regex(
    "\\b(?:(?:pra|para)\\s+)?(?:daqui\\s+(?:a\\s+)?|em\\s+)(\\d+|uma|um|duas|dois|tres)\\s*" +
        "(?:h(\\d{2})(?:min|m)?\\b|(?:h|hs|hrs|horas?)\\b(?:\\s*(?:e\\s+(meia|\\d{1,2})|(\\d{2}))(?:\\s*min(?:uto)?s?)?\\b)?)",
)
internal val REL_MINUTES = Regex(
    "\\b(?:(?:pra|para)\\s+)?(?:daqui\\s+(?:a\\s+)?(\\d+)\\s*(?:min(?:uto)?s?|m)|em\\s+(\\d+)\\s*min(?:uto)?s?)\\b",
)
internal val REL_VAGUE = Regex("\\b(?:(?:pra|para)\\s+)?daqui\\s+(?:a\\s+pouco|uns\\s+minutos|alguns\\s+minutos)\\b")

internal val AMBIGUOUS_RANGE = Regex(
    "\\bentre\\s+(?:as\\s+)?\\d{1,2}(?:[:h]\\d{0,2})?\\s+e\\s+(?:as\\s+)?\\d{1,2}\\b" +
        "|\\b\\d{1,2}\\s*(?:h|hs|hrs|horas?|:00|:30)\\s*(?:ou|a|ate)\\s*(?:as\\s+)?\\d{1,2}\\b" +
        "|\\b\\d{1,2}\\s+ou\\s+\\d{1,2}\\s*(?:h|hs|hrs|horas?|(?:da|de)\\s+(?:manha|tarde|noite|madrugada))\\b" +
        // "Quinze pras oito": a hora não é oito.
        "|\\b(?:\\d{1,2}|cinco|dez|quinze|vinte|vinte\\s+e\\s+cinco)\\s+(?:min(?:uto)?s?\\s+)?(?:pras|(?:pra|para)\\s+as)\\s+(?:\\d{1,2}|[a-z]{3,6})\\b",
)

private val DAY_REGEX = Regex(
    "\\b(?:(?:pra|para|pro|na|no|de)\\s+)?(" +
        "depois\\s+de\\s+amanha" +
        "|amanha" +
        "|hoje" +
        "|(?:(?:proxima|proximo)\\s+)?(?:segunda|terca|quarta|quinta|sexta)(?:\\s*-\\s*feira|\\s+feira)?(?:\\s+que\\s+vem)?" +
        "|(?:(?:proxima|proximo)\\s+)?(?:sabado|domingo)(?:\\s+que\\s+vem)?" +
        ")\\b",
)

private val DAY_PART_REGEX = Regex("\\b(?:da|de|pela|a)\\s+(manha|madrugada|tarde|noite)\\b")

private val TIME_REGEX = Regex(
    "(?:\\b(?:pra|para)\\s+)?(?:\\bas\\s+)?" +
        "(?:" +
        "\\b(meio[- ]dia|meia[- ]noite)(?:\\s+e\\s+(meia|\\d{1,2}))?\\b" +
        "|\\b(\\d{1,2})[:$UNSURE_COLON](\\d{2})(?:\\s*(?:h|hs|hrs|horas?))?\\b" +
        "|\\b(\\d{1,2})\\s*(?:h(\\d{2})(?:min|m)?\\b|" +
        "(?:h|hs|hrs|horas?)\\b(?:\\s*(?:e\\s+(meia|\\d{1,2})|(\\d{2}))(?:\\s*min(?:uto)?s?)?\\b)?)" +
        "|\\b(\\d{1,2})\\s+e\\s+meia\\b" +
        "|\\b(\\d{1,2})\\s+(?:da|de|pela|a)\\s+(?:manha|madrugada|tarde|noite)\\b" +
        "|\\bas\\s+(\\d{1,2})\\b" +
        ")",
)

private val DAY_THEN_BARE_HOUR = Regex(
    "\\b(?:depois\\s+de\\s+amanha|amanha|hoje|(?:segunda|terca|quarta|quinta|sexta)(?:\\s*-\\s*feira|\\s+feira)?|sabado|domingo)" +
        "\\s+(?:pra\\s+|para\\s+)?(\\d{1,2})\\b",
)

private val VAGUE_SCHEDULE = Regex(
    "\\b(?:(?:quero|preciso|pode|gostaria\\s+de|vou)\\s+)?(?:marcar|agendar)\\b" +
        "|\\b(?:pra|para)\\s+(?:outra\\s+hora|mais\\s+tarde|depois|hoje)\\b" +
        "|\\bmais\\s+tarde\\b",
)

/** Hoje dito sem a palavra "hoje": o dia já marcado não vale. */
private val TODAY_IN_OTHER_WORDS = Regex("\\b(?:essa|esta|nessa|nesta)\\s+(?:manha|tarde|noite|madrugada)\\b|\\blogo\\s+(?:mais|depois)\\b|\\bja\\s+ja\\b|\\bdaqui\\s+(?:a\\s+)?pouco\\b|\\bainda\\s+(?:agora|essa|esta)\\b")

/** Pode ser o dia marcado, hoje ou outro. */
private val WHICH_DAY = Regex("\\bmais\\s+tarde\\b|\\b(?:outr[oa]|nesse|neste|esse|mesmo)\\s+dia\\b|\\bdia\\s+(?:seguinte|\\d{1,2})\\b|\\bno\\s+(?:mesmo|outro)\\b")

private val INFO_QUESTION = Regex("\\b(?:quanto|preco|valor|aberto|abertos|abre|abrem|fecha|fecham|funciona|funcionam|horario)\\b")

private val WORD_NUMBERS = mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3)

internal val WEEKDAYS = mapOf(
    "segunda" to DayOfWeek.MONDAY,
    "terca" to DayOfWeek.TUESDAY,
    "quarta" to DayOfWeek.WEDNESDAY,
    "quinta" to DayOfWeek.THURSDAY,
    "sexta" to DayOfWeek.FRIDAY,
    "sabado" to DayOfWeek.SATURDAY,
    "domingo" to DayOfWeek.SUNDAY,
)

object WhenReader {
    data class When(val at: Long?, val unclear: Boolean)

    /** null = não falou de hora marcada. Na dúvida ou se a hora hoje já passou, devolve `unclear = true`. */
    fun read(text: String, now: Long, zoneId: String, day: LocalDate? = null): When? = parse(text, now, zoneId, day)?.result

    /** [day]: o dia já marcado no pedido. "Às 18h" depois de "amanhã às 8h" é amanhã às 18h. */
    internal fun parse(text: String, now: Long, zoneId: String, day: LocalDate? = null): WhenParse? {
        if (text.isBlank()) return null
        val norm = normalizedText(text)
        var masked = norm.plain
        for (pattern in MASK_PATTERNS) {
            masked = pattern.replace(masked) { " ".repeat(it.value.length) }
        }
        val digits = hourDigits(masked)
        return parseMasked(digits.plain, now, zoneId, day)?.let { it.copy(ranges = it.ranges.map(digits::widen)) }
    }

    private fun parseMasked(masked: String, now: Long, zoneId: String, day: LocalDate?): WhenParse? {
        // Tempo relativo ("daqui 30 minutos", "daqui meia hora", "daqui 1 hora e meia").
        parseRelative(masked, now)?.let { return it }

        val zone = ZoneId.of(zoneId)
        val nowZoned = Instant.ofEpochMilli(now).atZone(zone)
        val today = nowZoned.toLocalDate()

        val days = parseDays(masked, today)
        val parts = parseDayParts(masked)
        val rangeMatch = AMBIGUOUS_RANGE.find(masked)
        val timeMatches = TIME_REGEX.findAll(masked).toList()

        if (rangeMatch != null) {
            return WhenParse(When(at = null, unclear = true), listOf(rangeMatch.range) + days.map { it.range })
        }
        if (days.size > 1) {
            return WhenParse(When(at = null, unclear = true), days.map { it.range })
        }
        if (timeMatches.size > 1) {
            return WhenParse(When(at = null, unclear = true), timeMatches.map { it.range } + days.map { it.range })
        }

        val daySpec = days.singleOrNull()
        val distinctParts = parts.map { it.first }.distinct()
        if (distinctParts.size > 1) {
            return WhenParse(When(at = null, unclear = true), parts.map { it.second } + days.map { it.range })
        }
        val dayPart = distinctParts.singleOrNull()

        val timeSpec = timeMatches.singleOrNull()?.let(::extractTimeSpec)
            ?: if (daySpec != null) extractDayBareHour(masked) else null

        val matchedRanges = buildList {
            daySpec?.let { add(it.range) }
            parts.forEach { add(it.second) }
            timeSpec?.let { add(it.range) }
        }

        if (timeSpec == null) {
            if (daySpec != null && !daySpec.isToday) {
                return WhenParse(When(at = null, unclear = true), matchedRanges)
            }
            if (daySpec != null && dayPart != null && !INFO_QUESTION.containsMatchIn(masked)) {
                return WhenParse(When(at = null, unclear = true), matchedRanges)
            }
            val vague = VAGUE_SCHEDULE.find(masked)
            if (vague != null && !INFO_QUESTION.containsMatchIn(masked)) {
                return WhenParse(When(at = null, unclear = true), matchedRanges + listOf(vague.range))
            }
            return null
        }

        if (timeSpec.hour !in 0..23 || timeSpec.minute !in 0..59) {
            return WhenParse(When(at = null, unclear = true), matchedRanges)
        }
        if (daySpec?.ambiguousSameDay == true) {
            return WhenParse(When(at = null, unclear = true), matchedRanges)
        }

        if (daySpec == null && day != null && WHICH_DAY.containsMatchIn(masked)) return WhenParse(When(at = null, unclear = true), matchedRanges)
        val target = daySpec ?: day?.takeUnless { TODAY_IN_OTHER_WORDS.containsMatchIn(masked) }?.let { DaySpec(it, isToday = it == today, ambiguousSameDay = false, range = IntRange.EMPTY) }
        val resolvedHour = resolveHour(timeSpec, dayPart, target)
            ?: return WhenParse(When(at = null, unclear = true), matchedRanges)

        val targetDate = when {
            timeSpec.isMidnight -> if (target == null) today.plusDays(1) else return WhenParse(When(at = null, unclear = true), matchedRanges)
            target != null -> target.date
            else -> today
        }

        val epoch = targetDate.atTime(resolvedHour, timeSpec.minute).atZone(zone).toInstant().toEpochMilli()
        if (epoch <= now) {
            return WhenParse(When(at = null, unclear = true), matchedRanges)
        }
        return WhenParse(When(at = epoch, unclear = false), matchedRanges)
    }

    private fun parseRelative(masked: String, now: Long): WhenParse? {
        REL_HALF_HOUR.find(masked)?.let { m ->
            return WhenParse(When(at = now + 30L * 60_000L, unclear = false), listOf(m.range))
        }
        REL_HOURS.find(masked)?.let { m ->
            val hours = parseSmallNumber(m.groupValues[1]) ?: return WhenParse(When(at = null, unclear = true), listOf(m.range))
            val extraMinText = m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[4] }
            val extraMin = when {
                extraMinText.isEmpty() -> 0
                extraMinText == "meia" -> 30
                else -> extraMinText.toIntOrNull() ?: return WhenParse(When(at = null, unclear = true), listOf(m.range))
            }
            val totalMinutes = hours * 60L + extraMin
            return if (totalMinutes in 1L..(24L * 60L) && extraMin in 0..59) {
                WhenParse(When(at = now + totalMinutes * 60_000L, unclear = false), listOf(m.range))
            } else {
                WhenParse(When(at = null, unclear = true), listOf(m.range))
            }
        }
        REL_MINUTES.find(masked)?.let { m ->
            val minutes = m.groupValues[1].ifEmpty { m.groupValues[2] }.toLongOrNull()
            return if (minutes != null && minutes in 1L..(24L * 60L)) {
                WhenParse(When(at = now + minutes * 60_000L, unclear = false), listOf(m.range))
            } else {
                WhenParse(When(at = null, unclear = true), listOf(m.range))
            }
        }
        REL_VAGUE.find(masked)?.let { m ->
            return WhenParse(When(at = null, unclear = true), listOf(m.range))
        }
        return null
    }

    private fun parseDays(masked: String, today: LocalDate): List<DaySpec> =
        DAY_REGEX.findAll(masked).map { match ->
            val core = collapseSpaces(match.groupValues[1])
            when {
                core == "depois de amanha" -> DaySpec(today.plusDays(2), isToday = false, ambiguousSameDay = false, range = match.range)
                core == "amanha" -> DaySpec(today.plusDays(1), isToday = false, ambiguousSameDay = false, range = match.range)
                core == "hoje" -> DaySpec(today, isToday = true, ambiguousSameDay = false, range = match.range)
                else -> {
                    val explicitNext = "que vem" in core || core.startsWith("proxima ") || core.startsWith("proximo ")
                    val dayWord = WEEKDAYS.keys.first { it in core }
                    val targetDow = WEEKDAYS.getValue(dayWord)
                    if (targetDow == today.dayOfWeek) {
                        DaySpec(today.plusDays(7), isToday = false, ambiguousSameDay = !explicitNext, range = match.range)
                    } else {
                        val delta = (targetDow.value - today.dayOfWeek.value + 7) % 7
                        DaySpec(today.plusDays(delta.toLong()), isToday = false, ambiguousSameDay = false, range = match.range)
                    }
                }
            }
        }.toList()

    private fun parseDayParts(masked: String): List<Pair<DayPart, IntRange>> =
        DAY_PART_REGEX.findAll(masked).map { match ->
            val part = when (match.groupValues[1]) {
                "manha" -> DayPart.MORNING
                "madrugada" -> DayPart.DAWN
                "tarde" -> DayPart.AFTERNOON
                else -> DayPart.NIGHT
            }
            part to match.range
        }.toList()

    private fun extractTimeSpec(match: MatchResult): TimeSpec {
        val g = match.groupValues
        return when {
            g[1].isNotEmpty() -> {
                val isMidnight = g[1].startsWith("meia")
                val min = parseMinuteToken(g[2])
                TimeSpec(
                    hour = if (isMidnight) 0 else 12,
                    minute = min,
                    is24h = true,
                    hasMarker = true,
                    isMidnight = isMidnight,
                    range = match.range,
                )
            }
            g[3].isNotEmpty() -> {
                val hour = g[3].toIntOrNull() ?: -1
                val min = g[4].toIntOrNull() ?: -1
                val leadingZero = g[3].length == 2 && g[3][0] == '0'
                TimeSpec(
                    hour = hour,
                    minute = min,
                    is24h = hour == 0 || hour >= 12 || leadingZero,
                    hasMarker = UNSURE_COLON !in match.value,
                    isMidnight = false,
                    range = match.range,
                )
            }
            g[5].isNotEmpty() -> {
                val hour = g[5].toIntOrNull() ?: -1
                val minText = g[6].ifEmpty { g[7] }.ifEmpty { g[8] }
                val min = parseMinuteToken(minText)
                val leadingZero = g[5].length == 2 && g[5][0] == '0'
                TimeSpec(
                    hour = hour,
                    minute = min,
                    is24h = hour == 0 || hour >= 12 || leadingZero,
                    hasMarker = true,
                    isMidnight = false,
                    range = match.range,
                )
            }
            g[9].isNotEmpty() -> {
                val hour = g[9].toIntOrNull() ?: -1
                TimeSpec(hour = hour, minute = 30, is24h = hour == 0 || hour >= 12, hasMarker = false, isMidnight = false, range = match.range)
            }
            g[10].isNotEmpty() -> {
                val hour = g[10].toIntOrNull() ?: -1
                TimeSpec(hour = hour, minute = 0, is24h = hour == 0 || hour >= 12, hasMarker = false, isMidnight = false, range = match.range)
            }
            else -> {
                val hour = g[11].toIntOrNull() ?: -1
                TimeSpec(hour = hour, minute = 0, is24h = hour == 0 || hour >= 12, hasMarker = false, isMidnight = false, range = match.range)
            }
        }
    }

    private fun extractDayBareHour(masked: String): TimeSpec? {
        val match = DAY_THEN_BARE_HOUR.find(masked) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        return TimeSpec(
            hour = hour,
            minute = 0,
            is24h = hour == 0 || hour >= 12,
            hasMarker = false,
            isMidnight = false,
            range = match.range,
        )
    }

    private fun parseMinuteToken(token: String): Int = when {
        token.isEmpty() -> 0
        token == "meia" -> 30
        else -> token.toIntOrNull() ?: -1
    }

    private fun parseSmallNumber(token: String): Int? = token.toIntOrNull() ?: WORD_NUMBERS[token]

    private fun resolveHour(time: TimeSpec, part: DayPart?, day: DaySpec?): Int? {
        if (time.isMidnight) return if (part == null || part == DayPart.NIGHT || part == DayPart.DAWN) 0 else null
        return when (part) {
            DayPart.MORNING -> if (time.hour in 1..11) time.hour else null
            DayPart.DAWN -> if (time.hour in 0..5) time.hour else null
            DayPart.AFTERNOON -> when (time.hour) {
                in 1..7 -> time.hour + 12
                in 12..18 -> time.hour
                else -> null
            }
            DayPart.NIGHT -> when (time.hour) {
                in 6..11 -> time.hour + 12
                in 18..23 -> time.hour
                else -> null
            }
            null -> when {
                time.is24h -> time.hour
                // "sexta 8h" ou "amanhã 7h" com marcador de hora em dia futuro: 06h..11h da manhã.
                day != null && !day.isToday && time.hasMarker && time.hour in 6..11 -> time.hour
                else -> null
            }
        }
    }
}
