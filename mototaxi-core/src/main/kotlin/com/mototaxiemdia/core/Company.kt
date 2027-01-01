package com.mototaxiemdia.core

/*
 * "Minha mãe vai comigo": vai mais alguém, e a pessoa não disse quantas motos. O robô não conclui o número: a frase vai sempre na observação,
 * e o valor de uma moto só não aparece até ela dizer quantas são ("2 motos", "uma moto só").
 */

private const val OPEN_COMPANY = "0|#gente"

private const val KIN_OR_FRIEND = "(?:mae|pai|vo|avo|filha|filho|irma|irmao|esposa|esposo|mulher|marido|nega|nora|genro|noiva|noivo|madrinha|padrinho|afilhada|afilhado|comadre|compadre|vizinha|vizinho|patroa|patrao|" +
    "tia|tio|sobrinha|sobrinho|prima|primo|sogra|sogro|cunhada|cunhado|neta|neto|namorada|namorado|amiga|amigo|colega|parceiro|parceira|menina|menino|muleque|moleque|crianca|criancas|nenem|bebe|familia|pessoal|turma)"
private const val MY = "(?:(?:a|o|as|os) )?(?:minha|meu|minhas|meus|uma?|outra|outro)"
private const val HOW_MANY_PEOPLE = "(?:dois|duas|tres|quatro|2|3|4|trio|dupla)"
private val SOMEONE_COMES = Regex(
    "\\b(?:vai|vao|vem|vou|vamos|vamo|ir|indo|vindo|ta|levar|levando|leva|tem|to|com|de)\\b.*\\b(?:comigo|cmg|junto|juntos|juntas|acompanhante|companhia|acompanhad[ao])\\b" +
        "|\\b(?:comigo|cmg|junto|juntos|juntas)\\b.*\\b(?:vai|vao|vem|vamos|vamo|ir|indo|vindo)\\b|\\b(?:acompanhad[ao]|acompanhando|acompanhante|acompanhar|casal)\\b|\\bnao (?:e|eh|sou|vou) so eu\\b|\\b(?:indo|vou|vamos|ir) com el[ae]s?\\b" +
        "|\\b(?:somos|tamo|tamos|estamos|vamos|vamo) (?:em )?(?:as |os )?$HOW_MANY_PEOPLE\\b|\\bno(?:s|is) $HOW_MANY_PEOPLE\\b" +
        "|\\beu (?:(?:e|mais) )?$MY (?:$KIN_OR_FRIEND\\b)|\\beu (?:e|mais) $MY\\b|\\beu mais $HOW_MANY_PEOPLE\\b|\\bnao (?:vou |to |estou )?sozinh[ao]\\b|\\b$MY $KIN_OR_FRIEND (?:e|mais) eu\\b|\\bvai (?:ir )?eu (?:e|mais|minha|meu)\\b|\\beu e (?:mais|o|a|os|as)\\b" +
        "|\\b(?:mais|juntou|extra) (?:uma?|1|2|3|dois|duas|tres|gente|alguem) ?(?:pessoa|pesoa|pessoas|passageiro|passagero|passageiros|gente|adultos?|criancas?)?\\b|\\bmais (?:gente|alguem)\\b" +
        "|\\b(?:levando|levar) $MY (?:[a-z]+ )?$KIN_OR_FRIEND\\b|\\b(?:vou|ir|indo|subindo|descendo)\\b.* com $MY $KIN_OR_FRIEND\\b",
)
/** A pessoa de quem se fala paga, espera ou ficou: não vai na garupa. */
private val NOT_ON_BOARD = Regex(
    "\\b(?:pagar|paga|pagou|dinheiro|encontrar|me (?:esperando|aguardando|esperar|espera)|receber|buscar|combinei|furou|desistiu|ficou|falou|falar|colo|(?<!nao e )(?<!nao eh )(?<!nao sou )(?<!nao vou )so eu|vou so(?! eu)|nao vai|onibus)\\b|(?<!nao )(?<!nao vou )(?<!nao to )(?<!nao estou )\\bsozinh[ao]\\b",
)
private val ONE_BIKE = Regex("(?:e |eh )?(?:(?:so|apenas|somente) (?:1|uma)(?: moto)?(?: mesmo| msm)?|(?:1|uma) (?:moto )?(?:so|mesmo|msm|basta))")

private fun saysOneBike(text: String): Boolean = ONE_BIKE.matches(splitWords(text).joinToString(" "))

internal fun mentionsCompany(text: String): Boolean {
    val said = splitWords(text).joinToString(" ")
    return SOMEONE_COMES.containsMatchIn(said) && !NOT_ON_BOARD.containsMatchIn(said)
}

private val PLACE_STEPS = setOf(
    TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.CONFIRM_AREA,
)

private fun concerns(state: TalkState): Boolean = state.step in PLACE_STEPS && !isPriceOnly(state.draft) && state.draft.kind == RideKind.PASSENGER

private fun saysPlaceToo(text: String, ctx: TalkContext): Boolean = hasAddressWord(text) || activePlaces(ctx.places).any { isInside(it.name, text) } ||
    areaSaidIn(text, ctx.settings.city) != null || linksAPlace(splitWords(SAME_TRIP.replace(splitWords(text).joinToString(" "), " ")))

/** "Na mesma viagem", "no mesmo caminho": não é lugar. */
private val SAME_TRIP = Regex("\\bn[ao] mesm[ao] (?:viagem|moto|corrida|caminho|hora)\\b")

/** A mensagem só avisa que vai mais alguém: anota e a mesma tela volta. Com lugar junto, o passo segue e a segunda parte cuida do valor. */
internal fun answerCompany(state: TalkState, text: String, ctx: TalkContext): TalkTurn? {
    if (hasOpenCompany(state.draft) && state.step == TalkStep.REVIEW && saysOneBike(text)) {
        val one = withCompany(state, text, state.draft)
        return advanceOrder(state.copy(draft = one, shownPriceCents = null, misses = 0), ctx, prefix = "🏍️ *Anotei: uma moto.*")
    }
    if (!concerns(state) || detectGlobalCommand(text) != null || !mentionsCompany(text) || saysPlaceToo(text, ctx)) return null
    val counted = RideUnderstanding.bikes(text)
    if (counted != null && counted !in 2..MAX_BIKES) return null
    if (counted != null && state.step == TalkStep.REVIEW) return null
    val (draft, prefix) = if (counted != null) {
        state.draft.copy(bikes = counted) to "🏍️ *Anotei: $counted motos.*"
    } else {
        state.draft to if (state.draft.bikes > 1) "📝 *Anotei o recado.*" else "📝 *Anotei. Cada moto leva uma pessoa: se precisar de mais de uma, escreva quantas.*"
    }
    val same = state.copy(draft = draft, misses = 0)
    val (reply, effects) = screenPromptFor(same, ctx, prefix = prefix)
    return TalkTurn(state = same, reply = reply, effects = effects)
}

/** O aviso de que vai mais alguém nunca some: vai inteiro na observação. */
internal fun notesCompany(before: TalkState, text: String): Boolean = concerns(before) && mentionsCompany(text)

/** Vai mais alguém e falta dizer quantas motos: o valor de uma só estaria errado. */
internal fun hasOpenCompany(draft: RideDraft): Boolean = OPEN_COMPANY in draft.released.lines()

/** Liga a dúvida quando a frase fala de mais alguém sem o número, e desliga quando a pessoa diz quantas motos são. */
internal fun withCompany(before: TalkState, text: String, draft: RideDraft): RideDraft {
    val counted = RideUnderstanding.bikes(text)
    val solved = draft.bikes > 1 || counted == 1 || saysOneBike(text)
    val open = !solved && draft.kind == RideKind.PASSENGER && (hasOpenCompany(draft) || notesCompany(before, text))
    val others = draft.released.lines().filter { it.isNotEmpty() && it != OPEN_COMPANY }
    return draft.copy(released = (others + listOfNotNull(OPEN_COMPANY.takeIf { open })).joinToString("\n"))
}
