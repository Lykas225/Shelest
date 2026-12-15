package app.audiobooks

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Уведомления о новых книгах в сериях (циклах), которые пользователь слушает или добавил в избранное.
 * Раз в 12 часов в фоне перечитывается список книг серии; новые книги, которых не было при прошлой
 * проверке, показываются уведомлением. Первая проверка серии только запоминает текущий список.
 */
object SeriesWatch {
    private const val PERIODIC = "series_watch_periodic"
    private const val MANUAL = "series_watch_manual"
    const val KEY_MANUAL = "manual"
    const val CHANNEL_ID = "series_new_books"

    fun schedule(ctx: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!enabled) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val net = if (Store(ctx).wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = PeriodicWorkRequestBuilder<SeriesWatchWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(net).build())
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<SeriesWatchWorker>()
            .setInputData(workDataOf(KEY_MANUAL to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(MANUAL, ExistingWorkPolicy.REPLACE, req)
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Новые книги в сериях", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Выход новых книг в сериях из истории и избранного"
                }
            )
        }
    }

    fun post(ctx: Context, id: Int, title: String, text: String) {
        ensureChannel(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = launch?.let {
            PendingIntent.getActivity(ctx, id, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_shelest)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { nm.notify(id, n) }
    }
}

class SeriesWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private data class Watched(val key: String, val name: String, val seriesUrl: String, val rep: Book)

    override suspend fun doWork(): ListenableWorker.Result {
        val ctx = applicationContext
        val st = Store(ctx)
        val manual = inputData.getBoolean(SeriesWatch.KEY_MANUAL, false)
        if (!manual && !st.seriesWatch) return ListenableWorker.Result.success()
        if (!isOnline(ctx)) {
            return if (manual) ListenableWorker.Result.success() else ListenableWorker.Result.retry()
        }

        val targets = collectTargets(st)
        val active = SITES.filter { it.name !in st.off }
        val batch = targets.sortedBy { st.seriesLastCheck(it.key) }.take(if (manual) 12 else 8)

        var checked = 0
        var newTotal = 0
        for (w in batch) {
            if (isStopped) break
            val groups = withTimeoutOrNull(45_000L) {
                loadCycleBooks(w.name, w.seriesUrl, w.rep, active)
            } ?: continue
            st.setSeriesLastCheck(w.key, System.currentTimeMillis())
            // Меньше двух книг — список, скорее всего, прочитан не полностью: ничего не запоминаем.
            if (groups.size < 2) continue
            checked++

            val items = groups.mapNotNull { g ->
                val lead = g.firstOrNull() ?: return@mapNotNull null
                if (lead.isFragment) return@mapNotNull null
                val title = cleanDisplayText(lead.title)
                val key = norm(title)
                if (key.isBlank()) null else key to title
            }
            if (items.size < 2) continue

            val known = st.seriesKnown(w.key)
            if (known != null) {
                val fresh = items.filter { it.first !in known }
                // Сразу много «новых» — скорее всего изменилась разметка сайта, а не вышли книги.
                if (fresh.size in 1..3) {
                    newTotal += fresh.size
                    val titles = fresh.map { it.second }
                    SeriesWatch.post(
                        ctx,
                        id = 6000 + (w.key.hashCode() and 0x3FF),
                        title = "Новая книга в серии «${w.name}»",
                        text = titles.joinToString("\n")
                    )
                }
            }
            st.setSeriesKnown(w.key, (known ?: emptySet()) + items.map { it.first })
        }

        if (manual) {
            SeriesWatch.post(
                ctx,
                id = 7001,
                title = "Проверка серий завершена",
                text = "Проверено серий: $checked из ${targets.size}, новых книг: $newTotal"
            )
        }
        return ListenableWorker.Result.success()
    }

    /** Серии из истории и избранного, самые свежие записи первыми. */
    private fun collectTargets(st: Store): List<Watched> {
        val seen = LinkedHashMap<String, Watched>()
        (st.hist + st.fav).sortedByDescending { it.t }.forEach { e ->
            val b = e.b
            if (b.url.startsWith("local://")) return@forEach
            val name = cleanDisplayText(b.series.ifBlank { st.bookSeries(b.url) })
            val url = b.seriesUrl.ifBlank { st.bookSeriesUrl(b.url) }
            if (!isValidSeriesName(name) && url.isBlank()) return@forEach
            val key = foldSearchText(name).ifBlank { url }
            if (key.isBlank()) return@forEach
            if (!seen.containsKey(key)) seen[key] = Watched(key, name, url, b)
        }
        return seen.values.toList()
    }
}
