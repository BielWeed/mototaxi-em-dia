package com.mototaxiemdia.core

import java.util.Locale

internal const val MAX_BIKES = 4

/** Troco e volta saem sozinhos da frase: o endereço que vem depois fica. */
private val CHANGE_CLAUSE = Regex(
    "(?i)[.,;!?\\s]*(?:\\b(?:e|n[aã]o|vou|precisar|preciso|de|tem|leva|levar|leve|traz|sem|com|quero|voc[eê]|vc)\\s+)*\\btroco\\b" +
        "(?:\\s+(?:pra|para|de|pro)\\s+(?:r\\$\\s*)?(?:\\d+(?:[.,]\\d{2})?|vinte|trinta|quarenta|cinquenta|cem|cento|duzentos)(?:\\s+reais)?)?",
)
private val ROUND_TRIP_CLAUSE = Regex("(?i)[.,;!?\\s]*\\b(?:com\\s+)?(?:espera(?:r)?(?:\\s+\\d+\\s*min(?:utos)?)?\\s+e\\s+volta(?:r)?|espera(?:r)?\\s+\\d+\\s*min(?:utos)?|(?:vai|ida)\\s+e\\s+volta|e\\s+volta|com\\s+espera)\\b")
private val DROPOFF_SPLIT = Regex(
    "(?i)(?:[,;.]\\s*|\\s+)(?:e\\s+)?(?:na\\s+verdade\\s+)?(?:eu\\s+)?(?:vou|quero\\s+ir|ir)\\s+(?:pra|para|pro|no|na|ate|até)\\s+(.+)$",
)
private val SIMPLE_TO_SPLIT = Regex("(?i)^(.+?)\\s+$NOT_AFTER_REFERENCE(?:para(?!\\s+em\\b)|pra|pro|ate|até)\\s+(.+)$")
private val WISH_WORDS = setOf("quero", "queria", "preciso", "posso", "gostaria")
private val NOW_WORDS = setOf("agora", "para agora", "pra agora", "ja", "imediato", "imediatamente")

internal fun handleAskName(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }

    // "Ana, é pra amanhã": o nome é lido sem o dia, e o dia vai para o pedido.
    val named = splitNameAndWhen(text, ctx)
    val u = RideUnderstanding.read(named.read, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    handleOtherWish(state, named.read, u, ctx)?.let { return it }
    if (u.intent != null || hasOrderDetails(u)) return notUnderstood(state, ctx)

    val name = extractPersonName(named.name) ?: return notUnderstood(state, ctx)
    val at = if (named.hasWhen) validateScheduled(WhenReader.read(text, ctx.now, ctx.settings.zoneId, ctx.day)?.at, ctx).validAt else null
    val savedEffect = TalkEffect.SaveName(name)
    val updatedCtx = ctx.copy(passenger = ctx.passenger.copy(name = name))
    val nextTurn = advanceOrder(
        state = state.copy(draft = state.draft.copy(scheduledAt = at ?: state.draft.scheduledAt), misses = 0),
        ctx = updatedCtx,
        nameJustSaved = name,
        checkPickupArea = state.draft.pickup.isNotBlank(),
        checkDropoffArea = state.draft.dropoff.isNotBlank(),
    )
    return nextTurn.copy(effects = listOf(savedEffect) + nextTurn.effects)
}

/**
 * Resposta a uma pergunta aberta que não é resposta: "não quero mais", "quero falar com uma pessoa", "quanto fica?".
 * `null` = pode ser o endereço (ou o item) mesmo.
 */
internal fun handleOtherWish(state: TalkState, text: String, u: Understanding, ctx: TalkContext): TalkTurn? {
    val address = looksLikeAddress(text)
    // "Rua Bahia 45, não precisa vir no portão" é endereço: com cara de endereço, só desiste quem diz com todas as letras.
    if (u.intent == Understanding.Intent.CANCEL) return if (address && !CLEAR_QUIT.containsMatchIn(normalizePlain(text))) null else handleCancelCommand(state, ctx)
    if (u.intent == Understanding.Intent.ERASE) return openEraseConfirm(state, ctx)
    // "Casa 12, chamar o dono no portão" e "rua X, está perto da padaria" são endereço.
    // "Quanto fica pra 2 pessoas?": o número sozinho não faz de uma pergunta um endereço.
    val priceQuestion = u.intent == Understanding.Intent.PRICE && !hasAddressWord(text)
    if (address && !priceQuestion) return null
    return when (u.intent) {
        Understanding.Intent.ATTENDANT -> callAttendant(state, ctx)
        Understanding.Intent.WHERE_IS_IT -> if (ctx.openRides.isNotEmpty()) {
            val status = rideOpenStatus(ctx.openRides, ctx)
            TalkTurn(state = TalkState(step = TalkStep.RIDE_OPEN), reply = status.text, effects = status.effects)
        } else {
            repeatQuestion(state, ctx, "ℹ️ *Você não tem nenhuma corrida aberta agora.*")
        }
        Understanding.Intent.PRICE -> if (u.pickup?.place != null && u.dropoff?.place != null) {
            handlePriceFromUnderstanding(TalkState(step = TalkStep.PRICE_ASK), text, u, ctx)
        } else {
            repeatQuestion(state, ctx, "💰 *O valor aparece no resumo, antes de você confirmar.*")
        }
        else -> null
    }
}

private fun repeatQuestion(state: TalkState, ctx: TalkContext, prefix: String): TalkTurn {
    val same = state.copy(misses = 0)
    val (prompt, effects) = screenPromptFor(same, ctx, prefix = prefix)
    return TalkTurn(state = same, reply = prompt, effects = effects)
}

private val CLEAR_QUIT = Regex("\\b(?:nao quero mais|nao vou mais|nao precisa mais|desisto|desisti|desistir|cancelar|cancela (?:a|o|essa|esse|isso|tudo|por favor|ai))\\b" +
        "|^cancela\\b|(?<!\\b(?:a|da|na|pela|uma|duma|numa) )\\bcancela$|\\bnao precis[ao] (?:mandar|vir)(?: (?:mais|a moto|moto|o motoqueiro|ninguem|me buscar)\\b|$| ja\\b)")

private val ADDRESS_WORDS = setOf(
    "rua", "av", "avenida", "travessa", "alameda", "praca", "beco", "viela", "estrada", "rodovia", "casa", "apartamento", "apto", "ap",
    "bloco", "lote", "quadra", "portao", "esquina", "frente", "fundos", "predio", "fazenda", "sitio", "chacara",
)

internal fun hasAddressWord(text: String): Boolean = wordsOf(text).any { it in ADDRESS_WORDS }

private fun looksLikeAddress(text: String): Boolean =
    wordsOf(text).any { it in ADDRESS_WORDS || it.any(Char::isDigit) }

/** A pessoa disse uma hora que o robô não entendeu, ou que não dá: pergunta agora. Nunca segue como se fosse para já. */
internal fun whenStillOpen(state: TalkState, draft: RideDraft, u: Understanding, ctx: TalkContext): TalkTurn? {
    val reason = validateScheduled(u.scheduledAt, ctx).rejectedReason
    if (reason == null && !(u.whenUnclear && u.scheduledAt == null)) return null
    val next = state.copy(step = TalkStep.ASK_WHEN, draft = draft, misses = 0)
    val reply = if (reason != null) "$reason\nEscolha outro horário para marcar." else askWhenPrompt("🤔 *Não ficou claro o dia e a hora.*")
    return TalkTurn(state = next, reply = reply)
}

internal fun handleAskPickup(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }

    val active = activePlaces(ctx.places)
    val placeNames = active.map { it.name }
    val knownPlace = if (state.draft.pickup.isBlank()) activePlaceById(state.draft.pickupPlaceId, ctx.places) else null
    val offerSaved = state.draft.kind == RideKind.PASSENGER && knownPlace == null && ctx.passenger.lastPickup.isNotBlank()

    if (offerSaved && matchOption(text, pickupSavedOptions(ctx.passenger.lastPickup)) == PickupSavedAction.USE_LAST) {
        val resolvedId = activePlaceById(ctx.passenger.lastPickupPlaceId, ctx.places)?.id
            ?: placeIdFromSearch(ctx.passenger.lastPickup, active)
        val newDraft = state.draft.copy(
            pickup = ctx.passenger.lastPickup,
            pickupPlaceId = resolvedId,
            pickupFromLast = false,
        )
        // Endereço guardado antes de o bairro ser anotado: pergunta uma vez, e da próxima já vem completo.
        return advanceOrder(state.copy(draft = newDraft, misses = 0), ctx, checkPickupArea = true, checkDropoffArea = dropoffUnasked(state))
    }

    handleMidFlowSmallTalk(state, text, ctx, names = placeNames, yesCounts = true)?.let { return it }

    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    handleOtherWish(state, text, u, ctx)?.let { return it }
    val extraChange = u.changeForCents ?: extractChangeFallback(text)
    val extraAt = validateScheduled(u.scheduledAt, ctx).validAt
    if (extraAt != null) newHourOnly(state, text, extraAt, ctx)?.let { return it }
    val extraBikes = u.bikes ?: RideUnderstanding.bikes(text)
    if (extraBikes != null && extraBikes > MAX_BIKES) return tooManyBikesReply()

    // Aproveita "aqui em casa" mesmo quando não havia opção 1 na tela.
    if (u.pickupIsHome && ctx.passenger.lastPickup.isNotBlank()) {
        val resolvedId = activePlaceById(ctx.passenger.lastPickupPlaceId, ctx.places)?.id
            ?: placeIdFromSearch(ctx.passenger.lastPickup, active)
        val newDraft = applyExtras(
            state.draft.copy(pickup = ctx.passenger.lastPickup, pickupPlaceId = resolvedId, pickupFromLast = true),
            extraChange = extraChange,
            extraBikes = extraBikes,
            extraDropoff = u.dropoff,
            extraRoundTrip = u.roundTrip,
            extraAt = extraAt,
        )
        whenStillOpen(state, newDraft, u, ctx)?.let { return it }
        return advanceWithExtras(state, newDraft, ctx, extraChange, u.dropoff != null || dropoffUnasked(state), u.roundTrip, checkPickupArea = true)
    }

    // Só sai do endereço a hora que ficou anotada: a que o robô não entendeu continua escrita para a base ver.
    val said = if (extraAt != null) RideUnderstanding.withoutWhen(text, ctx.now, ctx.settings.zoneId) else text
    val cleanedText = stripLeadingGreeting(said, placeNames)
    val withoutChange = stripChangeClause(cleanedText)
    val splitPair = splitPickupAndDropoff(withoutChange)
        ?: if (u.pickup == null && u.dropoff != null) splitSimplePair(withoutChange) else null

    // "Preciso de uma moto pro hospital": o que vem antes da ligação não diz lugar, então a frase deu só o destino.
    // "É pro meu pai" diz quem vai, e não para onde.
    val onlyDropoff = if (splitPair != null && u.pickup == null && saysNoPlace(splitPair.first)) {
        (u.dropoff ?: RideUnderstanding.address(splitPair.second, active)).takeIf { RideUnderstanding.isClearPlace(it) }
    } else {
        null
    }
    if (onlyDropoff != null) {
        val dropoff = onlyDropoff
        val noted = applyExtras(state.draft, extraChange, extraBikes, dropoff, u.roundTrip, extraAt)
        whenStillOpen(state, noted, u, ctx)?.let { return it }
        return repeatQuestion(state.copy(draft = noted), ctx, "🏁 *Destino: ${dropoff.text}.*")
    }

    val pickupFound: FoundPlace
    val dropoffFound: FoundPlace?
    when {
        u.pickup != null && u.dropoff != null -> {
            pickupFound = u.pickup
            dropoffFound = u.dropoff
        }

        splitPair != null -> {
            pickupFound = RideUnderstanding.address(splitPair.first, active)
            dropoffFound = u.dropoff ?: RideUnderstanding.address(splitPair.second, active)
        }

        else -> {
            if (!isValidOpenText(withoutChange, placeNames)) return notUnderstood(state, ctx)
            pickupFound = RideUnderstanding.address(withoutChange, active)
            dropoffFound = u.dropoff
        }
    }

    if (!isValidOpenText(pickupFound.text, placeNames)) return notUnderstood(state, ctx)
    // Pergunta uma vez só: na resposta seguinte o endereço vai inteiro, e a conferência segura o valor.
    if (state.misses == 0 && leftUndivided(pickupFound.text) && !hasStop(pickupFound.text)) return notUnderstood(state, ctx, customReply = ONLY_PICKUP)

    val finalPlaceId = pickupFound.place?.id ?: knownPlace?.id.orEmpty()
    val finalPickupText = if (pickupFound.place == null && knownPlace != null) {
        appendAreaIfMissing(pickupFound.text, knownPlace.name)
    } else {
        pickupFound.text
    }

    val newDraft = applyExtras(
        state.draft.copy(
            pickup = finalPickupText,
            pickupPlaceId = finalPlaceId,
            pickupFromLast = false,
        ),
        extraChange = extraChange,
        extraBikes = extraBikes,
        extraDropoff = dropoffFound,
        extraRoundTrip = u.roundTrip,
        extraAt = extraAt,
    )
    whenStillOpen(state, newDraft, u, ctx)?.let { return it }
    val changePrefix = extraChange?.let { "💵 *Anotei: troco para ${formatChangeMoney(it)}.*" }

    if (needsArea(newDraft.pickup, newDraft.pickupPlaceId, ctx)) {
        val next = state.copy(step = TalkStep.ASK_PICKUP_AREA, draft = newDraft, misses = 0)
        return TalkTurn(state = next, reply = areaQuestion(newDraft.pickup, ctx, changePrefix))
    }
    return advanceWithExtras(state, newDraft, ctx, extraChange, dropoffFound != null || dropoffUnasked(state), u.roundTrip)
}

internal const val ONLY_PICKUP = "🤔 *Não entendi direito.* Onde o motoqueiro busca? Escreva só o lugar da busca."
internal const val ONLY_DROPOFF = "🤔 *Não entendi direito os dois endereços.* Para onde você vai? Escreva só o destino."

/** Destino dito na primeira mensagem, antes da busca: ninguém perguntou ainda o bairro dele. */
private fun dropoffUnasked(state: TalkState) = !state.editing && state.draft.dropoff.isNotBlank()

internal fun handleAskArea(state: TalkState, text: String, ctx: TalkContext, isPickup: Boolean): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    // "Tô na casa 2" não é o bairro: fica na busca, e a pergunta volta. Repetido, segue a leitura de sempre.
    pickupDetail(text, ctx, housePartOnly = isPickup)?.let { said ->
        val draft = state.draft.withPickupDetail(said.detail)
        if (said.detail.isEmpty() && said.rest.isEmpty()) return notUnderstood(state, ctx)
        if (draft != state.draft && said.rest.isEmpty()) return repeatQuestion(state.copy(draft = draft), ctx, detailNoted(said.detail))
    }
    if (!isPickup) whichDoubt(state, text, ctx, askDetail = false)?.let { return askWhich(state, it, text, ctx) }
    val asked = if (isPickup) state.draft.pickup else state.draft.dropoff
    val doubt = doubtfulArea(asked, activePlaces(ctx.places), ctx.settings.city) ?: return handleAreaAnswer(state, text, ctx, isPickup, null)
    return handleDoubtfulArea(state, text, asked, doubt, ctx, isPickup)
}

/** O bairro respondido. [doubt] = a pergunta era de sim ou não ("O bairro é Esperança?") e veio outra coisa. */
private fun handleAreaAnswer(state: TalkState, text: String, ctx: TalkContext, isPickup: Boolean, doubt: DoubtfulArea?): TalkTurn {
    val active = activePlaces(ctx.places)
    val placeNames = active.map { it.name }
    handleMidFlowSmallTalk(state, text, ctx, names = placeNames, yesCounts = true)?.let { return it }

    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    handleOtherWish(state, text, u, ctx)?.let { return it }
    val extraChange = u.changeForCents ?: extractChangeFallback(text)
    val extraAt = validateScheduled(u.scheduledAt, ctx).validAt
    if (extraAt != null) newHourOnly(state, text, extraAt, ctx)?.let { return it }
    val extraBikes = u.bikes ?: RideUnderstanding.bikes(text)
    if (extraBikes != null && extraBikes > MAX_BIKES) return tooManyBikesReply()

    val areaText = stripChangeClause(stripLeadingGreeting(text, placeNames)).trim(' ', '.', ',', ';', '!', '?')
    val unknown = isUnknownAreaAnswer(areaText)
    if (!unknown && !isValidOpenText(areaText, placeNames)) return notUnderstood(state, ctx)
    // Numa pergunta de sim ou não, só um bairro dito com clareza vale como resposta: "errado" não é o nome do bairro.
    val clear = areaSaidIn(areaText, ctx.settings.city) != null || findUniquePlace(areaText, active) != null ||
        isSurelyOutside(areaText, active, ctx.settings.city)
    if (doubt != null && !unknown && !clear) return notUnderstood(state, ctx)

    val matchedPlace = if (unknown) {
        null
    } else {
        // "No povoado do Jatobá, passa a rodoviária e segue 12 km": a rodoviária é só o caminho.
        (findUniquePlace(areaText, active) ?: findUniquePlace(text, active))?.takeIf { place ->
            !isSurelyOutside(areaText, active, ctx.settings.city) || isInside(areaText, place.name) || startsWithName(areaText, place.name)
        }
    }

    // Bairro fora da lista não dá preço, mas vai escrito no endereço: sem ele o motoqueiro não acha a rua.
    val areaName = matchedPlace?.name ?: if (unknown || '?' in text || isNotAnArea(areaText)) "" else writtenArea(text, u, extraAt != null, ctx, placeNames)

    val written = writtenArea(text, u, extraAt != null, ctx, placeNames)
    // Nunca troca o endereço que a pessoa escreveu pelo nome do bairro: apenas anexa.
    val updatedDraft = if (isPickup) {
        val updatedPickup = writeArea(state.draft.pickup, areaName, active, ctx.settings.city)
        applyExtras(
            state.draft.copy(pickup = updatedPickup, pickupPlaceId = matchedPlace?.id.orEmpty()).withAreaAnswer(written, matchedPlace),
            extraChange = extraChange,
            extraBikes = extraBikes,
            extraDropoff = u.dropoff,
            extraRoundTrip = u.roundTrip,
            extraAt = extraAt,
        )
    } else {
        val updatedDropoff = writeArea(state.draft.dropoff, areaName, active, ctx.settings.city)
        applyExtras(
            state.draft.copy(dropoff = updatedDropoff, dropoffPlaceId = matchedPlace?.id.orEmpty()).withAreaAnswer(written, matchedPlace),
            extraChange = extraChange,
            extraBikes = extraBikes,
            extraDropoff = null,
            extraRoundTrip = u.roundTrip,
            extraAt = extraAt,
        )
    }

    whenStillOpen(state, updatedDraft, u, ctx)?.let { return it }
    // Respondeu um nome que também é de cidade ("Santa Luzia"): confirma uma vez. Se já tinha perguntado isso, a atendente resolve.
    val answered = if (isPickup) updatedDraft.pickup else updatedDraft.dropoff
    if (matchedPlace == null && doubt == null && doubtfulArea(answered, active, ctx.settings.city)?.maybeCity == true) {
        return TalkTurn(state = state.copy(draft = updatedDraft, misses = 0), reply = areaQuestion(answered, ctx))
    }
    val checkDropoffArea = isPickup && (u.dropoff != null || dropoffUnasked(state))
    return advanceWithExtras(state, updatedDraft, ctx, extraChange, checkDropoffArea, u.roundTrip)
}

private val AREA_IS = Regex("^o\\s+bairro\\s+(?:é|e|eh)\\s+", RegexOption.IGNORE_CASE)
private val DOUBT_YES = setOf("sim", "s", "ss", "isso", "exato", "exatamente", "claro", "correto", "certo", "aham", "uhum", "daqui", "positivo", "bairro", "e")
private val DOUBT_YES_FILL = setOf("e", "eh", "o", "ai", "mesmo", "esse", "este", "desse", "com", "certeza", "ok", "da", "cidade", "nosso")
private val DOUBT_NO = setOf("nao", "n", "nn", "errado", "negativo", "nada")
private val DOUBT_NO_FILL = setOf("e", "eh", "esse", "este", "o", "bairro", "isso", "ta", "esta", "daqui")
private val OTHER_CITY_ANSWER = Regex("\\b(?:outra cidade|outro municipio|e (?:a|uma )?cidade)\\b|^(?:a )?cidade$")

private val NOT_A_CITY = Regex("\\b(?:nao|n) e (?:a |uma |outra )?cidade\\b")
private val POLITE_YES = Regex("^s+i+m+(?: (?:senhor|senhora|obrigado|obrigada|obg|moco|moca|por favor|e aqui|e sim|aqui|fica|fica aqui|mesmo|isso))*$|^(?:claro que sim|com certeza)$")

private fun saysYesPolitely(text: String) = POLITE_YES.matches(splitWords(text).joinToString(" "))

/** A frase inteira é um sim ou um não à pergunta do bairro. */
internal fun isYesOrNo(text: String): Boolean =
    saysYesPolitely(text) || splitWords(text).all { it in DOUBT_YES || it in DOUBT_YES_FILL || it in DOUBT_NO || it in DOUBT_NO_FILL || it == "aqui" || it == "fica" }

private val HERE_FILL = setOf("aqui", "fica", "em", "na", "no", "de")

/** "Farmácia Central, Centro: fica aqui em Monte Carmelo?" Só um sim dá preço; dizer o bairro completa o endereço e a pergunta volta uma vez. */
private fun handlePlaceHere(state: TalkState, text: String, asked: String, doubt: DoubtfulArea, ctx: TalkContext, isPickup: Boolean): TalkTurn {
    val active = activePlaces(ctx.places)
    val words = splitWords(text)
    val plain = words.joinToString(" ").removeSuffix(" mesmo").removeSuffix(" sim")
    val number = parseMenuNumber(text)
    val here = splitWords(hereLabel(ctx.settings.city)).joinToString(" ")
    // "na zona rural de Monte Carmelo", "é em Uberlândia": não é o preço daqui.
    val outside = isSurelyOutside(text, active, ctx.settings.city) ||
        (cityAddedLater(text, active, ctx.settings.city) != null && ("em" in words || plain == doubt.name))
    // "sim, no centro" repete o bairro que o endereço já tem.
    val rest = words.filterNot { it in DOUBT_YES || it in DOUBT_YES_FILL || it in HERE_FILL }.joinToString(" ")
    val placeId = if (isPickup) state.draft.pickupPlaceId else state.draft.dropoffPlaceId
    val samePlace = placeId.isNotBlank() && (words.firstOrNull() == "sim" || "aqui" in words) && active.any { it.id == placeId && splitWords(it.name).joinToString(" ") == rest }
    val yes = !outside && (samePlace || number == 1 || saysYesPolitely(text) || NOT_A_CITY.containsMatchIn(plain) ||
        (words.any { it in DOUBT_YES || it == "aqui" } && words.all { it in DOUBT_YES || it in DOUBT_YES_FILL || it == "aqui" || it == "fica" }) ||
        (plain.endsWith(here) && splitWords(plain.removeSuffix(here)).all { it in DOUBT_YES || it in DOUBT_YES_FILL || it in HERE_FILL }))
    val no = !yes && (number == 2 || OTHER_CITY_ANSWER.containsMatchIn(plain) || outside || words.firstOrNull() in DOUBT_NO)
    fun moved(address: String, placeId: String? = null) = state.draft.let { d ->
        if (isPickup) d.copy(pickup = address, pickupPlaceId = placeId ?: d.pickupPlaceId) else d.copy(dropoff = address, dropoffPlaceId = placeId ?: d.dropoffPlaceId)
    }
    val checkDropoff = !isPickup || state.draft.dropoff.isNotBlank()
    if ('?' !in text) {
        if (yes) {
            val next = state.copy(draft = moved(confirmHere(asked, ctx.settings.city)), misses = 0)
            return advanceOrder(next, ctx, checkPickupArea = isPickup, checkDropoffArea = checkDropoff)
        }
        if (no) return advanceOrder(state.copy(misses = 0), ctx, checkDropoffArea = isPickup && checkDropoff)
        val listed = findUniquePlace(text, active)
        val area = listed?.name ?: text.trim().takeIf { areaSaidIn(it, ctx.settings.city) != null && doubtfulArea(it, active, ctx.settings.city) == null }
        if (area != null && state.misses == 0 && !isSurelyOutside(text, active, ctx.settings.city)) {
            val next = state.copy(draft = moved(writeArea(asked, area, active, ctx.settings.city), listed?.id), misses = 1)
            val address = if (isPickup) next.draft.pickup else next.draft.dropoff
            // O bairro ao lado já tira a dúvida do nome da rua.
            if (doubtfulArea(address, active, ctx.settings.city) == null) {
                return advanceOrder(next.copy(misses = 0), ctx, checkPickupArea = isPickup, checkDropoffArea = checkDropoff)
            }
            return TalkTurn(state = next, reply = areaQuestion(address, ctx))
        }
    }
    return handleAreaAnswer(state, text, ctx, isPickup, doubt)
}

/** A tela "O bairro é Esperança?" ou "Santa Luzia é bairro daqui?". O que não for resposta clara volta a perguntar, até chamar a atendente. */
private fun handleDoubtfulArea(state: TalkState, text: String, asked: String, doubt: DoubtfulArea, ctx: TalkContext, isPickup: Boolean): TalkTurn {
    val checkDropoff = isPickup && state.draft.dropoff.isNotBlank()
    if (doubt.placeHere) return handlePlaceHere(state, text, asked, doubt, ctx, isPickup)
    fun withAddress(address: String) =
        state.copy(draft = if (isPickup) state.draft.copy(pickup = address) else state.draft.copy(dropoff = address), misses = 0)

    // O sim a esta pergunta já confirma o bairro: "Bairro X, certo?" não vem depois.
    // Só repetir o nome ("é socorro") não é o sim: aí ela vem.
    fun confirmed(onlyRepeated: Boolean): TalkState {
        val address = confirmArea(asked, doubt.name)
        return withAddress(address).let { if (onlyRepeated) it else it.copy(draft = it.draft.withConfirmedArea(areaSaidIn(address, ctx.settings.city) ?: doubt.name)) }
    }

    val number = parseMenuNumber(text)
    val words = splitWords(text).dropWhile { it == "o" }
    val plain = words.joinToString(" ")
    val otherCity = OTHER_CITY_ANSWER.containsMatchIn(plain) && !NOT_A_CITY.containsMatchIn(plain)
    val saidNo = words.firstOrNull() in DOUBT_NO
    val onlyNo = saidNo && words.all { it in DOUBT_NO || it in DOUBT_NO_FILL }
    val repeated = plain.removePrefix("sim ").removePrefix("e ").removePrefix("o ").removePrefix("bairro ") == doubt.name
    // "Ok" não responde "é bairro daqui ou outra cidade?".
    val yes = number == 1 || saysYesPolitely(text) || (doubt.maybeCity && NOT_A_CITY.containsMatchIn(plain)) || (!doubt.maybeCity && isClearYes(text)) || (words.any { it in DOUBT_YES } && words.all { it in DOUBT_YES || it in DOUBT_YES_FILL }) ||
        (repeated && (words.first() in setOf("sim", "bairro", "e") || !doubt.maybeCity))

    return when {
        '?' in text -> handleAreaAnswer(state, text, ctx, isPickup, doubt)
        yes && NOT_A_CITY.containsMatchIn(plain) -> advanceOrder(confirmed(onlyRepeated = false), ctx, checkDropoffArea = checkDropoff)
        doubt.maybeCity && (number == 2 || otherCity || onlyNo) -> advanceOrder(state.copy(misses = 0), ctx, checkDropoffArea = checkDropoff)
        number == 2 || onlyNo -> withAddress(denyArea(asked, doubt.name)).let { TalkTurn(state = it, reply = askAreaPrompt(asked)) }
        yes && !otherCity -> advanceOrder(confirmed(onlyRepeated = repeated && words.first() != "sim"), ctx, checkDropoffArea = checkDropoff)
        // "não, é vila nova": já corrige na mesma mensagem.
        saidNo -> {
            val rest = text.substring(wordSpans(text).first { it.plain in DOUBT_NO }.end).trimStart(' ', ',', '.', ';', '!', '-').replace(AREA_IS, "")
            val next = if (doubt.maybeCity) state else withAddress(denyArea(asked, doubt.name))
            handleAreaAnswer(next, rest, ctx, isPickup, doubt = doubt.takeIf { it.maybeCity })
        }
        else -> {
            // Disse outro bairro no lugar do sim: o nome solto fica só como referência.
            val named = !doubt.maybeCity && (areaSaidIn(text, ctx.settings.city) != null || findUniquePlace(text, activePlaces(ctx.places)) != null)
            handleAreaAnswer(if (named) withAddress(denyArea(asked, doubt.name)) else state, text, ctx, isPickup, doubt)
        }
    }
}

/** O bairro como a pessoa escreveu, sem a hora, o troco, a volta ou o destino que vieram na mesma mensagem. */
private fun writtenArea(text: String, u: Understanding, hasWhen: Boolean, ctx: TalkContext, placeNames: List<String>): String {
    val said = if (hasWhen) RideUnderstanding.withoutWhen(text, ctx.now, ctx.settings.zoneId) else text
    val clean = stripRoundTripClause(stripChangeClause(stripLeadingGreeting(said, placeNames)))
    val area = if (u.dropoff == null) clean else splitPickupAndDropoff(clean)?.first ?: u.pickup?.text.orEmpty()
    val start = AREA_ANSWER_START.find(area)?.range?.last?.plus(1) ?: 0
    return RideUnderstanding.address(area.substring(start), emptyList()).text
}

/** "É no", "fica lá no", "aqui na": só o nome depois disso é o bairro. */
private val AREA_ANSWER_START = Regex("^\\s*(?:(?:(?:é|e|eh|fica|aqui|aki|lá|la|ali)\\s+)+(?:no|na)\\s+(?=\\S)|(?:(?:é|e|eh|fica|aqui)\\s+)?(?:(?:no|na|o|a)\\s+)?(?=\\S))", RegexOption.IGNORE_CASE)

private const val WHERE_NOW = "(?:saindo|saio|sair|partindo|to|estou|busca|buscar|pega|pegar|retira|retirar|motos?|mototaxi)" +
    "(?: (?:um|uma|o|a|meu|minha) [a-z]+)?(?: (?:aqui|agora|hoje|cedo|ja|la))* (?:de|do|da|dos|das|no|na|nos|nas|em)(?: [oa])?"
private val SAYS_WHERE_NOW = Regex("\\b$WHERE_NOW\\b")

/**
 * Depois de dada a busca, só outra busca dita com todas as letras a troca: lugar de verdade logo depois de "to no", "saindo da",
 * "me busca na". "To na porta" e "sorveteria do centro" não trocam. Cidade ou roça vale sempre: não pode sumir e virar preço normal.
 */
private fun saysNewPickup(text: String, said: FoundPlace, ctx: TalkContext): Boolean {
    val words = splitWords(text).joinToString(" ")
    if (!SAYS_WHERE_NOW.containsMatchIn(words)) return false
    val city = ctx.settings.city
    if (isSurelyOutside(said.text, ctx.places, city) || doubtfulArea(said.text, ctx.places, city)?.maybeCity == true) return true
    val name = Regex.escape(splitWords(said.text).joinToString(" "))
    return RideUnderstanding.isClearPlace(said) && Regex("\\b$WHERE_NOW $name\\b").containsMatchIn(words)
}

private val BEFORE_AREA = setOf("no", "na", "em", "e", "eh", "fica", "bairro", "o", "a", "aqui", "la")

private fun startsWithName(text: String, name: String): Boolean {
    val words = splitWords(name)
    return splitWords(text).dropWhile { it in BEFORE_AREA }.take(words.size) == words
}

/** "To no centro" não apaga a "Rua C 30, Centro" que já foi dita. */
internal fun isInside(said: String, address: String): Boolean =
    " ${splitWords(address).joinToString(" ")} ".contains(" ${splitWords(said).joinToString(" ")} ")

private fun detailNoted(detail: String) = if (detail.isEmpty()) "📍 *A busca já está anotada.*" else "📍 *Anotei na busca: $detail.*"

/** A parada pedida depois do destino entra junto dele, para o motoqueiro ver, e o valor fica com a atendente. */
internal fun noteStop(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val stop = text.trim(' ', '.', ',', ';', '!')
    val (extras, u) = withExtrasOf(state.draft, text, ctx)
    val draft = if (hasStop(extras.dropoff) && isInside(stop, extras.dropoff)) extras else extras.copy(dropoff = withStop(extras.dropoff, stop))
    whenStillOpen(state, draft, u, ctx)?.let { return it }
    return advanceOrder(state.copy(draft = draft, shownPriceCents = null, misses = 0), ctx, prefix = STOP_NOTED)
}

/** A frase troca a busca com todas as letras ("me busca na rua B 10"): não há o que perguntar. */
internal fun replacesPickup(text: String, u: Understanding, draft: RideDraft, ctx: TalkContext): Boolean {
    val said = u.pickup ?: return false
    if (isInside(said.text, draft.pickup) || !saysNewPickup(text, said, ctx)) return false
    val words = splitWords(said.text)
    val fully = said.place != null && splitWords(said.place.name) == words && isInside(said.text, text)
    return fully || (words.first() in STREET_WORDS && words.size >= 2) || isSurelyOutside(said.text, ctx.places, ctx.settings.city)
}

/** "Não achei na lista": "lista" é quase "Vista", e não pode virar a Boa Vista. */
private val NOT_ON_LIST = Regex("^(?:[a-z]+ ){0,4}(?:nao|n|num|nem) (?:[a-z]+ ){0,3}(?:na|nessa|dessa|da|essa) (?:lista|opcao|opcoes)(?: [a-z]+){0,3}$")

private val STREET_WORDS = setOf("rua", "r", "av", "avenida", "travessa", "alameda", "praca", "beco", "viela")

/** [askWhich] = falso quando a pessoa acabou de responder a essa pergunta e o resto da frase volta para ser lido. */
internal fun handleAskDropoff(state: TalkState, text: String, ctx: TalkContext, askWhich: Boolean = true): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    if (state.draft.pickup.isNotBlank() && askWhich) {
        pickupDetail(text, ctx)?.let { said ->
            val noted = state.copy(draft = state.draft.withPickupDetail(said.detail))
            return if (said.rest.isEmpty()) repeatQuestion(noted, ctx, detailNoted(said.detail)) else handleAskDropoff(noted, said.rest, ctx)
        }
    }
    if (state.draft.dropoff.isNotBlank() && isStopOnly(text)) return noteStop(state, text, ctx)

    val active = activePlaces(ctx.places)
    val placeNames = active.map { it.name }
    handleMidFlowSmallTalk(state, text, ctx, names = placeNames, yesCounts = true)?.let { return it }

    if (NOT_ON_LIST.matches(splitWords(text).joinToString(" "))) return notUnderstood(state, ctx)
    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    handleOtherWish(state, text, u, ctx)?.let { return it }
    val extraChange = u.changeForCents ?: extractChangeFallback(text)
    val extraAt = validateScheduled(u.scheduledAt, ctx).validAt
    if (extraAt != null) newHourOnly(state, text, extraAt, ctx)?.let { return it }
    val extraBikes = u.bikes ?: RideUnderstanding.bikes(text)
    if (extraBikes != null && extraBikes > MAX_BIKES) return tooManyBikesReply()

    if (askWhich && (u.dropoff == null || !replacesPickup(text, u, state.draft, ctx))) whichDoubt(state, text, ctx, askDetail = true)?.let { return askWhich(state, it, text, ctx) }

    val isRoundTrip = u.roundTrip || looksLikeRoundTrip(text)
    val said = if (extraAt != null) RideUnderstanding.withoutWhen(text, ctx.now, ctx.settings.zoneId) else text
    val withoutChange = stripChangeClause(stripLeadingGreeting(said, placeNames))
    val spokenCandidate = stripRoundTripClause(withoutChange).ifBlank { withoutChange }
    val onlyPlace = stopIsDropoff(spokenCandidate)
    val addressCandidate = onlyPlace ?: spokenCandidate

    // Em "mercado do zé na vila nova" a frase inteira é o destino, não só o que vem depois do "na".
    val wholeIsPlace = startsWithPlaceName(addressCandidate) && splitWords(addressCandidate).none { it in setOf("para", "pra", "pro", "ate") }
    val withStop = !isRoundTrip && hasStop(addressCandidate)
    // "Tô no hospital, vou pro Centro, passa na padaria antes": a parada não esconde a busca nova.
    val stopAndPickup = withStop && askWhich && u.dropoff != null && replacesPickup(text, u, state.draft, ctx)
    val dropoffFound = if (stopAndPickup && hasStop(u.dropoff?.text.orEmpty())) {
        FoundPlace(u.dropoff?.text.orEmpty(), null)
    } else if (withStop) {
        // Com parada, vale a frase inteira: o destino sozinho daria o preço de ir direto.
        FoundPlace(DROPOFF_START.replace(addressCandidate, "").trim().replaceFirstChar { it.uppercase() }, null)
    } else if (onlyPlace == null && u.dropoff != null && !looksLikeRoundTrip(u.dropoff.text) && !wholeIsPlace) {
        u.dropoff
    } else {
        if (!isValidOpenText(addressCandidate, placeNames)) return notUnderstood(state, ctx)
        RideUnderstanding.address(addressCandidate, active)
    }
    if (!isValidOpenText(dropoffFound.text, placeNames)) return notUnderstood(state, ctx)
    // "Traz troco pra 20 pfv", "vou pagar no pix, tá": é recado. Anota o que der e pergunta o destino de novo.
    if (dropoffFound.place == null && !withStop && saysNoPlace(dropoffFound.text)) {
        val noted = applyExtras(state.draft, extraChange, extraBikes, null, isRoundTrip, extraAt)
        return if (noted == state.draft) notUnderstood(state, ctx) else repeatQuestion(state.copy(draft = noted), ctx, "👍 *Anotei.*")
    }
    // Frase que não deu para dividir: pergunta um endereço de cada vez, em vez de juntar os dois num só. Uma vez só.
    if (state.misses == 0 && leftUndivided(dropoffFound.text) && !hasStop(dropoffFound.text)) return notUnderstood(state, ctx, customReply = ONLY_DROPOFF)
    // "Vou pra boa vista saindo da vila nova" troca a busca; "sorveteria do centro na boa vista" é só o nome do destino.
    val newPickup = u.pickup?.takeIf {
        (dropoffFound === u.dropoff || stopAndPickup) && !isInside(it.text, state.draft.pickup) && saysNewPickup(text, it, ctx)
    }

    val newDraft = applyExtras(
        state.draft.copy(
            pickup = newPickup?.text ?: state.draft.pickup,
            pickupPlaceId = if (newPickup != null) newPickup.place?.id.orEmpty() else state.draft.pickupPlaceId,
            pickupFromLast = state.draft.pickupFromLast && newPickup == null,
            dropoff = dropoffFound.text,
            dropoffPlaceId = dropoffFound.place?.id.orEmpty(),
            roundTrip = state.draft.roundTrip || isRoundTrip,
        ),
        extraChange = extraChange,
        extraBikes = extraBikes,
        extraDropoff = null,
        extraRoundTrip = isRoundTrip,
        extraAt = extraAt,
    )
    whenStillOpen(state, newDraft, u, ctx)?.let { return it }

    if (isRoundTrip && !state.draft.roundTrip) {
        val next = state.copy(step = TalkStep.ROUND_TRIP, draft = newDraft, misses = 0)
        return TalkTurn(state = next, reply = roundTripPrompt(newDraft.dropoff))
    }

    val changePrefix = extraChange?.let { "💵 *Anotei: troco para ${formatChangeMoney(it)}.*" } ?: if (withStop) STOP_NOTED else null
    if (!newDraft.roundTrip && !withStop && needsArea(newDraft.dropoff, newDraft.dropoffPlaceId, ctx)) {
        val next = state.copy(step = TalkStep.ASK_DROPOFF_AREA, draft = newDraft, misses = 0)
        return TalkTurn(state = next, reply = areaQuestion(newDraft.dropoff, ctx, changePrefix))
    }
    return advanceOrder(state.copy(draft = newDraft, misses = 0), ctx, prefix = changePrefix)
}

private val DROPOFF_START = Regex("^\\s*(?:(?:eu|quero|queria|preciso|vou|ir|me leva|leva|é|eh|pra|para|pro|ate|até|o|a|no|na)\\s+)+", RegexOption.IGNORE_CASE)

internal fun handleParcelWhat(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }

    if (isForbiddenParcel(text)) return forbiddenParcelReply(ctx)
    handleOtherWish(state, text, RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day), ctx)?.let { return it }
    val candidate = stripLeadingGreeting(text)
    if (!isValidOpenText(candidate)) return notUnderstood(state, ctx)

    val what = cleanParcelWhat(candidate)
    if (what.isEmpty()) return notUnderstood(state, ctx)
    val newDraft = state.draft.copy(kind = RideKind.PARCEL, parcelWhat = what)
    return advanceOrder(state.copy(draft = newDraft, misses = 0), ctx)
}

internal fun handleParcelReceiver(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }

    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    // "Chamar a secretária Rosa" é quem recebe; "quero falar com a secretária" não é.
    if (u.intent != Understanding.Intent.ATTENDANT || wordsOf(text).any { it in WISH_WORDS }) {
        handleOtherWish(state, text, u, ctx)?.let { return it }
    }
    val candidate = stripLeadingGreeting(text).trim(' ', ',', '.', '!')
    if (!isValidOpenText(candidate)) return notUnderstood(state, ctx)
    val formatted = if (candidate.all { it.isLowerCase() || !it.isLetter() }) {
        candidate.replaceFirstChar { it.uppercase(Locale.ROOT) }
    } else {
        candidate
    }
    val newDraft = state.draft.copy(parcelReceiver = formatted)
    return advanceOrder(state.copy(draft = newDraft, misses = 0), ctx)
}

internal fun handleParcelPayer(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    val action = matchOption(text, parcelPayerOptions())
    if (action == null) {
        handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
        return notUnderstood(state, ctx)
    }
    val payer = when (action) {
        ParcelPayerAction.SENDER -> ParcelPayer.SENDER
        ParcelPayerAction.RECEIVER -> ParcelPayer.RECEIVER
    }
    return advanceOrder(state.copy(draft = state.draft.copy(parcelPayer = payer), misses = 0), ctx)
}

internal fun handleAskWhen(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }

    val plain = normalizePlain(stripLeadingGreeting(text))
    if (plain in NOW_WORDS && !(asksNow(text) && state.draft.scheduledAt != null)) {
        return if (Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)) {
            advanceOrder(state.copy(draft = state.draft.copy(scheduledAt = null), misses = 0), ctx)
        } else {
            val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
            val openInfo = nextOpen?.let {
                val (line, _) = formatOpeningLabel(it, ctx.now, ctx.settings.zoneId)
                "\n🕕 $line"
            }.orEmpty()
            TalkTurn(
                state = state,
                reply = "🕕 *A base está fechada agora.*$openInfo\nEscolha um horário depois da abertura.",
            )
        }
    }

    val active = activePlaces(ctx.places)
    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    val whenRead = WhenReader.read(text, ctx.now, ctx.settings.zoneId, ctx.day)
    val at = whenRead?.at ?: u.scheduledAt
    val unclear = whenRead?.unclear == true || (at == null && u.whenUnclear)

    if (unclear) {
        return notUnderstood(
            state,
            ctx,
            customReply = "🤔 *Não ficou claro o dia e a hora.*\n" +
                "Diga o dia e se é de manhã, tarde ou noite (por exemplo: *hoje às 17:30* ou *amanhã 7 da manhã*).",
        )
    }
    if (at == null) {
        handleOtherWish(state, text, u, ctx)?.let { return it }
        return notUnderstood(state, ctx)
    }

    val check = validateScheduled(at, ctx)
    if (check.rejectedReason != null) {
        return TalkTurn(
            state = state.copy(misses = 0),
            reply = "${check.rejectedReason}\nEscolha outro horário para marcar.",
        )
    }

    val validAt = check.validAt!!
    var newDraft = state.draft.copy(scheduledAt = validAt)
    if (newDraft.pickup.isBlank()) {
        val (p, pid, fromLast) = resolvePickupFromUnderstanding(u, ctx)
        if (p.isNotBlank()) newDraft = newDraft.copy(pickup = p, pickupPlaceId = pid, pickupFromLast = fromLast)
    }
    if (newDraft.dropoff.isBlank() && u.dropoff != null) {
        newDraft = newDraft.copy(dropoff = u.dropoff.text, dropoffPlaceId = u.dropoff.place?.id.orEmpty())
    }
    val extraChange = u.changeForCents ?: extractChangeFallback(text)
    if (extraChange != null) newDraft = newDraft.copy(changeForCents = extraChange)

    val prefix = if (state.editing) null else "📅 *${formatScheduled(validAt, ctx.now, ctx.settings.zoneId)}.*"
    return advanceOrder(
        state.copy(draft = newDraft, misses = 0),
        ctx,
        prefix = prefix,
        checkPickupArea = newDraft.dropoff.isBlank() || newDraft.dropoffPlaceId.isBlank(),
        checkDropoffArea = true,
    )
}

/** Com a data marcada, "às 18h" sozinho na pergunta do endereço troca a hora, e a pergunta volta. */
private fun newHourOnly(state: TalkState, text: String, at: Long, ctx: TalkContext): TalkTurn? {
    if (state.draft.scheduledAt == null || !saysOnlyWhen(text, ctx)) return null
    return repeatQuestion(state.copy(draft = state.draft.copy(scheduledAt = at)), ctx, "📅 *${formatScheduled(at, ctx.now, ctx.settings.zoneId)}.*")
}

internal data class ScheduledCheck(val validAt: Long? = null, val rejectedReason: String? = null)

internal fun validateScheduled(at: Long?, ctx: TalkContext): ScheduledCheck {
    if (at == null) return ScheduledCheck()
    if (at <= ctx.now) return ScheduledCheck(rejectedReason = "⏰ *Esse horário já passou.*")
    if (!Hours.isOpen(ctx.hours, ctx.settings.zoneId, at)) {
        val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, at)
            ?: Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
        val openLine = nextOpen?.let {
            val (line, _) = formatOpeningLabel(it, ctx.now, ctx.settings.zoneId)
            "\n🕕 $line"
        }.orEmpty()
        return ScheduledCheck(rejectedReason = "🕕 *Nesse horário a base está fechada.*$openLine")
    }
    return ScheduledCheck(validAt = at)
}

internal fun resolvePickupFromUnderstanding(u: Understanding, ctx: TalkContext): Triple<String, String, Boolean> {
    val active = activePlaces(ctx.places)
    if (u.pickupIsHome && ctx.passenger.lastPickup.isNotBlank()) {
        val placeId = activePlaceById(ctx.passenger.lastPickupPlaceId, active)?.id
            ?: placeIdFromSearch(ctx.passenger.lastPickup, active)
        return Triple(ctx.passenger.lastPickup, placeId, true)
    }
    if (u.pickup != null) {
        return Triple(u.pickup.text, u.pickup.place?.id.orEmpty(), false)
    }
    return Triple("", "", false)
}

internal fun applyExtras(
    draft: RideDraft,
    extraChange: Long?,
    extraBikes: Int?,
    extraDropoff: FoundPlace?,
    extraRoundTrip: Boolean,
    extraAt: Long?,
): RideDraft = draft.copy(
    scheduledAt = extraAt ?: draft.scheduledAt,
    changeForCents = extraChange ?: draft.changeForCents,
    bikes = extraBikes ?: draft.bikes,
    dropoff = extraDropoff?.text ?: draft.dropoff,
    dropoffPlaceId = if (extraDropoff != null) extraDropoff.place?.id.orEmpty() else draft.dropoffPlaceId,
    roundTrip = draft.roundTrip || extraRoundTrip,
)

/** Hora, troco e número de motos ditos no meio de outra resposta. */
internal fun withSaidExtras(draft: RideDraft, text: String, ctx: TalkContext): RideDraft {
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    val bikes = (u.bikes ?: RideUnderstanding.bikes(text))?.takeIf { it <= MAX_BIKES }
    return applyExtras(draft, u.changeForCents ?: extractChangeFallback(text), bikes, null, u.roundTrip, validateScheduled(u.scheduledAt, ctx).validAt)
}

internal fun extractChangeFallback(text: String): Long? {
    val plain = normalizePlain(text)
    if ("troco" !in plain) return null
    val after = plain.substringAfter("troco").trim()
    return if (after.isNotEmpty()) RideUnderstanding.money(after) else null
}

internal fun stripChangeClause(text: String): String =
    CHANGE_CLAUSE.replace(text, "").trim(' ', ',', '.', ';', '!', '?')

internal fun stripRoundTripClause(text: String): String =
    ROUND_TRIP_CLAUSE.replace(text, "").trim(' ', ',', '.', ';', '!', '?')

internal fun looksLikeRoundTrip(text: String): Boolean {
    val plain = normalizePlain(text)
    return "ida e volta" in plain || ("espera" in plain && "volta" in plain) || "esperar e voltar" in plain
}

internal fun splitPickupAndDropoff(text: String): Pair<String, String>? {
    val match = DROPOFF_SPLIT.find(text) ?: return null
    val before = text.substring(0, match.range.first).trim(' ', ',', '.', ';')
    val after = match.groupValues[1].trim(' ', ',', '.', ';', '!', '?')
    return if (before.isNotEmpty() && after.isNotEmpty()) before to after else null
}

internal fun splitSimplePair(text: String): Pair<String, String>? {
    val match = SIMPLE_TO_SPLIT.find(text) ?: return null
    val before = match.groupValues[1].trim(' ', ',', '.', ';')
    val after = match.groupValues[2].trim(' ', ',', '.', ';', '!', '?')
    return if (before.isNotEmpty() && after.isNotEmpty()) before to after else null
}

internal fun findUniquePlace(text: String, places: List<Place>): Place? =
    (PlaceSearch.find(text, places) as? PlaceSearch.Match.One)?.place

internal fun placeIdFromSearch(text: String, places: List<Place>): String =
    findUniquePlace(text, places)?.id.orEmpty()

internal fun appendAreaIfMissing(address: String, areaName: String): String {
    val normAddr = normalizePlain(address)
    val normArea = normalizePlain(areaName)
    if (normArea.isEmpty() || normArea in normAddr) return address
    return "$address, $areaName"
}
