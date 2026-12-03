package eu.kanade.tachiyomi.extension.es.tmohentaiunoriginal

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import kotlin.time.TimeSource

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

/** Bounded parallel metadata checks, preserving the catalog's order and retry cursor. */
internal class AdvancedGenrePager {
    private companion object {
        const val MAX_PARALLEL = 1
        const val MAX_EMPTY_PAGES = 8
        const val SCAN_BUDGET_SECONDS = 40
    }

    private val mutex = Mutex()
    private var sessionKey: String? = null
    private val starts = mutableMapOf(1 to 1)
    private var pending: Pair<Int, Int>? = null
    private val tagCache = object : LinkedHashMap<String, String>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }

    suspend fun search(page: Int, key: String, rule: AdvancedGenreRule, fetch: suspend (Int) -> MangasPage, scanEmpty: Boolean = false, tags: suspend (SManga) -> String?): MangasPage = mutex.withLock {
        if (!rule.active && !scanEmpty) {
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
        val started = TimeSource.Monotonic.markNow()
        var scanned = 0
        while (true) {
            // Keep the cursor on the current raw page until its checks finish.
            pending = page to raw
            val result = fetch(raw)
            val matches = mutableListOf<SManga>()
            if (!rule.active) matches.addAll(result.mangas.distinctBy { it.url })
            else for (chunk in result.mangas.distinctBy { it.url }.chunked(MAX_PARALLEL)) {
                // Read the session LRU under the pager lock, never from concurrent children.
                val known = chunk.map { manga -> manga.genre?.takeIf { it.isNotBlank() } ?: tagCache[manga.url] }
                val resolved = coroutineScope {
                    chunk.mapIndexed { i, manga ->
                        async { known[i] ?: tags(manga)?.takeIf { it.isNotBlank() } }
                    }.awaitAll()
                }
                chunk.zip(resolved).forEach { (manga, genre) ->
                    if (genre != null) tagCache[manga.url] = genre
                    if (rule.matches(genre)) matches += manga
                }
            }
            scanned++
            if (matches.isNotEmpty() || !result.hasNextPage) {
                pending = null
                starts[page + 1] = raw + 1
                return@withLock MangasPage(matches, result.hasNextPage)
            }
            raw++
            pending = page to raw
            // Mihon rejects empty pages even if hasNextPage is true. Keep scanning
            // within a bounded budget, then allow the same logical page to resume.
            if (scanned >= MAX_EMPTY_PAGES || started.elapsedNow().inWholeSeconds >= SCAN_BUDGET_SECONDS) {
                throw IOException("Aún no hay coincidencias. Pulsa Reintentar para continuar desde la siguiente página del catálogo.")
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }
}
