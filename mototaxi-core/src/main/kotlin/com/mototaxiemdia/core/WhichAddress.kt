package com.mototaxiemdia.core

/*
 * Depois de dada a busca, uma frase pode trazer outro endereço ("tô no mercado da Vila Nova", "busca minha mãe na fazenda e leva pra Boa Vista")
 * ou virar encomenda. O robô não escolhe sozinho: mostra os dois e pergunta, porque a escolha muda o preço e onde o motoqueiro vai.
 */
enum class WhichKind {
    /** A busca é a que já foi dada, ou o lugar dito agora? */
    PICKUP,

    /** "Casa 2" na pergunta do destino: completa a busca, ou é para lá que a pessoa vai? */
    DETAIL,

    /** "Quero mandar uma encomenda" no meio da corrida: vai só ela, ou a pessoa vai junto? */
    PARCEL,
}

/** [said] = o que foi dito agora, como a pessoa escreveu; [rest] = o que ainda falta ler da frase depois da resposta (vazio = nada). */
data class WhichDoubt(val kind: WhichKind, val said: String, val rest: String = "")

internal enum class WhichAction { KEEP, CHANGE }

private const val LONGEST_SAID = 80
private const val LONGEST_TEXT = 300

private const val HERE_I_AM = "(?:(?:eu|ja|oi|ah|e|moco|moca|mas|agora|na verdade) )*(?:to|tou|estou|estarei|vou estar|fico(?= (?:te )?esperando)|espero)(?: (?:te|esperando|aqui|ja|agora|bem))*"
private const val INTO = "(?:em|na|no|nas|nos|num|numa|la na|la no|aqui na|aqui no|dentro da|dentro do)"
private val I_AM_AT = Regex("^$HERE_I_AM $INTO (.+)$")

/** "Ela tá lá no Mercado Central", "minha mãe está na praça": quem vai é outra pessoa. "Ela tá me esperando no Centro" é o destino. */
private val THEY_ARE_AT = Regex(
    "^(?:(?:e|eh|que|q|mas|oi|ah) )*(?:ela|ele|elas|eles|(?:minha|meu|a|o) [a-z]+(?: [a-z]+)?)(?: ja)? (?:ta|esta|tao|estao)" +
        "(?: (?:la|ali|ai|agora|sentad[oa]|parad[oa]|(?:te )?esperando))* $INTO (.+)$",
)

private const val SOMEONE_ELSE = "(?:(?:a|o|as|os|um|uma|meu|minha|meus|minhas|seu|dona|dois|duas|outra|outro) ){0,3}(?!(?:vou|quero|to|estou|que|e|pra|para)\\b)[a-z]+(?: (?:aqui|la|ali))?"
private const val FETCH = "(?:busca|busque|buscar|buscasse|pega|pegue|pegar|pegasse|apanha|apanhe|apanhar)"
private const val GO = "(?:ir|vou|indo|sair|saindo|saio|partindo|me leva|me leve|me levar|leva|levar|leve|corrida|moto|viagem)"
private const val THEN_TO = "(?: e)?(?: (?:leva|leve|levar|levasse|traz|traga|trazer|deixa|deixe|deixar)(?: (?:ela|ele|eles|elas|ate|la|a gente))*)? " +
    "(?:pra|para|pro|ate|na|no|em|la na|la no|aqui|ca)"

/** "quero ir da fazenda do João pra Boa Vista", "me leva de Araguari até o Centro". */
private val FROM_TO = Regex("^(.*?)\\b$GO (?:de|da|do|das|dos) (.+?) ((?:pra|para|pro|ate) .+)$")

/** "busca minha mãe na fazenda e leva pra Boa Vista". */
private val FETCH_AND_TAKE = Regex("^(.*?)\\b$FETCH (?:$SOMEONE_ELSE )?(?:la )?(?:em|na|no|nas|nos) (.+?)$THEN_TO(?: (.+))?$")

/** "busca minha mãe na fazenda do João", sem dizer para onde. */
private val FETCH_ONLY = Regex("^(.*?)\\b$FETCH (?:$SOMEONE_ELSE )?(?:la )?(?:em|na|no|nas|nos) (.+)$")

/** "quero ir pra Boa Vista saindo da casa da Maria". */
private val TO_FROM = Regex("^(.*?\\b(?:pra|para|pro|ate) .+?) (?:saindo|partindo|saio|sair) (?:de|da|do|das|dos) (.+)$")

private val ASKS_TO_FETCH = Regex("\\b$FETCH\\b")

/** "Vou pegar minha filha no colégio" é aonde a própria pessoa vai, e não onde a moto busca. */
private val GOES_HERSELF = Regex("\\b(?:vou|vo|ir|indo|preciso|tenho (?:que|q))\\b")
/** "É só pra (buscar…)": o que sobra antes da busca e não é pedido. */
private val LOOSE_END = Regex("(?:(?:^|[\\s,.;]+)(?:é|eh|e|pra|para|que|q|mas|só|so))+[\\s,.;]*$", RegexOption.IGNORE_CASE)

/** "Leva um documento", "busca uma marmita": com o verbo mandando, a leitura de sempre não vê a encomenda. */
private val ORDERS_PARCEL = Regex(
    "(?<!me )\\b(?:leva|leve|busca|busque|pega|pegue|manda|mande|traz|traga|entrega|entregue|retira|retire)\\s+(?:pra mim\\s+)?(?:(?:um|uma|uns|umas|o|a|os|as|meu|minha|meus|minhas)\\s+)?([a-z]+)\\b",
)

private fun orderedParcel(text: String): String? {
    val plain = splitWords(text).joinToString(" ")
    val found = ORDERS_PARCEL.findAll(plain).firstOrNull { it.groupValues[1] in PARCEL_OBJECTS } ?: return null
    return found.groupValues[1].takeIf { splitWords(plain.substring(0, found.range.first)).takeLast(3).none { w -> w == "nao" || w == "n" } }
}

/** O que vem depois de "tô no" ou "ir de" e não é lugar: "tô no aguardo", "quero ir de moto". */
private val NOT_A_PLACE = setOf(
    "aguardo", "espera", "pressa", "correria", "chuva", "sol", "duvida", "momento", "celular", "telefone", "zap", "whatsapp", "atraso", "horario", "caminho",
    "moto", "motos", "mototaxi", "carro", "carona", "onibus", "pe", "volta", "ida", "manha", "tarde", "noite", "madrugada", "hoje", "amanha", "novo", "graca", "vez",
    "aqui", "ai", "la", "ca", "mim", "casa", "endereco", "lugar", "local", "mesmo", "mesma", "rua", "portao", "porta", "portaria", "frente", "calcada", "esquina", "garagem",
    "uma", "um", "duas", "dois",
)
private val STARTS_A_PLACE = setOf("casa", "rua", "portao", "porta", "portaria", "frente", "esquina", "lugar", "local")
private val ARTICLES = setOf("o", "a", "os", "as", "minha", "meu")
private val HERE_AGAIN = setOf("aqui", "ca", "mim", "casa", "minha", "nossa", "em", "pra", "para", "pro", "ate", "a", "na", "no", "gente")

/** O pedaço de [text] que corresponde a um grupo achado na frase sem acento. */
private class Spoken(private val text: String) {
    private val spans = wordSpans(text)
    val plain: String = spans.joinToString(" ") { it.plain }

    fun raw(range: IntRange): String {
        if (range.isEmpty()) return ""
        val first = plain.substring(0, range.first).count { it == ' ' }
        val last = first + plain.substring(range).trim().count { it == ' ' }
        return text.substring(spans[first].start, spans[last].end)
    }
}

/** A dúvida que a frase abre, com a busca já dada. `null` = nada a perguntar, a leitura de sempre resolve. */
internal fun whichDoubt(state: TalkState, text: String, ctx: TalkContext, askDetail: Boolean): WhichDoubt? {
    val draft = state.draft
    if (draft.pickup.isBlank() || text.length > LONGEST_TEXT) return null
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId)
    if (u.intent != null && u.intent != Understanding.Intent.RIDE && u.intent != Understanding.Intent.PARCEL) return null
    if (u.intent == Understanding.Intent.PARCEL && draft.kind == RideKind.PASSENGER) {
        return WhichDoubt(WhichKind.PARCEL, parcelWithContent(u.parcelWhat, text), if (u.dropoff != null) text else "")
    }
    if (draft.kind == RideKind.PASSENGER) orderedParcel(text)?.let { return WhichDoubt(WhichKind.PARCEL, parcelWithContent(it, text), if (u.dropoff != null) text else "") }
    // "Tem como buscar minha mãe na praça?" é pedido; "tô no mercado?" e "da Boa Vista pro Centro?" são só pergunta.
    if ('?' in text && !ASKS_TO_FETCH.containsMatchIn(splitWords(text).joinToString(" "))) return null
    if (askDetail) houseOnly(text)?.let { return WhichDoubt(WhichKind.DETAIL, it) }
    val (said, rest) = otherPickup(text) ?: return null
    val first = splitWords(said).firstOrNull { it !in ARTICLES } ?: return null
    if (splitWords(said) == listOf("boa")) return null
    if (first in NOT_A_PLACE && !hasPlaceAfter(said, ctx)) return null
    if (said.length > LONGEST_SAID || isInside(said, draft.pickup)) return null
    // "Tô na casa 2, 2 motos", "tô no mercado às 18h": motos, hora e troco não são parte do lugar.
    val place = RideUnderstanding.read(said, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId)
    val hasExtras = place.bikes != null || RideUnderstanding.bikes(said) != null || place.scheduledAt != null || place.whenUnclear || place.changeForCents != null || place.roundTrip
    if (hasExtras || "troco" in splitWords(said)) return null
    return WhichDoubt(WhichKind.PICKUP, said, rest)
}

/** "casa da minha mãe", "rua B 10": começa com palavra solta, mas diz onde. */
private fun hasPlaceAfter(said: String, ctx: TalkContext): Boolean {
    val words = splitWords(said)
    val active = activePlaces(ctx.places)
    return words.size >= 2 &&
        (words.first() in STARTS_A_PLACE || findUniquePlace(said, active) != null || cityHint(said, active, ctx.settings.city) != CityHint.None)
}

/** O outro lugar de busca dito na frase, e o que sobra dela para ler depois. */
private fun otherPickup(text: String): Pair<String, String>? {
    val spoken = Spoken(text)
    val plain = spoken.plain
    fun MatchResult.raw(group: Int): String = groups[group]?.let { spoken.raw(it.range) }.orEmpty()

    I_AM_AT.find(plain)?.let { m ->
        val whole = m.raw(1)
        val cut = THEN_GO.find(whole) ?: return whole to ""
        return whole.substring(0, cut.range.first) to whole.substring(cut.range.last + 1)
    }
    THEY_ARE_AT.find(plain)?.let { m ->
        val whole = m.raw(1)
        val cut = THEN_GO.find(whole) ?: return whole to ""
        return whole.substring(0, cut.range.first) to whole.substring(cut.range.last + 1)
    }
    FETCH_AND_TAKE.find(plain)?.takeIf { !GOES_HERSELF.containsMatchIn(it.groupValues[1]) }?.let { m ->
        val to = m.raw(3)
        return m.raw(2) to if (splitWords(to).all { it in HERE_AGAIN }) "" else joinRest(LOOSE_END.replace(m.raw(1), ""), "pra $to")
    }
    FETCH_ONLY.find(plain)?.takeIf { !GOES_HERSELF.containsMatchIn(it.groupValues[1]) }?.let { m -> return m.raw(2) to "" }
    FROM_TO.find(plain)?.let { m -> return m.raw(2) to joinRest(m.raw(1), m.raw(3)) }
    TO_FROM.find(plain)?.let { m -> return m.raw(2) to m.raw(1) }
    return null
}

private fun joinRest(before: String, to: String) = if (before.isBlank()) to else "$before $to"

/** A pergunta aberta. O rascunho fica como estava: nada muda até a pessoa escolher. */
internal fun askWhich(state: TalkState, doubt: WhichDoubt): TalkTurn {
    val next = state.copy(step = TalkStep.ASK_WHICH, which = doubt, shownPriceCents = null, misses = 0)
    return TalkTurn(state = next, reply = whichPrompt(next))
}

private fun shown(said: String) = said.trim(' ', ',', '.', ';', '!').replaceFirstChar { it.uppercase() }

internal fun whichOptions(state: TalkState): List<TalkOption<WhichAction>> {
    val doubt = state.which ?: return emptyList()
    val pickup = state.draft.pickup
    return when (doubt.kind) {
        WhichKind.PICKUP -> listOf(
            TalkOption(WhichAction.KEEP, "📍", pickup, listOf("o primeiro", "a primeira", "no primeiro", "na primeira")),
            TalkOption(WhichAction.CHANGE, "📍", shown(doubt.said), listOf("o segundo", "a segunda", "no segundo", "na segunda")),
        )
        WhichKind.DETAIL -> listOf(
            TalkOption(WhichAction.KEEP, "📍", "É onde me busca: $pickup, ${doubt.said}", listOf("onde me busca", "da busca", "busca", "onde eu estou", "onde estou")),
            TalkOption(WhichAction.CHANGE, "🏁", "É para onde eu vou", listOf("para onde vou", "pra onde vou", "pra onde eu vou", "destino", "vou pra la")),
        )
        WhichKind.PARCEL -> listOf(
            TalkOption(WhichAction.KEEP, "📦", "Vai só a encomenda", listOf("so a encomenda", "so encomenda", "so entregar", "so a entrega")),
            TalkOption(WhichAction.CHANGE, "🏍️", "Eu vou junto", listOf("vou junto", "vou com ela", "junto")),
        )
    }
}

internal fun whichPrompt(state: TalkState, prefix: String? = null): String {
    val question = when (state.which?.kind) {
        WhichKind.DETAIL -> "📍 *Este endereço é de onde?*"
        WhichKind.PARCEL -> "📦 *Vai só a encomenda ou você vai junto?*"
        else -> "📍 *Onde o motoqueiro busca?*"
    }
    val body = "$question\n${formatOptions(whichOptions(state))}"
    return if (prefix.isNullOrBlank()) body else "$prefix\n$body"
}

internal fun handleWhich(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val doubt = state.which ?: return advanceOrder(state, ctx)
    val action = matchOption(text, whichOptions(state)) ?: run {
        handleGlobalCommand(state, text, ctx)?.let { return it }
        handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }
        val intent = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId).intent
        if (intent == Understanding.Intent.ATTENDANT) return callAttendant(state, ctx)
        if (intent == Understanding.Intent.CANCEL) return handleCancelCommand(state, ctx)
        sameAddress(state, doubt, text) ?: return notUnderstood(state, ctx)
    }
    val keep = action == WhichAction.KEEP
    val draft = state.draft
    val open = state.copy(which = null, misses = 0)
    return when (doubt.kind) {
        WhichKind.PICKUP -> if (keep) readRest(open, doubt.rest, ctx) else changePickup(open, doubt, ctx)
        WhichKind.DETAIL -> if (keep) advanceOrder(open.copy(draft = draft.withPickupDetail(doubt.said)), ctx) else readRest(open, doubt.said, ctx)
        WhichKind.PARCEL -> when {
            !keep -> readRest(open, doubt.rest, ctx)
            !ctx.settings.acceptsParcels -> parcelsDisabledReply(ctx)
            isForbiddenParcel(doubt.said) -> forbiddenParcelReply(ctx)
            else -> {
                val parcel = open.copy(draft = draft.copy(kind = RideKind.PARCEL, parcelWhat = cleanParcelWhat(doubt.said), bikes = 1))
                // "pega um remédio na farmácia e leva pra Boa Vista": a busca também pode ter mudado, e ainda não foi perguntada.
                readRest(parcel, doubt.rest, ctx, askWhich = true)
            }
        }
    }
}

/** O que faltava ler da frase, agora sem a dúvida. */
private fun readRest(state: TalkState, rest: String, ctx: TalkContext, askWhich: Boolean = false): TalkTurn =
    if (rest.isBlank()) advanceOrder(state, ctx, checkDropoffArea = state.draft.dropoff.isNotBlank()) else handleAskDropoff(state.copy(step = TalkStep.ASK_DROPOFF), rest, ctx, askWhich)

private fun changePickup(state: TalkState, doubt: WhichDoubt, ctx: TalkContext): TalkTurn {
    val active = activePlaces(ctx.places)
    val found = RideUnderstanding.address(doubt.said, active)
    val moved = state.copy(draft = state.draft.copy(pickup = found.text, pickupPlaceId = found.place?.id.orEmpty(), pickupFromLast = false))
    if (!needsArea(moved.draft.pickup, moved.draft.pickupPlaceId, ctx)) return readRest(moved, doubt.rest, ctx)
    // O bairro da busca nova é perguntado antes; o destino dito na mesma frase já fica anotado.
    val to = doubt.rest.takeIf { it.isNotBlank() }?.let { RideUnderstanding.read(it, active, ctx.now, ctx.settings.zoneId).dropoff }
    val draft = if (to == null) moved.draft else moved.draft.copy(dropoff = to.text, dropoffPlaceId = to.place?.id.orEmpty())
    return advanceOrder(moved.copy(draft = draft), ctx, checkPickupArea = true, checkDropoffArea = true)
}

private val ANSWER_FILL = setOf("no", "na", "em", "to", "e", "eh", "o", "a", "aqui", "mesmo", "me", "busca", "pega", "sim")

/** Repetiu um dos dois por escrito, em vez do número. */
private fun sameAddress(state: TalkState, doubt: WhichDoubt, text: String): WhichAction? {
    if (doubt.kind != WhichKind.PICKUP) return null
    val words = splitWords(text).filterNot { it in ANSWER_FILL }
    if (words.isEmpty()) return null
    val first = splitWords(state.draft.pickup).containsAll(words)
    val second = splitWords(doubt.said).containsAll(words)
    return if (first == second) null else if (first) WhichAction.KEEP else WhichAction.CHANGE
}

private const val STOP_VERB = "(?:passando|parando|passa|passar|passe|passo|parar|pare|paro|parada|paradinha)"
private const val STOP_FILL = "(?:antes|rapidinho|rapido|ali|la|aqui|primeiro|so|um|pouco|pouquinho|depois)"

/** Parada pedida: "passando na usina", "passa no mercado antes", "na volta para no Centro", "vou no Centro e depois Boa Vista". "Depois do mercado" é só referência. */
private val STOP_ASKED = Regex(
    "\\b$STOP_VERB(?: $STOP_FILL)* (?:em|na|no|nas|nos|pela|pelo) [a-z0-9]|\\b(?:mas|e|que|volta|antes|gente|moto|ele) para(?: $STOP_FILL)* (?:na|no|em) [a-z0-9]" +
        "|\\b(?:mas|antes|primeiro)(?: [a-z]+)? encosta(?: $STOP_FILL)* (?:na|no|em) [a-z0-9]" +
        "|\\b[a-z0-9]+ e (?:depois|dai|volto|voltar) (?:vou |ir |ate )?(?!(?:de|do|da|a|o)\\b)[a-z0-9]",
)
private val STOP_START = Regex("^(?:(?:ah|e|mas|moco|moca|quero|preciso|vou|tem que|so|antes|pode|na volta|na ida|depois) )*(?:$STOP_VERB|para (?:na|no|em))\\b")

/** O destino tem parada no caminho: o preço da lista não serve, e a atendente combina. */
internal fun hasStop(dropoff: String): Boolean = STOP_ASKED.containsMatchIn(splitWords(dropoff).joinToString(" "))

/** A frase é só a parada ("passa na padaria antes"), sem destino novo. */
internal fun isStopOnly(text: String): Boolean {
    val words = splitWords(text).joinToString(" ")
    return '?' !in text && STOP_START.containsMatchIn(words) && STOP_ASKED.containsMatchIn("e $words")
}

internal const val STOP_NOTED = "🛵 *Com parada no caminho, a atendente combina o valor.*"
