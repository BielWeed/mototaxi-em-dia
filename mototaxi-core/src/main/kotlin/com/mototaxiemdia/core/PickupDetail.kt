package com.mototaxiemdia.core

/*
 * "Rua Pará": sem acento, o nome da rua é igual à palavra "para", que separa a busca do destino.
 * Dentro da conversa ele vira "Parah"; o que sai (resposta, rascunho e corrida gravada) volta a ser "Pará".
 */
private const val SAFE_PARA = "Parah"
private val SAFE_PARA_WORD = Regex("\\b$SAFE_PARA\\b")
private val STREET_PARA = Regex(
    "(?<![\\p{L}\\d])(rua|r\\.?|avenida|av\\.?|travessa|tv\\.?|alameda|pra[çc]a)(\\s+(?:d[oe]\\s+)?)(par(?:á|a\\u0301|a))(?![\\p{L}\\u0301])",
    RegexOption.IGNORE_CASE,
)
/** Com acento só não é a rua quando a pessoa errou o "para": "me pega na rua pará o centro". */
private val PARA_THE = Regex("^\\s+(?:o|a|os|as)\\s", RegexOption.IGNORE_CASE)
/** Sem acento só é a rua com o número, a vírgula, o fim da frase ou outro "para" logo depois. */
private val AFTER_STREET_NAME = Regex(
    "^\\s+com\\s+(?:a|o)\\s|^(?!\\s+\\d+\\s*(?:d[ae]\\s+(?:manh|tard|noit|madrug|jan|fev|mar|abr|mai|jun|jul|ago|set|out|nov|dez)|e\\s+(?:meia|pouco)))(?:\\s*(?:[,;.]|$)|\\s*,?\\s*(?:n[º°o]?\\.?|n[uú]mero)\\s*\\d|\\s+(?:pra|para|pro|at[eé])\\s" +
        "|\\s+\\d+(?![\\d:h])(?!\\s*(?:h|hrs?|horas?|min|minutos?|reais|real|conto|pessoas?|passageiros?|motos?|kg|quilos?|dias?)(?!\\p{L})))",
    RegexOption.IGNORE_CASE,
)
private val SOME_STREET = Regex("(?:minha|sua|nossa|essa|esta|dessa|desta|nessa|nesta|mesma|outra)\\s+$", RegexOption.IGNORE_CASE)

/** "Rua para bairro Vila Nova", no começo da resposta: uma rua sem nome não existe, então "para" é o nome dela. */
private val ONLY_STREET_PARA = Regex(
    "^(?:(?:é|e|eh|na|no|em|to|tou|tô|estou|aqui|me|busca|pega|oi|moço|moca|moça)[\\s,]+)*rua\\s+(?=para\\s+\\S)",
    RegexOption.IGNORE_CASE,
)
private val I_AM_IN_STREET = Regex("^\\s*(?:aqui\\s+)?(?:to|tou|tô|estou)\\s", RegexOption.IGNORE_CASE)
private val AREA_START = Regex("^(?:no |na )?(?:bairro|vila|jardim|parque|conjunto|residencial|setor|centro)\\b")

private fun startsWithArea(text: String, places: List<Place>): Boolean {
    val words = splitWords(text).joinToString(" ")
    return AREA_START.containsMatchIn(words) ||
        places.any { place -> splitWords(place.name).joinToString(" ").let { it.isNotEmpty() && (words == it || words.startsWith("$it ")) } }
}

/** "De frente pra rodoviária" diz onde a pessoa está: o "pra" daí não é o do destino. */
private val FACING = Regex("\\bde frente (?:(pra|para a)|(pro|para o))\\s+(?!ir\\b)", RegexOption.IGNORE_CASE)

internal fun guardStreetPara(typed: String, places: List<Place>): String {
    val text = FACING.replace(typed) { if (it.groups[1] != null) "em frente da " else "em frente do " }
    val start = ONLY_STREET_PARA.find(text)?.range?.last?.plus(1)
    // "Tô na rua, para Boa Vista": quem só diz que está na rua está dizendo o destino. Com "bairro" ou "vila", é o nome da rua.
    val known = if (start != null && I_AM_IN_STREET.containsMatchIn(text)) emptyList() else places
    if (start == null || !startsWithArea(text.substring(start + "para".length), known)) return guardStreetPara(text)
    return text.substring(0, start) + SAFE_PARA + guardStreetPara(text.substring(start + "para".length))
}

internal fun WhichDoubt.withTexts(change: (String) -> String): WhichDoubt = copy(said = change(said), rest = change(rest))

internal fun guardStreetPara(text: String): String {
    if (!text.contains("par", ignoreCase = true)) return text
    return STREET_PARA.replace(text) { m ->
        val after = text.substring(m.range.last + 1)
        val accent = m.groupValues[3].length > 4 || m.groupValues[3].last().lowercaseChar() == 'á'
        val isName = if (accent) {
            !PARA_THE.containsMatchIn(after)
        } else {
            // "Na praça para 8": praça sem acento fica com o "para".
            !m.groupValues[1].startsWith("pra", ignoreCase = true) && AFTER_STREET_NAME.containsMatchIn(after) && !SOME_STREET.containsMatchIn(text.substring(0, m.range.first))
        }
        if (isName) m.groupValues[1] + m.groupValues[2] + SAFE_PARA else m.value
    }
}

internal fun showStreetPara(text: String): String = SAFE_PARA_WORD.replace(text, "Pará")

internal fun RideDraft.withAddresses(change: (String) -> String): RideDraft =
    copy(pickup = change(pickup), dropoff = change(dropoff), parcelReceiver = change(parcelReceiver), parcelWhat = change(parcelWhat))

internal fun TalkContext.guardStreetPara(): TalkContext = copy(
    places = places.map { place -> guardStreetPara(place.name).let { if (it == place.name) place else place.copy(name = it) } },
    passenger = passenger.copy(lastPickup = guardStreetPara(passenger.lastPickup)),
)

internal fun TalkTurn.showStreetPara(): TalkTurn = copy(
    state = state.copy(draft = state.draft.withAddresses(::showStreetPara), which = state.which?.withTexts(::showStreetPara)),
    reply = reply?.let(::showStreetPara),
    effects = effects.map { if (it is TalkEffect.CreateRides) it.copy(draft = it.draft.withAddresses(::showStreetPara)) else it },
)

/*
 * "Tô na casa 2", "tô no mercado": depois de dada a busca, é um detalhe dela, e não outro endereço nem o destino.
 * Só valem as formas daqui, por inteiro: com qualquer outra palavra junto ("cancela", "2 motos", "da Vila Nova", "na rua B"), decide a leitura de sempre.
 */
private const val HOUSE_NUMBER = "(?:(?: n| numero)? \\d{1,4}[a-z]?| [a-z])"
private const val HOUSE_PART = "(?:casa(?:$HOUSE_NUMBER| (?:amarela|azul|branca|rosa|cinza|vermelha|de esquina|do fundo|dos fundos|da frente))?" +
    "|(?:apartamento|apto|ap|bloco|bl|lote|quadra|kitnet|sobrado|predio)$HOUSE_NUMBER?|portao|porta|portaria|esquina|frente|calcada|fundos|garagem)"
private const val HOUSE = "$HOUSE_PART(?:(?: e| no| na| do| da)? $HOUSE_PART){0,2}"
private const val SOMEONE = "(?: d[oa](?: seu| dona)? (?:ze|joao|jose|carlos|antonio|paulo|pedro|chico|toninho|tonho|tiao|marcos|luiz|luis|maria|ana))?"
private const val NEAR_PLACE = "(?:mercado|supermercado|mercadinho|mercearia|igreja|posto|posto de gasolina|padaria|bar|lanchonete|restaurante|farmacia|drogaria|praca|" +
    "escola|creche|ponto|ponto de onibus|loja|salao|barbearia|acougue|oficina|banco|loterica|academia|sorveteria)$SOMEONE"
private const val BESIDE = "(?:(?:na|no|em) )?(?:frente|esquina|porta|lado|perto|atras|calcada)"
private const val I_AM = "(?:(?:eu|ja|oi|ah|e|moco|moca) )*(?:to|tou|estou|estarei|vou estar|espero|fico(?= (?:te )?esperando))(?: (?:te|esperando|aqui|ja|agora|bem))*"
private const val DETAIL_END = "(?: (?:aqui|esperando|ja|viu|ok|agora|por favor|te esperando))*"
private val WAITING_IN_STREET = Regex("^$I_AM na rua(?: (?:aqui|esperando|ja|de casa|te esperando))*$")
private val WHERE_I_AM = Regex("^$I_AM (?:(?:em|na|no) (?:$HOUSE|$NEAR_PLACE)|(?:ao lado|do lado|$BESIDE) d[aoe] (?:$NEAR_PLACE))$DETAIL_END$")
private val JUST_HOUSE_PART = Regex("^(?:(?:$I_AM|e|eh|fica) )?(?:(?:na|no|em) )?$HOUSE$DETAIL_END$")
private val LEADING_I_AM = Regex("^\\s*(?:(?:eu|j[aá]|oi|ah|e|mo[cç][oa])[\\s,]+)*(?:t[oô]u?|estou|estarei|vou estar|espero|fico(?=\\s+(?:te\\s+)?esperando)|[eé]|eh|fica)(?:\\s+(?:te|esperando|aqui|j[aá]|agora|bem))*\\s+", RegexOption.IGNORE_CASE)
/** "…, vou pra Boa Vista": daqui em diante é o destino. */
internal val THEN_GO = Regex("[\\s,;.]+(?:e\\s+)?(?=(?:vou|quero|preciso|me leva|pra|para|pro)\\s)", RegexOption.IGNORE_CASE)
private val RIDE_INTENTS = setOf(null, Understanding.Intent.RIDE, Understanding.Intent.PARCEL)

/** O que vem depois do detalhe tem que ser só o destino, sem perder motos, hora, troco ou volta que a frase inteira diz. */
private fun isOnlyDestination(whole: String, rest: String, ctx: TalkContext): Boolean {
    val (a, b) = listOf(whole, rest).map { RideUnderstanding.read(it, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day) }
    return b.dropoff != null && b.pickup == null && a.intent in RIDE_INTENTS && b.intent in RIDE_INTENTS && a.bikes == b.bikes &&
        RideUnderstanding.bikes(whole) == RideUnderstanding.bikes(rest) && a.scheduledAt == b.scheduledAt &&
        a.whenUnclear == b.whenUnclear && a.changeForCents == b.changeForCents && a.roundTrip == b.roundTrip
}

/** "Tô na porta", "tô em casa": já é o endereço dado. Não há nada para anotar. */
private val NOTHING_NEW = setOf("casa", "porta", "portao", "portaria", "frente", "calcada", "garagem", "esquina", "rua", "esperando", "aqui", "ja", "na", "no", "em", "de",
    "te", "viu", "ta", "ok", "agora", "por", "favor", "minha")
private const val LONGEST_PICKUP = 120

/** "Casa 2", "bloco B": só parte da casa, com alguma coisa que identifique. */
internal fun houseOnly(text: String): String? {
    val said = text.trim(' ', '.', ',', ';', '!')
    if (!JUST_HOUSE_PART.matches(splitWords(said).joinToString(" ")) || splitWords(said).all { it in NOTHING_NEW }) return null
    return said.replaceFirst(LEADING_I_AM, "").trim()
}

/** O detalhe da busca dito em [detail] (vazio = nada de novo) e o que sobrou da frase em [rest] (vazio = a frase era só o detalhe). */
internal class PickupDetail(val detail: String, val rest: String)

/** [housePartOnly] = só parte da casa, com ou sem o "tô": é o que vale quando a pergunta é o bairro da busca. */
internal fun pickupDetail(text: String, ctx: TalkContext, housePartOnly: Boolean = false): PickupDetail? {
    if ('?' in text) return null
    val cut = if (housePartOnly) null else THEN_GO.find(text.trim())
    val said = (if (cut == null) text.trim() else text.trim().substring(0, cut.range.first)).trim(' ', '.', ',', ';', '!')
    val rest = if (cut == null) "" else text.trim().substring(cut.range.last + 1)
    val words = splitWords(said).joinToString(" ")
    val matches = if (housePartOnly) JUST_HOUSE_PART.matches(words) else WHERE_I_AM.matches(words) || WAITING_IN_STREET.matches(words)
    if (!matches || (rest.isNotEmpty() && !isOnlyDestination(text, rest, ctx))) return null
    val detail = said.replaceFirst(LEADING_I_AM, "").trim()
    // Lugar da lista, bairro, outra cidade ou roça no meio: é endereço, e a leitura de sempre decide.
    val active = activePlaces(ctx.places)
    val city = ctx.settings.city
    val spaced = " ${splitWords(detail).joinToString(" ")} "
    // "Na praça", com "Praça da Matriz" na lista: pode ser ela, com o preço dela.
    val bare = splitWords(detail).dropWhile { it == "na" || it == "no" }.singleOrNull()
    val isAddress = detail.isEmpty() || (bare != null && bare !in NOTHING_NEW && active.any { splitWords(it.name).firstOrNull() == bare }) || active.any { spaced.contains(" ${splitWords(it.name).joinToString(" ")} ") } ||
        findUniquePlace(detail, active) != null || areaSaidIn(detail, city) != null ||
        isSurelyOutside(detail, active, city) || cityHint(detail, active, city) != CityHint.None ||
        doubtfulArea(detail, active, city)?.maybeCity == true
    if (isAddress) return null
    return PickupDetail(if (splitWords(detail).all { it in NOTHING_NEW }) "" else detail, rest)
}

/** Junta o detalhe à busca sem apagar a rua. Repetido, ou com o endereço já comprido demais, fica como está. */
internal fun RideDraft.withPickupDetail(detail: String): RideDraft {
    if (detail.isEmpty()) return this
    val known = " ${splitWords(pickup).joinToString(" ")} ".contains(" ${splitWords(detail).joinToString(" ")} ")
    return if (known || pickup.length + detail.length > LONGEST_PICKUP) this else copy(pickup = "$pickup, $detail")
}
