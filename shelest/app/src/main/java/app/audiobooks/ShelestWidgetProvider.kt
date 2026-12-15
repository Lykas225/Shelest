package app.audiobooks

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class ShelestWidgetProvider : AppWidgetProvider() {
    companion object {
        const val ACTION_PLAY_PAUSE = "app.audiobooks.WIDGET_PLAY_PAUSE"
        const val ACTION_REWIND = "app.audiobooks.WIDGET_REWIND"
        const val ACTION_FORWARD = "app.audiobooks.WIDGET_FORWARD"

        fun requestUpdate(ctx: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, ShelestWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    for (id in ids) {
                        updateWidget(ctx, mgr, id)
                    }
                }
            }
        }

        private fun actionPendingIntent(ctx: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(ctx, ShelestWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                ctx,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun updateWidget(ctx: Context, mgr: AppWidgetManager, widgetId: Int) {
            val st = Store(ctx)
            val livePlayer = PlaybackService.activePlayer
            val isPlaying = livePlayer?.isPlaying ?: st.widgetPlaying

            val latest = st.hist.firstOrNull()
            val title = st.widgetTitle.ifBlank {
                latest?.let { st.resolveDisplayTitle(it.b.url, it.b.title) } ?: "Шелест"
            }
            val subtitle = st.widgetSubtitle.ifBlank {
                latest?.let { e ->
                    val au = e.b.author.ifBlank { st.author(e.b.url) }.ifBlank { e.b.site }
                    "$au · часть ${e.ch + 1}"
                } ?: "Нажмите для выбора книги"
            }

            val views = RemoteViews(ctx.packageName, R.layout.widget_shelest)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_subtitle, subtitle)
            views.setImageViewResource(
                R.id.widget_btn_play,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )

            val openIntent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(PlaybackService.EXTRA_OPEN_PLAYER, true)
            }
            val openPi = PendingIntent.getActivity(
                ctx,
                200,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_logo, openPi)
            views.setOnClickPendingIntent(R.id.widget_text_area, openPi)

            views.setOnClickPendingIntent(R.id.widget_btn_play, actionPendingIntent(ctx, ACTION_PLAY_PAUSE, 201))
            views.setOnClickPendingIntent(R.id.widget_btn_rewind, actionPendingIntent(ctx, ACTION_REWIND, 202))
            views.setOnClickPendingIntent(R.id.widget_btn_forward, actionPendingIntent(ctx, ACTION_FORWARD, 203))

            mgr.updateAppWidget(widgetId, views)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_PLAY_PAUSE && action != ACTION_REWIND && action != ACTION_FORWARD) return

        val player = PlaybackService.activePlayer
        val st = Store(context)
        if (player != null && player.mediaItemCount > 0) {
            when (action) {
                ACTION_PLAY_PAUSE -> {
                    if (player.isPlaying) player.pause() else player.play()
                }
                ACTION_REWIND -> {
                    val deltaMs = st.back.coerceAtLeast(5) * 1000L
                    player.seekTo((player.currentPosition - deltaMs).coerceAtLeast(0L))
                }
                ACTION_FORWARD -> {
                    val deltaMs = st.fwd.coerceAtLeast(5) * 1000L
                    val dur = player.duration
                    val target = player.currentPosition + deltaMs
                    player.seekTo(if (dur > 0L) target.coerceAtMost(dur) else target)
                }
            }
            st.widgetPlaying = player.isPlaying
            requestUpdate(context)
        } else {
            // App/Service not running yet — open MainActivity and auto-resume latest book if Play was tapped
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(PlaybackService.EXTRA_OPEN_PLAYER, true)
                if (action == ACTION_PLAY_PAUSE) {
                    putExtra(PlaybackService.EXTRA_RESUME_LAST, true)
                }
            }
            runCatching { context.startActivity(launch) }
        }
    }
}
