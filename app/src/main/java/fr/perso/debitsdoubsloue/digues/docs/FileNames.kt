package fr.perso.debitsdoubsloue.digues.docs

import java.text.Normalizer

/** Titre et type proposés à partir du nom d'un fichier (« VTA_2024_Annoire_T2.pdf » → VTA, « 2024 Annoire T2 »). */
object FileNames {
    /** Préfixes reconnus (sans accents, majuscules) → code `LocalTypeDocument`. */
    private val prefixes = linkedMapOf(
        "CONVENTION" to "CONVENTION", "CONV" to "CONVENTION", "VPF" to "VPF", "VTA" to "VTA", "POSTCRUE" to "POSTCRUE", "PCRUE" to "POSTCRUE",
        "RPC" to "POSTCRUE", "EDD" to "EDD", "ARRETE" to "ARRETE", "ARR" to "ARRETE", "ETUDE" to "ETUDE", "ETU" to "ETUDE", "PV" to "PV",
        "PLAN" to "PLAN", "MARCHE" to "MARCHE", "MAR" to "MARCHE", "COURRIER" to "COURRIER", "COUR" to "COURRIER", "PHOTO" to "PHOTO_ANCIENNE",
    )

    private fun ascii(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    fun stem(name: String) = name.substringAfterLast('/').let { n -> if ('.' in n) n.substringBeforeLast('.') else n }
    fun extension(name: String) = name.substringAfterLast('.', "").lowercase()

    /** Code de type deviné d'après le préfixe du nom (avant le premier « _ », « - » ou espace), sinon null (« À classer »). */
    fun guessType(name: String): String? {
        val first = ascii(stem(name)).uppercase().split('_', '-', ' ', '.').firstOrNull { it.isNotBlank() } ?: return null
        return prefixes[first]
    }

    /** Titre lisible : sans extension ni préfixe de type, séparateurs remplacés par des espaces. */
    fun title(name: String): String {
        var t = stem(name)
        if (guessType(name) != null) t = t.split(Regex("[_\\- ]"), limit = 2).getOrElse(1) { t }
        t = t.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        return t.replaceFirstChar { it.uppercase() }.ifBlank { stem(name) }
    }

    fun mimeOf(name: String): String = when (extension(name)) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"; "heic" -> "image/heic"
        "doc" -> "application/msword"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "xls" -> "application/vnd.ms-excel"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "txt" -> "text/plain"; "csv" -> "text/csv"; "zip" -> "application/zip"
        "dwg" -> "image/vnd.dwg"; "kml" -> "application/vnd.google-earth.kml+xml"
        else -> "application/octet-stream"
    }

    /** Taille lisible : « 850 Ko », « 2,4 Mo ». */
    fun size(bytes: Long?): String = when {
        bytes == null -> ""
        bytes < 1_000 -> "$bytes o"
        bytes < 1_000_000 -> "${bytes / 1000} Ko"
        bytes < 1_000_000_000 -> "%.1f Mo".format(bytes / 1e6).replace('.', ',')
        else -> "%.2f Go".format(bytes / 1e9).replace('.', ',')
    }
}
