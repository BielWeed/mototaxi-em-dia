package com.mototaxiemdia.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * A conferência do dia e da hora. Em cada mensagem compara o que a pessoa ESCREVEU com a data GRAVADA; se não bate, marca o pedido.
 * Nunca responde nem muda o caminho da conversa: o resumo sai sem valor, com a dúvida à mostra, e a corrida vai para a atendente sem data.
 */

private const val OPEN_WHEN = "0|#quando|"
private const val LONGEST_PHRASE = 120
private const val MARK = '§'

private enum class Said { DAY, TODAY, NOW, TIME, PART, RELATIVE, WEAK }

/** Uma coisa dita sobre quando é, e se a data gravada a cobre. */
private class Claim(val said: Said, val range: IntRange, val fits: (ZonedDateTime) -> Boolean)

/** [never]: negação, dúvida ou hora de chegada. Nenhuma data gravada cobre. */
private class Claims(val all: List<Claim>, val never: Boolean, val phrase: String)

private const val WORD_HOUR = "tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze"
private const val HOUR = "(\\d{1,2}|uma|duas|$WORD_HOUR)"
private const val MINUTE = "(meia|quinze|vinte|trinta|quarenta|\\d{1,2})"
private const val THINGS = "(?!\\s*(?:motos?|mototaxis?|motoqueiros?|pessoas?|passageiros?|meninas?|meninos?|reais|real|anos|km|quadras?|casas?|vezes|dias?|semanas?)\\b|[/º°])"
private val HOUR_WORDS = listOf("uma", "duas", "tres", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze").withIndex().associate { it.value to it.index + 1 }
private val MINUTE_WORDS = mapOf("" to 0, "meia" to 30, "quinze" to 15, "vinte" to 20, "trinta" to 30, "quarenta" to 40)
private const val MONTHS = "janeiro|fevereiro|marco|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro"

/** Palavra de tempo que não fala da corrida, além das que o leitor de datas já ignora. */
private val NOT_TIME = listOf(
    Regex("\\b(?:rua|av\\.?|avenida|travessa|tv\\.?|praca|alameda|bairro|vila|jardim|escola|colegio)\\s+(?:[a-z]+\\s+)?\\d{1,2}\\s+de\\s+(?:$MONTHS)\\b"),
    Regex("\\b(?:seu|dona|sr\\.?|sra\\.?)\\s+(?:domingo|sabado|natal)s?\\b"),
    Regex("\\bsegunda\\s+(?:via|feita|mao|opcao|pessoa|entrada|portaria|rotatoria)\\b"),
    Regex("\\b(?:quarta|quinta|sexta|terca)\\s+(?:divisao|linha|secao|etapa|entrada|avenida|lebrao)\\b"),
    Regex("\\bquinta\\s+d[aeo]s?\\s+(?!manha|tarde|noite|madrugada|semana)"),
    Regex("\\b(?:todo|toda|todos|todas)\\s+(?:os?\\s+|as?\\s+)?(?:dias?|noites?|manhas?|tardes?)\\b"),
    Regex("\\b(?:bom|boa|otim[oa]|feliz|excelente)\\s+(?:domingo|sabado|segunda|terca|quarta|quinta|sexta|fim\\s+de\\s+semana|final\\s+de\\s+semana|feriado)\\b"),
    Regex("\\b(?:rua|bar|boteco|lanchonete|padaria|farmacia|motel|boate|baile|feira|turma|bolo|cafe|lanche|escola|creche|turno|plantao|estrela|dama|flor)\\s+da\\s+(?:manha|tarde|noite|madrugada)\\b"),
    Regex("\\b(?:ta|esta|foi|foram|fui|saiu|sairam|chegou|veio|vieram|acordei)\\s+(?:muito\\s+|mais\\s+|bem\\s+|tao\\s+)?cedo\\b"),
    Regex("^\\W*(?:e\\s+agora|agora\\s+sim)\\W*$"),
    Regex("\\bdia\\s+(?:a\\s+dia|todo|inteiro)\\b|\\bem\\s+dia\\b"),
)

private fun hourOf(word: String): Int = word.toIntOrNull() ?: HOUR_WORDS.getValue(word)
private fun minuteOf(word: String): Int = word.toIntOrNull() ?: MINUTE_WORDS.getValue(word)

private fun atClock(hour: Int, minute: Int): (ZonedDateTime) -> Boolean = { at ->
    at.minute == minute && if (hour >= 13 || hour == 0) at.hour == hour % 24 else at.hour % 12 == hour % 12
}

private fun onDate(date: LocalDate): (ZonedDateTime) -> Boolean = { it.toLocalDate() == date }

/** Lê da esquerda para a direita apagando o que já entendeu, para "depois de amanhã" não virar também "amanhã". */
private class Reader(text: String, private val now: Long, private val zone: ZoneId, names: List<String>) {
    private val norm = normalizedText(text)
    private val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    private val found = mutableListOf<Claim>()
    private var left = norm.plain
    private val digits: HourDigits

    init {
        // "Praça 7 de Setembro", "Bar da Noite": nome de lugar da lista não é data.
        val places = names.map { normalizeWords(it) }.filter { it.isNotBlank() }.sortedByDescending { it.length }.map { Regex("(?<![a-z0-9])${Regex.escape(it)}(?![a-z0-9])") }
        (MASK_PATTERNS + NOT_TIME + places).forEach { left = it.replace(left) { m -> " ".repeat(m.value.length) } }
        digits = hourDigits(left)
        left = StringBuilder(digits.plain).apply {
            digits.doubts.forEach { r ->
                found += Claim(Said.TIME, r) { false }
                r.forEach { setCharAt(it, MARK) }
            }
        }.toString()
    }

    private fun take(pattern: Regex, said: Said, fits: (MatchResult) -> (ZonedDateTime) -> Boolean) {
        left = pattern.replace(left) { m ->
            found += Claim(said, digits.widen(m.range), fits(m))
            MARK.toString().repeat(m.value.length)
        }
    }

    private fun weekday(word: String): (ZonedDateTime) -> Boolean {
        val day = WEEKDAYS.getValue(word)
        return { it.dayOfWeek == day && it.toLocalDate().isAfter(today) && !it.toLocalDate().isAfter(today.plusDays(7)) }
    }

    fun read(): Claims? {
        val nothing: (ZonedDateTime) -> Boolean = { false }
        val anything: (ZonedDateTime) -> Boolean = { true }
        val relative = WhenReader.parse(left, now, zone.id)?.result?.at
        listOf(REL_HALF_HOUR, REL_HOURS, REL_MINUTES, REL_VAGUE).forEach { p -> take(p, Said.RELATIVE) { { at -> at.toInstant().toEpochMilli() == relative } } }
        take(Regex("\\b(?:daqui|dentro\\s+de)\\s+(?:a\\s+)?(?:pouco|pouquinho|\\d+|uns|umas|um|uma|dois|duas|tres)(?:\\s+(?:dias?|semanas?|mes(?:es)?|minutinhos?|horinhas?|minutos?|horas?))?\\b"), Said.RELATIVE) { nothing }

        take(Regex("\\bdepois\\s+d[e]?\\s*(?:amanha|amanh|amnha|manha)\\b"), Said.DAY) { onDate(today.plusDays(2)) }
        take(Regex("\\b(?:amanha|amanh|amnha|ammanha|amanhan|amanhaa+)\\b"), Said.DAY) { onDate(today.plusDays(1)) }
        take(Regex("\\b(?:hoje|hj|oje)\\b"), Said.TODAY) { onDate(today) }
        take(Regex("\\b(?:(?:proxim[oa]|outr[oa])\\s+)(?:segunda|terca|quarta|quinta|sexta|sabado|domingo|semana|mes)\\b|\\b(?:semana|mes)\\s+(?:que|q)\\s+(?:vem|entra)\\b|\\b(?:feriado|reveillon|vespera)\\b"), Said.DAY) { nothing }
        take(Regex("\\b(?:fim|final)\\s+de\\s+semana\\b|\\bfds\\b"), Said.DAY) { { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY } }
        take(Regex("\\b(segunda|terca|quarta|quinta|sexta|sabado|domingo)(?:\\s*-?\\s*feira)?\\b"), Said.DAY) { weekday(it.groupValues[1]) }
        take(Regex("\\bdia\\s+(\\d{1,2})(?:\\s*(?:/|de)\\s*(?:\\d{1,2}|$MONTHS))?\\b"), Said.DAY) { m -> { it.dayOfMonth == m.groupValues[1].toInt() && "/" !in m.value && " de " !in m.value } }
        // "15 de Novembro" em janeiro é nome de rua: data de verdade é deste mês ou do que vem.
        val near = MONTHS.split('|').let { "${it[today.monthValue - 1]}|${it[today.monthValue % 12]}" }
        take(Regex("\\b\\d{1,2}\\s+de\\s+(?:$near)\\b|\\b(?:pra|para|em|no|pro)\\s+\\d{1,2}/\\d{1,2}\\b"), Said.DAY) { nothing }

        take(AMBIGUOUS_RANGE, Said.TIME) { nothing }
        take(Regex("\\b$HOUR\\s*(?:h|hs|hrs|horas?)?\\s+e\\s+(?:pouco|pouquinho|tanto|alguma coisa)\\b"), Said.TIME) { nothing }
        take(Regex("\\bmeia[\\s-]?noite\\b"), Said.TIME) { atClock(0, 0) }
        take(Regex("\\bmeio[\\s-]?dia(?:\\s+e\\s+$MINUTE)?\\b"), Said.TIME) { atClock(12, minuteOf(it.groupValues[1])) }
        take(Regex("\\b(\\d{1,2})\\s*(?:[:$UNSURE_COLON]|h)\\s*(\\d{2})\\s*(?:h|hs|hrs|min|m)?\\b"), Said.TIME) { atClock(hourOf(it.groupValues[1]), minuteOf(it.groupValues[2])) }
        take(Regex("\\b$HOUR\\s*(?:h|hs|hr|hrs|horas?)\\b(?:\\s*e\\s+$MINUTE\\b)?"), Said.TIME) { atClock(hourOf(it.groupValues[1]), minuteOf(it.groupValues[2])) }
        take(Regex("\\b$HOUR\\s+e\\s+(meia|quinze|trinta|quarenta)\\b(?!\\s*(?:motos?|reais))"), Said.TIME) { atClock(hourOf(it.groupValues[1]), minuteOf(it.groupValues[2])) }
        take(Regex("\\b$HOUR(?=\\s+(?:da|de|pela)\\s+(?:manha|tarde|noite|madrugada)\\b)"), Said.TIME) { atClock(hourOf(it.groupValues[1]), 0) }
        take(Regex("\\b(?:as|pras|umas|pelas|das|ate\\s+as)\\s+(\\d{1,2}|$WORD_HOUR)\\b$THINGS"), Said.TIME) { atClock(hourOf(it.groupValues[1]), 0) }
        take(Regex("(?<=$MARK)[\\s,]+(?:pra\\s+|para\\s+)?(\\d{1,2})\\b$THINGS(?!\\s*[-,]?\\s*[a-z]?\\d)"), Said.TIME) { atClock(hourOf(it.groupValues[1]), 0) }

        take(Regex("\\bmadrugada\\b"), Said.PART) { { it.hour in 0..5 } }
        take(Regex("(?:\\b(?:de|da|pela|a|na|essa|esta|toda)|$MARK)\\s+(?:mais\\s+)?(?:a\\s+|de\\s+)?manha\\b|\\b(?:cedo|cedinho|manhazinha)\\b"), Said.PART) { { it.hour in 4..11 } }
        take(Regex("(?:\\b(?:de|da|pela|a|na|essa|esta)|$MARK)\\s+(?:mais\\s+)?(?:a\\s+|de\\s+)?tarde\\b|\\btardinha\\b"), Said.PART) { { it.hour in 12..18 } }
        take(Regex("(?:\\b(?:de|da|pela|a|na|essa|esta)|$MARK)\\s+(?:mais\\s+)?(?:a\\s+|de\\s+)?noite\\b|\\bnoitinha\\b"), Said.PART) { { it.hour in 18..23 } }
        take(Regex("\\bmais\\s+tarde\\b|\\b(?:depois|antes|hora)\\s+d[aeo]\\s+(?:almoco|almocar|janta|jantar|servico|trabalho|aula|missa|culto|expediente)\\b"), Said.PART) { anything }
        take(Regex("\\b(?:agora|agr|imediatamente)\\b"), Said.NOW) { nothing }
        take(Regex("\\b(?:marcar|marca|marcad[ao]|agendar|agenda|agendad[ao]|reservar)\\b|\\boutr[ao]\\s+(?:hora|horario|dia)\\b"), Said.WEAK) { anything }
        if (found.isEmpty()) return null

        val hasTime = found.any { it.said == Said.TIME }
        val doubts = NEVER_FITS.findAll(left).toList() + if (hasTime) ARRIVAL.findAll(left).toList() else emptyList()
        val told = (found.filter { it.said != Said.NOW && it.said != Said.WEAK }.ifEmpty { found }.map { it.range } + doubts.map { it.range }).map(digits::widen)
        val phrase = norm.slice(told.minOf { it.first }, told.maxOf { it.last } + 1)
        return Claims(found, doubts.isNotEmpty(), collapseSpaces(phrase).trim(',', '.', ' ', '-').take(LONGEST_PHRASE))
    }
}

/** Negação ou dúvida encostada no dia ou na hora, e duas opções ("às 8 ou às 9"). */
private val NEVER_FITS = Regex(
    "\\b(?:nao|sem)\\s+(?:(?:e|eh|quero|vai|ser|pode|precisa|mais|pra|para|as|a|de|ta)\\s+)*$MARK+" +
        "|$MARK+\\s*(?:nao|n)\\b(?!\\s+(?:esquec|atras|demor|falt|pode|deix))" +
        "|\\bnao\\s+(?:sei|lembro|tenho\\s+certeza)\\b" +
        "|$MARK+\\W*\\bou\\b|\\bou\\s+(?:(?:sera|as|a|na|no|pra|pras|para)\\s+)*$MARK+",
)

/** "Preciso chegar lá às 15h": a hora é a de chegar, e não a de sair. */
private val ARRIVAL = Regex(
    "\\b(?:tenho|preciso|tem|quero|devo|para|pra)\\s+(?:que\\s+|q\\s+|de\\s+|eu\\s+)?(?:chegar|estar|ta|tar|entrar)\\b|\\b(?:chegar|chego|entro|comeca|pego\\s+servico)\\b" +
        "|\\b(?:consulta|exame|prova|audiencia|voo|missa|culto|casamento|formatura|entrevista)\\b|\\bonibus\\s+(?:e|eh|sai|passa|chega|parte|vai|das?|as)\\b",
)

private const val NOW = "(?:hoje |hj )?(?:agora|agr|ja)(?: mesmo| msm)?"

/** "É pra agora", "quero uma moto agora": a ordem das palavras importa. "Agora sim", "já é" e "e agora?" não pedem nada. */
private val CLEARLY_NOW = Regex("(?:(?:e|eh|quero|preciso) )?(?:pra|para) $NOW|(?:quero|preciso)(?: de)?(?: uma)?(?: moto)? $NOW")
private val JUST_NOW = Regex("$NOW|imediatamente")

private val ASKS_NOW = Regex("(?:(?:e|eh|mas|entao|seria) )*(?:(?:pra|para) )?$NOW")

/** "É pra agora?" é pergunta: não troca a data marcada nem fecha a dúvida. */
internal fun asksNow(text: String): Boolean = '?' in text && ASKS_NOW.matches(splitWords(text).joinToString(" "))

/** A mensagem inteira diz que é para agora. Com a data já gravada, "agora" ou "já" sozinho pode ser só um sim, e não a troca. */
internal fun saysNow(text: String, hasDate: Boolean): Boolean =
    '?' !in text && splitWords(text).joinToString(" ").let { CLEARLY_NOW.matches(it) || (!hasDate && JUST_NOW.matches(it)) }

private fun claimsIn(text: String, ctx: TalkContext): Claims? =
    Reader(text, ctx.now, ZoneId.of(ctx.settings.zoneId), activePlaces(ctx.places).map { it.name } + ctx.settings.city.substringBefore(',')).read()

/** O dia marcado no pedido em andamento, quando é outro dia: a hora dita sozinha depois é desse dia. */
internal fun markedDay(before: TalkState, ctx: TalkContext): LocalDate? {
    if (ctx.timedOut || (before.step !in DRAFT_STEPS && before.step !in PRICE_STEPS)) return null
    val zone = ZoneId.of(ctx.settings.zoneId)
    return before.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }?.takeIf { it.isAfter(Instant.ofEpochMilli(ctx.now).atZone(zone).toLocalDate()) }
}

/** [read]: a resposta sem o dia e a hora; [name]: o que pode ser o nome; [hasWhen]: falou de dia ou hora. */
internal class NameAndWhen(val read: String, val name: String, val hasWhen: Boolean)

/** "Sebastião Domingo": domingo no meio de um nome, sem vírgula nem "no", "pra" ou hora, é sobrenome. */
private val SUNDAY_IN_NAME = Regex("(?:[a-z']+ )+domingo(?: [a-z']+)*|domingo(?: [a-z']+)+")
private const val JOINS_WHEN = "e|eh|mas|so|quero|queria|preciso|pode|ser|seria|vai|vou|moto|uma|corrida|marcar|marca|agendar|ir|pra|para|pro|no|na|nesse|nessa|neste|nesta|esse|essa|as|pras|a|o|de|da|do|dia|umas|pelas"
private val JOINS = JOINS_WHEN.split('|').toSet()
private val WHEN_IN_NAME = Regex("[\\s,.;-]*(?:\\b(?:$JOINS_WHEN)\\b[\\s,]*)*$MARK+(?:[\\s,]*\\b(?:por favor|pfv|pf|ta|ok|viu|blz|obrigad[oa])\\b)*[\\s,.;!?-]*")

private fun isNameWithSunday(text: String): Boolean {
    val plain = collapseSpaces(normalizedText(text).plain).trim('.', '!', ' ')
    return SUNDAY_IN_NAME.matches(plain) && plain.split(' ').zipWithNext().none { (a, b) -> (b in WEEKDAYS && a in JOINS) || (a in WEEKDAYS && b in JOINS) }
}

internal fun splitNameAndWhen(text: String, ctx: TalkContext): NameAndWhen {
    if (isNameWithSunday(text)) return NameAndWhen(Regex("(?i)\\bdomingo\\b").replace(text, " ").trim(), text, hasWhen = false)
    val ranges = claimsIn(text, ctx)?.all.orEmpty().filter { it.said != Said.WEAK }.map { it.range }
    if (ranges.isEmpty()) return NameAndWhen(text, text, hasWhen = false)
    val norm = normalizedText(text)
    val marked = StringBuilder(norm.plain).apply { ranges.forEach { r -> r.forEach { setCharAt(it, MARK) } } }
    val rest = collapseSpaces(norm.removeRanges(WHEN_IN_NAME.findAll(marked).map { it.range }.toList()))
    return NameAndWhen(rest, rest, hasWhen = true)
}

private val FILLER = JOINS + setOf("melhor", "entao", "ta", "ok", "viu", "por", "favor", "pfv", "muda", "mudar", "troca", "trocar", "hora", "horario", "alias")

/** Tirando o dia e a hora, não sobra nada que possa ser endereço. */
internal fun saysOnlyWhen(text: String, ctx: TalkContext): Boolean =
    splitWords(RideUnderstanding.withoutWhen(text, ctx.now, ctx.settings.zoneId)).all { it in FILLER }

private fun Claims.without(vararg said: Said) = all.filter { it.said !in said }

/** O que foi dito não está coberto por [at]. "Hoje" e "agora" sem data gravada são a corrida comum. */
private fun Claims.leavesOpen(at: ZonedDateTime?, ignored: Set<Said>): Boolean {
    val told = all.filter { it.said !in ignored }
    if (told.isEmpty()) return false
    if (at != null) return never || told.any { !it.fits(at) }
    return told.any { it.said != Said.TODAY && it.said != Said.NOW } || (never && told.any { it.said == Said.TODAY })
}

/** Dia e hora na MESMA mensagem, e a data gravada bate com tudo. "Amanhã" e depois "8h" não são somados. */
private fun Claims.settles(at: ZonedDateTime?): Boolean =
    at != null && !never && all.all { it.fits(at) } &&
        (all.any { it.said == Said.RELATIVE } || (all.any { it.said == Said.DAY || it.said == Said.TODAY } && all.any { it.said == Said.TIME }))

/** O que a pessoa falou de dia ou hora e ainda não foi fechado; `null` = nada em aberto. */
internal fun openWhen(draft: RideDraft): String? = draft.released.lineSequence().firstOrNull { it.startsWith(OPEN_WHEN) }?.removePrefix(OPEN_WHEN)

private fun RideDraft.withOpenWhen(phrase: String?): RideDraft =
    copy(released = (released.lines().filter { it.isNotEmpty() && !it.startsWith(OPEN_WHEN) } + listOfNotNull(phrase?.let { OPEN_WHEN + it })).joinToString("\n"))

private val PRICE_STEPS = setOf(TalkStep.PRICE_ASK, TalkStep.PRICE_SHOWN)
private val MENU_STEPS = setOf(TalkStep.MENU, TalkStep.CLOSED_MENU)
/** Aqui "marcar" e "outra hora" são a própria opção da tela, ou a resposta ainda está vindo. */
private val WEAK_IS_OPTION = setOf(TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.CLOSED_MENU, TalkStep.ASK_WHEN)
private val ASKS_HOURS = Regex("\\b(?:abre|abrem|aberto|aberta|abertos|fecha|fecham|funciona|funcionam|atende|atendem|trabalha|trabalham)\\b")
private const val WEAK_PHRASES = "(?:marcar|marca|marcad[ao]|agendar|agenda|agendad[ao]|reservar|outr[ao] (?:hora|horario|dia))"
private val ONLY_WEAK = Regex("$WEAK_PHRASES(?: / $WEAK_PHRASES)*")

/** O que vinha em aberto antes desta mensagem. */
private fun carried(before: TalkState, after: TalkStep, ctx: TalkContext): String? = when {
    // O pedido parou no meio e a pessoa voltou depois: a data dele não pode sumir calada no pedido seguinte.
    ctx.timedOut -> if (before.step !in DRAFT_STEPS && before.step !in PRICE_STEPS) null else {
        openWhen(before.draft) ?: before.draft.scheduledAt?.takeIf { it > ctx.now }?.let { formatScheduledLower(it, ctx.now, ctx.settings.zoneId) }
    }
    before.step in DRAFT_STEPS && after in MENU_STEPS -> null
    else -> openWhen(before.draft)
}

/** Liga, soma ou fecha a marca do pedido conforme o que a mensagem diz, e devolve o valor quando a dúvida se resolve no resumo. */
internal fun withWhenChecked(before: TalkState, input: TalkInput, typed: String, turn: TalkTurn, ctx: TalkContext): TalkTurn {
    val step = turn.state.step
    if (step !in DRAFT_STEPS && step !in PRICE_STEPS && step !in MENU_STEPS) return turn
    val old = carried(before, step, ctx)
    val draft = turn.state.draft
    val reads = input.kind == InputKind.TEXT && !asksNow(input.text) && !(before.step == TalkStep.ASK_NAME && isNameWithSunday(input.text)) && detectGlobalCommand(input.text) == null
    if (reads && saysNow(input.text, hasDate = draft.scheduledAt != null) && (old != null || draft.scheduledAt != null) && Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)) {
        return settled(turn, draft.copy(scheduledAt = null).withOpenWhen(null), ctx)
    }
    val claims = if (reads) claimsIn(typed, ctx) else null
    val at = draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(ctx.settings.zoneId)) }
    val ignored = buildSet {
        // "Bolo da tarde": na encomenda, só dia ou hora ditos com todas as letras.
        if (draft.kind == RideKind.PARCEL) add(Said.PART)
        if (before.step in WEAK_IS_OPTION) add(Said.WEAK)
    }
    val question = claims != null && step in MENU_STEPS && ASKS_HOURS.containsMatchIn(normalizeWords(input.text))
    val open = when {
        claims == null || question -> old
        claims.settles(at) -> null
        claims.leavesOpen(at, ignored) -> joined(old, claims.phrase)
        old != null && ONLY_WEAK.matches(normalizeWords(old)) && at != null -> null
        // Com a dúvida aberta, o que mais ela disser de dia e hora vai junto para a atendente.
        old != null && claims.without(Said.NOW, Said.WEAK).isNotEmpty() -> joined(old, claims.phrase)
        else -> old
    }
    if (open == openWhen(draft)) return turn
    if (open == null) return settled(turn, draft.withOpenWhen(null), ctx)
    return turn.copy(state = turn.state.copy(draft = draft.withOpenWhen(open)))
}

private fun joined(old: String?, phrase: String): String {
    val known = old?.split(" / ").orEmpty()
    return if (phrase in known) old!! else (known + phrase).joinToString(" / ").takeLast(2 * LONGEST_PHRASE)
}

private fun settled(turn: TalkTurn, draft: RideDraft, ctx: TalkContext): TalkTurn {
    val state = turn.state.copy(draft = draft)
    if (state.step != TalkStep.REVIEW || hasOpenCompany(draft) || !conferencePasses(draft, ctx)) return turn.copy(state = state)
    return withPrice(turn.copy(state = state), enterReview(state, ctx).state.shownPriceCents, ctx)
}

private const val WHEN_LINE = "📅 Você falou em \""

internal fun reviewWhenLine(draft: RideDraft, ctx: TalkContext): String? =
    openWhen(draft)?.let { "$WHEN_LINE$it\". Falta confirmar o dia e a hora." }
        ?: draft.scheduledAt?.let { "📅 ${formatScheduled(it, ctx.now, ctx.settings.zoneId)}" }

/** O resumo já escrito passa a mostrar a dúvida, ou deixa de mostrar; e a frase que só falava de quando é não recebe "Não entendi". */
internal fun withWhenShown(before: TalkState, input: TalkInput, turn: TalkTurn, ctx: TalkContext): TalkTurn {
    val draft = turn.state.draft
    val touched = openWhen(before.draft) != openWhen(draft) || before.draft.scheduledAt != draft.scheduledAt
    if (turn.state.step != TalkStep.REVIEW || turn.reply == null || (!touched && openWhen(draft) == null)) return turn
    val lines = turn.reply.lines()
    val title = lines.indexOfFirst { it.startsWith("📋") }
    if (title < 0) return turn
    val rest = lines.drop(title + 1).let { if (it.firstOrNull()?.startsWith("📅") == true) it.drop(1) else it }
    val shown = (lines.take(title + 1) + listOfNotNull(reviewWhenLine(draft, ctx)) + rest).joinToString("\n")
    if (turn.understood || !touched || input.kind != InputKind.TEXT) return turn.copy(reply = shown)
    val noted = if (openWhen(draft) != null) "📝 *Anotei. Falta confirmar o dia e a hora.*" else if (draft.scheduledAt == null) "📝 *Anotei: é para agora.*" else "📝 *Anotei o dia e a hora.*"
    return turn.copy(state = turn.state.copy(misses = 0), reply = shown.replaceFirst(NOT_UNDERSTOOD, noted), understood = true)
}

/** "Quero outra às 18h", "e mais uma moto sexta às 9h". Sem dizer moto nem corrida, só vale se logo depois vem quando, de onde ou para quem: "outra farmácia" e "outra hora" falam desta, e "outra sexta" pode ser o dia dela. */
private val ASKS_ANOTHER = Regex(
    "(?:(?:e|ah|oi|ai|eu|tambem|depois|dai|agora|ok|sim|isso) )*(?:(?:quero|queria|vou querer|preciso|precisava|vou precisar|manda|marca|marcar|agenda|agendar|pede|pedir|pode|tem como|me|de) )*" +
        "(?:tambem )?(?:(?:uma )?outra|mais (?:uma|outra))(?: (?:moto|corrida|viagem|mototaxi)\\b.*" +
        "| (?:tambem )?(?:as|pras|pra|pro|para|hoje|amanha|depois de amanha|dia|la pelas|umas|de|do|da|no|na|\\d+h?\\d*)\\b.*)",
)

/** "E cancela essa", "no lugar dessa", "fala com a atendente": a frase também pede outra coisa, e quem decide é a leitura de sempre. */
private val ABOUT_THIS_RIDE = Regex("\\b(?:cancel\\w*|desist\\w*|esquec\\w*|apag\\w*|troc\\w*|mud\\w*|em vez|ao inves|no lugar|nao|atendente|alguem|humano)\\b")

/** "Mais uma moto às 8h, são 2 motos": é a quantidade desta corrida, e não uma segunda. */
private val COUNTS_THIS_RIDE = Regex("\\b(?:sao|somos|serao|seriam|(?:vao|vai) ser|fica|ficam|total|ao todo)\\s+(?:de\\s+)?(?:\\d|dois|duas|tres|quatro|cinco)\\b")

/** Com um pedido aberto, a segunda corrida não mexe na primeira: o robô diz como pedir a outra e como trocar a hora desta. */
internal fun anotherRide(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    if (ctx.timedOut || state.step !in DRAFT_STEPS || (state.step != TalkStep.REVIEW && state.draft.scheduledAt == null)) return null
    val plain = splitWords(text).joinToString(" ")
    if (!ASKS_ANOTHER.matches(plain) || ABOUT_THIS_RIDE.containsMatchIn(plain) || COUNTS_THIS_RIDE.containsMatchIn(plain) || claimsIn(text, ctx)?.without(Said.NOW, Said.WEAK).isNullOrEmpty()) return null
    // "Mais uma moto às 8h", na mesma hora já marcada: pode ser mais uma nesta corrida.
    if (state.draft.scheduledAt != null && WhenReader.read(text, ctx.now, ctx.settings.zoneId, ctx.day)?.at == state.draft.scheduledAt) return null
    // O "ok" logo depois responde a este aviso, e não ao resumo: conta como em "não entendi". O número confirma.
    val same = state.copy(misses = maxOf(state.misses, 1))
    val (reply, effects) = screenPromptFor(
        same, ctx,
        prefix = "☝️ *Uma corrida de cada vez.*\nTermine esta primeiro e depois peça a outra.\nSe era só para mudar a hora desta, mande só a hora nova, como *às 18h*.",
    )
    return TalkTurn(state = same, reply = reply, effects = effects)
}

private val ANOTHER_RIDE = setOf("outra", "outro", "mais", "nova", "novo", "moto", "motos", "corrida", "mototaxi")
private const val SOON_MS = 30 * 60_000L

/** Logo depois de confirmar: "é pra amanhã às 8h". A corrida gravada não é essa, e só a atendente pode mudar. */
internal fun changesWhenOf(ride: Ride, text: String, ctx: TalkContext): Boolean {
    if (splitWords(text).any { it in ANOTHER_RIDE } || ASKS_HOURS.containsMatchIn(normalizeWords(text))) return false
    val claims = claimsIn(text, ctx) ?: return false
    val soon = WhenReader.read(text, ctx.now, ctx.settings.zoneId)?.at?.let { it - ctx.now <= SOON_MS } == true
    val ignored = if (soon) setOf(Said.WEAK, Said.RELATIVE) else setOf(Said.WEAK)
    return claims.leavesOpen(ride.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(ctx.settings.zoneId)) }, ignored)
}
