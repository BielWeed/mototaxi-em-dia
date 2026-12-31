package com.mototaxiemdia.core

import java.net.URLEncoder
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
private val MARKS_REGEX = Regex("\\p{Mn}+")

/**
 * Mensagens prontas abertas no WhatsApp pela secretária e formatação de valores e horários.
 * Nunca usa artigo antes de nome de pessoa e nunca afirma "avisado", "a caminho" ou "chegando".
 */
object TalkTexts {
    fun driverMessage(ride: Ride, driverName: String, settings: BaseSettings): String = buildList {
        val header = if (driverName.isNotBlank()) {
            "🏍️ *${driverName.trim()}, corrida ${ride.number}*"
        } else {
            "🏍️ *Corrida ${ride.number}*"
        }
        add(header)
        ride.scheduledAt?.let { at ->
            val zdt = Instant.ofEpochMilli(at).atZone(safeZone(settings.zoneId))
            add("📅 Hora marcada: ${DATE_FMT.format(zdt)} às ${TIME_FMT.format(zdt)}")
        }
        if (ride.kind == RideKind.PARCEL) {
            if (ride.parcelWhat.isNotBlank()) add("📦 Encomenda: ${ride.parcelWhat}")
            add("📍 Pegar em: ${ride.pickup}")
            add("🏁 Entregar em: ${ride.dropoff}")
            if (ride.parcelReceiver.isNotBlank()) add("👤 Quem recebe: ${ride.parcelReceiver}")
            if (ride.passengerName.isNotBlank()) add("🙋 Quem manda: ${ride.passengerName}")
        } else {
            add("📍 Buscar em: ${ride.pickup}")
            add("🏁 Levar para: ${ride.dropoff}")
            if (ride.passengerName.isNotBlank()) add("👤 Quem vai: ${ride.passengerName}")
        }
        if (ride.passengerPhone.isNotBlank()) add("📱 ${ride.passengerPhone}")
        add(driverPriceLine(ride, settings))
        ride.changeForCents?.let { add("💵 Troco para: ${money(it)}") }
        if (ride.note.isNotBlank()) add("📝 Obs.: ${ride.note}")
        // Sem a cidade o mapa abriria a mesma rua em outro lugar do Brasil.
        if (ride.pickup.isNotBlank() && settings.city.isNotBlank()) {
            val query = URLEncoder.encode("${ride.pickup}, ${settings.city.trim()}", Charsets.UTF_8)
            add("🗺️ Mapa: https://maps.google.com/?q=$query")
        }
    }.joinToString("\n")

    fun passengerMessage(ride: Ride, driverName: String, settings: BaseSettings): String = buildList {
        val passenger = ride.passengerName.trim()
        val driver = driverName.trim()
        val action = if (ride.kind == RideKind.PARCEL) "buscar sua encomenda" else "te buscar"
        val headline = if (passenger.isNotBlank()) {
            "🏍️ *$passenger, a base chamou $driver para $action!*"
        } else {
            "🏍️ *A base chamou $driver para $action!*"
        }
        add(headline)
        add("📍 ${ride.pickup}")
        add(passengerPriceLine(ride, settings))
    }.joinToString("\n")

    fun correctionMessage(ride: Ride, settings: BaseSettings): String {
        val who = ride.passengerName.trim().takeIf { it.isNotEmpty() }?.let { "$it, " }.orEmpty()
        val told = ride.toldDriverName?.trim()?.takeIf { it.isNotEmpty() }
        return when (ride.status) {
            RideStatus.CANCELLED -> if (told != null) {
                "⚠️ *${who}sobre a corrida ${ride.number}:* $told não vai mais, a corrida foi cancelada. " +
                    "Qualquer dúvida, fale com a gente por aqui."
            } else {
                "⚠️ *${who}sobre a corrida ${ride.number}:* a corrida foi cancelada. " +
                    "Qualquer dúvida, fale com a gente por aqui."
            }

            RideStatus.WAITING -> if (told != null) {
                "⚠️ *${who}correção sobre a corrida ${ride.number}:* $told não pôde ir. " +
                    "Estamos chamando outro motoqueiro para você."
            } else {
                "⚠️ *${who}correção sobre a corrida ${ride.number}:* estamos chamando outro motoqueiro para você."
            }

            RideStatus.ON_ROAD -> if (told != null) {
                "⚠️ *${who}correção sobre a corrida ${ride.number}:* trocamos o motoqueiro. " +
                    "Não vai mais $told, já chamamos outro para te buscar em ${ride.pickup}."
            } else {
                "⚠️ *${who}correção sobre a corrida ${ride.number}:* trocamos o motoqueiro " +
                    "para te buscar em ${ride.pickup}."
            }

            RideStatus.QUOTE, RideStatus.SCHEDULED, RideStatus.DONE -> {
                val base = settings.name.trim().ifEmpty { "a base" }
                "⚠️ *${who}correção sobre a corrida ${ride.number}:* houve uma mudança no seu pedido em $base. " +
                    "Fale com a atendente por aqui."
            }
        }
    }

    /** Formata centavos em reais brasileiros ("R$ 10,00") sem depender do Locale da JVM. */
    fun money(cents: Long): String {
        val negative = cents < 0L
        val reais = if (negative) -(cents / 100L) else cents / 100L
        val centavos = if (negative) -(cents % 100L) else cents % 100L
        val prefix = if (negative) "-R$ " else "R$ "
        return "$prefix${formatThousands(reais)},${centavos.toString().padStart(2, '0')}"
    }

    private fun driverPriceLine(ride: Ride, settings: BaseSettings): String {
        val cents = ride.priceCents ?: return "💰 Receber: valor a combinar"
        val formatted = money(cents)
        if (ride.kind == RideKind.PARCEL && ride.parcelPayer != null) {
            val payer = when (ride.parcelPayer) {
                ParcelPayer.SENDER -> "quem manda paga"
                ParcelPayer.RECEIVER -> "quem recebe paga"
            }
            return "💰 Receber: $formatted ($payer)"
        }
        val pay = paymentMethodsLabel(settings)
        return if (pay.isNotEmpty()) "💰 Receber: $formatted ($pay)" else "💰 Receber: $formatted"
    }

    private fun passengerPriceLine(ride: Ride, settings: BaseSettings): String {
        val cents = ride.priceCents ?: return "💰 Valor a combinar"
        val formatted = money(cents)
        if (ride.kind == RideKind.PARCEL && ride.parcelPayer != null) {
            val payer = when (ride.parcelPayer) {
                ParcelPayer.SENDER -> "pago por quem manda"
                ParcelPayer.RECEIVER -> "pago por quem recebe"
            }
            return "💰 $formatted, $payer"
        }
        val pay = paymentPhrase(settings)
        return if (pay.isNotEmpty()) "💰 $formatted, $pay" else "💰 $formatted"
    }

    private fun formatThousands(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val out = StringBuilder(digits.length + digits.length / 3)
        val firstGroup = digits.length % 3
        for (i in digits.indices) {
            if (i > 0 && (i - firstGroup) % 3 == 0) out.append('.')
            out.append(digits[i])
        }
        return out.toString()
    }
}

internal fun safeZone(zoneId: String): ZoneId =
    runCatching { ZoneId.of(zoneId) }.getOrElse { ZoneId.of("America/Sao_Paulo") }

internal fun paymentMethodsLabel(settings: BaseSettings): String = when {
    settings.acceptsCash && settings.acceptsPix -> "dinheiro ou Pix"
    settings.acceptsCash -> "dinheiro"
    settings.acceptsPix -> "Pix"
    else -> ""
}

internal fun paymentPhrase(settings: BaseSettings): String = when {
    settings.acceptsCash && settings.acceptsPix -> "em dinheiro ou Pix"
    settings.acceptsCash -> "em dinheiro"
    settings.acceptsPix -> "no Pix"
    else -> ""
}

/** Troco sem casas decimais quando o valor é inteiro ("R$ 50"), como na fala do dia a dia. */
internal fun formatChangeMoney(cents: Long): String =
    if (cents >= 0L && cents % 100L == 0L) "R$ ${cents / 100L}" else TalkTexts.money(cents)

internal fun formatTime(at: Long, zoneId: String): String =
    TIME_FMT.format(Instant.ofEpochMilli(at).atZone(safeZone(zoneId)))

internal fun formatMinuteShort(minuteOfDay: Int): String {
    val h = (minuteOfDay / 60).coerceIn(0, 23)
    val m = (minuteOfDay % 60).coerceIn(0, 59)
    return if (m == 0) "${h}h" else "${h}h${m.toString().padStart(2, '0')}"
}

internal fun greetingForTime(now: Long, zoneId: String): Pair<String, String> {
    val hour = Instant.ofEpochMilli(now).atZone(safeZone(zoneId)).hour
    return when (hour) {
        in 5..11 -> "☀️" to "Bom dia"
        in 12..17 -> "☀️" to "Boa tarde"
        else -> "🌙" to "Boa noite"
    }
}

internal fun dayOfWeekShort(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "segunda"
    DayOfWeek.TUESDAY -> "terça"
    DayOfWeek.WEDNESDAY -> "quarta"
    DayOfWeek.THURSDAY -> "quinta"
    DayOfWeek.FRIDAY -> "sexta"
    DayOfWeek.SATURDAY -> "sábado"
    DayOfWeek.SUNDAY -> "domingo"
}

/** Ex.: "Amanhã, quinta, às 07:00" ou "Hoje, às 17:30". */
internal fun formatScheduled(at: Long, now: Long, zoneId: String): String {
    val lower = formatScheduledLower(at, now, zoneId)
    return lower.replaceFirstChar { it.uppercase(Locale.ROOT) }
}

/** Ex.: "amanhã, quinta, às 07:00" ou "hoje, às 17:30". */
internal fun formatScheduledLower(at: Long, now: Long, zoneId: String): String {
    val zone = safeZone(zoneId)
    val target = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date = target.toLocalDate()
    val time = TIME_FMT.format(target)
    return when {
        date == today -> "hoje, às $time"
        date == today.plusDays(1) -> "amanhã, ${dayOfWeekShort(date.dayOfWeek)}, às $time"
        !date.isBefore(today) && date.isBefore(today.plusDays(7)) -> "${dayOfWeekShort(date.dayOfWeek)}, às $time"
        else -> "${DATE_FMT.format(target)}, às $time"
    }
}

/** Forma curta usada na confirmação de cancelamento: "amanhã, às 07:00". */
internal fun formatScheduledCancel(at: Long, now: Long, zoneId: String): String {
    val zone = safeZone(zoneId)
    val target = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date = target.toLocalDate()
    val time = TIME_FMT.format(target)
    return when {
        date == today -> "hoje, às $time"
        date == today.plusDays(1) -> "amanhã, às $time"
        !date.isBefore(today) && date.isBefore(today.plusDays(7)) -> "${dayOfWeekShort(date.dayOfWeek)}, às $time"
        else -> "${DATE_FMT.format(target)}, às $time"
    }
}

internal fun formatOpeningLabel(openAt: Long, now: Long, zoneId: String): Pair<String, String> {
    val zone = safeZone(zoneId)
    val target: ZonedDateTime = Instant.ofEpochMilli(openAt).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date = target.toLocalDate()
    val time = TIME_FMT.format(target)
    val line = when {
        date == today -> "Abrimos às $time."
        date == today.plusDays(1) -> "Abrimos amanhã às $time."
        !date.isBefore(today) && date.isBefore(today.plusDays(7)) -> "Abrimos ${dayOfWeekShort(date.dayOfWeek)} às $time."
        else -> "Abrimos em ${DATE_FMT.format(target)} às $time."
    }
    val afterOption = if (date == today || date == today.plusDays(1)) {
        "depois das $time"
    } else {
        "depois da abertura"
    }
    return line to afterOption
}

private val MASCULINE_PLACES = setOf(
    "centro", "hospital", "terminal", "aeroporto", "mercado", "posto", "banco", "parque", "shopping", "clube", "estadio", "forum",
)
private val FEMININE_PLACES = setOf(
    "rodoviaria", "praca", "estacao", "igreja", "escola", "faculdade", "prefeitura", "feira", "vila", "clinica", "farmacia", "padaria",
)

private fun firstPlaceWord(name: String): String {
    val plain = MARKS_REGEX.replace(Normalizer.normalize(name.trim(), Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    return plain.split(' ').firstOrNull().orEmpty()
}

internal fun fromPlacePhrase(name: String): String = when (firstPlaceWord(name)) {
    in MASCULINE_PLACES -> "Do $name"
    in FEMININE_PLACES -> "Da $name"
    else -> "De $name"
}

internal fun inPlacePhrase(name: String): String = when (firstPlaceWord(name)) {
    in MASCULINE_PLACES -> "no $name"
    in FEMININE_PLACES -> "na $name"
    else -> "em $name"
}

internal fun onlyOneWayLabel(dropoff: String): String {
    val clean = dropoff.trim()
    if (clean.isEmpty()) return "Só a ida"
    val first = firstPlaceWord(clean)
    val singleWord = ' ' !in clean
    return when {
        singleWord && first in MASCULINE_PLACES -> "Só a ida ao ${clean.lowercase(Locale.ROOT)}"
        singleWord && first in FEMININE_PLACES -> "Só a ida à ${clean.lowercase(Locale.ROOT)}"
        else -> "Só a ida para $clean"
    }
}

internal fun formatRideNumbers(numbers: List<Int>): String = when (numbers.size) {
    0 -> "Corrida"
    1 -> "Corrida ${numbers.first()}"
    else -> "Corridas ${numbers.dropLast(1).joinToString(", ")} e ${numbers.last()}"
}
