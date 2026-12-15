package app.audiobooks

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Mark(val b: Book, val ch: Int, val pos: Long, val note: String, val t: Long)
data class Entry(val b: Book, val ch: Int = 0, val pos: Long = 0, val t: Long = 0)

data class DayListenStat(
    val dateKey: String,
    val dayLabel: String,
    val listenedMs: Long,
    val isToday: Boolean
)

data class BackupSummary(
    val keysCount: Int,
    val historyCount: Int,
    val favCount: Int,
    val marksCount: Int,
    val channelsCount: Int
)

fun fmtClockMin(minOfDay: Int): String {
    val norm = ((minOfDay % 1440) + 1440) % 1440
    return "%02d:%02d".format(norm / 60, norm % 60)
}

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("shelest", Context.MODE_PRIVATE)

    // 0 = Auto, 1 = Light, 2 = Dark (default to Forest dark theme)
    var mode: Int
        get() = p.getInt("mode", 2)
        set(v) { p.edit().putInt("mode", v).apply() }

    var accent: Int
        get() = p.getInt("accent", 0)
        set(v) { p.edit().putInt("accent", v).apply() }

    var userName: String
        get() = (p.getString("user_name", "Слушатель") ?: "Слушатель").ifBlank { "Слушатель" }
        set(v) { p.edit().putString("user_name", v.trim().ifBlank { "Слушатель" }).apply() }

    var totalListenedMs: Long
        get() = p.getLong("total_ms", 0L)
        set(v) { p.edit().putLong("total_ms", v.coerceAtLeast(0L)).apply() }

    private fun dateKeyFor(cal: Calendar): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)

    private fun weekdayShortRu(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.MONDAY -> "Пн"
        Calendar.TUESDAY -> "Вт"
        Calendar.WEDNESDAY -> "Ср"
        Calendar.THURSDAY -> "Чт"
        Calendar.FRIDAY -> "Пт"
        Calendar.SATURDAY -> "Сб"
        else -> "Вс"
    }

    fun addListenedMs(deltaMs: Long) {
        if (deltaMs <= 0L) return
        val todayKey = "day_ms_${dateKeyFor(Calendar.getInstance())}"
        val prevDay = p.getLong(todayKey, 0L)
        p.edit()
            .putLong("total_ms", (totalListenedMs + deltaMs).coerceAtLeast(0L))
            .putLong(todayKey, (prevDay + deltaMs).coerceAtLeast(0L))
            .apply()
    }

    fun last7DaysStats(): List<DayListenStat> {
        val out = ArrayList<DayListenStat>(7)
        for (offset in 6 downTo 0) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -offset)
            val key = dateKeyFor(cal)
            val ms = p.getLong("day_ms_$key", 0L).coerceAtLeast(0L)
            out.add(
                DayListenStat(
                    dateKey = key,
                    dayLabel = weekdayShortRu(cal.get(Calendar.DAY_OF_WEEK)),
                    listenedMs = ms,
                    isToday = offset == 0
                )
            )
        }
        return out
    }

    var speed: Float
        get() = p.getFloat("speed", 1f)
        set(v) { p.edit().putFloat("speed", v).apply() }

    var off: Set<String>
        get() = p.getStringSet("off", emptySet()) ?: emptySet()
        set(v) { p.edit().putStringSet("off", v).apply() }

    var fav: List<Entry>
        get() = load("fav")
        set(v) = save("fav", v)

    var hist: List<Entry>
        get() = load("hist")
        set(v) = save("hist", v)

    var marks: List<Mark>
        get() = runCatching {
            val a = JSONArray(p.getString("marks", "[]"))
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                val u = o.getString("u")
                val rawT = o.getString("t")
                Mark(
                    Book(
                        title = resolveDisplayTitle(u, rawT),
                        url = u,
                        cover = o.optString("c").ifBlank { bookCover(u).ifBlank { null } },
                        site = o.getString("s"),
                        author = o.optString("au").ifBlank { author(u) },
                        reader = o.optString("rd").ifBlank { reader(u) },
                        series = o.optString("sr").ifBlank { bookSeries(u) },
                        seriesNum = o.optString("sn").ifBlank { bookSeriesNum(u) }
                    ),
                    o.optInt("i"),
                    o.optLong("p"),
                    o.optString("n"),
                    o.optLong("d")
                )
            }
        }.getOrDefault(emptyList())
        set(v) {
            val a = JSONArray()
            v.forEach {
                a.put(
                    JSONObject()
                        .put("t", it.b.title)
                        .put("u", it.b.url)
                        .put("c", it.b.cover ?: "")
                        .put("s", it.b.site)
                        .put("au", it.b.author)
                        .put("rd", it.b.reader)
                        .put("sr", it.b.series)
                        .put("sn", it.b.seriesNum)
                        .put("i", it.ch)
                        .put("p", it.pos)
                        .put("n", it.note)
                        .put("d", it.t)
                )
            }
            p.edit().putString("marks", a.toString()).apply()
        }

    var queries: List<String>
        get() = (p.getString("q", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(v) { p.edit().putString("q", v.joinToString("\n")).apply() }

    var saveQueries: Boolean
        get() = p.getBoolean("save_q", true)
        set(v) { p.edit().putBoolean("save_q", v).apply() }

    fun addQuery(s: String) {
        if (!saveQueries) return
        queries = (listOf(s) + queries.filter { !it.equals(s, ignoreCase = true) }).take(12)
    }

    var back: Int
        get() = p.getInt("back", 15)
        set(v) { p.edit().putInt("back", v).apply() }

    var fwd: Int
        get() = p.getInt("fwd", 30)
        set(v) { p.edit().putInt("fwd", v).apply() }

    var textScale: Float
        get() = p.getFloat("ts", 1f)
        set(v) { p.edit().putFloat("ts", v).apply() }

    var hidden: Set<String>
        get() = p.getStringSet("hid", emptySet()) ?: emptySet()
        set(v) { p.edit().putStringSet("hid", v).apply() }

    var wifiOnly: Boolean
        get() = p.getBoolean("wifi", false)
        set(v) { p.edit().putBoolean("wifi", v).apply() }

    // Уведомления о новых книгах в сериях (см. SeriesWatch.kt)
    var seriesWatch: Boolean
        get() = p.getBoolean("series_watch", true)
        set(v) { p.edit().putBoolean("series_watch", v).apply() }

    fun seriesKnown(key: String): Set<String>? =
        p.getStringSet("sw_known_$key", null)?.toSet()

    fun setSeriesKnown(key: String, known: Set<String>) {
        p.edit().putStringSet("sw_known_$key", HashSet(known)).apply()
    }

    fun seriesLastCheck(key: String): Long = p.getLong("sw_ts_$key", 0L)

    fun setSeriesLastCheck(key: String, t: Long) {
        p.edit().putLong("sw_ts_$key", t).apply()
    }

    var autoNext: Boolean
        get() = p.getBoolean("auto_next", true)
        set(v) { p.edit().putBoolean("auto_next", v).apply() }

    var autoNextBook: Boolean
        get() = p.getBoolean("auto_next_book", true)
        set(v) { p.edit().putBoolean("auto_next_book", v).apply() }

    var boostDb: Int
        get() = p.getInt("boost_db", 0).coerceIn(0, 15)
        set(v) { p.edit().putInt("boost_db", v.coerceIn(0, 15)).apply() }

    var skipSilence: Boolean
        get() = p.getBoolean("skip_silence", false)
        set(v) { p.edit().putBoolean("skip_silence", v).apply() }

    var voiceClarity: Boolean
        get() = p.getBoolean("voice_clarity", false)
        set(v) { p.edit().putBoolean("voice_clarity", v).apply() }

    var smartRewindSec: Int
        get() = p.getInt("smart_rewind_sec", 5).coerceIn(0, 30)
        set(v) { p.edit().putInt("smart_rewind_sec", v.coerceIn(0, 30)).apply() }

    var sleepFadeOut: Boolean
        get() = p.getBoolean("sleep_fade", true)
        set(v) { p.edit().putBoolean("sleep_fade", v).apply() }

    var shakeExtendSleep: Boolean
        get() = p.getBoolean("shake_extend", true)
        set(v) { p.edit().putBoolean("shake_extend", v).apply() }

    var sleepScheduleEnabled: Boolean
        get() = p.getBoolean("sleep_sched_on", false)
        set(v) { p.edit().putBoolean("sleep_sched_on", v).apply() }

    var sleepScheduleStartMin: Int
        get() = p.getInt("sleep_sched_start", 22 * 60 + 30).coerceIn(0, 1439)
        set(v) { p.edit().putInt("sleep_sched_start", ((v % 1440) + 1440) % 1440).apply() }

    var sleepScheduleEndMin: Int
        get() = p.getInt("sleep_sched_end", 6 * 60).coerceIn(0, 1439)
        set(v) { p.edit().putInt("sleep_sched_end", ((v % 1440) + 1440) % 1440).apply() }

    var sleepScheduleDurationMin: Int
        get() = p.getInt("sleep_sched_dur", 30).coerceIn(5, 180)
        set(v) { p.edit().putInt("sleep_sched_dur", v.coerceIn(5, 180)).apply() }

    var sleepScheduleEndChapter: Boolean
        get() = p.getBoolean("sleep_sched_end_ch", false)
        set(v) { p.edit().putBoolean("sleep_sched_end_ch", v).apply() }

    fun isWithinSleepSchedule(cal: Calendar = Calendar.getInstance()): Boolean {
        if (!sleepScheduleEnabled) return false
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = sleepScheduleStartMin
        val end = sleepScheduleEndMin
        return if (start == end) {
            true
        } else if (start < end) {
            nowMin in start until end
        } else {
            nowMin >= start || nowMin < end
        }
    }

    var roadMode: Boolean
        get() = p.getBoolean("road_mode", false)
        set(v) { p.edit().putBoolean("road_mode", v).apply() }

    var widgetTitle: String
        get() = p.getString("w_title", "") ?: ""
        set(v) { p.edit().putString("w_title", v).apply() }

    var widgetSubtitle: String
        get() = p.getString("w_sub", "") ?: ""
        set(v) { p.edit().putString("w_sub", v).apply() }

    var widgetPlaying: Boolean
        get() = p.getBoolean("w_playing", false)
        set(v) { p.edit().putBoolean("w_playing", v).apply() }

    var currentStreamReferer: String
        get() = p.getString("cur_stream_ref", "") ?: ""
        set(v) { p.edit().putString("cur_stream_ref", v.trim()).apply() }

    var currentStreamCookie: String
        get() = p.getString("cur_stream_cookie", "") ?: ""
        set(v) { p.edit().putString("cur_stream_cookie", v.trim()).apply() }

    var autoCheckUpdates: Boolean
        get() = p.getBoolean("ota_auto", true)
        set(v) { p.edit().putBoolean("ota_auto", v).apply() }

    var lastUpdateCheckMs: Long
        get() = p.getLong("ota_last_chk", 0L)
        set(v) { p.edit().putLong("ota_last_chk", v).apply() }

    var skippedUpdateTag: String
        get() = p.getString("ota_skip_tag", "") ?: ""
        set(v) { p.edit().putString("ota_skip_tag", v).apply() }

    // Яндекс Книги (books.yandex.ru / Bookmate) auth state
    var ybCookie: String
        get() = p.getString("yb_cookie", "") ?: ""
        set(v) { p.edit().putString("yb_cookie", v.trim()).apply() }

    var ybToken: String
        get() = p.getString("yb_token", "") ?: ""
        set(v) { p.edit().putString("yb_token", v.trim()).apply() }

    var ybLogin: String
        get() = p.getString("yb_login", "") ?: ""
        set(v) { p.edit().putString("yb_login", v.trim()).apply() }

    var ybHasPlus: Boolean
        get() = p.getBoolean("yb_plus", false)
        set(v) { p.edit().putBoolean("yb_plus", v).apply() }

    fun clearYandexBooksAccount() {
        p.edit()
            .remove("yb_cookie")
            .remove("yb_token")
            .remove("yb_login")
            .remove("yb_plus")
            .apply()
    }

    // ВК Аудиокниги optional auth state
    var vkCookie: String
        get() = p.getString("vk_cookie", "") ?: ""
        set(v) { p.edit().putString("vk_cookie", v.trim()).apply() }

    var vkToken: String
        get() = p.getString("vk_token", "") ?: ""
        set(v) { p.edit().putString("vk_token", v.trim()).apply() }

    var vkLogin: String
        get() = p.getString("vk_login", "") ?: ""
        set(v) { p.edit().putString("vk_login", v.trim()).apply() }

    var vkUid: Long
        get() = p.getLong("vk_uid", 0L)
        set(v) { p.edit().putLong("vk_uid", v).apply() }

    fun clearVkAccount() {
        p.edit()
            .remove("vk_cookie")
            .remove("vk_token")
            .remove("vk_login")
            .remove("vk_uid")
            .apply()
    }

    var onlyFullBooks: Boolean
        get() = p.getBoolean("only_full_books", true)
        set(v) { p.edit().putBoolean("only_full_books", v).apply() }

    fun isFragment(url: String): Boolean = p.getBoolean("frag_$url", false)
    fun setFragment(url: String, frag: Boolean) { p.edit().putBoolean("frag_$url", frag).apply() }

    fun status(url: String): Int = p.getInt("stt_$url", 0)
    fun statusTs(url: String): Long = p.getLong("stt_ts_$url", 0L)
    fun setStatus(url: String, v: Int) {
        p.edit()
            .putInt("stt_$url", v)
            .putLong("stt_ts_$url", System.currentTimeMillis())
            .apply()
    }

    fun cleanTitle(url: String): String = p.getString("ct_$url", "") ?: ""
    fun author(url: String): String = (p.getString("au_$url", "") ?: "").takeIf { isValidPersonName(it) } ?: ""
    fun reader(url: String): String = (p.getString("rd_$url", "") ?: "").takeIf { isValidPersonName(it) } ?: ""
    fun bookDurStr(url: String): String = p.getString("ds_$url", "") ?: ""
    fun bookGenre(url: String): String = p.getString("gn_$url", "") ?: ""
    fun bookSeries(url: String): String = (p.getString("sr_$url", "") ?: "").takeIf { isValidSeriesName(it) } ?: ""
    fun bookSeriesNum(url: String): String = p.getString("srn_$url", "") ?: ""
    fun bookSeriesUrl(url: String): String = p.getString("sru_$url", "") ?: ""
    fun bookCover(url: String): String = p.getString("cv_$url", "") ?: ""
    fun bookDesc(url: String): String = p.getString("desc_$url", "") ?: ""

    fun resolveDisplayTitle(url: String, fallback: String): String {
        val cached = cleanTitle(url)
        if (isHumanReadableTitle(cached)) return cached
        val cleanedFallback = cleanDisplayText(fallback)
        if (isHumanReadableTitle(cleanedFallback)) return cleanedFallback
        return humanizeSlug(url).ifBlank { cleanedFallback.ifBlank { "Аудиокнига" } }
    }

    fun saveBookMeta(url: String, m: Meta) {
        val e = p.edit()
        if (isHumanReadableTitle(m.title)) e.putString("ct_$url", m.title)
        if (isValidPersonName(m.author)) e.putString("au_$url", m.author)
        if (isValidPersonName(m.reader)) e.putString("rd_$url", m.reader)
        if (m.dur.isNotBlank()) e.putString("ds_$url", m.dur)
        if (m.genre.isNotBlank()) e.putString("gn_$url", m.genre)
        if (isValidSeriesName(m.series)) {
            e.putString("sr_$url", m.series)
            if (m.seriesNum.isNotBlank()) e.putString("srn_$url", m.seriesNum)
        }
        if (m.seriesUrl.isNotBlank()) e.putString("sru_$url", m.seriesUrl)
        if (m.cover.isNotBlank()) e.putString("cv_$url", m.cover)
        if (m.desc.isNotBlank()) e.putString("desc_$url", m.desc.take(520))
        e.putBoolean("frag_$url", m.isFragment)
        e.apply()
    }

    fun cacheBookCardHints(b: Book) {
        val e = p.edit()
        if (isHumanReadableTitle(b.title) && cleanTitle(b.url).isBlank()) e.putString("ct_${b.url}", b.title)
        if (isValidPersonName(b.author)) e.putString("au_${b.url}", b.author)
        if (isValidPersonName(b.reader)) e.putString("rd_${b.url}", b.reader)
        if (b.dur.isNotBlank()) e.putString("ds_${b.url}", b.dur)
        if (isValidSeriesName(b.series)) {
            e.putString("sr_${b.url}", b.series)
            if (b.seriesNum.isNotBlank()) e.putString("srn_${b.url}", b.seriesNum)
        }
        if (b.seriesUrl.isNotBlank()) e.putString("sru_${b.url}", b.seriesUrl)
        if (!b.cover.isNullOrBlank()) e.putString("cv_${b.url}", b.cover)
        if (b.isFragment) e.putBoolean("frag_${b.url}", true)
        e.apply()
    }

    fun savedDurMs(url: String): Long = p.getLong("durms_$url", 0L)
    fun setSavedDurMs(url: String, ms: Long) {
        if (ms > 0L) p.edit().putLong("durms_$url", ms).apply()
    }

    fun local(url: String): String? = p.getString("dl_$url", null)?.takeIf { File(it).exists() }
    fun setLocal(url: String, path: String) { p.edit().putString("dl_$url", path).apply() }
    fun dropLocal(url: String) { p.edit().remove("dl_$url").apply() }

    fun hasOfflineBook(bookUrl: String): Boolean =
        bookUrl.startsWith("local://") || p.getBoolean("offbook_$bookUrl", false)
    fun setOfflineBook(bookUrl: String, has: Boolean) { p.edit().putBoolean("offbook_$bookUrl", has).apply() }

    fun offlineChapters(bookUrl: String): List<Pair<String, String>> = runCatching {
        val raw = p.getString("offch_$bookUrl", null) ?: return@runCatching emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val n = o.optString("n")
            val u = o.optString("u")
            if (u.isNotBlank()) n.ifBlank { "Часть ${i + 1}" } to u else null
        }
    }.getOrDefault(emptyList())

    fun saveOfflineChapters(bookUrl: String, chapters: List<Pair<String, String>>) {
        val arr = JSONArray()
        chapters.forEach { (n, u) -> arr.put(JSONObject().put("n", n).put("u", u)) }
        p.edit().putString("offch_$bookUrl", arr.toString()).apply()
    }

    fun dropOfflineChapters(bookUrl: String) {
        p.edit().remove("offch_$bookUrl").apply()
    }

    fun localCover(bookUrl: String): String? =
        p.getString("dlcov_$bookUrl", null)?.takeIf { File(it).exists() }

    fun setLocalCover(bookUrl: String, path: String) {
        p.edit().putString("dlcov_$bookUrl", path).apply()
    }

    fun dropLocalCover(bookUrl: String) {
        localCover(bookUrl)?.let { runCatching { File(it).delete() } }
        p.edit().remove("dlcov_$bookUrl").apply()
    }

    fun clearAllOfflineMeta() {
        val e = p.edit()
        for (k in p.all.keys) {
            if (k.startsWith("dl_") || k.startsWith("offbook_") || k.startsWith("offch_") || k.startsWith("dlcov_")) {
                e.remove(k)
            }
        }
        e.apply()
    }

    // =========================================================================
    // CLOUD SYNC PREFERENCES & CONFLICT-FREE MERGE ENGINE
    // =========================================================================

    var syncProvider: Int
        get() = p.getInt("sync_provider", SyncManager.PROVIDER_NONE)
        set(v) { p.edit().putInt("sync_provider", v).apply() }

    var syncAuto: Boolean
        get() = p.getBoolean("sync_auto", true)
        set(v) { p.edit().putBoolean("sync_auto", v).apply() }

    var syncGithubToken: String
        get() = p.getString("sync_gh_token", "") ?: ""
        set(v) { p.edit().putString("sync_gh_token", v.trim()).apply() }

    var syncGistId: String
        get() = p.getString("sync_gist_id", "") ?: ""
        set(v) { p.edit().putString("sync_gist_id", v.trim()).apply() }

    var syncWebdavUrl: String
        get() = p.getString("sync_wd_url", SyncManager.DEFAULT_WEBDAV_URL) ?: SyncManager.DEFAULT_WEBDAV_URL
        set(v) { p.edit().putString("sync_wd_url", v.trim()).apply() }

    var syncWebdavUser: String
        get() = p.getString("sync_wd_user", "") ?: ""
        set(v) { p.edit().putString("sync_wd_user", v.trim()).apply() }

    var syncWebdavPass: String
        get() = p.getString("sync_wd_pass", "") ?: ""
        set(v) { p.edit().putString("sync_wd_pass", v).apply() }

    var lastSyncMs: Long
        get() = p.getLong("sync_last_ms", 0L)
        set(v) { p.edit().putLong("sync_last_ms", v).apply() }

    fun clearSyncSettings() {
        p.edit()
            .putInt("sync_provider", SyncManager.PROVIDER_NONE)
            .remove("sync_gh_token")
            .remove("sync_gist_id")
            .remove("sync_wd_user")
            .remove("sync_wd_pass")
            .remove("sync_last_ms")
            .apply()
    }

    fun markFavRemoved(url: String) {
        if (url.startsWith("local://")) return
        val map = favRemovedMap().toMutableMap()
        map[url] = System.currentTimeMillis()
        saveFavRemovedMap(map)
    }

    fun clearFavRemoved(url: String) {
        val map = favRemovedMap().toMutableMap()
        if (map.remove(url) != null) saveFavRemovedMap(map)
    }

    private fun favRemovedMap(): Map<String, Long> = runCatching {
        val o = JSONObject(p.getString("sync_fav_del", "{}"))
        val out = LinkedHashMap<String, Long>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            out[k] = o.optLong(k, 0L)
        }
        out
    }.getOrDefault(emptyMap())

    private fun saveFavRemovedMap(map: Map<String, Long>) {
        val trimmed = map.entries.sortedByDescending { it.value }.take(200)
        val o = JSONObject()
        trimmed.forEach { (k, v) -> o.put(k, v) }
        p.edit().putString("sync_fav_del", o.toString()).apply()
    }

    fun buildCloudSyncJson(): String {
        val histArr = JSONArray()
        hist.filter { !it.b.url.startsWith("local://") }.take(100).forEach { e ->
            histArr.put(
                JSONObject()
                    .put("t", e.b.title)
                    .put("u", e.b.url)
                    .put("c", e.b.cover ?: "")
                    .put("s", e.b.site)
                    .put("au", e.b.author)
                    .put("rd", e.b.reader)
                    .put("sr", e.b.series)
                    .put("sn", e.b.seriesNum)
                    .put("i", e.ch)
                    .put("p", e.pos)
                    .put("d", e.t)
                    .put("durms", savedDurMs(e.b.url))
            )
        }

        val favArr = JSONArray()
        fav.filter { !it.b.url.startsWith("local://") }.take(200).forEach { e ->
            favArr.put(
                JSONObject()
                    .put("t", e.b.title)
                    .put("u", e.b.url)
                    .put("c", e.b.cover ?: "")
                    .put("s", e.b.site)
                    .put("au", e.b.author)
                    .put("rd", e.b.reader)
                    .put("sr", e.b.series)
                    .put("sn", e.b.seriesNum)
                    .put("d", if (e.t > 0L) e.t else System.currentTimeMillis())
            )
        }

        val favDelObj = JSONObject()
        favRemovedMap().forEach { (u, ts) -> favDelObj.put(u, ts) }

        val marksArr = JSONArray()
        marks.filter { !it.b.url.startsWith("local://") }.take(200).forEach { m ->
            marksArr.put(
                JSONObject()
                    .put("t", m.b.title)
                    .put("u", m.b.url)
                    .put("c", m.b.cover ?: "")
                    .put("s", m.b.site)
                    .put("au", m.b.author)
                    .put("rd", m.b.reader)
                    .put("sr", m.b.series)
                    .put("sn", m.b.seriesNum)
                    .put("i", m.ch)
                    .put("p", m.pos)
                    .put("n", m.note)
                    .put("d", m.t)
            )
        }

        val statusesObj = JSONObject()
        val allPrefs = p.all
        for ((k, v) in allPrefs) {
            if (k.startsWith("stt_") && !k.startsWith("stt_ts_") && v is Int && v != 0) {
                val url = k.removePrefix("stt_")
                if (!url.startsWith("local://")) {
                    statusesObj.put(url, JSONObject().put("v", v).put("ts", statusTs(url)))
                }
            }
        }

        val dailyObj = JSONObject()
        for ((k, v) in allPrefs) {
            if (k.startsWith("day_ms_") && v is Long && v > 0L) {
                dailyObj.put(k, v)
            }
        }

        val chArr = JSONArray()
        tgChannels.forEach { ch ->
            chArr.put(
                JSONObject()
                    .put("u", ch.username)
                    .put("t", ch.title)
                    .put("at", ch.addedAt)
                    .put("pr", ch.isPrivate)
                    .put("inv", ch.inviteUrl)
            )
        }

        return JSONObject()
            .put("format", "shelest_cloud_sync")
            .put("version", 1)
            .put("updated_at", System.currentTimeMillis())
            .put("device", Build.MODEL ?: "Android")
            .put("total_ms", totalListenedMs)
            .put("daily_ms", dailyObj)
            .put("hist", histArr)
            .put("fav", favArr)
            .put("fav_del", favDelObj)
            .put("marks", marksArr)
            .put("statuses", statusesObj)
            .put("tg_channels", chArr)
            .toString(2)
    }

    /**
     * Merges a remote cloud sync JSON into local Store using latest-timestamp conflict resolution.
     * Returns Triple(updatedPositionsCount, addedFavsCount, addedMarksCount).
     */
    fun mergeCloudSyncJson(rawJson: String): Result<Triple<Int, Int, Int>> = runCatching {
        val root = JSONObject(rawJson)
        if (root.optString("format") != "shelest_cloud_sync") {
            throw IllegalArgumentException("Неверный формат облачного файла синхронизации")
        }

        // 1. Merge listening history / playback positions (newest timestamp wins per book URL!)
        val localHist = hist
        val histByUrl = LinkedHashMap<String, Entry>()
        localHist.forEach { histByUrl[it.b.url] = it }

        var updatedPositions = 0
        val rHist = root.optJSONArray("hist")
        if (rHist != null) {
            for (i in 0 until rHist.length()) {
                val o = rHist.optJSONObject(i) ?: continue
                val u = o.optString("u")
                if (u.isBlank() || u.startsWith("local://")) continue
                val rEntry = Entry(
                    b = Book(
                        title = o.optString("t", "Аудиокнига"),
                        url = u,
                        cover = o.optString("c").ifBlank { null },
                        site = o.optString("s", ""),
                        author = o.optString("au", ""),
                        reader = o.optString("rd", ""),
                        series = o.optString("sr", ""),
                        seriesNum = o.optString("sn", "")
                    ),
                    ch = o.optInt("i", 0),
                    pos = o.optLong("p", 0L),
                    t = o.optLong("d", 0L)
                )
                val rDurMs = o.optLong("durms", 0L)
                if (rDurMs > 0L && savedDurMs(u) <= 0L) setSavedDurMs(u, rDurMs)
                cacheBookCardHints(rEntry.b)

                val existing = histByUrl[u]
                val remoteNewer = when {
                    existing == null -> true
                    rEntry.t > existing.t -> true
                    rEntry.t == existing.t && (rEntry.ch > existing.ch || (rEntry.ch == existing.ch && rEntry.pos > existing.pos)) -> true
                    else -> false
                }
                if (remoteNewer) {
                    if (existing == null || existing.ch != rEntry.ch || kotlin.math.abs(existing.pos - rEntry.pos) >= 3_000L) {
                        updatedPositions++
                    }
                    histByUrl[u] = rEntry
                }
            }
        }
        hist = histByUrl.values.sortedByDescending { it.t }.take(100)

        // 2. Merge favorites with deletion tombstones
        val mergedDel = favRemovedMap().toMutableMap()
        val rDel = root.optJSONObject("fav_del")
        if (rDel != null) {
            val keys = rDel.keys()
            while (keys.hasNext()) {
                val u = keys.next()
                val ts = rDel.optLong(u, 0L)
                val prev = mergedDel[u] ?: 0L
                if (ts > prev) mergedDel[u] = ts
            }
        }
        saveFavRemovedMap(mergedDel)

        val favByUrl = LinkedHashMap<String, Entry>()
        fav.forEach { e ->
            val delTs = mergedDel[e.b.url] ?: 0L
            if (e.b.url.startsWith("local://") || delTs <= e.t) {
                favByUrl[e.b.url] = e
            }
        }
        var addedFavs = 0
        val rFav = root.optJSONArray("fav")
        if (rFav != null) {
            for (i in 0 until rFav.length()) {
                val o = rFav.optJSONObject(i) ?: continue
                val u = o.optString("u")
                if (u.isBlank() || u.startsWith("local://")) continue
                val addedTs = o.optLong("d", 0L)
                val delTs = mergedDel[u] ?: 0L
                if (delTs > addedTs && delTs > 0L) continue
                val rEntry = Entry(
                    b = Book(
                        title = o.optString("t", "Аудиокнига"),
                        url = u,
                        cover = o.optString("c").ifBlank { null },
                        site = o.optString("s", ""),
                        author = o.optString("au", ""),
                        reader = o.optString("rd", ""),
                        series = o.optString("sr", ""),
                        seriesNum = o.optString("sn", "")
                    ),
                    t = addedTs
                )
                cacheBookCardHints(rEntry.b)
                if (u !in favByUrl) {
                    favByUrl[u] = rEntry
                    addedFavs++
                }
            }
        }
        fav = favByUrl.values.toList()

        // 3. Merge bookmarks
        val markMap = LinkedHashMap<String, Mark>()
        marks.forEach { m -> markMap["${m.b.url}|${m.ch}|${m.pos / 1000L}"] = m }
        var addedMarks = 0
        val rMarks = root.optJSONArray("marks")
        if (rMarks != null) {
            for (i in 0 until rMarks.length()) {
                val o = rMarks.optJSONObject(i) ?: continue
                val u = o.optString("u")
                if (u.isBlank() || u.startsWith("local://")) continue
                val rm = Mark(
                    b = Book(
                        title = o.optString("t", "Аудиокнига"),
                        url = u,
                        cover = o.optString("c").ifBlank { null },
                        site = o.optString("s", ""),
                        author = o.optString("au", ""),
                        reader = o.optString("rd", ""),
                        series = o.optString("sr", ""),
                        seriesNum = o.optString("sn", "")
                    ),
                    ch = o.optInt("i", 0),
                    pos = o.optLong("p", 0L),
                    note = o.optString("n", ""),
                    t = o.optLong("d", 0L)
                )
                val key = "${rm.b.url}|${rm.ch}|${rm.pos / 1000L}"
                val prev = markMap[key]
                if (prev == null) {
                    markMap[key] = rm
                    addedMarks++
                } else if (rm.t > prev.t) {
                    markMap[key] = rm.copy(note = rm.note.ifBlank { prev.note })
                }
            }
        }
        marks = markMap.values.sortedByDescending { it.t }.take(200)

        // 4. Merge book statuses & listening stats
        val editor = p.edit()
        val rStatuses = root.optJSONObject("statuses")
        if (rStatuses != null) {
            val keys = rStatuses.keys()
            while (keys.hasNext()) {
                val u = keys.next()
                val stObj = rStatuses.optJSONObject(u) ?: continue
                val rv = stObj.optInt("v", 0)
                val rts = stObj.optLong("ts", 0L)
                if (rts > statusTs(u) || (status(u) == 0 && rv != 0)) {
                    editor.putInt("stt_$u", rv)
                    editor.putLong("stt_ts_$u", rts)
                }
            }
        }
        val rTotal = root.optLong("total_ms", 0L)
        if (rTotal > totalListenedMs) {
            editor.putLong("total_ms", rTotal)
        }
        val rDaily = root.optJSONObject("daily_ms")
        if (rDaily != null) {
            val keys = rDaily.keys()
            while (keys.hasNext()) {
                val dk = keys.next()
                if (!dk.startsWith("day_ms_")) continue
                val rv = rDaily.optLong(dk, 0L)
                val lv = p.getLong(dk, 0L)
                if (rv > lv) editor.putLong(dk, rv)
            }
        }
        editor.apply()

        // 5. Merge Telegram channels (union by username)
        val rCh = root.optJSONArray("tg_channels")
        if (rCh != null) {
            val curCh = tgChannels.toMutableList()
            for (i in 0 until rCh.length()) {
                val o = rCh.optJSONObject(i) ?: continue
                val u = o.optString("u")
                if (u.isNotBlank() && curCh.none { it.username == u }) {
                    curCh.add(
                        TgChannel(
                            username = u,
                            title = o.optString("t", ""),
                            addedAt = o.optLong("at", 0L),
                            isPrivate = o.optBoolean("pr", false),
                            inviteUrl = o.optString("inv", "")
                        )
                    )
                }
            }
            tgChannels = curCh
        }

        Triple(updatedPositions, addedFavs, addedMarks)
    }

    fun touch(b: Book, ch: Int, pos: Long) {
        cacheBookCardHints(b)
        val healed = b.copy(
            title = resolveDisplayTitle(b.url, b.title),
            author = b.author.ifBlank { author(b.url) },
            reader = b.reader.ifBlank { reader(b.url) },
            series = b.series.ifBlank { bookSeries(b.url) },
            seriesNum = b.seriesNum.ifBlank { bookSeriesNum(b.url) }
        )
        hist = (listOf(Entry(healed, ch, pos, System.currentTimeMillis())) + hist.filter { it.b.url != b.url }).take(100)
    }


    // =========================================================================
    // TELEGRAM & LOCAL AUDIOBOOKS STORAGE
    // =========================================================================

    var localBooks: List<LocalBook>
        get() = runCatching {
            val arr = JSONArray(p.getString("tg_local_books", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val chArr = o.optJSONArray("ch") ?: JSONArray()
                val chapters = (0 until chArr.length()).mapNotNull { j ->
                    val co = chArr.optJSONObject(j) ?: return@mapNotNull null
                    val n = co.optString("n")
                    val u = co.optString("u")
                    if (u.isNotBlank()) n to u else null
                }
                LocalBook(
                    id = o.getString("id"),
                    title = o.optString("t", "Аудиокнига"),
                    author = o.optString("au", ""),
                    reader = o.optString("rd", ""),
                    series = o.optString("sr", ""),
                    dur = o.optString("du", ""),
                    coverPath = o.optString("cv", "").ifBlank { null },
                    sourceLabel = o.optString("src", "Telegram"),
                    folderUri = o.optString("fu", ""),
                    addedAt = o.optLong("at", 0L),
                    chapters = chapters
                )
            }
        }.getOrDefault(emptyList())
        set(v) {
            val arr = JSONArray()
            v.forEach { b ->
                val chArr = JSONArray()
                b.chapters.forEach { (n, u) ->
                    chArr.put(JSONObject().put("n", n).put("u", u))
                }
                arr.put(
                    JSONObject()
                        .put("id", b.id)
                        .put("t", b.title)
                        .put("au", b.author)
                        .put("rd", b.reader)
                        .put("sr", b.series)
                        .put("du", b.dur)
                        .put("cv", b.coverPath ?: "")
                        .put("src", b.sourceLabel)
                        .put("fu", b.folderUri)
                        .put("at", b.addedAt)
                        .put("ch", chArr)
                )
            }
            p.edit().putString("tg_local_books", arr.toString()).apply()
        }

    fun localBookByUrl(url: String): LocalBook? {
        if (!url.startsWith("local://")) return null
        val id = url.removePrefix("local://")
        return localBooks.firstOrNull { it.id == id }
    }

    fun upsertLocalBook(book: LocalBook): List<LocalBook> {
        val next = listOf(book) + localBooks.filter { it.id != book.id }
        localBooks = next
        return next
    }

    fun upsertLocalBooksForFolder(folderUri: String, scanned: List<LocalBook>): List<LocalBook> {
        val existingById = localBooks.associateBy { it.id }
        val mergedScanned = scanned.map { nb ->
            val prev = existingById[nb.id]
            if (prev != null) {
                nb.copy(
                    title = prev.title.ifBlank { nb.title },
                    author = prev.author.ifBlank { nb.author },
                    addedAt = prev.addedAt
                )
            } else nb
        }
        val others = localBooks.filter { it.folderUri != folderUri }
        val next = mergedScanned + others
        localBooks = next
        return next
    }

    fun appendChaptersToLocalBook(targetId: String, extra: List<Pair<String, String>>): List<LocalBook> {
        val next = localBooks.map { b ->
            if (b.id != targetId) b
            else {
                val existingUrls = b.chapters.map { it.second }.toSet()
                val added = extra.filter { it.second !in existingUrls }
                b.copy(chapters = b.chapters + added)
            }
        }
        localBooks = next
        return next
    }

    fun renameLocalBook(id: String, newTitle: String, newAuthor: String): List<LocalBook> {
        val next = localBooks.map { b ->
            if (b.id != id) b
            else b.copy(
                title = newTitle.trim().ifBlank { b.title },
                author = newAuthor.trim()
            )
        }
        localBooks = next
        return next
    }

    fun deleteLocalBook(ctx: Context, id: String): List<LocalBook> {
        val url = "local://$id"
        TelegramImporter.deleteLocalBookFiles(ctx, id)
        val next = localBooks.filter { it.id != id }
        localBooks = next
        fav = fav.filter { it.b.url != url }
        hist = hist.filter { it.b.url != url }
        marks = marks.filter { it.b.url != url }
        return next
    }

    var tgFolders: List<Pair<String, String>>
        get() = runCatching {
            val arr = JSONArray(p.getString("tg_folders", "[]"))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("u")
                val n = o.optString("n")
                if (u.isNotBlank()) u to n.ifBlank { "Папка Telegram" } else null
            }
        }.getOrDefault(emptyList())
        set(v) {
            val arr = JSONArray()
            v.forEach { (u, n) -> arr.put(JSONObject().put("u", u).put("n", n)) }
            p.edit().putString("tg_folders", arr.toString()).apply()
        }

    var tgChannels: List<TgChannel>
        get() = runCatching {
            val arr = JSONArray(p.getString("tg_channels", "[]"))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("u")
                if (u.isNotBlank()) {
                    TgChannel(
                        username = u,
                        title = o.optString("t", ""),
                        addedAt = o.optLong("at", 0L),
                        isPrivate = o.optBoolean("pr", false),
                        inviteUrl = o.optString("inv", "")
                    )
                } else null
            }
        }.getOrDefault(emptyList())
        set(v) {
            val arr = JSONArray()
            v.forEach { ch ->
                arr.put(
                    JSONObject()
                        .put("u", ch.username)
                        .put("t", ch.title)
                        .put("at", ch.addedAt)
                        .put("pr", ch.isPrivate)
                        .put("inv", ch.inviteUrl)
                )
            }
            p.edit().putString("tg_channels", arr.toString()).apply()
        }

    // =========================================================================
    // FULL SHAREDPREFERENCES BACKUP (EXPORT & IMPORT)
    // =========================================================================

    fun exportBackupJson(): Pair<String, BackupSummary> {
        val allMap = p.all
        val entries = JSONObject()
        var exportedCount = 0

        for ((k, v) in allMap) {
            // Skip device-specific local download file paths & temporary widget flags
            if (k.startsWith("dl_") || k.startsWith("offbook_") || k.startsWith("offch_") || k.startsWith("dlcov_") || k.startsWith("sync_") || (k.startsWith("yb_") || k.startsWith("vk_")) || k == "w_playing" || k == "ota_last_chk" || k == "cur_stream_ref" || k == "cur_stream_cookie") {
                continue
            }
            val wrapped = when (v) {
                is String -> JSONObject().put("t", "S").put("v", v)
                is Int -> JSONObject().put("t", "I").put("v", v)
                is Long -> JSONObject().put("t", "L").put("v", v)
                is Float -> JSONObject().put("t", "F").put("v", v.toDouble())
                is Boolean -> JSONObject().put("t", "B").put("v", v)
                is Set<*> -> {
                    val arr = JSONArray()
                    v.forEach { item -> if (item is String) arr.put(item) }
                    JSONObject().put("t", "SS").put("v", arr)
                }
                else -> null
            }
            if (wrapped != null) {
                entries.put(k, wrapped)
                exportedCount++
            }
        }

        val root = JSONObject()
            .put("format", "shelest_backup")
            .put("version", 1)
            .put("exported_at", System.currentTimeMillis())
            .put("exported_date", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
            .put("entries", entries)

        val summary = BackupSummary(
            keysCount = exportedCount,
            historyCount = hist.size,
            favCount = fav.size,
            marksCount = marks.size,
            channelsCount = tgChannels.size
        )
        return root.toString(2) to summary
    }

    fun importBackupJson(rawJson: String): Result<BackupSummary> = runCatching {
        val root = JSONObject(rawJson)
        val fmtTag = root.optString("format", "")
        if (fmtTag != "shelest_backup") {
            throw IllegalArgumentException("Файл не является резервной копией Шелеста")
        }
        val entries = root.optJSONObject("entries")
            ?: throw IllegalArgumentException("В резервной копии отсутствуют данные")

        val editor = p.edit()
        // Keep local downloaded file pointers intact on the same device, overwrite all preferences & book states
        val existingKeys = p.all.keys.toList()
        for (ek in existingKeys) {
            if (!ek.startsWith("dl_") && !ek.startsWith("offbook_") && !ek.startsWith("offch_") && !ek.startsWith("dlcov_") && !ek.startsWith("sync_") && !ek.startsWith("yb_") && !ek.startsWith("vk_") && ek != "tg_local_books" && ek != "tg_folders") {
                editor.remove(ek)
            }
        }

        var restoredKeys = 0
        val it = entries.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (k.startsWith("dl_") || k.startsWith("offbook_") || k.startsWith("offch_") || k.startsWith("dlcov_") || k.startsWith("sync_") || (k.startsWith("yb_") || k.startsWith("vk_")) || k == "tg_local_books" || k == "tg_folders") {
                continue
            }
            val obj = entries.optJSONObject(k) ?: continue
            when (obj.optString("t")) {
                "S" -> {
                    editor.putString(k, obj.optString("v", ""))
                    restoredKeys++
                }
                "I" -> {
                    editor.putInt(k, obj.optInt("v", 0))
                    restoredKeys++
                }
                "L" -> {
                    editor.putLong(k, obj.optLong("v", 0L))
                    restoredKeys++
                }
                "F" -> {
                    editor.putFloat(k, obj.optDouble("v", 0.0).toFloat())
                    restoredKeys++
                }
                "B" -> {
                    editor.putBoolean(k, obj.optBoolean("v", false))
                    restoredKeys++
                }
                "SS" -> {
                    val arr = obj.optJSONArray("v")
                    val set = LinkedHashSet<String>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            set.add(arr.optString(i, ""))
                        }
                    }
                    editor.putStringSet(k, set)
                    restoredKeys++
                }
            }
        }
        editor.commit()

        BackupSummary(
            keysCount = restoredKeys,
            historyCount = hist.size,
            favCount = fav.size,
            marksCount = marks.size,
            channelsCount = tgChannels.size
        )
    }

    private fun load(k: String): List<Entry> = runCatching {
        val a = JSONArray(p.getString(k, "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            val u = o.getString("u")
            val rawT = o.getString("t")
            Entry(
                Book(
                    title = resolveDisplayTitle(u, rawT),
                    url = u,
                    cover = o.optString("c").ifBlank { bookCover(u).ifBlank { null } },
                    site = o.getString("s"),
                    author = o.optString("au").ifBlank { author(u) },
                    reader = o.optString("rd").ifBlank { reader(u) },
                    series = o.optString("sr").ifBlank { bookSeries(u) },
                    seriesNum = o.optString("sn").ifBlank { bookSeriesNum(u) }
                ),
                o.optInt("i"),
                o.optLong("p"),
                o.optLong("d")
            )
        }
    }.getOrDefault(emptyList())

    private fun save(k: String, l: List<Entry>) {
        val a = JSONArray()
        l.forEach {
            a.put(
                JSONObject()
                    .put("t", it.b.title)
                    .put("u", it.b.url)
                    .put("c", it.b.cover ?: "")
                    .put("s", it.b.site)
                    .put("au", it.b.author)
                    .put("rd", it.b.reader)
                    .put("sr", it.b.series)
                    .put("sn", it.b.seriesNum)
                    .put("i", it.ch)
                    .put("p", it.pos)
                    .put("d", it.t)
            )
        }
        p.edit().putString(k, a.toString()).apply()
    }
}
