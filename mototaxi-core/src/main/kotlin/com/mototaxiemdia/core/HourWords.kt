package com.mototaxiemdia.core

/*
 * "Às vinte horas" e "quarta 14 e 30" viram "20" e "14:30" antes da leitura da data. O texto fica do mesmo tamanho, para as posições
 * continuarem valendo, e só muda com contexto de hora: "as duas motos", "troco pra vinte" e "rua sete" ficam como estão.
 */

/** [spans]: onde havia hora por extenso. Quem acha a hora em [plain] precisa de [widen] para pegar a palavra inteira. */
internal class HourDigits(val plain: String, private val spans: List<IntRange>) {
    fun widen(range: IntRange): IntRange =
        spans.filter { it.first <= range.last && range.first <= it.last }.fold(range) { r, s -> IntRange(minOf(r.first, s.first), maxOf(r.last, s.last)) }
}

private val SPELLED_HOURS = listOf(
    "uma", "duas", "tres", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze",
    "treze", "quatorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove", "vinte",
).withIndex().associate { it.value to it.index + 1 } + ("catorze" to 14)
private val AFTER_TWENTY = mapOf("uma" to 21, "um" to 21, "duas" to 22, "dois" to 22, "tres" to 23)
private val SPELLED_MINUTES = mapOf("cinco" to 5, "dez" to 10, "quinze" to 15, "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50)

private val HOUR_AND_MINUTE = Regex(
    "\\b(vinte\\s+e\\s+(?:uma|um|duas|dois|tres)|${SPELLED_HOURS.keys.joinToString("|")}|\\d{1,2})\\b" +
        "(?:\\s+e\\s+((?:vinte|trinta|quarenta|cinquenta)\\s+e\\s+cinco|${SPELLED_MINUTES.keys.joinToString("|")}|[0-5]\\d)\\b)?",
)
private const val DAY_WORDS = "amanha|hoje|(?:segunda|terca|quarta|quinta|sexta|sabado|domingo)(?:\\s*-?\\s*feira)?"
private val AFTER_AS = Regex("\\b(?:as|pras|umas|pelas)\\s+$")
private val AFTER_DAY = Regex("\\b(?:$DAY_WORDS)\\s*,?\\s*(?:(?:pra|para)\\s+)?(?:as\\s+)?$")
private val NOT_HOUR_BEFORE = Regex(
    "(?:\\b(?:rua|r|av|avenida|travessa|praca|alameda|quadra|casa|numero|n|lote|bloco|dia|apto|ap|bar|boteco|lanchonete|padaria|pizzaria|restaurante|boate|loja|mercado|escola)\\.?|\\b(?:demora|dura|ha|faz|por|leva|levou|espera|esperar)(?:\\s+umas?)?)\\s+$",
)
private val HOURS_NEXT = Regex("^\\s*(?:h|hs|hr|hrs|horas?)\\b")
private val HALF_NEXT = Regex("^\\s+e\\s+meia\\b")
private val PART_OF_DAY_NEXT = Regex("^\\s+da\\s+(?:manha|tarde|noite|madrugada)\\b")
private val LOOSE_PART_NEXT = Regex("^\\s+(?:de|pela|a)\\s+(?:manha|tarde|noite|madrugada)\\b")
private val THING_NEXT = Regex("^\\s*(?:motos?|mototaxis?|motoqueiros?|corridas?|viagens?|encomendas?|pessoas?|passageiros?|meninas?|meninos?|criancas?|reais|real|contos?|anos|km|quadras?|casas?|vezes|dias?|semanas?|minutos?|min|(?:ta|e|eh|esta)\\s+(?:muito\\s+)?car[oa])\\b|^\\s*[/º°]")

private fun minuteOf(said: String): Int = said.toIntOrNull() ?: said.split(Regex("\\s+e\\s+")).sumOf { SPELLED_MINUTES.getValue(it) }

/** "Seis e quinze" não diz se é de manhã ou de noite, como "às 6": os dois-pontos diferentes deixam a leitura na dúvida. */
internal const val UNSURE_COLON = '¨'

/** "Vinte e cinco" não é hora: fica 25, que a leitura recusa, e vira dúvida. */
private fun clockOf(hour: String, minute: String): String {
    val twenty = Regex("^vinte\\s+e\\s+(.+)$").find(hour)?.let { AFTER_TWENTY.getValue(it.groupValues[1]) }
    if (hour == "vinte" && minute == "cinco") return "25"
    val h = twenty ?: hour.toIntOrNull() ?: SPELLED_HOURS.getValue(hour)
    return if (minute.isEmpty()) "$h" else "$h${if (h < 12) UNSURE_COLON else ':'}${minuteOf(minute).toString().padStart(2, '0')}"
}

/** "Dezenove e trinta" abrindo a mensagem, "moto 18 e 50", "passa 14 e 45": o minuto já diz que é hora. */
private val LEADS_TO_HOUR = Regex("(?:^|\\b(?:moto|passa|passar|busca|buscar|pra|para|volta\\s+d[ae]s?|la\\s+pelas|hora|horas|horario))\\W*$")

/** "15 e 30 rua b", sem mais nada que diga que é hora, pode ser número de casa. */
private val STREET_NEXT = Regex("^\\s*(?:rua|avenida|av)\\b")

internal fun hourDigits(plain: String): HourDigits {
    val spans = mutableListOf<IntRange>()
    val out = HOUR_AND_MINUTE.replace(plain) { m ->
        val (hour, minute) = m.destructured
        val before = plain.substring(0, m.range.first)
        val after = plain.substring(m.range.last + 1)
        if (!isHour(hour, minute, before, after)) return@replace m.value
        spans += m.range
        clockOf(hour, minute).padEnd(m.value.length)
    }
    return HourDigits(out, spans)
}

private fun isHour(hour: String, minute: String, before: String, after: String): Boolean {
    if (hour[0].isDigit() && minute.isEmpty()) return false
    if (NOT_HOUR_BEFORE.containsMatchIn(before) || THING_NEXT.containsMatchIn(after)) return false
    if (minute.isNotEmpty() && (hour.toIntOrNull() ?: 24) >= 13 && LEADS_TO_HOUR.containsMatchIn(before) && !STREET_NEXT.containsMatchIn(after)) return true
    val day = AFTER_DAY.containsMatchIn(before)
    val article = AFTER_AS.containsMatchIn(before)
    if (hour[0].isDigit()) return day || article || PART_OF_DAY_NEXT.containsMatchIn(after)
    val hours = HOURS_NEXT.containsMatchIn(after)
    val loose = LOOSE_PART_NEXT.containsMatchIn(after)
    if (PART_OF_DAY_NEXT.containsMatchIn(after)) return true
    // "As duas", "amanhã uma" e "uma de manhã" falam de gente ou de moto: uma, duas e três pedem mais do que isso.
    if (hour == "uma" || hour == "duas" || hour == "tres") {
        return (day || article) && (hours || loose || minute.isNotEmpty() || HALF_NEXT.containsMatchIn(after) || (day && article)) || (hours && hour != "uma")
    }
    return hours || loose || day || article
}
