package app.audiobooks

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class YandexBooksAccount(
    val uid: Long = 0L,
    val login: String = "",
    val displayName: String = "",
    val hasPlus: Boolean = false
)

data class YandexBookDetail(
    val bookId: String,
    val book: Book,
    val meta: Meta,
    val chapters: List<Pair<String, String>>,
    val trackCount: Int,
    val authRequired: Boolean,
    val drmProtected: Boolean = false
)

object YandexBooksClient {
    const val SITE_NAME = "Яндекс Книги"
    const val TRACK_SCHEME = "ybtrack"
    const val LOGIN_URL = "https://passport.yandex.ru/auth?retpath=https%3A%2F%2Fbooks.yandex.ru%2F"
    const val BOOKS_HOME_URL = "https://books.yandex.ru/"
    const val OAUTH_CLIENT_ID = "23cabbbdc6cd418abb4b39c32c41195d"
    const val OAUTH_URL = "https://oauth.yandex.ru/authorize?response_type=token&client_id=$OAUTH_CLIENT_ID"

    private const val BOOKS_BASE = "https://books.yandex.ru"
    private const val BOOKMATE_API = "https://api.bookmate.ru"
    private const val YM_API_BASE = "https://api.music.yandex.net"
    private const val YM_WEB_BASE = "https://music.yandex.ru"
    private const val YM_CLIENT_HEADER = "YandexMusicAndroid/24023621"
    private const val YM_SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA"

    private val ybHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val YB_HOSTS = setOf(
        "books.yandex.ru",
        "books.yandex.by",
        "books.yandex.kz",
        "books.yandex.com",
        "books.yandex.uz",
        "bookmate.ru",
        "ru.bookmate.com",
        "bookmate.com",
        "ya.cc"
    )

    fun isYandexBooksUrl(raw: String): Boolean {
        val url = normalizeBookLink(raw) ?: return false
        val h = runCatching { URI(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") }.getOrNull()
            ?: return false
        if (h in YB_HOSTS || h.endsWith(".books.yandex.ru") || h.endsWith(".bookmate.ru")) return true
        if (h.startsWith("music.yandex.") && raw.contains("books.yandex", ignoreCase = true)) return true
        return false
    }

    fun isYandexBookTrackUri(url: String): Boolean = url.startsWith("$TRACK_SCHEME://")

    fun parseTrackUri(url: String): Pair<String, String> {
        val stripped = url.removePrefix("$TRACK_SCHEME://").substringBefore('?')
        val parts = stripped.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) parts[0] to parts[1] else "" to parts.firstOrNull().orEmpty()
    }

    fun extractBookIdFromLink(raw: String): String? {
        Regex("""/(?:audiobooks|books|audiobook|book)/([a-zA-Z0-9_-]{4,64})""", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.get(1)?.let { return it }
        Regex("""/album/(\d+)""", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.get(1)?.let { return "ym_$it" }
        return null
    }

    fun canonicalBookUrl(bookId: String): String =
        if (bookId.startsWith("ym_")) "https://books.yandex.ru/audiobooks/${bookId.removePrefix("ym_")}"
        else "https://books.yandex.ru/audiobooks/$bookId"

    fun extractTokenFromText(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        val fromFragment = Regex("""(?:[#&?]access_token=)([^&\s#]+)""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)?.trim()
        if (!fromFragment.isNullOrBlank() && fromFragment.length >= 16) {
            return runCatching { URLDecoder.decode(fromFragment, "UTF-8") }.getOrDefault(fromFragment)
        }

        val fromAuthToken = Regex("""(?:[#&?]auth_token=)([^&\s#]+)""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)?.trim()
        if (!fromAuthToken.isNullOrBlank() && fromAuthToken.length >= 16) {
            return runCatching { URLDecoder.decode(fromAuthToken, "UTF-8") }.getOrDefault(fromAuthToken)
        }

        if (!trimmed.contains(' ') && !trimmed.contains("http", ignoreCase = true) && trimmed.length in 20..260) {
            if (Regex("""^[A-Za-z0-9_\-.]+$""").matches(trimmed)) {
                return trimmed
            }
        }
        return null
    }

    fun openOAuthInBrowser(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OAUTH_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun httpGet(
        url: String,
        cookie: String = "",
        token: String = "",
        acceptJson: Boolean = true,
        ymHeaders: Boolean = false,
        referer: String = "$BOOKS_BASE/"
    ): String? {
        return try {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", Net.UA)
                .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                .header("Referer", referer)
            if (acceptJson) {
                rb.header("Accept", "application/json, text/plain, */*")
            }
            if (ymHeaders) {
                rb.header("X-Yandex-Music-Client", YM_CLIENT_HEADER)
            }
            if (referer.startsWith(YM_WEB_BASE)) {
                rb.header("X-Retpath-Y", "$YM_WEB_BASE/")
                rb.header("X-Requested-With", "XMLHttpRequest")
            }
            if (cookie.isNotBlank()) {
                rb.header("Cookie", cookie)
            }
            if (token.isNotBlank()) {
                rb.header("Authorization", "OAuth $token")
            }
            ybHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatCover(raw: String?): String? {
        val c = raw?.trim().orEmpty()
        if (c.isBlank()) return null
        val sized = c.replace("%%", "600x600")
        return when {
            sized.startsWith("http://") || sized.startsWith("https://") -> sized
            sized.startsWith("//") -> "https:$sized"
            sized.startsWith("/") -> "$BOOKS_BASE$sized"
            else -> "https://$sized"
        }
    }

    suspend fun resolveBookFromLink(rawInput: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        val link = normalizeBookLink(rawInput) ?: return@withContext null
        extractBookIdFromLink(link)?.let { id ->
            return@withContext id to canonicalBookUrl(id)
        }
        val finalUrl = try {
            ybHttp.newCall(
                Request.Builder()
                    .url(link)
                    .header("User-Agent", Net.UA)
                    .build()
            ).execute().use { resp -> resp.request.url.toString() }
        } catch (_: Exception) {
            link
        }
        val id = extractBookIdFromLink(finalUrl) ?: return@withContext null
        id to canonicalBookUrl(id)
    }

    suspend fun verifySession(cookie: String, token: String): Result<YandexBooksAccount> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (cookie.isBlank() && token.isBlank()) {
                    throw IllegalArgumentException("Не получены данные авторизации")
                }

                // 1. Try OAuth account/status first when OAuth token is present (most reliable)
                if (token.isNotBlank()) {
                    val stBody = httpGet("$YM_API_BASE/account/status", token = token, acceptJson = true, ymHeaders = true)
                    if (!stBody.isNullOrBlank()) {
                        val res = JSONObject(stBody).optJSONObject("result")
                        val acc = res?.optJSONObject("account")
                        val uid = acc?.optLong("uid", 0L) ?: 0L
                        if (uid > 0L) {
                            val login = acc?.optString("login", "").orEmpty()
                            val fullName = acc?.optString("fullName", "").orEmpty()
                                .ifBlank { acc?.optString("displayName", "").orEmpty() }
                                .ifBlank { login }
                            val hasPlus = res?.optJSONObject("plus")?.optBoolean("hasPlus", false) == true
                            return@runCatching YandexBooksAccount(
                                uid = uid,
                                login = login,
                                displayName = fullName,
                                hasPlus = hasPlus
                            )
                        }
                    }
                }

                // 2. Try Яндекс Книги / Bookmate user profile endpoint
                val meEndpoints = listOf(
                    "$BOOKS_BASE/api/v5/users/me",
                    "$BOOKMATE_API/api/v5/users/me"
                )
                for (ep in meEndpoints) {
                    val body = httpGet(ep, cookie = cookie, token = token, acceptJson = true)
                    if (!body.isNullOrBlank() && body.trimStart().startsWith("{")) {
                        val root = runCatching { JSONObject(body) }.getOrNull()
                        val uObj = root?.optJSONObject("user") ?: root?.optJSONObject("result") ?: root
                        val name = uObj?.optString("name", "").orEmpty()
                            .ifBlank { uObj?.optString("login", "").orEmpty() }
                        val login = uObj?.optString("login", "").orEmpty().ifBlank { name }
                        val uid = uObj?.optLong("uid", 0L)?.takeIf { it > 0L }
                            ?: uObj?.optLong("id", 0L) ?: 0L
                        val sub = uObj?.optBoolean("has_subscription", false) == true ||
                            uObj?.optBoolean("plus_active", false) == true ||
                            uObj?.optJSONObject("subscription")?.optBoolean("active", false) == true
                        if (login.isNotBlank() || uid > 0L) {
                            return@runCatching YandexBooksAccount(
                                uid = uid,
                                login = login,
                                displayName = name.ifBlank { login },
                                hasPlus = sub
                            )
                        }
                    }
                }

                // 3. Parse __NEXT_DATA__ or Yandex Music auth handler with session cookies
                if (cookie.isNotBlank()) {
                    val authJson = httpGet(
                        "$YM_WEB_BASE/handlers/auth.jsx?lang=ru",
                        cookie = cookie,
                        acceptJson = true,
                        referer = "$YM_WEB_BASE/"
                    )
                    if (!authJson.isNullOrBlank() && authJson.trimStart().startsWith("{")) {
                        val root = runCatching { JSONObject(authJson) }.getOrNull()
                        val uid = root?.optLong("uid", 0L) ?: 0L
                        val login = root?.optString("login", "").orEmpty()
                        if (uid > 0L || login.isNotBlank()) {
                            val name = root?.optString("name", "").orEmpty().ifBlank { login }
                            val plus = root?.optBoolean("hasPlus", false) == true ||
                                root?.optJSONObject("plus")?.optBoolean("hasPlus", false) == true
                            return@runCatching YandexBooksAccount(
                                uid = uid,
                                login = login.ifBlank { name },
                                displayName = name.ifBlank { login },
                                hasPlus = plus
                            )
                        }
                    }

                    val html = httpGet(BOOKS_HOME_URL, cookie = cookie, acceptJson = false)
                    if (!html.isNullOrBlank()) {
                        val doc = Jsoup.parse(html, BOOKS_HOME_URL)
                        val nextData = doc.selectFirst("script#__NEXT_DATA__")?.data().orEmpty()
                        if (nextData.isNotBlank()) {
                            val loginMatch = Regex(""""login"\s*:\s*"([^"]{2,64})"""").find(nextData)?.groupValues?.get(1)
                            val nameMatch = Regex(""""displayName"\s*:\s*"([^"]{2,80})"""").find(nextData)?.groupValues?.get(1)
                            val uidMatch = Regex(""""uid"\s*:\s*(\d{4,20})""").find(nextData)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                            val hasPlus = nextData.contains(""""hasPlus":true""") || nextData.contains(""""isPlus":true""")
                            if (!loginMatch.isNullOrBlank() || !nameMatch.isNullOrBlank() || uidMatch > 0L) {
                                val resolvedLogin = decodeUnicodeEscapes(nameMatch ?: loginMatch ?: "Яндекс")
                                return@runCatching YandexBooksAccount(
                                    uid = uidMatch,
                                    login = decodeUnicodeEscapes(loginMatch ?: resolvedLogin),
                                    displayName = resolvedLogin,
                                    hasPlus = hasPlus
                                )
                            }
                        }
                        if ("Session_id=" in cookie || "yandex_login=" in cookie) {
                            val yLogin = Regex("""yandex_login=([^;]+)""").find(cookie)?.groupValues?.get(1)?.trim().orEmpty()
                            return@runCatching YandexBooksAccount(
                                uid = 1L,
                                login = yLogin.ifBlank { "Аккаунт Яндекса" },
                                displayName = yLogin.ifBlank { "Аккаунт Яндекса" },
                                hasPlus = true
                            )
                        }
                    }
                }

                throw IllegalStateException("Не удалось подтвердить вход в Яндекс Книги — попробуйте войти заново")
            }
        }

    private fun parsePersonNames(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        val names = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val rawName = when (item) {
                is JSONObject -> item.optString("name", "").ifBlank { item.optString("title", "") }
                is String -> item
                else -> ""
            }
            val clean = cleanDisplayText(rawName)
            if (clean.isNotBlank() && clean !in names) names.add(clean)
        }
        return names.take(3).joinToString(", ")
    }

    private fun parseBookmateJsonItem(obj: JSONObject): Book? {
        val uuid = obj.optString("uuid", "").ifBlank { obj.optString("id", "") }
        if (uuid.isBlank()) return null
        val title = cleanDisplayText(obj.optString("title", ""))
        if (title.isBlank()) return null
        val author = parsePersonNames(obj.optJSONArray("authors"))
            .ifBlank { parsePersonNames(obj.optJSONArray("artists")) }
        val reader = parsePersonNames(obj.optJSONArray("narrators"))
            .ifBlank { parsePersonNames(obj.optJSONArray("readers")) }
        val coverObj = obj.optJSONObject("cover")
        val rawCover = coverObj?.optString("large", "").orEmpty()
            .ifBlank { coverObj?.optString("url", "").orEmpty() }
            .ifBlank { obj.optString("cover_url", "") }
            .ifBlank { obj.optString("coverUri", "") }
        val cover = formatCover(rawCover)
        val durSec = obj.optLong("duration", 0L).takeIf { it > 0L }
            ?: (obj.optLong("duration_ms", 0L) / 1000L)
        val durStr = if (durSec > 0L) fmtHoursShort(durSec * 1000L) else ""
        val desc = cleanDisplayText(obj.optString("annotation", "").ifBlank { obj.optString("description", "") })

        return Book(
            title = title,
            url = canonicalBookUrl(uuid),
            cover = cover,
            site = SITE_NAME,
            author = author,
            reader = reader,
            dur = durStr,
            snippet = desc.take(240),
            score = 220,
            isFragment = false
        )
    }

    private fun extractBooksFromNextData(html: String): List<Book> {
        val out = ArrayList<Book>()
        val doc = Jsoup.parse(html, BOOKS_BASE)
        val scriptData = doc.selectFirst("script#__NEXT_DATA__")?.data().orEmpty()
        if (scriptData.isNotBlank()) {
            fun walkJson(node: Any?, depth: Int) {
                if (node == null || depth > 12 || out.size >= 30) return
                when (node) {
                    is JSONObject -> {
                        val uuid = node.optString("uuid", "")
                        val title = node.optString("title", "")
                        val type = node.optString("type", "").lowercase()
                        val hasAudioFlag = node.optBoolean("is_audiobook", false) ||
                            node.optBoolean("has_audio", false) ||
                            node.has("narrators") ||
                            type.contains("audiobook")
                        if (uuid.length >= 6 && title.length >= 2 && (hasAudioFlag || node.has("authors"))) {
                            parseBookmateJsonItem(node)?.let { b ->
                                if (out.none { it.url == b.url }) out.add(b)
                            }
                        }
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            walkJson(node.opt(k), depth + 1)
                        }
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            walkJson(node.opt(i), depth + 1)
                        }
                    }
                }
            }
            runCatching { walkJson(JSONObject(scriptData), 0) }
        }

        for (a in doc.select("a[href*=/audiobooks/]")) {
            val href = a.absUrl("href").substringBefore('?').substringBefore('#')
            val id = extractBookIdFromLink(href) ?: continue
            val rawTitle = a.attr("aria-label").ifBlank { a.text() }
            val cleanT = cleanDisplayText(rawTitle)
            if (!isHumanReadableTitle(cleanT)) continue
            val img = a.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") }
            val canon = canonicalBookUrl(id)
            if (out.none { it.url == canon }) {
                out.add(
                    Book(
                        title = cleanT,
                        url = canon,
                        cover = img,
                        site = SITE_NAME,
                        score = 180,
                        isFragment = false
                    )
                )
            }
        }
        return out
    }

    suspend fun searchAudiobooks(query: String, cookie: String = "", token: String = ""): List<Book> =
        withContext(Dispatchers.IO) {
            val cleanQ = query.trim()
            if (cleanQ.isBlank()) return@withContext emptyList()
            val encoded = URLEncoder.encode(cleanQ, "UTF-8")
            val found = LinkedHashMap<String, Book>()

            // 1. Direct Яндекс Книги / Bookmate API search
            val apiUrls = listOf(
                "$BOOKS_BASE/api/v5/audiobooks/search?query=$encoded&per_page=25",
                "$BOOKMATE_API/api/v5/audiobooks/search?query=$encoded&per_page=25"
            )
            for (u in apiUrls) {
                val body = httpGet(u, cookie = cookie, token = token, acceptJson = true) ?: continue
                if (!body.trimStart().startsWith("{")) continue
                runCatching {
                    val root = JSONObject(body)
                    val arr = root.optJSONArray("audiobooks")
                        ?: root.optJSONArray("objects")
                        ?: root.optJSONArray("results")
                        ?: return@runCatching
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val b = parseBookmateJsonItem(obj) ?: continue
                        found.putIfAbsent(b.url, b)
                    }
                }
                if (found.isNotEmpty()) break
            }

            // 2. HTML + __NEXT_DATA__ search on books.yandex.ru/search?q=...
            if (found.size < 5) {
                val html = httpGet("$BOOKS_BASE/search?q=$encoded", cookie = cookie, token = token, acceptJson = false)
                if (!html.isNullOrBlank()) {
                    for (b in extractBooksFromNextData(html)) {
                        found.putIfAbsent(b.url, b)
                    }
                }
            }

            // 3. Yandex unified audiobook catalog search (strictly audiobooks/podcasts)
            if (found.size < 6) {
                val ymSearch = httpGet(
                    "$YM_API_BASE/search?text=$encoded&type=album&page=0&nocorrect=false",
                    token = token,
                    acceptJson = true,
                    ymHeaders = true
                )
                if (!ymSearch.isNullOrBlank()) {
                    runCatching {
                        val albums = JSONObject(ymSearch)
                            .optJSONObject("result")
                            ?.optJSONObject("albums")
                            ?.optJSONArray("results") ?: return@runCatching
                        for (i in 0 until albums.length()) {
                            val obj = albums.optJSONObject(i) ?: continue
                            val metaType = obj.optString("metaType", "").lowercase()
                            val genre = obj.optString("genre", "").lowercase()
                            if (metaType != "audiobook" && genre !in setOf("audiobooks", "audiobook", "fairytales", "podcasts")) {
                                continue
                            }
                            val id = obj.optString("id", "").ifBlank {
                                obj.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
                            }
                            if (id.isBlank()) continue
                            val title = cleanDisplayText(obj.optString("title", ""))
                            if (title.isBlank()) continue
                            val author = parsePersonNames(obj.optJSONArray("artists"))
                            val cover = formatCover(obj.optString("coverUri", "").ifBlank { obj.optString("ogImage", "") })
                            val tc = obj.optInt("trackCount", 0)
                            val bookUrl = canonicalBookUrl("ym_$id")
                            found.putIfAbsent(
                                bookUrl,
                                Book(
                                    title = title,
                                    url = bookUrl,
                                    cover = cover,
                                    site = SITE_NAME,
                                    author = author,
                                    dur = if (tc > 0) "$tc гл." else "",
                                    snippet = cleanDisplayText(obj.optString("shortDescription", "")).take(220),
                                    score = 200,
                                    isFragment = false
                                )
                            )
                        }
                    }
                }
            }

            found.values.toList().take(25)
        }

    suspend fun fetchMyShelfBooks(cookie: String, token: String): List<Book> =
        withContext(Dispatchers.IO) {
            if (cookie.isBlank() && token.isBlank()) return@withContext emptyList()
            val found = LinkedHashMap<String, Book>()

            val endpoints = listOf(
                "$BOOKS_BASE/api/v5/users/me/audiobooks?per_page=40",
                "$BOOKMATE_API/api/v5/users/me/audiobooks?per_page=40",
                "$BOOKS_BASE/api/v5/users/me/library?per_page=40"
            )
            for (ep in endpoints) {
                val body = httpGet(ep, cookie = cookie, token = token, acceptJson = true) ?: continue
                if (!body.trimStart().startsWith("{")) continue
                runCatching {
                    val root = JSONObject(body)
                    val arr = root.optJSONArray("audiobooks")
                        ?: root.optJSONArray("books")
                        ?: root.optJSONArray("objects")
                        ?: return@runCatching
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val bookObj = item.optJSONObject("audiobook")
                            ?: item.optJSONObject("book")
                            ?: item
                        val b = parseBookmateJsonItem(bookObj) ?: continue
                        found.putIfAbsent(b.url, b)
                    }
                }
                if (found.isNotEmpty()) break
            }

            if (found.isEmpty() && cookie.isNotBlank()) {
                val myHtml = httpGet("$BOOKS_BASE/my", cookie = cookie, token = token, acceptJson = false)
                if (!myHtml.isNullOrBlank()) {
                    for (b in extractBooksFromNextData(myHtml)) {
                        found.putIfAbsent(b.url, b)
                    }
                }
            }

            found.values.toList()
        }

    suspend fun fetchBookDetail(
        bookUrlOrId: String,
        cookie: String = "",
        token: String = ""
    ): YandexBookDetail? = withContext(Dispatchers.IO) {
        val rawId = when {
            bookUrlOrId.startsWith("http", ignoreCase = true) ->
                extractBookIdFromLink(bookUrlOrId) ?: resolveBookFromLink(bookUrlOrId)?.first
            else -> bookUrlOrId.trim()
        } ?: return@withContext null

        // Case A: Numeric Yandex audio album ID (ym_<id>)
        if (rawId.startsWith("ym_") || rawId.all { it.isDigit() }) {
            val numericId = rawId.removePrefix("ym_")
            val apiBody = httpGet("$YM_API_BASE/albums/$numericId/with-tracks", token = token, acceptJson = true, ymHeaders = true)
                ?: httpGet("$YM_WEB_BASE/handlers/album.jsx?album=$numericId&lang=ru", cookie = cookie, acceptJson = true, referer = "$YM_WEB_BASE/")
                ?: return@withContext null
            val root = runCatching { JSONObject(apiBody) }.getOrNull() ?: return@withContext null
            val albumObj = root.optJSONObject("result") ?: root
            val rawTitle = cleanDisplayText(albumObj.optString("title", "")).ifBlank { "Аудиокнига #$numericId" }
            val artistsStr = parsePersonNames(albumObj.optJSONArray("artists"))
            val (splitTitle, splitAuthor) = splitAuthorAndTitle(rawTitle, artistsStr)
            val title = rawTitle
            val author = splitAuthor.ifBlank { artistsStr }
            val reader = if (splitAuthor.isNotBlank() && artistsStr.isNotBlank() && !artistsStr.equals(splitAuthor, true)) artistsStr else ""
            val cover = formatCover(albumObj.optString("coverUri", "").ifBlank { albumObj.optString("ogImage", "") })
            val desc = cleanDisplayText(albumObj.optString("description", "").ifBlank { albumObj.optString("shortDescription", "") }).take(520)

            val chapters = ArrayList<Pair<String, String>>()
            var totalDurMs = 0L
            val volumes = albumObj.optJSONArray("volumes")
            if (volumes != null) {
                var idx = 0
                for (v in 0 until volumes.length()) {
                    val vol = volumes.optJSONArray(v) ?: continue
                    for (t in 0 until vol.length()) {
                        val tr = vol.optJSONObject(t) ?: continue
                        val tid = tr.optString("id", "").ifBlank { tr.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty() }
                        if (tid.isBlank()) continue
                        idx++
                        val tTitle = cleanDisplayText(tr.optString("title", "")).ifBlank { "Глава $idx" }
                        val dMs = tr.optLong("durationMs", 0L)
                        totalDurMs += dMs.coerceAtLeast(0L)
                        val lbl = if (dMs > 0L) "$tTitle · ${fmt(dMs)}" else tTitle
                        chapters.add(lbl to "$TRACK_SCHEME://ym/$tid")
                    }
                }
            }
            val durText = if (totalDurMs > 0L) fmtHoursShort(totalDurMs) else ""
            val canon = canonicalBookUrl("ym_$numericId")
            val b = Book(title = title, url = canon, cover = cover, site = SITE_NAME, author = author, reader = reader, dur = durText, snippet = desc.take(240))
            val m = Meta(title = splitTitle.ifBlank { title }, author = author, reader = reader, dur = durText, desc = desc, cover = cover.orEmpty())

            // CRITICAL: Pre-flight verify that track #0 ACTUALLY resolves into a playable audio stream!
            val playableChapters = if (chapters.isNotEmpty() && (token.isNotBlank() || cookie.isNotBlank())) {
                val firstTrackUri = chapters.first().second
                val (bUuid, firstTid) = parseTrackUri(firstTrackUri)
                val resolvedFirst = resolveTrackStreamUrlBlocking(bUuid, firstTid, cookie, token)
                if (!resolvedFirst.isNullOrBlank() && verifyAudioUrlBlocking(resolvedFirst, cookie, token)) {
                    chapters
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }

            return@withContext YandexBookDetail(
                bookId = "ym_$numericId",
                book = b,
                meta = m,
                chapters = playableChapters,
                trackCount = chapters.size,
                authRequired = playableChapters.isEmpty()
            )
        }

        // Case B: Яндекс Книги / Bookmate UUID
        var title = ""
        var author = ""
        var reader = ""
        var cover: String? = null
        var desc = ""
        var durText = ""
        var drmProtected = false
        val chapters = ArrayList<Pair<String, String>>()

        val metaUrls = listOf(
            "$BOOKS_BASE/api/v5/audiobooks/$rawId",
            "$BOOKMATE_API/api/v5/audiobooks/$rawId"
        )
        for (mu in metaUrls) {
            val body = httpGet(mu, cookie = cookie, token = token, acceptJson = true) ?: continue
            if (!body.trimStart().startsWith("{")) continue
            runCatching {
                val root = JSONObject(body)
                val obj = root.optJSONObject("audiobook") ?: root.optJSONObject("book") ?: root
                title = cleanDisplayText(obj.optString("title", ""))
                author = parsePersonNames(obj.optJSONArray("authors"))
                reader = parsePersonNames(obj.optJSONArray("narrators"))
                val covObj = obj.optJSONObject("cover")
                cover = formatCover(
                    covObj?.optString("large", "").orEmpty()
                        .ifBlank { covObj?.optString("url", "").orEmpty() }
                        .ifBlank { obj.optString("cover_url", "") }
                )
                desc = cleanDisplayText(obj.optString("annotation", "").ifBlank { obj.optString("description", "") }).take(520)
                val durSec = obj.optLong("duration", 0L)
                if (durSec > 0L) durText = fmtHoursShort(durSec * 1000L)
                drmProtected = obj.optBoolean("drm", false) || obj.optBoolean("is_drm", false)
            }
            if (title.isNotBlank()) break
        }

        val plUrls = listOf(
            "$BOOKS_BASE/api/v5/audiobooks/$rawId/playlists.json",
            "$BOOKMATE_API/api/v5/audiobooks/$rawId/playlists.json",
            "$BOOKS_BASE/api/v5/audiobooks/$rawId/tracks"
        )
        for (pu in plUrls) {
            val body = httpGet(pu, cookie = cookie, token = token, acceptJson = true) ?: continue
            if (!body.trimStart().startsWith("{") && !body.trimStart().startsWith("[")) continue
            runCatching {
                val arr = if (body.trimStart().startsWith("[")) {
                    JSONArray(body)
                } else {
                    val root = JSONObject(body)
                    root.optJSONArray("tracks")
                        ?: root.optJSONArray("playlist")
                        ?: root.optJSONArray("items")
                        ?: return@runCatching
                }
                for (i in 0 until arr.length()) {
                    val tr = arr.optJSONObject(i) ?: continue
                    val tid = tr.optString("uuid", "").ifBlank { tr.optString("id", "") }
                    val directStream = listOf(
                        tr.optString("url", ""),
                        tr.optString("stream_url", ""),
                        tr.optString("mp3", ""),
                        tr.optString("m4a", ""),
                        tr.optString("hls", ""),
                        tr.optJSONObject("offline")?.optString("url", "").orEmpty(),
                        tr.optJSONObject("online")?.optString("url", "").orEmpty()
                    ).firstOrNull { it.startsWith("http") && !it.endsWith(".mpd", ignoreCase = true) }.orEmpty()

                    if (tid.isBlank() && directStream.isBlank()) continue
                    val chTitle = cleanDisplayText(tr.optString("title", "").ifBlank { tr.optString("name", "") })
                        .ifBlank { "Глава ${i + 1}" }
                    val dSec = tr.optLong("duration", 0L)
                    val label = if (dSec > 0L) "$chTitle · ${fmt(dSec * 1000L)}" else chTitle
                    val targetUri = if (directStream.isNotBlank()) directStream else "$TRACK_SCHEME://$rawId/$tid"
                    chapters.add(label to targetUri)
                }
            }
            if (chapters.isNotEmpty()) break
        }

        if (title.isBlank() || chapters.isEmpty()) {
            val pageUrl = canonicalBookUrl(rawId)
            val html = httpGet(pageUrl, cookie = cookie, token = token, acceptJson = false)
            if (!html.isNullOrBlank()) {
                val doc = Jsoup.parse(html, pageUrl)
                if (title.isBlank()) {
                    title = cleanDisplayText(
                        doc.selectFirst("h1")?.text()
                            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")
                            ?: ""
                    )
                }
                if (cover.isNullOrBlank()) {
                    cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { it.startsWith("http") }
                }
                if (desc.isBlank()) {
                    desc = cleanDisplayText(
                        doc.selectFirst("meta[property=og:description]")?.attr("content")
                            ?: doc.selectFirst("meta[name=description]")?.attr("content")
                            ?: ""
                    ).take(520)
                }
                val nextData = doc.selectFirst("script#__NEXT_DATA__")?.data().orEmpty()
                if (nextData.isNotBlank()) {
                    if (author.isBlank()) {
                        Regex(""""authors"\s*:\s*\[\s*\{[^}]*"name"\s*:\s*"([^"]+)"""").find(nextData)?.groupValues?.get(1)?.let {
                            author = cleanDisplayText(it)
                        }
                    }
                    if (reader.isBlank()) {
                        Regex(""""narrators"\s*:\s*\[\s*\{[^}]*"name"\s*:\s*"([^"]+)"""").find(nextData)?.groupValues?.get(1)?.let {
                            reader = cleanDisplayText(it)
                        }
                    }
                    if (chapters.isEmpty()) {
                        val audioRx = Regex("""https?://[^"'\s\\]+\.(?:mp3|m4a|m4b|m3u8)(?:\?[^"'\s\\]*)?""", RegexOption.IGNORE_CASE)
                        var idx = 0
                        for (m in audioRx.findAll(nextData.replace("\\/", "/"))) {
                            val u = m.value
                            if (isLikelyUiOrAdAudio(u)) continue
                            if (chapters.none { it.second == u }) {
                                idx++
                                chapters.add("Глава $idx" to u)
                            }
                        }
                    }
                }
            }
        }

        if (title.isBlank()) return@withContext null

        // Pre-flight verify chapter #0 before handing chapters to ExoPlayer!
        val verifiedChapters = if (chapters.isNotEmpty()) {
            val firstTarget = chapters.first().second
            val resolvedUrl = if (isYandexBookTrackUri(firstTarget)) {
                val (bUuid, tId) = parseTrackUri(firstTarget)
                resolveTrackStreamUrlBlocking(bUuid, tId, cookie, token)
            } else {
                firstTarget
            }
            if (!resolvedUrl.isNullOrBlank() && verifyAudioUrlBlocking(resolvedUrl, cookie, token)) {
                chapters
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val canon = canonicalBookUrl(rawId)
        val book = Book(
            title = title,
            url = canon,
            cover = cover,
            site = SITE_NAME,
            author = author,
            reader = reader,
            dur = durText,
            snippet = desc.take(240),
            isFragment = false
        )
        val meta = Meta(
            title = title,
            author = author,
            reader = reader,
            dur = durText,
            desc = desc,
            cover = cover.orEmpty(),
            isFragment = false
        )
        YandexBookDetail(
            bookId = rawId,
            book = book,
            meta = meta,
            chapters = verifiedChapters,
            trackCount = chapters.size,
            authRequired = verifiedChapters.isEmpty(),
            drmProtected = drmProtected || (chapters.isNotEmpty() && verifiedChapters.isEmpty())
        )
    }

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun signStorageInfo(hostStr: String, pathStr: String, tsStr: String, sStr: String, codec: String): String? {
        if (hostStr.isBlank() || pathStr.isBlank() || tsStr.isBlank() || sStr.isBlank()) return null
        val normalizedPath = if (pathStr.startsWith("/")) pathStr else "/$pathStr"
        val sign = md5Hex(YM_SIGN_SALT + normalizedPath.removePrefix("/") + sStr)
        val codecPath = if (codec == "aac") "aac" else "mp3"
        return "https://$hostStr/get-$codecPath/$sign/$tsStr$normalizedPath"
    }

    /**
     * Quick HTTP Range probe to verify that a resolved URL actually returns playable audio/HLS and not 401/403/HTML.
     */
    fun verifyAudioUrlBlocking(url: String, cookie: String = "", token: String = ""): Boolean {
        return verifyPlayableAudioStreamBlocking(
            url = url,
            referer = "$BOOKS_BASE/",
            cookie = cookie,
            authHeader = if (token.isNotBlank()) "OAuth $token" else ""
        )
    }

    /**
     * Synchronously resolves a playable stream URL for a ybtrack:// URI using OAuth token OR WebView session cookies.
     */
    fun resolveTrackStreamUrlBlocking(
        bookUuid: String,
        trackId: String,
        cookie: String,
        token: String
    ): String? {
        if (trackId.isBlank()) return null

        // Case 1: Backed by Yandex audio track ID (ybtrack://ym/<trackId>)
        if (bookUuid == "ym") {
            val cleanId = trackId.substringBefore(':').trim()

            // 1a. OAuth API path (when OAuth token is available)
            if (token.isNotBlank()) {
                val infoBody = httpGet("$YM_API_BASE/tracks/$cleanId/download-info", token = token, acceptJson = true, ymHeaders = true)
                if (!infoBody.isNullOrBlank()) {
                    val candidates = ArrayList<Triple<String, String, Int>>()
                    runCatching {
                        val arr = JSONObject(infoBody).optJSONArray("result") ?: return@runCatching
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val dlUrl = o.optString("downloadInfoUrl", "").trim()
                            if (dlUrl.isBlank()) continue
                            val codec = o.optString("codec", "mp3").lowercase()
                            val bitrate = o.optInt("bitrateInKbps", 0)
                            candidates.add(Triple(dlUrl, codec, bitrate))
                        }
                    }
                    val chosen = candidates.sortedWith(
                        compareByDescending<Triple<String, String, Int>> { it.second == "mp3" }
                            .thenByDescending { it.third }
                    ).firstOrNull()
                    if (chosen != null) {
                        val xml = httpGet(chosen.first, token = token, acceptJson = false, ymHeaders = true)
                        if (!xml.isNullOrBlank()) {
                            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                            signStorageInfo(
                                hostStr = doc.selectFirst("host")?.text()?.trim().orEmpty(),
                                pathStr = doc.selectFirst("path")?.text()?.trim().orEmpty(),
                                tsStr = doc.selectFirst("ts")?.text()?.trim().orEmpty(),
                                sStr = doc.selectFirst("s")?.text()?.trim().orEmpty(),
                                codec = chosen.second
                            )?.let { return it }
                        }
                    }
                }
            }

            // 1b. Web Cookie path (works when user logged in via WebView Passport without separate OAuth token!)
            if (cookie.isNotBlank()) {
                val dlMeta = httpGet(
                    "$YM_WEB_BASE/api/v2.1/handlers/track/$cleanId/web-album_track-track-track-main/download/m?hq=0",
                    cookie = cookie,
                    acceptJson = true,
                    referer = "$YM_WEB_BASE/"
                )
                if (!dlMeta.isNullOrBlank() && dlMeta.trimStart().startsWith("{")) {
                    val root = runCatching { JSONObject(dlMeta) }.getOrNull()
                    val srcRaw = root?.optString("src", "").orEmpty()
                    val codec = root?.optString("codec", "mp3").orEmpty().lowercase()
                    if (srcRaw.isNotBlank()) {
                        val srcUrl = when {
                            srcRaw.startsWith("http") -> srcRaw
                            srcRaw.startsWith("//") -> "https:$srcRaw"
                            else -> "https://$srcRaw"
                        }
                        val sep = if ('?' in srcUrl) "&" else "?"
                        val infoResp = httpGet("${srcUrl}${sep}format=json", cookie = cookie, acceptJson = true, referer = "$YM_WEB_BASE/")
                        if (!infoResp.isNullOrBlank()) {
                            if (infoResp.trimStart().startsWith("{")) {
                                val j = runCatching { JSONObject(infoResp) }.getOrNull()
                                signStorageInfo(
                                    hostStr = j?.optString("host", "").orEmpty(),
                                    pathStr = j?.optString("path", "").orEmpty(),
                                    tsStr = j?.optString("ts", "").orEmpty(),
                                    sStr = j?.optString("s", "").orEmpty(),
                                    codec = codec
                                )?.let { return it }
                            } else {
                                val doc = Jsoup.parse(infoResp, "", Parser.xmlParser())
                                signStorageInfo(
                                    hostStr = doc.selectFirst("host")?.text()?.trim().orEmpty(),
                                    pathStr = doc.selectFirst("path")?.text()?.trim().orEmpty(),
                                    tsStr = doc.selectFirst("ts")?.text()?.trim().orEmpty(),
                                    sStr = doc.selectFirst("s")?.text()?.trim().orEmpty(),
                                    codec = codec
                                )?.let { return it }
                            }
                        }
                    }
                }
            }
            return null
        }

        // Case 2: Яндекс Книги / Bookmate track stream endpoint
        val streamEndpoints = listOf(
            "$BOOKS_BASE/api/v5/audiobooks/$bookUuid/tracks/$trackId/stream",
            "$BOOKMATE_API/api/v5/audiobooks/$bookUuid/tracks/$trackId/stream",
            "$BOOKS_BASE/api/v5/audiobooks/$bookUuid/playlists.json"
        )
        for (ep in streamEndpoints) {
            val body = httpGet(ep, cookie = cookie, token = token, acceptJson = true) ?: continue
            val direct = Regex("""https?://[^"'\s\\]+\.(?:mp3|m4a|m4b|m3u8)(?:\?[^"'\s\\]*)?""", RegexOption.IGNORE_CASE)
                .find(body.replace("\\/", "/"))?.value
            if (!direct.isNullOrBlank()) return direct
        }
        return null
    }
}
