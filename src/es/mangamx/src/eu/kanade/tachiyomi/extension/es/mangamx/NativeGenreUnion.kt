package eu.kanade.tachiyomi.extension.es.mangamx

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class NativeGenreUnion {
    private val mutex = Mutex()
    private var sessionKey: String? = null
    private var lastPage = 0
    private var lastResult: MangasPage? = null
    private var active = emptyList<String>()
    private val seen = HashSet<String>()

    suspend fun fetch(page: Int, key: String, seeds: List<String>, load: suspend (Int, String) -> MangasPage): MangasPage = mutex.withLock {
        if (key != sessionKey || (page == 1 && lastPage != 1)) {
            sessionKey = key
            lastPage = 0
            lastResult = null
            active = seeds.distinct()
            seen.clear()
        }
        if (page == lastPage) return@withLock checkNotNull(lastResult)
        check(page == lastPage + 1) { "Vuelve a aplicar los filtros desde la primera página." }
        val remaining = mutableListOf<String>()
        val lists = mutableListOf<List<SManga>>()
        for (seed in active) {
            val result = load(page, seed)
            lists += result.mangas
            if (result.hasNextPage) remaining += seed
        }
        // Interleave each server-sorted feed; no promise of a global sort across feeds.
        val merged = buildList {
            for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
                for (list in lists) list.getOrNull(i)?.let { add(it) }
            }
        }.distinctBy { it.url }.filterNot { it.url in seen }
        seen.addAll(merged.map { it.url })
        active = remaining
        lastPage = page
        MangasPage(merged, remaining.isNotEmpty()).also { lastResult = it }
    }
}
