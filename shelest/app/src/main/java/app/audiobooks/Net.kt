package app.audiobooks

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class SearchMode(val label: String) {
    ALL("Всё"),
    CYCLE("Циклы"),
    BOOK("Книги"),
    PERSON("Авторы / Чтецы"),
    GENRE("Жанры")
}

data class GenreFilter(
    val mainGenre: String = "",
    val subgenres: Set<String> = emptySet(),
    val extraKeywords: String = "",
    val formatFilter: Int = 0,     // 0=Любые, 1=Только циклы, 2=Одиночные
    val durationFilter: Int = 0,   // 0=Любая, 1=До 5 ч, 2=5–15 ч, 3=Более 15 ч
    val fullOnly: Boolean = true
) {
    fun hasQuery(): Boolean =
        mainGenre.isNotBlank() || subgenres.isNotEmpty() || extraKeywords.isNotBlank()

    fun summaryTitle(): String {
        val parts = mutableListOf<String>()
        if (mainGenre.isNotBlank()) parts.add(mainGenre)
        if (subgenres.isNotEmpty()) parts.add(subgenres.take(2).joinToString(", "))
        if (extraKeywords.isNotBlank()) parts.add(extraKeywords.trim())
        return parts.joinToString(" · ").ifBlank { "Подбор по жанрам" }
    }
}

data class Book(
    val title: String,
    val url: String,
    val cover: String?,
    val site: String,
    val author: String = "",
    val reader: String = "",
    val series: String = "",
    val seriesNum: String = "",
    val seriesUrl: String = "",
    val dur: String = "",
    val snippet: String = "",
    val score: Int = 0,
    val isFragment: Boolean = false
)

data class SiteSearchOutcome(
    val relevant: List<Book>,
    val filteredOut: Int = 0,
    /** Причина, по которой источник не ответил (null — сайт ответил, даже если ничего не нашёл). */
    val error: String? = null
)

data class Meta(
    val title: String = "",
    val author: String = "",
    val reader: String = "",
    val dur: String = "",
    val genre: String = "",
    val series: String = "",
    val seriesNum: String = "",
    val seriesUrl: String = "",
    val desc: String = "",
    val cover: String = "",
    val isFragment: Boolean = false
)

const val NO_REFERER_SENTINEL = "__NO_REFERER__"

data class AudioResult(
    val chapters: List<Pair<String, String>>,
    val isFragment: Boolean = false,
    val note: String = "",
    val workingReferer: String = "",
    val streamCookie: String = ""
)

object Net {
    const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Mobile Safari/537.36"

    fun realChromeUa(ctx: Context): String {
        val sys = runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrNull().orEmpty()
        if (sys.isBlank()) return UA
        return sys.replace("; wv)", ")").replace(" Version/4.0", "").trim()
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val searchLimiter = Semaphore(18)

    /** Последняя причина сбоя по хосту; очищается при успешном ответе. */
    val lastFail = ConcurrentHashMap<String, String>()

    private fun noteFail(url: String, reason: String) {
        host(url)?.lowercase()?.let { lastFail[it] = reason }
    }

    private fun noteOk(url: String) {
        host(url)?.lowercase()?.let { lastFail.remove(it) }
    }

    private fun failReasonForCode(code: Int): String = when (code) {
        429 -> "ограничил частоту запросов"
        401, 403 -> "закрыл доступ (HTTP $code)"
        404 -> "страница поиска не найдена"
        503 -> "временно недоступен (HTTP 503)"
        else -> "ошибка HTTP $code"
    }

    private val cache = object : LinkedHashMap<String, Pair<Long, String>>(100, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?) = size > 100
    }

    private val hostCookies = ConcurrentHashMap<String, String>()

    fun saveHostCookies(url: String, cookieHeader: String) {
        val h = host(url)?.lowercase() ?: return
        val clean = cookieHeader.trim()
        if (clean.isBlank()) return
        val merged = LinkedHashMap<String, String>()
        listOf(hostCookies[h].orEmpty(), clean).forEach { src ->
            src.split(';').forEach { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val k = part.substring(0, eq).trim()
                    val v = part.substring(eq + 1).trim()
                    if (k.isNotBlank()) merged[k] = v
                }
            }
        }
        if (merged.isNotEmpty()) {
            hostCookies[h] = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }

    fun cookiesForUrl(url: String): String {
        val h = host(url)?.lowercase() ?: return ""
        val fromMem = hostCookies[h].orEmpty()
        val fromWeb = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
        if (fromMem.isBlank()) return fromWeb
        if (fromWeb.isBlank()) return fromMem
        val merged = LinkedHashMap<String, String>()
        listOf(fromMem, fromWeb).forEach { src ->
            src.split(';').forEach { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val k = part.substring(0, eq).trim()
                    val v = part.substring(eq + 1).trim()
                    if (k.isNotBlank()) merged[k] = v
                }
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun absorbResponseCookies(url: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val pairs = setCookies.mapNotNull { sc ->
            sc.substringBefore(';').trim().takeIf { '=' in it }
        }
        if (pairs.isNotEmpty()) saveHostCookies(url, pairs.joinToString("; "))
    }

    fun clearCache() {
        synchronized(cache) { cache.clear() }
        hostCookies.clear()
    }

    fun get(url: String, fresh: Boolean = false, referer: String? = null): String? {
        if (!fresh) {
            synchronized(cache) { cache[url] }?.let {
                if (System.currentTimeMillis() - it.first < 300_000) return it.second
            }
        }
        for (attempt in 0..1) {
            try {
                val rb = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5")
                if (!referer.isNullOrBlank()) rb.header("Referer", referer)
                val ck = cookiesForUrl(url)
                if (ck.isNotBlank()) rb.header("Cookie", ck)
                http.newCall(rb.build()).execute().use { r ->
                    absorbResponseCookies(url, r.headers("Set-Cookie"))
                    if (r.isSuccessful) {
                        val body = r.body?.string()
                        if (body != null) {
                            synchronized(cache) { cache[url] = System.currentTimeMillis() to body }
                            noteOk(url)
                            return body
                        }
                    } else {
                        noteFail(url, failReasonForCode(r.code))
                        if (r.code < 500) return null
                    }
                }
            } catch (_: java.net.SocketTimeoutException) {
                noteFail(url, "не ответил вовремя")
                return null
            } catch (_: Exception) {
                noteFail(url, "нет соединения с сайтом")
            }
        }
        return null
    }

    fun postForm(url: String, params: Map<String, String>): String? {
        val cacheKey = "POST:$url:${params.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }}"
        synchronized(cache) { cache[cacheKey] }?.let {
            if (System.currentTimeMillis() - it.first < 300_000) return it.second
        }
        try {
            val fb = FormBody.Builder()
            params.forEach { (k, v) -> fb.add(k, v) }
            http.newCall(
                Request.Builder()
                    .url(url)
                    .post(fb.build())
                    .header("User-Agent", UA)
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5")
                    .build()
            ).execute().use { r ->
                if (r.isSuccessful) {
                    val body = r.body?.string()
                    if (body != null) {
                        synchronized(cache) { cache[cacheKey] = System.currentTimeMillis() to body }
                        noteOk(url)
                        return body
                    }
                } else {
                    noteFail(url, failReasonForCode(r.code))
                }
            }
        } catch (_: java.net.SocketTimeoutException) {
            noteFail(url, "не ответил вовремя")
        } catch (_: Exception) {
            noteFail(url, "нет соединения с сайтом")
        }
        return null
    }
}

private val BAD_BOOK_URL_PARTS = listOf(
    "/tag", "/category", "/author", "/authors", "/page/", "/genre", "/genres",
    "/user", "/register", "/login", "/reader", "/readers", "/performer", "/chtets",
    "/series", "/serie", "/cycle", "/cikl", "/seriya", "/cat/", "/feed", "/comment",
    "/contacts", "/about", "/rules", "/faq", "/bookmark", "/favorites", "/profile",
    "/search", "/news", "/top", "/rating", "/collections", "/selection"
)

private val CYCLE_URL_HINTS = listOf("/series/", "/serie/", "/cycle/", "/cikl/", "/seriya/", "/s/", "series=", "cycle=")

private val AUDIO_EXT_RX = Regex("""\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?|$)""", RegexOption.IGNORE_CASE)
private val AUDIO_ABS_RX = Regex("""https?://[^"'\s<>\\]+\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?[^"'\s<>\\]*)?""", RegexOption.IGNORE_CASE)
private val AUDIO_REL_RX = Regex("""["']((?:https?:)?//[^"'\s<>\\]+\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?[^"'\s<>\\]*)?|/[^"'\s<>\\]+\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?[^"'\s<>\\]*)?)["']""", RegexOption.IGNORE_CASE)

private val FRAGMENT_TEXT_PHRASES = listOf(
    "ознакомительный фрагмент",
    "доступен только фрагмент",
    "только ознакомительный",
    "прослушать фрагмент",
    "слушать фрагмент",
    "фрагмент книги",
    "фрагмент аудиокниги",
    "полная версия на литрес",
    "слушать полностью на литрес",
    "купить полную версию",
    "купить аудиокнигу",
    "купить на литрес",
    "пробный фрагмент",
    "ознакомительный отрывок",
    "слушать отрывок",
    "только отрывок",
    "демо-версия",
    "демо версия",
    "ограничен правообладателем",
    "по требованию правообладателя",
    "удалена по требованию правообладателя",
    "доступ к полной версии закрыт",
    "доступ закрыт правообладателем",
    "книга доступна только по подписке"
)

private val FRAGMENT_URL_HINTS = listOf(
    "/fragment/", "/fragments/", "/preview/", "/previews/", "/sample/", "/samples/",
    "/demo/", "/trial/", "_fragment.", "_sample.", "_preview.", "litres.ru"
)

private val JUNK_AUDIO_HINTS = listOf(
    "click.mp3", "beep.mp3", "notify", "notification", "preroll", "midroll", "postroll",
    "/ads/", "/ad/", "banner", "jingle", "promo.", "/promo/", "teaser", "trailer", "anons",
    "silence.mp3", "blank.mp3", "intro_ad", "reklama", "adfox", "doubleclick",
    "googlesyndication", "an.yandex", "mytarget", "1xbet", "fonbet", "melbet", "casino"
)

private val RADIO_AUDIO_HINTS = listOf(
    "radio", "101.ru", "icecast", "shoutcast", "radiopotok", "radiorecord",
    "myradio", "onlineradio", "online-radio", "europaplus", "avtoradio",
    "retrofm", "dorognoe", "chanson", "shanson", "nashe.ru", "dfm.",
    "hitfm", "kissfm", "zaycev.fm", "radionomy", "zeno.fm", "tunein",
    "streamguys", "radiobells", "radiomap", "pcradio", "topradio",
    "onair", "efir", "livestream", "/live/", "/live.", "live.m3u8",
    "stream.mp3", "listen.mp3", "air.mp3", "fm.mp3", ".fm/", "fm."
)

private val RADIO_LABEL_RX = Regex(
    """(?:\bрадио\b|\bradio\b|\bfm\b|\bфм\b|прямой\s+эфир|онлайн[-\s]?радио|\bреклама\b)""",
    RegexOption.IGNORE_CASE
)

private val STREAM_PORT_RX = Regex(""":(?:800\d|808\d|8443|8888|900\d)(?:/|\z)""")

private fun baseDomain(u: String): String {
    val h = host(u)?.lowercase() ?: return ""
    val parts = h.split('.').filter { it.isNotBlank() }
    return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts.last()}" else h
}

private val SITE_SUFFIX_RX = Regex(
    """(?:\s*[-–—|•·]\s*(?:слушать(?:\s+(?:онлайн|полностью|полную\s+версию|бесплатно|аудиокнигу|книгу))?.*|аудиокнига\s+онлайн.*|аудиокниги.*|скачать.*|бесплатно.*|akniga.*|knigavuhe.*|baza-knig.*|izib\.?uk.*|audioknigi.*|audioboo.*|author\.today.*|uknig.*|biblus.*|knigoblud.*|slushkin.*|booksaudio.*|knigorai.*|miraudioknigi.*|zvukbook.*|lisbook.*|fantbox.*|online-knigi.*|audiobook-mp3.*|o-audiobook.*|libraudio.*|bibe\.ru.*))+$""",
    RegexOption.IGNORE_CASE
)
private val GENERIC_UI_TITLES = setOf(
    "слушать", "слушать онлайн", "подробнее", "скачать", "читать", "читать далее",
    "комментарии", "комментариев", "отзывы", "главная", "вход", "регистрация",
    "аудиокниги", "аудиокнига", "все книги", "новинки", "популярное", "каталог",
    "перейти", "открыть", "далее", "назад", "в избранное", "закладки", "поиск",
    "все серии", "все циклы", "циклы", "серии", "авторы", "чтецы",
    "vk id", "vkid", "вконтакте", "vk", "авторизация", "войти", "яндекс id", "yandex id", "паспорт"
)
private val COUNTER_WORD_RX = Regex(
    """^\s*\d[\d\s.,:/\-]*(?:комм\w*|просм\w*|глав\w*|част\w*|ч\.|мин\.?|сек\.?|мб|гб|кб|кбит|kbps|отзыв\w*|оцен\w*|лайк\w*)?\s*$""",
    RegexOption.IGNORE_CASE
)
private val NUMERIC_ONLY_RX = Regex("""^[\d\s.,:/#№\-–—()\[\]|+•·]+$""")
private val NO_RESULTS_PHRASES = listOf(
    "по вашему запросу ничего не найдено",
    "ничего не найдено",
    "книг не найдено",
    "поиск не дал результатов",
    "не найдено ни одной книги",
    "результатов поиска: 0",
    "найдено 0",
    "нет результатов",
    "совпадений не найдено",
    "по запросу ничего нет",
    "пустой результат",
    "ничего не нашлось",
    "к сожалению, ничего не найдено",
    "попробуйте изменить запрос",
    "0 результатов",
    "0 книг",
    "0 аудиокниг"
)
private val RU_STOP_WORDS = setOf(
    "и", "в", "во", "на", "по", "из", "с", "со", "к", "ко", "о", "об", "от", "до",
    "для", "за", "под", "над", "при", "про", "без", "не", "ни", "а", "но", "или",
    "аудиокнига", "аудиокниги", "книга", "книги", "цикл", "серия", "слушать", "онлайн", "бесплатно"
)

private fun host(u: String) = runCatching { URI(u).host?.removePrefix("www.") }.getOrNull()

fun decodeUnicodeEscapes(raw: String): String {
    if (!raw.contains("\\u")) return raw
    return Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) { m ->
        val code = m.groupValues[1].toIntOrNull(16)
        if (code != null) code.toChar().toString() else m.value
    }
}

fun cleanDisplayText(raw: String): String {
    if (raw.isBlank()) return ""
    val unescaped = decodeUnicodeEscapes(raw)
    val decoded = if ('&' in unescaped || '<' in unescaped) {
        runCatching { Jsoup.parse(unescaped).text() }.getOrDefault(unescaped)
    } else {
        unescaped
    }
    var out = decoded
        .replace('\u00A0', ' ')
        .replace(Regex("""\s+"""), " ")
        .replace(SITE_SUFFIX_RX, "")
        .replace(Regex("""^(?:аудиокнига|книга)\s*[:\-–—]\s*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""^(?:аудиокнига|книга)\s+(?=[«"'])""", RegexOption.IGNORE_CASE), "")
        .trim(' ', '-', '–', '—', '|', '•', '·')
        .trim()
    // Strip outer quotes ONLY when balanced on both ends (never turn `Автор. «Название»` into `Автор. «Название`)
    while (out.length >= 3 && ((out.startsWith('«') && out.endsWith('»')) || (out.startsWith('"') && out.endsWith('"')))) {
        out = out.substring(1, out.length - 1).trim()
    }
    return out
}

/**
 * Splits combined titles like `Константин Муравьёв. «Серый»` or `Сергей Лукьяненко — Черновик`
 * into (coreTitle, extractedAuthor).
 */
fun splitAuthorAndTitle(rawTitle: String, authorHint: String = ""): Pair<String, String> {
    val clean = cleanDisplayText(rawTitle)
    if (clean.isBlank()) return "" to cleanDisplayText(authorHint)

    // Case 1: Explicit quoted book title inside string: `Константин Муравьёв. «Серый»`
    val quotedMatch = Regex("""^(.*?)[\s.:,\-–—]+«([^»]{2,100})»(.*)$""").find(clean)
    if (quotedMatch != null) {
        val before = quotedMatch.groupValues[1].trim(' ', '.', ',', ':', '-', '–', '—')
        val inside = quotedMatch.groupValues[2].trim()
        val after = quotedMatch.groupValues[3].trim(' ', '.', ',', ':', '-', '–', '—')
        val coreTitle = if (after.isNotBlank() && after.length <= 30) "$inside $after" else inside
        val detectedAuthor = if (isValidPersonName(before) && before.split(" ").size in 1..3) before else ""
        return coreTitle to detectedAuthor.ifBlank { cleanDisplayText(authorHint) }
    }

    // Case 2: `Автор - Название` or `Автор — Название`
    val dashMatch = Regex("""^([А-ЯЁA-Z][а-яёa-z\-]+\s+[А-ЯЁA-Z][а-яёa-z\-]+)\s*[–—\-]\s*(.{2,110})$""").find(clean)
    if (dashMatch != null) {
        val left = dashMatch.groupValues[1].trim()
        val right = dashMatch.groupValues[2].trim()
        if (isValidPersonName(left)) {
            return right to left
        }
    }

    // Case 3: `Автор. Название` where author starts with 2 capitalized words
    val dotMatch = Regex("""^([А-ЯЁA-Z][а-яёa-z\-]+\s+[А-ЯЁA-Z][а-яёa-z\-]+)\.\s+(.{2,110})$""").find(clean)
    if (dotMatch != null) {
        val left = dotMatch.groupValues[1].trim()
        val right = dotMatch.groupValues[2].trim()
        if (isValidPersonName(left)) {
            return right to left
        }
    }

    return clean to cleanDisplayText(authorHint)
}

fun siteOrigin(url: String): String {
    return runCatching {
        val u = URI(url)
        val sc = u.scheme ?: return@runCatching ""
        val h = u.host ?: return@runCatching ""
        "$sc://$h/"
    }.getOrDefault("")
}

/**
 * Verifies that an audio/HLS URL is genuinely reachable AND returns real unencrypted audio/HLS bytes
 * (rejects HTTP 401/403/404, HTML/JSON responses, and DRM-encrypted streams).
 */
private fun singleProbeAudioStreamBlocking(
    url: String,
    referer: String?,
    cookie: String = "",
    authHeader: String = ""
): Boolean {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return false
    if (isLikelyUiOrAdAudio(url)) return false
    return try {
        val rb = Request.Builder()
            .url(url)
            .header("User-Agent", Net.UA)
            .header("Range", "bytes=0-2047")
            .header("Accept", "*/*")
        if (!referer.isNullOrBlank()) rb.header("Referer", referer)
        if (cookie.isNotBlank()) rb.header("Cookie", cookie)
        if (authHeader.isNotBlank()) rb.header("Authorization", authHeader)

        Net.http.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("text/xml") || ct.contains("image/")) {
                return false
            }
            val bytes = ByteArray(2048)
            val n = resp.body?.byteStream()?.use { ins ->
                var total = 0
                while (total < bytes.size) {
                    val r = ins.read(bytes, total, bytes.size - total)
                    if (r <= 0) break
                    total += r
                }
                total
            } ?: 0
            if (n < 16) return false

            val headStr = String(bytes, 0, minOf(n, 320), Charsets.UTF_8).trimStart()
            if (headStr.startsWith("<!DOCTYPE", true) || headStr.startsWith("<html", true) ||
                headStr.startsWith("<head", true) || headStr.startsWith("{") || headStr.startsWith("<?xml", true)
            ) {
                return false
            }
            if (headStr.startsWith("#EXTM3U", ignoreCase = true)) {
                if (headStr.contains("SAMPLE-AES", ignoreCase = true) || headStr.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", ignoreCase = true)) {
                    return false
                }
                return true
            }
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            val isId3 = (b0 == 0x49 && b1 == 0x44 && b2 == 0x33)
            val isMp3Frame = (b0 == 0xFF && (b1 and 0xE0) == 0xE0)
            val isOgg = (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53)
            val isFlac = (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43)
            val isRiff = (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46)
            val isMp4 = (n >= 8 && bytes[4].toInt() == 0x66 && bytes[5].toInt() == 0x74 && bytes[6].toInt() == 0x79 && bytes[7].toInt() == 0x70)
            val isAdtsAac = (b0 == 0xFF && (b1 and 0xF6) == 0xF0)
            if (isId3 || isMp3Frame || isOgg || isFlac || isRiff || isMp4 || isAdtsAac) return true

            // Scan first 2KB for MPEG frame sync (MP3s with leading null padding)
            for (k in 0 until n - 1) {
                if ((bytes[k].toInt() and 0xFF) == 0xFF && ((bytes[k + 1].toInt() and 0xE0) == 0xE0)) {
                    return true
                }
            }
            if (ct.startsWith("audio/") || ct.contains("mpegurl")) return true
            false
        }
    } catch (_: Exception) {
        false
    }
}

/**
 * Probes an audio stream with up to 4 Referer strategies:
 * 1) Exact book page URL (satisfies strict hotlink checks)
 * 2) Book site origin
 * 3) Empty Referer (satisfies CDNs that block third-party Referers)
 * 4) Stream host's own origin
 * Returns the exact working Referer string (or NO_REFERER_SENTINEL if empty Referer succeeded), or null if unplayable.
 */
fun probeWorkingRefererBlocking(
    url: String,
    pageUrl: String = "",
    cookie: String = "",
    authHeader: String = ""
): String? {
    val candidates = LinkedHashSet<String>()
    if (pageUrl.startsWith("http")) candidates.add(pageUrl)
    val pageOrig = siteOrigin(pageUrl)
    if (pageOrig.isNotBlank()) candidates.add(pageOrig)
    candidates.add(NO_REFERER_SENTINEL)
    val streamOrig = siteOrigin(url)
    if (streamOrig.isNotBlank()) candidates.add(streamOrig)

    for (cand in candidates) {
        val headerRef = if (cand == NO_REFERER_SENTINEL) null else cand
        if (singleProbeAudioStreamBlocking(url, headerRef, cookie, authHeader)) {
            return cand
        }
    }
    return null
}

fun verifyPlayableAudioStreamBlocking(
    url: String,
    referer: String = "",
    cookie: String = "",
    authHeader: String = ""
): Boolean = probeWorkingRefererBlocking(url, referer, cookie, authHeader) != null

fun isLikelyUiOrAdAudio(url: String): Boolean {
    val low = url.lowercase()
    if (JUNK_AUDIO_HINTS.any { it in low }) return true
    if (RADIO_AUDIO_HINTS.any { it in low }) return true
    if (STREAM_PORT_RX.containsMatchIn(low)) return true
    return false
}

fun isRadioChapterLabel(label: String): Boolean =
    label.isNotBlank() && RADIO_LABEL_RX.containsMatchIn(label)

fun isFragmentAudioUrl(url: String): Boolean {
    val low = url.lowercase()
    return FRAGMENT_URL_HINTS.any { it in low }
}

/**
 * Detects whether a card or book page represents a preview/excerpt/LitRes stub rather than a full audiobook.
 */
fun detectFragmentMarker(
    text: String,
    urls: List<String> = emptyList(),
    previewHeavySite: Boolean = false
): Boolean {
    val low = text.lowercase()
    if (FRAGMENT_TEXT_PHRASES.any { it in low }) return true
    if (Regex("""\bфрагмент\b""").containsMatchIn(low) && !low.contains("без фрагмент")) return true
    if (urls.isNotEmpty() && urls.all { isFragmentAudioUrl(it) }) return true
    if (previewHeavySite) {
        if ("₽" in low || Regex("""\b\d+\s*руб""").containsMatchIn(low) || "купить" in low || "подписк" in low) {
            return true
        }
    }
    return false
}

fun isHumanReadableTitle(raw: String): Boolean {
    val t = cleanDisplayText(raw)
    if (t.length < 2 || t.length > 220) return false
    if (NUMERIC_ONLY_RX.matches(t)) return false
    if (COUNTER_WORD_RX.matches(t)) return false
    val letters = t.count { it.isLetter() }
    val digits = t.count { it.isDigit() }
    if (letters < 2) return false
    if (digits > 0 && digits >= letters * 2 && letters < 4) return false
    if (t.lowercase() in GENERIC_UI_TITLES) return false
    return true
}

fun isValidSeriesName(raw: String): Boolean {
    val t = cleanDisplayText(raw)
    if (t.length < 2 || t.length > 140) return false
    val stripped = t
        .replace(Regex("""(?:книга|часть|том|выпуск|глава|серия|цикл|№|#)\s*\d*""", RegexOption.IGNORE_CASE), "")
        .trim(' ', '.', ',', ':', ';', '-', '–', '—', '(', ')', '[', ']')
    if (stripped.isBlank() || NUMERIC_ONLY_RX.matches(stripped)) return false
    if (stripped.count { it.isLetter() } < 2) return false
    if (stripped.lowercase() in setOf("нет", "без цикла", "без серии", "вне цикла", "вне серии", "одиночная", "неизвестно", "разное")) {
        return false
    }
    return true
}

fun parseSeriesInfo(raw: String): Pair<String, String> {
    val cleaned = cleanDisplayText(raw)
    if (cleaned.isBlank()) return "" to ""

    var name = cleaned
    var num = ""

    val patterns = listOf(
        Regex("""[\(\[]\s*(?:книга|кн\.?|часть|ч\.?|том|№|#)?\s*(\d+(?:[.\-]\d+)?)\s*(?:из\s*\d+)?\s*[\)\]]\s*$""", RegexOption.IGNORE_CASE),
        Regex("""[,;:\-–—\s]+(?:книга|кн\.?|часть|ч\.?|том|выпуск|№|#)\s*(\d+(?:[.\-]\d+)?)\s*$""", RegexOption.IGNORE_CASE),
        Regex("""\s+#(\d+(?:[.\-]\d+)?)\s*$""")
    )
    for (rx in patterns) {
        val m = rx.find(name)
        if (m != null) {
            num = m.groupValues[1].trim()
            name = name.removeRange(m.range).trim(' ', ',', ';', ':', '-', '–', '—', '(', ')', '[', ']')
            break
        }
    }

    if (!isValidSeriesName(name)) return "" to ""
    return name to num
}

private val INVALID_PERSON_NAMES = setOf(
    "неизвестен", "неизвестно", "не указан", "не указано", "без автора",
    "автор", "авторы", "все авторы", "писатель", "писатели",
    "чтец", "чтецы", "все чтецы", "исполнитель", "исполнители", "все исполнители",
    "диктор", "дикторы", "озвучка", "озвучивает", "читает",
    "нет", "разные", "каталог", "список", "рейтинг", "популярные", "новые",
    "качество", "формат", "жанр", "жанры", "цикл", "серия", "главная", "поиск"
)

fun isValidPersonName(raw: String): Boolean {
    val t = cleanDisplayText(raw)
    if (t.length < 2 || t.length > 100) return false
    if (NUMERIC_ONLY_RX.matches(t) || COUNTER_WORD_RX.matches(t)) return false
    val letters = t.count { it.isLetter() }
    val digits = t.count { it.isDigit() }
    if (letters < 2 || digits > letters) return false
    val low = t.lowercase()
    if (low in INVALID_PERSON_NAMES) return false
    if (low.contains("kb/s") || low.contains("kbps") || low.contains("кбит") || low.contains("качество:")) return false
    return true
}

private fun isSpecificPersonLink(el: Element): Boolean {
    val href = el.absUrl("href").substringBefore('?').substringBefore('#').trimEnd('/').lowercase()
    if (href.isBlank()) return false
    val tail = href.substringAfterLast('/')
    if (tail in setOf("author", "authors", "reader", "readers", "performer", "performers", "chtets", "chtetsy", "ispolniteli")) {
        return false
    }
    return tail.isNotBlank()
}

fun humanizeSlug(url: String): String {
    val path = runCatching { URI(url).path }.getOrNull() ?: return ""
    val decoded = runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
    val seg = decoded.trimEnd('/').substringAfterLast('/').substringBeforeLast('.')
        .replace(Regex("""^\d+[-_]"""), "")
        .replace(Regex("""[-_]+"""), " ")
        .trim()
    return if (isHumanReadableTitle(seg)) {
        seg.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    } else ""
}

private val DIRECT_AUDIO_EXT_RX = Regex("""\.(?:mp3|m4a|m4b|ogg|opus|aac|flac|wav|m3u8)(?:\?|$)""", RegexOption.IGNORE_CASE)
private val DIRECT_M3U_EXT_RX = Regex("""\.m3u(?:\?|$)""", RegexOption.IGNORE_CASE)

fun isDirectAudioStreamUrl(url: String): Boolean = DIRECT_AUDIO_EXT_RX.containsMatchIn(url.trim())
fun isDirectM3uPlaylistUrl(url: String): Boolean = DIRECT_M3U_EXT_RX.containsMatchIn(url.trim())

/**
 * Extracts and normalizes an http/https URL from user input (even if pasted with surrounding text or without scheme).
 * Returns null if the input looks like a normal search query rather than a web link.
 */
fun normalizeBookLink(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null

    // 1. Explicit http:// or https:// anywhere inside pasted text
    val explicit = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE).find(trimmed)?.value
    val candidate = when {
        explicit != null -> explicit
        !trimmed.contains(' ') && Regex("""^(?:www\.)?[a-zA-Z0-9-]+\.[a-zA-Z]{2,}(?:/.*)?$""").matches(trimmed) ->
            "https://$trimmed"
        else -> return null
    }.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'')

    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val h = uri.host?.lowercase() ?: return null
    if ('.' !in h || h.length < 4) return null
    return candidate
}

/**
 * Constructs a Book entry from any audiobook web page link or direct audio/playlist URL.
 */
fun buildBookFromLink(rawInput: String, customTitle: String = ""): Book? {
    val url = normalizeBookLink(rawInput) ?: return null
    val h = host(url) ?: return null
    val matchedSite = SITES.firstOrNull { site ->
        val sh = host(site.url)
        sh != null && (sh.equals(h, ignoreCase = true) || h.endsWith(".$sh", ignoreCase = true))
    }
    val siteLabel = when {
        YandexBooksClient.isYandexBooksUrl(url) -> YandexBooksClient.SITE_NAME
        VkAudiobooksClient.isVkUrl(url) -> VkAudiobooksClient.SITE_NAME
        matchedSite != null -> matchedSite.name
        else -> h
    }
    val cleanCustom = cleanDisplayText(customTitle)
    val inferredTitle = when {
        cleanCustom.isNotBlank() -> cleanCustom
        else -> humanizeSlug(url).ifBlank {
            if (isDirectAudioStreamUrl(url)) "Аудиокнига по ссылке" else "Книга · $siteLabel"
        }
    }
    return Book(
        title = inferredTitle,
        url = url,
        cover = null,
        site = siteLabel
    )
}

fun foldSearchText(s: String): String =
    cleanDisplayText(s)
        .lowercase()
        .replace('ё', 'е')
        .replace(Regex("""[^a-zа-я0-9]+"""), " ")
        .trim()

private val RU_ENDINGS = listOf(
    "иями", "ями", "ами", "ого", "его", "ому", "ему", "ыми", "ими", "ее", "ие",
    "ые", "ое", "ей", "ий", "ый", "ой", "ем", "им", "ым", "ом", "их", "ых",
    "ах", "ях", "ов", "ев", "ам", "ям", "ая", "яя", "ую", "юю", "ей", "ию",
    "ью", "ия", "ья", "ии", "а", "я", "у", "ю", "ы", "и", "е", "о", "ь"
)

fun ruStem(word: String): String {
    if (word.length <= 4) return word
    for (end in RU_ENDINGS) {
        if (word.endsWith(end) && word.length - end.length >= 4) {
            return word.dropLast(end.length)
        }
    }
    return word
}

fun queryTokens(q: String): List<String> {
    val raw = foldSearchText(q).split(" ").filter { it.length >= 2 }
    val filtered = raw.filter { it !in RU_STOP_WORDS }
    return (if (filtered.isNotEmpty()) filtered else raw).distinct()
}

private fun tokenMatchesIn(token: String, fieldWords: List<String>, fieldText: String): Int {
    if (fieldText.isBlank()) return 0
    if (token in fieldWords) return 3
    val tStem = ruStem(token)
    for (w in fieldWords) {
        if (w.startsWith(token) || (token.length >= 4 && w.startsWith(tStem))) return 2
        if (tStem.length >= 4 && ruStem(w) == tStem) return 2
        if (token.length >= 5 && kotlin.math.abs(w.length - token.length) <= 1 && lev(w, token) <= 1) return 1
        if (token.length >= 8 && kotlin.math.abs(w.length - token.length) <= 2 && lev(w, token) <= 2) return 1
    }
    if (token.length >= 4 && fieldText.contains(token)) return 2
    return 0
}

fun scoreBookRelevance(book: Book, query: String, mode: SearchMode): Int {
    val qFold = foldSearchText(query)
    val tokens = queryTokens(query)
    if (qFold.isBlank() || tokens.isEmpty()) return 100

    val titleF = foldSearchText(book.title)
    val seriesF = foldSearchText(book.series)
    val authorF = foldSearchText(book.author)
    val readerF = foldSearchText(book.reader)
    val snippetF = foldSearchText(book.snippet)

    val titleW = titleF.split(" ").filter { it.isNotBlank() }
    val seriesW = seriesF.split(" ").filter { it.isNotBlank() }
    val authorW = authorF.split(" ").filter { it.isNotBlank() }
    val readerW = readerF.split(" ").filter { it.isNotBlank() }
    val snippetW = snippetF.split(" ").filter { it.isNotBlank() }

    var matchedTokens = 0
    var strongMatchedTokens = 0
    for (tk in tokens) {
        val mTitle = tokenMatchesIn(tk, titleW, titleF)
        val mSeries = tokenMatchesIn(tk, seriesW, seriesF)
        val mAuthor = tokenMatchesIn(tk, authorW, authorF)
        val mReader = tokenMatchesIn(tk, readerW, readerF)
        val mSnip = tokenMatchesIn(tk, snippetW, snippetF)
        val best = maxOf(mTitle, mSeries, mAuthor, mReader, mSnip)
        if (best > 0) {
            matchedTokens++
            if (maxOf(mTitle, mSeries, mAuthor, mReader) > 0) strongMatchedTokens++
        }
    }

    // Check if ALL words of the book title itself appear in the query (e.g. user typed "Лукьяненко Черновик" and site card only prints "Черновик")
    val titleWordsMatchedInQuery = titleW.isNotEmpty() && titleW.size <= 4 &&
        titleW.all { tw -> tw.length <= 2 || tokens.any { tk -> tokenMatchesIn(tk, listOf(tw), tw) > 0 } }
    val seriesWordsMatchedInQuery = seriesW.isNotEmpty() && seriesW.size <= 4 &&
        seriesW.all { sw -> sw.length <= 2 || tokens.any { tk -> tokenMatchesIn(tk, listOf(sw), sw) > 0 } }

    val requiredTokens = when {
        mode == SearchMode.GENRE -> 1
        tokens.size <= 1 -> 1
        tokens.size == 2 -> if (strongMatchedTokens >= 1) 1 else 2
        else -> kotlin.math.ceil(tokens.size * 0.50).toInt().coerceAtLeast(2)
    }

    if (matchedTokens < requiredTokens && !titleWordsMatchedInQuery && !seriesWordsMatchedInQuery) {
        val hasShortWord = tokens.any { it.length <= 3 }
        val longMatched = tokens.size == 2 && hasShortWord && strongMatchedTokens >= 1
        if (!longMatched) return 0
    }

    var score = 0

    val phraseInSeries = seriesF.isNotBlank() && (seriesF == qFold || seriesF.contains(qFold))
    val phraseInTitle = titleF.isNotBlank() && (titleF == qFold || titleF.contains(qFold))
    val phraseInAuthor = authorF.isNotBlank() && authorF.contains(qFold)
    val phraseInReader = readerF.isNotBlank() && readerF.contains(qFold)
    val phraseInSnippet = snippetF.isNotBlank() && snippetF.contains(qFold)

    if (seriesF == qFold) score += 80
    if (titleF == qFold) score += 70

    when (mode) {
        SearchMode.CYCLE -> {
            if (phraseInSeries) score += 230
            if (phraseInTitle) score += 110
            if (phraseInSnippet) score += 65
            for (tk in tokens) {
                score += tokenMatchesIn(tk, seriesW, seriesF) * 45
                score += tokenMatchesIn(tk, titleW, titleF) * 20
                score += tokenMatchesIn(tk, snippetW, snippetF) * 14
                score += tokenMatchesIn(tk, authorW, authorF) * 8
            }
            val seriesHits = tokens.count { tokenMatchesIn(it, seriesW, seriesF) > 0 }
            val titleHits = tokens.count { tokenMatchesIn(it, titleW, titleF) > 0 }
            if (seriesHits == 0 && titleHits == 0 && !phraseInSnippet) score = (score * 0.55).toInt()
        }

        SearchMode.BOOK -> {
            if (phraseInTitle) score += 220
            if (phraseInSeries) score += 100
            if (phraseInSnippet) score += 45
            for (tk in tokens) {
                score += tokenMatchesIn(tk, titleW, titleF) * 42
                score += tokenMatchesIn(tk, seriesW, seriesF) * 18
                score += tokenMatchesIn(tk, snippetW, snippetF) * 10
            }
            if (tokens.all { tokenMatchesIn(it, titleW, titleF) == 0 } && !phraseInSeries) {
                score = (score * 0.5).toInt()
            }
        }

        SearchMode.PERSON -> {
            if (phraseInAuthor || phraseInReader) score += 220
            if (phraseInTitle) score += 120
            if (phraseInSnippet) score += 75
            for (tk in tokens) {
                score += tokenMatchesIn(tk, authorW, authorF) * 42
                score += tokenMatchesIn(tk, readerW, readerF) * 42
                score += tokenMatchesIn(tk, titleW, titleF) * 22
                score += tokenMatchesIn(tk, snippetW, snippetF) * 16
            }
        }

        SearchMode.GENRE -> {
            if (phraseInSnippet) score += 130
            if (phraseInTitle) score += 110
            if (phraseInSeries) score += 90
            for (tk in tokens) {
                score += tokenMatchesIn(tk, snippetW, snippetF) * 34
                score += tokenMatchesIn(tk, titleW, titleF) * 26
                score += tokenMatchesIn(tk, seriesW, seriesF) * 20
                score += tokenMatchesIn(tk, authorW, authorF) * 14
                score += tokenMatchesIn(tk, readerW, readerF) * 14
            }
        }

        SearchMode.ALL -> {
            if (phraseInSeries) score += 185
            if (phraseInTitle) score += 170
            if (phraseInAuthor || phraseInReader) score += 150
            if (phraseInSnippet) score += 70
            for (tk in tokens) {
                score += tokenMatchesIn(tk, seriesW, seriesF) * 34
                score += tokenMatchesIn(tk, titleW, titleF) * 32
                score += tokenMatchesIn(tk, authorW, authorF) * 26
                score += tokenMatchesIn(tk, readerW, readerF) * 26
                score += tokenMatchesIn(tk, snippetW, snippetF) * 14
            }
        }
    }

    if (strongMatchedTokens == tokens.size) score += 45
    if (!book.cover.isNullOrBlank()) score += 5
    // Deprioritize fragments relative to full books
    if (book.isFragment) score = (score * 0.6).toInt().coerceAtLeast(1)

    return score
}

private const val MIN_RELEVANCE_SCORE = 25

fun norm(t: String): String =
    cleanDisplayText(t).lowercase()
        .replace('ё', 'е')
        .replace(Regex("[(\\[].*?[)\\]]"), "")
        .replace("аудиокнига", "")
        .replace("слушать онлайн", "")
        .filter { it.isLetterOrDigit() }

fun lev(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val d = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var p = d[0]
        d[0] = i
        for (j in 1..b.length) {
            val t = d[j]
            d[j] = minOf(d[j] + 1, d[j - 1] + 1, p + if (a[i - 1] == b[j - 1]) 0 else 1)
            p = t
        }
    }
    return d[b.length]
}

fun fmt(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun fmtHoursShort(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val hours = totalMin / 60
    val mins = totalMin % 60
    return when {
        hours > 0 -> "$hours ч. ${if (mins > 0) "$mins м." else ""}".trim()
        mins > 0 -> "$mins мин."
        else -> "0 ч."
    }
}

fun parseOrderNum(s: String): Double {
    val m = Regex("""(\d+(?:[.,]\d+)?)""").find(s) ?: return 9999.0
    return m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 9999.0
}

private val ROMAN_MAP = mapOf(
    "i" to 1.0, "ii" to 2.0, "iii" to 3.0, "iv" to 4.0, "v" to 5.0,
    "vi" to 6.0, "vii" to 7.0, "viii" to 8.0, "ix" to 9.0, "x" to 10.0,
    "xi" to 11.0, "xii" to 12.0, "xiii" to 13.0, "xiv" to 14.0, "xv" to 15.0
)

private val RU_ORDINAL_MAP = mapOf(
    "пролог" to 0.0, "предыстория" to 0.0, "приквел" to 0.5,
    "первая" to 1.0, "первый" to 1.0, "вторая" to 2.0, "второй" to 2.0,
    "третья" to 3.0, "третий" to 3.0, "четвертая" to 4.0, "четвертый" to 4.0,
    "пятая" to 5.0, "пятый" to 5.0, "шестая" to 6.0, "шестой" to 6.0,
    "седьмая" to 7.0, "седьмой" to 7.0, "восьмая" to 8.0, "восьмой" to 8.0,
    "девятая" to 9.0, "девятый" to 9.0, "десятая" to 10.0, "десятый" to 10.0
)

/**
 * Accurately extracts the numeric order of a book inside a cycle from its seriesNum, title, or snippet.
 * Recognizes "Книга 2", "Том 3", "Часть 1", "#4", "(2)", Roman numerals "II", and Russian ordinals "вторая".
 */
fun extractBookOrderNumber(
    seriesNum: String,
    title: String,
    snippet: String = "",
    fallbackOrder: Int = 0
): Double {
    val direct = parseOrderNum(seriesNum)
    if (direct < 9999.0 && direct <= 500.0) return direct

    val cleanT = cleanDisplayText(title).replace('ё', 'е')
    val cleanS = cleanDisplayText(snippet).replace('ё', 'е')

    // 1. Explicit markers in title ("Книга 2", "Том 3.5", "Часть 4", "#2", "№ 3")
    val explicitPatterns = listOf(
        Regex("""(?:книга|кн\.?|том|т\.?|часть|ч\.?|выпуск|book|part|vol\.?|№|#)\s*(\d{1,3}(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""(\d{1,3})[-–]?(?:я|ая|й|ый|ий)\s+(?:книга|часть|том)""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(\d{1,3})[.)]\s+"""),
        Regex("""[\(\[]\s*(\d{1,3}(?:[.,]\d+)?)\s*(?:из\s*\d+)?\s*[\)\]]\s*$""")
    )
    for (rx in explicitPatterns) {
        val m = rx.find(cleanT)
        if (m != null) {
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (v != null && v <= 500.0) return v
        }
    }

    // 2. Russian ordinal words in title ("Книга вторая", "Том первый", "Пролог")
    val ordRx = Regex("""(?:книга|том|часть)?\s*\b(пролог|предыстория|приквел|перв(?:ая|ый)|втор(?:ая|ой)|треть(?:я|ий)|четверт(?:ая|ый)|пят(?:ая|ый)|шест(?:ая|ой)|седьм(?:ая|ой)|восьм(?:ая|ой)|девят(?:ая|ый)|десят(?:ая|ый))\b""", RegexOption.IGNORE_CASE)
    ordRx.find(cleanT)?.let { m ->
        RU_ORDINAL_MAP[m.groupValues[1].lowercase()]?.let { return it }
    }

    // 3. Roman numerals at end or after Книга/Том/Часть
    val romanRx = Regex("""(?:(?:книга|том|часть|book|part)\s+|[\s\-–—.:(]+)(x{0,1}(?:ix|iv|v?i{1,3})|x[iv]{0,3})\s*[\)\]]?\s*$""", RegexOption.IGNORE_CASE)
    romanRx.find(cleanT)?.let { m ->
        val rawR = m.groupValues[1].lowercase()
        if (rawR.isNotBlank() && (rawR != "i" || cleanT.contains("том", true) || cleanT.contains("книга", true) || cleanT.contains("часть", true))) {
            ROMAN_MAP[rawR]?.let { return it }
        }
    }

    // 4. Trailing standalone small number in title ("Ведьмак 2", "Древний 3"), ignoring years like 1984/2033
    Regex("""[\s\-–—.:]+(\d{1,2})\s*$""").find(cleanT)?.let { m ->
        val v = m.groupValues[1].toDoubleOrNull()
        if (v != null && v in 1.0..99.0) return v
    }

    // 5. Explicit book number in snippet ("Цикл ... книга 3" / "#3")
    if (cleanS.isNotBlank()) {
        Regex("""(?:книга|кн\.?|том|часть|№|#)\s*(\d{1,3}(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(cleanS)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (v != null && v <= 500.0) return v
        }
    }

    return if (fallbackOrder > 0) 1000.0 + fallbackOrder else 9999.0
}

fun formatOrderLabel(order: Double, rawNum: String = ""): String {
    if (rawNum.isNotBlank() && parseOrderNum(rawNum) < 500.0) return rawNum.trim()
    if (order >= 999.0) return ""
    if (order == 0.0) return "Пролог"
    if (order == 0.5) return "Приквел"
    val asInt = order.toInt()
    return if (kotlin.math.abs(order - asInt.toDouble()) < 0.001) "$asInt" else order.toString()
}

/**
 * Parses duration strings like "12:34:00", "8 ч. 15 мин.", "45 мин." into total minutes (-1 if unknown).
 */
fun parseDurationMinutes(dur: String): Int {
    if (dur.isBlank()) return -1
    val s = dur.trim().lowercase()
    // HH:MM:SS or HH:MM
    Regex("""(\d{1,3}):(\d{2})(?::(\d{2}))?""").find(s)?.let { m ->
        val a = m.groupValues[1].toIntOrNull() ?: return -1
        val b = m.groupValues[2].toIntOrNull() ?: 0
        val hasSec = m.groupValues[3].isNotBlank()
        return if (hasSec || a >= 1) a * 60 + b else b
    }
    var mins = 0
    var matched = false
    Regex("""(\d{1,3})\s*(?:ч\.?|час\w*)""").find(s)?.let { m ->
        mins += (m.groupValues[1].toIntOrNull() ?: 0) * 60
        matched = true
    }
    Regex("""(\d{1,4})\s*(?:м\.|мин\w*)""").find(s)?.let { m ->
        mins += (m.groupValues[1].toIntOrNull() ?: 0)
        matched = true
    }
    return if (matched && mins > 0) mins else -1
}

/**
 * Groups identical books across sources, ALWAYS putting full-book sources before fragments.
 */
fun groupBooks(books: List<Book>): List<List<Book>> {
    val groups = mutableListOf<Pair<String, MutableList<Book>>>()
    val preSorted = books.sortedWith(
        compareBy<Book> { it.isFragment }
            .thenByDescending { it.score }
    )
    for (b in preSorted) {
        val key = norm(b.title)
        if (key.isBlank()) {
            groups.add("" to mutableListOf(b))
            continue
        }
        val match = groups.firstOrNull { (k, _) ->
            k == key || (k.length >= 8 && key.length >= 8 && kotlin.math.abs(k.length - key.length) <= 2 && lev(k, key) <= 2)
        }
        if (match != null) {
            if (match.second.none { it.url == b.url }) match.second.add(b)
        } else {
            groups.add(key to mutableListOf(b))
        }
    }
    return groups.map { (_, rawList) ->
        // Full books ALWAYS lead the group; previewHeavy / fragments go last
        val list = rawList.sortedWith(
            compareBy<Book> { it.isFragment }
                .thenBy { SITES.find { s -> s.name == it.site }?.previewHeavy == true }
                .thenByDescending { it.score }
        )
        val bestScore = list.maxOf { it.score }
        val allFragments = list.all { it.isFragment }
        val bestCover = list.firstNotNullOfOrNull { it.cover?.takeIf { c -> c.isNotBlank() } }
        val bestAuthor = list.firstNotNullOfOrNull { it.author.takeIf { a -> isValidPersonName(a) } } ?: ""
        val bestReader = list.firstNotNullOfOrNull { it.reader.takeIf { r -> isValidPersonName(r) } } ?: ""
        val bestSeries = list.firstNotNullOfOrNull { it.series.takeIf { s -> isValidSeriesName(s) } } ?: ""
        val bestSeriesNum = list.firstNotNullOfOrNull { it.seriesNum.takeIf { n -> n.isNotBlank() } } ?: ""
        val bestSeriesUrl = list.firstNotNullOfOrNull { it.seriesUrl.takeIf { u -> u.isNotBlank() } } ?: ""
        val bestDur = list.firstNotNullOfOrNull { it.dur.takeIf { d -> d.isNotBlank() } } ?: ""
        list.mapIndexed { idx, item ->
            if (idx == 0) {
                item.copy(
                    cover = item.cover ?: bestCover,
                    author = item.author.ifBlank { bestAuthor },
                    reader = item.reader.ifBlank { bestReader },
                    series = item.series.ifBlank { bestSeries },
                    seriesNum = item.seriesNum.ifBlank { bestSeriesNum },
                    seriesUrl = item.seriesUrl.ifBlank { bestSeriesUrl },
                    dur = item.dur.ifBlank { bestDur },
                    score = bestScore,
                    isFragment = allFragments
                )
            } else item
        }
    }.sortedWith(
        compareBy<List<Book>> { it.first().isFragment }
            .thenByDescending { it.first().score }
            .thenBy { extractBookOrderNumber(it.first().seriesNum, it.first().title, it.first().snippet) }
            .thenByDescending { it.size }
    )
}

data class CycleBundle(
    val cycleName: String,
    val books: List<List<Book>>,
    val maxScore: Int
)

fun buildCycleBundles(grouped: List<List<Book>>, store: Store): List<CycleBundle> {
    val map = LinkedHashMap<String, Pair<String, MutableList<List<Book>>>>()
    for (grp in grouped) {
        val lead = grp.first()
        val series = lead.series.ifBlank { store.bookSeries(lead.url) }
        if (!isValidSeriesName(series)) continue
        val key = foldSearchText(series)
        if (key.isBlank()) continue
        val bucket = map.getOrPut(key) { series to mutableListOf() }
        bucket.second.add(grp)
    }
    return map.values.map { (displayName, list) ->
        val ordered = list.sortedWith(
            compareBy<List<Book>> { grp ->
                val lead = grp.first()
                extractBookOrderNumber(
                    lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) },
                    store.resolveDisplayTitle(lead.url, lead.title),
                    lead.snippet
                )
            }.thenBy { store.resolveDisplayTitle(it.first().url, it.first().title).lowercase() }
        )
        CycleBundle(
            cycleName = displayName,
            books = ordered,
            maxScore = ordered.maxOf { it.first().score }
        )
    }.sortedWith(
        compareByDescending<CycleBundle> { it.maxScore }
            .thenByDescending { it.books.size }
    )
}

private const val NOISE_SELECTORS =
    "script, style, noscript, iframe, header, footer, nav, aside, " +
        ".sidebar, #sidebar, .side, .widget, .widgets, .right-col, .left-col, " +
        ".popular, .top-books, .top_books, .recommend, .recommended, .similar, .related, " +
        ".menu, .navbar, .nav, .comments, #comments, .footer, .header, .breadcrumbs, " +
        "[class*=sidebar], [class*=widget], [class*=popular], [class*=recommend], [class*=similar], " +
        "[id*=sidebar], [id*=popular], [id*=recommend]"

private const val MAIN_CONTAINERS =
    "#dle-content, main, #main, .search-results, .search_results, .search-list, " +
        ".books_list, .book-list, .content__main__articles, #content, .content, .main-content, " +
        ".catalog, .catalog-list, .catalog_list, .books, .books-list, .books_list, " +
        ".products, .products-list, .products_list, .media-list, .media_list, " +
        "[class*='catalog'], [class*='books'], [class*='products'], [class*='media'], " +
        ".main, .wrapper, .container, .page-content, .page_content"

private const val CARD_CONTAINERS =
    "article, .bookkitem, .content__main__articles--item, .shortstory, .short, .story, " +
        ".book-item, .book_item, .book-card, .b-book, .audiobook, .book, .card, .item, .post, .entry, .search-item, .search-result, " +
        ".book-wrap, .book_wrap, .book__item, .book__card, .product, .product-item, .product_item, " +
        ".media, .media-item, .media_item, .list-item, .list_item, .row, .col, " +
        "[class*='book'][class*='item'], [class*='book'][class*='card'], [class*='audio'][class*='item'], [class*='audio'][class*='card']"

private const val CARD_LINK_SEL =
    "article a[href], .short a[href], .shortstory a[href], .post a[href], .item a[href], " +
        ".card a[href], .book a[href], .bookkitem a[href], .books_list a[href], " +
        "h1 a[href], h2 a[href], h3 a[href], h4 a[href], .title a[href], .name a[href], " +
        ".book-title a[href], .book_title a[href], .book-name a[href], .book_name a[href], " +
        ".product-title a[href], .product_title a[href], .media-title a[href], .media_title a[href], " +
        ".entry-title a[href], .post-title a[href], .item-title a[href], .card-title a[href], " +
        ".audio-title a[href], .audio_title a[href], .audiobook-title a[href], .audiobook_title a[href], " +
        "[class*='title'] a[href], [class*='name'] a[href], " +
        "[class*='book'] a[href], [class*='audio'] a[href], [class*='audiobook'] a[href]"

private const val LABELS =
    "Автор(?:ы)?|Автор книги|Читает|Читают|Чтец|Чтецы|Исполнитель|Озвучивает|Озвучка|" +
        "Время|Длительность|Продолжительность|Жанр|Жанры|Год|Цикл|Серия|Из цикла|Из серии|" +
        "Описание|Размер|Формат|Качество|Битрейт|Рейтинг|Источник|Издательство|Перевод(?:чик)?|" +
        "Язык|Теги|Метки|Просмотров|Комментариев|Дата|Добавлено|Статус|Оценка"

private fun field(t: String, names: String): String =
    Regex("(?:$names)\\s*:\\s*(.{2,110}?)(?=\\s+(?:$LABELS)\\s*:|\\z)", RegexOption.IGNORE_CASE)
        .find(t)?.groupValues?.get(1)?.trim()?.trimEnd(',', ';', '.') ?: ""

private fun pruneForSearch(doc: Document): Element {
    doc.select(NOISE_SELECTORS).remove()
    val main = doc.selectFirst(MAIN_CONTAINERS)
    if (main != null && main.select("a[href]").size >= 2) return main
    return doc.body() ?: doc
}

private fun extractImageFrom(el: Element?): String? {
    val img = el?.selectFirst("img") ?: return null
    return listOf(
        img.absUrl("data-src"),
        img.absUrl("data-lazy-src"),
        img.absUrl("data-original"),
        img.absUrl("src")
    ).firstOrNull { x ->
        val low = x.lowercase()
        x.isNotBlank() && !low.startsWith("data:") && !low.endsWith(".svg") &&
            "avatar" !in low && "logo" !in low && "icon" !in low && "spacer" !in low
    }
}

private fun isBookDetailUrl(href: String, site: Site, h0: String): Boolean {
    if (href.isBlank()) return false
    val low = href.lowercase()
    if (BAD_BOOK_URL_PARTS.any { it in low }) return false
    if (host(href) != h0) return false
    val trimmed = href.trimEnd('/')
    if (trimmed == site.url.trimEnd('/')) return false
    val path = runCatching { URI(href).path }.getOrNull() ?: return false
    if (path.length < 3 || path == "/") return false
    return true
}

private fun extractBookFromCard(
    card: Element,
    site: Site,
    h0: String,
    forcedSeries: String = "",
    fallbackIndex: Int = 0
): Book? {
    var bestUrl = ""
    var bestTitle = ""
    var bestTitleScore = 0

    for (a in card.select("a[href]")) {
        val rawHref = a.absUrl("href").substringBefore('#').trim()
        if (!isBookDetailUrl(rawHref, site, h0)) continue

        val parentTag = a.parent()?.tagName()?.lowercase() ?: ""
        val cls = (a.className() + " " + (a.parent()?.className() ?: "")).lowercase()
        val isHeading = parentTag in setOf("h1", "h2", "h3", "h4") ||
            a.selectFirst("h1, h2, h3, h4") != null ||
            "title" in cls || "name" in cls || "caption" in cls

        val titleOptions = listOf(
            a.selectFirst("h1, h2, h3, h4, .title, .name, [itemprop=name]")?.text().orEmpty() to 65,
            a.text() to if (isHeading) 58 else 32,
            a.attr("title") to if (isHeading) 50 else 36,
            a.selectFirst("img")?.attr("alt").orEmpty() to 14
        )
        for ((rawT, prio) in titleOptions) {
            val clean = cleanDisplayText(rawT)
            if (!isHumanReadableTitle(clean)) continue
            var sc = prio
            if (clean.length in 4..95) sc += 15
            if (clean.none { it.isDigit() }) sc += 6
            if (sc > bestTitleScore) {
                bestTitleScore = sc
                bestTitle = clean
                bestUrl = rawHref
            }
        }
    }

    if (bestUrl.isBlank() || bestTitle.isBlank()) return null

    val cardText = cleanDisplayText(card.text())
    val cover = extractImageFrom(card)

    val domAuthor = (
        listOfNotNull(card.selectFirst("[itemprop=author]")?.text()) +
            card.select("a[href*=/author/], a[href*=/authors/]").mapNotNull { el ->
                if (isSpecificPersonLink(el)) el.text() else null
            }
        ).map { cleanDisplayText(it) }.firstOrNull { isValidPersonName(it) } ?: ""
    val author = domAuthor.ifBlank { cleanDisplayText(field(cardText, "Автор(?:ы)?|Автор книги")) }
        .takeIf { isValidPersonName(it) } ?: ""

    val domReader = card.select("a[href*=/performer/], a[href*=/reader/], a[href*=/readers/], a[href*=/chtets/]")
        .mapNotNull { el -> if (isSpecificPersonLink(el)) cleanDisplayText(el.text()) else null }
        .firstOrNull { isValidPersonName(it) } ?: ""
    val reader = domReader.ifBlank { cleanDisplayText(field(cardText, "Читает|Читают|Чтец|Чтецы|Исполнитель|Озвучивает")) }
        .takeIf { isValidPersonName(it) } ?: ""

    var series = ""
    var seriesNum = ""
    var seriesUrl = ""
    val seriesEls = card.select(
        "a[href*=/series/], a[href*=/serie/], a[href*=/cycle/], a[href*=/cikl/], a[href*=/seriya/], .book_serie a, .series a"
    )
    if (forcedSeries.isNotBlank() && isValidSeriesName(forcedSeries)) {
        series = forcedSeries
        seriesUrl = seriesEls.firstOrNull()?.absUrl("href")?.substringBefore('#')?.trim().orEmpty()
        val ord = extractBookOrderNumber("", bestTitle, cardText, fallbackIndex)
        seriesNum = formatOrderLabel(ord)
    } else {
        for (el in seriesEls) {
            val (sn, num) = parseSeriesInfo(el.text())
            if (sn.isNotBlank()) {
                series = sn
                seriesNum = num
                val href = el.absUrl("href").substringBefore('#').trim()
                if (href.startsWith("http") && host(href) == h0) seriesUrl = href
                break
            }
        }
        if (series.isBlank()) {
            val extraCands = listOfNotNull(
                card.selectFirst("[itemprop=isPartOf]")?.text(),
                field(cardText, "Цикл|Серия|Из цикла|Из серии")
            )
            for (cand in extraCands) {
                val (sn, num) = parseSeriesInfo(cand)
                if (sn.isNotBlank()) {
                    series = sn
                    seriesNum = num
                    break
                }
            }
        }
        if (series.isNotBlank() && seriesNum.isBlank()) {
            val ord = extractBookOrderNumber("", bestTitle, cardText)
            if (ord < 999.0) seriesNum = formatOrderLabel(ord)
        }
    }

    val dur = cleanDisplayText(field(cardText, "Время|Длительность|Продолжительность")).ifBlank {
        Regex("""\b\d{1,2}:\d{2}(?::\d{2})?\b|\b\d{1,2}\s*ч\.?\s*\d{1,2}\s*м(?:ин)?\.?""").find(cardText)?.value ?: ""
    }

    val cardHtmlLinks = card.select("a[href]").map { it.absUrl("href") }
    val isFrag = detectFragmentMarker(
        text = "$bestTitle $cardText",
        urls = cardHtmlLinks.filter { "litres.ru" in it.lowercase() },
        previewHeavySite = site.previewHeavy
    )

    return Book(
        title = bestTitle,
        url = bestUrl,
        cover = cover,
        site = site.name,
        author = author,
        reader = reader,
        series = series,
        seriesNum = seriesNum,
        seriesUrl = seriesUrl,
        dur = dur,
        snippet = cardText.take(320),
        isFragment = isFrag
    )
}

fun parseCardsFromRoot(
    site: Site,
    root: Element,
    forcedSeries: String = "",
    limit: Int = 20
): List<Book> {
    val h0 = host(site.url) ?: return emptyList()
    val seenUrls = HashSet<String>()
    val out = ArrayList<Book>()

    val cards = root.select(CARD_CONTAINERS)
    var orderIdx = 0
    for (card in cards) {
        if (card.select(CARD_CONTAINERS).size > 4) continue
        val b = extractBookFromCard(card, site, h0, forcedSeries, if (forcedSeries.isNotBlank()) orderIdx + 1 else 0)
        if (b != null && seenUrls.add(b.url)) {
            orderIdx++
            out.add(b)
            if (out.size >= limit) return out
        }
    }

    if (out.isNotEmpty()) return out

    for (a in root.select(CARD_LINK_SEL)) {
        val rawHref = a.absUrl("href").substringBefore('#').trim()
        if (!isBookDetailUrl(rawHref, site, h0) || rawHref in seenUrls) continue
        val parentCard = a.parent()?.takeIf { it.text().length <= 600 } ?: a
        val b = extractBookFromCard(parentCard, site, h0, forcedSeries, if (forcedSeries.isNotBlank()) orderIdx + 1 else 0)
        if (b != null && seenUrls.add(b.url)) {
            orderIdx++
            out.add(b)
            if (out.size >= limit) break
        }
    }

    // Универсальный запасной вариант: если ни один известный контейнер карточки не
    // совпал (сайт с нестандартной вёрсткой), пробуем любую ссылку, похожую на
    // страницу книги, и строим карточку по её ближайшему контейнеру разумного размера.
    if (out.isEmpty()) {
        for (a in root.select("a[href]")) {
            val rawHref = a.absUrl("href").substringBefore('#').trim()
            if (!isBookDetailUrl(rawHref, site, h0) || rawHref in seenUrls) continue
            var container: Element? = a.parent()
            var depth = 0
            while (container != null && depth < 6) {
                val txtLen = container.text().length
                if (txtLen in 20..900) break
                container = container.parent()
                depth++
            }
            val card = container ?: a
            val b = extractBookFromCard(card, site, h0, forcedSeries, if (forcedSeries.isNotBlank()) orderIdx + 1 else 0)
            if (b != null && seenUrls.add(b.url)) {
                orderIdx++
                out.add(b)
                if (out.size >= limit) break
            }
        }
    }
    return out
}

private fun findMatchingCycleLinks(site: Site, root: Element, query: String): List<Pair<String, String>> {
    val h0 = host(site.url) ?: return emptyList()
    val tokens = queryTokens(query)
    if (tokens.isEmpty()) return emptyList()
    val qFold = foldSearchText(query)

    val found = LinkedHashMap<String, Pair<String, Int>>()
    for (a in root.select("a[href]")) {
        val href = a.absUrl("href").substringBefore('#').trim()
        if (href.isBlank() || host(href) != h0) continue
        val lowHref = href.lowercase()
        if (CYCLE_URL_HINTS.none { it in lowHref }) continue

        val rawName = a.text().ifBlank { a.attr("title") }
        val (cleanCycle, _) = parseSeriesInfo(rawName)
        if (!isValidSeriesName(cleanCycle)) continue

        val cFold = foldSearchText(cleanCycle)
        val cWords = cFold.split(" ").filter { it.isNotBlank() }
        val matched = tokens.count { tokenMatchesIn(it, cWords, cFold) > 0 }
        val needed = if (tokens.size <= 2) tokens.size else kotlin.math.ceil(tokens.size * 0.65).toInt()
        if (matched < needed) continue

        var sc = matched * 50
        if (cFold == qFold) sc += 120
        else if (cFold.contains(qFold)) sc += 70

        val prev = found[href]
        if (prev == null || sc > prev.second) {
            found[href] = cleanCycle to sc
        }
    }
    return found.entries
        .sortedByDescending { it.value.second }
        .take(2)
        .map { it.key to it.value.first }
}

private fun hasExplicitNoResults(root: Element): Boolean {
    val low = root.text().lowercase()
    return NO_RESULTS_PHRASES.any { it in low }
}

private fun evaluateSearchHtml(
    site: Site,
    baseUrl: String,
    html: String,
    query: String,
    mode: SearchMode
): Pair<SiteSearchOutcome, List<Pair<String, String>>> {
    val doc = Jsoup.parse(html, baseUrl)
    val root = pruneForSearch(doc)
    val cycleLinks = findMatchingCycleLinks(site, root, query)
    val rawBooks = parseCardsFromRoot(site, root, limit = 24)

    if (rawBooks.isEmpty() && cycleLinks.isEmpty()) {
        return SiteSearchOutcome(emptyList(), 0) to emptyList()
    }
    if (hasExplicitNoResults(root) && cycleLinks.isEmpty() && rawBooks.all { scoreBookRelevance(it, query, mode) < MIN_RELEVANCE_SCORE }) {
        return SiteSearchOutcome(emptyList(), rawBooks.size) to emptyList()
    }

    val scored = rawBooks.map { b -> b.copy(score = scoreBookRelevance(b, query, mode)) }
    val relevant = scored.filter { it.score >= MIN_RELEVANCE_SCORE }.sortedByDescending { it.score }
    val dropped = scored.size - relevant.size
    return SiteSearchOutcome(relevant, dropped) to cycleLinks
}

suspend fun searchSite(site: Site, query: String, mode: SearchMode = SearchMode.ALL): SiteSearchOutcome =
    withContext(Dispatchers.IO) {
        Net.searchLimiter.withPermit {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val templates = if (site.searchTemplates.isNotEmpty()) {
                site.searchTemplates
            } else {
                listOf(
                    "{u}/?s={q}",
                    "{u}/search/?q={q}",
                    "{u}/search?q={q}",
                    "{u}/index.php?do=search&subaction=search&story={q}",
                    "{u}/search/books?q={q}",
                    "{u}/poisk/?q={q}",
                    "{u}/search.php?q={q}",
                    "{u}/?q={q}"
                )
            }

            val relevantMap = LinkedHashMap<String, Book>()
            var totalDropped = 0
            var gotHtml = false
            val discoveredCycles = LinkedHashMap<String, String>()

            fun absorb(outcome: SiteSearchOutcome, cycles: List<Pair<String, String>>) {
                totalDropped += outcome.filteredOut
                for (b in outcome.relevant) {
                    val prev = relevantMap[b.url]
                    if (prev == null || b.score > prev.score) relevantMap[b.url] = b
                }
                for ((cUrl, cName) in cycles) {
                    if (cUrl !in discoveredCycles) discoveredCycles[cUrl] = cName
                }
            }

            if (site.tryDlePost) {
                val postUrl = "${site.url}/index.php?do=search"
                val postHtml = Net.postForm(
                    postUrl,
                    mapOf(
                        "do" to "search",
                        "subaction" to "search",
                        "search_start" to "0",
                        "full_search" to "0",
                        "result_from" to "1",
                        "story" to query
                    )
                )
                if (postHtml != null) {
                    gotHtml = true
                    val (outcome, cycles) = evaluateSearchHtml(site, postUrl, postHtml, query, mode)
                    absorb(outcome, cycles)
                }
            }

            if (relevantMap.isEmpty() && discoveredCycles.isEmpty()) {
                for (tpl in templates) {
                    val url = tpl.replace("{u}", site.url).replace("{q}", encoded)
                    val html = Net.get(url) ?: continue
                    gotHtml = true
                    val (outcome, cycles) = evaluateSearchHtml(site, url, html, query, mode)
                    absorb(outcome, cycles)
                    if (relevantMap.isNotEmpty() || discoveredCycles.isNotEmpty()) break
                }
            }

            for ((cycleUrl, cycleName) in discoveredCycles.entries.take(2)) {
                val cHtml = Net.get(cycleUrl) ?: continue
                val cDoc = Jsoup.parse(cHtml, cycleUrl)
                val cRoot = pruneForSearch(cDoc)
                val cycleBooks = parseCardsFromRoot(site, cRoot, forcedSeries = cycleName, limit = 30)
                for (cb in cycleBooks) {
                    val boostedScore = maxOf(scoreBookRelevance(cb, query, mode), if (mode == SearchMode.CYCLE) 260 else 210)
                    val enriched = cb.copy(
                        score = boostedScore,
                        seriesUrl = cb.seriesUrl.ifBlank { cycleUrl }
                    )
                    val prev = relevantMap[enriched.url]
                    if (prev == null || enriched.score > prev.score || prev.series.isBlank()) {
                        relevantMap[enriched.url] = enriched
                    }
                }
            }

            SiteSearchOutcome(
                relevant = relevantMap.values.sortedWith(
                    compareBy<Book> { it.isFragment }
                        .thenByDescending { it.score }
                        .thenBy { extractBookOrderNumber(it.seriesNum, it.title, it.snippet) }
                ),
                filteredOut = totalDropped,
                error = if (gotHtml) null else (host(site.url)?.lowercase()?.let { Net.lastFail[it] } ?: "не ответил")
            )
        }
    }

/**
 * Detailed genre search:
 * 1) Fetches direct genre category pages on sites (e.g. /genre/fantastika/, /section/fiction/) so real genre books are found even if the genre word isn't in the title.
 * 2) Runs targeted text queries for selected subgenres and extra keywords.
 */
suspend fun searchSiteByGenre(site: Site, filter: GenreFilter): SiteSearchOutcome =
    withContext(Dispatchers.IO) {
        Net.searchLimiter.withPermit {
            val cat = GENRE_CATEGORIES.firstOrNull { it.name.equals(filter.mainGenre, ignoreCase = true) }
            val relevantMap = LinkedHashMap<String, Book>()
            var totalDropped = 0

            val subList = filter.subgenres.toList()
            val extra = filter.extraKeywords.trim()

            // Step 1: Browse direct genre category pages when a main genre is selected
            if (cat != null && site.genrePaths.isNotEmpty()) {
                var foundFromGenrePage = false
                for (pathTpl in site.genrePaths) {
                    if (foundFromGenrePage) break
                    for (slug in cat.slugs.take(2)) {
                        val url = pathTpl.replace("{u}", site.url).replace("{slug}", slug)
                        val html = Net.get(url) ?: continue
                        val doc = Jsoup.parse(html, url)
                        val root = pruneForSearch(doc)
                        if (hasExplicitNoResults(root)) continue
                        val cards = parseCardsFromRoot(site, root, limit = 24)
                        if (cards.isEmpty()) continue
                        foundFromGenrePage = true
                        for (b in cards) {
                            var sc = 155
                            val fullText = foldSearchText("${b.title} ${b.series} ${b.author} ${b.reader} ${b.snippet}")
                            // Boost for matching selected subgenres
                            var subHits = 0
                            for (sg in subList) {
                                val sgTokens = queryTokens(sg)
                                if (sgTokens.any { tk -> fullText.contains(ruStem(tk)) }) {
                                    subHits++
                                    sc += 75
                                }
                            }
                            // Boost or require match for extra user keywords
                            if (extra.isNotBlank()) {
                                val kwScore = scoreBookRelevance(b, extra, SearchMode.ALL)
                                if (kwScore >= 40) {
                                    sc += kwScore
                                } else {
                                    totalDropped++
                                    continue
                                }
                            }
                            if (subList.isNotEmpty() && subHits == 0 && extra.isBlank()) {
                                // Still keep broad genre matches at lower priority if no subgenre hit yet
                                sc = 95
                            }
                            if (b.isFragment) sc = (sc * 0.6).toInt()
                            val prev = relevantMap[b.url]
                            if (prev == null || sc > prev.score) {
                                relevantMap[b.url] = b.copy(score = sc)
                            }
                        }
                        break
                    }
                }
            }

            // Step 2: Text search for specific subgenres and/or extra keywords
            val textQueries = LinkedHashSet<String>()
            if (subList.isNotEmpty() && extra.isNotBlank()) {
                textQueries.add("${subList.first()} $extra")
            }
            subList.take(2).forEach { textQueries.add(it) }
            if (extra.isNotBlank()) {
                if (filter.mainGenre.isNotBlank() && subList.isEmpty()) {
                    textQueries.add("${filter.mainGenre} $extra")
                }
                textQueries.add(extra)
            }
            if (textQueries.isEmpty() && filter.mainGenre.isNotBlank()) {
                textQueries.add(filter.mainGenre)
            }

            val templates = if (site.searchTemplates.isNotEmpty()) {
                site.searchTemplates
            } else {
                listOf(
                    "{u}/?s={q}",
                    "{u}/search/?q={q}",
                    "{u}/search?q={q}",
                    "{u}/index.php?do=search&subaction=search&story={q}",
                    "{u}/search/books?q={q}",
                    "{u}/poisk/?q={q}",
                    "{u}/search.php?q={q}",
                    "{u}/?q={q}"
                )
            }

            for (tq in textQueries.take(2)) {
                val encoded = URLEncoder.encode(tq, "UTF-8")
                var hitForTq = false
                if (site.tryDlePost) {
                    val postUrl = "${site.url}/index.php?do=search"
                    val postHtml = Net.postForm(
                        postUrl,
                        mapOf(
                            "do" to "search",
                            "subaction" to "search",
                            "search_start" to "0",
                            "full_search" to "0",
                            "result_from" to "1",
                            "story" to tq
                        )
                    )
                    if (postHtml != null) {
                        val (outcome, _) = evaluateSearchHtml(site, postUrl, postHtml, tq, SearchMode.GENRE)
                        totalDropped += outcome.filteredOut
                        for (b in outcome.relevant) {
                            hitForTq = true
                            val boosted = b.copy(score = b.score + 40)
                            val prev = relevantMap[boosted.url]
                            if (prev == null || boosted.score > prev.score) relevantMap[boosted.url] = boosted
                        }
                    }
                }
                if (!hitForTq) {
                    for (tpl in templates.take(2)) {
                        val url = tpl.replace("{u}", site.url).replace("{q}", encoded)
                        val html = Net.get(url) ?: continue
                        val (outcome, _) = evaluateSearchHtml(site, url, html, tq, SearchMode.GENRE)
                        totalDropped += outcome.filteredOut
                        for (b in outcome.relevant) {
                            hitForTq = true
                            val boosted = b.copy(score = b.score + 40)
                            val prev = relevantMap[boosted.url]
                            if (prev == null || boosted.score > prev.score) relevantMap[boosted.url] = boosted
                        }
                        if (hitForTq) break
                    }
                }
            }

            SiteSearchOutcome(
                relevant = relevantMap.values.sortedWith(
                    compareBy<Book> { it.isFragment }
                        .thenByDescending { it.score }
                ),
                filteredOut = totalDropped
            )
        }
    }

/**
 * Loads all books belonging to a cycle strictly in reading order (1, 2, 3, ...).
 * 1) Fetches the cycle's dedicated page (`seriesUrl`) directly when available.
 * 2) Supplements/falls back to searching top active sites in CYCLE mode when needed.
 */
suspend fun loadCycleBooks(
    seriesName: String,
    seriesUrl: String,
    currentBook: Book,
    activeSites: List<Site>
): List<List<Book>> = withContext(Dispatchers.IO) {
    val collected = ArrayList<Book>()
    val cleanSeries = cleanDisplayText(seriesName)
    if (cleanSeries.isBlank() && seriesUrl.isBlank()) return@withContext emptyList()

    // Step 1: Direct fetch of the cycle page on the book's site (most accurate ordering!)
    if (seriesUrl.startsWith("http")) {
        val site = SITES.find { it.name == currentBook.site }
            ?: SITES.find { host(it.url) == host(seriesUrl) }
        if (site != null) {
            val html = Net.get(seriesUrl)
            if (!html.isNullOrBlank()) {
                val doc = Jsoup.parse(html, seriesUrl)
                val root = pruneForSearch(doc)
                val parsed = parseCardsFromRoot(
                    site = site,
                    root = root,
                    forcedSeries = cleanSeries.ifBlank { "Цикл" },
                    limit = 50
                )
                parsed.forEachIndexed { idx, b ->
                    val ord = extractBookOrderNumber(b.seriesNum, b.title, b.snippet, idx + 1)
                    collected.add(
                        b.copy(
                            series = cleanSeries.ifBlank { b.series },
                            seriesNum = b.seriesNum.ifBlank { formatOrderLabel(ord) },
                            seriesUrl = seriesUrl,
                            score = 300
                        )
                    )
                }
            }
        }
    }

    // Step 2: If direct page didn't return enough books, search top priority active sites for the cycle
    if (collected.size < 2 && cleanSeries.isNotBlank()) {
        val searchTargets = activeSites
            .sortedByDescending { it.priority }
            .take(14)
        val extra = coroutineScope {
            searchTargets.map { s ->
                async {
                    withTimeoutOrNull(11_000L) { searchSite(s, cleanSeries, SearchMode.CYCLE) }
                        ?.relevant ?: emptyList()
                }
            }.awaitAll().flatten()
        }
        val targetFold = foldSearchText(cleanSeries)
        val targetTokens = queryTokens(cleanSeries)
        for (b in extra) {
            val bSeriesFold = foldSearchText(b.series)
            val bTitleFold = foldSearchText(b.title)
            val bSnipFold = foldSearchText(b.snippet)
            val belongs = when {
                bSeriesFold.isNotBlank() && (bSeriesFold.contains(targetFold) || targetFold.contains(bSeriesFold)) -> true
                bSeriesFold.isNotBlank() && targetTokens.isNotEmpty() && targetTokens.all { bSeriesFold.contains(ruStem(it)) } -> true
                targetFold.length >= 4 && (bTitleFold.contains(targetFold) || bSnipFold.contains("цикл $targetFold") || bSnipFold.contains("серия $targetFold")) -> true
                else -> false
            }
            if (belongs) {
                val ord = extractBookOrderNumber(b.seriesNum, b.title, b.snippet)
                collected.add(
                    b.copy(
                        series = cleanSeries,
                        seriesNum = b.seriesNum.ifBlank { formatOrderLabel(ord) }
                    )
                )
            }
        }
    }

    if (collected.isEmpty()) return@withContext emptyList()

    // Ensure the currently opened book is represented in the list
    if (collected.none { it.url == currentBook.url }) {
        val curOrd = extractBookOrderNumber(currentBook.seriesNum, currentBook.title, currentBook.snippet)
        collected.add(
            currentBook.copy(
                series = cleanSeries.ifBlank { currentBook.series },
                seriesNum = currentBook.seriesNum.ifBlank { formatOrderLabel(curOrd) },
                seriesUrl = seriesUrl.ifBlank { currentBook.seriesUrl }
            )
        )
    }

    // Group duplicate editions of each book in the cycle and sort STRICTLY in reading order (1, 2, 3, ...)
    groupBooks(collected).sortedWith(
        compareBy<List<Book>> { grp ->
            val lead = grp.first()
            extractBookOrderNumber(lead.seriesNum, lead.title, lead.snippet)
        }.thenBy { it.first().title.lowercase() }
    )
}

/**
 * Searches across other active sites for alternative voiceovers / working sources of the exact same book.
 * Streams each discovered match immediately via [onFound].
 */
suspend fun findAlternativeVoiceovers(
    book: Book,
    authorHint: String,
    activeSites: List<Site>,
    existingUrls: Set<String>,
    onFound: suspend (Book) -> Unit
): List<Book> = withContext(Dispatchers.IO) {
    val cleanTitle = cleanDisplayText(book.title)
    if (VkAudiobooksClient.isVkBlockedTitleOrPage(cleanTitle)) return@withContext emptyList()
    val (coreTitleRaw, extractedAuthor) = splitAuthorAndTitle(cleanTitle, authorHint.ifBlank { book.author })
    val coreTitle = coreTitleRaw.ifBlank { cleanTitle }
    val titleNorm = norm(cleanTitle)
    val coreNorm = norm(coreTitle)
    if (titleNorm.length < 3 && coreNorm.length < 3) return@withContext emptyList()

    val bookOrd = extractBookOrderNumber(book.seriesNum, cleanTitle, book.snippet)
    val effectiveAuthor = extractedAuthor.ifBlank { cleanDisplayText(authorHint) }
    val authorSurname = effectiveAuthor.split(" ").lastOrNull { it.length >= 3 }.orEmpty()
    val authorSurnameFold = foldSearchText(authorSurname)
    val query = when {
        coreTitle.length <= 16 && authorSurname.isNotBlank() -> "$coreTitle $authorSurname"
        else -> coreTitle
    }

    val targets = activeSites
        .filter { !it.previewHeavy }
        .sortedByDescending { it.priority }
        .take(24)

    val found = java.util.Collections.synchronizedList(ArrayList<Book>())
    val seenUrls = java.util.Collections.synchronizedSet(HashSet(existingUrls))

    coroutineScope {
        targets.map { site ->
            async {
                val searchModeForAlt = if (coreTitle.length <= 14 && authorSurname.isNotBlank()) SearchMode.ALL else SearchMode.BOOK
                val outcome = withTimeoutOrNull(10_000L) { searchSite(site, query, searchModeForAlt) }
                    ?: return@async
                for (cand in outcome.relevant) {
                    if (cand.isFragment || cand.url in seenUrls) continue
                    val candNorm = norm(cand.title)
                    val (candCore, _) = splitAuthorAndTitle(cand.title, cand.author)
                    val candCoreNorm = norm(candCore)
                    if (candNorm.length < 3 && candCoreNorm.length < 3) continue

                    val exactOrCoreMatch = (candNorm == titleNorm) ||
                        (coreNorm.length >= 3 && (candNorm == coreNorm || candCoreNorm == coreNorm))
                    val containsMatch = (minOf(candNorm.length, titleNorm.length) >= 6 && (candNorm.contains(titleNorm) || titleNorm.contains(candNorm))) ||
                        (minOf(candNorm.length, coreNorm.length) >= 5 && (candNorm.contains(coreNorm) || coreNorm.contains(candNorm)))
                    val fuzzyMatch = (candNorm.length >= 8 && titleNorm.length >= 8 && kotlin.math.abs(candNorm.length - titleNorm.length) <= 3 && lev(candNorm, titleNorm) <= 3) ||
                        (candCoreNorm.length >= 7 && coreNorm.length >= 7 && kotlin.math.abs(candCoreNorm.length - coreNorm.length) <= 2 && lev(candCoreNorm, coreNorm) <= 2)

                    val titleMatches = exactOrCoreMatch || containsMatch || fuzzyMatch
                    if (!titleMatches) continue

                    // For very short book titles (e.g. "Серый"), verify author surname matches if candidate has author/snippet info
                    if (coreNorm.length <= 6 && authorSurnameFold.length >= 4) {
                        val candMetaFold = foldSearchText("${cand.title} ${cand.author} ${cand.snippet}")
                        val surnameStem = ruStem(authorSurnameFold)
                        if (cand.author.isNotBlank() && surnameStem !in candMetaFold) {
                            continue
                        }
                    }

                    // If both have explicit cycle book numbers, ensure we don't confuse Book 1 with Book 2!
                    val candOrd = extractBookOrderNumber(cand.seriesNum, cand.title, cand.snippet)
                    if (bookOrd < 500.0 && candOrd < 500.0 && kotlin.math.abs(bookOrd - candOrd) > 0.01) {
                        continue
                    }

                    if (seenUrls.add(cand.url)) {
                        found.add(cand)
                        onFound(cand)
                    }
                }
            }
        }.awaitAll()
    }

    found.sortedWith(
        compareBy<Book> { it.isFragment }
            .thenByDescending { it.reader.isNotBlank() }
            .thenByDescending { SITES.find { s -> s.name == it.site }?.priority ?: 0 }
    )
}

suspend fun loadNews(s: Site): List<Book> = withContext(Dispatchers.IO) {
    val h = Net.get(s.url) ?: return@withContext emptyList()
    val doc = Jsoup.parse(h, s.url)
    val root = pruneForSearch(doc)
    parseCardsFromRoot(s, root, limit = 6).filter { !it.isFragment }
}

fun isOnline(ctx: Context): Boolean {
    return runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching true
        val net = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
}

suspend fun download(ctx: Context, url: String, name: String, referer: String = ""): String? = withContext(Dispatchers.IO) {
    runCatching {
        val f = File(ctx.filesDir, "dl/$name")
        f.parentFile?.mkdirs()
        if (f.exists() && f.length() > 1024L) return@runCatching f.path
        val st = Store(ctx)
        var extraCookie = ""
        var extraAuth = ""
        var effReferer = referer
        val effectiveUrl = when {
            YandexBooksClient.isYandexBookTrackUri(url) -> {
                val (bUuid, tId) = YandexBooksClient.parseTrackUri(url)
                effReferer = "https://books.yandex.ru/"
                extraCookie = st.ybCookie
                if (st.ybToken.isNotBlank()) extraAuth = "OAuth ${st.ybToken}"
                YandexBooksClient.resolveTrackStreamUrlBlocking(bUuid, tId, st.ybCookie, st.ybToken)
                    ?: return@runCatching null
            }
            VkAudiobooksClient.isVkTrackUri(url) -> {
                val spec = VkAudiobooksClient.extractTrackSpecFromUri(url)
                effReferer = "https://m.vk.com/"
                extraCookie = st.vkCookie
                VkAudiobooksClient.resolveTrackStreamUrlBlocking(spec, st.vkCookie, st.vkToken, st.vkUid)
                    ?: return@runCatching null
            }
            else -> url
        }
        val rb = Request.Builder()
            .url(effectiveUrl)
            .header("User-Agent", Net.UA)
            .header("Accept", "*/*")
        if (effReferer != NO_REFERER_SENTINEL) {
            val finalRef = effReferer.ifBlank { siteOrigin(effectiveUrl) }
            if (finalRef.isNotBlank()) rb.header("Referer", finalRef)
        }
        val finalCookie = extraCookie.ifBlank { st.currentStreamCookie }.ifBlank { Net.cookiesForUrl(effectiveUrl) }
        if (finalCookie.isNotBlank()) rb.header("Cookie", finalCookie)
        if (extraAuth.isNotBlank()) rb.header("Authorization", extraAuth)

        val tmp = File(f.parentFile, "$name.part")
        var downloadedOk = false
        for (attempt in 0..2) {
            try {
                Net.http.newCall(rb.build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val ct = r.header("Content-Type")?.lowercase().orEmpty()
                    if (ct.contains("text/html") || ct.contains("application/json")) throw IOException("HTML/JSON ответ")
                    r.body!!.byteStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                }
                downloadedOk = true
                break
            } catch (e: Exception) {
                if (attempt < 2) delay(700L * (attempt + 1))
            }
        }
        if (!downloadedOk || !tmp.exists() || tmp.length() < 1024L) {
            tmp.delete()
            return@runCatching null
        }
        if (f.exists()) f.delete()
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
        f.path
    }.getOrNull()
}

/**
 * Скачивает HLS-поток (m3u8) в один локальный файл: разрешает master-плейлист,
 * выбирает лучший аудио-вариант, скачивает все сегменты и склеивает их.
 * Возвращает путь к файлу или null при неудаче.
 */
suspend fun downloadHls(ctx: Context, playlistUrl: String, name: String, referer: String = ""): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            var pl = Net.get(playlistUrl, fresh = true, referer = referer) ?: return@runCatching null
            val base = playlistUrl.substringBeforeLast('/') + "/"
            fun resolve(u: String): String = if (u.startsWith("http")) u else base + u.trimStart('/')

            // Master-плейлист: выбираем вариант с наибольшим битрейтом
            if (pl.contains("#EXT-X-STREAM-INF")) {
                val variants = Regex("""#EXT-X-STREAM-INF:[^\n]*\n\s*(\S+)""")
                    .findAll(pl).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
                if (variants.isEmpty()) return@runCatching null
                val chosen = variants.maxByOrNull { v ->
                    Regex("""BANDWIDTH=(\d+)""").find(pl.substringBefore(v))?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                } ?: variants.last()
                val vPl = Net.get(resolve(chosen), fresh = true, referer = referer) ?: return@runCatching null
                pl = vPl
            }

            // Сегменты медиа-плейлиста (строки, не начинающиеся с '#')
            val segments = Regex("""^([^#\s][^\n]*)$""", RegexOption.MULTILINE).findAll(pl)
                .map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
            if (segments.isEmpty()) return@runCatching null

            val ext = when {
                segments.first().contains(".aac", true) -> "m4a"
                segments.first().contains(".m4s", true) -> "m4a"
                else -> "ts"
            }
            val f = File(ctx.filesDir, "dl/$name.$ext")
            f.parentFile?.mkdirs()
            if (f.exists() && f.length() > 1024L) return@runCatching f.path

            val tmp = File(f.parentFile, "$name.$ext.part")
            var downloadedSegments = 0
            try {
                tmp.outputStream().use { out ->
                    for ((i, seg) in segments.withIndex()) {
                        val segUrl = resolve(seg)
                        val rb = Request.Builder().url(segUrl).header("User-Agent", Net.UA).header("Accept", "*/*")
                        if (referer.isNotBlank() && referer != NO_REFERER_SENTINEL) rb.header("Referer", referer)
                        val ck = Net.cookiesForUrl(segUrl)
                        if (ck.isNotBlank()) rb.header("Cookie", ck)
                        Net.http.newCall(rb.build()).execute().use { r ->
                            if (!r.isSuccessful) throw IOException("сегмент $i: HTTP ${r.code}")
                            r.body!!.byteStream().use { ins -> ins.copyTo(out) }
                        }
                        downloadedSegments++
                    }
                }
            } catch (e: Exception) {
                tmp.delete()
                return@runCatching null
            }
            if (downloadedSegments < segments.size || !tmp.exists() || tmp.length() < 1024L) {
                tmp.delete()
                return@runCatching null
            }
            if (f.exists()) f.delete()
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
            f.path
        }.getOrNull()
    }

suspend fun downloadCover(ctx: Context, coverUrl: String?, bookUrl: String): String? = withContext(Dispatchers.IO) {
    val src = coverUrl?.trim().orEmpty()
    if (!src.startsWith("http://") && !src.startsWith("https://")) return@withContext null
    runCatching {
        val dir = File(ctx.filesDir, "dl/covers").apply { mkdirs() }
        val out = File(dir, "cov_${bookUrl.hashCode().toUInt().toString(16)}.jpg")
        if (out.exists() && out.length() > 256L) return@runCatching out.absolutePath
        val rb = Request.Builder()
            .url(src)
            .header("User-Agent", Net.UA)
            .header("Referer", siteOrigin(src))
        Net.http.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) return@runCatching null
            val bytes = r.body?.bytes() ?: return@runCatching null
            if (bytes.size < 256) return@runCatching null
            out.writeBytes(bytes)
        }
        out.absolutePath
    }.getOrNull()
}

suspend fun meta(b: Book, ctx: Context? = null): Meta = withContext(Dispatchers.IO) {
    if (YandexBooksClient.isYandexBooksUrl(b.url)) {
        val st = ctx?.let { Store(it) }
        val yb = YandexBooksClient.fetchBookDetail(b.url, st?.ybCookie.orEmpty(), st?.ybToken.orEmpty())
        if (yb != null) return@withContext yb.meta
        return@withContext Meta(
            title = b.title.takeIf { isHumanReadableTitle(it) }.orEmpty(),
            author = b.author,
            reader = b.reader,
            dur = b.dur,
            cover = b.cover.orEmpty(),
            isFragment = false
        )
    }
    if (VkAudiobooksClient.isVkUrl(b.url)) {
        val st = ctx?.let { Store(it) }
        val vk = VkAudiobooksClient.fetchVkLinkDetail(ctx, b.url, st?.vkCookie.orEmpty(), st?.vkToken.orEmpty(), st?.vkUid ?: 0L)
        if (vk != null) return@withContext vk.meta
        return@withContext Meta(
            title = b.title.takeIf { isHumanReadableTitle(it) && !VkAudiobooksClient.isVkBlockedTitleOrPage(it) }.orEmpty(),
            author = b.author,
            reader = b.reader,
            dur = b.dur,
            cover = b.cover.orEmpty(),
            isFragment = false
        )
    }
    if (isDirectAudioStreamUrl(b.url) || isDirectM3uPlaylistUrl(b.url)) {
        val directTitle = cleanDisplayText(b.title).ifBlank { humanizeSlug(b.url) }.ifBlank { "Аудиокнига по ссылке" }
        return@withContext Meta(
            title = directTitle,
            author = b.author,
            reader = b.reader,
            dur = b.dur,
            series = b.series,
            seriesNum = b.seriesNum,
            seriesUrl = b.seriesUrl,
            cover = b.cover.orEmpty(),
            isFragment = false
        )
    }
    val h = Net.get(b.url) ?: return@withContext Meta(
        title = b.title,
        author = b.author,
        reader = b.reader,
        dur = b.dur,
        series = b.series,
        seriesNum = b.seriesNum,
        seriesUrl = b.seriesUrl,
        cover = b.cover.orEmpty(),
        isFragment = b.isFragment
    )
    val d = Jsoup.parse(h, b.url)
    val mainEl = d.clone().apply { select("header, footer, nav, aside, .sidebar, .comments").remove() }
    val mainText = mainEl.body().text()
    val t = d.body().text()

    val titleCandidates = listOfNotNull(
        d.selectFirst("h1[itemprop=name]")?.text(),
        d.selectFirst(".caption__article-main")?.text(),
        d.selectFirst(".book_title, .book-title, .article__title")?.text(),
        d.selectFirst("h1")?.text(),
        d.selectFirst("meta[property=og:title]")?.attr("content")
    ).map { cleanDisplayText(it) }
    val realTitle = titleCandidates.firstOrNull { isHumanReadableTitle(it) }
        ?: cleanDisplayText(b.title).takeIf { isHumanReadableTitle(it) }
        ?: humanizeSlug(b.url)

    val domAuthor = (
        listOfNotNull(mainEl.selectFirst("[itemprop=author]")?.text()) +
            mainEl.select("a[href*=/author/], a[href*=/authors/]").mapNotNull { el ->
                if (isSpecificPersonLink(el)) el.text() else null
            }
        ).map { cleanDisplayText(it) }.firstOrNull { isValidPersonName(it) } ?: ""
    val rawAuthor = domAuthor.ifBlank { cleanDisplayText(field(mainText, "Автор(?:ы)?|Автор книги")) }
        .ifBlank { cleanDisplayText(field(t, "Автор(?:ы)?|Автор книги")) }
        .ifBlank { b.author }
    val cleanAuthor = rawAuthor.takeIf { isValidPersonName(it) } ?: ""

    val domReader = mainEl.select("a[href*=/performer/], a[href*=/reader/], a[href*=/readers/], a[href*=/chtets/]")
        .mapNotNull { el -> if (isSpecificPersonLink(el)) cleanDisplayText(el.text()) else null }
        .firstOrNull { isValidPersonName(it) } ?: ""
    val rawReader = domReader.ifBlank { cleanDisplayText(field(mainText, "Читает|Читают|Чтец|Чтецы|Исполнитель|Озвучивает")) }
        .ifBlank { cleanDisplayText(field(t, "Читает|Читают|Чтец|Чтецы|Исполнитель|Озвучивает")) }
        .ifBlank { b.reader }
    val cleanReader = rawReader.takeIf { isValidPersonName(it) } ?: ""

    val domSeriesEls = d.select(
        "a[href*=/series/], a[href*=/serie/], a[href*=/cycle/], a[href*=/cikl/], a[href*=/seriya/], .book_serie a, .series a"
    )
    val regexSeries = field(t, "Цикл|Серия|Из цикла|Из серии")
    var cleanSeries = ""
    var cleanSeriesNum = ""
    var cleanSeriesUrl = b.seriesUrl
    val bHost = host(b.url)

    for (el in domSeriesEls) {
        val (sName, sNum) = parseSeriesInfo(el.text())
        if (sName.isNotBlank()) {
            cleanSeries = sName
            cleanSeriesNum = sNum.ifBlank { b.seriesNum }
            val href = el.absUrl("href").substringBefore('#').trim()
            if (href.startsWith("http") && (bHost == null || host(href) == bHost)) {
                cleanSeriesUrl = href
            }
            break
        }
    }
    if (cleanSeries.isBlank()) {
        val extraCands = listOfNotNull(
            d.selectFirst("[itemprop=isPartOf]")?.text(),
            regexSeries,
            b.series
        )
        for (cand in extraCands) {
            val (sName, sNum) = parseSeriesInfo(cand)
            if (sName.isNotBlank()) {
                cleanSeries = sName
                cleanSeriesNum = sNum.ifBlank { b.seriesNum }
                break
            }
        }
    }
    if (cleanSeries.isNotBlank() && cleanSeriesNum.isBlank()) {
        val ord = extractBookOrderNumber("", realTitle, regexSeries)
        if (ord < 999.0) cleanSeriesNum = formatOrderLabel(ord)
    }

    val dur = cleanDisplayText(field(t, "Время|Длительность|Продолжительность")).ifBlank { b.dur }
    val genre = cleanDisplayText(field(t, "Жанр|Жанры"))
    val desc = cleanDisplayText(
        d.selectFirst("meta[property=og:description]")?.attr("content")
            ?: d.selectFirst("meta[name=description]")?.attr("content")
            ?: ""
    ).take(520)

    val coverCandidates = listOfNotNull(
        d.selectFirst("meta[property=og:image]")?.absUrl("content"),
        d.selectFirst("meta[name=twitter:image]")?.absUrl("content"),
        d.selectFirst("link[rel=image_src]")?.absUrl("href"),
        extractImageFrom(d.selectFirst(".book_cover, .book-cover, .fimg, .poster, .cover, [itemprop=image]")),
        extractImageFrom(mainEl.selectFirst("article, main, #dle-content, .content"))
    ).map { it.trim() }.filter { x ->
        val low = x.lowercase()
        x.startsWith("http") && !low.endsWith(".svg") && "logo" !in low && "favicon" !in low && "avatar" !in low
    }
    val resolvedCover = b.cover?.takeIf { it.isNotBlank() } ?: coverCandidates.firstOrNull().orEmpty()

    val previewHeavy = SITES.find { it.name == b.site }?.previewHeavy == true
    val isFrag = detectFragmentMarker(mainText, previewHeavySite = previewHeavy)

    Meta(
        title = realTitle,
        author = cleanAuthor,
        reader = cleanReader,
        dur = dur,
        genre = genre,
        series = cleanSeries,
        seriesNum = cleanSeriesNum,
        seriesUrl = cleanSeriesUrl,
        desc = desc,
        cover = resolvedCover,
        isFragment = isFrag
    )
}

// ============================================================================
// FULL-BOOK PLAYLIST EXTRACTION ENGINE
// ============================================================================

private fun resolveAudioUrl(raw: String, baseUrl: String): String? {
    val unescaped = raw.replace("\\/", "/").trim(' ', '"', '\'', '\\', '\r', '\n')
    if (unescaped.isBlank() || unescaped.startsWith("data:") || unescaped.startsWith("blob:")) return null

    // Handle Playerjs multi-source / quality syntax: "[128k]https://a.mp3,[64k]https://b.mp3" or "https://a.mp3 or https://b.mp3"
    val parts = unescaped
        .split(Regex("""\s+or\s+|,(?=\s*(?:\[[^\]]+\])?(?:https?:|//|/))""", RegexOption.IGNORE_CASE))
        .map { it.replace(Regex("""^\[[^\]]{1,24}\]\s*"""), "").trim() }
        .filter { it.isNotBlank() }

    for (cleaned in parts) {
        val abs = when {
            cleaned.startsWith("http://") || cleaned.startsWith("https://") -> cleaned
            cleaned.startsWith("//") -> "https:$cleaned"
            else -> runCatching { URI(baseUrl).resolve(cleaned).toString() }.getOrNull()
        } ?: continue
        if (!AUDIO_EXT_RX.containsMatchIn(abs)) continue
        if (isLikelyUiOrAdAudio(abs)) continue
        return abs
    }
    return null
}

private fun cleanChapterLabel(raw: String, index: Int): String {
    val c = cleanDisplayText(raw)
        .replace(Regex("""\.(mp3|m4a|m4b|ogg|m3u8)$""", RegexOption.IGNORE_CASE), "")
        .replace('_', ' ')
        .trim()
    return if (isHumanReadableTitle(c) && !NUMERIC_ONLY_RX.matches(c)) c else "Часть ${index + 1}"
}

private val JSON_TITLE_THEN_URL_RX = Regex(
    """["'](?:title|comment|name)["']\s*:\s*["']([^"']{1,140})["'][^\}]{0,900}["'](?:url|file|src|mp3|link)["']\s*:\s*["']([^"']+\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?[^"']*)?)["']""",
    RegexOption.IGNORE_CASE
)

private val JSON_URL_THEN_TITLE_RX = Regex(
    """["'](?:url|file|src|mp3|link)["']\s*:\s*["']([^"']+\.(?:mp3|m4a|m4b|ogg|m3u8)(?:\?[^"']*)?)["'][^\}]{0,900}["'](?:title|comment|name)["']\s*:\s*["']([^"']{1,140})["']""",
    RegexOption.IGNORE_CASE
)

private val STRUCTURED_PLAYLIST_START_RX = Regex(
    """(?:new\s+BookPlayer\s*\([^,\[]*,\s*|["']?(?:playlist|tracks|files|file|items|book_playlist|audio_playlist)["']?\s*[:=]\s*)\[""",
    RegexOption.IGNORE_CASE
)

private fun extractBalancedJsonArray(src: String, openBracketIdx: Int): String? {
    if (openBracketIdx < 0 || openBracketIdx >= src.length || src[openBracketIdx] != '[') return null
    var depth = 0
    var inStr = false
    var strQuote = '"'
    var escaped = false
    val maxEnd = minOf(src.length, openBracketIdx + 350_000)
    for (i in openBracketIdx until maxEnd) {
        val ch = src[i]
        if (inStr) {
            if (escaped) {
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == strQuote) {
                inStr = false
            }
        } else {
            when (ch) {
                '"', '\'' -> {
                    inStr = true
                    strQuote = ch
                }
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return src.substring(openBracketIdx, i + 1)
                }
            }
        }
    }
    return null
}

/**
 * Parses real structured JS/JSON playlist arrays used by knigavuhe.org (BookPlayer), Playerjs, akniga, etc.
 * Walks nested folders (Playerjs `folder: [...]`) and skips errored/empty tracks cleanly.
 */
private fun extractStructuredJsPlaylists(html: String, baseUrl: String): List<Pair<String, String>> {
    val out = LinkedHashMap<String, String>()

    fun walkArray(arr: JSONArray) {
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) ?: continue
            when (item) {
                is String -> {
                    val u = resolveAudioUrl(item, baseUrl) ?: continue
                    if (u !in out) out[u] = ""
                }
                is org.json.JSONObject -> {
                    val nested = item.optJSONArray("folder") ?: item.optJSONArray("items")
                    if (nested != null && nested.length() > 0) {
                        walkArray(nested)
                        continue
                    }
                    val errVal = item.opt("error")
                    val hasErr = (errVal is Boolean && errVal) || (errVal is Int && errVal != 0)
                    if (hasErr) continue

                    val rawUrl = listOf(
                        item.optString("url", ""),
                        item.optString("file", ""),
                        item.optString("src", ""),
                        item.optString("mp3", ""),
                        item.optString("link", "")
                    ).firstOrNull { it.isNotBlank() }.orEmpty()
                    val u = resolveAudioUrl(rawUrl, baseUrl) ?: continue
                    val rawTitle = item.optString("title", "")
                        .ifBlank { item.optString("comment", "") }
                        .ifBlank { item.optString("name", "") }
                    if (u !in out || (out[u].isNullOrBlank() && rawTitle.isNotBlank())) {
                        out[u] = rawTitle
                    }
                }
            }
        }
    }

    for (m in STRUCTURED_PLAYLIST_START_RX.findAll(html)) {
        val openIdx = m.range.last
        val rawArr = extractBalancedJsonArray(html, openIdx) ?: continue
        val parsed = runCatching { JSONArray(rawArr) }.getOrNull() ?: continue
        walkArray(parsed)
    }

    return out.entries.mapIndexed { idx, (u, rawTitle) ->
        cleanChapterLabel(rawTitle, idx) to u
    }
}

private val EXT_PLAYLIST_RX = Regex(
    """(?:data-playlist\s*=\s*|["']?(?:file|playlist|pl|playlist_url)["']?\s*[:=]\s*)["']([^"'\s<>]+\.(?:txt|json|m3u)(?:\?[^"']*)?|[^"'\s<>]*/(?:playlist|ajax/b)[^"'\s<>]*)["']""",
    RegexOption.IGNORE_CASE
)

private fun extractJsonPlaylist(text: String, baseUrl: String): List<Pair<String, String>> {
    val normalized = text.replace("\\/", "/")
    val out = LinkedHashMap<String, String>()

    for (m in JSON_TITLE_THEN_URL_RX.findAll(normalized)) {
        val url = resolveAudioUrl(m.groupValues[2], baseUrl) ?: continue
        if (url !in out) out[url] = m.groupValues[1]
    }
    for (m in JSON_URL_THEN_TITLE_RX.findAll(normalized)) {
        val url = resolveAudioUrl(m.groupValues[1], baseUrl) ?: continue
        if (url !in out) out[url] = m.groupValues[2]
    }

    return out.entries.mapIndexed { idx, (u, rawTitle) ->
        cleanChapterLabel(rawTitle, idx) to u
    }
}

private fun extractM3uPlaylist(text: String, baseUrl: String): List<Pair<String, String>> {
    // Do not split HLS media segment playlists (.ts chunks)
    if (text.contains("#EXT-X-TARGETDURATION", ignoreCase = true) || text.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
        return emptyList()
    }
    val out = LinkedHashMap<String, String>()
    var pendingTitle = ""
    for (line in text.lines()) {
        val trimmed = line.trim()
        if (trimmed.isBlank()) continue
        if (trimmed.startsWith("#EXTINF", ignoreCase = true)) {
            pendingTitle = trimmed.substringAfter(',', "").trim()
        } else if (!trimmed.startsWith("#")) {
            val url = resolveAudioUrl(trimmed, baseUrl)
            if (url != null && url !in out) {
                out[url] = pendingTitle
            }
            pendingTitle = ""
        }
    }
    return out.entries.mapIndexed { idx, (u, t) -> cleanChapterLabel(t, idx) to u }
}

private fun extractDomPlaylist(doc: Document, baseUrl: String): List<Pair<String, String>> {
    val out = LinkedHashMap<String, String>()
    val attrNames = listOf("data-url", "data-mp3", "data-file", "data-src", "data-track", "src", "href")
    val els = doc.select(
        "[data-url], [data-mp3], [data-file], [data-src], [data-track], audio[src], audio source[src], .playlist li, .track, .chapter, a[href$=.mp3], a[href$=.m4a], a[href$=.m4b]"
    )
    for (el in els) {
        var foundUrl: String? = null
        for (attr in attrNames) {
            val v = el.attr(attr)
            if (v.isNotBlank()) {
                val resolved = resolveAudioUrl(v, baseUrl)
                if (resolved != null) {
                    foundUrl = resolved
                    break
                }
            }
        }
        if (foundUrl != null && foundUrl !in out) {
            val rawLabel = el.attr("data-title")
                .ifBlank { el.attr("title") }
                .ifBlank { el.text() }
            out[foundUrl] = rawLabel
        }
    }
    return out.entries.mapIndexed { idx, (u, rawLabel) ->
        cleanChapterLabel(rawLabel, idx) to u
    }
}

private fun extractAllDirectAudioUrls(text: String, baseUrl: String): List<Pair<String, String>> {
    val normalized = text.replace("\\/", "/")
    val out = LinkedHashSet<String>()
    for (m in AUDIO_ABS_RX.findAll(normalized)) {
        resolveAudioUrl(m.value, baseUrl)?.let { out.add(it) }
    }
    for (m in AUDIO_REL_RX.findAll(normalized)) {
        resolveAudioUrl(m.groupValues[1], baseUrl)?.let { out.add(it) }
    }
    return out.mapIndexed { idx, u -> "Часть ${idx + 1}" to u }
}

private fun mergeTracks(vararg lists: List<Pair<String, String>>): List<Pair<String, String>> {
    val byUrl = LinkedHashMap<String, String>()
    for (list in lists) {
        for ((label, url) in list) {
            if (isLikelyUiOrAdAudio(url) || isRadioChapterLabel(label)) continue
            val prev = byUrl[url]
            if (prev == null || (prev.startsWith("Часть ") && !label.startsWith("Часть "))) {
                byUrl[url] = label
            }
        }
    }
    // If we have BOTH full tracks and sample/fragment tracks, drop the sample tracks!
    val hasFull = byUrl.keys.any { !isFragmentAudioUrl(it) }
    var filtered = if (hasFull) byUrl.filterKeys { !isFragmentAudioUrl(it) } else byUrl

    // Drop lone outlier tracks from unrelated third-party domains (typical of embedded radio/ad widgets)
    if (filtered.size >= 3) {
        val domainCounts = filtered.keys.groupingBy { baseDomain(it) }.eachCount()
        val topDomain = domainCounts.maxByOrNull { it.value }
        if (topDomain != null && topDomain.key.isNotBlank() && topDomain.value >= 2) {
            val cleaned = filtered.filterKeys { u ->
                val dom = baseDomain(u)
                dom == topDomain.key || (domainCounts[dom] ?: 0) >= 2
            }
            if (cleaned.isNotEmpty()) filtered = cleaned
        }
    }

    return filtered.entries.mapIndexed { idx, (u, label) ->
        val finalLabel = if (label.isBlank() || NUMERIC_ONLY_RX.matches(label)) "Часть ${idx + 1}" else label
        finalLabel to u
    }
}

private fun fetchExternalPlaylists(html: String, baseUrl: String): List<Pair<String, String>> {
    val normalized = html.replace("\\/", "/")
    val playlistUrls = LinkedHashSet<String>()
    for (m in EXT_PLAYLIST_RX.findAll(normalized)) {
        val raw = m.groupValues[1].trim()
        if (raw.isBlank() || AUDIO_EXT_RX.containsMatchIn(raw)) continue
        val resolved = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            else -> runCatching { URI(baseUrl).resolve(raw).toString() }.getOrNull()
        } ?: continue
        playlistUrls.add(resolved)
    }

    val collected = ArrayList<List<Pair<String, String>>>()
    for (plUrl in playlistUrls.take(2)) {
        val body = Net.get(plUrl, referer = baseUrl) ?: continue
        val fromJson = extractJsonPlaylist(body, plUrl)
        if (fromJson.isNotEmpty()) {
            collected.add(fromJson)
        } else {
            val fromM3u = extractM3uPlaylist(body, plUrl)
            if (fromM3u.isNotEmpty()) collected.add(fromM3u)
            else {
                val direct = extractAllDirectAudioUrls(body, plUrl)
                if (direct.isNotEmpty()) collected.add(direct)
            }
        }
    }
    return if (collected.isEmpty()) emptyList() else mergeTracks(*collected.toTypedArray())
}

/**
 * Full-book audio extractor:
 * 1) Parses full chapter playlists from inline JSON, external playlist files, DOM chapter lists, and direct links.
 * 2) Detects preview/excerpt/LitRes-only pages and reports `isFragment = true`.
 * 3) Falls back to Deep WebView Playlist Extractor (hooks XHR/Fetch JSON playlists + DOM/JS player arrays)
 *    when static HTML yields 0 chapters or only a single ambiguous link on a JS-player page.
 */
suspend fun audio(ctx: Context, b: Book): AudioResult {
    if (YandexBooksClient.isYandexBooksUrl(b.url)) {
        val st = Store(ctx)
        val yb = YandexBooksClient.fetchBookDetail(b.url, st.ybCookie, st.ybToken)
            ?: return AudioResult(
                chapters = emptyList(),
                isFragment = false,
                note = "Не удалось загрузить карточку из Яндекс Книг — подбираем озвучку для плеера…"
            )
        if (yb.chapters.isNotEmpty()) {
            return AudioResult(
                chapters = yb.chapters,
                isFragment = false,
                note = ""
            )
        }
        val reason = when {
            yb.drmProtected -> "Книга в Яндекс Книгах защищена DRM — подбираем открытую озвучку для плеера…"
            yb.authRequired -> "Для прямого потока Яндекс Книг нужен вход — подбираем открытую озвучку для плеера…"
            else -> "Подбираем открытую озвучку для прослушивания в плеере…"
        }
        return AudioResult(
            chapters = emptyList(),
            isFragment = false,
            note = reason
        )
    }
    if (VkAudiobooksClient.isVkUrl(b.url)) {
        val st = Store(ctx)
        val vk = VkAudiobooksClient.fetchVkLinkDetail(ctx, b.url, st.vkCookie, st.vkToken, st.vkUid)
            ?: return AudioResult(
                chapters = emptyList(),
                isFragment = false,
                note = "Не удалось прочитать пост ВК — подбираем озвучку для плеера…"
            )
        if (vk.chapters.isNotEmpty()) {
            return AudioResult(
                chapters = vk.chapters,
                isFragment = false,
                note = ""
            )
        }
        return AudioResult(
            chapters = emptyList(),
            isFragment = false,
            note = "Подбираем доступный аудиопоток для прослушивания в плеере…"
        )
    }
    if (isDirectAudioStreamUrl(b.url)) {
        val label = cleanDisplayText(b.title).ifBlank { humanizeSlug(b.url) }.ifBlank { "Часть 1" }
        return AudioResult(chapters = listOf(label to b.url), isFragment = false, note = "")
    }
    if (isDirectM3uPlaylistUrl(b.url)) {
        val body = withContext(Dispatchers.IO) { Net.get(b.url) }.orEmpty()
        val tracks = extractM3uPlaylist(body, b.url).ifEmpty { extractAllDirectAudioUrls(body, b.url) }
        return AudioResult(
            chapters = tracks,
            isFragment = false,
            note = if (tracks.isEmpty()) "Не удалось прочитать плейлист по этой ссылке" else ""
        )
    }
    val html = withContext(Dispatchers.IO) { Net.get(b.url) } ?: ""
    val previewHeavy = SITES.find { it.name == b.site }?.previewHeavy == true

    val (staticTracks, pageMarkedFragment, hardBlockedText) = withContext(Dispatchers.IO) {
        if (html.isBlank()) return@withContext Triple(emptyList<Pair<String, String>>(), b.isFragment, false)
        val doc = Jsoup.parse(html, b.url)
        val cleanDoc = doc.clone().apply {
            select(
                "header, footer, nav, aside, iframe, .sidebar, #sidebar, .widget, .widgets, " +
                    ".comments, #comments, .similar, .related, .recommend, .recommended, " +
                    ".other-books, .more-books, .books_list, .book_list, " +
                    "[class*=similar], [class*=related], [class*=recommend], " +
                    "[class*=radio], [id*=radio], [class*=reklama], [class*=banner]"
            ).remove()
        }
        val mainText = cleanDoc.body().text()
        val lowMain = mainText.lowercase()
        val hardBlock = listOf(
            "доступен только фрагмент",
            "только ознакомительный",
            "доступ к полной версии закрыт",
            "доступ закрыт правообладателем",
            "удалена по требованию правообладателя",
            "ограничен правообладателем"
        ).any { it in lowMain }
        val cleanHtml = cleanDoc.html()
        val fragText = detectFragmentMarker(mainText, previewHeavySite = previewHeavy)

        // 1. Prefer structured JS playlists (BookPlayer, Playerjs, playlist=[...]) over loose regexes
        val structuredTracks = extractStructuredJsPlaylists(html, b.url)
        val jsonTracks = if (structuredTracks.isNotEmpty()) structuredTracks else {
            extractJsonPlaylist(cleanHtml, b.url).ifEmpty { extractJsonPlaylist(html, b.url) }
        }
        val domTracks = extractDomPlaylist(cleanDoc, b.url)
        val extTracks = if (jsonTracks.size <= 1 && domTracks.size <= 1) fetchExternalPlaylists(cleanHtml, b.url) else emptyList()
        val directTracks = if (jsonTracks.isEmpty() && domTracks.isEmpty() && extTracks.isEmpty()) {
            extractAllDirectAudioUrls(cleanHtml, b.url)
        } else {
            emptyList()
        }

        val merged = mergeTracks(jsonTracks, extTracks, domTracks, directTracks)
        Triple(merged, fragText, hardBlock)
    }

    // Pre-flight verify static tracks before trusting them (catches 403/HTML/expired tokens like LisBook!)
    var workingRef = ""
    var streamCookie = Net.cookiesForUrl(b.url)
    var verifiedTracks = staticTracks
    var staticVerifiedOk = false

    if (staticTracks.isNotEmpty()) {
        val probeRef = withContext(Dispatchers.IO) {
            probeWorkingRefererBlocking(
                url = staticTracks.first().second,
                pageUrl = b.url,
                cookie = streamCookie
            )
        }
        if (probeRef != null) {
            workingRef = probeRef
            staticVerifiedOk = true
        }
    }

    // Run targeted WebView sniffer if:
    // - static HTML had 0 tracks, OR
    // - static HTML tracks FAILED pre-flight check (e.g. JS-generated signed URLs / Cloudflare cookies), OR
    // - static HTML had only 1 non-HLS track on a non-fragment page
    val hasHlsMaster = staticTracks.any { it.second.contains(".m3u8", ignoreCase = true) }
    val needDeepSniff = staticTracks.isEmpty() || !staticVerifiedOk || (staticTracks.size == 1 && !hasHlsMaster && !pageMarkedFragment)

    if (needDeepSniff) {
        val sniffed = sniffFullPlaylist(ctx, b.url)
        streamCookie = Net.cookiesForUrl(b.url)
        val candidatesToCheck = if (staticVerifiedOk) {
            mergeTracks(staticTracks, sniffed)
        } else {
            sniffed.ifEmpty { staticTracks }
        }
        if (candidatesToCheck.isNotEmpty()) {
            val probeRef = withContext(Dispatchers.IO) {
                probeWorkingRefererBlocking(
                    url = candidatesToCheck.first().second,
                    pageUrl = b.url,
                    cookie = streamCookie
                )
            }
            if (probeRef != null) {
                workingRef = probeRef
                verifiedTracks = candidatesToCheck
                staticVerifiedOk = true
            } else if (!staticVerifiedOk) {
                // Stream failed verification even after live WebView sniff -> do NOT hand broken tracks to ExoPlayer!
                verifiedTracks = emptyList()
            }
        } else if (!staticVerifiedOk) {
            verifiedTracks = emptyList()
        }
    }

    val finalTracks = verifiedTracks
    val urlsOnly = finalTracks.map { it.second }
    val allUrlsFrag = urlsOnly.isNotEmpty() && urlsOnly.all { isFragmentAudioUrl(it) }
    // Avoid false-positive fragment warning when site actually returned a full >=6 chapter non-sample book
    val isFrag = when {
        allUrlsFrag || hardBlockedText -> true
        finalTracks.size >= 6 -> false
        else -> pageMarkedFragment
    }
    val note = when {
        finalTracks.isEmpty() && (pageMarkedFragment || hardBlockedText) ->
            "На ${b.site} доступен только закрытый фрагмент или книга ограничена правообладателем"
        finalTracks.isEmpty() && staticTracks.isNotEmpty() ->
            "Аудиофайлы на ${b.site} недоступны (сервер не отдаёт аудиопоток) — выберите другую озвучку"
        finalTracks.isEmpty() ->
            "Аудио не найдено на ${b.site} — выберите другую озвучку"
        isFrag ->
            "Внимание: этот источник отдаёт только ознакомительный фрагмент"
        else -> ""
    }

    return AudioResult(
        chapters = finalTracks,
        isFragment = isFrag,
        note = note,
        workingReferer = workingRef,
        streamCookie = streamCookie
    )
}

private const val JS_XHR_HOOK = """
(function(){
  if (window.__shelestHooked) return;
  window.__shelestHooked = true;
  // Silence all WebView audio playback so hidden sniffing NEVER leaks radio/ad sound to speakers
  try {
    var origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function(){
      try { this.muted = true; this.volume = 0; } catch(e){}
      return origPlay.apply(this, arguments);
    };
    if (window.Audio) {
      var OrigAudio = window.Audio;
      window.Audio = function(src){
        var a = new OrigAudio(src);
        try { a.muted = true; a.volume = 0; } catch(e){}
        return a;
      };
      window.Audio.prototype = OrigAudio.prototype;
    }
  } catch(e){}
  function send(txt){
    try {
      if (txt && txt.length > 20 && /\.(mp3|m4a|m4b|ogg|m3u8)/i.test(txt) && window.ShelestBridge) {
        window.ShelestBridge.onPlaylistText(txt);
      }
    } catch(e){}
  }
  var origOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function(){ this.__sUrl = arguments[1]; return origOpen.apply(this, arguments); };
  var origSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function(){
    this.addEventListener('load', function(){
      try { send(this.responseText); } catch(e){}
    });
    return origSend.apply(this, arguments);
  };
  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function(){
      return origFetch.apply(this, arguments).then(function(resp){
        try { resp.clone().text().then(send).catch(function(){}); } catch(e){}
        return resp;
      });
    };
  }
})();
"""

private const val JS_EXTRACT_FULL_PLAYLIST = """
(function(){
  try {
    var out = [];
    var seen = {};
    var radioRx = /radio|icecast|shoutcast|101\.ru|radiopotok|radiorecord|europaplus|avtoradio|retrofm|chanson|shanson|onair|efir|livestream|preroll|reklama|adfox|promo|teaser|trailer|anons|jingle/i;
    var badParentSel = 'header,footer,nav,aside,iframe,.sidebar,#sidebar,.widget,.widgets,.similar,.related,.recommend,.recommended,.other-books,.more-books,.books_list,.book_list,[class*=similar],[class*=related],[class*=recommend],[class*=radio],[id*=radio],[class*=reklama],[class*=banner],[class*=ads]';
    function isExcludedNode(el){
      try {
        if (!el || !el.closest) return false;
        if (el.closest(badParentSel)) return true;
        var meta = ((el.className || '') + ' ' + (el.id || '')).toString();
        if (/радио|radio|\bfm\b|эфир|реклам|similar|related|recommend/i.test(meta)) return true;
      } catch(e){}
      return false;
    }
    function pushItem(t, u){
      if (!u || typeof u !== 'string') return;
      u = u.trim();
      if (!/\.(mp3|m4a|m4b|ogg|m3u8)(\?|$)/i.test(u)) return;
      if (radioRx.test(u)) return;
      if (seen[u]) return;
      seen[u] = true;
      out.push({t: (t || '').toString().trim(), u: u});
    }
    function walkArr(arr){
      if (!Array.isArray(arr)) return;
      arr.forEach(function(it){
        if (typeof it === 'string') pushItem('', it);
        else if (it && typeof it === 'object') {
          if (Array.isArray(it.folder)) { walkArr(it.folder); return; }
          if (it.error) return;
          pushItem(it.title || it.comment || it.name || '', it.url || it.file || it.src || it.mp3 || it.link || '');
        }
      });
    }
    // 0. Remove radio/ad/similar-books widgets before scanning
    document.querySelectorAll('iframe,[class*=radio],[id*=radio],.similar,.related,.recommend,.recommended,.other-books,.more-books').forEach(function(el){
      try { el.remove(); } catch(e){}
    });
    // 1. Scan inline scripts for BookPlayer / Playerjs playlist definitions
    if (window.ShelestBridge) {
      document.querySelectorAll('script:not([src])').forEach(function(sc){
        try {
          var txt = sc.textContent || '';
          if (txt.length > 40 && /\.(mp3|m4a|m4b|ogg|m3u8)/i.test(txt)) {
            window.ShelestBridge.onPlaylistText(txt);
          }
        } catch(e){}
      });
    }
    // 2. Scan live JS player globals
    var globals = [
      window.playlist, window.tracks, window.files, window.book_playlist, window.audio_playlist,
      window.bookPlayer && window.bookPlayer.playlist,
      window.player && window.player.playlist,
      window.player && window.player.api && (function(){ try { return window.player.api('playlist'); } catch(e){ return null; } })()
    ];
    globals.forEach(walkArr);

    // 3. Scan DOM playlist elements inside main book container only
    var root = document.querySelector('#dle-content, main, #main, .book_page, .book-page, article, .content') || document;
    var nodes = root.querySelectorAll('[data-url],[data-mp3],[data-file],[data-src],[data-track],audio,source,.book_playlist_item,.playlist li,.track,.chapter');
    nodes.forEach(function(el){
      if (isExcludedNode(el)) return;
      var u = el.getAttribute('data-url') || el.getAttribute('data-mp3') || el.getAttribute('data-file') || el.getAttribute('data-src') || el.getAttribute('data-track') || el.getAttribute('src') || '';
      var t = el.getAttribute('data-title') || el.getAttribute('title') || el.textContent || '';
      if (u) pushItem(t, u);
    });
    if (out.length > 0 && window.ShelestBridge) {
      window.ShelestBridge.onTracksJson(JSON.stringify(out));
    }
    // 4. Only if NO playlist was found yet, gently click ONE specific main-player button (never generic [class*=play]!)
    if (out.length === 0) {
      root.querySelectorAll('audio').forEach(function(a){
        if (!isExcludedNode(a)) { a.muted = true; a.volume = 0; a.play().catch(function(){}); }
      });
      var mainPlay = root.querySelector('.book_player_play, .jp-play, .pjs-play, .plyr__control--play, .audioplayer-playpause, #player .play, .player_play');
      if (mainPlay && !isExcludedNode(mainPlay) && !mainPlay.closest('.bookkitem, .shortstory, .book-card, .card')) {
        try { mainPlay.click(); } catch(e){}
      }
    }
  } catch(e){}
})();
"""

/**
 * Deep WebView Full-Playlist Extractor:
 * Hooks AJAX/fetch JSON playlists, inspects DOM & JS player track arrays,
 * captures WebView cookies for ExoPlayer, and avoids mixing unrelated background audio.
 */
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
suspend fun sniffFullPlaylist(ctx: Context, url: String): List<Pair<String, String>> = withContext(Dispatchers.Main) {
    val playlistTracks = LinkedHashMap<String, String>()
    val networkTracks = LinkedHashSet<String>()

    val bridge = object {
        @JavascriptInterface
        fun onTracksJson(jsonStr: String) {
            runCatching {
                val arr = JSONArray(jsonStr)
                synchronized(playlistTracks) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val u = resolveAudioUrl(o.optString("u"), url) ?: continue
                        val t = o.optString("t")
                        if (u !in playlistTracks || (playlistTracks[u].isNullOrBlank() && t.isNotBlank())) {
                            playlistTracks[u] = t
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onPlaylistText(body: String) {
            val fromStruct = extractStructuredJsPlaylists(body, url)
            val fromJson = if (fromStruct.isNotEmpty()) fromStruct else extractJsonPlaylist(body, url)
            val fromM3u = if (fromJson.isEmpty()) extractM3uPlaylist(body, url) else emptyList()
            val fromDirect = if (fromJson.isEmpty() && fromM3u.isEmpty()) extractAllDirectAudioUrls(body, url) else emptyList()
            val best = mergeTracks(fromJson, fromM3u, fromDirect)
            if (best.isNotEmpty()) {
                synchronized(playlistTracks) {
                    for ((t, u) in best) {
                        if (u !in playlistTracks || (playlistTracks[u]?.startsWith("Часть ") == true && !t.startsWith("Часть "))) {
                            playlistTracks[u] = t
                        }
                    }
                }
            }
        }
    }

    val wv = WebView(ctx.applicationContext)
    CookieManager.getInstance().setAcceptCookie(true)
    wv.settings.javaScriptEnabled = true
    wv.settings.domStorageEnabled = true
    wv.settings.mediaPlaybackRequiresUserGesture = false
    wv.settings.userAgentString = Net.realChromeUa(ctx)
    wv.addJavascriptInterface(bridge, "ShelestBridge")
    wv.webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            val u = r.url.toString()
            if (isLikelyUiOrAdAudio(u)) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            if (AUDIO_EXT_RX.containsMatchIn(u)) {
                synchronized(networkTracks) { networkTracks.add(u) }
            }
            return null
        }

        override fun onPageStarted(v: WebView, u: String, favicon: android.graphics.Bitmap?) {
            v.evaluateJavascript(JS_XHR_HOOK, null)
        }

        override fun onPageFinished(v: WebView, u: String) {
            v.evaluateJavascript(JS_XHR_HOOK, null)
            v.evaluateJavascript(JS_EXTRACT_FULL_PLAYLIST, null)
        }
    }

    wv.loadUrl(url)

    // Wait up to 14s; exit early once we have a structured multi-chapter playlist or HLS master stream
    var sec = 0
    while (sec < 14) {
        delay(1000)
        sec++
        if (sec == 3 || sec == 7) {
            wv.evaluateJavascript(JS_EXTRACT_FULL_PLAYLIST, null)
        }
        val plCount = synchronized(playlistTracks) { playlistTracks.size }
        val netCount = synchronized(networkTracks) { networkTracks.size }
        val hasHls = synchronized(playlistTracks) { playlistTracks.keys.any { ".m3u8" in it.lowercase() } } ||
            synchronized(networkTracks) { networkTracks.any { ".m3u8" in it.lowercase() } }

        if (plCount >= 3 && sec >= 3) break
        if (hasHls && sec >= 4) break
        if ((plCount > 0 || netCount > 0) && sec >= 7) break
    }

    runCatching {
        CookieManager.getInstance().flush()
        val ck = CookieManager.getInstance().getCookie(url).orEmpty()
        if (ck.isNotBlank()) Net.saveHostCookies(url, ck)
    }
    runCatching { wv.evaluateJavascript("document.querySelectorAll('audio,video').forEach(function(m){try{m.pause();m.src='';}catch(e){}});", null) }
    runCatching { wv.removeJavascriptInterface("ShelestBridge") }
    runCatching { wv.stopLoading() }
    runCatching { wv.onPause() }
    runCatching { wv.loadUrl("about:blank") }
    runCatching { wv.destroy() }

    val fromPl = synchronized(playlistTracks) {
        playlistTracks.entries.mapIndexed { idx, (u, t) -> cleanChapterLabel(t, idx) to u }
    }
    if (fromPl.isNotEmpty()) {
        return@withContext mergeTracks(fromPl)
    }

    val fromNet = synchronized(networkTracks) {
        networkTracks.mapIndexed { idx, u -> "Часть ${idx + 1}" to u }
    }
    mergeTracks(fromNet)
}
