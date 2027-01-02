package com.mototaxiemdia.core

/*
 * "Bairro Vila Nova, certo?". O preço normal da base vale para todo bairro que não está na lista, e por isso qualquer texto viraria preço
 * ("tenho 2 malas"). Aqui ele só aparece depois de um sim claro. A regra confere o resultado de qualquer passo (busca, destino, encomenda,
 * pergunta só de preço) e não depende de reconhecer recado nenhum.
 *
 * O que foi confirmado fica em [RideDraft.released], uma linha cada, com "0|" na frente: não solta mensagem nenhuma e não aparece para ninguém.
 */

private const val CONFIRMED = "0|#bairro:"
/** Bairro da lista dito no meio de outra conversa: também precisa do sim. */
private const val TO_CHECK = "0|#conferir:"
/** Cada lado tem uma segunda chance, e só uma. */
private const val ASKED_AGAIN = "0|#denovo:"
/** "<nº da mensagem>:<endereço novo> <= <endereço de antes>": outro nome dito sem um "não" não apaga o bairro que já estava escrito. */
private const val INSTEAD_OF = "0|#era:"
private const val WAS = " <= "
private const val PRICE_ONLY = "0|#preco"

private fun RideDraft.marks(): List<String> = released.lines().filter { it.isNotEmpty() }
private fun RideDraft.withMark(mark: String) = if (mark in marks()) this else copy(released = (marks() + mark).joinToString("\n"))
private fun RideDraft.withoutMarks(start: String) = copy(released = marks().filterNot { it.startsWith(start) }.joinToString("\n"))
private fun againMark(isPickup: Boolean) = ASKED_AGAIN + if (isPickup) "busca" else "destino"
private fun key(name: String) = splitWords(name).joinToString(" ")

internal fun RideDraft.withConfirmedArea(name: String): RideDraft = withMark(CONFIRMED + key(name))

/** Esta mensagem foi o sim a "Bairro X, certo?". */
internal fun confirmedNow(before: RideDraft, now: RideDraft): Boolean = newMarks(before, now).any { it.startsWith(CONFIRMED) }

/** Ficou sem o sim: a mensagem vai inteira na observação. */
internal fun gaveUpNow(before: RideDraft, now: RideDraft): Boolean = newMarks(before, now).any { it.startsWith(HELD_PICKUP) || it.startsWith(HELD_DROPOFF) }

private val SAYS_NO = Regex("^\\s*(?:errad[oa]|errou|negativo)(?![\\p{L}])[\\s,.;!]*", RegexOption.IGNORE_CASE)

/** "Errou, é no Jardim América": o que fica guardado é o lugar. O "não" fica: sem ele, "não bate palma" diria o contrário. */
internal fun withoutNo(text: String): String = SAYS_NO.replace(text, "")

/** As marcas que este turno acrescentou ao pedido. */
internal fun newMarks(before: RideDraft, now: RideDraft): List<String> = now.marks() - lastingMarks(before).lines().toSet()

/** As marcas do pedido que só se somam. A de troca pendente, que um turno apaga, fica de fora: dela vale o que o turno deixou. */
internal fun lastingMarks(draft: RideDraft): String = draft.marks().filterNot { it.startsWith(INSTEAD_OF) }.joinToString("\n")

internal fun isPriceOnly(draft: RideDraft): Boolean = PRICE_ONLY in draft.marks()

/** Um bairro de um dos dois lados, ainda sem o sim. */
private class OpenArea(val isPickup: Boolean, val name: String, val address: String, val listed: Boolean)

private fun openArea(draft: RideDraft, ctx: TalkContext): OpenArea? {
    val active = activePlaces(ctx.places)
    val marks = draft.marks()
    fun open(isPickup: Boolean, address: String, placeId: String): OpenArea? {
        val place = pricedPlace(address, placeId, active, ctx.settings) ?: return null
        val name = if (place.id.isNotBlank()) place.name else areaSaidIn(address, ctx.settings.city) ?: address
        val waits = place.id.isBlank() || TO_CHECK + key(name) in marks
        return if (waits && CONFIRMED + key(name) !in marks) OpenArea(isPickup, name, address, place.id.isNotBlank()) else null
    }
    return open(true, draft.pickup, draft.pickupPlaceId) ?: open(false, draft.dropoff, draft.dropoffPlaceId)
}

internal fun confirmAreaPrompt(draft: RideDraft, ctx: TalkContext, prefix: String? = null): String {
    val open = openArea(draft, ctx) ?: return prefix.orEmpty()
    val name = if (open.listed) open.name else RideUnderstanding.address(areaRange(open.address, open.name)?.let(open.address::substring) ?: open.name, emptyList()).text
    val question = "📍 *${if (open.listed || splitWords(name).firstOrNull() == "bairro") name else "Bairro $name"}, certo?*\n1. ✅ Sim\n2. ✏️ Não"
    return listOfNotNull(prefix?.ifBlank { null }, question).joinToString("\n")
}

/** Nenhum valor sai daqui com um bairro sem confirmar: a pergunta entra no lugar do resumo ou da tabela de preço. */
internal fun askToConfirmArea(before: TalkState, answered: TalkTurn, ctx: TalkContext): TalkTurn {
    val turn = withoutUnconfirmedName(answered, ctx)
    val priceOnly = turn.state.step == TalkStep.PRICE_SHOWN
    val inPrice = priceOnly || turn.state.step == TalkStep.PRICE_ASK
    // A pergunta de preço recomeça do zero a cada mensagem: o que já foi confirmado vem junto.
    val kept = if (inPrice && !ctx.timedOut) before.draft.marks().filter { it.startsWith(CONFIRMED) || it.startsWith(ASKED_AGAIN) } else emptyList()
    val state = turn.state.copy(draft = kept.fold(turn.state.draft) { draft, mark -> draft.withMark(mark) })
    val showsPrice = priceOnly || (state.step == TalkStep.REVIEW && state.shownPriceCents != null)
    if (!showsPrice || openArea(state.draft, ctx) == null) return turn.copy(state = state)
    val draft = if (priceOnly) state.draft.withMark(PRICE_ONLY) else state.draft
    val said = turn.reply.orEmpty().lines().takeWhile { line -> SCREEN_START.none { it in line } }.joinToString("\n")
    return turn.copy(
        state = state.copy(step = TalkStep.CONFIRM_AREA, draft = draft, shownPriceCents = null, misses = 0),
        reply = confirmAreaPrompt(draft, ctx, said),
    )
}

/** O resumo saiu sem valor e sem a pergunta: o nome novo, que ninguém confirmou, dá lugar ao bairro que já estava escrito. */
private fun withoutUnconfirmedName(turn: TalkTurn, ctx: TalkContext): TalkTurn {
    if (turn.state.step != TalkStep.REVIEW || turn.state.shownPriceCents != null) return turn
    val restored = listOf(true, false).fold(turn.state.draft) { draft, isPickup ->
        val name = areaSaidIn(draft.side(isPickup), ctx.settings.city)
        val swap = if (name != null && CONFIRMED + key(name) in draft.marks()) null else pendingSwap(draft, isPickup)
        if (swap == null) draft else draft.withSide(isPickup, swap.address).withMark(swap.held(isPickup))
    }
    if (restored == turn.state.draft) return turn
    return turn.copy(state = turn.state.copy(draft = restored), reply = reviewPrompt(restored, null, ctx))
}

private val SCREEN_START = listOf("📋", "💰")

private val YES = setOf("sim", "s", "ss", "isso", "issu", "exato", "exatamente", "claro", "correto", "certo", "aham", "uhum", "positivo", "mesmo", "msm", "blz", "beleza", "certeza", "certinho", "confirmado", "confirmo", "certim", "certissimo", "corretissimo", "fechou", "fechado", "positvo", "ok", "perfeito", "acertou", "correta", "certa")
/** "Simm", "siiim". */
private val LONG_YES = Regex("s+i+m+")
private val NO = setOf("nao", "n", "nn", "num", "nun", "errado", "errou", "negativo")
private val WRONG = setOf("errado", "errada", "errou")
private val NO_FILL = setOf("e", "eh", "esse", "este", "o", "bairro", "isso", "ta", "esta", "nesse", "certo", "moca", "moco")

private val ONLY_YES = setOf("sim", "s", "ss")
/** "Tá bom", "pode mandar", "é esse", "é lá", "pode ser" ("pode ser lá" já aponta outro lugar). */
private val YES_PHRASE = Regex(
    "\\b(?:com certeza|(?:ta|esta) (?:bom|otimo)|(?:pode|pd) (?:mandar|manda|vir|vim|confirmar|ser(?! (?:ai|la|aqui|no|na|com)\\b))|(?:e|eh) (?:esse|este|ai|la|aqui))\\b",
)
/** O que pode sobrar em volta do sim sem dizer nada ("isso aí", "é esse mesmo"). "Com", "no", "mandar" já puxam outro assunto. */
private val YES_AROUND = setOf("e", "eh", "o", "ai", "la", "aqui", "esse", "este", "ta", "esta", "bairro", "pode")
private val HAPPY = "👍👌🙏🙌👏💪🤝✅☑✔😀😃😄😁😆😅😂🤣😊🙂😉😍🥰😘😇🤗❤💙💚💛🧡💜".codePoints().toArray().toSet()
private fun hasOtherPicture(text: String) = text.codePoints().anyMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() && it !in HAPPY }
/** "Jajá" parece risada, mas é hora. */
private val SOON = Regex("(?:ja)+")
/** Cortesia que não diz nada do pedido. Dia, hora, pressa, quantidade, troco e qualquer recado ficam de fora de propósito. */
private val COURTESY = setOf(
    "obrigado", "obrigada", "obg", "brigado", "brigada", "brigadao", "obrigadao", "valeu", "vlw", "agradeco", "viu", "querido", "querida", "amigo", "amiga", "chefe", "patrao",
    "opa", "ah", "uai", "moco", "moca", "senhor", "senhora", "pfv", "pf", "memo",
)
private val COURTESY_PHRASE = Regex("\\b(?:(?:muito|mto|mt) (?=obrigad|brigad|obg)|valeu demais|deus (?:te |lhe )?abencoe|bom dia|boa tarde|boa noite)")
private val POLITE_YES = Regex("\\bpor favor\\b|(?<=\\bclaro )que(?= sim\\b)")

/**
 * Só o sim claro: a mensagem INTEIRA tem de ser confirmação, cortesia ou risada. Sobrou uma palavra ("sim, manda amanhã", "sim, 2 motos",
 * "acho que sim"), não confirma: fica sem valor e vai na observação, porque o que confirma não é guardado em lugar nenhum.
 * Repetir o que estava na pergunta não confirma nada; com o nome junto, só vale o "sim" dito antes dele ("sim, batuque").
 */
private fun saysYes(text: String, name: String): Boolean {
    if ('?' in text || hasOtherPicture(text)) return false
    if (parseMenuNumber(text) == 1 || isClearYes(text)) return true
    val polite = COURTESY_PHRASE.replace(POLITE_YES.replace(splitWords(text).joinToString(" "), " "), " ")
    val all = splitWords(polite).filterNot { isLaughOnly(it) && !SOON.matches(it) }.map { if (LONG_YES.matches(it)) "sim" else it }
    val numbered = all.firstOrNull() == "1"
    val words = (if (numbered) all.drop(1) else all).filterNot { it in COURTESY }
    if (words == listOf("e") || words == listOf("eh")) return true
    val area = splitWords(name)
    val at = (0..words.size - area.size).firstOrNull { words.subList(it, it + area.size) == area }
    val rest = if (at == null) words else words.take(at) + words.drop(at + area.size)
    val said = rest.joinToString(" ")
    val phrase = at == null && YES_PHRASE.containsMatchIn(said)
    val affirms = numbered || phrase || if (at == null) rest.any { it in YES } else words.take(at).any { it in ONLY_YES }
    return affirms && splitWords(if (phrase) YES_PHRASE.replace(said, " ") else said).all { it in YES || it in YES_AROUND }
}

/** A resposta é o sim da pergunta que está na tela? */
internal fun saysYesToArea(draft: RideDraft, text: String, ctx: TalkContext): Boolean = openArea(draft, ctx)?.let { saysYes(text, it.name) } == true

private val LEADING_NO = Regex("^\\s*(?:n[ãa]o|n|nn|num|nun|errado|errou|negativo)\\b[\\s,.;!-]*", RegexOption.IGNORE_CASE)
private val AREA_IS = Regex("^(?:o\\s+bairro\\s+)?(?:(?:é|e|eh|fica|aqui)\\s+)?(?:(?:no|na|o|a)\\s+)?(?:bairro\\s+)?", RegexOption.IGNORE_CASE)

/** "Não é esse não, é lá no São Pedro mesmo": o bairro certo vem depois do último "é", "no" ou "bairro". */
private val AFTER_LAST_IS = Regex("^.*\\b(?:no|na|bairro|e|eh|é)\\s+(.+)$", RegexOption.IGNORE_CASE)
private val TRAILING_CHAT = Regex("(?:[\\s,.;!]+(?:msm|mesmo|uai|viu|ta|tá|mo[cç]o|mo[cç]a|pfv|pf))+[\\s.,;!]*$", RegexOption.IGNORE_CASE)

/** O outro bairro dito nesta resposta, só o nome. */
private fun otherArea(text: String, saidNo: Boolean): String {
    val rest = TRAILING_CHAT.replace(if (saidNo) LEADING_NO.replace(text, "") else text, "")
    val name = if (saidNo) AFTER_LAST_IS.find(rest)?.groupValues?.get(1) ?: rest else rest
    return AREA_IS.replace(name, "").trim(' ', '.', ',', ';', '!')
}

internal fun handleConfirmArea(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    val open = openArea(state.draft, ctx) ?: return resume(state, ctx)
    if (saysYes(text, open.name)) return resume(state.copy(draft = state.draft.withConfirmedArea(open.name).withoutMarks(INSTEAD_OF)), ctx)
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }
    clearChange(state, text, ctx)?.let { return it }
    handleOtherWish(state, text, RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day), ctx)?.let { return it }

    val words = splitWords(text)
    val saidNo = parseMenuNumber(text) == 2 || words.firstOrNull() in NO || words.any { it in WRONG }
    val onlyNo = parseMenuNumber(text) == 2 || isPlainNo(words)
    val firstTime = againMark(open.isPickup) !in state.draft.marks()
    if (onlyNo) return if (firstTime) askAgain(state, open, ctx) else giveUp(state, open, text, ctx, wrongArea = true)

    val other = otherArea(text, saidNo)
    val place = findUniquePlace(other, activePlaces(ctx.places))?.takeIf { '?' !in text && isOnlyThePlace(other, it.name) }
    // "Não, minha mãe mora na Boa Vista": o nome veio no meio de outra conversa, e também precisa do sim.
    val alone = place == null || words.none { it !in splitWords(other) && it !in NO && it !in NO_FILL && it !in PLACE_FILL && it !in YES }
    val asked = if (alone) state else state.copy(draft = state.draft.withMark(TO_CHECK + key(place!!.name)))
    val named = firstTime && '?' !in text && looksLikeName(other) && isAreaOrCity(other, ctx)
    // Dizer o bairro de um lado não mexe no outro: "entrega na portaria" não é um destino novo.
    fun TalkTurn.keepsOtherSide() = this.state.draft.side(!open.isPickup) == state.draft.side(!open.isPickup)
    if (place != null) answerAgain(asked, open, other, ctx).let { if (it.keepsOtherSide()) return it }
    // O bairro de antes só sai com o sim ao nome novo ("não bate palma" começa com "não" e não o recusa). Sem o "não", nome que também é de cidade nem entra.
    if (named && (saidNo || doubtfulArea(other, activePlaces(ctx.places), ctx.settings.city) == null && !isSurelyOutside(other, activePlaces(ctx.places), ctx.settings.city))) {
        val turn = answerAgain(state, open, other, ctx)
        val message = if (state.draft.said.isBlank()) 0 else state.draft.said.lines().size
        if (turn.keepsOtherSide()) return turn.copy(state = turn.state.copy(draft = turn.state.draft.insteadOf(open, message)))
    }
    return giveUp(state, open, text, ctx, wrongArea = false)
}

private fun RideDraft.side(isPickup: Boolean) = if (isPickup) pickup else dropoff

private fun RideDraft.insteadOf(open: OpenArea, message: Int) =
    withoutMarks(INSTEAD_OF).withMark("$INSTEAD_OF$message:${showStreetPara(side(open.isPickup))}$WAS${showStreetPara(open.address)}")

/** O endereço que estava escrito antes do nome que a pessoa ainda não confirmou, e a mensagem que trouxe esse nome. */
private class Swap(val message: Int, val address: String) {
    /** Voltando o endereço de antes, essa mensagem vai sempre na observação: é nela que está o nome novo. */
    fun held(isPickup: Boolean) = heldMark(isPickup, message, address)
}

private fun pendingSwap(draft: RideDraft, isPickup: Boolean): Swap? {
    val address = draft.side(isPickup).ifBlank { return null }
    val mark = draft.marks().firstOrNull { it.startsWith(INSTEAD_OF) }?.removePrefix(INSTEAD_OF) ?: return null
    if (mark.substringAfter(':').substringBefore(WAS) != showStreetPara(address)) return null
    return Swap(mark.substringBefore(':').toIntOrNull() ?: return null, guardStreetPara(mark.substringAfter(WAS)))
}

/** "Vou pra Rodoviária", "me busca na Rua B", "tô na casa 2": vale como valeria com o resumo na tela, com a mesma trava. */
private fun clearChange(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    if (isPriceOnly(state.draft) || '?' in text || splitWords(text).firstOrNull() in NO || !saysWhereTo(text)) return null
    val review = state.copy(step = TalkStep.REVIEW, misses = 0)
    val turn = lockAddresses(review, text, handleReview(review, text, ctx), ctx)
    val draft = turn.state.draft
    val changed = draft.pickup != state.draft.pickup || draft.dropoff != state.draft.dropoff
    return turn.takeIf { changed && it.understood && it.state.which == null }
}

/** Um nome curto, e não uma frase. Não precisa acertar: se for outro recado, a pergunta volta e continua sem valor. */
private fun looksLikeName(text: String): Boolean =
    splitWords(text).let { words -> words.size in 1..4 && words.none { it.any(Char::isDigit) } } && !isNotAnArea(text)

/** O que não é nome de bairro nem cidade ("talvez", "tá errado") não entra no endereço: vai na observação. */
private fun isAreaOrCity(text: String, ctx: TalkContext): Boolean {
    val active = activePlaces(ctx.places)
    val city = ctx.settings.city
    return isSurelyOutside(text, active, city) || cityHint(text, active, city) != CityHint.None ||
        pricedPlace(writeArea(text, text, active, city), "", active, ctx.settings) != null
}

private val PLACE_FILL = setOf("e", "eh", "fica", "aqui", "bairro", "no", "na", "em", "o", "a", "do", "da", "de", "sim", "isso", "mesmo", "moca", "moco", "ai", "la")

/** "É na Boa Vista": só o nome do lugar. "Minha mãe mora na Boa Vista" diz mais do que o bairro. */
internal fun isOnlyThePlace(said: String, placeName: String): Boolean =
    splitWords(said).count { it !in PLACE_FILL } <= splitWords(placeName).count { it !in PLACE_FILL }

/** A resposta à pergunta do bairro: se o lugar da lista veio no meio de uma frase, pede o sim. */
internal fun RideDraft.withAreaAnswer(said: String, place: Place?): RideDraft =
    if (place == null || isOnlyThePlace(said, place.name)) this else withMark(TO_CHECK + key(place.name))

private fun RideDraft.withSide(isPickup: Boolean, address: String, placeId: String = "") =
    if (isPickup) copy(pickup = address, pickupPlaceId = placeId, pickupFromLast = false) else copy(dropoff = address, dropoffPlaceId = placeId)

private val LABEL_END = Regex("[\\s,;-]*(?:\\b(?:bairro|no|na)\\s*)*$", RegexOption.IGNORE_CASE)

/** O endereço sem o nome do bairro recusado, e só ele: rua, número e complemento ditos junto ficam. Vazio = ele era só o bairro. */
private fun baseAddress(open: OpenArea, ctx: TalkContext): String {
    val range = areaRange(open.address, open.name) ?: return open.address
    val tail = open.address.substring(range.last + 1)
    val base = (LABEL_END.replace(open.address.substring(0, range.first), "") + tail).trimStart(' ', ',', ';', '-')
    // "Tenho 2 malas": recusado o "Tenho", as "2 Malas" que sobraram também não são o bairro.
    val doubt = doubtfulArea(base, activePlaces(ctx.places), ctx.settings.city)?.takeIf { !it.maybeCity && splitWords(tail).containsAll(splitWords(it.name)) }
    return if (doubt == null) base else denyArea(base, doubt.name)
}

private fun resume(state: TalkState, ctx: TalkContext): TalkTurn {
    if (!isPriceOnly(state.draft)) return enterReview(state.copy(misses = 0), ctx)
    val active = activePlaces(ctx.places)
    // Na pergunta de preço, a origem da lista vem só com o código dela: o nome volta aqui.
    val draft = state.draft.let { if (it.pickup.isBlank()) it.copy(pickup = activePlaceById(it.pickupPlaceId, active)?.name.orEmpty()) else it }
    val known = pricedPlace(draft.pickup, draft.pickupPlaceId, active, ctx.settings) != null &&
        pricedPlace(draft.dropoff, draft.dropoffPlaceId, active, ctx.settings) != null
    if (!known) return noPriceForThis()
    val next = TalkState(step = TalkStep.PRICE_SHOWN, draft = draft.withoutMarks(PRICE_ONLY))
    val (reply, effects) = screenPromptFor(next, ctx)
    return TalkTurn(state = next, reply = reply, effects = effects)
}

private fun askAgain(state: TalkState, open: OpenArea, ctx: TalkContext): TalkTurn {
    val base = baseAddress(open, ctx)
    val draft = state.draft.withSide(open.isPickup, if (isPriceOnly(state.draft)) "" else base).withMark(againMark(open.isPickup))
    val step = when {
        isPriceOnly(draft) -> TalkStep.PRICE_ASK
        base.isBlank() -> if (open.isPickup) TalkStep.ASK_PICKUP else TalkStep.ASK_DROPOFF
        else -> if (open.isPickup) TalkStep.ASK_PICKUP_AREA else TalkStep.ASK_DROPOFF_AREA
    }
    val next = state.copy(step = step, draft = draft.withoutMarks(PRICE_ONLY), misses = 0)
    val (reply, effects) = screenPromptFor(next, ctx)
    return TalkTurn(state = next, reply = reply, effects = effects)
}

/** "Não, é na Boa Vista": a mesma mensagem já traz a resposta. */
private fun answerAgain(state: TalkState, open: OpenArea, area: String, ctx: TalkContext): TalkTurn {
    val base = baseAddress(open, ctx)
    val draft = state.draft.withMark(againMark(open.isPickup))
    val place = findUniquePlace(area, activePlaces(ctx.places))
    if (isPriceOnly(draft) || base.isBlank()) {
        val address = place?.name ?: writeArea(area, area, activePlaces(ctx.places), ctx.settings.city)
        return resume(state.copy(draft = draft.withSide(open.isPickup, address, place?.id.orEmpty())), ctx)
    }
    val step = if (open.isPickup) TalkStep.ASK_PICKUP_AREA else TalkStep.ASK_DROPOFF_AREA
    return handleAskArea(state.copy(step = step, draft = draft.withSide(open.isPickup, base), misses = 0), area, ctx, open.isPickup)
}

private fun noPriceForThis() = TalkTurn(
    state = TalkState(step = TalkStep.PRICE_ASK),
    reply = "💰 *A atendente combina o valor com você.*\nEscreva *atendente* para falar com ela, ou informe outros dois bairros.",
)

/** Sem o sim: o pedido segue sem valor, a mensagem vai junto e o robô não pergunta mais. */
private fun giveUp(state: TalkState, open: OpenArea, text: String, ctx: TalkContext, wrongArea: Boolean): TalkTurn {
    if (isPriceOnly(state.draft)) return noPriceForThis()
    val swap = pendingSwap(state.draft, open.isPickup)
    val base = swap?.address ?: if (wrongArea) baseAddress(open, ctx).ifBlank { open.address } else open.address
    val given = state.draft.withSide(open.isPickup, base).let { if (swap == null) it else it.withMark(swap.held(open.isPickup)) }
    val draft = withSaidExtras(given, text, ctx)
    val earlier = if (draft.said.isBlank()) 0 else draft.said.lines().size
    val message = if (isSavedAnswer(text)) earlier else (earlier - 1).coerceAtLeast(0)
    return enterReview(state.copy(draft = draft.withMark(heldMark(open.isPickup, message, base)), misses = 0), ctx)
}

/**
 * O que a pessoa respondeu fica guardado. Só não se guarda o que é inteiro um sim com cortesia, inteiro um "não" ou o número da opção:
 * "não, querida" conta à atendente que o bairro foi negado.
 */
internal fun isSavedAnswer(text: String): Boolean {
    if (hasOtherPicture(text)) return true
    if (isClearYes(text) || parseMenuNumber(text) in 1..2 || text.none(Char::isLetterOrDigit)) return false
    val words = splitWords(text)
    return !words.all { it in YES || it in YES_AROUND || it in COURTESY } && !isPlainNo(words)
}

/** Só o "não" que a conversa entende como não, e por isso pergunta de novo. "Esse não" não é entendido: fica guardado. */
private fun isPlainNo(words: List<String>): Boolean = (words.firstOrNull() in NO || words.any { it in WRONG }) && words.all { it in NO || it in NO_FILL }

/** "Voltar" na pergunta do bairro pede de novo aquele endereço. */
internal fun backFromConfirmArea(state: TalkState, ctx: TalkContext): TalkTurn {
    if (isPriceOnly(state.draft)) return TalkState(step = TalkStep.PRICE_ASK).let { TalkTurn(state = it, reply = priceAskPrompt(it.draft, ctx)) }
    val isPickup = openArea(state.draft, ctx)?.isPickup == true
    val next = state.copy(step = if (isPickup) TalkStep.ASK_PICKUP else TalkStep.ASK_DROPOFF, draft = state.draft.withSide(isPickup, ""), misses = 0)
    val (reply, effects) = screenPromptFor(next, ctx)
    return TalkTurn(state = next, reply = reply, effects = effects)
}
