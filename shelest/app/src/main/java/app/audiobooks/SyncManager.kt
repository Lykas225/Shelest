package app.audiobooks

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class SyncResult(
    val ok: Boolean,
    val message: String,
    val updatedPositions: Int = 0,
    val mergedFavs: Int = 0,
    val mergedMarks: Int = 0,
    val remoteFound: Boolean = false
)

object SyncManager {
    const val PROVIDER_NONE = 0
    const val PROVIDER_GITHUB_GIST = 1
    const val PROVIDER_WEBDAV = 2

    const val GIST_FILENAME = "shelest_sync_v1.json"
    const val GITHUB_TOKEN_CREATE_URL = "https://github.com/settings/tokens/new?scopes=gist&description=Shelest+Sync"
    const val DEFAULT_WEBDAV_URL = "https://webdav.yandex.ru"
    const val YANDEX_APPPASS_URL = "https://id.yandex.ru/security/app-passwords"

    private val syncMutex = Mutex()

    private val syncHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val JSON_MT = "application/json; charset=utf-8".toMediaType()

    fun openExternalUrl(ctx: Context, url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isConfigured(st: Store): Boolean = when (st.syncProvider) {
        PROVIDER_GITHUB_GIST -> st.syncGithubToken.isNotBlank()
        PROVIDER_WEBDAV -> st.syncWebdavUrl.isNotBlank() && st.syncWebdavUser.isNotBlank() && st.syncWebdavPass.isNotBlank()
        else -> false
    }

    fun providerDisplayName(provider: Int): String = when (provider) {
        PROVIDER_GITHUB_GIST -> "GitHub Gist (приватный)"
        PROVIDER_WEBDAV -> "Яндекс Диск / WebDAV"
        else -> "Не подключена"
    }

    fun formatSyncTime(ts: Long): String {
        if (ts <= 0L) return ""
        return runCatching {
            SimpleDateFormat("dd.MM в HH:mm", Locale("ru")).format(Date(ts))
        }.getOrDefault("")
    }

    private fun normalizeWebdavFileUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return if (withScheme.endsWith(".json", ignoreCase = true)) {
            withScheme
        } else {
            "$withScheme/$GIST_FILENAME"
        }
    }

    private fun gistRequestBuilder(url: String, token: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Shelest-Android-Sync")

    private fun findOrFetchGist(token: String, savedGistId: String): Result<Pair<String, String?>> = runCatching {
        fun readGistObj(gistObj: JSONObject): Pair<String, String?> {
            val id = gistObj.optString("id", "")
            val files = gistObj.optJSONObject("files")
            val fileObj = files?.optJSONObject(GIST_FILENAME) ?: return id to null
            val truncated = fileObj.optBoolean("truncated", false)
            val rawUrl = fileObj.optString("raw_url", "")
            val content = if (truncated && rawUrl.isNotBlank()) {
                syncHttp.newCall(gistRequestBuilder(rawUrl, token).get().build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            } else {
                fileObj.optString("content", "").takeIf { it.isNotBlank() }
            }
            return id to content
        }

        if (savedGistId.isNotBlank()) {
            syncHttp.newCall(gistRequestBuilder("https://api.github.com/gists/$savedGistId", token).get().build()).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) return@runCatching readGistObj(JSONObject(body))
                    }
                    401, 403 -> throw IllegalStateException("Токен GitHub отклонён (HTTP ${resp.code}) — проверьте права gist")
                    404 -> { /* Gist deleted remotely; search or create new below */ }
                    else -> throw IllegalStateException("GitHub вернул код ${resp.code}")
                }
            }
        }

        // Auto-discover existing Shelest sync gist across user's gists
        syncHttp.newCall(gistRequestBuilder("https://api.github.com/gists?per_page=30", token).get().build()).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException("Токен GitHub недействителен или без права «gist» (HTTP ${resp.code})")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Ошибка доступа к GitHub Gist (HTTP ${resp.code})")
            }
            val arr = JSONArray(resp.body?.string().orEmpty())
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val files = g.optJSONObject("files") ?: continue
                if (files.has(GIST_FILENAME)) {
                    val foundId = g.optString("id", "")
                    if (foundId.isNotBlank()) {
                        // Fetch full gist content
                        syncHttp.newCall(gistRequestBuilder("https://api.github.com/gists/$foundId", token).get().build()).execute().use { fullResp ->
                            if (fullResp.isSuccessful) {
                                return@runCatching readGistObj(JSONObject(fullResp.body?.string().orEmpty()))
                            }
                        }
                    }
                }
            }
        }

        "" to null
    }

    private fun uploadGist(token: String, gistId: String, payloadJson: String): Result<String> = runCatching {
        val filePayload = JSONObject().put("content", payloadJson)
        val filesObj = JSONObject().put(GIST_FILENAME, filePayload)
        val bodyObj = JSONObject().put("files", filesObj)
        if (gistId.isBlank()) {
            bodyObj.put("description", "Shelest Audiobook Sync (${Build.MODEL})")
            bodyObj.put("public", false)
        }
        val reqBody = bodyObj.toString().toRequestBody(JSON_MT)
        val req = if (gistId.isNotBlank()) {
            gistRequestBuilder("https://api.github.com/gists/$gistId", token).patch(reqBody).build()
        } else {
            gistRequestBuilder("https://api.github.com/gists", token).post(reqBody).build()
        }
        syncHttp.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException("Нет прав на запись в GitHub Gist — включите галочку «gist» при создании токена")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Не удалось сохранить в GitHub Gist (HTTP ${resp.code})")
            }
            val respObj = JSONObject(resp.body?.string().orEmpty())
            respObj.optString("id", gistId)
        }
    }

    private fun pullWebdav(rawUrl: String, user: String, pass: String): Result<String?> = runCatching {
        val fileUrl = normalizeWebdavFileUrl(rawUrl)
        if (fileUrl.isBlank()) throw IllegalArgumentException("Укажите адрес WebDAV")
        val auth = Credentials.basic(user.trim(), pass, Charsets.UTF_8)
        val req = Request.Builder()
            .url(fileUrl)
            .header("Authorization", auth)
            .header("User-Agent", "Shelest-Android-Sync")
            .get()
            .build()
        syncHttp.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> resp.body?.string()?.takeIf { it.isNotBlank() }
                resp.code == 404 -> null
                resp.code == 401 || resp.code == 403 ->
                    throw IllegalStateException("Неверный логин или пароль приложения WebDAV (HTTP ${resp.code})")
                else -> throw IllegalStateException("Сервер WebDAV вернул код ${resp.code}")
            }
        }
    }

    private fun pushWebdav(rawUrl: String, user: String, pass: String, payloadJson: String): Result<Unit> = runCatching {
        val fileUrl = normalizeWebdavFileUrl(rawUrl)
        if (fileUrl.isBlank()) throw IllegalArgumentException("Укажите адрес WebDAV")
        val auth = Credentials.basic(user.trim(), pass, Charsets.UTF_8)
        val req = Request.Builder()
            .url(fileUrl)
            .header("Authorization", auth)
            .header("User-Agent", "Shelest-Android-Sync")
            .put(payloadJson.toRequestBody(JSON_MT))
            .build()
        syncHttp.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException("Отказано в записи WebDAV (HTTP ${resp.code}) — проверьте пароль приложения")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Ошибка записи в WebDAV (HTTP ${resp.code})")
            }
        }
    }

    /**
     * Full two-way cloud synchronization:
     * 1. Pulls remote cloud JSON (if present).
     * 2. Merges remote listening positions (latest timestamp wins per book), favorites, bookmarks, statuses, and stats.
     * 3. Uploads the merged state back to the cloud.
     */
    suspend fun syncNow(ctx: Context, st: Store, pullOnly: Boolean = false): SyncResult =
        withContext(Dispatchers.IO) {
            if (!isConfigured(st)) {
                return@withContext SyncResult(false, "Облачная синхронизация не настроена")
            }
            if (!isOnline(ctx)) {
                return@withContext SyncResult(false, "Нет подключения к интернету — синхронизация выполнится при появлении сети")
            }
            syncMutex.withLock {
                when (st.syncProvider) {
                    PROVIDER_GITHUB_GIST -> {
                        val token = st.syncGithubToken
                        val pulled = findOrFetchGist(token, st.syncGistId).getOrElse { err ->
                            return@withLock SyncResult(false, err.message ?: "Ошибка подключения к GitHub Gist")
                        }
                        var gistId = pulled.first
                        val remoteJson = pulled.second
                        if (gistId.isNotBlank() && gistId != st.syncGistId) {
                            st.syncGistId = gistId
                        }

                        var updatedPos = 0
                        var mergedFavs = 0
                        var mergedMarks = 0
                        if (!remoteJson.isNullOrBlank()) {
                            val mergeRes = st.mergeCloudSyncJson(remoteJson).getOrElse { err ->
                                return@withLock SyncResult(false, "Ошибка чтения облачной копии: ${err.message}")
                            }
                            updatedPos = mergeRes.first
                            mergedFavs = mergeRes.second
                            mergedMarks = mergeRes.third
                        }

                        if (!pullOnly) {
                            val mergedJson = st.buildCloudSyncJson()
                            val newId = uploadGist(token, gistId, mergedJson).getOrElse { err ->
                                return@withLock SyncResult(false, err.message ?: "Ошибка выгрузки в GitHub Gist")
                            }
                            if (newId.isNotBlank()) st.syncGistId = newId
                        }

                        val now = System.currentTimeMillis()
                        st.lastSyncMs = now
                        val detail = buildSummaryText(updatedPos, mergedFavs, mergedMarks, !remoteJson.isNullOrBlank())
                        SyncResult(
                            ok = true,
                            message = "Синхронизировано (${formatSyncTime(now)})$detail",
                            updatedPositions = updatedPos,
                            mergedFavs = mergedFavs,
                            mergedMarks = mergedMarks,
                            remoteFound = !remoteJson.isNullOrBlank()
                        )
                    }

                    PROVIDER_WEBDAV -> {
                        val url = st.syncWebdavUrl
                        val user = st.syncWebdavUser
                        val pass = st.syncWebdavPass

                        val remoteJson = pullWebdav(url, user, pass).getOrElse { err ->
                            return@withLock SyncResult(false, err.message ?: "Ошибка чтения WebDAV")
                        }

                        var updatedPos = 0
                        var mergedFavs = 0
                        var mergedMarks = 0
                        if (!remoteJson.isNullOrBlank()) {
                            val mergeRes = st.mergeCloudSyncJson(remoteJson).getOrElse { err ->
                                return@withLock SyncResult(false, "Ошибка чтения файла WebDAV: ${err.message}")
                            }
                            updatedPos = mergeRes.first
                            mergedFavs = mergeRes.second
                            mergedMarks = mergeRes.third
                        }

                        if (!pullOnly) {
                            val mergedJson = st.buildCloudSyncJson()
                            pushWebdav(url, user, pass, mergedJson).getOrElse { err ->
                                return@withLock SyncResult(false, err.message ?: "Ошибка выгрузки в WebDAV")
                            }
                        }

                        val now = System.currentTimeMillis()
                        st.lastSyncMs = now
                        val detail = buildSummaryText(updatedPos, mergedFavs, mergedMarks, !remoteJson.isNullOrBlank())
                        SyncResult(
                            ok = true,
                            message = "Синхронизировано (${formatSyncTime(now)})$detail",
                            updatedPositions = updatedPos,
                            mergedFavs = mergedFavs,
                            mergedMarks = mergedMarks,
                            remoteFound = !remoteJson.isNullOrBlank()
                        )
                    }

                    else -> SyncResult(false, "Облачная синхронизация отключена")
                }
            }
        }

    private fun buildSummaryText(updatedPos: Int, mergedFavs: Int, mergedMarks: Int, hadRemote: Boolean): String {
        val parts = mutableListOf<String>()
        if (updatedPos > 0) parts.add("позиций: $updatedPos")
        if (mergedFavs > 0) parts.add("избранного: $mergedFavs")
        if (mergedMarks > 0) parts.add("закладок: $mergedMarks")
        return when {
            parts.isNotEmpty() -> " · обновлено ${parts.joinToString(", ")}"
            !hadRemote -> " · облачная копия создана"
            else -> " · всё актуально"
        }
    }
}
