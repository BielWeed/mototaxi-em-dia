package com.mototaxiemdia.core

/*
 * Só dia ou hora ("amanhã às 23h") no lugar de um endereço. Vale apenas quando o robô perguntou a busca ou o destino, e quando a mensagem
 * INTEIRA é dia ou hora: "almoço", "feira" e "só um minuto" não são, e seguem como qualquer outra resposta.
 * Com hora clara, fica anotada e a mesma pergunta volta. Sem ela, o robô pergunta a hora UMA vez; sem resposta clara, passa para a atendente.
 */

/** O dia dito sem hora, esperando a resposta: "0|#quando amanhã". */
private const val OPEN_WHEN = "0|#quando "

private const val COUNT = "(?:\\d{1,2}|uma?|duas|dois|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze|quinze|vinte|trinta|quarenta|cinquenta|meia)"
private const val DAY = "(?:(?:depois de )?(?:amn|am[anh]{3,6})h?|hoje|hj|(?:(?:proxima|proximo) )?(?:segunda|segnda|terca|quarta|quinta|sexta)(?: feira)?(?: que vem)?|" +
    "(?:(?:proxima|proximo) )?(?:sabado|domingo)(?: que vem)?|dia \\d{1,2}(?: \\d{1,2})?(?: \\d{2,4})?)"
private const val HOUR = "(?:\\d{1,2}(?:h|hs|hr|hrs|hora|horas)(?:\\d{2})?(?:min)?|$COUNT (?:h|hs|hr|hrs|horas)|(?:as|pras|pelas|umas) $COUNT|$COUNT (?:pra|pras|para) (?:as )?$COUNT|$COUNT e $COUNT|meio dia|meia noite|" +
    "(?:daqui|daki) (?:a )?(?:uns |umas )?$COUNT ?(?:min|minuto|minutos|h|hr|hrs|hora|horas))"
private const val PART = "(?:(?:fim|final|comeco) (?:de|da) )?(?:manha|manhazinha|manhanzinha|tarde|tardinha|tardezinha|noite|noitinha|madrugada|cedo|cedinho)"
private const val LINK = "(?:pra|pras|para|pro|p|as|a|o|no|na|de|da|do|em|la|pelas|por volta|e|$COUNT)"
private val ONLY_WHEN = Regex("(?:$LINK )*(?:$DAY|$HOUR)(?: (?:$LINK|$DAY|$HOUR|$PART))*|(?:$LINK )*$PART (?:$LINK )*(?:$DAY|$HOUR)(?: (?:$LINK|$HOUR|$PART))*")
/** "Hoje", "pra hoje": não marca hora nenhuma, e costuma ser agora mesmo. */
private val JUST_TODAY = Regex("(?:$LINK |eh )*(?:hoje|hj)")
private val HAS_DAY = Regex("\\b$DAY\\b")
private val CLOCK = Regex("\\b(\\d{1,2}):(\\d{2})\\b")
private val CALENDAR = Regex("\\b(?:dia )?(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?\\b", RegexOption.IGNORE_CASE)

private fun whenWords(text: String): String =
    splitWords(CALENDAR.replace(CLOCK.replace(text, "$1h$2")) { "dia " + it.groupValues.drop(1).joinToString(" ") }).joinToString(" ")

/** A mensagem inteira é dia ou hora, e mais nada. */
internal fun isOnlyWhen(text: String): Boolean = whenWords(text).let { ONLY_WHEN.matches(it) && !JUST_TODAY.matches(it) }

private val ASKS_PLACE = setOf(TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA)

private fun hearsWhen(state: TalkState, text: String, ctx: TalkContext): Boolean =
    state.step in ASKS_PLACE && !isPriceOnly(state.draft) && isOnlyWhen(text) && activePlaces(ctx.places).none { isInside(it.name, text) }

private fun RideDraft.openWhen(): String? = released.lines().firstOrNull { it.startsWith(OPEN_WHEN) }?.removePrefix(OPEN_WHEN)

private fun RideDraft.withOpenWhen(said: String?): RideDraft =
    copy(released = (released.lines().filter { it.isNotEmpty() && !it.startsWith(OPEN_WHEN) } + listOfNotNull(said?.let { OPEN_WHEN + it })).joinToString("\n"))

/** A pergunta da hora veio de um dia dito no lugar do endereço? */
internal fun waitsWhen(draft: RideDraft): Boolean = draft.openWhen() != null

internal fun answerOnlyWhen(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    if (!hearsWhen(state, text, ctx)) return null
    // "16:30" sozinho é hora: o leitor só a reconhece com o "às" na frente.
    val read = listOf(text, "às $text").firstNotNullOfOrNull { WhenReader.read(it, ctx.now, ctx.settings.zoneId) }
    val check = validateScheduled(read?.at, ctx)
    val at = check.validAt
    if (at == null) {
        if (waitsWhen(state.draft)) return handOver(state, text, ctx)
        val next = state.copy(step = TalkStep.ASK_WHEN, draft = state.draft.copy(scheduledAt = null).withOpenWhen(collapseSpaces(text)), misses = 0)
        return TalkTurn(state = next, reply = check.rejectedReason?.let { "$it\nEscolha outro horário para marcar." } ?: askWhenPrompt())
    }
    val noted = state.copy(draft = state.draft.copy(scheduledAt = at).withOpenWhen(null), shownPriceCents = null, misses = 0)
    val (reply, effects) = screenPromptFor(noted, ctx, prefix = "📅 *Anotei: ${formatScheduled(at, ctx.now, ctx.settings.zoneId)}.*")
    return TalkTurn(state = noted, reply = reply, effects = effects)
}

/** O dia e a hora já têm onde ficar: a mensagem não vai na observação nem conta como lugar. */
internal fun wasOnlyWhen(before: TalkState, text: String, ctx: TalkContext): Boolean = hearsWhen(before, text, ctx)

/** "Amanhã", e depois "23h": é amanhã às 23h, e não hoje. */
internal fun withDaySaid(state: TalkState, text: String, ctx: TalkContext): String {
    val day = state.draft.openWhen()?.takeIf { state.step == TalkStep.ASK_WHEN && HAS_DAY.containsMatchIn(whenWords(it)) } ?: return text
    val saysHour = isOnlyWhen(text) || WhenReader.read(text, ctx.now, ctx.settings.zoneId) != null
    return if (saysHour && !HAS_DAY.containsMatchIn(whenWords(text))) "$day $text" else text
}

private fun handOver(state: TalkState, answer: String, ctx: TalkContext): TalkTurn {
    val said = listOf(state.draft.said, state.draft.openWhen().orEmpty(), collapseSpaces(answer)).filter { it.isNotEmpty() }.joinToString("\n")
    return callAttendant(state.copy(draft = state.draft.copy(said = said).withOpenWhen(null), shownPriceCents = null), ctx, gaveUp = true)
}

/** Passa por aqui todo turno do pedido: a pergunta da hora não se repete, e nenhum resumo sai sem a resposta dela. */
internal fun closeOpenWhen(before: TalkState, input: TalkInput, turn: TalkTurn, ctx: TalkContext): TalkTurn {
    if (!waitsWhen(turn.state.draft) || turn.state.step == TalkStep.HANDOFF) return turn
    val answered = before.step == TalkStep.ASK_WHEN && waitsWhen(before.draft)
    val now = answered && turn.understood && turn.state.step != TalkStep.ASK_WHEN && isNow(input.text)
    if (turn.state.draft.scheduledAt != null || now) return turn.copy(state = turn.state.copy(draft = turn.state.draft.withOpenWhen(null)))
    // A pergunta que não chegou à pessoa pode voltar.
    val again = answered && ctx.screenDelivered && turn.state.step == TalkStep.ASK_WHEN
    if (!again && turn.state.step != TalkStep.REVIEW) return turn
    return handOver(before, if (input.kind == InputKind.TEXT) input.text else "", ctx)
}
