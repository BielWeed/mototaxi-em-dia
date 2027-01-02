package com.mototaxiemdia.core

/*
 * "Às vinte horas" e "quarta 14 e 30" viram "20" e "14:30" antes da leitura da data. O texto fica do mesmo tamanho, para as posições
 * continuarem valendo, e só muda com contexto de hora: "as duas motos", "troco pra vinte" e "rua sete" ficam como estão.
 */

/**
 * [spans]: onde havia hora por extenso. Quem acha a hora em [plain] precisa de [widen] para pegar a palavra inteira.
 * [doubts]: o que pode ser hora ou parte do endereço ("15 e 30 rua b", "pizzaria das seis da tarde"). Não é lido como hora: fica na dúvida.
 */
internal class HourDigits(val plain: String, private val spans: List<IntRange>, val doubts: List<IntRange> = emptyList()) {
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

private const val STREET = "(?:rua|r|avenida|av|travessa|tv|alameda|praca)\\b\\.?"

/** "15 e 30 rua b", sem mais nada que diga que é hora, pode ser número de casa. */
private val STREET_NEXT = Regex("^[\\s,]*$STREET")

/** Daqui em diante já não é o nome da rua: "rua b, 2 pessoas" e "rua b troco pra 50" não têm número. */
private const val NOT_STREET_NAME = "(?:n|numero|casa|troco|pra|para|pro|com|somos|sao|e|vai|vou|tem|as|na|no|paga|pago|pix)\\b"

/** "18 e 30 av brasil 20": a rua já tem o número dela, e o de antes só pode ser a hora. "Rua 7" e "rua 15 de novembro" ainda não têm. */
private val NUMBERED_STREET_NEXT = Regex(
    "^[\\s,]*$STREET\\s+(?!$NOT_STREET_NAME)[a-z]+(?:\\s+(?!$NOT_STREET_NAME)[a-z]+){0,4}[\\s,]\\s*(?:(?:n|numero|casa)\\.?\\s*)?\\d{1,5}\\b" +
        "(?!\\s*(?:[:/]|(?:de|e|da|h|hs|hrs|horas?|motos?|corridas?|pessoas?|passageir[oa]s?|reais|real|contos?|min|minutos?|anos|vezes|x)\\b))",
)

private val SPELLED = SPELLED_HOURS.keys.joinToString("|")
private const val PART = "da\\s+(?:manha|tarde|noite|madrugada)\\b"
private const val SHOP = "bar|boteco|lanchonete|padaria|pizzaria|restaurante|boate|loja|mercado|mercadinho|supermercado|mercearia|farmacia|drogaria|escola"
private const val VENUE = "$SHOP|feira|sorveteria|acougue|sacolao|creche|colegio|posto|hotel|motel|salao|barbearia|igreja|clube|academia"

/** "Pizzaria das seis da tarde", "feira das 18h": com "das", a hora é do lugar. Só "das seis" vale se a frase para ali. */
private val VENUE_OF_HOUR = Regex(
    "\\b(?:$VENUE)\\s+(das\\s+(?:$SPELLED|\\d{1,2}(?:[:h]\\d{2})?)(?:\\s+e\\s+(?:meia|quinze|trinta|[0-5]\\d))?" +
        "(?:\\s*(?:h|hs|hrs|horas?)\\b(?:\\s+$PART)?|\\s+$PART|(?=\\s*(?:$|[,.;!?-]))))",
)

/** "Mercadinho dezoito horas": pode ser o nome ou a hora de ir. */
private val SHOP_AND_HOUR = Regex("\\b(?:$SHOP)\\s+((?:$SPELLED)(?:\\s+e\\s+(?:meia|quinze|trinta))?\\s+(?:h|hs|hrs|horas?)\\b(?:\\s+$PART)?)")

/** "Av brasil 20, 18 e 30", "sou a Dalva, 17 e 15": ninguém disse que é hora, mas parece. */
private val LOOSE_CLOCK = Regex("\\b([01]?\\d|2[0-3])\\s+e\\s+[0-5][05]\\b(?!\\s+de\\s)")
private val NOT_CLOCK_BEFORE = Regex("\\b(?:entre|casas|numeros|lotes|quadras|ruas|salas?|andar|andares|box|boxes|galpao|sl|apartamentos?|aptos?|blocos?|lojas?|portao|portoes|portaria|torres?|guarita|esquina\\s+(?:da|das|do|com)|de|r\\$)\\s+$")

/** "Paguei 7 e 50", "deu 12 e 50": é dinheiro. */
private val MONEY_BEFORE = Regex("\\b(?:pag\\w+|deu|dava|cust\\w+|cobr\\w+|valor|preco|fica|ficou|ficava|troco|nota|uns|sai|saiu|foi|tenho)(?:\\s+(?:so|uns|com|a|foi|era|e|pra|para|de|em|r\\$|me|ja|tipo|quase|por|ontem)){0,3}\\s+$")
private val MONEY_NEXT = Regex("^\\s*(?:no|em|de|na)\\s+(?:pix|dinheiro|troco|corrida)\\b")

/** "Rua das flores 10 e 20": colado no nome da rua são dois números de casa, a não ser que termine como hora. */
private val STREET_NUMBER_BEFORE = Regex("\\b$STREET\\s+[a-z]+(?:\\s+[a-z]+){0,4}\\s+$")
private val USUAL_MINUTE = setOf("15", "30", "45")

internal fun hourDigits(source: String): HourDigits {
    val doubts = mutableListOf<IntRange>()
    // O nome fica escrito no endereço; só a leitura da hora não o vê.
    val plain = listOf(VENUE_OF_HOUR, SHOP_AND_HOUR).fold(source) { text, pattern ->
        pattern.replace(text) { m ->
            doubts += m.range
            val hour = m.groups[1]!!.value
            m.value.dropLast(hour.length) + " ".repeat(hour.length)
        }
    }
    val spans = mutableListOf<IntRange>()
    val out = HOUR_AND_MINUTE.replace(plain) { m ->
        val (hour, minute) = m.destructured
        val before = plain.substring(0, m.range.first)
        val after = plain.substring(m.range.last + 1)
        if (!isHour(hour, minute, before, after)) {
            if (maybeHour(m.value, hour, minute, before, after)) doubts += m.range
            return@replace m.value
        }
        spans += m.range
        clockOf(hour, minute).padEnd(m.value.length)
    }
    return HourDigits(out, spans, doubts)
}

/** Tem cara de hora, e não dá para saber: a corrida não pode sair para agora com valor como se nada tivesse sido dito. */
private fun maybeHour(said: String, hour: String, minute: String, before: String, after: String): Boolean {
    if (minute.isEmpty() || NOT_HOUR_BEFORE.containsMatchIn(before) || NOT_CLOCK_BEFORE.containsMatchIn(before) || THING_NEXT.containsMatchIn(after)) return false
    if (MONEY_BEFORE.containsMatchIn(before) || MONEY_NEXT.containsMatchIn(after)) return false
    if (minute !in USUAL_MINUTE && hour[0].isDigit() && STREET_NUMBER_BEFORE.containsMatchIn(before)) return false
    if (hour[0].isDigit()) return LOOSE_CLOCK.matches(said) && !Regex("^\\s+de\\s").containsMatchIn(after)
    return SPELLED_HOURS.getOrDefault(hour, 24) >= 13 && LEADS_TO_HOUR.containsMatchIn(before) && STREET_NEXT.containsMatchIn(after)
}

private fun isHour(hour: String, minute: String, before: String, after: String): Boolean {
    if (hour[0].isDigit() && minute.isEmpty()) return false
    if (NOT_HOUR_BEFORE.containsMatchIn(before) || THING_NEXT.containsMatchIn(after)) return false
    if (minute.isNotEmpty() && LEADS_TO_HOUR.containsMatchIn(before)) {
        if (NUMBERED_STREET_NEXT.containsMatchIn(after)) return true
        if ((hour.toIntOrNull() ?: 24) >= 13 && !STREET_NEXT.containsMatchIn(after)) return true
    }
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
