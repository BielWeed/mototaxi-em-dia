package com.mototaxiemdia.core

private const val MAX_MISSES = 3
internal const val NOT_UNDERSTOOD = "🤔 *Não entendi.*"
private val CONFIRM_STEPS = setOf(TalkStep.REVIEW, TalkStep.CONFIRM_AREA, TalkStep.CANCEL_CONFIRM, TalkStep.ERASE_CONFIRM)

/**
 * Máquina de estados pura da conversa do mototáxi no WhatsApp.
 * Sem Android, sem banco e sem relógio próprio: tudo entra por [TalkContext] e sai em [TalkTurn].
 */
class RideTalk {

    fun handle(state: TalkState, input: TalkInput, ctx: TalkContext): TalkTurn {
        val before = state.copy(draft = state.draft.withAddresses(::guardStreetPara), which = state.which?.withTexts(::guardStreetPara))
        val said = input.copy(text = guardStreetPara(input.text, activePlaces(ctx.places)))
        val guarded = ctx.guardStreetPara().copy(day = markedDay(before, ctx))
        // O pedido de outra corrida não entra nesta, nem como observação: a resposta diz para pedir de novo depois.
        if (said.kind == InputKind.TEXT) anotherRide(before, said.text, guarded)?.let { return it.showStreetPara() }
        // Toda resposta passa pela conferência antes de sair: nenhum resumo mostra valor sem ela.
        return conferred(before, said, input.text, handleGuarded(before, said, guarded), guarded).showStreetPara()
    }

    private fun handleGuarded(state: TalkState, input: TalkInput, ctx: TalkContext): TalkTurn {
        if (state.step == TalkStep.HANDOFF) return TalkTurn(state = state, reply = null)

        var current = normalizeState(state, ctx)
        if (cancelTargetGone(state, ctx)) {
            val command = if (input.kind == InputKind.TEXT) detectGlobalCommand(input.text) else null
            // O "sim" era para uma corrida que a base já fechou: nunca pode cair em outra.
            if (input.kind == InputKind.TEXT && (command == null || command == GlobalCommand.CANCEL)) return rideNotOpenAnymore(ctx)
            current = TalkState(step = if (ctx.openRides.isEmpty()) TalkStep.START else TalkStep.RIDE_OPEN)
        }
        if (input.kind != InputKind.TEXT) return handleMedia(current, input.kind, ctx)

        val text = input.text.trim()
        if (text.isEmpty()) {
            return if (current.step == TalkStep.START) openIdleScreen(ctx) else notUnderstood(current, ctx)
        }

        // Com a última tela não entregue, número ou "sim" não pode confirmar, cancelar nem escolher nada.
        if (!ctx.screenDelivered && current.step != TalkStep.START && isBlockedWhenUndelivered(text, current, ctx)) {
            // A tela volta limpa: o próximo "sim" já responde a ela, e não ao "não entendi" que ficou para trás.
            val shown = if (current.step in CONFIRM_STEPS) current.copy(misses = 0) else current
            val (reply, effects) = screenPromptFor(shown, ctx)
            return TalkTurn(state = shown, reply = reply, effects = effects)
        }

        // "Para voltar ao atendimento automático, mande 0": é a volta, e não uma opção que não existe.
        if (current.step == TalkStep.START && parseMenuNumber(text) == 0) return openIdleScreen(ctx)

        val side = sidePrice(current, text, ctx)
        return side.answer ?: handleStep(current, side.text, ctx)
    }

    private fun handleStep(current: TalkState, text: String, ctx: TalkContext): TalkTurn {
        return when (current.step) {
            TalkStep.START -> handleStart(current, text, ctx)
            TalkStep.MENU -> handleMenu(current, text, ctx)
            TalkStep.CLOSED_MENU -> handleClosedMenu(current, text, ctx)
            TalkStep.ASK_NAME -> handleAskName(current, text, ctx)
            TalkStep.ASK_PICKUP -> handleAskPickup(current, text, ctx)
            TalkStep.ASK_PICKUP_AREA -> handleAskArea(current, text, ctx, isPickup = true)
            TalkStep.ASK_DROPOFF -> handleAskDropoff(current, text, ctx)
            TalkStep.ASK_DROPOFF_AREA -> handleAskArea(current, text, ctx, isPickup = false)
            TalkStep.PARCEL_WHAT -> handleParcelWhat(current, text, ctx)
            TalkStep.PARCEL_RECEIVER -> handleParcelReceiver(current, text, ctx)
            TalkStep.PARCEL_PAYER -> handleParcelPayer(current, text, ctx)
            TalkStep.ASK_WHEN -> handleAskWhen(current, text, ctx)
            TalkStep.REVIEW -> handleReview(current, text, ctx)
            TalkStep.EDIT_MENU -> handleEditMenu(current, text, ctx)
            TalkStep.ROUND_TRIP -> handleRoundTrip(current, text, ctx)
            TalkStep.ASK_WHICH -> handleWhich(current, text, ctx)
            TalkStep.CONFIRM_AREA -> handleConfirmArea(current, text, ctx)
            TalkStep.PRICE_ASK -> handlePriceAsk(current, text, ctx)
            TalkStep.PRICE_SHOWN -> handlePriceShown(current, text, ctx)
            TalkStep.RIDE_OPEN -> handleRideOpen(current, text, ctx)
            TalkStep.CANCEL_CONFIRM -> handleCancelConfirm(current, text, ctx)
            TalkStep.ERASE_CONFIRM -> handleEraseConfirm(current, text, ctx)
            TalkStep.HANDOFF -> TalkTurn(state = current, reply = null)
        }
    }

    /** Troca o texto provisório do turno que gravou corrida pelo texto com o número real devolvido pelo banco. */
    fun afterCreate(turn: TalkTurn, result: CreateResult, ctx: TalkContext): TalkTurn {
        val created = turn.effects.filterIsInstance<TalkEffect.CreateRides>().firstOrNull() ?: return turn
        val (numbers, freeDrivers) = when (result) {
            is CreateResult.Created -> result.numbers to result.freeDrivers
            is CreateResult.AlreadyThere -> result.numbers to result.freeDrivers
        }
        val reply = afterCreateReply(created.draft, created.priceCents, numbers, freeDrivers, ctx)
        return turn.copy(reply = reply)
    }

    private fun normalizeState(state: TalkState, ctx: TalkContext): TalkState {
        if (ctx.timedOut) return TalkState(step = TalkStep.START)
        if ((state.step == TalkStep.RIDE_OPEN || state.step == TalkStep.CANCEL_CONFIRM) && ctx.openRides.isEmpty()) {
            return TalkState(step = TalkStep.START)
        }
        return state
    }

    private fun isBlockedWhenUndelivered(text: String, state: TalkState, ctx: TalkContext): Boolean {
        val step = state.step
        if (parseMenuNumber(text) != null || isClearYes(text)) return true
        if (step in CONFIRM_STEPS) {
            val plain = normalizePlain(text)
            if (plain in setOf("nao", "cancelar", "apagar", "confirmar", "sim cancelar", "sim apagar", "desistir")) {
                return true
            }
        }
        return when (step) {
            TalkStep.CONFIRM_AREA -> saysYesToArea(state.draft, text, ctx)
            TalkStep.REVIEW -> matchOption(text, reviewOptions(state.draft, state.shownPriceCents)) != null
            TalkStep.CANCEL_CONFIRM -> matchOption(text, cancelConfirmOptions(scheduled = false)) != null ||
                matchOption(text, cancelChoiceOptions(ctx)) != null
            TalkStep.ERASE_CONFIRM -> matchOption(text, eraseConfirmOptions()) != null
            else -> false
        }
    }

    private fun cancelTargetGone(state: TalkState, ctx: TalkContext): Boolean =
        state.step == TalkStep.CANCEL_CONFIRM && !ctx.timedOut && state.cancelGroupKey.isNotEmpty() &&
            ctx.openRides.none { it.ride.groupKey == state.cancelGroupKey }

    private fun rideNotOpenAnymore(ctx: TalkContext): TalkTurn {
        val next = TalkState(
            step = when {
                ctx.openRides.isNotEmpty() -> TalkStep.RIDE_OPEN
                Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now) -> TalkStep.MENU
                else -> TalkStep.CLOSED_MENU
            },
        )
        val (prompt, effects) = screenPromptFor(next, ctx, prefix = "ℹ️ *Essa corrida não está mais aberta.*")
        return TalkTurn(state = next, reply = prompt, effects = effects)
    }

    /** Quem só manda áudio ou figurinha não fica recebendo a mesma resposta: na terceira seguida, passa para a atendente. */
    private fun handleMedia(state: TalkState, kind: InputKind, ctx: TalkContext): TalkTurn {
        val misses = state.misses + 1
        if (misses >= MAX_MISSES) return callAttendant(state, ctx, gaveUp = true)
        val turn = explainMedia(state, kind, ctx)
        return turn.copy(state = turn.state.copy(misses = misses), understood = false)
    }

    private fun explainMedia(state: TalkState, kind: InputKind, ctx: TalkContext): TalkTurn {
        val headline = when (kind) {
            InputKind.AUDIO -> "🔇 *Ainda não consigo ouvir áudio.*"
            InputKind.IMAGE -> "🖼️ *Ainda não consigo ver fotos.*"
            InputKind.LOCATION -> "📍 *Ainda não consigo abrir a localização do WhatsApp.*"
            InputKind.OTHER_MEDIA -> "📎 *Ainda não consigo abrir esse arquivo.*"
            InputKind.TEXT -> ""
        }
        val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
        if (state.step == TalkStep.START || state.step == TalkStep.MENU) {
            if (state.step == TalkStep.START && ctx.openRides.isNotEmpty()) {
                val status = rideOpenStatus(ctx.openRides, ctx)
                val next = state.copy(step = TalkStep.RIDE_OPEN)
                return TalkTurn(state = next, reply = "$headline\n${status.text}", effects = status.effects)
            }
            if (!isOpen) {
                val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
                val next = state.copy(step = TalkStep.CLOSED_MENU)
                return TalkTurn(state = next, reply = "$headline\n${closedMenuPrompt(ctx, nextOpen)}")
            }
            val next = state.copy(step = TalkStep.MENU)
            val body = "Escreva para mim ou responda o número:\n${mainMenuPrompt(ctx, withGreeting = false, withHint = false)}"
            return TalkTurn(state = next, reply = "$headline\n$body")
        }
        val (prompt, effects) = screenPromptFor(state, ctx, prefix = headline)
        return TalkTurn(state = state, reply = prompt, effects = effects)
    }

    private fun handleStart(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
        if (ctx.openRides.isNotEmpty()) {
            return handleRideOpen(state.copy(step = TalkStep.RIDE_OPEN), text, ctx, menuWasShown = false)
        }
        handleGlobalCommand(state, text, ctx)?.let { return it }
        return handleFreeMessage(state, text, ctx, fromStart = true)
    }

    private fun handleMenu(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
        handleGlobalCommand(state, text, ctx)?.let { return it }
        if (isLaughOnly(text)) return notUnderstood(state, ctx)

        val options = mainMenuOptions(ctx.settings)
        if (parseMenuNumber(text) != null) {
            val action = matchOption(text, options) ?: return notUnderstood(state, ctx)
            return executeMenuAction(state, action, ctx)
        }

        val active = activePlaces(ctx.places)
        val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
        if (hasOrderDetails(u) || u.intent == Understanding.Intent.PRICE || u.intent == Understanding.Intent.WHERE_IS_IT) {
            return handleFreeMessage(state, text, ctx, fromStart = false)
        }

        matchOption(text, options)?.let { return executeMenuAction(state, it, ctx) }
        return handleFreeMessage(state, text, ctx, fromStart = false)
    }

    private fun executeMenuAction(state: TalkState, action: MenuAction, ctx: TalkContext): TalkTurn {
        val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
        return when (action) {
            MenuAction.RIDE -> {
                if (!isOpen) return openClosedMenu(ctx)
                advanceOrder(state.copy(draft = RideDraft(kind = RideKind.PASSENGER), editing = false, misses = 0), ctx)
            }

            MenuAction.PARCEL -> {
                if (!ctx.settings.acceptsParcels) return parcelsDisabledReply(ctx)
                if (!isOpen) return openClosedMenu(ctx)
                advanceOrder(state.copy(draft = RideDraft(kind = RideKind.PARCEL), editing = false, misses = 0), ctx)
            }

            MenuAction.PRICE -> {
                val next = TalkState(step = TalkStep.PRICE_ASK)
                TalkTurn(state = next, reply = priceAskPrompt(next.draft, ctx))
            }

            MenuAction.ATTENDANT -> callAttendant(state, ctx)
        }
    }

    private fun handleClosedMenu(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
        if (Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)) {
            return handleMenu(state.copy(step = TalkStep.MENU), text, ctx)
        }
        handleGlobalCommand(state, text, ctx)?.let { return it }
        if (isLaughOnly(text)) return notUnderstood(state, ctx)

        val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
        val options = closedMenuOptions(nextOpen, ctx.now, ctx.settings.zoneId)
        if (parseMenuNumber(text) != null) {
            val action = matchOption(text, options) ?: return notUnderstood(state, ctx)
            return executeClosedAction(state, action, ctx)
        }

        val active = activePlaces(ctx.places)
        val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)
        if (u.scheduledAt != null || u.whenUnclear || u.intent == Understanding.Intent.PRICE) {
            return handleFreeMessage(state, text, ctx, fromStart = false)
        }

        matchOption(text, options)?.let { return executeClosedAction(state, it, ctx) }
        return handleFreeMessage(state, text, ctx, fromStart = false)
    }

    private fun executeClosedAction(state: TalkState, action: ClosedAction, ctx: TalkContext): TalkTurn = when (action) {
        ClosedAction.SCHEDULE -> {
            val next = TalkState(step = TalkStep.ASK_WHEN, draft = RideDraft(kind = RideKind.PASSENGER))
            TalkTurn(state = next, reply = askWhenPrompt())
        }

        ClosedAction.PRICE -> {
            val next = TalkState(step = TalkStep.PRICE_ASK)
            TalkTurn(state = next, reply = priceAskPrompt(next.draft, ctx))
        }

        ClosedAction.ATTENDANT -> callAttendant(state, ctx)
    }

    private fun handleFreeMessage(state: TalkState, text: String, ctx: TalkContext, fromStart: Boolean): TalkTurn {
        if (isLaughOnly(text)) return notUnderstood(state, ctx)
        val active = activePlaces(ctx.places)
        val placeNames = active.map { it.name }
        val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
        val u = RideUnderstanding.read(text, active, ctx.now, ctx.settings.zoneId, ctx.day)

        if (u.intent == Understanding.Intent.ATTENDANT) return callAttendant(state, ctx)
        if (u.intent == Understanding.Intent.ERASE) return openEraseConfirm(state, ctx)
        if (u.intent == Understanding.Intent.CANCEL) return handleCancelCommand(state, ctx)
        if (u.intent == Understanding.Intent.WHERE_IS_IT) {
            return if (ctx.openRides.isNotEmpty()) {
                val status = rideOpenStatus(ctx.openRides, ctx)
                TalkTurn(state = TalkState(step = TalkStep.RIDE_OPEN), reply = status.text, effects = status.effects)
            } else {
                val next = TalkState(step = if (isOpen) TalkStep.MENU else TalkStep.CLOSED_MENU)
                val (prompt, effects) = screenPromptFor(next, ctx, prefix = "ℹ️ *Você não tem nenhuma corrida aberta agora.*")
                TalkTurn(state = next, reply = prompt, effects = effects)
            }
        }
        if (u.intent == Understanding.Intent.PRICE) return handlePriceFromUnderstanding(state, text, u, ctx)

        val wantsOrder = u.intent == Understanding.Intent.RIDE || u.intent == Understanding.Intent.PARCEL || hasOrderDetails(u)
        if (wantsOrder) return startOrderFromUnderstanding(state, text, u, ctx, fromStart = fromStart)

        val smallTalk = smallTalkOnly(text, names = placeNames, yesCounts = true)
        if (smallTalk != null) {
            return when (smallTalk) {
                SmallTalkKind.GREETING, SmallTalkKind.ACK -> if (isOpen) {
                    TalkTurn(state = TalkState(step = TalkStep.MENU), reply = mainMenuPrompt(ctx))
                } else {
                    openClosedMenu(ctx)
                }

                SmallTalkKind.THANKS -> TalkTurn(
                    state = TalkState(step = TalkStep.START),
                    reply = "😊 *Por nada! Se precisar, é só chamar.*",
                )

                SmallTalkKind.GOODBYE -> TalkTurn(
                    state = TalkState(step = TalkStep.START),
                    reply = "👋 *Até mais! Quando precisar, é só chamar.*",
                )
            }
        }
        return notUnderstood(state, ctx)
    }

    private fun openIdleScreen(ctx: TalkContext): TalkTurn {
        if (ctx.openRides.isNotEmpty()) {
            val status = rideOpenStatus(ctx.openRides, ctx)
            return TalkTurn(state = TalkState(step = TalkStep.RIDE_OPEN), reply = status.text, effects = status.effects)
        }
        return openMenuScreen(ctx)
    }
}

internal fun startOrderFromUnderstanding(
    state: TalkState,
    text: String,
    u: Understanding,
    ctx: TalkContext,
    fromStart: Boolean,
): TalkTurn {
    val active = activePlaces(ctx.places)
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    val isParcel = u.intent == Understanding.Intent.PARCEL || u.parcelWhat.isNotBlank()
    if (isParcel && !ctx.settings.acceptsParcels) return parcelsDisabledReply(ctx)
    val parcelCheckText = parcelWithContent(u.parcelWhat, text).ifBlank { text }
    if (isParcel && isForbiddenParcel(parcelCheckText)) return forbiddenParcelReply(ctx)

    val bikes = u.bikes ?: RideUnderstanding.bikes(text)
    if (bikes != null && bikes > MAX_BIKES) return tooManyBikesReply()

    val scheduledResult = validateScheduled(u.scheduledAt, ctx)
    if (!isOpen && u.scheduledAt == null && !u.whenUnclear) return openClosedMenu(ctx)

    val (pickup, pickupPlaceId, pickupFromLast) = resolvePickupFromUnderstanding(u, ctx)
    val dropoff = u.dropoff?.text.orEmpty()
    val dropoffPlaceId = u.dropoff?.place?.id.orEmpty()
    val change = u.changeForCents ?: extractChangeFallback(text)
    val parcelWhat = if (isParcel) cleanParcelWhat(u.parcelWhat) else ""

    val draft = RideDraft(
        kind = if (isParcel) RideKind.PARCEL else RideKind.PASSENGER,
        bikes = bikes ?: 1,
        pickup = pickup,
        pickupPlaceId = pickupPlaceId,
        dropoff = dropoff,
        dropoffPlaceId = dropoffPlaceId,
        pickupFromLast = pickupFromLast,
        scheduledAt = scheduledResult.validAt,
        parcelWhat = parcelWhat,
        changeForCents = change,
        roundTrip = u.roundTrip,
    )
    val fresh = TalkState(step = state.step, draft = draft, misses = 0)

    if (scheduledResult.rejectedReason != null) {
        return TalkTurn(
            state = fresh.copy(step = TalkStep.ASK_WHEN),
            reply = "${scheduledResult.rejectedReason}\nEscolha outro horário para marcar.",
        )
    }
    if (u.whenUnclear) return TalkTurn(state = fresh.copy(step = TalkStep.ASK_WHEN), reply = askWhenPrompt())
    if (draft.roundTrip) return TalkTurn(state = fresh.copy(step = TalkStep.ROUND_TRIP), reply = roundTripPrompt(draft.dropoff))

    val prefix = buildStartPrefix(draft, ctx)
    val greetNameInReview = if (fromStart && ctx.passenger.name.isNotBlank()) ctx.passenger.name.trim() else null
    return advanceOrder(
        state = fresh,
        ctx = ctx,
        prefix = prefix,
        greetNameInReview = greetNameInReview,
        checkPickupArea = draft.pickup.isNotBlank(),
        checkDropoffArea = draft.dropoff.isNotBlank(),
        activePlaces = active,
    )
}

/** Decide o próximo passo que ainda falta no rascunho (nome -> encomenda -> hora -> busca -> destino -> recebedor -> pagador -> resumo). */
internal fun advanceOrder(
    state: TalkState,
    ctx: TalkContext,
    prefix: String? = null,
    nameJustSaved: String? = null,
    greetNameInReview: String? = null,
    checkPickupArea: Boolean = false,
    checkDropoffArea: Boolean = false,
    activePlaces: List<Place> = activePlaces(ctx.places),
): TalkTurn {
    val draft = state.draft
    if (state.editing && isDraftComplete(draft, ctx)) {
        return enterReview(state.copy(editing = false, misses = 0), ctx, prefix = prefix)
    }
    if (ctx.passenger.name.isBlank()) {
        return TalkTurn(state = state.copy(step = TalkStep.ASK_NAME, misses = 0), reply = askNamePrompt(prefix))
    }
    if (draft.kind == RideKind.PARCEL && draft.parcelWhat.isBlank()) {
        return TalkTurn(state = state.copy(step = TalkStep.PARCEL_WHAT, misses = 0), reply = parcelWhatPrompt(prefix))
    }
    if (!Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now) && draft.scheduledAt == null) {
        return TalkTurn(state = state.copy(step = TalkStep.ASK_WHEN, misses = 0), reply = askWhenPrompt(prefix))
    }
    if (draft.pickup.isBlank()) {
        return TalkTurn(
            state = state.copy(step = TalkStep.ASK_PICKUP, misses = 0),
            reply = askPickupPrompt(draft, ctx, nameInHeader = nameJustSaved, prefix = prefix),
        )
    }
    if (checkPickupArea && needsArea(draft.pickup, draft.pickupPlaceId, ctx)) {
        return TalkTurn(
            state = state.copy(step = TalkStep.ASK_PICKUP_AREA, misses = 0),
            reply = areaQuestion(draft.pickup, ctx, prefix),
        )
    }
    if (draft.dropoff.isBlank()) {
        return TalkTurn(state = state.copy(step = TalkStep.ASK_DROPOFF, misses = 0), reply = askDropoffPrompt(draft, prefix))
    }
    if (checkDropoffArea && !draft.roundTrip && !hasStop(draft.dropoff) && needsArea(draft.dropoff, draft.dropoffPlaceId, ctx)) {
        return TalkTurn(
            state = state.copy(step = TalkStep.ASK_DROPOFF_AREA, misses = 0),
            reply = areaQuestion(draft.dropoff, ctx, prefix),
        )
    }
    if (draft.kind == RideKind.PARCEL && draft.parcelReceiver.isBlank()) {
        return TalkTurn(state = state.copy(step = TalkStep.PARCEL_RECEIVER, misses = 0), reply = parcelReceiverPrompt(prefix))
    }
    if (draft.kind == RideKind.PARCEL && draft.parcelPayer == null) {
        return TalkTurn(state = state.copy(step = TalkStep.PARCEL_PAYER, misses = 0), reply = parcelPayerPrompt(prefix))
    }
    return enterReview(
        state = state.copy(editing = false, misses = 0),
        ctx = ctx,
        greetName = greetNameInReview,
        prefix = prefix,
        activePlaces = activePlaces,
    )
}

internal fun advanceWithExtras(
    state: TalkState,
    newDraft: RideDraft,
    ctx: TalkContext,
    extraChange: Long?,
    dropoffUpdated: Boolean,
    detectedRoundTrip: Boolean,
    checkPickupArea: Boolean = false,
): TalkTurn {
    val prefix = extraChange?.let { "💵 *Anotei: troco para ${formatChangeMoney(it)}.*" }
    if (detectedRoundTrip && !state.draft.roundTrip) {
        val next = state.copy(step = TalkStep.ROUND_TRIP, draft = newDraft.copy(roundTrip = true), misses = 0)
        val body = roundTripPrompt(newDraft.dropoff)
        return TalkTurn(state = next, reply = if (prefix != null) "$prefix\n$body" else body)
    }
    return advanceOrder(
        state = state.copy(draft = newDraft, misses = 0),
        ctx = ctx,
        prefix = prefix,
        checkPickupArea = checkPickupArea,
        checkDropoffArea = dropoffUpdated,
    )
}

internal fun enterReview(
    state: TalkState,
    ctx: TalkContext,
    greetName: String? = null,
    prefix: String? = null,
    activePlaces: List<Place> = activePlaces(ctx.places),
): TalkTurn {
    val draft = state.draft
    // Resumo sem onde buscar ou para onde ir não existe: pergunta o que falta.
    if (!isDraftComplete(draft, ctx)) return advanceOrder(state, ctx, prefix = prefix, greetNameInReview = greetName)
    val priceAt = draft.scheduledAt ?: ctx.now
    val price = if (draft.roundTrip) {
        null
    } else {
        Prices.quoteAddresses(
            draft.pickup, draft.pickupPlaceId, draft.dropoff, draft.dropoffPlaceId, priceAt, activePlaces, ctx.settings,
        )
    }
    val orderKey = state.orderKey.ifBlank { ctx.newKey() }
    val next = state.copy(
        step = TalkStep.REVIEW,
        editing = false,
        shownPriceCents = price,
        orderKey = orderKey,
        misses = 0,
    )
    return TalkTurn(state = next, reply = reviewPrompt(draft, price, ctx, greetName = greetName, prefix = prefix))
}

internal fun handleMidFlowSmallTalk(
    state: TalkState,
    text: String,
    ctx: TalkContext,
    names: List<String> = emptyList(),
    yesCounts: Boolean,
): TalkTurn? {
    if (isLaughOnly(text)) return null
    val kind = smallTalkOnly(text, names = names, yesCounts = yesCounts) ?: return null
    if (kind == SmallTalkKind.ACK) return null
    val replyPrefix = when (kind) {
        SmallTalkKind.GREETING -> {
            val (emoji, greet) = greetingForTime(ctx.now, ctx.settings.zoneId)
            "$emoji *$greet!*"
        }

        SmallTalkKind.THANKS -> "😊 *Por nada!*"
        SmallTalkKind.GOODBYE -> "👋 *Até mais! Se quiser desistir do pedido, escreva cancelar.*"
        SmallTalkKind.ACK -> return null
    }
    val reset = state.copy(misses = 0)
    val (prompt, effects) = screenPromptFor(reset, ctx, prefix = replyPrefix)
    return TalkTurn(state = reset, reply = prompt, effects = effects)
}

internal fun notUnderstood(state: TalkState, ctx: TalkContext, customReply: String? = null): TalkTurn {
    val nextMisses = state.misses + 1
    if (nextMisses >= MAX_MISSES) return callAttendant(state, ctx, gaveUp = true)

    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    val nextStep = if (state.step == TalkStep.START) {
        if (isOpen) TalkStep.MENU else TalkStep.CLOSED_MENU
    } else {
        state.step
    }
    val next = state.copy(step = nextStep, misses = nextMisses)
    if (customReply != null) return TalkTurn(state = next, reply = customReply, understood = false)

    if (nextStep == TalkStep.MENU) {
        val reply = "🤔 *Não entendi. Do que você precisa?*\n${mainMenuPrompt(ctx, withGreeting = false, withHint = false)}"
        return TalkTurn(state = next, reply = reply, understood = false)
    }
    val (prompt, effects) = screenPromptFor(next, ctx, prefix = NOT_UNDERSTOOD)
    return TalkTurn(state = next, reply = prompt, effects = effects, understood = false)
}

internal fun callAttendant(state: TalkState, ctx: TalkContext, gaveUp: Boolean = false): TalkTurn {
    val opens = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
        ?.takeUnless { Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now) }
        ?.let { formatOpeningLabel(it, ctx.now, ctx.settings.zoneId).first }
    val reply = when {
        // Base fechada: ninguém está lá para continuar agora.
        opens != null -> "💬 *Deixei o seu recado para a atendente.*\n🕕 $opens Ela responde por aqui."
        gaveUp -> "💬 *Desculpa, não consegui entender.*\nPassei para a atendente continuar com você por aqui."
        else -> "💬 *Pronto, chamei a atendente.*\nEla continua com você por aqui."
    }
    return TalkTurn(
        state = state.copy(step = TalkStep.HANDOFF, misses = 0),
        reply = reply,
        effects = listOf(TalkEffect.CallAttendant(gaveUp = gaveUp)),
        understood = !gaveUp,
    )
}

internal fun openMenuScreen(ctx: TalkContext): TalkTurn =
    if (Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)) {
        TalkTurn(state = TalkState(step = TalkStep.MENU), reply = mainMenuPrompt(ctx))
    } else {
        openClosedMenu(ctx)
    }

internal fun openClosedMenu(ctx: TalkContext): TalkTurn {
    val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
    return TalkTurn(state = TalkState(step = TalkStep.CLOSED_MENU), reply = closedMenuPrompt(ctx, nextOpen))
}

/** O motoqueiro precisa do nome e do endereço até a corrida acabar: antes disso não há o que prometer. */
internal fun openEraseConfirm(state: TalkState, ctx: TalkContext): TalkTurn {
    if (ctx.openRides.isNotEmpty()) {
        return TalkTurn(
            state = TalkState(step = TalkStep.START, cancelGroupKey = state.cancelGroupKey),
            reply = "🔒 *Você tem uma corrida aberta.*\nDepois que ela terminar, ou se você cancelar, escreva de novo *apagar meus dados*.",
        )
    }
    return TalkTurn(state = state.copy(step = TalkStep.ERASE_CONFIRM, misses = 0), reply = eraseConfirmPrompt())
}

internal fun abandonDraft(ctx: TalkContext): TalkTurn {
    val still = if (ctx.openRides.isEmpty()) "Quando precisar, é só chamar." else "A corrida que você já tinha pedido continua valendo."
    return TalkTurn(state = TalkState(step = TalkStep.START), reply = "✅ *Tudo bem, desisti deste pedido.*\n$still")
}

internal fun parcelsDisabledReply(ctx: TalkContext): TalkTurn {
    val next = TalkState(step = TalkStep.MENU)
    val body = "📦 *No momento não fazemos entregas de encomenda.*\n" +
        mainMenuPrompt(ctx, withGreeting = false, withHint = false)
    return TalkTurn(state = next, reply = body)
}

internal fun forbiddenParcelReply(ctx: TalkContext): TalkTurn {
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    val next = TalkState(step = if (isOpen) TalkStep.MENU else TalkStep.CLOSED_MENU)
    val intro = "🚫 *Não podemos levar esse tipo de item na moto.*\n" +
        "Por segurança, não levamos gás, combustível, inflamável, arma, droga nem animal."
    val (options, _) = screenPromptFor(next, ctx, prefix = intro)
    return TalkTurn(state = next, reply = options)
}

internal fun tooManyBikesReply(): TalkTurn = TalkTurn(
    state = TalkState(step = TalkStep.HANDOFF),
    reply = "🏍️ *Para mais de 4 motos, a atendente combina com você.*\nJá passei para ela continuar por aqui.",
    effects = listOf(TalkEffect.CallAttendant(gaveUp = false)),
)

internal fun hasOrderDetails(u: Understanding): Boolean =
    u.pickup != null || u.dropoff != null || u.pickupIsHome || u.scheduledAt != null ||
        u.whenUnclear || u.bikes != null || u.roundTrip || u.parcelWhat.isNotBlank()

internal fun isDraftComplete(draft: RideDraft, ctx: TalkContext): Boolean {
    if (ctx.passenger.name.isBlank()) return false
    if (draft.pickup.isBlank() || draft.dropoff.isBlank()) return false
    if (draft.kind == RideKind.PARCEL) {
        if (draft.parcelWhat.isBlank() || draft.parcelReceiver.isBlank() || draft.parcelPayer == null) return false
    }
    return true
}

private fun buildStartPrefix(draft: RideDraft, ctx: TalkContext): String? {
    val parts = buildList {
        if (draft.bikes > 1) {
            add("${"🏍️".repeat(draft.bikes)} *São ${draft.bikes} motos, uma pessoa em cada.*")
        }
        if (draft.scheduledAt != null && (draft.pickup.isBlank() || draft.dropoff.isBlank())) {
            add("📅 *${formatScheduled(draft.scheduledAt, ctx.now, ctx.settings.zoneId)}.*")
        }
        if (draft.changeForCents != null && (draft.pickup.isBlank() || draft.dropoff.isBlank())) {
            add("💵 *Anotei: troco para ${formatChangeMoney(draft.changeForCents)}.*")
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
}
