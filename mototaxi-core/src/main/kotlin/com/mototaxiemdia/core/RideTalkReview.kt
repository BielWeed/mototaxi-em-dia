package com.mototaxiemdia.core

private val PRICE_PAIR_SPLIT = Regex("(?i)\\b(?:do|da|de)\\s+(.+?)\\s+$NOT_AFTER_REFERENCE(?:para|pra|pro|ate|até)\\s+(.+)$")
/** "No" e "na" só separam quando a pergunta não tem "pra": "quanto é do centro na boa vista". */
private val PRICE_PAIR_LOOSE = Regex("(?i)\\b(?:do|da|de)\\s+(.+?)\\s+(?:no|na)\\s+(.+)$")

internal fun handleReview(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val options = reviewOptions(state.draft, state.shownPriceCents)
    // O "ok" logo depois de "não entendi" ou "não consigo ouvir áudio" pode ser só para esse aviso: o resumo volta. O número confirma.
    if (state.misses > 0 && parseMenuNumber(text) == null && isClearYes(text)) {
        val clean = state.copy(misses = 0)
        val (reply, effects) = screenPromptFor(clean, ctx)
        return TalkTurn(state = clean, reply = reply, effects = effects)
    }
    // Checa opções da tela antes de comandos globais para que "Mandar para a atendente" grave QUOTE.
    // "Quero marcar pra amanhã às 8h" já traz a data: quem lê é o leitor de datas, e não a opção de marcar.
    val dated = parseMenuNumber(text) == null && WhenReader.read(text, ctx.now, ctx.settings.zoneId, ctx.day)?.at != null
    matchOption(text, options, FirstOption.CLEAR_YES)?.takeUnless { it == ReviewAction.SCHEDULE && dated }?.let { action ->
        return executeReviewAction(state, action, ctx)
    }

    handleGlobalCommand(state, text, ctx)?.let { return it }

    // "Tô no mercado" completa a busca e o resumo volta: a rua que a pessoa deu não some.
    pickupDetail(text, ctx)?.takeIf { it.rest.isEmpty() }?.let { said ->
        return advanceOrder(state.copy(draft = state.draft.withPickupDetail(said.detail), shownPriceCents = null, misses = 0), ctx)
    }

    withoutStop(state.draft.dropoff, text)?.let { direct ->
        return advanceOrder(state.copy(draft = state.draft.copy(dropoff = direct), shownPriceCents = null, misses = 0), ctx, checkDropoffArea = true)
    }
    if (isStopOnly(text)) return noteStop(state, text, ctx)
    val u = withoutRemark(RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day), text, ctx)
    if (!isRemark(text, ctx) && !replacesPickup(text, u, state.draft, ctx)) whichDoubt(state, text, ctx, askDetail = false)?.let { return askWhich(state, it, text, ctx) }
    val extraChange = u.changeForCents ?: extractChangeFallback(text)
    val corrected = correctedDraft(state.draft, u, extraChange, ctx)
    whenStillOpen(state.copy(editing = true), corrected ?: state.draft, u, ctx)?.let { return it }
    if (u.intent == Understanding.Intent.ATTENDANT) return callAttendant(state, ctx)
    if (u.intent == Understanding.Intent.CANCEL) return handleCancelCommand(state, ctx)
    if (corrected != null) {
        // O resumo volta com o que mudou: nada é gravado sem a pessoa confirmar de novo.
        // Endereço novo passa pelas mesmas perguntas do primeiro: "vou pra Santa Luzia" é bairro daqui ou outra cidade?
        return advanceOrder(
            state.copy(draft = corrected, shownPriceCents = null, misses = 0),
            ctx,
            checkPickupArea = u.pickup != null,
            checkDropoffArea = u.dropoff != null,
        )
    }
    // "Ah, é em Uberlândia", com o valor já na tela: o valor não vale mais.
    if ('?' !in text) {
        cityAddedLater(text, activePlaces(ctx.places), ctx.settings.city)?.let { city ->
            val newDraft = state.draft.copy(dropoff = "${state.draft.dropoff}, $city", dropoffPlaceId = "")
            return advanceOrder(state.copy(draft = newDraft, shownPriceCents = null, misses = 0), ctx, checkDropoffArea = true)
        }
    }
    if (extraChange != null) {
        val newDraft = state.draft.copy(changeForCents = extraChange)
        val next = state.copy(draft = newDraft, misses = 0)
        val prefix = "💵 *Anotei: troco para ${formatChangeMoney(extraChange)}.*"
        return TalkTurn(state = next, reply = reviewPrompt(newDraft, state.shownPriceCents, ctx, prefix = prefix))
    }

    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    if (isRemark(text, ctx)) return TalkTurn(state = state.copy(misses = 0), reply = reviewPrompt(state.draft, state.shownPriceCents, ctx, prefix = "📝 *Anotei o recado.*"))
    return notUnderstood(state, ctx)
}

private const val I_AM_WITH = "(?:to|tou|estou)(?: (?:aqui|esperando|indo|ja))* (?:de|com)"

/** Com o resumo na tela, "tô de blusa azul" e "é pra minha mãe" não trocam endereço: só lugar de verdade apaga a rua que a pessoa deu. */
private fun withoutRemark(u: Understanding, text: String, ctx: TalkContext): Understanding {
    if (isRemark(text, ctx)) return u.copy(pickup = null, dropoff = null)
    val city = ctx.settings.city
    val words = splitWords(text).joinToString(" ")
    val pickup = u.pickup?.takeIf {
        !Regex("\\b$I_AM_WITH ${Regex.escape(splitWords(it.text).joinToString(" "))}\\b").containsMatchIn(words) ||
            RideUnderstanding.isClearPlace(it) || isSurelyOutside(it.text, ctx.places, city) || doubtfulArea(it.text, ctx.places, city)?.maybeCity == true
    }
    return u.copy(pickup = pickup, dropoff = u.dropoff?.takeUnless { isForWhom(text) })
}

/** "Na verdade é pro hospital", com o resumo na tela. `null` = a frase não mudou endereço, hora nem motos. */
private fun correctedDraft(draft: RideDraft, u: Understanding, extraChange: Long?, ctx: TalkContext): RideDraft? {
    if (u.pickup == null && u.dropoff == null && u.bikes == null && u.scheduledAt == null) return null
    val bikes = u.bikes?.takeIf { it in 1..MAX_BIKES }
    val at = validateScheduled(u.scheduledAt, ctx).validAt
    val moved = applyExtras(draft, extraChange, bikes, u.dropoff, u.roundTrip, at)
    val pickup = u.pickup ?: return moved.takeIf { it != draft }
    return moved.copy(pickup = pickup.text, pickupPlaceId = pickup.place?.id.orEmpty(), pickupFromLast = false)
}

private fun executeReviewAction(state: TalkState, action: ReviewAction, ctx: TalkContext): TalkTurn = when (action) {
    ReviewAction.CONFIRM -> {
        val lateReason = state.draft.scheduledAt?.takeIf { it <= ctx.now }?.let { validateScheduled(it, ctx).rejectedReason }
        // Com o dia em aberto a corrida vai sem data: quem combina é a atendente, mesmo com a base fechada.
        val open = openWhen(state.draft) != null
        if (!isDraftComplete(state.draft, ctx)) {
            advanceOrder(state.copy(editing = true, misses = 0), ctx)
        } else if (lateReason != null && !open) {
            TalkTurn(
                state = state.copy(step = TalkStep.ASK_WHEN, editing = true, misses = 0),
                reply = "$lateReason\nEscolha outro horário para marcar.",
            )
        } else if (!open && state.draft.scheduledAt == null && !Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)) {
            val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
            val openInfo = nextOpen?.let {
                val (line, _) = formatOpeningLabel(it, ctx.now, ctx.settings.zoneId)
                "\n🕕 $line"
            }.orEmpty()
            TalkTurn(
                state = state.copy(step = TalkStep.ASK_WHEN, editing = true, misses = 0),
                reply = "🕕 *A base fechou agora.*$openInfo\n📅 Para qual dia e hora você quer marcar esta corrida?",
            )
        } else {
            val key = state.orderKey.ifBlank { ctx.newKey() }
            // Congela sempre o valor que o resumo mostrou, mesmo que a lista ou o horário tenha mudado.
            val draft = if (open) state.draft.copy(scheduledAt = null) else state.draft
            val price = state.shownPriceCents.takeUnless { open }
            val effect = TalkEffect.CreateRides(draft = draft, priceCents = price, orderKey = key)
            val reply = afterCreateReply(draft, price, emptyList(), ctx.freeDrivers, ctx)
            // Nenhuma lista numerada ficou na tela: um segundo "1" não pode escolher nada.
            TalkTurn(state = TalkState(step = TalkStep.START), reply = reply, effects = listOf(effect))
        }
    }

    ReviewAction.EDIT -> TalkTurn(
        state = state.copy(step = TalkStep.EDIT_MENU, misses = 0),
        reply = editMenuPrompt(state.draft),
    )

    ReviewAction.SCHEDULE -> TalkTurn(
        state = state.copy(step = TalkStep.ASK_WHEN, editing = true, misses = 0),
        reply = askWhenPrompt(),
    )

    ReviewAction.CANCEL -> abandonDraft(ctx)
}

internal fun handleEditMenu(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val options = editMenuOptions(state.draft)
    matchOption(text, options)?.let { action ->
        return executeEditAction(state, action, ctx)
    }
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

private fun executeEditAction(state: TalkState, action: EditAction, ctx: TalkContext): TalkTurn {
    // Preserva o rascunho atual durante a edição para que "voltar" restaure o resumo intacto.
    val base = state.copy(editing = true, shownPriceCents = null, misses = 0)
    return when (action) {
        EditAction.PARCEL_WHAT -> TalkTurn(state = base.copy(step = TalkStep.PARCEL_WHAT), reply = parcelWhatPrompt())
        EditAction.PICKUP -> TalkTurn(state = base.copy(step = TalkStep.ASK_PICKUP), reply = askPickupPrompt(base.draft, ctx))
        EditAction.DROPOFF -> TalkTurn(state = base.copy(step = TalkStep.ASK_DROPOFF), reply = askDropoffPrompt(base.draft))
        EditAction.PARCEL_RECEIVER -> TalkTurn(state = base.copy(step = TalkStep.PARCEL_RECEIVER), reply = parcelReceiverPrompt())
        EditAction.PARCEL_PAYER -> TalkTurn(state = base.copy(step = TalkStep.PARCEL_PAYER), reply = parcelPayerPrompt())
        EditAction.WHEN -> TalkTurn(state = base.copy(step = TalkStep.ASK_WHEN), reply = askWhenPrompt())
        EditAction.BACK -> enterReview(state.copy(editing = false, misses = 0), ctx)
    }
}

internal fun handleRoundTrip(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val options = roundTripOptions(state.draft.dropoff)
    matchOption(text, options)?.let { action ->
        return when (action) {
            RoundTripAction.SEND_ATTENDANT -> advanceOrder(
                state = state.copy(draft = state.draft.copy(roundTrip = true), misses = 0),
                ctx = ctx,
            )

            RoundTripAction.ONE_WAY -> {
                val oneWayDraft = state.draft.copy(roundTrip = false)
                advanceOrder(
                    state = state.copy(draft = oneWayDraft, misses = 0),
                    ctx = ctx,
                    checkDropoffArea = oneWayDraft.dropoff.isNotBlank() && oneWayDraft.dropoffPlaceId.isBlank(),
                )
            }

            RoundTripAction.SCHEDULE -> TalkTurn(
                state = state.copy(step = TalkStep.ASK_WHEN, draft = state.draft.copy(roundTrip = true), misses = 0),
                reply = askWhenPrompt(),
            )

            RoundTripAction.CANCEL -> abandonDraft(ctx)
        }
    }
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

internal fun handlePriceAsk(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    handleGlobalCommand(state, text, ctx)?.let { return it }
    val active = activePlaces(ctx.places)
    val placeNames = active.map { it.name }
    handleMidFlowSmallTalk(state, text, ctx, names = placeNames, yesCounts = true)?.let { return it }
    if (isLaughOnly(text)) return notUnderstood(state, ctx)

    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    return handlePriceFromUnderstanding(state, text, u, ctx)
}

internal fun handlePriceShown(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    val options = priceShownOptions(isOpen)
    matchOption(text, options)?.let { action ->
        return when (action) {
            PriceShownAction.ORDER -> {
                val nextDraft = state.draft.copy(kind = RideKind.PASSENGER, pickup = "", pickupFromLast = false)
                if (!isOpen) {
                    TalkTurn(state = TalkState(step = TalkStep.ASK_WHEN, draft = nextDraft), reply = askWhenPrompt())
                } else {
                    advanceOrder(TalkState(step = TalkStep.PRICE_SHOWN, draft = nextDraft), ctx)
                }
            }

            PriceShownAction.ATTENDANT -> callAttendant(state, ctx)
        }
    }
    handleGlobalCommand(state, text, ctx)?.let { return it }

    val active = activePlaces(ctx.places)
    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
    if (u.intent == Understanding.Intent.PRICE || (placeForQuestion(u.pickup, ctx, loose = false) != null && placeForQuestion(u.dropoff, ctx, loose = false) != null)) {
        return handlePriceFromUnderstanding(TalkState(step = TalkStep.PRICE_ASK), text, u, ctx)
    }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

private val PRICE_WORDS = setOf(
    "quanto", "quantos", "qto", "qnt", "qnto", "qual", "custa", "custaria", "custo", "cobra", "cobram", "cobrar", "fica", "ficaria", "sai", "sairia", "seria", "da",
    "e", "eh", "o", "a", "valor", "preco", "corrida", "moto", "mototaxi", "de", "do", "uma", "um", "ir", "pra", "para", "pro", "ate", "vc", "vcs", "voces", "voce", "ta", "esta",
    "por", "me", "diz", "fala", "saber", "queria", "quero", "gostaria", "tabela", "taxa", "oi", "ola", "bom", "boa", "dia", "tarde", "noite", "no", "na", "em", "que", "tao",
)

/** Tira o começo da pergunta ("quanto custa do centro" -> "centro"); null = não sobrou lugar nenhum. */
private fun hasPriceWord(text: String) =
    splitWords(text).any { it in setOf("quanto", "qto", "qnt", "qnto", "qual", "valor", "preco", "custa", "cobra", "cobram", "fica", "sai", "tabela", "taxa") }

private fun withoutPriceWords(part: String): String? {
    val spans = wordSpans(part)
    if (!hasPriceWord(part)) return part
    val first = spans.firstOrNull { it.plain !in PRICE_WORDS } ?: return null
    // "boa vista" começa com uma palavra de cumprimento: volta para pegar o nome inteiro.
    val start = spans.lastOrNull { it.end <= first.start }?.takeIf { it.plain in setOf("boa", "bom") } ?: first
    return part.substring(start.start)
}

/** Um lugar dito numa pergunta de preço: o da lista ou, sendo bairro da cidade, o preço normal. "Vila Nova" vira "Bairro ..." se preciso. */
private fun placeForQuestion(text: String, placeId: String, ctx: TalkContext, loose: Boolean): Place? {
    val active = activePlaces(ctx.places)
    // Na própria pergunta, só vale o que tem cara de bairro: "daqui", "uma entrega" ou "mais ou menos" não são lugares.
    if (!loose && placeId.isBlank() && areaSaidIn(text, ctx.settings.city) == null) return null
    val address = if (placeId.isBlank() && areaSaidIn(text, ctx.settings.city) == null) writeArea(text, text, active, ctx.settings.city) else text
    return pricedPlace(address, placeId, active, ctx.settings)
}

private fun placeForQuestion(found: FoundPlace?, ctx: TalkContext, loose: Boolean): Place? =
    found?.let { placeForQuestion(it.text, it.place?.id.orEmpty(), ctx, loose) }

private fun placeForQuestion(part: String, ctx: TalkContext, loose: Boolean): Place? {
    val active = activePlaces(ctx.places)
    return placeForQuestion(RideUnderstanding.address(stripLeadingGreeting(part, active.map { it.name }), active), ctx, loose)
}

/** O bairro que a pessoa já disse nesta pergunta, da lista ou não (fora da lista ele fica só no texto). */
internal fun knownPricePlace(draft: RideDraft, ctx: TalkContext): Place? =
    activePlaceById(draft.pickupPlaceId, ctx.places)
        ?: activePlaceById(draft.dropoffPlaceId, ctx.places)
        ?: draft.pickup.ifBlank { draft.dropoff }.ifBlank { null }?.let { pricedPlace(it, "", activePlaces(ctx.places), ctx.settings) }

private fun timesSaid(name: String, text: String): Int {
    val wanted = splitWords(name)
    return splitWords(text).windowed(wanted.size.coerceAtLeast(1)).count { it == wanted }
}

private fun samePlace(a: Place, b: Place) = a.id == b.id && a.name == b.name

/** "Quanto fica pra rua D 5, Boa Vista": o preço é o do bairro, mas a rua vai com o pedido. Só vale o texto que é mesmo um endereço dali. */
private fun fullAddress(place: Place, said: String?, ctx: TalkContext): String? = said?.takeIf {
    it.isNotBlank() && place.id.isNotBlank() && isInside(place.name, it) && !hasPriceWord(it) && !mixesPlaces(it) && !hasStop(it) && !twoPrices(it, ctx.places)
}

/** "Tô no Centro, quanto fica pra Boa Vista?": a pergunta no meio da frase esconde os dois lugares. */
private val PRICE_QUESTION = Regex(
    "\\b(?:(?:quanto|qto|qnt|qnto)\\s+(?:que\\s+)?(?:é|e|eh|fica|ficaria|custa|custaria|sai|sairia|dá|da|seria|cobra|cobram|(?:vc|voc[eê]s?|vcs)\\s+cobram?)|qual\\s+(?:é\\s+|e\\s+|eh\\s+)?(?:o\\s+)?(?:valor|pre[cç]o)(?:\\s+da\\s+corrida)?)(?!\\p{L})",
    RegexOption.IGNORE_CASE,
)

/** "Muda pra Boa Vista, quanto fica?" sem a pergunta, que não é parte do endereço. */
internal fun withoutQuestionText(text: String): String =
    PRICE_QUESTION.replace(text, " ").replace("?", " ").let(::collapseSpaces).trim(' ', ',').ifEmpty { text }

private fun withoutPriceQuestion(text: String, u: Understanding, ctx: TalkContext): Understanding {
    val asked = PRICE_QUESTION.find(text) ?: return u
    val rest = collapseSpaces(text.removeRange(asked.range).replace("?", " "))
    val said = RideUnderstanding.read(rest, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    return if (said.pickup != null && said.dropoff != null) u.copy(pickup = said.pickup, dropoff = said.dropoff) else u
}

internal fun handlePriceFromUnderstanding(state: TalkState, text: String, understood: Understanding, ctx: TalkContext): TalkTurn {
    val u = withoutPriceQuestion(text, understood, ctx)
    val active = activePlaces(ctx.places)
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    val existing = knownPricePlace(state.draft, ctx)
    val (rawA, rawB) = splitTwoPlaces(text)
    val partA = rawA?.let(::withoutPriceWords)
    val partB = rawB?.let(::withoutPriceWords)
    // Em "quanto custa pro centro" só há um lugar: "quanto custa" é a pergunta, não a origem.
    val pickupSaid = u.pickup?.takeIf { withoutPriceWords(it.text) != null }

    // Só a resposta a "Qual é o outro bairro?" aceita um nome solto ("batuque").
    val answering = state.step == TalkStep.PRICE_ASK && u.intent != Understanding.Intent.PRICE && '?' !in text && !hasPriceWord(text)
    if (u.roundTrip) {
        return TalkTurn(
            state = TalkState(step = TalkStep.PRICE_ASK),
            reply = "💰 *Ida e volta a atendente combina o valor com você.*\nEscreva *atendente* para falar com ela, ou informe dois bairros para saber só a ida.",
        )
    }

    var from = placeForQuestion(pickupSaid, ctx, answering)
    var to = placeForQuestion(u.dropoff, ctx, answering)
    if ((from == null || to == null) && partA != null && partB != null) {
        from = from ?: placeForQuestion(partA, ctx, answering)
        // Destino dito que não está na tabela não pode virar o próprio lugar da busca: "mercado do zé? tô no centro" não é Centro para Centro.
        to = to ?: placeForQuestion(partB, ctx, answering)?.takeUnless { found -> u.dropoff != null && from?.let { samePlace(it, found) } == true }
    }

    // O lugar dito uma vez só não é a busca e o destino ao mesmo tempo: "pro centro saindo do hospital" não é Hospital para Hospital.
    if (from != null && to != null && samePlace(from, to) && timesSaid(from.name, text) < 2) to = null

    // Conta como lugar o que tem preço ou é claramente outro lugar ("araguari"); o resto da frase não.
    fun isPlace(said: String?) = said != null &&
        (placeForQuestion(said, ctx, answering) != null || answering || cityAddedLater(said, active, ctx.settings.city) != null || isSurelyOutside(said, active, ctx.settings.city))
    val placesSaid = maxOf(listOf(pickupSaid?.text, u.dropoff?.text).count(::isPlace), listOf(partA, partB).count(::isPlace))
    if (from == null && to == null && placesSaid < 2) {
        // Só na resposta a "Qual é o outro bairro?" uma frase solta pode ser um bairro fora da lista.
        val answer = answering && splitWords(text).size <= 5
        to = findUniquePlace(stripLeadingGreeting(text, active.map { it.name }), active) ?: if (answer) placeForQuestion(text, ctx, loose = true) else null
    }

    // Disse um lugar só: junta com o que já tinha dito, ou pergunta o outro.
    val single = if (from == null) to else if (to == null) from else null
    if (single != null && placesSaid < 2) {
        when {
            existing != null && !samePlace(existing, single) -> {
                // "Quanto fica pra Boa Vista?" e depois "tô no Centro": a viagem é do Centro para Boa Vista, e não o contrário.
                val wasGoing = state.draft.run { dropoffPlaceId.isNotBlank() || dropoff.isNotBlank() }
                val back = if (wasGoing) u.dropoff == null else pickupSaid != null
                from = if (back) single else existing
                to = if (back) existing else single
            }
            ctx.settings.priceRule == PriceRule.DESTINATION && from == null -> from = single
            else -> {
                val known = when {
                    from == null && u.dropoff != null -> if (single.id.isNotBlank()) RideDraft(dropoffPlaceId = single.id, dropoff = fullAddress(single, u.dropoff.text, ctx).orEmpty()) else RideDraft(dropoff = single.name)
                    single.id.isNotBlank() -> RideDraft(pickupPlaceId = single.id)
                    else -> RideDraft(pickup = single.name)
                }
                val next = TalkState(step = TalkStep.PRICE_ASK, draft = known)
                return TalkTurn(state = next, reply = priceAskPrompt(next.draft, ctx))
            }
        }
    }

    if (from != null && to != null) {
        val draft = RideDraft(
            pickup = if (from.id.isBlank()) from.name else "",
            pickupPlaceId = from.id,
            dropoff = fullAddress(to, u.dropoff?.text, ctx) ?: fullAddress(to, state.draft.dropoff, ctx) ?: to.name,
            dropoffPlaceId = to.id,
        )
        val next = TalkState(step = TalkStep.PRICE_SHOWN, draft = draft)
        return TalkTurn(state = next, reply = priceShownPrompt(from, to, ctx, isOpen))
    }

    val hasAnyPlaceText = u.pickup != null || u.dropoff != null || partA != null ||
        (state.step == TalkStep.PRICE_ASK && isValidOpenText(text, active.map { it.name }))
    if (hasAnyPlaceText) {
        val next = TalkState(step = TalkStep.PRICE_ASK)
        return TalkTurn(
            state = next,
            reply = "💰 *Esse lugar não está na tabela de preços.*\n" +
                "A atendente combina o valor com você.\n" +
                "Escreva *atendente* para falar com ela, ou informe outros dois bairros.",
        )
    }

    val next = TalkState(step = TalkStep.PRICE_ASK)
    return TalkTurn(state = next, reply = priceAskPrompt(next.draft, ctx))
}

internal fun handleRideOpen(
    state: TalkState,
    text: String,
    ctx: TalkContext,
    menuWasShown: Boolean = true,
): TalkTurn {
    val group = primaryOpenGroup(ctx.openRides)
    val stay = if (menuWasShown) TalkStep.RIDE_OPEN else TalkStep.START
    // Só o que está gravado vale: se a base decidiu manter a corrida, o pedido de cancelamento acabou.
    val cancelAlreadyAsked = group.any { it.ride.cancelAskedAt != null }

    if (cancelAlreadyAsked && !isLaughOnly(text)) {
        val smallTalk = smallTalkOnly(text, yesCounts = true)
        if (smallTalk == SmallTalkKind.ACK || smallTalk == SmallTalkKind.THANKS || smallTalk == SmallTalkKind.GOODBYE) {
            return TalkTurn(
                state = state.copy(step = stay, misses = 0),
                reply = "👍 *Certo.* A atendente continua com você por aqui.",
            )
        }
    }

    val options = rideOpenOptions(cancelAlreadyAsked)
    if (parseMenuNumber(text) != null) {
        if (!menuWasShown) {
            val status = rideOpenStatus(ctx.openRides, ctx)
            return TalkTurn(state = state.copy(step = TalkStep.RIDE_OPEN), reply = status.text, effects = status.effects)
        }
        val action = matchOption(text, options) ?: return notUnderstood(state, ctx)
        return when (action) {
            RideOpenAction.ATTENDANT -> callAttendant(state, ctx)
            RideOpenAction.CANCEL -> handleCancelCommand(state, ctx)
        }
    }

    handleGlobalCommand(state, text, ctx)?.let { return it }
    if (isLaughOnly(text)) return notUnderstood(state, ctx)

    val active = activePlaces(ctx.places)
    val placeNames = active.map { it.name }
    val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)

    if (u.intent == Understanding.Intent.CANCEL) return handleCancelCommand(state, ctx)
    if (u.intent == Understanding.Intent.ATTENDANT) return callAttendant(state, ctx)
    if (u.intent == Understanding.Intent.ERASE) return openEraseConfirm(state, ctx)
    if (u.intent == Understanding.Intent.PRICE) return handlePriceFromUnderstanding(TalkState(step = TalkStep.PRICE_ASK), text, u, ctx)
    if (u.pickup == null && u.dropoff == null && group.isNotEmpty() && changesWhenOf(group.first().ride, text, ctx)) return callAttendant(state, ctx)
    if (asksForAnotherRide(text, u)) {
        return startOrderFromUnderstanding(TalkState(step = TalkStep.START), text, u, ctx, fromStart = true)
    }

    matchOption(text, options)?.let { action ->
        return when (action) {
            RideOpenAction.ATTENDANT -> callAttendant(state, ctx)
            RideOpenAction.CANCEL -> handleCancelCommand(state, ctx)
        }
    }

    if (u.intent == Understanding.Intent.WHERE_IS_IT) {
        val status = rideOpenStatus(ctx.openRides, ctx)
        return TalkTurn(state = state.copy(step = TalkStep.RIDE_OPEN, misses = 0), reply = status.text, effects = status.effects)
    }

    val smallTalk = smallTalkOnly(text, names = placeNames, yesCounts = true)
    if (smallTalk != null) {
        return when (smallTalk) {
            SmallTalkKind.GREETING, SmallTalkKind.ACK -> {
                val status = rideOpenStatus(ctx.openRides, ctx)
                TalkTurn(state = state.copy(step = TalkStep.RIDE_OPEN, misses = 0), reply = status.text, effects = status.effects)
            }

            SmallTalkKind.THANKS -> TalkTurn(
                state = state.copy(step = stay, misses = 0),
                reply = "😊 *Por nada!* Qualquer coisa, é só chamar.",
            )

            SmallTalkKind.GOODBYE -> TalkTurn(
                state = state.copy(step = stay, misses = 0),
                reply = "👋 *Até mais!* Qualquer coisa, é só chamar.",
            )
        }
    }

    return notUnderstood(state, ctx)
}

private val ORDER_WORDS = setOf(
    "quero", "queria", "preciso", "gostaria", "manda", "mandar", "mande", "pedir", "chama", "chamar", "marcar", "agendar",
    "outra", "outro", "mais", "nova", "novo",
)

/** Com corrida aberta, "tô na frente da padaria" é recado para quem vem buscar, e não um pedido novo. */
private fun asksForAnotherRide(text: String, u: Understanding): Boolean {
    val hasRoute = (u.pickup != null || u.pickupIsHome) && u.dropoff != null
    val named = u.intent == Understanding.Intent.RIDE || u.intent == Understanding.Intent.PARCEL
    return hasRoute || (named && (u.dropoff != null || wordsOf(text).any { it in ORDER_WORDS }))
}

internal fun handleCancelConfirm(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    if (state.cancelGroupKey.isEmpty()) return handleCancelChoice(state, text, ctx)
    val group = groupByKeyOrPrimary(ctx.openRides, state.cancelGroupKey)
    val first = group.first().ride
    val scheduled = first.status == RideStatus.SCHEDULED && first.scheduledAt != null
    val options = cancelConfirmOptions(scheduled)

    matchOption(text, options, FirstOption.EXACT)?.let { action ->
        return when (action) {
            CancelConfirmAction.YES -> {
                // Se o motoqueiro foi chamado entre a pergunta e o "sim", pede cancelamento à atendente.
                if (group.any { it.isBeingFetched() }) {
                    TalkTurn(
                        state = TalkState(step = TalkStep.START, cancelGroupKey = first.groupKey),
                        reply = driverAlreadyCalledCancelReply(group),
                        effects = listOf(TalkEffect.AskCancel(first.groupKey)),
                    )
                } else {
                    TalkTurn(
                        state = TalkState(step = TalkStep.START),
                        reply = "✅ *Corrida cancelada.*\nQuando precisar, é só chamar.",
                        effects = listOf(TalkEffect.CancelRides(first.groupKey)),
                    )
                }
            }

            CancelConfirmAction.NO -> {
                val kept = if (scheduled) {
                    "👍 *Certo, a corrida continua marcada.*"
                } else {
                    "👍 *Certo, sua corrida continua na lista.*"
                }
                TalkTurn(state = TalkState(step = TalkStep.START), reply = kept)
            }
        }
    }

    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

internal fun handleEraseConfirm(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val options = eraseConfirmOptions()
    matchOption(text, options, FirstOption.EXACT)?.let { action ->
        return when (action) {
            EraseConfirmAction.YES -> if (ctx.openRides.isNotEmpty()) {
                openEraseConfirm(state, ctx)
            } else {
                TalkTurn(
                    state = TalkState(step = TalkStep.START),
                    reply = "🔒 *Seus dados foram apagados.*\nQuando precisar, é só chamar.",
                    effects = listOf(TalkEffect.ErasePassenger),
                )
            }

            EraseConfirmAction.NO -> TalkTurn(
                state = TalkState(step = TalkStep.START),
                reply = "🔒 *Tudo bem, seus dados continuam guardados.*",
            )
        }
    }
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

internal fun handleGlobalCommand(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    val cmd = detectGlobalCommand(text) ?: return null
    return when (cmd) {
        GlobalCommand.ATTENDANT -> callAttendant(state, ctx)
        GlobalCommand.ERASE -> openEraseConfirm(state, ctx)
        GlobalCommand.MENU -> openMenuScreen(ctx)
        GlobalCommand.BACK -> goBack(state, ctx)
        GlobalCommand.CANCEL -> handleCancelCommand(state, ctx)
    }
}

internal fun handleCancelCommand(state: TalkState, ctx: TalkContext): TalkTurn {
    val inDraftFlow = state.step in setOf(
        TalkStep.ASK_NAME, TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA,
        TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.PARCEL_WHAT,
        TalkStep.PARCEL_RECEIVER, TalkStep.PARCEL_PAYER, TalkStep.ASK_WHEN,
        TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.ASK_WHICH,
        TalkStep.CONFIRM_AREA, TalkStep.PRICE_ASK, TalkStep.PRICE_SHOWN,
    )
    if (inDraftFlow) return abandonDraft(ctx)

    if (ctx.openRides.isEmpty()) {
        val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
        val next = TalkState(step = if (isOpen) TalkStep.MENU else TalkStep.CLOSED_MENU)
        val (prompt, effects) = screenPromptFor(next, ctx, prefix = "ℹ️ *Você não tem nenhuma corrida aberta agora.*")
        return TalkTurn(state = next, reply = prompt, effects = effects)
    }

    val groups = ctx.openRides.groupBy { it.ride.groupKey }
    if (groups.size > 1) {
        return TalkTurn(state = TalkState(step = TalkStep.CANCEL_CONFIRM), reply = cancelChoicePrompt(ctx))
    }
    return askToCancel(groups.values.first(), ctx)
}

/** Mais de uma corrida aberta: primeiro, qual delas. */
private fun handleCancelChoice(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    matchOption(text, cancelChoiceOptions(ctx))?.let { groupKey ->
        if (groupKey.isEmpty()) return TalkTurn(state = TalkState(step = TalkStep.START), reply = "👍 *Certo, nada foi cancelado.*")
        return askToCancel(ctx.openRides.filter { it.ride.groupKey == groupKey }, ctx)
    }
    handleGlobalCommand(state, text, ctx)?.let { return it }
    handleMidFlowSmallTalk(state, text, ctx, yesCounts = false)?.let { return it }
    return notUnderstood(state, ctx)
}

private fun askToCancel(group: List<OpenRide>, ctx: TalkContext): TalkTurn {
    val groupKey = group.first().ride.groupKey
    if (group.any { it.isBeingFetched() }) {
        return TalkTurn(
            state = TalkState(step = TalkStep.START, cancelGroupKey = groupKey),
            reply = driverAlreadyCalledCancelReply(group),
            effects = listOf(TalkEffect.AskCancel(groupKey)),
        )
    }
    return TalkTurn(
        state = TalkState(step = TalkStep.CANCEL_CONFIRM, cancelGroupKey = groupKey),
        reply = cancelConfirmPrompt(group, ctx),
    )
}

internal fun goBack(state: TalkState, ctx: TalkContext): TalkTurn {
    // Voltar da dúvida é ficar com o que já estava anotado.
    if (state.step == TalkStep.ASK_WHICH) return advanceOrder(state.copy(which = null, misses = 0), ctx)
    if (state.editing && state.step != TalkStep.ASK_PICKUP_AREA && state.step != TalkStep.ASK_DROPOFF_AREA) {
        // Endereço apagado no meio da troca: volta para a pergunta que falta, e não para um resumo vazio.
        return if (isDraftComplete(state.draft, ctx)) enterReview(state.copy(editing = false, misses = 0), ctx) else advanceOrder(state, ctx)
    }
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    return when (state.step) {
        TalkStep.START, TalkStep.MENU, TalkStep.CLOSED_MENU, TalkStep.ASK_NAME, TalkStep.PARCEL_WHAT -> openMenuScreen(ctx)
        TalkStep.ASK_PICKUP -> when {
            state.draft.kind == RideKind.PARCEL -> TalkTurn(
                state = state.copy(step = TalkStep.PARCEL_WHAT, draft = state.draft.copy(parcelWhat = ""), misses = 0),
                reply = parcelWhatPrompt(),
            )

            !isOpen -> TalkTurn(
                state = state.copy(step = TalkStep.ASK_WHEN, draft = state.draft.copy(scheduledAt = null), misses = 0),
                reply = askWhenPrompt(),
            )

            else -> openMenuScreen(ctx)
        }

        TalkStep.ASK_PICKUP_AREA -> {
            val cleared = state.draft.copy(pickup = "", pickupPlaceId = "", pickupFromLast = false)
            TalkTurn(state = state.copy(step = TalkStep.ASK_PICKUP, draft = cleared, misses = 0), reply = askPickupPrompt(cleared, ctx))
        }

        TalkStep.ASK_DROPOFF -> {
            val cleared = state.draft.copy(pickup = "", pickupPlaceId = "", pickupFromLast = false)
            TalkTurn(state = state.copy(step = TalkStep.ASK_PICKUP, draft = cleared, misses = 0), reply = askPickupPrompt(cleared, ctx))
        }

        TalkStep.ASK_DROPOFF_AREA -> {
            val cleared = state.draft.copy(dropoff = "", dropoffPlaceId = "")
            TalkTurn(state = state.copy(step = TalkStep.ASK_DROPOFF, draft = cleared, misses = 0), reply = askDropoffPrompt(cleared))
        }

        TalkStep.PARCEL_RECEIVER -> {
            val cleared = state.draft.copy(dropoff = "", dropoffPlaceId = "")
            TalkTurn(state = state.copy(step = TalkStep.ASK_DROPOFF, draft = cleared, misses = 0), reply = askDropoffPrompt(cleared))
        }

        TalkStep.PARCEL_PAYER -> TalkTurn(
            state = state.copy(step = TalkStep.PARCEL_RECEIVER, draft = state.draft.copy(parcelReceiver = ""), misses = 0),
            reply = parcelReceiverPrompt(),
        )

        TalkStep.ASK_WHEN -> when {
            state.draft.pickup.isNotBlank() && state.draft.dropoff.isNotBlank() -> enterReview(state.copy(misses = 0), ctx)
            !isOpen -> openClosedMenu(ctx)
            else -> openMenuScreen(ctx)
        }

        TalkStep.ROUND_TRIP -> {
            val cleared = state.draft.copy(dropoff = "", dropoffPlaceId = "", roundTrip = false)
            TalkTurn(state = state.copy(step = TalkStep.ASK_DROPOFF, draft = cleared, misses = 0), reply = askDropoffPrompt(cleared))
        }

        TalkStep.REVIEW -> if (state.draft.kind == RideKind.PARCEL) {
            val cleared = state.draft.copy(parcelPayer = null)
            TalkTurn(
                state = state.copy(step = TalkStep.PARCEL_PAYER, draft = cleared, shownPriceCents = null, misses = 0),
                reply = parcelPayerPrompt(),
            )
        } else {
            val cleared = state.draft.copy(dropoff = "", dropoffPlaceId = "")
            TalkTurn(
                state = state.copy(step = TalkStep.ASK_DROPOFF, draft = cleared, shownPriceCents = null, misses = 0),
                reply = askDropoffPrompt(cleared),
            )
        }

        TalkStep.EDIT_MENU -> enterReview(state.copy(misses = 0), ctx)
        TalkStep.ASK_WHICH -> advanceOrder(state.copy(which = null, misses = 0), ctx)
        TalkStep.CONFIRM_AREA -> backFromConfirmArea(state, ctx)
        TalkStep.PRICE_ASK -> openMenuScreen(ctx)
        TalkStep.PRICE_SHOWN -> {
            val next = TalkState(step = TalkStep.PRICE_ASK)
            TalkTurn(state = next, reply = priceAskPrompt(next.draft, ctx))
        }

        TalkStep.RIDE_OPEN -> openMenuScreen(ctx)
        TalkStep.CANCEL_CONFIRM, TalkStep.ERASE_CONFIRM -> if (ctx.openRides.isNotEmpty()) {
            val status = rideOpenStatus(ctx.openRides, ctx)
            TalkTurn(state = TalkState(step = TalkStep.RIDE_OPEN), reply = status.text, effects = status.effects)
        } else {
            openMenuScreen(ctx)
        }

        TalkStep.HANDOFF -> TalkTurn(state = state, reply = null)
    }
}

private val TO_WORDS = setOf("pra", "pro", "para", "ate")

private fun splitTwoPlaces(text: String): Pair<String?, String?> {
    val cleaned = text.trim(' ', '?', '!', '.')
    // Com "pra", o "no" não separa: em "pro mercado do zé? tô no centro" ele diz onde a pessoa está.
    val loose = if (splitWords(cleaned).any { it in TO_WORDS }) null else PRICE_PAIR_LOOSE.find(cleaned)
    (PRICE_PAIR_SPLIT.find(cleaned) ?: loose)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
    splitSimplePair(cleaned)?.let { return it.first to it.second }
    return null to null
}
