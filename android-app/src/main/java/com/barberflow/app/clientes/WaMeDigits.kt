package com.barberflow.app.clientes

/**
 * Normaliza um telefone para os dígitos aceitos em `https://wa.me/<digits>`.
 * Recusa identificadores não telefônicos (ex.: `@lid`, letras), vazio e comprimentos fora de
 * 10..15 dígitos. Números nacionais sem DDI (10–11 dígitos) recebem prefixo `55`.
 */
internal fun waMeDigits(phone: String): String? {
    val cleaned = phone
        .filterNot {
            it == '\u200E' || it == '\u200F' || it == '\uFEFF' ||
                it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
        }
        .replace('\u2010', '-')
        .replace('\u2011', '-')
        .trim { it.isWhitespace() || Character.isSpaceChar(it) }
    if (cleaned.isEmpty()) return null
    if (!cleaned.all {
            it in '0'..'9' || it.isWhitespace() || Character.isSpaceChar(it) ||
                it == '+' || it == '(' || it == ')' || it == '-' || it == '.'
        }
    ) {
        return null
    }
    if (cleaned.indexOf('+', startIndex = 1) != -1) return null
    val digits = cleaned.filter { it in '0'..'9' }
    // "034 99999-0000": o zero de discagem não existe no wa.me e viraria o número de outra pessoa.
    if (digits.startsWith('0')) return null
    // "+55 034 99999-0000", comum em agenda antiga: o cadastro aceita e mostra "(34) 99999-0000"; aqui sai o zero.
    if (digits.startsWith("550")) {
        val national = digits.drop(3)
        // DDD nunca tem zero: "+55 0800..." não é celular de cliente.
        return if (national.length in 10..11 && '0' !in national.take(2)) "55$national" else null
    }
    // "+55 99999-0000": Brasil sem DDD não é número de ninguém.
    if (cleaned.startsWith('+') && digits.startsWith("55") && digits.length < 12) return null
    return when (digits.length) {
        in 10..11 -> if (cleaned.startsWith('+')) digits else "55$digits"
        in 12..15 -> if (cleaned.startsWith('+') || (digits.length in 12..13 && digits.startsWith("55"))) digits else null
        else -> null
    }
}
