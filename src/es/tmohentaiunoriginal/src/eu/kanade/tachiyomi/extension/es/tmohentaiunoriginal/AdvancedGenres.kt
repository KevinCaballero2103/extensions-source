package eu.kanade.tachiyomi.extension.es.tmohentaiunoriginal

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.Normalizer
import java.util.Locale

internal class AdvancedGenreOption(name: String, val value: String) : Filter.TriState(name)
internal class AdvancedGenreGroup(options: List<Pair<String, String>>) : Filter.Group<AdvancedGenreOption>(
    "Géneros (incluir / excluir)",
    options.filter { it.first.isNotBlank() && it.second.isNotBlank() }.distinctBy { normalizeGenre(it.first) }
        .sortedBy { normalizeGenre(it.first) }.map { AdvancedGenreOption(it.first, it.second) },
)
internal class AdvancedGenreMode : Filter.Select<String>("Coincidir con", arrayOf("Todos los incluidos (Y)", "Cualquiera de los incluidos (O)"))
internal class AdvancedIncludeText : Filter.Text("Incluir etiquetas (separadas por comas)")
internal class AdvancedExcludeText : Filter.Text("Excluir etiquetas (separadas por comas)")

internal fun normalizeGenre(value: String): String = Normalizer.normalize(value.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace(Regex("\\s+"), " ")

private fun parseTags(value: String?): Set<String> = value.orEmpty().split(',').map(::normalizeGenre).filter(String::isNotBlank).toSet()

internal data class AdvancedGenreRule(val included: Set<String>, val excluded: Set<String>, val any: Boolean, val seed: String?) {
    val active: Boolean get() = included.isNotEmpty() || excluded.isNotEmpty()
    fun matches(tags: String?): Boolean {
        if (!active) return true
        val actual = parseTags(tags)
        if (actual.isEmpty()) return false
        if (actual.any { it in excluded }) return false
        return included.isEmpty() || if (any) included.any { it in actual } else actual.containsAll(included)
    }
    companion object {
        fun from(filters: FilterList): AdvancedGenreRule {
            val options = filters.filterIsInstance<AdvancedGenreGroup>().flatMap { it.state }
            val positive = options.filter { it.state == Filter.TriState.STATE_INCLUDE }
            val negative = options.filter { it.state == Filter.TriState.STATE_EXCLUDE }
            val include = positive.map { normalizeGenre(it.name) }.toSet() + parseTags(filters.filterIsInstance<AdvancedIncludeText>().firstOrNull()?.state)
            val exclude = negative.map { normalizeGenre(it.name) }.toSet() + parseTags(filters.filterIsInstance<AdvancedExcludeText>().firstOrNull()?.state)
            val any = filters.filterIsInstance<AdvancedGenreMode>().firstOrNull()?.state == 1
            return AdvancedGenreRule(include, exclude, any, positive.firstOrNull()?.value?.takeIf { !any || include.size == 1 })
        }
    }
}

/** Sequential catalog pagination. No silent truncation when a sparse filter has no matches. */
internal class AdvancedGenrePager {
    private val mutex = Mutex()
    private var sessionKey: String? = null
    private val starts = mutableMapOf(1 to 1)
    private var pending: Pair<Int, Int>? = null
    private val tagCache = object : LinkedHashMap<String, String>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }

    suspend fun search(page: Int, key: String, rule: AdvancedGenreRule, fetch: suspend (Int) -> MangasPage, tags: suspend (SManga) -> String?): MangasPage = mutex.withLock {
        if (!rule.active) {
            sessionKey = null
            pending = null
            starts.clear()
            starts[1] = 1
            return@withLock fetch(page)
        }
        val fullKey = "$key|$rule"
        val retry = fullKey == sessionKey && pending?.first == page
        if (fullKey != sessionKey || (page == 1 && !retry)) {
            sessionKey = fullKey
            starts.clear()
            starts[1] = 1
            pending = null
            tagCache.clear()
        }
        var raw = if (retry) pending!!.second else starts[page] ?: throw IllegalStateException("Vuelve a aplicar los filtros desde la primera página.")
        repeat(3) {
            val result = fetch(raw)
            val matches = mutableListOf<SManga>()
            for (manga in result.mangas.distinctBy { it.url }) {
                val genre = manga.genre?.takeIf { it.isNotBlank() } ?: tagCache[manga.url] ?: tags(manga)?.takeIf { it.isNotBlank() }?.also { tagCache[manga.url] = it }
                if (rule.matches(genre)) matches += manga
            }
            if (matches.isNotEmpty() || !result.hasNextPage) {
                pending = null
                starts[page + 1] = raw + 1
                return@withLock MangasPage(matches, result.hasNextPage)
            }
            raw++
            pending = page to raw
        }
        throw IllegalStateException("Sin coincidencias en estas 3 páginas. Reintenta para revisar las siguientes o ajusta los géneros.")
    }
}
