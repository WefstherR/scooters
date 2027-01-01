package cl.recibos.app.domain.util

import java.text.Normalizer

/** Comparación de textos sin distinguir mayúsculas ni tildes. */
object TextMatch {
    private val marks = Regex("\\p{Mn}+")

    fun normalize(text: String): String =
        Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(marks, "")

    fun same(a: String, b: String): Boolean = normalize(a) == normalize(b)

    /** Verdadero si cada palabra buscada aparece en alguno de los campos. */
    fun matches(query: String, vararg fields: String): Boolean {
        val haystack = fields.joinToString(" ") { normalize(it) }
        return normalize(query).split(' ').all { it in haystack }
    }
}
