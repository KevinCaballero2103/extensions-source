package eu.kanade.tachiyomi.extension.es.mangamx

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class StatusFilter :
    UriPartFilter(
        "Estado",
        arrayOf(
            Pair("Estado", "false"),
            Pair("En desarrollo", "1"),
            Pair("Completo", "0"),
        ),
    )

class TypeFilter :
    UriPartFilter(
        "Tipo",
        arrayOf(
            Pair("Todo", "false"),
            Pair("Mangas", "0"),
            Pair("Manhwas", "1"),
            Pair("One Shot", "2"),
            Pair("Manhuas", "3"),
            Pair("Novelas", "4"),
        ),
    )

internal val mangaOniGenreOptions = listOf(
    "Comedia" to "1",
    "Drama" to "2",
    "Acción" to "3",
    "Escolar" to "4",
    "Romance" to "5",
    "Ecchi" to "6",
    "Aventura" to "7",
    "Shōnen" to "8",
    "Shōjo" to "9",
    "Deportes" to "10",
    "Psicológico" to "11",
    "Fantasía" to "12",
    "Mecha" to "13",
    "Gore" to "14",
    "Yaoi" to "15",
    "Yuri" to "16",
    "Misterio" to "17",
    "Sobrenatural" to "18",
    "Seinen" to "19",
    "Ficción" to "20",
    "Harem" to "21",
    "Webtoon" to "25",
    "Histórico" to "27",
    "Músical" to "30",
    "Ciencia ficción" to "31",
    "Shōjo-ai" to "32",
    "Josei" to "33",
    "Magia" to "34",
    "Artes Marciales" to "35",
    "Horror" to "36",
    "Demonios" to "37",
    "Supervivencia" to "38",
    "Recuentos de la vida" to "39",
    "Shōnen ai" to "40",
    "Militar" to "41",
    "Eroge" to "42",
    "Isekai" to "43",
)

class AdultContentFilter :
    UriPartFilter(
        "Contenido +18",
        arrayOf(
            Pair("Mostrar todo", "false"),
            Pair("Mostrar solo +18", "1"),
            Pair("No mostrar +18", "0"),
        ),
    )

class SortBy :
    Filter.Sort(
        "Ordenar por",
        arrayOf("Visitas", "Recientes", "Alfabético"),
        Selection(0, false),
    ) {
    fun toUriPart() = when (state?.index) {
        0 -> "visitas"
        1 -> "id"
        2 -> "nombre"
        else -> "visitas"
    }
}
