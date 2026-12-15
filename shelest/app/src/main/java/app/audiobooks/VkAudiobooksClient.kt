package app.audiobooks

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class VkAccount(
    val uid: Long = 0L,
    val displayName: String = ""
)

data class VkBookDetail(
    val bookUrl: String,
    val book: Book,
    val meta: Meta,
    val chapters: List<Pair<String, String>>,
    val trackCount: Int,
    val authRecommended: Boolean
)

private data class VkWebViewSnapshot(
    val title: String = "",
    val postText: String = "",
    val cover: String = "",
    val tracks: List<Triple<String, String, String>> = emptyList(),
    val interceptedAudioUrls: List<String> = emptyList(),
    val isLoginOrBlocked: Boolean = false
)

object VkAudiobooksClient {
    const val SITE_NAME = "ВК Аудиокниги"
    const val TRACK_SCHEME = "vktrack"
    const val LOGIN_URL = "https://m.vk.com/"
    const val OAUTH_URL = "https://oauth.vk.com/authorize?client_id=2685278&scope=audio,wall,offline&redirect_uri=https://oauth.vk.com/blank.html&display=mobile&response_type=token"

    private const val MVK_BASE = "https://m.vk.com"
    private const val VK_API_UA = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)"
    private const val VK_ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN0PQRSTUVWXYZO123456789+/="

    private val vkHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val VK_HOSTS = setOf(
        "vk.com",
        "m.vk.com",
        "vk.ru",
        "m.vk.ru",
        "vkvideo.ru"
    )

    private val VK_BLOCKED_PHRASES = listOf(
        "ваш браузер устарел",
        "обновите браузер",
        "badbrowser",
        "browser is out of date",
        "вход | вконтакте",
        "войдите, чтобы продолжить",
        "вход вконтакте",
        "вход в vk id",
        "войти с vk id",
        "войти через vk",
        "авторизация вконтакте",
        "запись не найдена",
        "доступ ограничен",
        "страница удалена"
    )

    private val VK_EXACT_BLOCKED_TITLES = setOf(
        "vk id", "vkid", "vk", "вконтакте", "вход", "авторизация", "регистрация", "ошибка", "стена", "запись на стене"
    )

    fun isVkBlockedTitleOrPage(text: String, finalUrl: String = ""): Boolean {
        val lowT = cleanDisplayText(text).lowercase().trim()
        val lowU = finalUrl.lowercase()
        if ("id.vk.com" in lowU || "id.vk.ru" in lowU || "oauth.vk.com" in lowU || "oauth.vk.ru" in lowU ||
            "login.vk.com" in lowU || "login.vk.ru" in lowU || "badbrowser" in lowU ||
            "/login" in lowU || "act=blocked" in lowU || "vk.com/auth" in lowU || "vk.ru/auth" in lowU
        ) return true
        if (lowT in VK_EXACT_BLOCKED_TITLES) return true
        if (lowT.startsWith("vk id ") || lowT.endsWith(" | vk id") || lowT == "vk.com") return true
        return VK_BLOCKED_PHRASES.any { it in lowT }
    }

    /**
     * Fetches OpenGraph preview HTML from desktop vk.com using a social link-preview User-Agent.
     * VK serves real og:title, og:description, and og:image WITHOUT redirecting to id.vk.com (VK ID)!
     */
    private fun fetchVkOpenGraphPreview(canonUrl: String): Triple<String, String, String>? {
        val desktopUrl = canonUrl
            .replace("://m.vk.com/", "://vk.com/")
            .replace("://m.vk.ru/", "://vk.ru/")
        val previewUas = listOf(
            "TelegramBot (like TwitterBot)",
            "WhatsApp/2.23.20.0 A"
        )
        for (ua in previewUas) {
            val res = try {
                val req = Request.Builder()
                    .url(desktopUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "ru-RU,ru;q=0.9")
                    .build()
                vkHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else {
                        val finalU = resp.request.url.toString()
                        val body = resp.body?.string().orEmpty()
                        if (body.isBlank() || isVkBlockedTitleOrPage("", finalU)) null
                        else finalU to body
                    }
                }
            } catch (_: Exception) {
                null
            } ?: continue

            val doc = Jsoup.parse(res.second, res.first)
            val rawOgTitle = cleanDisplayText(
                doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
                    .ifBlank { doc.title() }
            ).replace(Regex("""\s*[|–—-]\s*(?:ВКонтакте|VK)\s*$""", RegexOption.IGNORE_CASE), "").trim()
            val rawOgDesc = cleanDisplayText(
                doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
                    .ifBlank { doc.selectFirst("meta[name=description]")?.attr("content").orEmpty() }
            )
            val ogImg = doc.selectFirst("meta[property=og:image]")?.absUrl("content").orEmpty()
                .takeIf { it.startsWith("http") && "camera_" !in it && "vk_logo" !in it && "vkid" !in it.lowercase() }.orEmpty()

            if (!isVkBlockedTitleOrPage(rawOgTitle) && (rawOgTitle.isNotBlank() || rawOgDesc.isNotBlank())) {
                return Triple(rawOgTitle, rawOgDesc, ogImg)
            }
        }
        return null
    }

    /**
     * Fetches a public VK wall post via VK's official embeddable widget (works for guests without VK ID login!).
     */
    private fun fetchVkWallWidget(ownerId: String, postId: String): Pair<String, String>? {
        val widgetUrl = "https://vk.com/widget_post.php?owner_id=$ownerId&post_id=$postId"
        val res = mvkGetWithUrl(widgetUrl) ?: return null
        if (isVkBlockedTitleOrPage(res.second.take(600), res.first)) return null
        val doc = Jsoup.parse(res.second, widgetUrl)
        val txt = cleanDisplayText(doc.selectFirst(".wall_post_text, .wpost_post_text")?.text().orEmpty())
        val img = doc.selectFirst(".page_post_thumb_wrap img, .wpost_post img, img[src*=userapi]")
            ?.absUrl("src")
            ?.takeIf { it.startsWith("http") && "camera_" !in it && "emoji" !in it }.orEmpty()
        return if (txt.isNotBlank() && !isVkBlockedTitleOrPage(txt)) txt to img else null
    }

    fun isVkUrl(raw: String): Boolean {
        val url = normalizeBookLink(raw) ?: return false
        val h = runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()
            ?: return false
        return h in VK_HOSTS || h.endsWith(".vk.com") || h.endsWith(".vk.ru")
    }

    fun isVkTrackUri(url: String): Boolean = url.startsWith("$TRACK_SCHEME://")

    fun extractTrackSpecFromUri(url: String): String =
        url.removePrefix("$TRACK_SCHEME://").substringBefore('?').trim()

    fun openOAuthInBrowser(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OAUTH_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun extractTokenFromText(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val fromFrag = Regex("""(?:[#&?]access_token=)([^&\s#]+)""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)?.trim()
        if (!fromFrag.isNullOrBlank() && fromFrag.length >= 20) {
            return runCatching { URLDecoder.decode(fromFrag, "UTF-8") }.getOrDefault(fromFrag)
        }
        if (!trimmed.contains(' ') && !trimmed.contains("http", ignoreCase = true) && trimmed.length in 32..280) {
            if (Regex("""^[A-Za-z0-9_\-.]+$""").matches(trimmed)) return trimmed
        }
        return null
    }

    private fun normalizeToMobileVk(url: String): String {
        val normUrl = normalizeBookLink(url) ?: return url
        return normUrl
            .replace("://vk.com/", "://m.vk.com/")
            .replace("://www.vk.com/", "://m.vk.com/")
            .replace("://vk.ru/", "://m.vk.ru/")
            .replace("://www.vk.ru/", "://m.vk.ru/")
    }

    private fun vkApiGet(method: String, params: Map<String, String>, token: String): JSONObject? {
        if (token.isBlank()) return null
        return try {
            val qs = buildString {
                params.forEach { (k, v) ->
                    append(URLEncoder.encode(k, "UTF-8"))
                    append('=')
                    append(URLEncoder.encode(v, "UTF-8"))
                    append('&')
                }
                append("access_token=").append(URLEncoder.encode(token, "UTF-8"))
                append("&v=5.199")
            }
            val req = Request.Builder()
                .url("https://api.vk.com/method/$method?$qs")
                .header("User-Agent", VK_API_UA)
                .header("Accept-Language", "ru-RU,ru;q=0.9")
                .build()
            vkHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return null
                val root = JSONObject(body)
                if (root.has("error")) null else root
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun mvkGetWithUrl(url: String, cookie: String = "", ua: String = Net.UA): Pair<String, String>? {
        return try {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                .header("Sec-CH-UA", "\"Chromium\";v=\"134\", \"Google Chrome\";v=\"134\", \"Not:A-Brand\";v=\"24\"")
                .header("Sec-CH-UA-Mobile", "?1")
                .header("Sec-CH-UA-Platform", "\"Android\"")
                .header("Upgrade-Insecure-Requests", "1")
                .header("Referer", "$MVK_BASE/")
            if (cookie.isNotBlank()) {
                rb.header("Cookie", cookie)
            }
            vkHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else (resp.request.url.toString() to body)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun mvkPost(url: String, params: Map<String, String>, cookie: String = ""): String? {
        return try {
            val fb = FormBody.Builder()
            params.forEach { (k, v) -> fb.add(k, v) }
            val rb = Request.Builder()
                .url(url)
                .post(fb.build())
                .header("User-Agent", Net.UA)
                .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                .header("Sec-CH-UA", "\"Chromium\";v=\"134\", \"Google Chrome\";v=\"134\", \"Not:A-Brand\";v=\"24\"")
                .header("Sec-CH-UA-Mobile", "?1")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$MVK_BASE/audio")
            if (cookie.isNotBlank()) {
                rb.header("Cookie", cookie)
            }
            vkHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeVkAudioUrl(rawUrl: String, vkUid: Long): String {
        val u = rawUrl.replace("\\/", "/").trim()
        if (u.isBlank()) return ""
        if (!u.contains("audio_api_unavailable", ignoreCase = true)) {
            return if (u.startsWith("http://") || u.startsWith("https://")) u else ""
        }
        if (vkUid <= 0L) return ""

        return runCatching {
            val extra = u.substringAfter("?extra=", "").substringBefore('&')
            val parts = extra.split('#')
            if (parts.size < 2) return@runCatching ""
            val decodedBase = vkDecodeBase64(parts[0])
            val opsRaw = vkDecodeBase64(parts[1])
            if (decodedBase.isBlank() || opsRaw.isBlank()) return@runCatching ""

            var chars = decodedBase.toCharArray()
            val ops = opsRaw.split('\t').reversed()
            for (opLine in ops) {
                val tokens = opLine.split('\u000b')
                if (tokens.isEmpty()) continue
                val cmd = tokens[0]
                val arg = tokens.getOrNull(1).orEmpty()
                when (cmd) {
                    "v" -> chars = chars.reversedArray()
                    "r" -> {
                        val step = arg.toIntOrNull() ?: 0
                        for (i in chars.indices) {
                            val pos = VK_ALPHABET.indexOf(chars[i])
                            if (pos >= 0) {
                                var offset = pos - step
                                if (offset < 0) offset += VK_ALPHABET.length
                                chars[i] = VK_ALPHABET[offset % VK_ALPHABET.length]
                            }
                        }
                    }
                    "s" -> {
                        val start = arg.toIntOrNull() ?: 0
                        if (start in 0 until chars.size) {
                            chars = chars.copyOfRange(start, chars.size)
                        }
                    }
                    "i" -> {
                        val seed = (arg.toLongOrNull() ?: 0L) xor vkUid
                        val shuffleIdx = vkShuffleIndices(chars.size, seed)
                        for (i in chars.size - 1 downTo 1) {
                            val j = shuffleIdx[i]
                            if (j in chars.indices) {
                                val tmp = chars[i]
                                chars[i] = chars[j]
                                chars[j] = tmp
                            }
                        }
                    }
                    "x" -> {
                        val xorKey = arg.firstOrNull()?.code ?: 0
                        for (i in chars.indices) {
                            chars[i] = (chars[i].code xor xorKey).toChar()
                        }
                    }
                }
            }
            val result = String(chars)
            if (result.startsWith("http://") || result.startsWith("https://")) result else ""
        }.getOrDefault("")
    }

    private fun vkDecodeBase64(input: String): String {
        val sb = StringBuilder()
        var acc = 0
        var bits = 0
        for (ch in input) {
            val idx = VK_ALPHABET.indexOf(ch)
            if (idx < 0 || ch == '=') continue
            acc = (acc shl 6) or idx
            bits += 6
            if (bits >= 8) {
                bits -= 8
                sb.append(((acc shr bits) and 0xFF).toChar())
            }
        }
        return sb.toString()
    }

    private fun vkShuffleIndices(len: Int, seedIn: Long): IntArray {
        val out = IntArray(len)
        if (len <= 0) return out
        var seed = kotlin.math.abs(seedIn)
        for (i in len - 1 downTo 1) {
            seed = (len * (i + 1L) xor seed + i) % len
            out[i] = kotlin.math.abs(seed.toInt()) % len
        }
        return out
    }

    fun verifyAudioUrlBlocking(url: String, cookie: String = ""): Boolean {
        if (url.contains("audio_api_unavailable", ignoreCase = true)) return false
        return verifyPlayableAudioStreamBlocking(
            url = url,
            referer = "$MVK_BASE/",
            cookie = cookie
        )
    }

    /**
     * Loads a VK page using the phone's real modern Chrome WebView (never triggers badbrowser.php!),
     * shares cookies with VkAuthDialog, and extracts post text, cover, and audio tracks safely on the Main thread.
     */
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private suspend fun extractViaWebView(ctx: Context, targetUrl: String, vkUid: Long): VkWebViewSnapshot =
        withContext(Dispatchers.Main) {
            var extractedJson = ""
            var finalLoadedUrl = targetUrl
            val interceptedUrls = LinkedHashSet<String>()

            val bridge = object {
                @JavascriptInterface
                fun onVkData(jsonStr: String) {
                    extractedJson = jsonStr
                }
            }

            val wv = WebView(ctx.applicationContext)
            CookieManager.getInstance().setAcceptCookie(true)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.settings.userAgentString = Net.realChromeUa(ctx)
            wv.addJavascriptInterface(bridge, "ShelestVkBridge")

            val jsExtract = """
                (function(){
                  try {
                    var title = '';
                    var h1 = document.querySelector('.audioPlaylistSnippet__title, .op_header, h1, h2');
                    if (h1 && h1.textContent) title = h1.textContent.trim();
                    var ogT = document.querySelector('meta[property="og:title"]');
                    if (!title && ogT) title = (ogT.getAttribute('content') || '').trim();
                    if (!title) title = document.title || '';

                    var postEl = document.querySelector('.pi_text, .wall_post_text, [data-testid="post_text"]');
                    var postText = postEl ? (postEl.innerText || postEl.textContent || '').trim() : '';
                    if (!postText) {
                      var ogD = document.querySelector('meta[property="og:description"]');
                      if (ogD) postText = (ogD.getAttribute('content') || '').trim();
                    }

                    var cover = '';
                    var ogI = document.querySelector('meta[property="og:image"]');
                    if (ogI) cover = (ogI.getAttribute('content') || '').trim();
                    if (!cover || cover.indexOf('camera_') >= 0) {
                      var img = document.querySelector('.pi_medias_photo, .audioPlaylistSnippet__cover img, .page_post_thumb_wrap img');
                      if (img && img.src) cover = img.src;
                    }

                    var tracks = [];
                    document.querySelectorAll('[data-audio]').forEach(function(el){
                      var raw = el.getAttribute('data-audio');
                      if (raw) tracks.push({raw: raw});
                    });
                    if (tracks.length === 0) {
                      document.querySelectorAll('.audio_item, .ai_body').forEach(function(el){
                        var id = el.getAttribute('data-id') || (el.parentElement ? el.parentElement.getAttribute('data-id') : '') || '';
                        var ar = el.querySelector('.ai_artist, .audio_row__performer');
                        var ti = el.querySelector('.ai_title, .audio_row__title_inner');
                        var du = el.querySelector('.ai_dur, .audio_row__duration');
                        var inp = el.querySelector('input[type="hidden"]');
                        tracks.push({
                          id: id,
                          artist: ar ? ar.textContent.trim() : '',
                          title: ti ? ti.textContent.trim() : '',
                          dur: du ? du.textContent.trim() : '',
                          url: inp ? (inp.value || '') : ''
                        });
                      });
                    }
                    document.querySelectorAll('audio, audio source').forEach(function(a){
                      var s = a.getAttribute('src') || '';
                      if (s && s.indexOf('http') === 0) tracks.push({id: '', artist: '', title: title || 'Аудио', dur: '', url: s});
                    });

                    var payload = {
                      href: window.location.href || '',
                      title: title,
                      postText: postText,
                      cover: cover,
                      tracks: tracks
                    };
                    if (window.ShelestVkBridge) window.ShelestVkBridge.onVkData(JSON.stringify(payload));
                  } catch(e){}
                })();
            """.trimIndent()

            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    val u = r.url.toString()
                    if (Regex("""\.(?:mp3|m4a|m4b|m3u8)(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(u) &&
                        !u.contains("audio_api_unavailable", ignoreCase = true) &&
                        !isLikelyUiOrAdAudio(u)
                    ) {
                        synchronized(interceptedUrls) { interceptedUrls.add(u) }
                    }
                    return null
                }

                override fun onPageFinished(v: WebView, u: String?) {
                    if (!u.isNullOrBlank()) finalLoadedUrl = u
                    v.evaluateJavascript(jsExtract, null)
                }
            }

            wv.loadUrl(normalizeToMobileVk(targetUrl))

            var elapsed = 0
            while (elapsed < 7) {
                delay(1000)
                elapsed++
                if (elapsed == 3 || elapsed == 5) {
                    wv.evaluateJavascript(jsExtract, null)
                }
                if (extractedJson.isNotBlank() && elapsed >= 3) break
            }

            runCatching { wv.removeJavascriptInterface("ShelestVkBridge") }
            runCatching { wv.stopLoading() }
            runCatching { wv.loadUrl("about:blank") }
            runCatching { wv.destroy() }

            val audioList = synchronized(interceptedUrls) { interceptedUrls.toList() }
            if (extractedJson.isBlank()) {
                return@withContext VkWebViewSnapshot(
                    interceptedAudioUrls = audioList,
                    isLoginOrBlocked = isVkBlockedTitleOrPage("", finalLoadedUrl)
                )
            }

            runCatching {
                val obj = JSONObject(extractedJson)
                val href = obj.optString("href", finalLoadedUrl)
                val rawTitle = cleanDisplayText(obj.optString("title", ""))
                val postText = cleanDisplayText(obj.optString("postText", ""))
                val cover = obj.optString("cover", "").takeIf { it.startsWith("http") && "camera_" !in it }.orEmpty()
                val blocked = isVkBlockedTitleOrPage("$rawTitle $postText", href)

                val tracksOut = ArrayList<Triple<String, String, String>>()
                val trArr = obj.optJSONArray("tracks")
                if (trArr != null) {
                    for (i in 0 until trArr.length()) {
                        val tObj = trArr.optJSONObject(i) ?: continue
                        val rawData = tObj.optString("raw", "")
                        if (rawData.isNotBlank()) {
                            parseDataAudioJson(rawData, vkUid)?.let { tracksOut.add(it) }
                        } else {
                            val tid = tObj.optString("id", "")
                            val ar = cleanDisplayText(tObj.optString("artist", ""))
                            val ti = cleanDisplayText(tObj.optString("title", ""))
                            val du = tObj.optString("dur", "").trim()
                            val rawU = tObj.optString("url", "")
                            val dec = decodeVkAudioUrl(rawU, vkUid)
                            val uri = when {
                                dec.isNotBlank() -> dec
                                '_' in tid -> "$TRACK_SCHEME://$tid"
                                else -> ""
                            }
                            val baseLbl = listOfNotNull(ar.ifBlank { null }, ti.ifBlank { null }).joinToString(" — ")
                            if (baseLbl.isNotBlank()) {
                                val lbl = if (du.isNotBlank()) "$baseLbl · $du" else baseLbl
                                tracksOut.add(Triple(lbl, uri, ar))
                            }
                        }
                    }
                }
                VkWebViewSnapshot(
                    title = rawTitle,
                    postText = postText,
                    cover = cover,
                    tracks = tracksOut,
                    interceptedAudioUrls = audioList,
                    isLoginOrBlocked = blocked
                )
            }.getOrDefault(VkWebViewSnapshot(interceptedAudioUrls = audioList))
        }

    suspend fun verifyVkSession(cookie: String, token: String, knownUid: Long = 0L): Result<VkAccount> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (cookie.isBlank() && token.isBlank()) {
                    throw IllegalArgumentException("Не получены данные авторизации ВК")
                }

                // 1. VK API users.get when token is provided
                if (token.isNotBlank()) {
                    val root = vkApiGet("users.get", emptyMap(), token)
                    val u = root?.optJSONArray("response")?.optJSONObject(0)
                    val uid = u?.optLong("id", 0L) ?: 0L
                    if (uid > 0L) {
                        val fn = "${u?.optString("first_name", "").orEmpty()} ${u?.optString("last_name", "").orEmpty()}".trim()
                        return@runCatching VkAccount(uid = uid, displayName = fn.ifBlank { "ВКонтакте #$uid" })
                    }
                }

                // 2. WebView cookies
                if (cookie.isNotBlank()) {
                    val res = mvkGetWithUrl("$MVK_BASE/feed", cookie = cookie)
                        ?: mvkGetWithUrl("$MVK_BASE/settings", cookie = cookie)
                    if (res != null && !isVkBlockedTitleOrPage(res.second.take(400), res.first)) {
                        val html = res.second
                        val uid = knownUid.takeIf { it > 0L }
                            ?: Regex("""(?:vk\.id|"uid"|"user_id"|id)\s*[:=]\s*(\d{4,15})""").find(html)?.groupValues?.get(1)?.toLongOrNull()
                            ?: Regex("""/audios(\d{4,15})""").find(html)?.groupValues?.get(1)?.toLongOrNull()
                            ?: 0L
                        val doc = Jsoup.parse(html, MVK_BASE)
                        val profileName = cleanDisplayText(
                            doc.selectFirst(".ip_user_link, .LeftMenu__userName, .op_header")?.text().orEmpty()
                        ).takeIf { !isVkBlockedTitleOrPage(it) }.orEmpty()
                        if (uid > 0L || "remixsid=" in cookie) {
                            return@runCatching VkAccount(
                                uid = uid,
                                displayName = profileName.ifBlank { if (uid > 0L) "ВКонтакте #$uid" else "ВКонтакте" }
                            )
                        }
                    }
                    if ("remixsid=" in cookie || knownUid > 0L) {
                        return@runCatching VkAccount(
                            uid = knownUid,
                            displayName = if (knownUid > 0L) "ВКонтакте #$knownUid" else "ВКонтакте"
                        )
                    }
                }

                throw IllegalStateException("Не удалось подтвердить вход в ВКонтакте — попробуйте снова")
            }
        }

    private fun parseDataAudioJson(rawDataAudio: String, vkUid: Long): Triple<String, String, String>? {
        return runCatching {
            val arr = JSONArray(rawDataAudio)
            if (arr.length() < 5) return@runCatching null
            val audioId = arr.optLong(0, 0L)
            val ownerId = arr.optLong(1, 0L)
            val rawUrl = arr.optString(2, "")
            val title = cleanDisplayText(arr.optString(3, ""))
            val artist = cleanDisplayText(arr.optString(4, ""))
            val durSec = arr.optLong(5, 0L)
            val hashes = arr.optString(13, "")
            val accessHash = hashes.split('/').getOrNull(2).orEmpty()

            val decodedUrl = decodeVkAudioUrl(rawUrl, vkUid)
            val playableUri = when {
                decodedUrl.isNotBlank() -> decodedUrl
                ownerId != 0L && audioId != 0L -> "$TRACK_SCHEME://${ownerId}_${audioId}_$accessHash"
                else -> ""
            }
            val labelBase = listOfNotNull(artist.ifBlank { null }, title.ifBlank { null }).joinToString(" — ")
                .ifBlank { "Глава" }
            val fullLabel = if (durSec > 0L) "$labelBase · ${fmt(durSec * 1000L)}" else labelBase
            Triple(fullLabel, playableUri, artist)
        }.getOrNull()
    }

    private fun extractTracksFromWallElement(el: Element, vkUid: Long): List<Triple<String, String, String>> {
        val tracks = ArrayList<Triple<String, String, String>>()
        for (aud in el.select("[data-audio]")) {
            val raw = aud.attr("data-audio")
            if (raw.isNotBlank()) {
                parseDataAudioJson(raw, vkUid)?.let { tracks.add(it) }
            }
        }
        if (tracks.isNotEmpty()) return tracks

        for (item in el.select(".audio_item, .ai_body")) {
            val dataId = item.attr("data-id").ifBlank { item.parent()?.attr("data-id").orEmpty() }
            val artist = cleanDisplayText(item.selectFirst(".ai_artist, .audio_row__performer")?.text().orEmpty())
            val title = cleanDisplayText(item.selectFirst(".ai_title, .audio_row__title_inner")?.text().orEmpty())
            val durStr = item.selectFirst(".ai_dur, .audio_row__duration")?.text()?.trim().orEmpty()
            val inputVal = item.selectFirst("input[type=hidden]")?.attr("value").orEmpty()
            val decoded = decodeVkAudioUrl(inputVal, vkUid)
            val uri = when {
                decoded.isNotBlank() -> decoded
                '_' in dataId -> "$TRACK_SCHEME://$dataId"
                else -> ""
            }
            val baseLbl = listOfNotNull(artist.ifBlank { null }, title.ifBlank { null }).joinToString(" — ")
            if (baseLbl.isNotBlank()) {
                val lbl = if (durStr.isNotBlank()) "$baseLbl · $durStr" else baseLbl
                tracks.add(Triple(lbl, uri, artist))
            }
        }
        return tracks
    }

    /**
     * Searches VK audiobooks:
     * 1) If VK OAuth token is present -> uses official VK API audio.search (direct playable MP3/M3U8!).
     * 2) Uses m.vk.com with modern Chrome 134 headers (skipping badbrowser/login pages).
     */
    suspend fun searchAudiobooks(
        query: String,
        vkCookie: String = "",
        vkToken: String = "",
        vkUid: Long = 0L
    ): List<Book> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val found = LinkedHashMap<String, Book>()

        // 1. Direct VK API audio.search when user connected VK token (fastest & always has playable audio!)
        if (vkToken.isNotBlank()) {
            val apiResp = vkApiGet(
                "audio.search",
                mapOf("q" to cleanQ, "count" to "40", "sort" to "2"),
                vkToken
            )
            val items = apiResp?.optJSONObject("response")?.optJSONArray("items")
            if (items != null) {
                val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
                for (i in 0 until items.length()) {
                    val tr = items.optJSONObject(i) ?: continue
                    val dur = tr.optLong("duration", 0L)
                    val artist = cleanDisplayText(tr.optString("artist", ""))
                    val title = cleanDisplayText(tr.optString("title", ""))
                    if (title.isBlank()) continue
                    val key = artist.ifBlank { title.substringBefore(" - ").substringBefore(" — ") }
                    if (dur >= 180L || items.length() <= 15) {
                        grouped.getOrPut(key) { mutableListOf() }.add(tr)
                    }
                }
                for ((grpName, trList) in grouped.entries.take(20)) {
                    val first = trList.first()
                    val oid = first.optLong("owner_id", 0L)
                    val aid = first.optLong("id", 0L)
                    val url = "https://vk.com/audio${oid}_${aid}?vkq=${URLEncoder.encode(grpName, "UTF-8")}"
                    val totalDur = trList.sumOf { it.optLong("duration", 0L) }
                    found.putIfAbsent(
                        url,
                        Book(
                            title = if (trList.size == 1) cleanDisplayText(first.optString("title", grpName)) else grpName,
                            url = url,
                            cover = null,
                            site = SITE_NAME,
                            author = cleanDisplayText(first.optString("artist", "")),
                            dur = if (trList.size > 1) "${trList.size} гл." else if (totalDur > 0L) fmtHoursShort(totalDur * 1000L) else "",
                            score = 240
                        )
                    )
                }
            }
        }

        // 2. Mobile VK HTML search (skipping badbrowser / login pages cleanly)
        if (found.size < 8) {
            val searchQueries = listOf("аудиокнига $cleanQ", cleanQ)
            for (sq in searchQueries) {
                val enc = URLEncoder.encode(sq, "UTF-8")
                val res = mvkGetWithUrl("$MVK_BASE/search?c[section]=statuses&c[q]=$enc", cookie = vkCookie) ?: continue
                if (isVkBlockedTitleOrPage(res.second.take(600), res.first)) continue
                val doc = Jsoup.parse(res.second, MVK_BASE)
                val posts = doc.select(".wall_item, .post, [data-post-id]")
                for (post in posts) {
                    val rawPostText = post.selectFirst(".pi_text, .wall_post_text")?.text()?.trim().orEmpty()
                    val tracks = extractTracksFromWallElement(post, vkUid)
                    if (tracks.isEmpty() && !rawPostText.contains("аудиокниг", ignoreCase = true)) continue

                    val rawHref = post.selectFirst("a[href*=/wall]")?.absUrl("href")?.substringBefore('?')?.substringBefore('#').orEmpty()
                    val postUrl = if (rawHref.contains("/wall")) {
                        rawHref.replace("://m.vk.com/", "://vk.com/").replace("://m.vk.ru/", "://vk.ru/")
                    } else continue

                    val lines = rawPostText.lines().map { cleanDisplayText(it) }.filter { it.length >= 2 }
                    val firstTrackArtist = tracks.firstOrNull()?.third.orEmpty()
                    val title = lines.firstOrNull { isHumanReadableTitle(it) && !isVkBlockedTitleOrPage(it) }
                        ?: tracks.firstOrNull()?.first?.substringBefore("·")?.trim()
                        ?: continue

                    val cover = post.selectFirst("img.pi_medias_photo, .page_post_thumb_wrap img, .MediaGrid__imageElement")
                        ?.absUrl("src")
                        ?.takeIf { it.startsWith("http") && "emoji" !in it && "camera_" !in it }

                    found.putIfAbsent(
                        postUrl,
                        Book(
                            title = title.take(120),
                            url = postUrl,
                            cover = cover,
                            site = SITE_NAME,
                            author = firstTrackArtist,
                            dur = if (tracks.isNotEmpty()) "${tracks.size} гл." else "",
                            snippet = rawPostText.take(240),
                            score = if (tracks.isNotEmpty()) 220 else 140,
                            isFragment = false
                        )
                    )
                }
                if (found.size >= 8) break
            }
        }

        // 3. VK Podcasts search
        if (found.size < 10) {
            val enc = URLEncoder.encode(cleanQ, "UTF-8")
            val podRes = mvkGetWithUrl("$MVK_BASE/podcasts?q=$enc", cookie = vkCookie)
            if (podRes != null && !isVkBlockedTitleOrPage(podRes.second.take(600), podRes.first)) {
                val doc = Jsoup.parse(podRes.second, MVK_BASE)
                for (a in doc.select("a[href*=/podcast]")) {
                    val href = a.absUrl("href").substringBefore('?').substringBefore('#')
                        .replace("://m.vk.com/", "://vk.com/")
                    val t = cleanDisplayText(a.text())
                    if (!isHumanReadableTitle(t) || isVkBlockedTitleOrPage(t) || !href.contains("/podcast")) continue
                    val img = a.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") }
                    found.putIfAbsent(
                        href,
                        Book(
                            title = t.take(120),
                            url = href,
                            cover = img,
                            site = SITE_NAME,
                            score = 170,
                            isFragment = false
                        )
                    )
                }
            }
        }

        found.values.toList().take(25)
    }

    suspend fun fetchMyVkAudiobooks(vkCookie: String, vkToken: String, vkUid: Long): List<Book> =
        withContext(Dispatchers.IO) {
            if (vkCookie.isBlank() && vkToken.isBlank()) return@withContext emptyList()
            val found = LinkedHashMap<String, Book>()

            // 1. VK API audio.getPlaylists & audio.get when token is available
            if (vkToken.isNotBlank() && vkUid > 0L) {
                val plResp = vkApiGet("audio.getPlaylists", mapOf("owner_id" to vkUid.toString(), "count" to "30"), vkToken)
                val plItems = plResp?.optJSONObject("response")?.optJSONArray("items")
                if (plItems != null) {
                    for (i in 0 until plItems.length()) {
                        val pl = plItems.optJSONObject(i) ?: continue
                        val oid = pl.optLong("owner_id", vkUid)
                        val pid = pl.optLong("id", 0L)
                        val ak = pl.optString("access_key", "")
                        val title = cleanDisplayText(pl.optString("title", ""))
                        if (pid == 0L || title.isBlank()) continue
                        val suffix = if (ak.isNotBlank()) "_$ak" else ""
                        val url = "https://vk.com/music/playlist/${oid}_${pid}$suffix"
                        val cnt = pl.optInt("count", 0)
                        val cover = pl.optJSONObject("photo")?.optString("photo_600", "").orEmpty()
                            .ifBlank { pl.optJSONObject("photo")?.optString("photo_300", "").orEmpty() }
                            .takeIf { it.startsWith("http") }
                        found.putIfAbsent(
                            url,
                            Book(
                                title = title,
                                url = url,
                                cover = cover,
                                site = SITE_NAME,
                                dur = if (cnt > 0) "$cnt гл." else "",
                                score = 230
                            )
                        )
                    }
                }
            }

            // 2. HTML m.vk.com/audios<uid> when cookie is present
            if (found.isEmpty() && vkCookie.isNotBlank()) {
                val audioPageUrl = if (vkUid > 0L) "$MVK_BASE/audios$vkUid" else "$MVK_BASE/audio"
                val res = mvkGetWithUrl(audioPageUrl, cookie = vkCookie)
                if (res != null && !isVkBlockedTitleOrPage(res.second.take(600), res.first)) {
                    val doc = Jsoup.parse(res.second, MVK_BASE)
                    for (pl in doc.select("a[href*=/music/playlist/], a[href*=/music/album/]")) {
                        val href = pl.absUrl("href").substringBefore('?').substringBefore('#')
                            .replace("://m.vk.com/", "://vk.com/")
                        val title = cleanDisplayText(pl.selectFirst(".audioPlaylistSnippet__title, .ai_title")?.text().orEmpty().ifBlank { pl.text() })
                        if (!isHumanReadableTitle(title) || isVkBlockedTitleOrPage(title)) continue
                        val author = cleanDisplayText(pl.selectFirst(".audioPlaylistSnippet__author")?.text().orEmpty())
                        val img = pl.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") }
                        found.putIfAbsent(
                            href,
                            Book(title = title, url = href, cover = img, site = SITE_NAME, author = author, score = 220)
                        )
                    }
                }
            }

            found.values.toList()
        }

    /**
     * Fetches metadata & playable chapters from any VK link.
     * Uses VK API -> OkHttp with modern Chrome UA -> silent real Chrome WebView fallback so "Ваш браузер устарел" NEVER happens!
     */
    suspend fun fetchVkLinkDetail(
        ctx: Context?,
        rawUrl: String,
        vkCookie: String = "",
        vkToken: String = "",
        vkUid: Long = 0L
    ): VkBookDetail? = withContext(Dispatchers.IO) {
        val canonUrl = rawUrl.trim()

        // 1. If VK OAuth token is available, try direct VK API for wall posts, playlists, or audio items!
        if (vkToken.isNotBlank()) {
            // 1a. Wall post: vk.com/wall-12345_678
            val wallMatch = Regex("""wall(-?\d+_\d+)""", RegexOption.IGNORE_CASE).find(canonUrl)?.groupValues?.get(1)
            if (!wallMatch.isNullOrBlank()) {
                val wallJson = vkApiGet("wall.getById", mapOf("posts" to wallMatch), vkToken)
                val postObj = wallJson?.optJSONObject("response")?.optJSONArray("items")?.optJSONObject(0)
                    ?: wallJson?.optJSONArray("response")?.optJSONObject(0)
                if (postObj != null) {
                    val pText = cleanDisplayText(postObj.optString("text", ""))
                    val atts = postObj.optJSONArray("attachments")
                    val chapters = ArrayList<Pair<String, String>>()
                    var cover: String? = null
                    var firstArtist = ""
                    if (atts != null) {
                        for (i in 0 until atts.length()) {
                            val att = atts.optJSONObject(i) ?: continue
                            when (att.optString("type")) {
                                "audio" -> {
                                    val a = att.optJSONObject("audio") ?: continue
                                    val au = cleanDisplayText(a.optString("artist", ""))
                                    val ti = cleanDisplayText(a.optString("title", ""))
                                    val durS = a.optLong("duration", 0L)
                                    val u = a.optString("url", "")
                                    if (firstArtist.isBlank() && au.isNotBlank()) firstArtist = au
                                    if (u.startsWith("http")) {
                                        val lbl = listOfNotNull(au.ifBlank { null }, ti.ifBlank { null }).joinToString(" — ")
                                            .ifBlank { "Глава ${chapters.size + 1}" }
                                        chapters.add((if (durS > 0L) "$lbl · ${fmt(durS * 1000L)}" else lbl) to u)
                                    }
                                }
                                "photo" -> {
                                    if (cover == null) {
                                        val sizes = att.optJSONObject("photo")?.optJSONArray("sizes")
                                        if (sizes != null && sizes.length() > 0) {
                                            cover = sizes.optJSONObject(sizes.length() - 1)?.optString("url", "")?.takeIf { it.startsWith("http") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val lines = pText.lines().map { cleanDisplayText(it) }.filter { isHumanReadableTitle(it) }
                    val title = lines.firstOrNull()?.take(120) ?: firstArtist.ifBlank { "Аудиокнига ВКонтакте" }
                    val b = Book(title = title, url = canonUrl, cover = cover, site = SITE_NAME, author = firstArtist, dur = if (chapters.isNotEmpty()) "${chapters.size} гл." else "", snippet = pText.take(240))
                    val m = Meta(title = title, author = firstArtist, dur = b.dur, desc = pText.take(520), cover = cover.orEmpty())
                    return@withContext VkBookDetail(canonUrl, b, m, chapters, chapters.size, authRecommended = false)
                }
            }

            // 1b. VK audio search group item: vk.com/audio<oid>_<aid>?vkq=<group>
            val vkqMatch = Regex("""[?&]vkq=([^&]+)""").find(canonUrl)?.groupValues?.get(1)
            if (!vkqMatch.isNullOrBlank()) {
                val decodedQ = runCatching { URLDecoder.decode(vkqMatch, "UTF-8") }.getOrDefault(vkqMatch)
                val searchJson = vkApiGet("audio.search", mapOf("q" to decodedQ, "count" to "50", "sort" to "2"), vkToken)
                val items = searchJson?.optJSONObject("response")?.optJSONArray("items")
                val chapters = ArrayList<Pair<String, String>>()
                var firstArtist = ""
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val a = items.optJSONObject(i) ?: continue
                        val u = a.optString("url", "")
                        if (!u.startsWith("http")) continue
                        val au = cleanDisplayText(a.optString("artist", ""))
                        val ti = cleanDisplayText(a.optString("title", ""))
                        val durS = a.optLong("duration", 0L)
                        if (firstArtist.isBlank() && au.isNotBlank()) firstArtist = au
                        val lbl = listOfNotNull(au.ifBlank { null }, ti.ifBlank { null }).joinToString(" — ")
                        chapters.add((if (durS > 0L) "$lbl · ${fmt(durS * 1000L)}" else lbl) to u)
                    }
                }
                if (chapters.isNotEmpty()) {
                    val b = Book(title = decodedQ, url = canonUrl, cover = null, site = SITE_NAME, author = firstArtist, dur = "${chapters.size} гл.")
                    val m = Meta(title = decodedQ, author = firstArtist, dur = "${chapters.size} гл.")
                    return@withContext VkBookDetail(canonUrl, b, m, chapters, chapters.size, authRecommended = false)
                }
            }

            // 1c. Playlist: vk.com/music/playlist/<oid>_<pid>_<accessKey>
            val plMatch = Regex("""playlist/(-?\d+)_(\d+)(?:_([a-zA-Z0-9]+))?""").find(canonUrl)
            if (plMatch != null) {
                val oid = plMatch.groupValues[1]
                val pid = plMatch.groupValues[2]
                val ak = plMatch.groupValues[3]
                val pMap = mutableMapOf("owner_id" to oid, "album_id" to pid, "count" to "100")
                if (ak.isNotBlank()) pMap["access_key"] = ak
                val plAudio = vkApiGet("audio.get", pMap, vkToken)
                val items = plAudio?.optJSONObject("response")?.optJSONArray("items")
                val chapters = ArrayList<Pair<String, String>>()
                var firstArtist = ""
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val a = items.optJSONObject(i) ?: continue
                        val u = a.optString("url", "")
                        if (!u.startsWith("http")) continue
                        val au = cleanDisplayText(a.optString("artist", ""))
                        val ti = cleanDisplayText(a.optString("title", ""))
                        val durS = a.optLong("duration", 0L)
                        if (firstArtist.isBlank() && au.isNotBlank()) firstArtist = au
                        val lbl = listOfNotNull(au.ifBlank { null }, ti.ifBlank { null }).joinToString(" — ")
                        chapters.add((if (durS > 0L) "$lbl · ${fmt(durS * 1000L)}" else lbl) to u)
                    }
                }
                if (chapters.isNotEmpty()) {
                    val b = Book(title = firstArtist.ifBlank { "Плейлист ВК" }, url = canonUrl, cover = null, site = SITE_NAME, author = firstArtist, dur = "${chapters.size} гл.")
                    val m = Meta(title = b.title, author = firstArtist, dur = "${chapters.size} гл.")
                    return@withContext VkBookDetail(canonUrl, b, m, chapters, chapters.size, authRecommended = false)
                }
            }
        }

        // 2. Try OkHttp GET with modern Chrome 134 headers
        var title = ""
        var postText = ""
        var cover: String? = null
        var rawTracks: List<Triple<String, String, String>> = emptyList()
        var blocked = false

        val mobUrl = normalizeToMobileVk(canonUrl)
        val okRes = mvkGetWithUrl(mobUrl, cookie = vkCookie)
        if (okRes != null && !isVkBlockedTitleOrPage(okRes.second.take(800), okRes.first)) {
            val doc = Jsoup.parse(okRes.second, okRes.first)
            postText = cleanDisplayText(doc.selectFirst(".pi_text, .wall_post_text")?.text().orEmpty())
            val ogTitle = cleanDisplayText(doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty())
            val h1Title = cleanDisplayText(doc.selectFirst(".audioPlaylistSnippet__title, .op_header, h1, h2")?.text().orEmpty())
            cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
                ?.takeIf { it.startsWith("http") && "camera_" !in it }
                ?: doc.selectFirst(".pi_medias_photo, .audioPlaylistSnippet__cover img")?.absUrl("src")
                    ?.takeIf { it.startsWith("http") }
            rawTracks = extractTracksFromWallElement(doc.body(), vkUid)
            val lines = postText.lines().map { cleanDisplayText(it) }.filter { isHumanReadableTitle(it) && !isVkBlockedTitleOrPage(it) }
            title = when {
                isHumanReadableTitle(h1Title) && !isVkBlockedTitleOrPage(h1Title) && !h1Title.equals("Стена", true) && !h1Title.equals("Запись на стене", true) -> h1Title
                lines.isNotEmpty() -> lines.first().take(120)
                isHumanReadableTitle(ogTitle) && !isVkBlockedTitleOrPage(ogTitle) -> ogTitle.take(120)
                rawTracks.isNotEmpty() -> rawTracks.first().first.substringBefore("·").trim()
                else -> ""
            }
        } else {
            blocked = true
        }

        // 3. If OkHttp got badbrowser/challenge OR found 0 tracks, use real modern Chrome WebView!
        if ((blocked || title.isBlank() || rawTracks.isEmpty()) && ctx != null) {
            val snap = extractViaWebView(ctx, canonUrl, vkUid)
            if (!snap.isLoginOrBlocked) {
                if (snap.postText.isNotBlank()) postText = snap.postText
                if (snap.cover.isNotBlank()) cover = snap.cover
                if (snap.tracks.isNotEmpty()) {
                    rawTracks = snap.tracks
                } else if (snap.interceptedAudioUrls.isNotEmpty()) {
                    rawTracks = snap.interceptedAudioUrls.mapIndexed { idx, u ->
                        Triple("Глава ${idx + 1}", u, "")
                    }
                }
                val snapLines = snap.postText.lines().map { cleanDisplayText(it) }.filter { isHumanReadableTitle(it) && !isVkBlockedTitleOrPage(it) }
                if (title.isBlank() || isVkBlockedTitleOrPage(title)) {
                    title = when {
                        isHumanReadableTitle(snap.title) && !isVkBlockedTitleOrPage(snap.title) && !snap.title.equals("Стена", true) -> snap.title
                        snapLines.isNotEmpty() -> snapLines.first().take(120)
                        rawTracks.isNotEmpty() -> rawTracks.first().first.substringBefore("·").trim()
                        else -> ""
                    }
                }
            }
        }

        // 4. Guest-friendly VK Widget & OpenGraph Social-Preview fallback (bypasses VK ID login wall!)
        if (title.isBlank() || isVkBlockedTitleOrPage(title)) {
            val wallPair = Regex("""wall(-?\d+)_(\d+)""", RegexOption.IGNORE_CASE).find(canonUrl)
            if (wallPair != null) {
                fetchVkWallWidget(wallPair.groupValues[1], wallPair.groupValues[2])?.let { (wText, wImg) ->
                    if (wText.isNotBlank()) postText = wText
                    if (cover.isNullOrBlank() && wImg.isNotBlank()) cover = wImg
                    val wLines = wText.lines().map { cleanDisplayText(it) }.filter { isHumanReadableTitle(it) && !isVkBlockedTitleOrPage(it) }
                    if (wLines.isNotEmpty()) title = wLines.first().take(120)
                }
            }
        }
        if (title.isBlank() || isVkBlockedTitleOrPage(title)) {
            fetchVkOpenGraphPreview(canonUrl)?.let { (ogT, ogD, ogI) ->
                if (cover.isNullOrBlank() && ogI.isNotBlank()) cover = ogI
                if (postText.isBlank() && ogD.isNotBlank()) postText = ogD
                val descLines = ogD.lines().map { cleanDisplayText(it) }.filter { isHumanReadableTitle(it) && !isVkBlockedTitleOrPage(it) }
                val candTitle = when {
                    isHumanReadableTitle(ogT) && !isVkBlockedTitleOrPage(ogT) && !ogT.startsWith("Запись на стене", true) -> ogT
                    descLines.isNotEmpty() -> descLines.first().take(120)
                    else -> ""
                }
                if (candTitle.isNotBlank()) title = candTitle
            }
        }

        if (title.isBlank() || isVkBlockedTitleOrPage(title)) {
            return@withContext null
        }

        val firstArtist = rawTracks.firstOrNull()?.third.orEmpty()
        val hasVkAuth = vkUid > 0L || vkCookie.isNotBlank() || vkToken.isNotBlank()
        val candidateChapters = rawTracks.mapNotNull { (lbl, uri, _) ->
            if (uri.isNotBlank()) lbl to uri else null
        }.filter { (_, uri) ->
            uri.startsWith("http://") || uri.startsWith("https://") || (hasVkAuth && isVkTrackUri(uri))
        }

        // Pre-flight verify chapter #0 before handing VK chapters to ExoPlayer
        val verifiedChapters = if (candidateChapters.isNotEmpty()) {
            val firstTarget = candidateChapters.first().second
            val resolvedFirst = if (isVkTrackUri(firstTarget)) {
                resolveTrackStreamUrlBlocking(extractTrackSpecFromUri(firstTarget), vkCookie, vkToken, vkUid)
            } else {
                firstTarget
            }
            if (!resolvedFirst.isNullOrBlank() && verifyAudioUrlBlocking(resolvedFirst, vkCookie)) {
                candidateChapters
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val book = Book(
            title = title,
            url = canonUrl,
            cover = cover,
            site = SITE_NAME,
            author = firstArtist,
            dur = if (rawTracks.isNotEmpty()) "${rawTracks.size} гл." else "",
            snippet = postText.take(240),
            isFragment = false
        )
        val meta = Meta(
            title = title,
            author = firstArtist,
            dur = if (rawTracks.isNotEmpty()) "${rawTracks.size} гл." else "",
            desc = postText.take(520),
            cover = cover.orEmpty(),
            isFragment = false
        )

        VkBookDetail(
            bookUrl = canonUrl,
            book = book,
            meta = meta,
            chapters = verifiedChapters,
            trackCount = rawTracks.size,
            authRecommended = !hasVkAuth && verifiedChapters.isEmpty()
        )
    }

    fun resolveTrackStreamUrlBlocking(
        trackSpec: String,
        vkCookie: String,
        vkToken: String,
        vkUid: Long
    ): String? {
        if (trackSpec.isBlank()) return null

        // 1. VK API audio.getById when OAuth token is present
        if (vkToken.isNotBlank()) {
            val idPair = trackSpec.split('_').take(2).joinToString("_")
            val root = vkApiGet("audio.getById", mapOf("audios" to idPair), vkToken)
            val u = root?.optJSONArray("response")?.optJSONObject(0)?.optString("url", "").orEmpty()
            if (u.startsWith("http")) return u
        }

        // 2. Reload audio via m.vk.com / al_audio.php with session cookies
        if (vkCookie.isNotBlank()) {
            val reloadEndpoints = listOf(
                "$MVK_BASE/audio" to mapOf("act" to "reload_audio", "ids" to trackSpec),
                "https://vk.com/al_audio.php" to mapOf("act" to "reload_audio", "al" to "1", "ids" to trackSpec)
            )
            for ((ep, params) in reloadEndpoints) {
                val resp = mvkPost(ep, params, cookie = vkCookie) ?: continue
                val urlMatch = Regex("""https?://[^"'\s\\]+(?:audio_api_unavailable|\.mp3|\.m3u8)[^"'\s\\]*""", RegexOption.IGNORE_CASE)
                    .find(resp.replace("\\/", "/"))?.value
                if (!urlMatch.isNullOrBlank()) {
                    val decoded = decodeVkAudioUrl(urlMatch, vkUid)
                    if (decoded.startsWith("http")) return decoded
                    if (!urlMatch.contains("audio_api_unavailable")) return urlMatch
                }
            }
        }
        return null
    }
}
