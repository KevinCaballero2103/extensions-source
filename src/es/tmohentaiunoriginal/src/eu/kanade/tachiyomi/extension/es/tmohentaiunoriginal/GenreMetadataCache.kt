package eu.kanade.tachiyomi.extension.es.tmohentaiunoriginal

import android.content.SharedPreferences
import org.json.JSONArray

/** Bounded, local cache of verified nonempty catalog metadata, refreshed after 24 hours. */
internal class GenreMetadataCache(private val preferences: SharedPreferences) {
    private data class Entry(val tags: String, val time: Long)

    private val entries = LinkedHashMap<String, Entry>(64, 0.75f, true)

    init {
        runCatching {
            val stored = JSONArray(preferences.getString(KEY, "[]"))
            val now = System.currentTimeMillis()
            for (i in maxOf(0, stored.length() - LIMIT) until stored.length()) {
                val row = stored.getJSONArray(i)
                val url = row.getString(0)
                val tags = row.getString(1)
                val time = row.getLong(2)
                if (tags.isNotBlank() && now - time in 0..TTL) entries[url] = Entry(tags, time)
            }
        }
    }

    @Synchronized
    fun get(url: String): String? {
        val entry = entries[url] ?: return null
        if (System.currentTimeMillis() - entry.time !in 0..TTL) {
            entries.remove(url)
            return null
        }
        return entry.tags
    }

    @Synchronized
    fun put(url: String, tags: String) {
        if (url.isBlank() || tags.isBlank()) return
        entries[url] = Entry(tags, System.currentTimeMillis())
        while (entries.size > LIMIT) entries.remove(entries.keys.first())
        val stored = JSONArray()
        entries.forEach { (key, value) -> stored.put(JSONArray().put(key).put(value.tags).put(value.time)) }
        preferences.edit().putString(KEY, stored.toString()).apply()
    }

    private companion object {
        const val KEY = "advanced_genre_metadata_v1"
        const val LIMIT = 512
        const val TTL = 24L * 60 * 60 * 1000
    }
}
