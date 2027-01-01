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
    "^(?:\\s*(?:[,;.]|$)|\\s*,?\\s*(?:n[º°o]?\\.?|n[uú]mero)\\s*\\d|\\s+(?:pra|para|pro|at[eé])\\s" +
        "|\\s+\\d+(?![\\d:h])(?!\\s*(?:h|hrs?|horas?|min|minutos?|reais|real|conto|pessoas?|passageiros?|motos?|kg|quilos?|dias?)(?!\\p{L})))",
    RegexOption.IGNORE_CASE,
)
private val SOME_STREET = Regex("(?:minha|sua|nossa|essa|esta|dessa|desta|nessa|nesta|mesma|outra)\\s+$", RegexOption.IGNORE_CASE)

internal fun guardStreetPara(text: String): String {
    if (!text.contains("par", ignoreCase = true)) return text
    return STREET_PARA.replace(text) { m ->
        val after = text.substring(m.range.last + 1)
        val accent = m.groupValues[3].length > 4 || m.groupValues[3].last().lowercaseChar() == 'á'
        val isName = if (accent) {
            !PARA_THE.containsMatchIn(after)
        } else {
            AFTER_STREET_NAME.containsMatchIn(after) && !SOME_STREET.containsMatchIn(text.substring(0, m.range.first))
        }
        if (isName) m.groupValues[1] + m.groupValues[2] + SAFE_PARA else m.value
    }
}

internal fun showStreetPara(text: String): String = SAFE_PARA_WORD.replace(text, "Pará")

internal fun RideDraft.withAddresses(change: (String) -> String): RideDraft = copy(pickup = change(pickup), dropoff = change(dropoff))

internal fun TalkContext.guardStreetPara(): TalkContext = copy(
    places = places.map { place -> guardStreetPara(place.name).let { if (it == place.name) place else place.copy(name = it) } },
    passenger = passenger.copy(lastPickup = guardStreetPara(passenger.lastPickup)),
)

internal fun TalkTurn.showStreetPara(): TalkTurn = copy(
    state = state.copy(draft = state.draft.withAddresses(::showStreetPara)),
    reply = reply?.let(::showStreetPara),
    effects = effects.map { if (it is TalkEffect.CreateRides) it.copy(draft = it.draft.withAddresses(::showStreetPara)) else it },
)

/*
 * "Tô na casa 2", "tô no mercado": depois de dada a busca, é um detalhe dela, e não outro endereço nem o destino.
 */
private const val HOUSE_PART = "casa|apartamento|apto|ap|bloco|portao|porta|portaria|esquina|frente|calcada|fundos|lote|quadra|kitnet|sobrado|garagem"
private const val NEAR_PLACE = "mercado|supermercado|mercadinho|mercearia|igreja|posto|padaria|bar|lanchonete|restaurante|farmacia|drogaria|praca|escola|" +
    "creche|ponto|loja|salao|barbearia|acougue|oficina|predio|banco|loterica|academia|sorveteria"
private const val I_AM = "(?:(?:eu|ja|oi|ah|e|moco|moca) )*(?:to|tou|estou|ta|esta|fico|estarei|vou estar|to esperando|estou esperando|espero)(?: (?:aqui|ja|agora|bem))*"
private const val DETAIL_END = "(?: (?:aqui|esperando|ja|viu|ta|ok|agora|por favor|te esperando))*"
private val WAITING_IN_STREET = Regex("^$I_AM na rua(?: (?:aqui|esperando|ja|de casa|te esperando))*$")
private val WHERE_I_AM = Regex("^$I_AM (?:em|na|no|perto d[aoe]|ao lado d[aoe]|do lado d[aoe]|atras d[aoe]) (?:$HOUSE_PART|$NEAR_PLACE)(?: [a-z0-9]+){0,4}$")
private val JUST_HOUSE_PART = Regex("^(?:(?:$I_AM|e|eh|fica) )?(?:(?:na|no|em) )?(?:(?:$HOUSE_PART)(?: [a-z0-9]{1,4}){0,2}|casa [a-z]+)$DETAIL_END$")
private val LEADING_I_AM = Regex("^\\s*(?:(?:eu|j[aá]|oi|ah|e|mo[cç][oa])[\\s,]+)*(?:t[oô]u?|estou|t[aá]|est[aá]|fico|estarei|vou estar|espero|[eé]|eh|fica)(?:\\s+(?:esperando|aqui|j[aá]|agora|bem))*\\s+", RegexOption.IGNORE_CASE)
/** "…, vou pra Boa Vista": daqui em diante é o destino. */
private val THEN_GO = Regex("[\\s,;.]+(?:e\\s+)?(?=(?:vou|quero|preciso|me leva|pra|pro)\\s)", RegexOption.IGNORE_CASE)
/** "Tô na porta", "tô em casa": já é o endereço dado. Não há nada para anotar. */
private val NOTHING_NEW = setOf("casa", "porta", "portao", "portaria", "frente", "calcada", "garagem", "esquina", "rua", "esperando", "aqui", "ja", "na", "no", "em", "de",
    "te", "viu", "ta", "ok", "agora", "por", "favor", "minha")
private const val LONGEST_PICKUP = 120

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
    if (!matches) return null
    val detail = said.replaceFirst(LEADING_I_AM, "").trim()
    // Lugar da lista, bairro, outra cidade ou roça no meio: é endereço, e a leitura de sempre decide.
    val active = activePlaces(ctx.places)
    val city = ctx.settings.city
    val spaced = " ${splitWords(detail).joinToString(" ")} "
    val isAddress = detail.isEmpty() || active.any { spaced.contains(" ${splitWords(it.name).joinToString(" ")} ") } ||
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
