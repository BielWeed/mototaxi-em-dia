package com.barberflow.app.conversation

import com.barberflow.app.clientes.SEARCH_WHITESPACE
import com.barberflow.app.clientes.trimUnicodeSpaces
import java.text.Normalizer
import java.util.Locale

private val DIACRITICS_REGEX = Regex("\\p{M}+")
private const val KEYCAP_TEN = "\uD83D\uDD1F"
private val ASCII_DIGITS_REGEX = Regex("^[0-9]+$")
private val KEYCAP_DIGITS_REGEX = Regex("^(?:[0-9][\\uFE0E\\uFE0F]?\\u20E3)+$")

/**
 * Marcas invisíveis de largura zero, direção bidirecional, fillers/format `Cf` (incluindo tags Unicode suplementares),
 * seletores de variação suplementares (`U+E0100..U+E01EF`) e BOM removidas nas pontas de comandos e números.
 * Seletores de variação BMP (`\uFE0E`/`\uFE0F`) ficam fora daqui para manter `"1\uFE0E"` e `"1\uFE0F"` inválidos
 * fora de keycaps; em comandos completos [stripCommandInvisibles] remove `\uFE0E`.
 */
private fun isInvisibleFormatCodePoint(cp: Int): Boolean =
    cp == 0x00AD ||
        cp == 0x034F ||
        cp == 0x061C ||
        cp == 0x180E ||
        cp in 0x200B..0x200F ||
        cp in 0x202A..0x202E ||
        cp in 0x2060..0x2064 ||
        cp in 0x2066..0x2069 ||
        cp in 0xE0100..0xE01EF ||
        cp == 0xFEFF ||
        Character.getType(cp) == Character.FORMAT.toInt()

private fun stripCommandInvisibles(text: String): String = buildString(text.length) {
    var i = 0
    while (i < text.length) {
        val cp = Character.codePointAt(text, i)
        val count = Character.charCount(cp)
        if (cp != 0xFE0E && !isInvisibleFormatCodePoint(cp)) {
            append(text, i, i + count)
        }
        i += count
    }
}

private fun isEdgeFormatOrSpaceCodePoint(cp: Int): Boolean =
    cp <= ' '.code || cp == 0x0085 || Character.isWhitespace(cp) || Character.isSpaceChar(cp) || isInvisibleFormatCodePoint(cp)

/** Remove espaços/controles ASCII, espaços Unicode (incluindo NBSP) e marcas invisíveis/Cf/BOM das pontas sem partir pares substitutos. */
private fun trimEdgeFormatAndSpace(text: String): String {
    var start = 0
    while (start < text.length) {
        val cp = Character.codePointAt(text, start)
        val count = Character.charCount(cp)
        if (isEdgeFormatOrSpaceCodePoint(cp)) start += count else break
    }
    var end = text.length
    while (end > start) {
        val cp = Character.codePointBefore(text, end)
        val count = Character.charCount(cp)
        if (isEdgeFormatOrSpaceCodePoint(cp)) end -= count else break
    }
    return if (start == 0 && end == text.length) text else text.substring(start, end)
}

private fun trimStartEdgeFormatAndSpace(text: String): String {
    var start = 0
    while (start < text.length) {
        val cp = Character.codePointAt(text, start)
        val count = Character.charCount(cp)
        if (isEdgeFormatOrSpaceCodePoint(cp)) start += count else break
    }
    return if (start == 0) text else text.substring(start)
}

/**
 * Normaliza texto para comparação de comandos: aparado, minúsculo, sem acentos, sem marcas invisíveis e
 * espaços Unicode colapsados. Mesmo padrão que a antiga coordenadora da agenda usava.
 */
private fun normalizeCommand(text: String): String =
    stripCommandInvisibles(
        Normalizer.normalize(trimEdgeFormatAndSpace(text).lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, ""),
    )
        .replace(SEARCH_WHITESPACE, " ")
        .trimUnicodeSpaces()

private fun parseDigitToken(token: String): String? = when {
    token == KEYCAP_TEN -> "10"
    ASCII_DIGITS_REGEX.matches(token) -> token
    KEYCAP_DIGITS_REGEX.matches(token) -> token.filter { it in '0'..'9' }
    else -> null
}

/**
 * Interpreta a mensagem inteira como número de opção de menu: dígitos (`0`, `1`, `10`…), pontuação simples no fim
 * (`1.`, `1)`, `1-`), negrito balanceado (`*1*`, `*1.*`), prefixo `opção`/`opcao` (`opção 1`, `*opção 1*`) e
 * emojis de tecla (`1️⃣`, `1️⃣0️⃣`, `🔟`). Recusa números dentro de frases, decimais e intervalos.
 */
internal fun parseMenuNumber(text: String): Int? {
    val trimmed = trimEdgeFormatAndSpace(text)
    if (trimmed.isEmpty()) return null
    val hasOuterStars = trimmed.length >= 2 && trimmed.startsWith('*') && trimmed.endsWith('*')
    var body = if (hasOuterStars) trimEdgeFormatAndSpace(trimmed.substring(1, trimmed.length - 1)) else trimmed
    if (body.isEmpty()) return null

    val firstSpace = body.indexOfFirst { it == ' ' || it == '\t' || it.category == CharCategory.SPACE_SEPARATOR }
    if (firstSpace > 0) {
        if (normalizeCommand(body.substring(0, firstSpace)) != "opcao") return null
        body = trimStartEdgeFormatAndSpace(body.substring(firstSpace))
        if (body.isEmpty()) return null
        if (!hasOuterStars && body.length >= 2 && body.startsWith('*') && body.endsWith('*')) {
            body = trimEdgeFormatAndSpace(body.substring(1, body.length - 1))
            if (body.isEmpty()) return null
        }
    }

    val numberPart = if (body.length >= 2 && body.last() in ".)-") body.dropLast(1) else body
    val digits = parseDigitToken(numberPart) ?: return null
    // "00" não é o "0" que volta ao menu; "01" continua valendo 1.
    if (digits.length > 1 && digits.all { it == '0' }) return null
    return digits.toIntOrNull()
}
