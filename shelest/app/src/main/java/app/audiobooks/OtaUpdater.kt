package app.audiobooks

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ReleaseInfo(
    val versionCode: Long,
    val versionName: String,
    val tagName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed class OtaCheckResult {
    data class Available(val release: ReleaseInfo) : OtaCheckResult()
    data class UpToDate(val currentVersion: String) : OtaCheckResult()
    data class Error(val message: String) : OtaCheckResult()
}

sealed class ApkVerifyResult {
    data class Valid(val archiveVersionCode: Long, val archiveVersionName: String) : ApkVerifyResult()
    data class Invalid(val reason: String) : ApkVerifyResult()
}

object OtaUpdater {
    private val dlHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun fetchJson(url: String): String? {
        return try {
            dlHttp.newCall(
                Request.Builder()
                    .url(url)
                    .header("User-Agent", "Shelest-Android-OTA")
                    .header("Accept", "application/vnd.github+json")
                    .build()
            ).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseTagBuildNumber(tag: String, releaseName: String, apkName: String): Long {
        val cleanTag = tag.trim().removePrefix("v").removePrefix("V")
        // Pure integer tag like "v14" or "14" (matches GITHUB_RUN_NUMBER)
        cleanTag.toLongOrNull()?.let { return it }

        // Dotted tag like "v4.14" -> trailing build number is 14
        val dotted = Regex("""^\d+\.(\d+)(?:\.(\d+))?$""").find(cleanTag)
        if (dotted != null) {
            val second = dotted.groupValues[1].toLongOrNull() ?: 0L
            val third = dotted.groupValues[2].toLongOrNull()
            return third ?: second
        }

        // Try extracting build number from release title or APK filename
        val fromName = Regex("""(?:build\s*|v?\d+\.)(\d+)""", RegexOption.IGNORE_CASE)
            .find("$releaseName $apkName")?.groupValues?.get(1)?.toLongOrNull()
        if (fromName != null) return fromName

        return cleanTag.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
    }

    private fun parseDisplayVersion(tag: String, releaseName: String, buildCode: Long): String {
        val verInName = Regex("""\b(\d+\.\d+(?:\.\d+)?)\b""").find(releaseName)?.groupValues?.get(1)
        if (!verInName.isNullOrBlank()) return verInName
        val cleanTag = tag.trim().removePrefix("v").removePrefix("V")
        if (cleanTag.contains('.')) return cleanTag
        return if (buildCode > 0L) "17.$buildCode" else cleanTag.ifBlank { "новая" }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.split(".").mapNotNull { it.replace(Regex("[^0-9]"), "").toIntOrNull() }
        val pb = b.split(".").mapNotNull { it.replace(Regex("[^0-9]"), "").toIntOrNull() }
        if (pa.isEmpty() || pb.isEmpty()) return 0
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun formatIsoDate(iso: String): String {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(iso.trim()) ?: return ""
        return "${m.groupValues[3]}.${m.groupValues[2]}.${m.groupValues[1]}"
    }

    private fun parseReleaseJson(o: JSONObject): ReleaseInfo? {
        if (o.optBoolean("draft", false)) return null
        val assets = o.optJSONArray("assets") ?: return null
        var chosen: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            if (url.isBlank()) continue
            if (name.endsWith(".apk", ignoreCase = true)) {
                chosen = a
                break
            }
            if (chosen == null) chosen = a
        }
        val asset = chosen ?: return null
        val apkUrl = asset.optString("browser_download_url", "")
        if (apkUrl.isBlank()) return null

        val tag = o.optString("tag_name", "")
        val name = o.optString("name", "").ifBlank { tag }
        val apkName = asset.optString("name", "Shelest-update.apk")
        val buildCode = parseTagBuildNumber(tag, name, apkName)
        val verName = parseDisplayVersion(tag, name, buildCode)
        val body = o.optString("body", "").trim()
            .ifBlank { "Улучшения стабильности, интерфейса и поиска аудиокниг." }

        return ReleaseInfo(
            versionCode = buildCode,
            versionName = verName,
            tagName = tag.ifBlank { "v$buildCode" },
            title = name,
            changelog = body,
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = asset.optLong("size", 0L),
            publishedAt = formatIsoDate(o.optString("published_at", ""))
        )
    }

    suspend fun checkLatest(currentVerCode: Long, currentVerName: String): OtaCheckResult =
        withContext(Dispatchers.IO) {
            var release: ReleaseInfo? = null

            val latestRaw = fetchJson("https://api.github.com/repos/$UPDATE_REPO/releases/latest")
            if (latestRaw != null) {
                release = runCatching { parseReleaseJson(JSONObject(latestRaw)) }.getOrNull()
            }

            if (release == null) {
                val listRaw = fetchJson("https://api.github.com/repos/$UPDATE_REPO/releases?per_page=5")
                if (listRaw == null) {
                    return@withContext OtaCheckResult.Error(
                        "Не удалось связаться с сервером обновлений. Проверьте интернет и наличие опубликованных Releases в репозитории $UPDATE_REPO."
                    )
                }
                val arr = runCatching { JSONArray(listRaw) }.getOrNull()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val parsed = parseReleaseJson(obj)
                        if (parsed != null) {
                            release = parsed
                            break
                        }
                    }
                }
            }

            val found = release
                ?: return@withContext OtaCheckResult.Error("В репозитории пока нет релизов с APK-файлом")

            val newerByCode = found.versionCode > currentVerCode
            val newerBySemver = compareSemver(found.versionName, currentVerName) > 0

            if (newerByCode || newerBySemver) {
                OtaCheckResult.Available(found)
            } else {
                OtaCheckResult.UpToDate(currentVerName)
            }
        }

    fun updatesDir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    suspend fun downloadApk(
        ctx: Context,
        release: ReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = updatesDir(ctx)
            dir.listFiles()?.forEach { it.delete() }

            val partFile = File(dir, "shelest_update.apk.part")
            val finalFile = File(dir, "shelest_update.apk")

            val req = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", "Shelest-Android-OTA")
                .build()

            dlHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Сервер вернул код ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("Пустой ответ при загрузке APK")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                var downloaded = 0L
                var lastReportMs = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (!coroutineContext.isActive) {
                                partFile.delete()
                                throw kotlinx.coroutines.CancellationException("Загрузка отменена")
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L || (total > 0L && downloaded >= total)) {
                                lastReportMs = now
                                onProgress(downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(downloaded, if (total > 0L) total else downloaded)
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            finalFile
        }
    }

    @Suppress("DEPRECATION")
    fun verifyApk(ctx: Context, apkFile: File, currentVerCode: Long): ApkVerifyResult {
        if (!apkFile.exists() || apkFile.length() < 100_000L) {
            return ApkVerifyResult.Invalid("Скачанный файл повреждён или неполный")
        }
        val pm = ctx.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull() ?: return ApkVerifyResult.Invalid("Файл не является корректным Android APK")

        if (info.packageName != ctx.packageName) {
            return ApkVerifyResult.Invalid(
                "Несовместимый пакет (${info.packageName} вместо ${ctx.packageName})"
            )
        }
        val archiveCode = PackageInfoCompat.getLongVersionCode(info)
        if (archiveCode < currentVerCode) {
            return ApkVerifyResult.Invalid("Версия в файле ($archiveCode) старше установленной ($currentVerCode)")
        }
        return ApkVerifyResult.Valid(archiveCode, info.versionName ?: "")
    }

    fun canInstallPackages(ctx: Context): Boolean =
        runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

    fun openUnknownSourcesSettings(ctx: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
    }

    fun installApk(ctx: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun cleanupOldUpdates(ctx: Context, currentVerCode: Long) {
        try {
            val dir = File(ctx.cacheDir, "updates")
            if (!dir.exists()) return
            val apk = File(dir, "shelest_update.apk")
            val shouldClear = if (apk.exists()) {
                val res = verifyApk(ctx, apk, currentVerCode)
                res !is ApkVerifyResult.Valid || res.archiveVersionCode <= currentVerCode
            } else {
                true
            }
            if (shouldClear) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }

    fun fmtSizeMb(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f МБ", mb)
    }
}
