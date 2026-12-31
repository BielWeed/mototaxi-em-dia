package com.mototaxiemdia.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val MULTI_REPEAT = Regex("(\\p{L})\\1{2,}")
private val NOT_ALNUM = Regex("[^a-z0-9]+")
private val SPACES = Regex("\\s+")

// Começa por letra ou número: emoji traz sinais invisíveis (Mn) que não são palavra.
private val WORD_SPAN = Regex("[\\p{L}\\p{N}][\\p{L}\\p{Mn}\\p{N}]*")

internal data class WordSpan(val raw: String, val plain: String, val start: Int, val end: Int)

/**
 * Texto sem acento em minúsculas, guardando o índice original de cada caractere para recortar
 * trechos sem perder acentos nem emojis no texto que será mostrado ao passageiro.
 */
internal class NormalizedText(val source: String, val plain: String, private val sourceIndex: IntArray) {
    fun slice(start: Int, endExclusive: Int): String {
        if (start >= endExclusive || start < 0 || endExclusive > plain.length) return ""
        val origStart = sourceIndex[start]
        var origEnd = sourceIndex[endExclusive - 1] + 1
        while (origEnd < source.length && Character.getType(source[origEnd]) == Character.NON_SPACING_MARK.toInt()) {
            origEnd++
        }
        return source.substring(origStart, origEnd)
    }

    fun removeRanges(ranges: List<IntRange>): String {
        if (ranges.isEmpty()) return source
        val origRanges = ranges.filterNot { it.isEmpty() }.map { r ->
            val s = sourceIndex[r.first]
            var e = sourceIndex[r.last]
            while (e + 1 < source.length && Character.getType(source[e + 1]) == Character.NON_SPACING_MARK.toInt()) {
                e++
            }
            s..e
        }.sortedBy { it.first }
        val out = StringBuilder(source.length)
        var cursor = 0
        for (r in origRanges) {
            if (r.first > cursor) out.append(source, cursor, r.first)
            if (r.last + 1 > cursor) {
                out.append(' ')
                cursor = r.last + 1
            }
        }
        if (cursor < source.length) out.append(source, cursor, source.length)
        return out.toString()
    }
}

internal fun normalizedText(source: String): NormalizedText {
    val plain = StringBuilder(source.length)
    val index = IntArray(source.length * 2 + 1)
    var length = 0
    for (i in source.indices) {
        val decomposed = Normalizer.normalize(source.substring(i, i + 1).lowercase(Locale.ROOT), Normalizer.Form.NFD)
        for (c in decomposed) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) {
                plain.append(c)
                if (length < index.size) index[length] = i
                length++
            }
        }
    }
    return NormalizedText(source, plain.toString(), index.copyOf(length))
}

/** Remove acentos e põe em minúsculas, sem depender do idioma do aparelho. */
fun normalizeWords(text: String): String =
    COMBINING_MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

/** Palavras alfanuméricas sem acento e em minúsculas. */
fun splitWords(text: String): List<String> =
    normalizeWords(text).split(NOT_ALNUM).filter { it.isNotEmpty() }

internal fun wordSpans(text: String): List<WordSpan> =
    WORD_SPAN.findAll(text).map { match ->
        WordSpan(match.value, normalizeWords(match.value), match.range.first, match.range.last + 1)
    }.toList()

/** "Centrooo" vira "centro" sem mexer em letras duplas válidas do português ("morro", "serra"). */
internal fun squeezeTripleLetters(word: String): String = MULTI_REPEAT.replace(word, "$1")

internal fun collapseSpaces(text: String): String = SPACES.replace(text.trim(), " ")

/** Letras trocadas, a mais, a menos ou invertidas entre [a] e [b]; acima de [limit] devolve `limit + 1`. */
fun editDistance(a: String, b: String, limit: Int): Int {
    if (abs(a.length - b.length) > limit) return limit + 1
    var beforeLast = IntArray(0)
    var last = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            val change = if (a[i - 1] == b[j - 1]) 0 else 1
            row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + change)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                row[j] = minOf(row[j], beforeLast[j - 2] + 1)
            }
        }
        if (row.min() > limit) return limit + 1
        beforeLast = last
        last = row
    }
    return minOf(last[b.length], limit + 1)
}
