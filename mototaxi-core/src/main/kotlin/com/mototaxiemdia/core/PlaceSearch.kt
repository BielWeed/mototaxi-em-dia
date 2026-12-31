package com.mototaxiemdia.core

private val LEADING_PREPOSITIONS = setOf(
    "no", "na", "nos", "nas", "do", "da", "dos", "das", "de", "em",
    "para", "pra", "pro", "pros", "pras", "ao", "aos", "a", "o", "os", "as",
    "ate", "pelo", "pela",
)

private val AREA_PREFIXES = setOf("bairro", "setor", "regiao")

private val INNER_CONNECTORS = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "as", "os")

private val PREFIX_ABBREVIATIONS = mapOf(
    "sta" to "santa",
    "sto" to "santo",
    "jd" to "jardim",
    "vl" to "vila",
    "pq" to "parque",
)

// Palavras comuns demais para identificar sozinhas um lugar composto quando só existe um candidato na lista.
private val GENERIC_PLACE_WORDS = setOf(
    "bairro", "setor", "jardim", "vila", "parque", "residencial", "loteamento", "condominio",
    "morro", "alto", "baixo", "campo", "lago", "lagoa", "serra", "monte", "vale", "porto", "ponte",
    "praca", "rua", "avenida", "estrada", "fazenda", "sitio", "chacara",
    "santa", "santo", "sao", "nossa", "senhora", "bom", "boa", "belo", "bela",
    "novo", "nova", "velho", "velha", "grande", "pequeno", "norte", "sul", "leste", "oeste",
    "vista", "alegre", "verde", "azul", "branco", "branca", "preto", "preta", "dourado",
    "real", "imperial", "uniao", "progresso", "esperanca", "liberdade", "vitoria", "paz", "luz", "sol", "flores",
    "jesus", "cristo", "maria", "jose", "joao", "pedro", "paulo", "antonio", "francisco", "carlos",
    "lucas", "marcos", "rita", "clara", "rosa", "ana",
)

object PlaceSearch {
    sealed interface Match {
        data class One(val place: Place) : Match
        data class Doubt(val options: List<Place>) : Match
        data object None : Match
    }

    /** Um deslize de letra vale em palavra de 5+ letras; dois lugares possíveis = Doubt; lugar arquivado nunca. */
    fun find(text: String, places: List<Place>): Match {
        val active = places.filterNot { it.archived }
        if (active.isEmpty()) return Match.None
        val raw = trimPoliteTail(splitWords(text).map(::squeezeTripleLetters))
        if (raw.isEmpty()) return Match.None

        val stripped = stripLeadingPrepositions(raw)
        if (stripped.isEmpty()) return Match.None

        val firstTry = matchTokens(stripped, active)
        if (firstTry !is Match.None) return firstTry

        // Só descarta "bairro"/"setor" depois de tentar com ele mantido, para não quebrar um lugar chamado "Bairro Novo".
        if (stripped.size >= 2 && stripped[0] in AREA_PREFIXES) {
            val withoutArea = stripLeadingPrepositions(stripped.drop(1))
            if (withoutArea.isNotEmpty()) return matchTokens(withoutArea, active)
        }
        return Match.None
    }

    private fun trimPoliteTail(tokens: List<String>): List<String> = when {
        tokens.size >= 3 && tokens[tokens.lastIndex - 1] == "por" && tokens.last() == "favor" -> tokens.dropLast(2)
        tokens.size >= 2 && tokens.last() in setOf("pfv", "pf") -> tokens.dropLast(1)
        else -> tokens
    }

    private fun stripLeadingPrepositions(tokens: List<String>): List<String> {
        var i = 0
        while (i < tokens.size && tokens[i] in LEADING_PREPOSITIONS) i++
        return if (i == 0) tokens else tokens.drop(i)
    }

    private fun matchTokens(query: List<String>, active: List<Place>): Match {
        val expanded = if (query.size >= 2) {
            listOf(PREFIX_ABBREVIATIONS[query[0]] ?: query[0]) + query.drop(1)
        } else {
            query
        }
        val queryCore = expanded.filterNot { it in INNER_CONNECTORS }.ifEmpty { expanded }
        val queryJoined = if (queryCore.size == 1) queryCore[0] else ""

        val exactWhole = mutableListOf<Place>()
        val fuzzyWhole = mutableListOf<Place>()
        val partial = mutableListOf<Place>()

        for (place in active) {
            val placeWords = splitWords(place.name).map(::squeezeTripleLetters)
            val placeCore = placeWords.filterNot { it in INNER_CONNECTORS }.ifEmpty { placeWords }
            if (placeCore.isEmpty()) continue
            val placeJoined = if (placeCore.size >= 2) placeCore.joinToString("") else ""

            val isExact = queryCore == placeCore || (queryJoined.isNotEmpty() && placeJoined == queryJoined)
            if (isExact) {
                exactWhole += place
                continue
            }

            val isFuzzy = (queryCore.size == placeCore.size && queryCore.indices.all { wordMatches(queryCore[it], placeCore[it]) }) ||
                (queryJoined.isNotEmpty() && placeJoined.isNotEmpty() && wordMatches(queryJoined, placeJoined))
            if (isFuzzy) {
                fuzzyWhole += place
                continue
            }

            if (queryCore.size < placeCore.size && orderedSubsequenceMatches(queryCore, placeCore)) {
                partial += place
            }
        }

        return when {
            exactWhole.size == 1 -> Match.One(exactWhole[0])
            exactWhole.size > 1 -> Match.Doubt(exactWhole)
            fuzzyWhole.size == 1 -> Match.One(fuzzyWhole[0])
            fuzzyWhole.size > 1 -> Match.Doubt(fuzzyWhole)
            partial.size > 1 -> Match.Doubt(partial)
            partial.size == 1 -> {
                val specific = queryCore.size >= 2 ||
                    (queryCore.size == 1 && queryCore[0].length >= 5 && queryCore[0] !in GENERIC_PLACE_WORDS)
                if (specific) Match.One(partial[0]) else Match.None
            }
            else -> Match.None
        }
    }

    private fun orderedSubsequenceMatches(query: List<String>, target: List<String>): Boolean {
        var j = 0
        for (word in query) {
            while (j < target.size && !wordMatches(word, target[j])) j++
            if (j >= target.size) return false
            j++
        }
        return true
    }

    private fun wordMatches(a: String, b: String): Boolean =
        a == b || (a.length >= 5 && b.length >= 5 && editDistance(a, b, 1) <= 1)
}
