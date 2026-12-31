package com.mototaxiemdia.core

/** Como as pessoas escrevem a palavra "bairro" no celular. */
private val AREA_LABELS = setOf("bairro", "bairo", "barrio", "bairr", "setor")

/** Começos típicos de nome de bairro: bastam mesmo sem vírgula depois do número ("rua goias 120 vila nova"). */
private val AREA_KINDS = setOf(
    "vila", "vl", "jardim", "jd", "parque", "pq", "residencial", "loteamento", "conjunto", "nucleo",
)

private val CONNECTORS = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "as", "os", "no", "na", "em", "eh")

private val STREETS = setOf("rua", "r", "av", "avenida", "travessa", "tv", "alameda", "praca", "beco", "viela", "largo")

private val NUMBER_LABELS = setOf("n", "no", "numero", "num", "nro")

private val REFERENCES = setOf("perto", "proximo", "proxima", "atras", "frente", "lado", "sentido", "referencia", "depois", "antes", "esquina")

/** Um pedaço do endereço com uma destas palavras é complemento, referência ou recado, não nome de bairro. */
private val NOT_AREA = STREETS + REFERENCES + setOf(
    "nao", "nem", "sei", "qual", "que", "nenhum", "esqueci", "lembro", "outro", "mesmo", "sem",
    // complemento
    "casa", "cs", "ap", "apt", "apto", "apartamento", "bloco", "bl", "sala", "sl", "lote", "lt", "quadra", "qd", "andar", "km",
    "fundos", "fundo", "portao", "muro", "cor", "entre", "predio", "edificio", "sobrado", "garagem", "loja", "campainha",
    "interfone", "numero", "num", "sn", "aqui", "ali", "la",
    // estabelecimento
    "mercado", "supermercado", "mercearia", "padaria", "farmacia", "drogaria", "igreja", "escola", "creche", "hospital", "posto",
    "bar", "restaurante", "lanchonete", "academia", "banco", "hotel", "oficina", "salao", "barbearia",
    // cidade e recado
    "cidade", "favor", "pf", "pfv", "obrigado", "obrigada", "urgente", "rapido", "agora", "esperando", "espera", "aguardando",
    "chamar", "buzina", "buzinar", "moto", "motos", "mototaxi", "corrida", "pessoa", "pessoas", "eu", "sou", "to", "estou",
    "meu", "minha", "com", "para", "pra", "pro", "ate", "hoje", "amanha",
)

private val PIECE_BREAK = Regex("[,;\\n]|\\s[-–]\\s?")

private fun baseCityWords(city: String): List<String> = splitWords(city.split(',', '-', '/').first())

private fun baseUf(city: String): String? = splitWords(city).lastOrNull()?.takeIf { Municipios.existeUf(it) }

private fun hasDigit(word: String) = word.any(Char::isDigit)

/**
 * O bairro que a pessoa já escreveu no endereço, mesmo que ele não esteja na lista de preços; null = não disse.
 * Na dúvida devolve null: perguntar uma vez a mais incomoda menos do que mandar a moto sem o bairro.
 */
internal fun areaSaidIn(address: String, city: String): String? {
    val pieces = PIECE_BREAK.split(address).map(::splitWords)
    pieces.firstNotNullOfOrNull(::labelledArea)?.let { return it }

    val cityWords = baseCityWords(city)
    pieces.forEachIndexed { i, piece ->
        val words = piece.filterNot { it in NUMBER_LABELS && piece.any(::hasDigit) }
        val number = words.indexOfFirst(::hasDigit)
        val after = words.drop(number + 1).dropWhile { it in CONNECTORS }
        // "vila nova rua b, 10": o bairro acaba onde a rua começa.
        val name = if (after.firstOrNull() in AREA_KINDS) after.takeWhile { it !in STREETS } else after
        val core = name.filterNot { it in CONNECTORS }
        val isCity = cityWords.isNotEmpty() && name.take(cityWords.size) == cityWords
        val looksLikeName = core.size in 1..4 && core.sumOf { it.length } >= 3 && !isCity && core.none { it in NOT_AREA || hasDigit(it) }
        // Depois de uma vírgula qualquer nome serve; sozinho ou colado no número, só o que começa como nome de bairro.
        if (looksLikeName && ((i > 0 && number < 0) || core.first() in AREA_KINDS)) return name.joinToString(" ")
    }
    return null
}

/** "bairro vila nova", "b. vila nova"; "perto do bairro vila nova" é referência e "bloco b" é complemento. */
private fun labelledArea(words: List<String>): String? {
    words.forEachIndexed { i, word ->
        val short = word == "b" && words.getOrNull(i - 1) !in setOf("bloco", "bl", "casa", "apto", "ap") && words.getOrNull(i - 1)?.let(::hasDigit) != true ||
            word == "b" && words.getOrNull(i + 1) in AREA_KINDS
        if ((word in AREA_LABELS || short) && words.take(i).none { it in REFERENCES }) {
            val name = words.drop(i + 1).dropWhile { it in CONNECTORS }.takeWhile { it !in NOT_AREA && it !in NUMBER_LABELS }
            if (name.isNotEmpty() && !hasDigit(name.first())) return name.takeWhile { !hasDigit(it) || it.length <= 2 }.take(5).joinToString(" ")
        }
    }
    return null
}

private val OUTSIDE_PHRASE = Regex(
    "\\b(?:outra cidade|outro municipio|cidade vizinha|fora da cidade|zona rural|viagem|viajar|povoado|assentamento|distrito de|" +
        "(?:br|mg|go|sp|rj|es|ba|df|ms|mt|pr|sc|rs|lmg|amg) \\d{3})\\b",
)

/** Destes lugares a pessoa costuma dizer de qual cidade são: "rodoviária de Araguari". */
private val CITY_LANDMARKS = setOf("rodoviaria", "centro", "hospital", "aeroporto", "shopping", "upa", "forum", "faculdade", "cidade", "trevo")
private val CITY_NICKNAMES = setOf("udi", "udia", "bh", "beaga")
private val GOING_WORDS = CONNECTORS + setOf("para", "pra", "pro", "ate", "la", "ir", "vou", "ao")

/**
 * A pessoa disse outra cidade, roça ou viagem. O preço normal da corrida nunca vale para isso.
 * Nome de cidade igual ao de um bairro ("Boa Esperança") conta como outra cidade, a não ser que ela escreva "bairro"
 * antes ou que a base tenha o bairro na lista.
 */
internal fun isOutsideTown(address: String, places: List<Place>, city: String): Boolean =
    isRuralPlace(address) || OUTSIDE_PHRASE.containsMatchIn(splitWords(address).joinToString(" ")) || namesOtherCity(address, places, city)

internal fun namesOtherCity(address: String, places: List<Place>, city: String): Boolean {
    val base = baseCityWords(city).joinToString(" ")
    val uf = baseUf(city)
    val listed = places.filterNot { it.archived }.mapTo(HashSet()) { splitWords(it.name).joinToString(" ") }

    fun other(words: List<String>, typos: Boolean = false): Boolean {
        val name = words.joinToString(" ")
        if (name.isEmpty() || name in listed || name == base) return false
        if (typos && base.length >= 7 && editDistance(name, base, 1) <= 1) return false
        return name in CITY_NICKNAMES || if (typos) Municipios.pertoComErro(name, uf) else Municipios.perto(name, uf)
    }

    return PIECE_BREAK.split(address).any { piece ->
        val all = splitWords(piece).dropWhile { it in GOING_WORDS }
        // Em "rua patrocínio 45" o nome é da rua: só interessa o que vem depois do número.
        val isStreet = all.firstOrNull() in STREETS
        val words = if (isStreet) all.drop(all.indexOfFirst(::hasDigit).let { if (it < 0) all.size else it + 1 }).dropWhile { it in GOING_WORDS } else all
        if (words.isEmpty() || words.first() in AREA_LABELS || (words.first() == "b" && words.size > 1)) return@any false

        // "Araguari MG", "Catalão GO": com a sigla do estado não há dúvida, seja qual for o estado.
        val state = words.last().takeIf { words.size >= 2 && Municipios.existeUf(it) }
        if (state != null) {
            val body = words.dropLast(1)
            for (size in minOf(6, body.size) downTo 1) {
                val name = body.takeLast(size).joinToString(" ")
                if (name in Municipios.daUf(state)) return@any name != base
            }
        }
        if (other(words, typos = true)) return@any true
        val landmark = words.first() in CITY_LANDMARKS
        (1 until words.size).any { start ->
            val tail = words.drop(start)
            (landmark || (isStreet && words.first() !in AREA_KINDS && tail.sumOf { it.length } >= 7)) && other(tail)
        }
    }
}

/** O nome dito é quase o de um lugar da lista ("Boa Vsta", "Santa Rita 2"): pode ter outro preço, então não se adivinha. */
private fun nearListed(said: String, places: List<Place>): Boolean {
    val words = splitWords(said)
    val joined = words.joinToString("")
    return places.filterNot { it.archived }.any { place ->
        val listed = splitWords(place.name)
        val name = listed.joinToString("")
        (name.length >= 7 && editDistance(joined, name, 2) <= 2) || (listed.isNotEmpty() && words.windowed(listed.size).any { it == listed })
    }
}

/** Só pergunta o bairro quando ele falta, ou quando o nome dito pode ser mais de um lugar da lista. */
internal fun needsArea(address: String, placeId: String, ctx: TalkContext): Boolean {
    if (placeId.isNotBlank() || isRuralPlace(address) || isOutsideTown(address, ctx.places, ctx.settings.city)) return false
    val said = areaSaidIn(address, ctx.settings.city) ?: return true
    return when (PlaceSearch.find(said, ctx.places)) {
        is PlaceSearch.Match.One -> false
        is PlaceSearch.Match.Doubt -> true
        is PlaceSearch.Match.None -> nearListed(said, ctx.places)
    }
}

/** Escreve o bairro que a pessoa respondeu. Se só o nome não deixar claro que é um bairro, leva a palavra "Bairro". */
internal fun writeArea(address: String, area: String, places: List<Place>, city: String): String {
    if (area.isBlank()) return address
    val joined = appendAreaIfMissing(address, area)
    if (areaSaidIn(joined, city) != null || isOutsideTown(joined, places, city)) return joined
    val labelled = "Bairro $area"
    if (areaSaidIn(labelled, city) == null || splitWords(area).any { it in NOT_AREA } || splitWords(area) == baseCityWords(city)) return joined
    return if (splitWords(address) == splitWords(area)) labelled else "$address, $labelled"
}

/**
 * O lugar que dá o preço deste endereço: o da lista, ou o preço normal da base para um bairro que não está nela.
 * null = a atendente combina: outra cidade, roça, viagem, endereço sem bairro, ou base sem preço normal cadastrado.
 */
internal fun pricedPlace(address: String, placeId: String, places: List<Place>, settings: BaseSettings): Place? {
    if (namesOtherCity(address, places, settings.city)) return null
    activePlaceById(placeId, places)?.let { return it }
    if (address.isBlank() || isOutsideTown(address, places, settings.city)) return null
    val said = areaSaidIn(address, settings.city) ?: return null
    return when (val match = PlaceSearch.find(said, places)) {
        is PlaceSearch.Match.One -> match.place
        is PlaceSearch.Match.Doubt -> null
        is PlaceSearch.Match.None ->
            if (settings.normalPriceCents <= 0L || nearListed(said, places)) null else Place("", address, settings.normalPriceCents)
    }
}
