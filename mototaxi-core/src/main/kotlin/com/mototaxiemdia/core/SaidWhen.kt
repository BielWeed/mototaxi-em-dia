package com.mototaxiemdia.core

/*
 * Dia e hora ditos fora da pergunta da hora. São duas barreiras:
 * 1. a mensagem que é SÓ dia ou hora ("amanhã às 23h" no lugar do endereço) fica anotada e a mesma pergunta volta;
 * 2. nenhum resumo sai "para agora" se a pessoa falou de dia ou hora e isso não ficou anotado: antes dele vem a pergunta da hora.
 */

private const val OPEN_WHEN = "0|#quando"

private const val NUMBER = "(?:\\d{1,2}|uma?|duas|dois|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze|quinze|vinte|trinta|quarenta|cinquenta|meia)"
private const val CLOCK = "(?:\\d{1,2}(?:h|hs|hr|hrs|hora|horas|min)\\d{0,2}(?:min)?)"

/** "Amanaha", "amnha", "minutinhos". */
private const val SPELLED = "(?:am[anh]{3,6}|minut(?:in|inho|inhos|os?))"

/** Sozinhas já dizem dia ou hora. Mês fica de fora: "15 de novembro" e "Primeiro de Maio" são rua e bairro. */
private val TIME = setOf(
    "amanha", "amanhaa", "amanh", "amnh", "amanhan", "hoje", "hj", "manha", "manhazinha", "manhanzinha", "cedo", "cedinho", "tarde", "trde", "tardinha", "tardezinha", "noite", "noitinha",
    "madrugada", "madrugadinha", "almoco", "almco", "janta", "jantar", "escurecer", "anoitecer", "amanhecer", "clarear", "semana", "hora", "horas", "hr", "hrs", "horario", "minuto", "minutos",
    "segunda", "segnda", "terca", "quarta", "quinta", "sexta", "sabado", "domingo", "feira",
)
private val AROUND_TIME = setOf(
    "a", "o", "as", "os", "no", "na", "nos", "nas", "da", "do", "das", "dos", "de", "di", "em", "pra", "pras", "pro", "pros", "para", "p", "ao", "ate", "la", "por", "volta", "perto", "antes", "depois", "dps",
    "msm", "mesmo", "so", "quero", "queria", "preciso", "precisando", "pode", "ser", "agendar", "marcar", "marca", "marque", "agenda", "manda", "mandar", "moto", "eh", "to", "tem", "que", "ter",
    "umas", "uns", "comeco", "comecinho", "fim", "final", "finalzinho", "finzinho", "bem", "qdo", "qd", "mes", "ano", "primeiro", "passando", "tiquin", "tiquinho", "meio", "meia", "boca", "cair", "entre", "e", "ou", "q", "vem", "proxima", "proximo", "outra", "outro", "cravado", "ponto",
    "logo", "mais", "pouco", "pouquinho", "cadin", "assim", "quando", "h", "hs", "min", "cafe", "dia", "favor", "pfv", "moco", "moca", "oi", "opa", "ola", "qualquer", "daqui", "daki",
)
private val TIME_PHRASE = Regex(
    "\\b(?:$CLOCK|$NUMBER (?:e|pra|pras|para as|pro) (?:$NUMBER|pouco|pouquinho)|dia (?:\\d{1,2}|primeiro)|(?:as|pras|pelas|umas|das) $NUMBER|$NUMBER (?:h|hs|hr|hrs)|meio dia|mais tarde|logo mais|outro dia|outra hora|(?:daqui|daki) (?:a )?(?:(?:um|uns|umas) )?(?:pouco|pouquinho|$NUMBER))\\b",
)
private val DATE = Regex("\\b\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?\\b|\\b\\d{1,2}:\\d{2}\\b")
private val TIME_WORD = Regex("$NUMBER|$CLOCK|$SPELLED")

/** "Semana que vem", "depois do almoço", "de tardinha": marcam a corrida mesmo no meio de outra frase. */
private val LATER = Regex(
    "\\b(?:amanha|amnh|semana que vem|mais tarde|logo mais|depois do (?:almoco|servico|trabalho|culto|expediente)|antes do almoco|(?:de|a) (?:tardinha|noitinha|manhazinha|tardezinha)|(?:segunda|terca|quarta|quinta|sexta) feira|(?:no )?(?:sabado|domingo))\\b",
)

/** A mensagem inteira fala de quando, e de mais nada. */
internal fun isOnlyWhen(text: String, ctx: TalkContext): Boolean {
    val said = stripLeadingGreeting(text, activePlaces(ctx.places).map { it.name })
    val words = splitWords(said)
    val plain = words.joinToString(" ")
    val strong = words.any { it in TIME || Regex(SPELLED).matches(it) } || TIME_PHRASE.containsMatchIn(plain) || DATE.containsMatchIn(said)
    return strong && words.all { it in TIME || it in AROUND_TIME || TIME_WORD.matches(it) } && activePlaces(ctx.places).none { isInside(it.name, said) }
}

private val LISTENS = setOf(
    TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.PARCEL_WHAT, TalkStep.PARCEL_RECEIVER,
    TalkStep.PARCEL_PAYER, TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.ASK_WHICH, TalkStep.CONFIRM_AREA,
)

private fun hearsWhen(state: TalkState, text: String, ctx: TalkContext): Boolean =
    // Em "Qual dos dois?", "a segunda" é a opção, e não o dia.
    state.step in LISTENS && state.step != TalkStep.ASK_WHICH && !isPriceOnly(state.draft) && detectGlobalCommand(text) == null && isOnlyWhen(text, ctx)

/** Só dia ou hora no lugar de outra resposta: anota e repete a pergunta, ou pergunta a hora se ela não ficou clara. */
internal fun answerOnlyWhen(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    if (!hearsWhen(state, text, ctx)) return null
    // "16:30" sozinho é hora: o leitor só a reconhece com o "às" na frente.
    val read = listOf(text, "às $text").firstNotNullOfOrNull { WhenReader.read(it, ctx.now, ctx.settings.zoneId) }
    val check = validateScheduled(read?.at, ctx)
    val at = check.validAt
    val onSummary = state.step == TalkStep.REVIEW || state.step == TalkStep.EDIT_MENU
    if (at == null) {
        val next = state.copy(step = TalkStep.ASK_WHEN, editing = state.editing || onSummary, misses = 0)
        return TalkTurn(state = next, reply = check.rejectedReason?.let { "$it\nEscolha outro horário para marcar." } ?: askWhenPrompt("🤔 *Não ficou claro o dia e a hora.*"))
    }
    val noted = state.copy(draft = state.draft.copy(scheduledAt = at), shownPriceCents = null, misses = 0)
    if (onSummary) return advanceOrder(noted.copy(step = TalkStep.REVIEW), ctx)
    val (reply, effects) = screenPromptFor(noted, ctx, prefix = "📅 *Anotei: ${formatScheduled(at, ctx.now, ctx.settings.zoneId)}.*")
    return TalkTurn(state = noted, reply = reply, effects = effects)
}

/** O dia e a hora já têm onde ficar: a mensagem não vai na observação nem conta como lugar. */
internal fun wasOnlyWhen(before: TalkState, text: String, ctx: TalkContext): Boolean = hearsWhen(before, text, ctx)

private fun mentionsWhen(text: String, ctx: TalkContext): Boolean {
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId)
    return u.scheduledAt != null || u.whenUnclear || LATER.containsMatchIn(splitWords(text).joinToString(" "))
}

/** A segunda barreira: passa por aqui todo turno do pedido, depois de pronto. */
internal fun askOpenWhen(before: TalkState, input: TalkInput, turn: TalkTurn, ctx: TalkContext): TalkTurn {
    if (turn.state.step !in LISTENS && turn.state.step != TalkStep.ASK_WHEN && turn.state.step != TalkStep.ASK_NAME || isPriceOnly(turn.state.draft)) return turn
    val answeredNow = before.step == TalkStep.ASK_WHEN && turn.state.step != TalkStep.ASK_WHEN && !ctx.timedOut
    val marked = OPEN_WHEN in turn.state.draft.released.lines()
    val said = input.kind == InputKind.TEXT && before.step != TalkStep.ASK_WHEN && mentionsWhen(input.text, ctx)
    val open = turn.state.draft.scheduledAt == null && !answeredNow && (marked || said)
    val released = (turn.state.draft.released.lines().filter { it.isNotEmpty() && it != OPEN_WHEN } + listOfNotNull(OPEN_WHEN.takeIf { open })).joinToString("\n")
    val state = turn.state.copy(draft = turn.state.draft.copy(released = released))
    if (!open || state.step != TalkStep.REVIEW) return turn.copy(state = state)
    val kept = turn.reply.orEmpty().lines().takeWhile { "📋" !in it }
    return turn.copy(
        state = state.copy(step = TalkStep.ASK_WHEN, editing = true, shownPriceCents = null, misses = 0),
        reply = (kept + "📅 *Você falou em dia ou hora. Para quando é a corrida?*" + "Por exemplo: *amanhã 7 da manhã* ou *agora*.").joinToString("\n"),
    )
}
