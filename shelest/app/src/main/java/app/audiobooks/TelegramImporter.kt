package app.audiobooks

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class LocalBook(
    val id: String,
    val title: String,
    val author: String = "",
    val reader: String = "",
    val series: String = "",
    val dur: String = "",
    val coverPath: String? = null,
    val sourceLabel: String = "Telegram",
    val folderUri: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val chapters: List<Pair<String, String>> = emptyList()
) {
    fun toBook(): Book = Book(
        title = title,
        url = "local://$id",
        cover = coverPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { "file://$it" },
        site = sourceLabel.ifBlank { "Telegram" },
        author = author,
        reader = reader,
        series = series,
        dur = dur
    )
}

data class TgChannel(
    val username: String,
    val title: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val isPrivate: Boolean = false,
    val inviteUrl: String = ""
)

data class TgPost(
    val channelUsername: String,
    val channelTitle: String,
    val postId: Long,
    val postUrl: String,
    val tgDeepLink: String,
    val title: String,
    val text: String,
    val cover: String?,
    val date: String,
    val audioHints: List<String>,
    val directAudioUrl: String = "",
    val hasHiddenMedia: Boolean = false,
    val author: String = "",
    val reader: String = "",
    val duration: String = "",
    val hashtags: List<String> = emptyList()
)

data class TgChannelFetchResult(
    val username: String,
    val channelTitle: String,
    val posts: List<TgPost>,
    val statusNote: String = "",
    val webPreviewUnavailable: Boolean = false,
    val oldestPostId: Long = 0L
)

sealed class ParsedChannelInput {
    data class Public(val username: String) : ParsedChannelInput()
    data class PrivateInvite(val key: String, val inviteUrl: String) : ParsedChannelInput()
    data class Error(val message: String) : ParsedChannelInput()
}

private data class AudioTagInfo(
    val title: String = "",
    val album: String = "",
    val artist: String = "",
    val trackNum: Int = 9999,
    val durationMs: Long = 0L,
    val coverBytes: ByteArray? = null,
    val hasAudio: Boolean = false
)

private data class SafAudioFile(
    val uri: Uri,
    val displayName: String,
    val subfolder: String
)

private enum class SniffedKind {
    AUDIO, ZIP, IMAGE, UNKNOWN
}

object TelegramImporter {
    const val MEDIASTORE_SOURCE_TAG = "mediastore://telegram"

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4b", "m4a", "ogg", "opus", "aac", "flac", "wav", "wma", "oga")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    private val tgHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private const val TG_DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    fun isAudioFile(name: String, mime: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in AUDIO_EXTENSIONS) return true
        val m = mime?.lowercase() ?: return false
        return m.startsWith("audio/") || m == "application/ogg"
    }

    fun isZipFile(name: String, mime: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "zip") return true
        val m = mime?.lowercase() ?: return false
        return m == "application/zip" || m == "application/x-zip-compressed"
    }

    fun isImageFile(name: String, mime: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in IMAGE_EXTENSIONS) return true
        val m = mime?.lowercase() ?: return false
        return m.startsWith("image/")
    }

    private fun detectMagicBytes(buf: ByteArray, len: Int): SniffedKind {
        if (len < 4) return SniffedKind.UNKNOWN
        val b0 = buf[0].toInt() and 0xFF
        val b1 = buf[1].toInt() and 0xFF
        val b2 = buf[2].toInt() and 0xFF
        val b3 = buf[3].toInt() and 0xFF

        // ZIP: PK\x03\x04
        if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return SniffedKind.ZIP
        // MP3 ID3 tag
        if (b0 == 0x49 && b1 == 0x44 && b2 == 0x33) return SniffedKind.AUDIO
        // MP3 MPEG frame sync (0xFF 0xE0+)
        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) return SniffedKind.AUDIO
        // OGG / OPUS: OggS
        if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) return SniffedKind.AUDIO
        // FLAC: fLaC
        if (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43) return SniffedKind.AUDIO
        // M4A / M4B / MP4: ....ftyp
        if (len >= 8 && buf[4].toInt() == 0x66 && buf[5].toInt() == 0x74 && buf[6].toInt() == 0x79 && buf[7].toInt() == 0x70) {
            return SniffedKind.AUDIO
        }
        // WAV: RIFF....WAVE
        if (len >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46) {
            if (buf[8].toInt() == 0x57 && buf[9].toInt() == 0x41 && buf[10].toInt() == 0x56 && buf[11].toInt() == 0x45) {
                return SniffedKind.AUDIO
            }
            if (buf[8].toInt() == 0x57 && buf[9].toInt() == 0x45 && buf[10].toInt() == 0x42 && buf[11].toInt() == 0x50) {
                return SniffedKind.IMAGE
            }
        }
        // JPEG
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return SniffedKind.IMAGE
        // PNG
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return SniffedKind.IMAGE

        return SniffedKind.UNKNOWN
    }

    private fun sniffUriKind(ctx: Context, uri: Uri, name: String, mime: String?): SniffedKind {
        if (isZipFile(name, mime)) return SniffedKind.ZIP
        if (isAudioFile(name, mime)) return SniffedKind.AUDIO
        if (isImageFile(name, mime)) return SniffedKind.IMAGE

        val head = ByteArray(16)
        val read = try {
            ctx.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: 0
        } catch (_: Exception) {
            0
        }
        val byMagic = detectMagicBytes(head, read)
        if (byMagic != SniffedKind.UNKNOWN) return byMagic

        // Final fallback: ask MediaMetadataRetriever if the URI contains audio
        val tags = readTagsFromUri(ctx, uri, wantCover = false)
        return if (tags.hasAudio || tags.durationMs > 0L) SniffedKind.AUDIO else SniffedKind.UNKNOWN
    }

    fun naturalCompare(a: String, b: String): Int {
        val rx = Regex("""(\d+|\D+)""")
        val ta = rx.findAll(a.lowercase()).map { it.value }.toList()
        val tb = rx.findAll(b.lowercase()).map { it.value }.toList()
        val len = minOf(ta.size, tb.size)
        for (i in 0 until len) {
            val pa = ta[i]
            val pb = tb[i]
            val na = pa.toLongOrNull()
            val nb = pb.toLongOrNull()
            val cmp = if (na != null && nb != null) na.compareTo(nb) else pa.compareTo(pb)
            if (cmp != 0) return cmp
        }
        return ta.size.compareTo(tb.size)
    }

    fun queryDisplayName(ctx: Context, uri: Uri): String {
        var name = ""
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = c.getString(idx) ?: ""
                }
            }
        } catch (_: Exception) {
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "audio.mp3"
        }
        return name.trim()
    }

    fun queryFolderName(ctx: Context, treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: ""
        val tail = docId.substringAfterLast(':').substringAfterLast('/').trim()
        if (tail.isNotBlank()) return tail
        return queryDisplayName(ctx, treeUri).ifBlank { "Папка Telegram" }
    }

    private fun stripExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        return base.replace('_', ' ').replace(Regex("""\s+"""), " ").trim()
    }

    private fun extractCommonBookGroupKey(filename: String): String {
        val base = stripExtension(filename)
        val stripped = base
            .replace(Regex("""[\s._\-–—]*(?:глава|часть|книга|трек|track|part|chapter|ch|pt|cd|диск)?[\s._\-–—#№]*\d{1,4}(?:\s*из\s*\d+)?\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^\s*\d{1,4}[\s._\-–—.)]+"""), "")
            .trim(' ', '-', '–', '—', '_', '.', ',', '(', ')', '[', ']')
        return if (stripped.length >= 3) stripped else base
    }

    private fun parseTrackNumber(raw: String?): Int {
        if (raw.isNullOrBlank()) return 9999
        return raw.substringBefore('/').trim().toIntOrNull() ?: 9999
    }

    private fun readTagsFromFile(file: File, wantCover: Boolean): AudioTagInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty()
                .ifBlank { mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty() }
            val track = parseTrackNumber(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER))
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" || dur > 0L
            val pic = if (wantCover) runCatching { mmr.embeddedPicture }.getOrNull() else null
            AudioTagInfo(title = title, album = album, artist = artist, trackNum = track, durationMs = dur, coverBytes = pic, hasAudio = hasAudio)
        } catch (_: Exception) {
            AudioTagInfo()
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun readTagsFromUri(ctx: Context, uri: Uri, wantCover: Boolean): AudioTagInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(ctx, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty()
                .ifBlank { mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty() }
            val track = parseTrackNumber(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER))
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" || dur > 0L
            val pic = if (wantCover) runCatching { mmr.embeddedPicture }.getOrNull() else null
            AudioTagInfo(title = title, album = album, artist = artist, trackNum = track, durationMs = dur, coverBytes = pic, hasAudio = hasAudio)
        } catch (_: Exception) {
            AudioTagInfo()
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun saveCoverBytes(ctx: Context, bookId: String, bytes: ByteArray?): String? {
        if (bytes == null || bytes.size < 200) return null
        return runCatching {
            val dir = File(ctx.filesDir, "tg_covers").apply { mkdirs() }
            val out = File(dir, "$bookId.jpg")
            FileOutputStream(out).use { it.write(bytes) }
            out.absolutePath
        }.getOrNull()
    }

    private fun unpackZipIntoDir(
        zipFile: File,
        bookDir: File,
        ctx: Context,
        bookId: String,
        existingCover: String?
    ): Pair<List<Pair<File, String>>, String?> {
        val extracted = ArrayList<Pair<File, String>>()
        var coverPath = existingCover
        val charsets = listOf(
            Charsets.UTF_8,
            runCatching { Charset.forName("CP866") }.getOrDefault(Charsets.UTF_8),
            runCatching { Charset.forName("windows-1251") }.getOrDefault(Charsets.UTF_8)
        )

        for (cs in charsets) {
            extracted.clear()
            val ok = try {
                ZipInputStream(FileInputStream(zipFile), cs).use { zis ->
                    var idx = 0
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        val rawName = entry.name.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (rawName.isBlank() || rawName.startsWith("._")) {
                            zis.closeEntry()
                            continue
                        }
                        if (isAudioFile(rawName, null)) {
                            idx++
                            val safe = rawName.replace(Regex("""[^a-zA-Zа-яА-Я0-9._\- ]"""), "_").take(80)
                            val dest = File(bookDir, "zip_${String.format("%03d", idx)}_$safe")
                            FileOutputStream(dest).use { out -> zis.copyTo(out, 32 * 1024) }
                            if (dest.length() > 1024L) extracted.add(dest to rawName)
                            else dest.delete()
                        } else if (coverPath == null && isImageFile(rawName, null)) {
                            val imgBytes = zis.readBytes()
                            if (imgBytes.size in 500..6_000_000) {
                                coverPath = saveCoverBytes(ctx, bookId, imgBytes)
                            }
                        }
                        zis.closeEntry()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
            if (ok && extracted.isNotEmpty()) break
        }
        return extracted to coverPath
    }

    /**
     * Imports audio files OR .zip audiobook archives (and optional cover photos) shared from Telegram
     * ("Поделиться -> Шелест") or picked manually. Handles extensionless Telegram provider URIs via magic-byte sniffing.
     */
    suspend fun importSharedUris(
        ctx: Context,
        uris: List<Uri>,
        preferredTitle: String = "",
        sourceLabel: String = "Telegram",
        onProgress: (done: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): LocalBook? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null

        val bookId = "tg_${System.currentTimeMillis()}"
        val bookDir = File(ctx.filesDir, "tg_books/$bookId").apply { mkdirs() }

        data class CopiedTrack(
            val file: File,
            val origName: String,
            val tag: AudioTagInfo
        )

        val copied = ArrayList<CopiedTrack>()
        var savedCoverPath: String? = null
        var totalDurMs = 0L
        var zipBaseTitle = ""

        uris.forEachIndexed { idx, uri ->
            val origName = queryDisplayName(ctx, uri)
            val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
            onProgress(idx, uris.size, origName)

            val kind = sniffUriKind(ctx, uri, origName, mime)
            when (kind) {
                SniffedKind.IMAGE -> {
                    if (savedCoverPath == null) {
                        val imgBytes = runCatching {
                            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        }.getOrNull()
                        if (imgBytes != null && imgBytes.size in 500..8_000_000) {
                            savedCoverPath = saveCoverBytes(ctx, bookId, imgBytes)
                        }
                    }
                }

                SniffedKind.ZIP -> {
                    if (zipBaseTitle.isBlank()) zipBaseTitle = stripExtension(origName)
                    val tmpZip = File(bookDir, "tmp_$idx.zip")
                    val copiedOk = try {
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tmpZip).use { output -> input.copyTo(output, 32 * 1024) }
                        }
                        tmpZip.exists() && tmpZip.length() > 128L
                    } catch (_: Exception) {
                        false
                    }
                    if (copiedOk) {
                        val (unpacked, newCover) = unpackZipIntoDir(tmpZip, bookDir, ctx, bookId, savedCoverPath)
                        savedCoverPath = newCover
                        for ((audioFile, rawName) in unpacked) {
                            val tag = readTagsFromFile(audioFile, wantCover = savedCoverPath == null)
                            if (savedCoverPath == null && tag.coverBytes != null) {
                                savedCoverPath = saveCoverBytes(ctx, bookId, tag.coverBytes)
                            }
                            totalDurMs += tag.durationMs
                            copied.add(CopiedTrack(audioFile, rawName, tag))
                        }
                    }
                    tmpZip.delete()
                }

                SniffedKind.AUDIO -> {
                    val rawExt = origName.substringAfterLast('.', "").lowercase()
                    val ext = if (rawExt in AUDIO_EXTENSIONS) rawExt else "mp3"
                    val cleanBase = stripExtension(origName).replace(Regex("""[^a-zA-Zа-яА-Я0-9._\- ]"""), "_").take(70)
                    val dest = File(bookDir, "${String.format("%03d", idx + 1)}_${cleanBase.ifBlank { "part" }}.$ext")
                    val ok = try {
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(dest).use { output ->
                                input.copyTo(output, 32 * 1024)
                            }
                        }
                        dest.exists() && dest.length() > 1024L
                    } catch (_: Exception) {
                        dest.delete()
                        false
                    }
                    if (ok) {
                        val tag = readTagsFromFile(dest, wantCover = savedCoverPath == null)
                        if (savedCoverPath == null && tag.coverBytes != null) {
                            savedCoverPath = saveCoverBytes(ctx, bookId, tag.coverBytes)
                        }
                        totalDurMs += tag.durationMs
                        copied.add(CopiedTrack(dest, origName, tag))
                    }
                }

                SniffedKind.UNKNOWN -> Unit
            }
        }
        onProgress(uris.size, uris.size, "")

        if (copied.isEmpty()) {
            bookDir.deleteRecursively()
            return@withContext null
        }

        val hasTrackNums = copied.count { it.tag.trackNum < 9999 } >= (copied.size / 2).coerceAtLeast(1)
        val sorted = if (hasTrackNums) {
            copied.sortedWith(
                compareBy<CopiedTrack> { it.tag.trackNum }
                    .thenComparator { a, b -> naturalCompare(a.origName, b.origName) }
            )
        } else {
            copied.sortedWith { a, b -> naturalCompare(a.origName, b.origName) }
        }

        val commonAlbum = sorted.map { it.tag.album }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val commonArtist = sorted.map { it.tag.artist }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()

        val inferredTitle = preferredTitle.trim()
            .ifBlank { commonAlbum }
            .ifBlank { zipBaseTitle }
            .ifBlank { extractCommonBookGroupKey(sorted.first().origName) }
            .ifBlank { stripExtension(sorted.first().origName) }
            .ifBlank { "Аудиокнига из Telegram" }

        val chapters = sorted.mapIndexed { idx, item ->
            val rawLabel = item.tag.title.ifBlank { stripExtension(item.origName) }
            val label = if (rawLabel.isNotBlank()) rawLabel else "Часть ${idx + 1}"
            label to "file://${item.file.absolutePath}"
        }

        LocalBook(
            id = bookId,
            title = inferredTitle,
            author = commonArtist,
            dur = if (totalDurMs > 0L) fmtHoursShort(totalDurMs) else "",
            coverPath = savedCoverPath,
            sourceLabel = sourceLabel,
            folderUri = "",
            addedAt = System.currentTimeMillis(),
            chapters = chapters
        )
    }

    /**
     * 1-tap automatic MediaStore scanner for Android 8-15!
     * Finds audio saved from Telegram (Download/Telegram, Music/Telegram, Telegram Audio, Audiobooks, Download)
     * WITHOUT fighting Android 11+ SAF restrictions on the Download folder and WITHOUT duplicating files.
     */
    @Suppress("DEPRECATION")
    suspend fun scanMediaStoreAudio(
        ctx: Context,
        onlyTelegramAndDownloads: Boolean = true
    ): List<LocalBook> = withContext(Dispatchers.IO) {
        data class MediaItemRow(
            val uri: Uri,
            val displayName: String,
            val title: String,
            val album: String,
            val artist: String,
            val durationMs: Long,
            val track: Int,
            val folderPath: String
        )

        val rows = ArrayList<MediaItemRow>()
        val proj = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.RELATIVE_PATH
            )
        } else {
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DATA
            )
        }

        val tgFolderKeywords = listOf("telegram", "download", "audiobook", "аудиокниг", "книг", "book", "shelest")

        try {
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                proj,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val trackIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                }

                while (cursor.moveToNext() && rows.size < 3000) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx) ?: "" else ""
                    val album = if (albumIdx >= 0) cursor.getString(albumIdx) ?: "" else ""
                    val artist = if (artistIdx >= 0) cursor.getString(artistIdx) ?: "" else ""
                    val durMs = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                    val trackRaw = if (trackIdx >= 0) cursor.getInt(trackIdx) else 0
                    val rawPath = if (pathIdx >= 0) cursor.getString(pathIdx) ?: "" else ""

                    val folderPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        rawPath.trimEnd('/')
                    } else {
                        File(rawPath).parent?.substringAfter("/0/")?.trimEnd('/') ?: ""
                    }

                    val lowFolder = folderPath.lowercase()
                    if ("ringtone" in lowFolder || "notification" in lowFolder || "alarm" in lowFolder || "whatsapp" in lowFolder) {
                        continue
                    }

                    val isTgOrDl = tgFolderKeywords.any { it in lowFolder }
                    if (onlyTelegramAndDownloads && !isTgOrDl) continue
                    // Skip tiny UI clips (< 20s) unless it's explicitly a Telegram folder
                    if (durMs in 1L..19_999L && "telegram" !in lowFolder) continue

                    val trackNum = if (trackRaw > 0) (trackRaw % 1000) else 9999
                    val cleanAlbum = if (album.equals("<unknown>", true) || album.equals(folderPath.substringAfterLast('/'), true)) "" else album.trim()
                    val cleanArtist = if (artist.equals("<unknown>", true)) "" else artist.trim()

                    rows.add(
                        MediaItemRow(
                            uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                            displayName = name.ifBlank { "$title.mp3" },
                            title = title.trim(),
                            album = cleanAlbum,
                            artist = cleanArtist,
                            durationMs = durMs,
                            track = trackNum,
                            folderPath = folderPath
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }

        if (rows.isEmpty()) return@withContext emptyList()

        // Group rows into audiobooks:
        // If files live in a specific book subfolder (not generic Download/Telegram/Music root), group by subfolder;
        // if loose in Download/Telegram or Download or Music, group by Album tag or common filename prefix!
        val genericRoots = setOf(
            "", "download", "downloads", "music", "telegram",
            "download/telegram", "downloads/telegram", "music/telegram",
            "telegram/telegram audio", "audiobooks", "podcasts"
        )

        val grouped = LinkedHashMap<String, MutableList<MediaItemRow>>()
        for (r in rows) {
            val lowFolder = r.folderPath.lowercase()
            val groupKey = if (lowFolder !in genericRoots && '/' in r.folderPath) {
                "dir:${r.folderPath}"
            } else {
                val gName = r.album.ifBlank { extractCommonBookGroupKey(r.displayName) }
                "loose:${lowFolder}|${foldSearchText(gName).ifBlank { r.displayName.lowercase() }}"
            }
            grouped.getOrPut(groupKey) { mutableListOf() }.add(r)
        }

        val books = ArrayList<LocalBook>()
        for ((gKey, items) in grouped) {
            val sorted = items.sortedWith(
                compareBy<MediaItemRow> { it.track }
                    .thenComparator { a, b -> naturalCompare(a.displayName, b.displayName) }
            )
            val lead = sorted.first()
            val bookId = "ms_${gKey.hashCode().toUInt().toString(16)}"

            val coverFile = File(ctx.filesDir, "tg_covers/$bookId.jpg")
            val coverPath = if (coverFile.exists() && coverFile.length() > 200) {
                coverFile.absolutePath
            } else {
                val leadTag = readTagsFromUri(ctx, lead.uri, wantCover = true)
                saveCoverBytes(ctx, bookId, leadTag.coverBytes)
            }

            val isSubfolderBook = gKey.startsWith("dir:")
            val bookTitle = when {
                isSubfolderBook -> lead.folderPath.substringAfterLast('/').ifBlank { lead.album }
                lead.album.isNotBlank() -> lead.album
                else -> extractCommonBookGroupKey(lead.displayName).ifBlank { stripExtension(lead.displayName) }
            }.ifBlank { "Аудиокнига" }

            val author = sorted.firstNotNullOfOrNull { it.artist.takeIf { a -> a.isNotBlank() } }.orEmpty()
            val totalDur = sorted.sumOf { it.durationMs.coerceAtLeast(0L) }
            val folderTag = lead.folderPath.substringAfterLast('/').ifBlank { "Память" }
            val srcLabel = if ("telegram" in lead.folderPath.lowercase()) "Telegram · $folderTag" else "Память · $folderTag"

            val chapters = sorted.mapIndexed { idx, row ->
                val lbl = row.title.takeIf { it.isNotBlank() && it.any { ch -> ch.isLetter() } }
                    ?: stripExtension(row.displayName).ifBlank { "Часть ${idx + 1}" }
                lbl to row.uri.toString()
            }

            books.add(
                LocalBook(
                    id = bookId,
                    title = bookTitle,
                    author = author,
                    dur = if (totalDur > 0L) fmtHoursShort(totalDur) else "",
                    coverPath = coverPath,
                    sourceLabel = srcLabel,
                    folderUri = MEDIASTORE_SOURCE_TAG,
                    addedAt = System.currentTimeMillis(),
                    chapters = chapters
                )
            )
        }

        books.sortedBy { it.title.lowercase() }
    }

    /**
     * Scans a persisted SAF folder (e.g., Download/Telegram or Music/Telegram) without duplicating files.
     */
    suspend fun scanSafFolder(
        ctx: Context,
        treeUri: Uri,
        folderLabel: String
    ): List<LocalBook> = withContext(Dispatchers.IO) {
        val collected = ArrayList<SafAudioFile>()

        fun walk(docId: String, relPath: String, depth: Int) {
            if (depth > 3 || collected.size >= 1500) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val proj = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            try {
                ctx.contentResolver.query(childrenUri, proj, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val childId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            val nextRel = if (relPath.isBlank()) name else "$relPath/$name"
                            walk(childId, nextRel, depth + 1)
                        } else if (isAudioFile(name, mime)) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            collected.add(SafAudioFile(docUri, name, relPath))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return@withContext emptyList()
        walk(rootDocId, "", 0)
        if (collected.isEmpty()) return@withContext emptyList()

        val grouped = LinkedHashMap<String, MutableList<Pair<SafAudioFile, AudioTagInfo>>>()
        for (item in collected) {
            if (item.subfolder.isNotBlank()) {
                val key = "dir:${item.subfolder}"
                grouped.getOrPut(key) { mutableListOf() }.add(item to AudioTagInfo())
            } else {
                val tag = readTagsFromUri(ctx, item.uri, wantCover = false)
                val groupName = tag.album.ifBlank { extractCommonBookGroupKey(item.displayName) }
                val key = "root:${foldSearchText(groupName).ifBlank { item.displayName.lowercase() }}"
                grouped.getOrPut(key) { mutableListOf() }.add(item to tag)
            }
        }

        val books = ArrayList<LocalBook>()
        for ((groupKey, items) in grouped) {
            val firstFile = items.first().first
            val bookId = "saf_${(treeUri.toString() + "|" + groupKey).hashCode().toUInt().toString(16)}"

            val sorted = items.sortedWith(
                compareBy<Pair<SafAudioFile, AudioTagInfo>> { it.second.trackNum }
                    .thenComparator { a, b -> naturalCompare(a.first.displayName, b.first.displayName) }
            )

            val leadTag = readTagsFromUri(ctx, sorted.first().first.uri, wantCover = true)
            val coverFile = File(ctx.filesDir, "tg_covers/$bookId.jpg")
            val coverPath = if (coverFile.exists() && coverFile.length() > 200) {
                coverFile.absolutePath
            } else {
                saveCoverBytes(ctx, bookId, leadTag.coverBytes)
            }

            val bookTitle = when {
                firstFile.subfolder.isNotBlank() -> firstFile.subfolder.substringAfterLast('/')
                leadTag.album.isNotBlank() -> leadTag.album
                else -> extractCommonBookGroupKey(sorted.first().first.displayName)
                    .ifBlank { stripExtension(sorted.first().first.displayName) }
            }

            val author = leadTag.artist.ifBlank {
                sorted.firstNotNullOfOrNull { it.second.artist.takeIf { a -> a.isNotBlank() } }.orEmpty()
            }

            val chapters = sorted.mapIndexed { idx, (sf, tag) ->
                val lbl = tag.title.ifBlank { stripExtension(sf.displayName) }.ifBlank { "Часть ${idx + 1}" }
                lbl to sf.uri.toString()
            }

            books.add(
                LocalBook(
                    id = bookId,
                    title = bookTitle,
                    author = author,
                    coverPath = coverPath,
                    sourceLabel = "Папка: $folderLabel",
                    folderUri = treeUri.toString(),
                    addedAt = System.currentTimeMillis(),
                    chapters = chapters
                )
            )
        }

        books.sortedBy { it.title.lowercase() }
    }

    // =========================================================================
    // PUBLIC & PRIVATE TELEGRAM CHANNELS PARSER (t.me/s/<channel>)
    // =========================================================================

    fun parseChannelInput(raw: String): ParsedChannelInput {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) {
            return ParsedChannelInput.Error("Введите @имя_канала или ссылку t.me/...")
        }

        // Private channel post link t.me/c/123456/78
        if (Regex("""(?:t\.me|telegram\.me)/c/\d+""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
            return ParsedChannelInput.Error(
                "Ссылка вида t.me/c/... ведёт на пост в закрытом канале. Вставьте ссылку-приглашение (t.me/+...) или отправляйте аудиофайлы через «Поделиться → Шелест»."
            )
        }

        // Private invite link: t.me/+Hash or t.me/joinchat/Hash
        val invitePlus = Regex("""(?:https?://)?(?:t\.me|telegram\.me)/(\+[a-zA-Z0-9_\-]{6,64})""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)
        if (invitePlus != null) {
            return ParsedChannelInput.PrivateInvite(
                key = invitePlus,
                inviteUrl = "https://t.me/$invitePlus"
            )
        }
        val joinchat = Regex("""(?:https?://)?(?:t\.me|telegram\.me)/joinchat/([a-zA-Z0-9_\-]{6,64})""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)
        if (joinchat != null) {
            return ParsedChannelInput.PrivateInvite(
                key = "+$joinchat",
                inviteUrl = "https://t.me/joinchat/$joinchat"
            )
        }

        // Public channel link or @username
        val fromUrl = Regex("""(?:https?://)?(?:t\.me|telegram\.me)/(?:s/)?([a-zA-Z0-9_]{4,64})""", RegexOption.IGNORE_CASE)
            .find(trimmed)?.groupValues?.get(1)
        val candidate = (fromUrl ?: trimmed.removePrefix("@").substringBefore('/').substringBefore('?')).trim()

        if (candidate.equals("joinchat", ignoreCase = true) || candidate.equals("addstickers", ignoreCase = true)) {
            return ParsedChannelInput.Error("Это не ссылка на канал Telegram")
        }
        return if (Regex("""^[a-zA-Z0-9_]{4,64}$""").matches(candidate)) {
            ParsedChannelInput.Public(candidate.lowercase())
        } else {
            ParsedChannelInput.Error("Неверный формат. Пример: @audiobooks, t.me/audiobooks или t.me/+приглашение")
        }
    }

    fun parseChannelUsername(raw: String): String? =
        when (val p = parseChannelInput(raw)) {
            is ParsedChannelInput.Public -> p.username
            else -> null
        }

    suspend fun fetchChannelFeed(
        channel: TgChannel,
        query: String = "",
        beforePostId: Long = 0L
    ): TgChannelFetchResult = withContext(Dispatchers.IO) {
        if (channel.isPrivate) {
            return@withContext TgChannelFetchResult(
                username = channel.username,
                channelTitle = channel.title.ifBlank { "Приватный канал" },
                posts = emptyList(),
                statusNote = "Приватный канал — откройте его в Telegram и отправьте файлы через «Поделиться → Шелест».",
                webPreviewUnavailable = true
            )
        }

        val cleanUser = channel.username.removePrefix("@").lowercase()
        val params = mutableListOf<String>()
        if (query.isNotBlank()) params.add("q=${URLEncoder.encode(query.trim(), "UTF-8")}")
        if (beforePostId > 0L) params.add("before=$beforePostId")
        val suffix = "/s/$cleanUser" + if (params.isNotEmpty()) "?${params.joinToString("&")}" else ""

        // Reliability chain: 1) t.me -> 2) mirror telegram.me -> 3) retry primary t.me
        val attempts = listOf(
            "https://t.me$suffix",
            "https://telegram.me$suffix",
            "https://t.me$suffix"
        )
        var finalUrl = attempts.first()
        var html: String? = null
        var errNote = ""

        for ((idx, attemptUrl) in attempts.withIndex()) {
            if (idx == 2) delay(500L)
            val attemptRes = try {
                val req = Request.Builder()
                    .url(attemptUrl)
                    .header("User-Agent", TG_DESKTOP_UA)
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                    .build()
                tgHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Triple(resp.request.url.toString(), null, "Telegram вернул код ${resp.code}")
                    } else {
                        val body = resp.body?.string()
                        if (body.isNullOrBlank()) {
                            Triple(resp.request.url.toString(), null, "Пустой ответ от Telegram")
                        } else {
                            Triple(resp.request.url.toString(), body, "")
                        }
                    }
                }
            } catch (_: java.net.SocketTimeoutException) {
                Triple(attemptUrl, null, "Нет ответа от t.me / telegram.me (таймаут) — проверьте сеть или VPN")
            } catch (_: Exception) {
                Triple(attemptUrl, null, "Не удалось подключиться к t.me и зеркалу telegram.me — проверьте интернет или VPN")
            }

            finalUrl = attemptRes.first
            errNote = attemptRes.third
            if (!attemptRes.second.isNullOrBlank()) {
                html = attemptRes.second
                break
            }
        }

        if (html.isNullOrBlank()) {
            return@withContext TgChannelFetchResult(
                username = cleanUser,
                channelTitle = channel.title.ifBlank { "@$cleanUser" },
                posts = emptyList(),
                statusNote = errNote.ifBlank { "Не удалось загрузить канал @$cleanUser" }
            )
        }

        val doc = Jsoup.parse(html, finalUrl)
        val redirectedOffPreview = !finalUrl.contains("/s/", ignoreCase = true)
        val chTitle = cleanDisplayText(
            doc.selectFirst(".tgme_channel_info_header_title")?.text()
                ?: doc.selectFirst(".tgme_page_title")?.text()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?: channel.title.ifBlank { "@$cleanUser" }
        ).ifBlank { "@$cleanUser" }

        val wraps = doc.select(".tgme_widget_message_wrap")
        if (wraps.isEmpty()) {
            val pageExtra = doc.selectFirst(".tgme_page_extra")?.text()?.trim().orEmpty()
            val note = when {
                redirectedOffPreview || doc.selectFirst(".tgme_page_action") != null ->
                    "Канал «$chTitle» не открывает веб-ленту (закрыт предпросмотр, группа или ограничение Telegram). Нажмите «Открыть в Telegram»."
                query.isNotBlank() ->
                    "В канале «$chTitle» по запросу «$query» постов не найдено"
                pageExtra.isNotBlank() ->
                    "Канал «$chTitle» ($pageExtra): посты доступны только внутри Telegram"
                else ->
                    "У канала «$chTitle» нет доступных постов в веб-версии — откройте его в Telegram"
            }
            return@withContext TgChannelFetchResult(
                username = cleanUser,
                channelTitle = chTitle,
                posts = emptyList(),
                statusNote = note,
                webPreviewUnavailable = redirectedOffPreview || query.isBlank()
            )
        }

        val posts = ArrayList<TgPost>()
        var oldestId = Long.MAX_VALUE

        for (wrap in wraps) {
            val msgEl = wrap.selectFirst(".tgme_widget_message") ?: continue
            val dataPost = msgEl.attr("data-post").trim()
            if (dataPost.isBlank() || '/' !in dataPost) continue
            val msgIdStr = dataPost.substringAfterLast('/')
            val msgId = msgIdStr.toLongOrNull() ?: 0L
            if (msgId > 0L && msgId < oldestId) oldestId = msgId

            val textEl = wrap.selectFirst(".tgme_widget_message_text")
            val rawText = textEl?.let { el ->
                val cloned = el.clone()
                cloned.select("br").append("\\n")
                cloned.text().replace("\\n", "\n").trim()
            } ?: ""

            val audioHints = wrap.select(
                ".tgme_widget_message_document_title, .tgme_widget_message_audio_title, .tgme_widget_message_document_extra"
            ).map { it.text().trim() }.filter { it.isNotBlank() }.distinct()

            val directAudio = listOfNotNull(
                wrap.selectFirst("audio[src]")?.absUrl("src"),
                wrap.selectFirst("audio source[src]")?.absUrl("src"),
                wrap.selectFirst("a[href$=.mp3], a[href$=.m4b], a[href$=.m4a], a[href$=.ogg]")?.absUrl("href")
            ).firstOrNull { it.startsWith("http") }.orEmpty()

            val hasHiddenMedia = wrap.selectFirst(".tgme_widget_message_media_not_supported, .tgme_widget_message_document, .tgme_widget_message_audio") != null

            val coverUrl = run {
                val photoStyle = wrap.selectFirst(".tgme_widget_message_photo_wrap, .tgme_widget_message_video_thumb")?.attr("style").orEmpty()
                Regex("""url\(['"]?(https?://[^'")]+)['"]?\)""").find(photoStyle)?.groupValues?.get(1)
                    ?: wrap.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") && "emoji" !in it }
            }

            if (rawText.length < 2 && audioHints.isEmpty() && directAudio.isBlank() && !hasHiddenMedia && coverUrl.isNullOrBlank()) {
                continue
            }

            val dateText = wrap.selectFirst("time")?.text()?.trim()
                ?: wrap.selectFirst(".tgme_widget_message_date")?.text()?.trim()
                ?: ""

            val parsedMeta = extractTgPostMeta(rawText)
            val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
            val metaPrefixRx = Regex(
                """^[^\p{L}\d]*(?:автор(?:ы)?|писатель|читает|читают|чтец(?:ы)?|исполнитель|озвучива\w*|озвучка|озвучил\w*|диктор|время(?:\s+звучания)?|длительность|продолжительность|жанр(?:ы)?|год|цикл|серия)\s*[:\-–—]""",
                RegexOption.IGNORE_CASE
            )
            val titleLine = lines.firstOrNull { line ->
                line.length >= 2 && !line.startsWith("#") && !metaPrefixRx.containsMatchIn(line)
            } ?: lines.firstOrNull { it.length >= 2 && !it.startsWith("#") }
                ?: audioHints.firstOrNull()
                ?: lines.firstOrNull()
                ?: if (hasHiddenMedia) "Аудиофайлы (пост #$msgIdStr)" else "Пост #$msgIdStr"

            val cleanedBodyLines = lines.filterNot { line ->
                line.split(Regex("""\s+""")).all { tok -> tok.startsWith("#") }
            }
            val previewText = cleanedBodyLines.joinToString("\n").take(420)

            posts.add(
                TgPost(
                    channelUsername = cleanUser,
                    channelTitle = chTitle,
                    postId = msgId,
                    postUrl = "https://t.me/$dataPost",
                    tgDeepLink = "tg://resolve?domain=$cleanUser&post=$msgIdStr",
                    title = cleanDisplayText(titleLine).take(120),
                    text = previewText,
                    cover = coverUrl,
                    date = dateText,
                    audioHints = audioHints.take(5),
                    directAudioUrl = directAudio,
                    hasHiddenMedia = hasHiddenMedia,
                    author = parsedMeta.author,
                    reader = parsedMeta.reader,
                    duration = parsedMeta.duration,
                    hashtags = parsedMeta.hashtags
                )
            )
        }

        TgChannelFetchResult(
            username = cleanUser,
            channelTitle = chTitle,
            posts = posts.reversed(),
            statusNote = "",
            webPreviewUnavailable = false,
            oldestPostId = if (oldestId == Long.MAX_VALUE) 0L else oldestId
        )
    }


    private data class TgPostParsedMeta(
        val author: String = "",
        val reader: String = "",
        val duration: String = "",
        val hashtags: List<String> = emptyList()
    )

    private val TG_META_STOP_LABELS =
        """Автор(?:ы)?|Писатель|Читает|Читают|Чтец(?:ы)?|Исполнитель|Исполнители|Озвучивает|Озвучивают|Озвучка|Озвучил(?:а|и)?|Диктор|Начитал(?:а|и)?|Время\s+звучания|Длительность|Продолжительность|Время|Жанр(?:ы)?|Цикл|Серия|Год|Описание|Формат|Размер"""

    private fun extractLabeledField(rawText: String, labelPattern: String): String {
        val lineRx = Regex(
            """(?im)(?:^|\n)[^\n\p{L}\d]{0,6}(?:$labelPattern)\s*[:\-–—]\s*([^\n#]{2,110})"""
        )
        val raw = lineRx.find(rawText)?.groupValues?.get(1)
            ?: Regex(
                """(?i)(?:$labelPattern)\s*:\s*([^\n#]{2,100}?)(?=\s+(?:$TG_META_STOP_LABELS)\s*:|\n|\z)"""
            ).find(rawText)?.groupValues?.get(1)
            ?: return ""
        return cleanDisplayText(raw)
            .replace(Regex("""\s*#.*$"""), "")
            .trim(' ', '.', ',', ';', '-', '–', '—', '|')
            .take(80)
    }

    private fun extractTgPostMeta(rawText: String): TgPostParsedMeta {
        if (rawText.isBlank()) return TgPostParsedMeta()
        val author = extractLabeledField(rawText, """Автор(?:ы)?(?:\s+книги)?|Писатель""")
            .takeIf { it.any { ch -> ch.isLetter() } }.orEmpty()
        val reader = extractLabeledField(
            rawText,
            """Читает|Читают|Чтец(?:ы)?|Исполнитель|Исполнители|Озвучивает|Озвучивают|Озвучка|Озвучил(?:а|и)?|Диктор|Начитал(?:а|и)?"""
        ).takeIf { it.any { ch -> ch.isLetter() } }.orEmpty()
        val duration = extractLabeledField(
            rawText,
            """Время\s+звучания|Длительность|Продолжительность|Общее\s+время|Время"""
        ).ifBlank {
            Regex("""\b\d{1,2}\s*ч\.?\s*\d{1,2}\s*м(?:ин)?\.?\b|\b\d{1,2}:\d{2}:\d{2}\b""")
                .find(rawText)?.value.orEmpty()
        }.take(40)
        val hashtags = Regex("""#([a-zA-Zа-яА-ЯёЁ0-9_]{2,40})""")
            .findAll(rawText)
            .map { "#${it.groupValues[1]}" }
            .distinctBy { it.lowercase() }
            .take(8)
            .toList()
        return TgPostParsedMeta(
            author = author,
            reader = reader,
            duration = duration,
            hashtags = hashtags
        )
    }

    fun openChannelInTelegram(ctx: Context, channel: TgChannel) {
        if (channel.isPrivate && channel.inviteUrl.isNotBlank()) {
            openInTelegram(ctx, channel.inviteUrl, channel.inviteUrl)
        } else {
            val u = channel.username.removePrefix("@")
            openInTelegram(ctx, "tg://resolve?domain=$u", "https://t.me/$u")
        }
    }

    fun openInTelegram(ctx: Context, tgDeepLink: String, webUrl: String) {
        val opened = runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tgDeepLink)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (!opened) {
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun deleteLocalBookFiles(ctx: Context, bookId: String) {
        runCatching { File(ctx.filesDir, "tg_books/$bookId").deleteRecursively() }
        runCatching { File(ctx.filesDir, "tg_covers/$bookId.jpg").delete() }
    }
}
