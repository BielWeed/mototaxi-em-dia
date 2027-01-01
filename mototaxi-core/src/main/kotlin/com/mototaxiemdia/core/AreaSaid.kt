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
internal val REFERENCES = setOf("perto", "proximo", "proxima", "atras", "frente", "lado", "sentido", "referencia", "ref", "depois", "antes", "esquina")

/** Recado ou "não sei" no meio da conversa: nunca é bairro, e não se escreve no endereço. */
private val CHAT_WORDS = setOf(
    "nao", "nem", "sei", "nsei", "sla", "qual", "que", "nenhum", "esqueci", "lembro", "outro", "mesmo", "sem", "num",
    "favor", "pf", "pfv", "pfvr", "obg", "obgd", "obgda", "obrigado", "obrigada", "brigado", "brigada", "vlw", "valeu", "grato", "grata", "ok", "blz",
    "beleza", "tchau", "oi", "ola", "sim", "urgente", "rapido", "agora", "esperando", "espera", "espero", "aguardando", "aguardo", "chamar",
    "chama", "buzina", "buzinar", "moto", "motos", "mototaxi", "corrida", "pessoa", "pessoas", "eu", "sou", "to", "estou", "meu", "minha",
    "com", "para", "pra", "pro", "ate", "hoje", "amanha", "pode", "vir", "vem", "logo", "manda", "mande", "mandar", "falei", "disse", "ja",
    "quero", "queria", "chega", "chegar", "dona", "seu", "senhor", "sr", "falar", "fala", "tem", "ta", "esta", "vou", "ir", "talvez", "acho", "sera",
    "tanto", "faz", "igual", "vez", "vc", "vcs", "voce", "sabe", "deixa", "anda", "depende", "ida", "volta", "errado", "certo", "isso", "ao", "esse", "este", "qualquer",
)

private val PLACE_NAMES = setOf(
    "casa", "mercado", "supermercado", "mercearia", "padaria", "farmacia", "drogaria", "igreja", "escola", "creche", "hospital", "clinica", "posto",
    "bar", "restaurante", "lanchonete", "academia", "banco", "hotel", "oficina", "salao", "barbearia", "loja",
)

/** Complemento, referência, rua ou estabelecimento: ajuda o motoqueiro, mas não diz o bairro. */
private val NOT_AREA = CHAT_WORDS + STREETS + REFERENCES + UNIT_LABELS + PLACE_NAMES + setOf(
    "km", "fundos", "fundo", "portao", "muro", "cor", "entre", "predio", "edificio", "sobrado", "garagem", "campainha", "interfone",
    "numero", "sn", "aqui", "daqui", "ali", "la",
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

/**
 * Nome solto que precisa de um "sim": [name] como está no endereço; [maybeCity] = existe uma cidade com esse nome.
 * [placeHere] = o nome é parte de outro ("Farmácia Central", "Casa da Mariana"): a pergunta é se o lugar fica aqui na cidade.
 */
internal data class DoubtfulArea(val name: String, val maybeCity: Boolean, val placeHere: Boolean = false)

internal fun hereLabel(city: String): String = city.split(',', '-', '/').first().trim().ifEmpty { "nossa cidade" }

/** A pessoa disse que o lugar é daqui: fica escrito com o nome da cidade, e o robô não pergunta de novo. */
internal fun confirmHere(address: String, city: String): String = "$address, ${hereLabel(city)}"

private fun saysHere(pieces: List<List<String>>, city: String) = pieces.drop(1).any { it == splitWords(hereLabel(city)) }

/** "Rua X, 10, Esperança" (é o bairro?) e "Santa Luzia" (é bairro daqui ou a cidade?). null = nada a confirmar. */
internal fun doubtfulArea(address: String, places: List<Place>, city: String): DoubtfulArea? {
    if (isSurelyOutside(address, places, city)) return null
    val pieces = PIECE_BREAK.split(address).map(::splitWords)
    (cityHint(address, places, city) as? CityHint.Maybe)?.let { return DoubtfulArea(it.name, maybeCity = true, placeHere = it.partOfName) }
    if (areaSaidIn(address, city) != null) return null
    for (piece in pieces.drop(1)) {
        if (piece.any { it in STREETS }) continue
        val name = afterNumber(piece)
        // "Boa Vista, somos 2", "salão da Lia, quanto fica?": conversa não é nome de bairro.
        if (saysNoPlace(name.joinToString(" "))) continue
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

/**
 * Onde está o nome do bairro, em palavras inteiras: o que vem depois de "bairro"; senão o que começa um pedaço do endereço; senão o último.
 * Em "bairro são josé, rua são josé 10" é o primeiro, e a rua fica.
 */
internal fun areaRange(address: String, name: String): IntRange? {
    val words = splitWords(name).ifEmpty { return null }
    val spans = wordSpans(address)
    val plain = spans.map { it.plain }
    val starts = (0..spans.size - words.size).filter { i -> words.indices.all { plain[i + it] == words[it] } }
    fun labelled(start: Int): Boolean {
        val label = (start - 1 downTo 0).firstOrNull { plain[it] !in CONNECTORS } ?: return false
        return plain[label] in AREA_LABELS || isShortLabel(plain, label)
    }
    fun opensPiece(start: Int) = start == 0 || address.substring(spans[start - 1].end, spans[start].start).any { it in ",;" }
    val start = starts.firstOrNull(::labelled) ?: starts.firstOrNull(::opensPiece) ?: starts.lastOrNull() ?: return null
    return spans[start].start until spans[start + words.size - 1].end
}

internal fun asWritten(address: String, name: String): String = rangeOf(address, name)?.let(address::substring) ?: name

/** A pessoa disse que o nome solto não é o bairro: ele fica como referência, e o robô não volta a perguntar por ele. */
internal fun denyArea(address: String, name: String): String {
    val at = rangeOf(address, name)?.first ?: return address
    return address.substring(0, at) + "ref. " + address.substring(at)
}

/** Escreve "Bairro" antes do nome que a pessoa confirmou. */
internal fun confirmArea(address: String, name: String): String {
    val at = rangeOf(address, name)?.first ?: return "$address, Bairro $name"
    return address.substring(0, at) + "Bairro " + address.substring(at)
}

internal val OUTSIDE_PHRASE = Regex(
    "\\b(?:outra cidade|outro municipio|cidade vizinha|cidadezinha|cidade do lado|fora da cidade|zona rural|viagem|viajar|povoado|assentamento|distrito de|" +
        "(?:br|mg|go|sp|rj|es|ba|df|ms|mt|pr|sc|rs|lmg|amg) ?\\d{3})\\b",
)

/** Destes lugares a pessoa costuma dizer de qual cidade são: "rodoviária de Araguari". */
private val CITY_LANDMARKS = setOf(
    "rodoviaria", "centro", "hospital", "clinica", "aeroporto", "shopping", "upa", "forum", "faculdade", "universidade", "cidade", "trevo", "presidio",
)
/** Estes dizem a cidade até sem o "de" ("centro uberlândia"); "clínica santa luzia" é só o nome da clínica. */
private val CITY_LANDMARKS_ALONE = setOf("rodoviaria", "centro", "aeroporto", "cidade")
internal val CITY_NICKNAMES = setOf("udi", "udia", "bh", "beaga", "patos")
private val GOING_WORDS = CONNECTORS + setOf("para", "pra", "pro", "ate", "la", "ir", "vou", "ao", "aqui")
private val INSIDE_CITY_WORDS = setOf("no", "na", "em", "centro", "rodoviaria")
private val PERSON_TITLES = setOf(
    "padre", "coronel", "cel", "dr", "doutor", "doutora", "presidente", "governador", "prefeito", "dom", "major", "capitao", "cap", "professor", "professora",
    "prof", "dona", "santa", "santo", "sao", "nossa", "senhora", "general", "tenente", "sargento", "engenheiro", "maestro", "barao", "visconde", "joao", "jose",
)
/** Nomes e sobrenomes que também são cidade: no fim de uma rua ou em "falar com Mariana" são gente. Os que faltarem custam uma pergunta. */
internal val PERSON_NAMES = setOf(
    "dumont", "bocaiuva", "santos", "machado", "oliveira", "medeiros", "resende", "rezende", "sales", "salles", "silva", "souza", "sousa", "pereira", "ferreira",
    "alves", "gomes", "ribeiro", "carvalho", "almeida", "lopes", "soares", "vieira", "barbosa", "rocha", "dias", "nunes", "marques", "moreira", "cardoso",
    "teixeira", "correia", "correa", "cavalcanti", "cavalcante", "campos", "rodrigues", "fernandes", "goncalves", "martins", "lima", "araujo", "melo", "mello",
    "barros", "freitas", "pinheiro", "pinto", "moura", "borges", "miranda", "guimaraes", "andrade", "macedo", "duarte", "viana", "braga", "nogueira", "peixoto",
    "penna", "pena", "pessoa", "fonseca", "azevedo", "cunha", "castro", "neves", "bernardes", "lacerda", "figueiredo", "queiroz", "coutinho", "furtado", "chaves",
    "mariana", "cristina", "vitoria", "aparecida", "santana", "marilia", "luzia", "ana", "maria", "jose", "joao", "pedro", "paulo", "antonio", "carlos",
    "vargas", "kubitschek", "prudente", "nabuco", "assis", "bilac", "central", "luz",
)
/** "Rua Visconde de Ouro Preto", "Rua Nossa Senhora de Fátima": a cidade é parte do título. */
private val STREET_TITLES = setOf("visconde", "barao", "conde", "marques", "duque", "senhora")
private val SAINTS = setOf("santa", "santo", "sao", "nossa", "bom", "dom")

private fun isCity(words: List<String>, city: String, typos: Boolean = false): Boolean {
    val name = words.joinToString(" ")
    val base = baseCityWords(city).joinToString(" ")
    if (name.isEmpty() || name == base) return false
    if (typos && base.length >= 7 && editDistance(name, base, 1) <= 1) return false
    if (name in CITY_NICKNAMES) return true
    return if (typos) Municipios.pertoComErro(name, baseUf(city)) else Municipios.perto(name, baseUf(city))
}

/** O que o endereço diz sobre cidade: nenhuma outra, talvez (o nome também pode ser de bairro), ou com certeza outra. */
internal sealed interface CityHint {
    data object None : CityHint
    data class Maybe(val name: String, val partOfName: Boolean = false) : CityHint
    data object Sure : CityHint
}

/**
 * Nome de cidade solto em QUALQUER ponto vira pergunta ([CityHint.Maybe]), nunca preço. Só não conta o que faz parte de outro nome:
 * "bairro Santa Luzia", "Jardim Primavera", "Rua Patrocínio", "Clínica Santa Luzia", ou um lugar que a base pôs na lista.
 */
internal fun cityHint(address: String, places: List<Place>, city: String): CityHint {
    val listed = places.filterNot { it.archived }.map { splitWords(it.name) }.toSet()
    val pieces = PIECE_BREAK.split(address).map(::splitWords)
    val hints = pieces.mapIndexed { i, piece ->
        val numberFollows = pieces.getOrNull(i + 1)?.firstOrNull()?.let { hasDigit(it) || it in NUMBER_LABELS } == true
        val hint = CityReader(listed, city, numberFollows).read(piece)
        // "rua santos dumont, centro", "rua b 10, vila nova, perto do mercado oliveira": com a rua e o bairro ditos, é só um nome.
        val areaBeside = pieces.withIndex().any { (j, other) -> j != i && (trimmedArea(other) in listed || areaSaidIn(other.joinToString(" "), city) != null) }
        val isComplement = i > 0 && pieces.any { it.firstOrNull() in STREETS } && piece.isNotEmpty() && !hasDigit(piece.first()) &&
            piece.first() !in AREA_KINDS && piece.first() !in AREA_LABELS && listed.none { piece.take(it.size) == it }
        // Só cala para sobrenome e nome de gente ("santos dumont"). "Rua Goiás Uberlândia, Centro" pode ser lá: pergunta.
        val streetWithArea = hint is CityHint.Maybe && splitWords(hint.name).all { it in PERSON_NAMES } && (piece.firstOrNull() in STREETS || isComplement) && hint.partOfName && areaBeside
        if (streetWithArea || (hint is CityHint.Maybe && hint.partOfName && saysHere(pieces, city))) CityHint.None else hint
    }
    return if (CityHint.Sure in hints) CityHint.Sure else hints.filterIsInstance<CityHint.Maybe>().minByOrNull { it.partOfName } ?: CityHint.None
}

private fun trimmedArea(piece: List<String>) = if (piece.firstOrNull() in AREA_LABELS) piece.drop(1) else piece

private class CityReader(private val listed: Set<List<String>>, private val city: String, private val numberFollows: Boolean) {
    fun read(piece: List<String>): CityHint {
        // Cada "bairro X" é lido à parte do que veio antes dele.
        val cuts = listOf(0) + piece.indices.filter { it > 0 && (piece[it] in AREA_LABELS || isShortLabel(piece, it)) } + piece.size
        val chunks = cuts.zipWithNext { a, b -> piece.subList(a, b) }.filter { it.isNotEmpty() }
        return strongest(
            chunks.mapIndexed { i, chunk ->
                val hint = chunk(chunk)
                // "uberlândia bairro santa mônica": cidade seguida do bairro dela.
                if (i < chunks.lastIndex && hint is CityHint.Maybe && splitWords(hint.name) == trim(chunk)) CityHint.Sure else hint
            },
        )
    }

    private fun strongest(hints: List<CityHint>) =
        if (CityHint.Sure in hints) CityHint.Sure else hints.firstOrNull { it is CityHint.Maybe } ?: CityHint.None

    private fun trim(words: List<String>) = words.dropWhile { it in GOING_WORDS }.dropLastWhile { it in CHAT_WORDS || it in CONNECTORS || hasDigit(it) }

    private fun chunk(words: List<String>): CityHint {
        val number = words.indexOfFirst(::hasDigit)
        if (number < 0) return stretch(words, streetHasNumber = numberFollows, afterNumber = false)
        val tail = afterNumber(words)
        val tailHint = if (tail.any(::hasDigit)) chunk(tail) else stretch(tail, streetHasNumber = false, afterNumber = true)
        return strongest(listOf(stretch(words.take(number), streetHasNumber = true, afterNumber = false), tailHint))
    }

    private fun stretch(words: List<String>, streetHasNumber: Boolean, afterNumber: Boolean): CityHint {
        val street = words.indexOfFirst { it in STREETS }
        if (street < 0) return names(words, afterNumber)
        return strongest(listOf(names(words.take(street), afterNumber), streetName(trim(words.drop(street + 1)), streetHasNumber)))
    }

    /** "Rua Patrocínio" e "Rua Padre João Pinheiro" são nomes de rua; "Avenida Brasil Araguari" e "Rua Goiás em Uberlândia", não. */
    private fun streetName(words: List<String>, hasNumber: Boolean): CityHint {
        val start = (1 until words.size).firstOrNull { isCity(words.drop(it), city, typos = true) } ?: return CityHint.None
        val before = words[start - 1]
        val name = words.drop(start)
        // "avenida joão naves de ávila uberlândia 45": número ou "João" no nome da rua não explicam a cidade no fim.
        val partOfStreet = name.all { it in PERSON_NAMES } || before == "nova"
        return when {
            before == "em" || before == "cidade" -> CityHint.Sure
            before in PERSON_TITLES || (before == "de" && words.getOrNull(start - 2) in STREET_TITLES) || (before in CONNECTORS && before != "de") || ((hasNumber || before == "de") && partOfStreet) -> CityHint.None
            else -> CityHint.Maybe(words.drop(start).joinToString(" "), partOfName = true)
        }
    }

    private fun names(raw: List<String>, afterNumber: Boolean): CityHint {
        val labelled = raw.isNotEmpty() && (raw.first() in AREA_LABELS || isShortLabel(raw, 0))
        val words = trim(if (labelled) raw.drop(1) else raw)
        if (words.isEmpty() || words in listed) return CityHint.None
        val isKind = words.first() in AREA_KINDS
        if (isCity(words, city, typos = !isKind)) return if (labelled) CityHint.None else CityHint.Maybe(words.joinToString(" "))
        if (!labelled && !isKind) start(words)?.let { return it }
        if (words.first() == "cidade" && isCity(words.drop(1).takeWhile { it !in INSIDE_CITY_WORDS }, city, typos = true)) return CityHint.Sure
        // "clínica uberlândia perto do mercado", "shopping de uberlândia no centro": a cidade está antes da referência.
        val reference = words.withIndex().indexOfFirst { (i, word) -> i > 0 && (word in REFERENCES || word == "no" || word == "na") }
        val whole = end(words, labelled, isKind, afterNumber)
        return if (reference > 0) strongest(listOf(whole, end(words.take(reference), labelled, isKind, afterNumber))) else whole
    }

    private fun start(words: List<String>): CityHint? {
        val size = (minOf(6, words.size - 1) downTo 1).firstOrNull { isCity(words.take(it), city, typos = true) } ?: return null
        val name = words.take(size)
        // "primavera leste" pode ser só o nome; a cidade no começo só é certa quando se diz o que há dentro dela.
        return when {
            (size..words.size).any { words.take(it) in listed } -> null
            words[size] in INSIDE_CITY_WORDS || words[size] in AREA_KINDS -> CityHint.Sure
            else -> CityHint.Maybe(name.joinToString(" "))
        }
    }

    private fun end(words: List<String>, labelled: Boolean, isKind: Boolean, afterNumber: Boolean): CityHint {
        val start = (1 until words.size).firstOrNull { isCity(words.drop(it), city, typos = true) } ?: return CityHint.None
        val name = words.drop(start)
        val prefix = words.take(start)
        val before = prefix.last()
        val exact = isCity(name, city)
        val maybe = CityHint.Maybe(name.joinToString(" "), partOfName = true)
        val certainly = if (exact) CityHint.Sure else maybe
        val long = name.sumOf { it.length } >= 5 || name.first() in CITY_NICKNAMES
        return when {
            before == "em" || before == "cidade" || prefix.takeLast(2) == listOf("cidade", "de") -> certainly
            prefix.takeLast(2) == listOf("nossa", "senhora") -> CityHint.None
            name in listed -> CityHint.None
            labelled || isKind -> when {
                // "jardim primavera", "bairro nossa senhora aparecida", "vila alto da boa vista": faz parte do nome do bairro.
                prefix.all { it in AREA_KINDS || it in CONNECTORS } -> CityHint.None
                before in CONNECTORS && before != "de" -> CityHint.None
                else -> if (long) certainly else maybe
            }
            words.first() in CITY_LANDMARKS_ALONE -> certainly
            // "clínica santa luzia" é o nome da clínica; "clínica uberlândia" pode ser a cidade.
            name.first() in SAINTS && name != listOf("sao", "paulo") && before !in CONNECTORS &&
                (words.first() in PLACE_NAMES || words.first() in CITY_LANDMARKS) -> CityHint.None
            words.first() in CITY_LANDMARKS && before in CONNECTORS -> certainly
            afterNumber && name.sumOf { it.length } >= 7 && before !in CONNECTORS -> certainly
            else -> maybe
        }
    }
}

/** A cidade que apareceu numa frase solta ("ah, é em uberlândia"); null = nenhuma. */
internal fun cityAddedLater(text: String, places: List<Place>, city: String): String? {
    if (hasCityWithState(splitWords(text), baseCityWords(city))) return text.trim()
    return when (val hint = cityHint(text, places, city)) {
        // "Meu nome é Santana" não muda a corrida: a frase tem de ser só a cidade.
        is CityHint.Maybe -> asWritten(text, hint.name).takeIf { splitWords(text).dropWhile { w -> w in LATER_START } == splitWords(hint.name) }
        CityHint.Sure -> text.trim()
        CityHint.None -> null
    }
}

private val LATER_START = GOING_WORDS + setOf("ah", "mas", "verdade", "fica", "so", "que", "cidade")

/** Outra cidade, roça, estrada ou viagem, sem dúvida: não se pergunta bairro e a atendente combina o valor. */
internal fun isSurelyOutside(address: String, places: List<Place>, city: String): Boolean =
    isRuralPlace(address) || OUTSIDE_PHRASE.containsMatchIn(splitWords(address).joinToString(" ")) ||
        hasCityWithState(splitWords(address), baseCityWords(city)) || cityHint(address, places, city) == CityHint.Sure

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
    if (isSurelyOutside(address, ctx.places, city)) return false
    val doubt = doubtfulArea(address, ctx.places, city)
    if (placeId.isNotBlank()) return doubt?.maybeCity == true && splitWords(address) != activePlaceById(placeId, ctx.places)?.let { splitWords(it.name) }
    if (doubt != null) return true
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
    if (isSurelyOutside(area, places, city) || cityHint(area, places, city) != CityHint.None || areaSaidIn(area, city) != null) return asIs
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
    if (hasCityWithState(splitWords(address), baseCityWords(city)) || cityHint(address, places, city) != CityHint.None) return null
    // "Fazenda do João na Boa Vista" não é a Boa Vista; já "Povoado Celso Bueno, casa 3" é o lugar que a base cadastrou.
    val outside = isSurelyOutside(address, places, city) && (listed == null || !isSurelyOutside(listed.name, places, city))
    if (address.isBlank() || outside) return null
    if (listed != null) return listed
    val said = areaSaidIn(address, city) ?: return null
    return when (val match = PlaceSearch.find(said, places)) {
        is PlaceSearch.Match.One -> match.place
        is PlaceSearch.Match.Doubt -> null
        is PlaceSearch.Match.None ->
            if (settings.normalPriceCents <= 0L || nearListed(said, places)) null else Place("", address, settings.normalPriceCents)
    }
}
