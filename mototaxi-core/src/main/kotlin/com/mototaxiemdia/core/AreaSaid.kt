package com.mototaxiemdia.core

/** Como as pessoas escrevem a palavra "bairro" no celular. */
private val AREA_LABELS = setOf("bairro", "bairo", "barrio", "bairr", "setor")

/** Começos típicos de nome de bairro: bastam mesmo sem a palavra "bairro" ("rua goias 120 vila nova"). */
private val AREA_KINDS = setOf(
    "vila", "vl", "jardim", "jd", "parque", "pq", "residencial", "res", "loteamento", "conjunto", "conj", "nucleo",
)

private val CONNECTORS = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "as", "os", "no", "na", "em", "eh")
private val STREETS = setOf("rua", "r", "av", "avenida", "travessa", "tv", "alameda", "praca", "beco", "viela", "largo")
private val NUMBER_LABELS = setOf("n", "no", "numero", "num", "nro")
private val UNIT_LABELS = setOf("casa", "cs", "ap", "apt", "apto", "apartamento", "bloco", "bl", "sala", "sl", "lote", "lt", "quadra", "qd", "andar")
private val REFERENCES = setOf("perto", "proximo", "proxima", "atras", "frente", "lado", "sentido", "referencia", "depois", "antes", "esquina")

/** Recado ou "não sei" no meio da conversa: nunca é bairro, e não se escreve no endereço. */
private val CHAT_WORDS = setOf(
    "nao", "nem", "sei", "nsei", "sla", "qual", "que", "nenhum", "esqueci", "lembro", "outro", "mesmo", "sem", "num",
    "favor", "pf", "pfv", "pfvr", "obg", "obgd", "obgda", "obrigado", "obrigada", "brigado", "brigada", "vlw", "valeu", "grato", "grata", "ok", "blz",
    "beleza", "tchau", "oi", "ola", "sim", "urgente", "rapido", "agora", "esperando", "espera", "espero", "aguardando", "aguardo", "chamar",
    "chama", "buzina", "buzinar", "moto", "motos", "mototaxi", "corrida", "pessoa", "pessoas", "eu", "sou", "to", "estou", "meu", "minha",
    "com", "para", "pra", "pro", "ate", "hoje", "amanha", "pode", "vir", "vem", "logo", "manda", "mande", "mandar", "falei", "disse", "ja",
    "quero", "queria", "chega", "chegar", "dona", "seu", "senhor", "sr", "falar", "fala", "tem", "ta", "esta", "vou", "ir", "talvez", "acho", "sera",
)

private val PLACE_NAMES = setOf(
    "casa", "mercado", "supermercado", "mercearia", "padaria", "farmacia", "drogaria", "igreja", "escola", "creche", "hospital", "clinica", "posto",
    "bar", "restaurante", "lanchonete", "academia", "banco", "hotel", "oficina", "salao", "barbearia", "loja",
)

/** Complemento, referência, rua ou estabelecimento: ajuda o motoqueiro, mas não diz o bairro. */
private val NOT_AREA = CHAT_WORDS + STREETS + REFERENCES + UNIT_LABELS + PLACE_NAMES + setOf(
    "km", "fundos", "fundo", "portao", "muro", "cor", "entre", "predio", "edificio", "sobrado", "garagem", "campainha", "interfone",
    "numero", "sn", "aqui", "ali", "la",
)

private val PIECE_BREAK = Regex("[,;\\n]|\\s[-–]\\s?")

private fun baseCityWords(city: String): List<String> = splitWords(city.split(',', '-', '/').first())

private fun baseUf(city: String): String? = splitWords(city).lastOrNull()?.takeIf { Municipios.existeUf(it) }

private fun hasDigit(word: String) = word.any(Char::isDigit)

/** "b. centro" no começo do pedaço ou logo depois do número; o "b" de "rua josé b. lima" ou "bloco 2 b" não. */
private fun isShortLabel(words: List<String>, i: Int): Boolean =
    words[i] == "b" && i + 1 < words.size && !hasDigit(words[i + 1]) &&
        (i == 0 || (hasDigit(words[i - 1]) && words.getOrNull(i - 2) !in UNIT_LABELS))

/**
 * O bairro que a pessoa deixou claro no endereço ("bairro vila nova", "b. centro", "jardim américa"), esteja ou não na lista de
 * preços. null = não disse, ou disse um nome solto que pode ser outra coisa (ver [doubtfulArea]).
 */
internal fun areaSaidIn(address: String, city: String): String? {
    val pieces = PIECE_BREAK.split(address).map(::splitWords)
    pieces.firstNotNullOfOrNull(::labelledArea)?.let { return it }
    for (piece in pieces) {
        val rest = afterNumber(piece)
        // "mercado do zé na vila nova": o bairro vem depois do "na", a não ser que seja referência.
        val inside = (1 until rest.size).firstOrNull { rest[it] in AREA_KINDS && rest[it - 1] in setOf("no", "na") && rest.take(it).none { w -> w in REFERENCES } }
        val name = rest.drop(inside ?: 0).takeWhile { it !in STREETS }
        if (name.size >= 2 && name.first() in AREA_KINDS && isAreaName(name, city)) return name.joinToString(" ")
    }
    return null
}

/** "perto do bairro vila nova" é referência: não diz onde a pessoa está. */
private fun labelledArea(words: List<String>): String? {
    for (i in words.indices) {
        if ((words[i] in AREA_LABELS || isShortLabel(words, i)) && words.take(i).none { it in REFERENCES }) {
            val name = words.drop(i + 1).dropWhile { it in CONNECTORS }
                .takeWhile { it !in NOT_AREA && it !in NUMBER_LABELS && !(hasDigit(it) && it.length > 2) }
            if (name.isNotEmpty() && !hasDigit(name.first())) return name.take(5).joinToString(" ")
        }
    }
    return null
}

/** "mercado do zé na vila nova", "casa da maria no centro": o nome do lugar faz falta ao motoqueiro. */
internal fun startsWithPlaceName(address: String): Boolean = splitWords(address).firstOrNull() in PLACE_NAMES

/** O que sobra do pedaço depois do número da casa e do complemento: "45 casa 2 araguari" -> "araguari". */
private fun afterNumber(piece: List<String>): List<String> {
    var rest = piece.drop(piece.indexOfFirst(::hasDigit) + 1)
    while (true) {
        val next = rest.dropWhile { it in NUMBER_LABELS || it in CONNECTORS }
        val unit = next.size >= 2 && next[0] in UNIT_LABELS && (hasDigit(next[1]) || next[1].length == 1)
        if (!unit) return next
        rest = next.drop(2)
    }
}

private fun isAreaName(words: List<String>, city: String): Boolean {
    val core = words.filterNot { it in CONNECTORS }
    val base = baseCityWords(city)
    if (core.size !in 1..5 || core.sumOf { it.length } < 3 || core == listOf("cidade") || core.first() in AREA_LABELS) return false
    if (hasDigit(core.first()) || core.any { it in NOT_AREA }) return false
    return base.isEmpty() || words.take(base.size) != base
}

/** Nome solto que precisa de um "sim": [name] como está no endereço; [maybeCity] = existe uma cidade com esse nome. */
internal data class DoubtfulArea(val name: String, val maybeCity: Boolean)

/** "Rua X, 10, Esperança" (é o bairro?) e "Santa Luzia" (é bairro daqui ou a cidade?). null = nada a confirmar. */
internal fun doubtfulArea(address: String, places: List<Place>, city: String): DoubtfulArea? {
    if (isSurelyOutside(address, city)) return null
    val pieces = PIECE_BREAK.split(address).map(::splitWords)
    pieces.firstNotNullOfOrNull { cityNameAlone(it, places, city) }?.let { return DoubtfulArea(it, maybeCity = true) }
    if (areaSaidIn(address, city) != null) return null
    for (piece in pieces.drop(1)) {
        if (piece.any { it in STREETS }) continue
        val name = afterNumber(piece)
        if (name.isNotEmpty() && isAreaName(name, city)) return DoubtfulArea(name.joinToString(" "), maybeCity = false)
    }
    return null
}

/** Onde [name] está em [address], para aproveitar os acentos que a pessoa escreveu. */
private fun rangeOf(address: String, name: String): IntRange? {
    val words = splitWords(name)
    val spans = wordSpans(address)
    val start = (spans.size - words.size downTo 0).firstOrNull { i -> words.indices.all { spans[i + it].plain == words[it] } } ?: return null
    return spans[start].start until spans[start + words.size - 1].end
}

internal fun asWritten(address: String, name: String): String = rangeOf(address, name)?.let(address::substring) ?: name

/** Escreve "Bairro" antes do nome que a pessoa confirmou. */
internal fun confirmArea(address: String, name: String): String {
    val at = rangeOf(address, name)?.first ?: return "$address, Bairro $name"
    return address.substring(0, at) + "Bairro " + address.substring(at)
}

private val OUTSIDE_PHRASE = Regex(
    "\\b(?:outra cidade|outro municipio|cidade vizinha|fora da cidade|zona rural|viagem|viajar|povoado|assentamento|distrito de|" +
        "(?:br|mg|go|sp|rj|es|ba|df|ms|mt|pr|sc|rs|lmg|amg) \\d{3})\\b",
)

/** Destes lugares a pessoa costuma dizer de qual cidade são: "rodoviária de Araguari". */
private val CITY_LANDMARKS = setOf(
    "rodoviaria", "centro", "hospital", "clinica", "aeroporto", "shopping", "upa", "forum", "faculdade", "universidade", "cidade", "trevo", "presidio",
)
/** Estes dizem a cidade até sem o "de" ("centro uberlândia"); "clínica santa luzia" é só o nome da clínica. */
private val CITY_LANDMARKS_ALONE = setOf("rodoviaria", "centro", "aeroporto", "cidade")
private val CITY_NICKNAMES = setOf("udi", "udia", "bh", "beaga")
private val GOING_WORDS = CONNECTORS + setOf("para", "pra", "pro", "ate", "la", "ir", "vou", "ao", "aqui")
private val INSIDE_CITY_WORDS = setOf("no", "na", "em", "centro", "perto", "rodoviaria")

private fun isCity(words: List<String>, city: String, typos: Boolean = false): Boolean {
    val name = words.joinToString(" ")
    val base = baseCityWords(city).joinToString(" ")
    if (name.isEmpty() || name == base) return false
    if (typos && base.length >= 7 && editDistance(name, base, 1) <= 1) return false
    if (name in CITY_NICKNAMES) return true
    return if (typos) Municipios.pertoComErro(name, baseUf(city)) else Municipios.perto(name, baseUf(city))
}

/** Um pedaço que é só o nome de uma cidade: "Araguari", "45 Santa Luzia". Fica de fora o que a base tem na lista e "bairro X". */
private fun cityNameAlone(piece: List<String>, places: List<Place>, city: String): String? {
    if (piece.firstOrNull() in STREETS && piece.none(::hasDigit)) return null
    val words = afterNumber(piece).dropWhile { it in GOING_WORDS }
    if (words.isEmpty() || words.first() in AREA_LABELS || isShortLabel(words, 0)) return null
    val name = words.joinToString(" ")
    if (places.any { !it.archived && splitWords(it.name).joinToString(" ") == name }) return null
    return name.takeIf { isCity(words, city, typos = words.first() !in AREA_KINDS) }
}

/** Outra cidade, roça, estrada ou viagem, sem dúvida: não se pergunta bairro e a atendente combina o valor. */
internal fun isSurelyOutside(address: String, city: String): Boolean =
    isRuralPlace(address) || OUTSIDE_PHRASE.containsMatchIn(splitWords(address).joinToString(" ")) || saysOtherCity(address, city)

private fun saysOtherCity(address: String, city: String): Boolean =
    hasCityWithState(splitWords(address), baseCityWords(city)) ||
        PIECE_BREAK.split(address).any { pieceSaysOtherCity(splitWords(it), city) }

/** "Araguari MG", "Catalão, GO": com a sigla do estado não há dúvida, seja qual for o estado e onde quer que esteja. */
private fun hasCityWithState(words: List<String>, base: List<String>): Boolean {
    for (i in 1 until words.size) {
        if (!Municipios.existeUf(words[i])) continue
        val names = Municipios.daUf(words[i])
        val size = (minOf(6, i) downTo 1).firstOrNull { words.subList(i - it, i).joinToString(" ") in names } ?: continue
        val isStreetName = words.getOrNull(i - size - 1) in STREETS
        if (words.subList(i - size, i) != base && !isStreetName) return true
    }
    return false
}

private fun pieceSaysOtherCity(piece: List<String>, city: String): Boolean {
    val hasNumber = piece.any(::hasDigit)
    // Em "rua patrocínio" o nome é da rua. Com número, só interessa o que vem depois dele.
    if (piece.firstOrNull() in STREETS && !hasNumber) return false
    val all = afterNumber(piece).dropWhile { it in GOING_WORDS }
    val labelled = all.isNotEmpty() && (all.first() in AREA_LABELS || isShortLabel(all, 0))
    val words = if (labelled) all.drop(1).dropWhile { it in CONNECTORS } else all
    if (words.size < 2) return false
    // "bairro santa luzia" inteiro é o nome do bairro, mesmo havendo cidade com o final igual.
    if (labelled && isCity(words, city)) return false

    // "uberlândia no centro"
    if (!labelled && (1 until minOf(7, words.size)).any { words[it] in INSIDE_CITY_WORDS && isCity(words.take(it), city) }) return true

    // "clínica em araguari", "bairro santa mônica uberlândia"
    val start = (1 until words.size).firstOrNull { isCity(words.drop(it), city) } ?: return false
    val before = words[start - 1]
    val prefix = words.take(start)
    val length = words.drop(start).sumOf { it.length }
    return when {
        before == "em" || before == "cidade" || prefix.takeLast(2) == listOf("cidade", "de") -> true
        // "jardim primavera", "bairro nossa senhora aparecida": faz parte do nome do bairro.
        labelled || words.first() in AREA_KINDS ->
            length >= 5 && (before == "de" || before !in CONNECTORS) && !prefix.all { it in AREA_KINDS || it in CONNECTORS } &&
                prefix.takeLast(2) != listOf("nossa", "senhora")
        words.first() in CITY_LANDMARKS_ALONE -> true
        words.first() in CITY_LANDMARKS -> before in CONNECTORS
        else -> hasNumber && length >= 7 && before !in CONNECTORS
    }
}

/** Nome quase igual ao de um lugar da lista ("Boa Vsta", "cid. jardim", "Santa Rita 2"): pode ter outro preço, então não se adivinha. */
private fun nearListed(said: String, places: List<Place>): Boolean {
    val words = splitWords(said)
    val joined = words.joinToString("")
    return places.filterNot { it.archived }.any { place ->
        val listed = splitWords(place.name)
        val name = listed.joinToString("")
        val shortened = words.size >= 2 && words.size == listed.size &&
            words.indices.all { listed[it].startsWith(words[it]) || words[it].startsWith(listed[it]) }
        shortened || (name.length >= 7 && editDistance(joined, name, 2) <= 2) ||
            (listed.isNotEmpty() && words.windowed(listed.size).any { it == listed })
    }
}

/** Só pergunta o bairro quando ele falta, precisa de um "sim", ou quando o nome dito pode ser mais de um lugar da lista. */
internal fun needsArea(address: String, placeId: String, ctx: TalkContext): Boolean {
    val city = ctx.settings.city
    if (placeId.isNotBlank() || isSurelyOutside(address, city)) return false
    if (doubtfulArea(address, ctx.places, city) != null) return true
    val said = areaSaidIn(address, city) ?: return true
    return when (PlaceSearch.find(said, ctx.places)) {
        is PlaceSearch.Match.One -> false
        is PlaceSearch.Match.Doubt -> true
        is PlaceSearch.Match.None -> nearListed(said, ctx.places)
    }
}

/**
 * Escreve no endereço o que a pessoa respondeu à pergunta do bairro. Nome de bairro leva a palavra "Bairro" se ela não deixou claro;
 * referência ("perto da igreja") e cidade entram como vieram; recado ("manda logo") não entra.
 */
internal fun writeArea(address: String, area: String, places: List<Place>, city: String): String {
    val words = splitWords(area)
    if (words.isEmpty() || words.all { it in AREA_LABELS || it in CONNECTORS }) return address
    val asIs = appendAreaIfMissing(address, area)
    if (isSurelyOutside(area, city) || cityNameAlone(words, places, city) != null || areaSaidIn(area, city) != null) return asIs
    if (isAreaName(words, city)) return if (splitWords(address) == words) "Bairro $area" else "$address, Bairro $area"
    return if (words.any { it in CHAT_WORDS }) address else asIs
}

/**
 * O lugar que dá o preço deste endereço: o da lista, ou o preço normal da base para um bairro que não está nela.
 * null = a atendente combina: outra cidade, roça, viagem, bairro não dito ou não confirmado, ou base sem preço normal cadastrado.
 */
internal fun pricedPlace(address: String, placeId: String, places: List<Place>, settings: BaseSettings): Place? {
    val city = settings.city
    val listed = activePlaceById(placeId, places)
    // A cidade que a base cadastrou na lista ("Araguari" por R$ 150) é um lugar como os outros.
    if (listed != null && splitWords(address) == splitWords(listed.name)) return listed
    if (saysOtherCity(address, city) || PIECE_BREAK.split(address).any { cityNameAlone(splitWords(it), places, city) != null }) return null
    if (listed != null) return listed
    if (address.isBlank() || isSurelyOutside(address, city)) return null
    val said = areaSaidIn(address, city) ?: return null
    return when (val match = PlaceSearch.find(said, places)) {
        is PlaceSearch.Match.One -> match.place
        is PlaceSearch.Match.Doubt -> null
        is PlaceSearch.Match.None ->
            if (settings.normalPriceCents <= 0L || nearListed(said, places)) null else Place("", address, settings.normalPriceCents)
    }
}
