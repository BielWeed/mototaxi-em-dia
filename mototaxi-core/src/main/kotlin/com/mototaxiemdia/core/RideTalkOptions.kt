package com.mototaxiemdia.core

import java.text.Normalizer
import java.util.Locale

internal data class TalkOption<A>(
    val action: A,
    val emoji: String,
    val label: String,
    val keywords: List<String> = emptyList(),
    /** Só a mensagem inteira escolhe: "deixa eu ver com minha mãe" não é "deixa". */
    val wholeOnly: Boolean = false,
)

/** Que "sim" vale na opção 1 da tela. */
internal enum class FirstOption {
    /** Lista comum: número ou frase da opção. */
    ANY,

    /** Resumo do pedido: também um "sim" claro ([isClearYes]). */
    CLEAR_YES,

    /** Cancelar e apagar: só o número ou a frase da lista. "Ok", "certo", "beleza" e o polegar perguntam de novo. */
    EXACT,
}

internal enum class MenuAction { RIDE, PARCEL, PRICE, ATTENDANT }
internal enum class ClosedAction { SCHEDULE, PRICE, ATTENDANT }
internal enum class ReviewAction { CONFIRM, EDIT, SCHEDULE, CANCEL }
internal enum class EditAction { PARCEL_WHAT, PICKUP, DROPOFF, PARCEL_RECEIVER, PARCEL_PAYER, WHEN, BACK }
internal enum class RoundTripAction { SEND_ATTENDANT, ONE_WAY, SCHEDULE, CANCEL }
internal enum class ParcelPayerAction { SENDER, RECEIVER }
internal enum class PriceShownAction { ORDER, ATTENDANT }
internal enum class RideOpenAction { ATTENDANT, CANCEL }
internal enum class CancelConfirmAction { YES, NO }
internal enum class EraseConfirmAction { YES, NO }
internal enum class PickupSavedAction { USE_LAST }
internal enum class GlobalCommand { ATTENDANT, CANCEL, MENU, BACK, ERASE }

private val ACCENTS = Regex("\\p{Mn}+")
private val NON_ALNUM = Regex("[^a-z0-9]+")
private val SPACES = Regex("\\s+")
private val NORMALIZED_BREAKS = Regex("[ \\t]+")
private val DIGIT_KEYCAP = Regex("^([0-9])\\uFE0F?\\u20E3$")
private val NUMBER_PREFIX = Regex("^(?:opcao|numero|num|n)?\\s*(0|[1-9][0-9]?)$")
private val HAS_LETTER = Regex("[\\p{L}]")
private val LAUGH_TOKEN = Regex("^(?:k+|(?:ha)+|h?(?:ah)+|(?:he)+|(?:hi)+|(?:hu)+|(?:rs)+|(?:ja)+|(?:hue)+)$")

internal fun normalizePlain(text: String): String {
    val noMarks = ACCENTS.replace(Normalizer.normalize(text.trim(), Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    return NON_ALNUM.replace(noMarks, " ").trim()
}

internal fun wordsOf(text: String): List<String> =
    normalizePlain(text).takeIf { it.isNotEmpty() }?.split(' ').orEmpty()

internal fun <A> formatOptions(options: List<TalkOption<A>>): String =
    options.mapIndexed { index, opt -> "${index + 1}. ${opt.emoji} ${opt.label}" }.joinToString("\n")

internal fun mainMenuOptions(settings: BaseSettings): List<TalkOption<MenuAction>> = buildList {
    add(TalkOption(MenuAction.RIDE, "🏍️", "Pedir uma moto", listOf("pedir moto", "moto", "corrida", "pedir corrida", "quero uma moto")))
    if (settings.acceptsParcels) {
        add(TalkOption(MenuAction.PARCEL, "📦", "Mandar uma encomenda", listOf("mandar encomenda", "encomenda", "entrega", "fazer entrega")))
    }
    add(TalkOption(MenuAction.PRICE, "💰", "Saber o preço", listOf("preco", "valor", "tabela", "quanto custa", "quanto fica", "ver preco")))
    add(TalkOption(MenuAction.ATTENDANT, "💬", "Falar com a atendente", listOf("atendente", "falar com atendente", "humano", "secretaria")))
}

internal fun closedMenuOptions(nextOpen: Long?, now: Long, zoneId: String): List<TalkOption<ClosedAction>> = buildList {
    if (nextOpen != null) {
        val (_, afterOption) = formatOpeningLabel(nextOpen, now, zoneId)
        add(
            TalkOption(
                ClosedAction.SCHEDULE,
                "📅",
                "Marcar uma corrida para $afterOption",
                listOf("marcar uma corrida", "marcar corrida", "marcar", "agendar", "outra hora"),
            ),
        )
    }
    add(TalkOption(ClosedAction.PRICE, "💰", "Saber o preço", listOf("preco", "valor", "quanto custa", "quanto fica", "ver preco")))
    if (nextOpen == null) {
        add(TalkOption(ClosedAction.ATTENDANT, "💬", "Falar com a atendente", listOf("atendente", "falar com atendente", "humano")))
    }
}

private val ABANDON_WORDS = listOf(
    "desistir", "desisto", "quero desistir", "cancelar", "cancela", "pode cancelar", "quero cancelar", "cancelar tudo", "cancelar o pedido",
    "cancela o pedido", "nao quero", "nao quero mais", "nao preciso mais", "deixa pra la", "deixa quieto", "deixa",
)

internal fun reviewOptions(draft: RideDraft, shownPriceCents: Long?): List<TalkOption<ReviewAction>> = buildList {
    if (shownPriceCents == null) {
        add(
            TalkOption(
                ReviewAction.CONFIRM,
                "📩",
                "Mandar para a atendente",
                listOf("mandar pra atendente", "enviar para a atendente", "enviar pra atendente", "confirmar"),
            ),
        )
    } else {
        add(TalkOption(ReviewAction.CONFIRM, "✅", "Confirmar", listOf("confirmar", "confirmo", "confirmar corrida", "confirmar entrega")))
    }
    add(TalkOption(ReviewAction.EDIT, "✏️", "Mudar alguma coisa", listOf("mudar", "alterar", "corrigir", "editar", "trocar")))
    // O 3 é sempre o dia e a hora, e o 4 é sempre desistir: quem responde sem reler a lista não perde o pedido.
    // Só no resumo com valor e sem data a palavra no meio da frase escolhe; nos outros, a frase é lida inteira ("quero marcar pra amanhã às 8h").
    val scheduleLabel = if (draft.scheduledAt != null) "Trocar o dia e a hora" else "Marcar para outra hora"
    val scheduleWords = listOf("marcar", "agendar", "outra hora", "marcar hora", "trocar a hora", "trocar o dia")
    add(TalkOption(ReviewAction.SCHEDULE, "📅", scheduleLabel, scheduleWords, wholeOnly = shownPriceCents == null || draft.scheduledAt != null))
    add(TalkOption(ReviewAction.CANCEL, "❌", "Desistir", ABANDON_WORDS, wholeOnly = true))
}

internal fun editMenuOptions(draft: RideDraft): List<TalkOption<EditAction>> = buildList {
    if (draft.kind == RideKind.PARCEL) {
        add(TalkOption(EditAction.PARCEL_WHAT, "📦", "O que é a encomenda", listOf("encomenda", "o que e", "item")))
        add(TalkOption(EditAction.PICKUP, "📍", "Onde pegar", listOf("pegar", "origem", "retirada", "buscar")))
        add(TalkOption(EditAction.DROPOFF, "🏁", "Onde entregar", listOf("entregar", "destino", "entrega")))
        add(TalkOption(EditAction.PARCEL_RECEIVER, "👤", "Quem recebe", listOf("recebe", "destinatario", "recebedor")))
        add(TalkOption(EditAction.PARCEL_PAYER, "💵", "Quem paga", listOf("paga", "pagamento", "pagador")))
    } else {
        add(TalkOption(EditAction.PICKUP, "📍", "Onde buscar", listOf("buscar", "busca", "origem", "endereco de busca")))
        add(TalkOption(EditAction.DROPOFF, "🏁", "Para onde vai", listOf("destino", "ir para", "onde vai", "para onde")))
    }
    val whenLabel = if (draft.scheduledAt != null) "Trocar a hora" else "Marcar para outra hora"
    add(TalkOption(EditAction.WHEN, "📅", whenLabel, listOf("hora", "horario", "hora marcada", "marcar", "agendar", "quando")))
    add(TalkOption(EditAction.BACK, "↩️", "Voltar ao resumo", listOf("voltar", "resumo", "manter", "nada")))
}

internal fun roundTripOptions(dropoff: String): List<TalkOption<RoundTripAction>> = listOf(
    TalkOption(
        RoundTripAction.SEND_ATTENDANT,
        "📩",
        "Mandar para a atendente",
        listOf("mandar pra atendente", "enviar para a atendente", "enviar pra atendente", "espera e volta", "ida e volta"),
    ),
    TalkOption(
        RoundTripAction.ONE_WAY,
        "🏍️",
        onlyOneWayLabel(dropoff),
        listOf("so a ida", "so ida", "apenas ida", "somente ida", "ida"),
    ),
    TalkOption(RoundTripAction.SCHEDULE, "📅", "Marcar para outra hora", listOf("marcar", "agendar", "outra hora", "marcar hora"), wholeOnly = true),
    TalkOption(
        RoundTripAction.CANCEL,
        "❌",
        "Desistir",
        ABANDON_WORDS,
        wholeOnly = true,
    ),
)

internal fun parcelPayerOptions(): List<TalkOption<ParcelPayerAction>> = listOf(
    TalkOption(ParcelPayerAction.SENDER, "🙋", "Quem manda", listOf("eu", "eu pago", "manda", "remetente", "quem envia", "aqui")),
    TalkOption(ParcelPayerAction.RECEIVER, "🏠", "Quem recebe", listOf("recebe", "destinatario", "quem vai receber", "ele paga", "ela paga", "la")),
)

internal fun priceShownOptions(isOpen: Boolean): List<TalkOption<PriceShownAction>> = listOf(
    if (isOpen) {
        TalkOption(PriceShownAction.ORDER, "🏍️", "Pedir essa corrida", listOf("pedir", "pedir corrida", "essa corrida", "quero", "pedir moto"))
    } else {
        TalkOption(PriceShownAction.ORDER, "📅", "Marcar essa corrida", listOf("marcar", "marcar corrida", "essa corrida", "agendar"))
    },
    TalkOption(PriceShownAction.ATTENDANT, "💬", "Falar com a atendente", listOf("atendente", "falar com atendente", "humano")),
)

internal fun rideOpenOptions(cancelAlreadyAsked: Boolean): List<TalkOption<RideOpenAction>> = buildList {
    add(TalkOption(RideOpenAction.ATTENDANT, "💬", "Falar com a atendente", listOf("atendente", "falar com atendente", "humano")))
    if (!cancelAlreadyAsked) {
        add(TalkOption(RideOpenAction.CANCEL, "❌", "Desistir da corrida", listOf("desistir", "cancelar", "cancelar corrida", "cancela")))
    }
}

internal fun cancelConfirmOptions(scheduled: Boolean): List<TalkOption<CancelConfirmAction>> = listOf(
    TalkOption(CancelConfirmAction.YES, "❌", "Sim, cancelar", listOf("sim", "sim cancelar", "sim pode cancelar", "cancelar", "pode cancelar", "cancela", "quero cancelar")),
    TalkOption(
        CancelConfirmAction.NO,
        "↩️",
        if (scheduled) "Não, deixar marcada" else "Não, manter a corrida",
        listOf("nao", "nao cancelar", "nao quero cancelar", "nao pode deixar", "nao deixa", "nao precisa", "deixar marcada", "deixar", "manter", "manter a corrida", "voltar"),
    ),
)

internal fun eraseConfirmOptions(): List<TalkOption<EraseConfirmAction>> = listOf(
    TalkOption(
        EraseConfirmAction.YES,
        "🗑️",
        "Sim, apagar meus dados",
        listOf("sim", "sim apagar", "sim pode apagar", "apagar meus dados", "apagar dados", "apagar", "pode apagar"),
    ),
    TalkOption(
        EraseConfirmAction.NO,
        "↩️",
        "Não, manter meus dados",
        listOf("nao", "nao apagar", "manter", "manter meus dados", "cancelar", "voltar"),
    ),
)

internal fun pickupSavedOptions(lastPickup: String): List<TalkOption<PickupSavedAction>> = listOf(
    TalkOption(
        PickupSavedAction.USE_LAST,
        "📍",
        lastPickup,
        listOf(
            "o da ultima vez", "da ultima vez", "ultima vez", "mesmo lugar",
            "mesmo endereco", "aqui em casa", "em casa", "o mesmo", "ultimo", "no mesmo lugar", "no mesmo endereco",
            "o mesmo lugar", "o mesmo endereco", "o mesmo da ultima vez", "mesmo da ultima vez", "o ultimo", "o de sempre", "minha casa", "na minha casa",
        ),
        wholeOnly = true,
    ),
)

/** Reconhece número da tela ("1", "1.", "1)", "opção 1", "1️⃣"), nunca aceita "?" ou número no meio de endereço. */
internal fun parseMenuNumber(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || '?' in trimmed) return null
    DIGIT_KEYCAP.matchEntire(trimmed)?.let { return it.groupValues[1].toInt() }
    val stripped = trimmed.trimEnd('.', ')', '-', '!', ' ')
    val plain = normalizePlain(stripped)
    val match = NUMBER_PREFIX.matchEntire(plain) ?: return null
    return match.groupValues[1].toIntOrNull()
}

private val HESITATION_WORDS = setOf("mas", "porem", "todavia", "talvez", "antes", "depois", "acho", "sera")
private val NEGATION_WORDS = setOf("nao", "nem", "nunca")
private val POLITE_WORDS = Regex("^(?:por favor|pfv|pf) | (?:por favor|pfv|pf)$")

/**
 * Escolhe uma opção da lista única por número ou por escrito.
 * Em telas de confirmação ([first] diferente de ANY), a opção 1 só casa por número, pelo "sim" que [FirstOption] descreve
 * ou por frase clara sem interrogação, negação ou ressalva ("sim?" e "ok, mas..." nunca confirmam).
 */
internal fun <A> matchOption(
    text: String,
    options: List<TalkOption<A>>,
    first: FirstOption = FirstOption.ANY,
): A? {
    if (options.isEmpty()) return null
    val deciding = first != FirstOption.ANY
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null

    // Número direto no texto inteiro ou logo após um cumprimento ("oi, 1").
    parseMenuNumber(trimmed)?.let { num ->
        if (num in 1..options.size) return options[num - 1].action
        return null
    }
    if (first == FirstOption.CLEAR_YES && isClearYes(trimmed)) {
        return options.first().action
    }

    val core = if (deciding) trimmed else stripLeadingGreeting(trimmed)
    if (core.isEmpty()) return null
    if (!deciding) {
        parseMenuNumber(core)?.let { num ->
            if (num in 1..options.size) return options[num - 1].action
            return null
        }
    }

    val plain = normalizePlain(core)
    if (plain.isEmpty()) return null
    val politeless = POLITE_WORDS.replace(plain, "").trim()
    val words = plain.split(' ')
    val hasQuestion = '?' in trimmed
    val hasHesitation = words.any { it in HESITATION_WORDS }
    val hasNegation = words.any { it in NEGATION_WORDS }

    val exactMatches = options.filterIndexed { index, opt ->
        if (deciding && index == 0 && (hasQuestion || hasHesitation || hasNegation)) {
            false
        } else {
            val candidates = listOf(normalizePlain(opt.label)) + opt.keywords.map(::normalizePlain)
            plain in candidates || (politeless.isNotEmpty() && politeless in candidates)
        }
    }
    if (exactMatches.size == 1) return exactMatches.first().action
    if (exactMatches.size > 1) return null

    // Em telas de decisão, não faz correspondência parcial frouxa na opção 1.
    val partialMatches = options.filterIndexed { index, opt ->
        if (opt.wholeOnly || (deciding && index == 0)) {
            false
        } else {
            val candidates = listOf(normalizePlain(opt.label)) + opt.keywords.map(::normalizePlain)
            candidates.any { cand ->
                if (cand.isEmpty()) return@any false
                val candWords = cand.split(' ')
                // "Não quero cancelar" não é "não quero": frase com negação só vale inteira.
                if (hasNegation || candWords.any { it in NEGATION_WORDS }) return@any false
                // Exige que o texto contenha todas as palavras da frase de opção em sequência.
                containsSublist(words, candWords)
            }
        }
    }
    return partialMatches.singleOrNull()?.action
}

private fun containsSublist(haystack: List<String>, needle: List<String>): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    for (i in 0..(haystack.size - needle.size)) {
        if (needle.indices.all { haystack[i + it] == needle[it] }) return true
    }
    return false
}

internal fun stripLeadingGreeting(text: String, names: List<String> = emptyList()): String {
    val split = splitSmallTalk(text, names)
    return if (split.kind == SmallTalkKind.GREETING && split.rest.isNotEmpty()) split.rest else text.trim()
}

/** Risadas puras ("kkkk", "hahaha", "rsrs") não são cumprimento: caem em "Não entendi" (cena 8). */
internal fun isLaughOnly(text: String): Boolean {
    val words = wordsOf(text)
    return words.isNotEmpty() && words.all { LAUGH_TOKEN.matches(it) }
}

private val MENU_COMMANDS = setOf("menu", "menu principal", "inicio", "recomecar", "comeco", "voltar ao menu", "voltar pro menu")
private val BACK_COMMANDS = setOf("voltar", "volta", "passo anterior", "anterior")
private val ATTENDANT_COMMANDS = setOf(
    "atendente", "falar com a atendente", "falar com atendente", "quero falar com a atendente",
    "quero falar com atendente", "chamar atendente", "chama a atendente", "falar com alguem",
    "humano", "falar com humano", "secretaria", "falar com a secretaria", "falar com a base",
)
private val CANCEL_COMMANDS = setOf(
    "cancelar", "cancela", "cancelar corrida", "cancelar a corrida", "cancelar minha corrida",
    "desistir", "desistir da corrida", "desisto", "quero cancelar",
)
private val ERASE_COMMANDS = setOf(
    "apagar meus dados", "apagar dados", "excluir meus dados", "excluir dados", "apagar", "esquecer meus dados",
)

/** Reconhece comandos globais sozinhos ou após cumprimento ("oi, atendente", "opa, voltar"). */
internal fun detectGlobalCommand(text: String): GlobalCommand? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val candidates = buildList {
        add(normalizePlain(trimmed))
        val after = afterGreeting(trimmed)
        if (after.isNotBlank()) add(normalizePlain(after))
    }.filter { it.isNotEmpty() }

    for (plain in candidates) {
        when (plain) {
            in ATTENDANT_COMMANDS -> return GlobalCommand.ATTENDANT
            in MENU_COMMANDS -> return GlobalCommand.MENU
            in BACK_COMMANDS -> return GlobalCommand.BACK
            in ERASE_COMMANDS -> return GlobalCommand.ERASE
            in CANCEL_COMMANDS -> return GlobalCommand.CANCEL
        }
    }
    return null
}

/**
 * Encomenda proibida por lei ou segurança (Lei 12.009/2009): gás, combustível, inflamável, arma, droga, animal.
 * Checa por palavra inteira para não barrar textos comuns como "água sem gás" só se não tiver "sem gas".
 */
private val FORBIDDEN_WORDS = setOf(
    "gas", "botijao", "glp",
    "combustivel", "combustiveis", "gasolina", "etanol", "alcool", "diesel", "querosene",
    "inflamavel", "inflamaveis", "explosivo", "explosivos", "polvora", "thinner", "solvente", "toxico", "veneno",
    "arma", "armas", "revolver", "pistola", "espingarda", "municao", "municoes",
    "droga", "drogas", "maconha", "cocaina", "crack", "entorpecente",
)
private val ANIMAL_WORDS = setOf(
    "animal", "animais", "cachorro", "cachorra", "cao", "gato", "gata", "passarinho", "passaro", "pet", "galinha", "filhote",
)
private val ANIMAL_SUPPLIES = setOf(
    "racao", "remedio", "comida", "coleira", "brinquedo", "cama", "caminha", "roupa", "areia", "vacina", "casinha", "petisco",
)
/** Por palavra inteira: "com gas" não pode apagar o começo de "com gasolina". */
private val HARMLESS_PHRASES = Regex("\\b(?:sem gas|com gas|alcool em gel|alcool gel|garrafas? pet)\\b")

private val PARCEL_CONTENT_END = Regex("[,.;!?\\n]|\\b(?:para|pra|pro|ate|no|na|em|do|da|buscar|entregar|levar)\\b")

/** "Levar uma caixa com gasolina pro centro": o que vai na moto é "caixa com gasolina", e não só "caixa". */
internal fun parcelWithContent(what: String, text: String): String {
    val plain = NORMALIZED_BREAKS.replace(ACCENTS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT), " ")
    val start = what.takeIf { it.isNotBlank() }?.let { Regex("\\b${Regex.escape(normalizePlain(it))}\\b").find(plain) } ?: return what
    val rest = plain.substring(start.range.last + 1)
    return what + rest.substring(0, PARCEL_CONTENT_END.find(rest)?.range?.first ?: rest.length)
}

internal fun isForbiddenParcel(text: String): Boolean {
    val plain = normalizePlain(text)
    if (plain.isEmpty()) return false
    // "agua sem gas" não é botijão de gás.
    val cleaned = HARMLESS_PHRASES.replace(plain, " ")
    val words = cleaned.split(' ').filter { it.isNotEmpty() }
    // "Ração do cachorro" vai na moto; o cachorro, não.
    val forAnimal = words.any { it in ANIMAL_SUPPLIES }
    return words.any { it in FORBIDDEN_WORDS || (!forAnimal && it in ANIMAL_WORDS) } || "bicho vivo" in plain || "fogos de artificio" in plain
}

/** Locais rurais ou de estrada não têm bairro: vão direto para valor a combinar sem perguntar "Qual é o bairro?". */
private val RURAL_WORDS = setOf("fazenda", "sitio", "chacara", "roca", "estrada", "rodovia", "rural", "km")

internal fun isRuralPlace(text: String): Boolean {
    val words = wordsOf(text)
    return words.any { it in RURAL_WORDS } || "zona rural" in normalizePlain(text)
}

/** Respostas de quem não sabe o bairro em ASK_PICKUP_AREA / ASK_DROPOFF_AREA: segue com valor a combinar. */
private val UNKNOWN_AREA_PHRASES = setOf(
    "nao sei", "sei la", "nao sei o bairro", "sem bairro", "nao tem bairro", "nao tem",
    "fora da cidade", "zona rural", "nenhum", "outro", "outro bairro",
)

private val UNKNOWN_AREA = Regex("\\b(?:(?:nao|n|num|nem) (?:sei|lembro)|sei nao|nsei|sla|esqueci)\\b")

internal fun isUnknownAreaAnswer(text: String): Boolean =
    normalizePlain(text) in UNKNOWN_AREA_PHRASES || UNKNOWN_AREA.containsMatchIn(splitWords(text).joinToString(" "))

private val NAME_PREFIXES = listOf(
    "meu nome e ", "o meu nome e ", "me chamo ", "pode me chamar de ",
    "sou o ", "sou a ", "eu sou o ", "eu sou a ", "sou ", "eu sou ",
    "aqui e o ", "aqui e a ", "aqui e ", "e o ", "e a ",
)
private val LOWER_NAME_PARTS = setOf("da", "de", "do", "das", "dos", "e")

private val NOT_PERSON_NAME_WORDS = setOf(
    "quero", "queria", "preciso", "manda", "mandar", "quanto", "onde", "qual", "como", "porque",
    "cade", "moto", "motos", "corrida", "encomenda", "entrega", "preco", "valor", "rua", "avenida",
    "bairro", "troco", "horario", "hora", "nao", "nada", "ninguem", "agora", "hoje", "amanha",
)

/** Extrai e valida nome de pessoa em ASK_NAME; retorna null se for cumprimento, "sim", número, comando ou frase inválida. */
internal fun extractPersonName(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || '?' in trimmed) return null
    if (isLaughOnly(trimmed) || isClearYes(trimmed) || parseMenuNumber(trimmed) != null) return null
    if (smallTalkOnly(trimmed, yesCounts = true) != null) return null
    if (detectGlobalCommand(trimmed) != null) return null

    var candidate = stripLeadingGreeting(trimmed).trim(' ', ',', '.', '!', ';', '-')
    val plain = normalizePlain(candidate)
    if (plain.isEmpty()) return null
    for (prefix in NAME_PREFIXES) {
        if (plain.startsWith(prefix)) {
            val dropWords = prefix.trim().split(' ').size
            val originalTokens = candidate.split(SPACES).filter { it.isNotEmpty() }
            if (originalTokens.size > dropWords) {
                candidate = originalTokens.drop(dropWords).joinToString(" ").trim(' ', ',', '.', '!')
            }
            break
        }
    }

    val cleanPlain = normalizePlain(candidate)
    if (cleanPlain.isEmpty() || candidate.length > 60) return null
    if (!HAS_LETTER.containsMatchIn(candidate)) return null
    if (candidate.any { it.isDigit() }) return null
    if (isLaughOnly(candidate) || isClearYes(candidate) || smallTalkOnly(candidate, yesCounts = true) != null) return null
    if (detectGlobalCommand(candidate) != null) return null

    val parts = candidate.split(SPACES).filter { it.isNotEmpty() }
    if (parts.isEmpty() || parts.size > 5) return null
    val plainWords = cleanPlain.split(' ')
    if (plainWords.any { it in NOT_PERSON_NAME_WORDS }) return null

    return parts.mapIndexed { idx, part ->
        val low = part.lowercase(Locale.ROOT)
        if (idx > 0 && low in LOWER_NAME_PARTS) {
            low
        } else if (part.all { it.isLowerCase() || !it.isLetter() }) {
            part.replaceFirstChar { it.uppercase(Locale.ROOT) }
        } else {
            part
        }
    }.joinToString(" ")
}

private val ARTICLE_PREFIX = Regex("^(?:um|uma|uns|umas)\\s+", RegexOption.IGNORE_CASE)

/** Limpa artigo indefinido inicial e coloca primeira letra maiúscula ("um documento" -> "Documento"). */
internal fun cleanParcelWhat(text: String): String {
    val stripped = ARTICLE_PREFIX.replace(text.trim(), "").trim(' ', '.', '!', ',')
    if (stripped.isEmpty()) return ""
    return stripped.replaceFirstChar { it.uppercase(Locale.ROOT) }
}

/** Valida texto aberto genérico (endereço, encomenda, recebedor): nunca aceita cumprimento, "sim", número solto nem comando. */
internal fun isValidOpenText(text: String, placeNames: List<String> = emptyList()): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    if (!HAS_LETTER.containsMatchIn(trimmed)) return false
    if (isLaughOnly(trimmed) || isClearYes(trimmed) || parseMenuNumber(trimmed) != null) return false
    if (smallTalkOnly(trimmed, names = placeNames, yesCounts = true) != null) return false
    if (detectGlobalCommand(trimmed) != null) return false
    val plain = normalizePlain(trimmed)
    if (plain.length < 2) return false
    if (plain in setOf("nao", "nada", "sei la", "nao sei")) return false
    return true
}

internal fun activePlaces(places: List<Place>): List<Place> = places.filter { !it.archived }

internal fun activePlaceById(id: String, places: List<Place>): Place? =
    id.takeIf { it.isNotEmpty() }?.let { target -> places.firstOrNull { !it.archived && it.id == target } }
