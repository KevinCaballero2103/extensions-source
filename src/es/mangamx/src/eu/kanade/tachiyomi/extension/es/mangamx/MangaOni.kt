package eu.kanade.tachiyomi.extension.es.mangamx

import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import java.nio.charset.Charset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaOni :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    override suspend fun getPopularManga(page: Int): MangasPage {
        val document = client.get(
            "$baseUrl/directorio?genero=false&estado=false&filtro=visitas&tipo=false&adulto=${if (hideNSFWContent()) "0" else "false"}&orden=desc&p=$page",
            Fetch.DOCUMENT,
        ).asJsoup()

        val mangas = document.select("#article-div a").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.attr("abs:href"))
                thumbnail_url = element.select("img").attr("abs:data-src")
                title = element.select("div:eq(1)").text()
            }
        }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val document = client.get("$baseUrl/recientes?p=$page", Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("div._1bJU3").map { element ->
            SManga.create().apply {
                thumbnail_url = element.select("img").attr("abs:data-src")
                element.selectFirst("a[data-test=latest-update-name]")?.also {
                    title = it.text()
                    setUrlWithoutDomain(it.attr("abs:href"))
                }
            }
        }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    private val advancedGenrePager = AdvancedGenrePager()
    private val nativeGenreUnion = NativeGenreUnion()
    private class FastUnionFilter : Filter.CheckBox("Modo rápido O (orden aproximado entre géneros)", true)
    private val genreMetadataCache by lazy { GenreMetadataCache(preferences) }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val rule = AdvancedGenreRule.from(filters)
        // The original native single-genre catalog search needs no individual detail requests.
        if (query.isBlank() && rule.included.size == 1 && rule.excluded.isEmpty() && rule.seed != null) {
            return searchRaw(page, query, filters, rule.seed)
        }
        val seeds = filters.firstInstanceOrNull<AdvancedGenreGroup>()?.state.orEmpty()
            .filter { it.state == Filter.TriState.STATE_INCLUDE }.map { it.value }
        val useUnion = query.isBlank() && rule.any && seeds.size in 2..4 &&
            filters.firstInstanceOrNull<FastUnionFilter>()?.state == true
        val key = listOf(query, useUnion, filters.firstInstanceOrNull<StatusFilter>()?.state,
            filters.firstInstanceOrNull<TypeFilter>()?.state, filters.firstInstanceOrNull<AdultContentFilter>()?.state,
            filters.firstInstanceOrNull<SortBy>()?.state, hideNSFWContent()).joinToString("|")
        // Native union proves inclusion; only exclusions need metadata. Use the same pager
        // to skip empty union pages, without treating a genre ID as a complete tag list.
        val checkRule = if (useUnion) rule.copy(included = emptySet()) else rule
        return advancedGenrePager.search(page, "$key|$rule", checkRule, { raw ->
            if (useUnion) nativeGenreUnion.fetch(raw, "$key|$rule", seeds) { p, seed -> searchRaw(p, query, filters, seed) }
            else searchRaw(raw, query, filters, rule.seed)
        }, scanEmpty = useUnion) { manga ->
            genreMetadataCache.get(manga.url) ?: client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
                .select("div#categ a").joinToString(", ") { it.text() }
                .also { genreMetadataCache.put(manga.url, it) }
        }
    }

    private suspend fun searchRaw(page: Int, query: String, filters: FilterList, seed: String?): MangasPage {
        val uri = Uri.parse("$baseUrl/${if (query.isNotBlank()) "buscar" else "directorio"}").buildUpon()

        if (query.isNotBlank()) {
            uri.appendQueryParameter("q", query)
        } else {
            val adultContent = filters.firstInstanceOrNull<AdultContentFilter>()?.toUriPart()
                ?: if (hideNSFWContent()) "0" else "false"
            uri.appendQueryParameter("adulto", adultContent)

            filters.firstInstanceOrNull<StatusFilter>()?.let { uri.appendQueryParameter("estado", it.toUriPart()) }
            filters.firstInstanceOrNull<TypeFilter>()?.let { uri.appendQueryParameter("tipo", it.toUriPart()) }
            uri.appendQueryParameter("genero", seed ?: "false")
            filters.firstInstanceOrNull<SortBy>()?.let {
                uri.appendQueryParameter("filtro", it.toUriPart())
                uri.appendQueryParameter("orden", if (it.state?.ascending == true) "asc" else "desc")
            }
        }
        uri.appendQueryParameter("p", page.toString())

        val document = client.get(uri.toString(), Fetch.DOCUMENT).asJsoup()

        val mangas = if (document.location().startsWith("$baseUrl/directorio")) {
            document.select("#article-div a").map { element ->
                SManga.create().apply {
                    setUrlWithoutDomain(element.attr("abs:href"))
                    thumbnail_url = element.select("img").attr("abs:data-src")
                    title = element.select("div:eq(1)").text()
                }
            }
        } else {
            document.select("#article-div > div").map { element ->
                SManga.create().apply {
                    thumbnail_url = element.select("img").attr("abs:src")
                    title = element.select("a").firstOrNull { it.text().isNotBlank() }?.text()
                        ?: throw Exception("Title not found")
                    element.selectFirst("a")?.also {
                        setUrlWithoutDomain(it.attr("abs:href"))
                    }
                }
            }
        }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val details = manga.apply {
            title = document.selectFirst("h1")?.text() ?: throw Exception("Title not found")
            thumbnail_url = document.select("img[src*=cover]").attr("abs:src")
            description = document.select("div#sinopsis").lastOrNull()?.ownText()
            author = document.select("div#info-i").text().let {
                if (it.contains("Autor", true)) {
                    it.substringAfter("Autor:").substringBefore("Fecha:").trim()
                } else {
                    "N/A"
                }
            }
            artist = author
            genre = document.select("div#categ a").joinToString(", ") { it.text() }
            status = when (document.selectFirst("strong:contains(Estado) + span")?.text()) {
                "En desarrollo" -> SManga.ONGOING
                "Finalizado" -> SManga.COMPLETED
                else -> SManga.UNKNOWN
            }
        }

        details.genre?.let { genreMetadataCache.put(manga.url, it) }

        val chapterList = document.select("div#c_list a").map { element ->
            SChapter.create().apply {
                name = element.text()
                setUrlWithoutDomain(element.attr("abs:href"))
                chapter_number = element.select("span").attr("data-num").toFloatOrNull() ?: -1f
                date_upload = dateFormat.tryParseDateTime(element.select("span").attr("datetime"))
            }
        }

        return SMangaUpdate(details, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        val encoded = document.selectFirst("script:containsData(unicap)")
            ?.data()?.substringAfter("'")?.substringBefore("'")
            ?: throw Exception("unicap not found")
        val drop = encoded.length % 4
        val decoded = Base64.decode(encoded.dropLast(drop), Base64.DEFAULT).toString(Charset.defaultCharset())
        val path = decoded.substringBefore("||")

        return decoded.substringAfter("[").substringBefore("]").split(",").mapIndexed { i, file ->
            Page(i, imageUrl = path + file.removeSurrounding("\""))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterList = mutableListOf(
            Filter.Header("Por título se aplican géneros, no los demás filtros"),
            Filter.Separator(),
            SortBy(),
            StatusFilter(),
            TypeFilter(),
            AdvancedGenreMode(),
            FastUnionFilter(),
            Filter.Header("Modo rápido O: 2 a 4 géneros; se conserva el orden dentro de cada grupo."),
            AdvancedGenreGroup(mangaOniGenreOptions),
        )

        if (!hideNSFWContent()) {
            filterList.add(AdultContentFilter())
        }
        return FilterList(filterList)
    }

    override fun setupPreferenceScreen(screen: androidx.preference.PreferenceScreen) {
        val contentPref = androidx.preference.CheckBoxPreference(screen.context).apply {
            key = CONTENT_PREF
            title = CONTENT_PREF_TITLE
            summary = CONTENT_PREF_SUMMARY
            setDefaultValue(CONTENT_PREF_DEFAULT_VALUE)
        }

        screen.addPreference(contentPref)
    }

    private fun hideNSFWContent(): Boolean = preferences.getBoolean(CONTENT_PREF, CONTENT_PREF_DEFAULT_VALUE)

    companion object {
        private const val CONTENT_PREF = "showNSFWContent"
        private const val CONTENT_PREF_TITLE = "Ocultar contenido +18"
        private const val CONTENT_PREF_SUMMARY = "Ocultar el contenido erótico en mangas populares y filtros, no funciona en los mangas recientes ni búsquedas textuales."
        private const val CONTENT_PREF_DEFAULT_VALUE = false
    }
}
