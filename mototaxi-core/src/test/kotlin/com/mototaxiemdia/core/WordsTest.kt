package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {

    @Test
    fun `distancia de edicao mede troca falta sobra e inversao de letras`() {
        assertEquals(0, editDistance("centro", "centro", 1))
        assertEquals(1, editDistance("sentro", "centro", 1))
        assertEquals(1, editDistance("centr", "centro", 1))
        assertEquals(1, editDistance("centroo", "centro", 1))
        // Transposição adjacente conta como 1 passo (Damerau-Levenshtein).
        assertEquals(1, editDistance("notie", "noite", 1))
        assertEquals(1, editDistance("hopsital", "hospital", 1))
        assertEquals(2, editDistance("canto", "centro", 1))
        assertEquals(2, editDistance("centro", "hospital", 1))
        assertEquals(3, editDistance("abc", "abcdef", 2))
    }

    @Test
    fun `distancia de edicao trata textos vazios e limite zero`() {
        assertEquals(0, editDistance("", "", 0))
        assertEquals(1, editDistance("", "a", 1))
        assertEquals(1, editDistance("a", "", 1))
        assertEquals(1, editDistance("a", "b", 0))
        assertEquals(2, editDistance("", "abc", 1))
    }

    @Test
    fun `normalizacao remove acentos e separa palavras alfanumericas`() {
        assertEquals("rodoviaria sao jose", normalizeWords("Rodoviária São José"))
        assertEquals(listOf("rua", "goias", "120", "centro"), splitWords("Rua Goiás, 120 - Centro!"))
        assertEquals(listOf("santa", "rita"), splitWords("Santa-Rita"))
    }
}
