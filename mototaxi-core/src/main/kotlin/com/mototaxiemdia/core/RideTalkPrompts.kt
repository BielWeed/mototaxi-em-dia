package com.mototaxiemdia.core

import java.util.Locale

internal fun mainMenuPrompt(ctx: TalkContext, withGreeting: Boolean = true, withHint: Boolean = true): String {
    val options = formatOptions(mainMenuOptions(ctx.settings))
    val lines = buildList {
        if (withGreeting) {
            val (emoji, greet) = greetingForTime(ctx.now, ctx.settings.zoneId)
            val name = ctx.passenger.name.trim()
            val base = ctx.settings.name.trim()
            val baseIntro = if (base.isNotEmpty()) "Aqui é a $base." else "Aqui é a base."
            val header = if (name.isNotEmpty()) "$emoji *$greet, $name! $baseIntro*" else "$emoji *$greet! $baseIntro*"
            add(header)
            add("Do que você precisa?")
        }
        add(options)
        if (withHint) add("✍️ Responda o número ou escreva do seu jeito.")
    }
    return lines.joinToString("\n")
}

internal fun closedMenuPrompt(ctx: TalkContext, nextOpen: Long?): String {
    val (emoji, greet) = greetingForTime(ctx.now, ctx.settings.zoneId)
    val base = ctx.settings.name.trim().ifEmpty { "base" }
    val options = formatOptions(closedMenuOptions(nextOpen, ctx.now, ctx.settings.zoneId))
    return buildList {
        add("$emoji *$greet! A $base está fechada agora.*")
        if (nextOpen != null) {
            val (openLine, _) = formatOpeningLabel(nextOpen, ctx.now, ctx.settings.zoneId)
            add("🕕 $openLine")
        }
        add(options)
    }.joinToString("\n")
}

internal fun askNamePrompt(prefix: String? = null): String =
    if (prefix.isNullOrBlank()) "👤 *Qual é o seu nome?*" else "$prefix\n👤 Qual é o seu nome?"

internal fun askPickupPrompt(
    draft: RideDraft,
    ctx: TalkContext,
    nameInHeader: String? = null,
    prefix: String? = null,
): String {
    // Só mostra bairro pré-escolhido quando veio da consulta de preço (pickup ainda vazio).
    val knownPlace = if (draft.pickup.isBlank()) activePlaceById(draft.pickupPlaceId, ctx.places) else null
    val offerSaved = draft.kind == RideKind.PASSENGER && knownPlace == null && ctx.passenger.lastPickup.isNotBlank()
    val questionCore = when {
        draft.kind == RideKind.PARCEL -> "Onde o motoqueiro pega?"
        knownPlace != null -> "Onde a moto te busca, ${inPlacePhrase(knownPlace.name)}?"
        draft.bikes > 1 -> "Onde elas buscam vocês?"
        !nameInHeader.isNullOrBlank() -> "$nameInHeader, onde a moto te busca?"
        else -> "Onde a moto te busca?"
    }
    val guide = when {
        knownPlace != null -> "Escreva a rua e o número."
        offerSaved -> "Escreva a rua, o número e o bairro, ou responda 1."
        else -> "Escreva a rua, o número e o bairro."
    }
    return buildList {
        if (prefix.isNullOrBlank()) {
            add("📍 *$questionCore*")
        } else {
            add(prefix)
            add("📍 $questionCore")
        }
        add(guide)
        if (offerSaved) add(formatOptions(pickupSavedOptions(ctx.passenger.lastPickup)))
    }.joinToString("\n")
}

/** Pergunta o bairro ou, se a pessoa já disse um nome solto, só pede para confirmar. */
internal fun areaQuestion(address: String, ctx: TalkContext, prefix: String? = null): String {
    val doubt = doubtfulArea(address, ctx.places, ctx.settings.city) ?: return askAreaPrompt(address, prefix)
    val name = RideUnderstanding.address(asWritten(address, doubt.name), emptyList()).text
    val question = if (doubt.placeHere) {
        "$address: fica aqui em ${hereLabel(ctx.settings.city)}?*\n1. ✅ Sim, é aqui\n2. 🛣️ É outra cidade"
    } else if (doubt.maybeCity) {
        "$name é bairro daqui?*\n1. ✅ É bairro daqui\n2. 🛣️ É outra cidade"
    } else {
        "O bairro é $name?*\n1. ✅ Sim\n2. ✏️ Não"
    }
    return listOfNotNull(prefix?.ifBlank { null }, "📍 *$question").joinToString("\n")
}

internal fun askAreaPrompt(addressText: String, prefix: String? = null): String {
    val clean = addressText.trim()
    val ended = if (clean.endsWith(".") || clean.endsWith("!") || clean.endsWith("?")) clean else "$clean."
    return if (prefix.isNullOrBlank()) {
        "📍 *$ended*\nQual é o bairro?"
    } else {
        "$prefix\n📍 $ended\nQual é o bairro?"
    }
}

internal fun askDropoffPrompt(draft: RideDraft, prefix: String? = null): String {
    val (question, guide) = when {
        draft.kind == RideKind.PARCEL -> "Onde ele entrega?" to "Escreva a rua, o número e o bairro."
        draft.bikes > 1 -> "Para onde vocês vão?" to "Escreva o endereço ou o nome do lugar."
        else -> "Para onde você vai?" to "Escreva o endereço ou o nome do lugar."
    }
    return if (prefix.isNullOrBlank()) {
        "🏁 *$question*\n$guide"
    } else {
        "$prefix\n🏁 $question\n$guide"
    }
}

internal fun parcelWhatPrompt(prefix: String? = null): String {
    val body = "Precisa caber na moto. Não levamos gás, combustível nem nada inflamável."
    return if (prefix.isNullOrBlank()) {
        "📦 *O que é a encomenda?*\n$body"
    } else {
        "$prefix\n📦 O que é a encomenda?\n$body"
    }
}

internal fun parcelReceiverPrompt(prefix: String? = null): String {
    val guide = "Escreva o nome e, se tiver, o telefone."
    return if (prefix.isNullOrBlank()) {
        "👤 *Quem vai receber lá?*\n$guide"
    } else {
        "$prefix\n👤 Quem vai receber lá?\n$guide"
    }
}

internal fun parcelPayerPrompt(prefix: String? = null): String {
    val opts = formatOptions(parcelPayerOptions())
    return if (prefix.isNullOrBlank()) {
        "💵 *Quem paga o motoqueiro?*\n$opts"
    } else {
        "$prefix\n💵 Quem paga o motoqueiro?\n$opts"
    }
}

internal fun askWhenPrompt(prefix: String? = null): String {
    val guide = "Por exemplo: *hoje às 17:30* ou *amanhã 7 da manhã*."
    return if (prefix.isNullOrBlank()) {
        "📅 *Para qual dia e hora?*\n$guide"
    } else {
        "$prefix\n📅 Para qual dia e hora?\n$guide"
    }
}

/** Começo da linha do valor no resumo: a conferência troca dela para baixo. */
internal const val PRICE_LINE = "💰 Valor:"

internal fun reviewPrompt(
    draft: RideDraft,
    shownPriceCents: Long?,
    ctx: TalkContext,
    greetName: String? = null,
    prefix: String? = null,
): String {
    val isParcel = draft.kind == RideKind.PARCEL
    val title = when {
        !greetName.isNullOrBlank() && isParcel -> "$greetName, confira a entrega:"
        !greetName.isNullOrBlank() -> "$greetName, confira a corrida:"
        isParcel -> "Confira a entrega:"
        else -> "Confira a corrida:"
    }
    val pickupLine = buildString {
        append(if (isParcel) "📍 Pegar em: " else "📍 Buscar em: ")
        append(draft.pickup)
        if (draft.pickupFromLast) append(" (o da última vez)")
    }
    val dropoffLine = (if (isParcel) "🏁 Entregar em: " else "🏁 Ir para: ") + draft.dropoff

    return buildList {
        if (prefix.isNullOrBlank()) {
            add("📋 *$title*")
        } else {
            add(prefix)
            add("📋 $title")
        }
        draft.scheduledAt?.let { add("📅 ${formatScheduled(it, ctx.now, ctx.settings.zoneId)}") }
        if (draft.bikes > 1) add("🏍️ ${draft.bikes} motos")
        if (isParcel && draft.parcelWhat.isNotBlank()) add("📦 ${draft.parcelWhat}")
        add(pickupLine)
        add(dropoffLine)
        if (isParcel && draft.parcelReceiver.isNotBlank()) add("👤 Quem recebe: ${draft.parcelReceiver}")
        if (draft.roundTrip) add("⏳ Espera e volta")
        add(reviewPriceLine(draft, shownPriceCents))
        if (hasOpenCompany(draft)) add(ASK_HOW_MANY)
        draft.changeForCents?.let { add("💵 Troco para: ${formatChangeMoney(it)}") }
        if (!isParcel && shownPriceCents != null) {
            val pay = paymentPhrase(ctx.settings)
            if (pay.isNotEmpty()) add("💵 Você paga ao motoqueiro, $pay.")
        }
        add(formatOptions(reviewOptions(draft, shownPriceCents)))
    }.joinToString("\n")
}

private fun reviewPriceLine(draft: RideDraft, shownPriceCents: Long?): String {
    if (shownPriceCents == null) return "$PRICE_LINE a atendente vai combinar com você"
    val formatted = TalkTexts.money(shownPriceCents)
    if (draft.kind == RideKind.PARCEL && draft.parcelPayer != null) {
        val payer = when (draft.parcelPayer) {
            ParcelPayer.SENDER -> "pago por quem manda"
            ParcelPayer.RECEIVER -> "pago por quem recebe"
        }
        return "💰 Valor: $formatted, $payer"
    }
    if (draft.bikes > 1) {
        return "💰 Valor: $formatted por moto (${draft.bikes} motos: ${TalkTexts.money(shownPriceCents * draft.bikes)})"
    }
    return "💰 Valor: $formatted"
}

internal fun editMenuPrompt(draft: RideDraft): String =
    "✏️ *O que você quer mudar?*\n${formatOptions(editMenuOptions(draft))}"

internal fun roundTripPrompt(dropoff: String): String =
    "⏳ *Com espera e volta, a atendente combina o valor.*\n${formatOptions(roundTripOptions(dropoff))}"

internal fun priceAskPrompt(draft: RideDraft, ctx: TalkContext, prefix: String? = null): String {
    val known = knownPricePlace(draft, ctx)
    val headline = if (known != null) {
        "Qual é o outro bairro além de ${known.name}?"
    } else {
        "De onde para onde?"
    }
    val guide = if (known != null) "Escreva o bairro ou o lugar." else "Escreva os dois bairros ou lugares."
    return if (prefix.isNullOrBlank()) {
        "💰 *$headline*\n$guide"
    } else {
        "$prefix\n💰 $headline\n$guide"
    }
}

internal fun priceShownPrompt(from: Place, to: Place, ctx: TalkContext, isOpen: Boolean): String =
    (priceLines(from, to, ctx) + formatOptions(priceShownOptions(isOpen))).joinToString("\n")

internal fun priceLines(from: Place, to: Place, ctx: TalkContext): List<String> {
    // Usa Prices.quote com taxa noturna zerada para obter o valor diurno independente da hora atual.
    val daySettings = ctx.settings.copy(nightExtraCents = 0L)
    val dayPrice = Prices.quote(from, to, ctx.now, daySettings)
        ?: Prices.quote(from, to, ctx.now, ctx.settings)
        ?: maxOf(from.priceCents, to.priceCents)
    val hasNight = ctx.settings.nightExtraCents > 0L && ctx.settings.nightStartMinute != ctx.settings.nightEndMinute
    return buildList {
        add("💰 *${fromPlacePhrase(from.name)} para ${to.name}: ${TalkTexts.money(dayPrice)}.*")
        if (hasNight) {
            val start = formatMinuteShort(ctx.settings.nightStartMinute)
            val end = formatMinuteShort(ctx.settings.nightEndMinute)
            add("🌙 Das $start às $end: ${TalkTexts.money(dayPrice + ctx.settings.nightExtraCents)}.")
        }
    }
}

internal data class RideStatusText(val text: String, val effects: List<TalkEffect>)

internal fun rideOpenStatus(openRides: List<OpenRide>, ctx: TalkContext): RideStatusText {
    val group = primaryOpenGroup(openRides)
    val first = group.first()
    val effects = mutableListOf<TalkEffect>()
    val alreadyAskedCancel = group.any { it.ride.cancelAskedAt != null }

    val headerLines = buildList {
        if (alreadyAskedCancel) {
            add("⚠️ *Seu pedido de cancelamento já está com a atendente.*")
            add("Ela continua com você por aqui.")
        } else {
            val calledRides = group.filter { it.ride.status == RideStatus.ON_ROAD && it.ride.calledAt != null }
            when {
                calledRides.isNotEmpty() -> {
                    for (open in calledRides) {
                        val time = formatTime(open.ride.calledAt!!, ctx.settings.zoneId)
                        val driver = open.driverName?.trim().orEmpty()
                        val action = if (open.ride.kind == RideKind.PARCEL) "para fazer sua entrega" else "para te buscar"
                        if (driver.isNotEmpty()) {
                            add("🏍️ *A base chamou $driver às $time $action.*")
                            effects += TalkEffect.ToldDriver(open.ride.id, driver)
                        } else {
                            add("🏍️ *A base chamou um motoqueiro às $time $action.*")
                        }
                    }
                    val remaining = group.size - calledRides.size
                    if (remaining > 0) {
                        val msg = if (remaining == 1) {
                            "A outra moto ainda está na lista."
                        } else {
                            "As outras $remaining motos ainda estão na lista."
                        }
                        add("⏳ $msg")
                    }
                }

                first.ride.status == RideStatus.QUOTE -> {
                    add("⏳ *Seu pedido está com a atendente para combinar o valor.*")
                    add("A moto só sai depois disso.")
                }

                first.ride.status == RideStatus.SCHEDULED && first.ride.scheduledAt != null -> {
                    val numbers = group.map { it.ride.number }
                    val label = if (numbers.size > 1) {
                        "Suas ${formatRideNumbers(numbers).lowercase(Locale.ROOT)} estão marcadas"
                    } else {
                        "Sua corrida ${first.ride.number} está marcada"
                    }
                    add("📅 *$label para ${formatScheduledLower(first.ride.scheduledAt, ctx.now, ctx.settings.zoneId)}.*")
                    add(attendantHeadsUp(first.ride.scheduledAt, ctx))
                }

                else -> {
                    val numbers = group.map { it.ride.number }
                    if (numbers.size > 1) {
                        add("⏳ *Suas ${formatRideNumbers(numbers).lowercase(Locale.ROOT)} estão na lista.*")
                    } else {
                        add("⏳ *Sua corrida ${first.ride.number} está na lista.*")
                    }
                    add("Nenhum motoqueiro foi chamado ainda.")
                }
            }
        }
        addAll(otherRidesLines(openRides - group.toSet(), ctx))
        add(formatOptions(rideOpenOptions(alreadyAskedCancel)))
    }
    return RideStatusText(headerLines.joinToString("\n"), effects)
}

internal fun cancelConfirmPrompt(group: List<OpenRide>, ctx: TalkContext): String {
    val first = group.first().ride
    val scheduled = first.status == RideStatus.SCHEDULED && first.scheduledAt != null
    val question = when {
        scheduled -> "Cancelar a corrida de ${formatScheduledCancel(first.scheduledAt!!, ctx.now, ctx.settings.zoneId)}?"
        group.size > 1 -> "Cancelar as ${formatRideNumbers(group.map { it.ride.number }).lowercase(Locale.ROOT)}?"
        else -> "Cancelar a corrida ${first.number}?"
    }
    return "⚠️ *$question*\n${formatOptions(cancelConfirmOptions(scheduled))}"
}

internal fun eraseConfirmPrompt(): String =
    "🔒 *Apagar seus dados?*\nVamos apagar seu nome e endereço salvo deste aparelho.\n${formatOptions(eraseConfirmOptions())}"

internal fun afterCreateReply(
    draft: RideDraft,
    priceCents: Long?,
    numbers: List<Int>,
    freeDrivers: Int,
    ctx: TalkContext,
): String {
    if (priceCents == null) {
        return "💬 *Pronto, passei o seu pedido para a atendente.*\n" +
            "Ela combina o valor com você por aqui. A moto só sai depois disso."
    }
    val label = formatRideNumbers(numbers)
    val plural = numbers.size > 1
    if (draft.scheduledAt != null) {
        val marked = if (plural) "marcadas" else "marcada"
        val whenText = formatScheduledLower(draft.scheduledAt, ctx.now, ctx.settings.zoneId)
        return "📝 *$label $marked: $whenText.*\n" +
            "🔔 ${attendantHeadsUp(draft.scheduledAt, ctx)}\n" +
            "❌ Para desistir, escreva *cancelar*."
    }
    val noted = if (plural) "anotadas" else "anotada"
    val queueLine = if (freeDrivers > 0) {
        "🏍️ A atendente vai chamar o próximo motoqueiro livre."
    } else {
        "⏳ Agora não tem motoqueiro livre no ponto. A atendente chama assim que um voltar."
    }
    return "📝 *$label $noted!*\n$queueLine\n❌ Para desistir, escreva *cancelar*."
}

/** Marcada para daqui a pouco: o aviso de antes já passou, e a atendente já está com ela na lista. */
private fun attendantHeadsUp(scheduledAt: Long, ctx: TalkContext): String =
    if (scheduledAt - ctx.settings.scheduledAlertMinutes * 60_000L > ctx.now) {
        "A atendente recebe um aviso antes dessa hora."
    } else {
        "A corrida já está na lista da atendente."
    }

internal fun driverAlreadyCalledCancelReply(group: List<OpenRide>): String {
    val called = group.firstOrNull { it.ride.status == RideStatus.ON_ROAD && !it.driverName.isNullOrBlank() }
    val driver = called?.driverName?.trim().orEmpty()
    val header = if (driver.isNotEmpty()) {
        "⚠️ *$driver já foi chamado.*"
    } else {
        "⚠️ *A base já estava chamando um motoqueiro.*"
    }
    val others = group.count { !it.isBeingFetched() }
    val rest = when (others) {
        0 -> ""
        1 -> "\nA outra moto, que estava na lista, já foi cancelada."
        else -> "\nAs outras $others motos, que estavam na lista, já foram canceladas."
    }
    return "$header\nPassei o seu cancelamento para a atendente.$rest"
}

/** Motoqueiro já chamado, ou com a mensagem para ele aberta: quem desfaz é a secretária. */
internal fun OpenRide.isBeingFetched(): Boolean = ride.status == RideStatus.ON_ROAD || ride.askedAt != null

/** Uma linha por pedido aberto; ação vazia = nenhum. */
internal fun cancelChoiceOptions(ctx: TalkContext): List<TalkOption<String>> =
    ctx.openRides.groupBy { it.ride.groupKey }.map { (key, group) ->
        TalkOption(key, "🏍️", "${formatRideNumbers(group.map { it.ride.number })}, para ${group.first().ride.dropoff}")
    } + TalkOption("", "↩️", "Nenhuma, deixar como está", listOf("nenhuma", "nao", "deixar", "voltar"))

internal fun cancelChoicePrompt(ctx: TalkContext): String =
    "⚠️ *Qual corrida você quer cancelar?*\n${formatOptions(cancelChoiceOptions(ctx))}"

/** As outras corridas abertas da pessoa, uma linha cada. */
private fun otherRidesLines(others: List<OpenRide>, ctx: TalkContext): List<String> = others.groupBy { it.ride.groupKey }.values.map { group ->
    val ride = group.first().ride
    val called = group.firstOrNull { it.ride.status == RideStatus.ON_ROAD }
    val situation = when {
        called != null -> "a base já chamou o motoqueiro"
        ride.status == RideStatus.QUOTE -> "falta combinar o valor"
        ride.status == RideStatus.SCHEDULED && ride.scheduledAt != null -> formatScheduledLower(ride.scheduledAt, ctx.now, ctx.settings.zoneId)
        else -> "está na lista"
    }
    "📝 ${formatRideNumbers(group.map { it.ride.number })}, para ${ride.dropoff}: $situation."
}

internal fun primaryOpenGroup(openRides: List<OpenRide>): List<OpenRide> {
    val anchor = openRides.firstOrNull { it.ride.status == RideStatus.ON_ROAD }
        ?: openRides.maxBy { it.ride.createdAt }
    val group = openRides.filter { it.ride.groupKey == anchor.ride.groupKey }
    return if (group.isNotEmpty()) group else listOf(anchor)
}

internal fun groupByKeyOrPrimary(openRides: List<OpenRide>, groupKey: String): List<OpenRide> {
    if (groupKey.isNotEmpty()) {
        val exact = openRides.filter { it.ride.groupKey == groupKey }
        if (exact.isNotEmpty()) return exact
    }
    return primaryOpenGroup(openRides)
}

/** Reapresenta a tela do passo atual (usado em mídia, cumprimento no meio, screenDelivered=false e "não entendi"). */
internal fun screenPromptFor(state: TalkState, ctx: TalkContext, prefix: String? = null): Pair<String, List<TalkEffect>> {
    val isOpen = Hours.isOpen(ctx.hours, ctx.settings.zoneId, ctx.now)
    return when (state.step) {
        TalkStep.START, TalkStep.MENU -> {
            val text = if (!isOpen) {
                val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
                val base = closedMenuPrompt(ctx, nextOpen)
                if (prefix.isNullOrBlank()) base else "$prefix\n$base"
            } else if (prefix.isNullOrBlank()) {
                mainMenuPrompt(ctx, withGreeting = true, withHint = true)
            } else {
                "$prefix\n${mainMenuPrompt(ctx, withGreeting = false, withHint = false)}"
            }
            text to emptyList()
        }

        TalkStep.CLOSED_MENU -> {
            val nextOpen = Hours.nextOpening(ctx.hours, ctx.settings.zoneId, ctx.now)
            val base = closedMenuPrompt(ctx, nextOpen)
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.ASK_NAME -> askNamePrompt(prefix) to emptyList()
        TalkStep.ASK_PICKUP -> askPickupPrompt(state.draft, ctx, prefix = prefix) to emptyList()
        TalkStep.ASK_PICKUP_AREA -> areaQuestion(state.draft.pickup, ctx, prefix) to emptyList()
        TalkStep.ASK_DROPOFF -> askDropoffPrompt(state.draft, prefix) to emptyList()
        TalkStep.ASK_DROPOFF_AREA -> areaQuestion(state.draft.dropoff, ctx, prefix) to emptyList()
        TalkStep.PARCEL_WHAT -> parcelWhatPrompt(prefix) to emptyList()
        TalkStep.PARCEL_RECEIVER -> parcelReceiverPrompt(prefix) to emptyList()
        TalkStep.PARCEL_PAYER -> parcelPayerPrompt(prefix) to emptyList()
        TalkStep.ASK_WHEN -> askWhenPrompt(prefix) to emptyList()
        TalkStep.REVIEW -> reviewPrompt(state.draft, state.shownPriceCents, ctx, prefix = prefix) to emptyList()
        TalkStep.EDIT_MENU -> {
            val base = editMenuPrompt(state.draft)
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.ROUND_TRIP -> {
            val base = roundTripPrompt(state.draft.dropoff)
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.ASK_WHICH -> whichPrompt(state, prefix) to emptyList()
        TalkStep.CONFIRM_AREA -> confirmAreaPrompt(state.draft, ctx, prefix) to emptyList()
        TalkStep.PRICE_ASK -> priceAskPrompt(state.draft, ctx, prefix) to emptyList()
        TalkStep.PRICE_SHOWN -> {
            val from = pricedPlace(state.draft.pickup, state.draft.pickupPlaceId, ctx.places, ctx.settings)
            val to = pricedPlace(state.draft.dropoff, state.draft.dropoffPlaceId, ctx.places, ctx.settings)
            val base = if (from != null && to != null) {
                priceShownPrompt(from, to, ctx, isOpen)
            } else {
                priceAskPrompt(state.draft, ctx)
            }
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.RIDE_OPEN -> if (ctx.openRides.isNotEmpty()) {
            val status = rideOpenStatus(ctx.openRides, ctx)
            val text = if (prefix.isNullOrBlank()) status.text else "$prefix\n${status.text}"
            text to status.effects
        } else {
            val base = mainMenuPrompt(ctx, withGreeting = prefix.isNullOrBlank(), withHint = prefix.isNullOrBlank())
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.CANCEL_CONFIRM -> if (ctx.openRides.isNotEmpty()) {
            val base = if (state.cancelGroupKey.isEmpty()) {
                cancelChoicePrompt(ctx)
            } else {
                cancelConfirmPrompt(groupByKeyOrPrimary(ctx.openRides, state.cancelGroupKey), ctx)
            }
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        } else {
            mainMenuPrompt(ctx, withGreeting = true, withHint = true) to emptyList()
        }

        TalkStep.ERASE_CONFIRM -> {
            val base = eraseConfirmPrompt()
            (if (prefix.isNullOrBlank()) base else "$prefix\n$base") to emptyList()
        }

        TalkStep.HANDOFF -> "" to emptyList()
    }
}
