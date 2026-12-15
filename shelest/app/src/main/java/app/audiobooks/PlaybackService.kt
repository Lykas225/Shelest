package app.audiobooks

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import java.io.IOException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private class ImmediateFuture<V>(private val value: V) : ListenableFuture<V> {
    override fun addListener(listener: Runnable, executor: Executor) {
        executor.execute(listener)
    }

    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
    override fun isCancelled(): Boolean = false
    override fun isDone(): Boolean = true
    override fun get(): V = value
    override fun get(timeout: Long, unit: TimeUnit): V = value
}

class PlaybackService : MediaSessionService() {
    companion object {
        const val EXTRA_OPEN_PLAYER = "app.audiobooks.OPEN_PLAYER"
        const val EXTRA_RESUME_LAST = "app.audiobooks.RESUME_LAST"
        const val CMD_REWIND = "app.audiobooks.CMD_REWIND"
        const val CMD_FORWARD = "app.audiobooks.CMD_FORWARD"
        const val CMD_SYNC_CONFIG = "app.audiobooks.CMD_SYNC_CONFIG"

        @Volatile
        var activePlayer: ExoPlayer? = null
            private set
    }

    private var session: MediaSession? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var pausedAtMs: Long = 0L

    private fun buildNotificationButtons(backSec: Int, fwdSec: Int): List<CommandButton> {
        val rewindBtn = CommandButton.Builder()
            .setDisplayName("-${backSec}с")
            .setIconResId(R.drawable.ic_notif_replay)
            .setSessionCommand(SessionCommand(CMD_REWIND, Bundle.EMPTY))
            .build()
        val forwardBtn = CommandButton.Builder()
            .setDisplayName("+${fwdSec}с")
            .setIconResId(R.drawable.ic_notif_forward)
            .setSessionCommand(SessionCommand(CMD_FORWARD, Bundle.EMPTY))
            .build()
        return listOf(rewindBtn, forwardBtn)
    }

    private fun releaseAudioEffects() {
        runCatching { loudnessEnhancer?.release() }
        runCatching { equalizer?.release() }
        loudnessEnhancer = null
        equalizer = null
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    @OptIn(UnstableApi::class)
    private fun applyAudioEffects(player: ExoPlayer) {
        val st = Store(this)
        runCatching { player.skipSilenceEnabled = st.skipSilence }

        val sessionId = player.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return

        if (attachedSessionId != sessionId) {
            releaseAudioEffects()
            attachedSessionId = sessionId
        }

        // Loudness boost (0..15 dB -> 0..1500 millibels)
        if (st.boostDb > 0) {
            runCatching {
                val le = loudnessEnhancer ?: LoudnessEnhancer(sessionId).also { loudnessEnhancer = it }
                le.setTargetGain(st.boostDb * 100)
                le.enabled = true
            }
        } else {
            runCatching { loudnessEnhancer?.enabled = false }
        }

        // Speech Clarity Equalizer preset (cuts low rumble, lifts 1-4 kHz voice band)
        if (st.voiceClarity) {
            runCatching {
                val eq = equalizer ?: Equalizer(0, sessionId).also { equalizer = it }
                val range = eq.bandLevelRange
                val minLvl = range.getOrNull(0)?.toInt() ?: -1500
                val maxLvl = range.getOrNull(1)?.toInt() ?: 1500
                val bands = eq.numberOfBands.toInt()
                for (b in 0 until bands) {
                    val band = b.toShort()
                    val freqHz = eq.getCenterFreq(band) / 1000
                    val gainMb = when {
                        freqHz < 220 -> -250
                        freqHz in 220..700 -> 50
                        freqHz in 701..4200 -> 380
                        else -> -100
                    }.coerceIn(minLvl, maxLvl).toShort()
                    eq.setBandLevel(band, gainMb)
                }
                eq.enabled = true
            }
        } else {
            runCatching { equalizer?.enabled = false }
        }
    }

    private fun syncWidget(player: ExoPlayer) {
        val st = Store(this)
        val meta = player.mediaMetadata
        val title = meta.title?.toString()?.ifBlank { null }
            ?: meta.albumTitle?.toString()?.ifBlank { null }
        val sub = meta.artist?.toString()?.ifBlank { null }
            ?: meta.subtitle?.toString()?.ifBlank { null }
        if (!title.isNullOrBlank()) st.widgetTitle = title
        if (!sub.isNullOrBlank()) st.widgetSubtitle = sub
        st.widgetPlaying = player.isPlaying
        ShelestWidgetProvider.requestUpdate(this)
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val store = Store(this)

        val notifProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(1001)
            .setChannelId("shelest_playback")
            .setChannelName(R.string.notif_channel_name)
            .build()
        notifProvider.setSmallIcon(R.drawable.ic_notif_shelest)
        setMediaNotificationProvider(notifProvider)

        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val resolvingFactory = ResolvingDataSource.Factory(
            dataSourceFactory,
            object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    val scheme = dataSpec.uri.scheme
                    if (scheme == YandexBooksClient.TRACK_SCHEME) {
                        val (bookUuid, trackId) = YandexBooksClient.parseTrackUri(dataSpec.uri.toString())
                        val st = Store(this@PlaybackService)
                        val resolvedUrl = YandexBooksClient.resolveTrackStreamUrlBlocking(
                            bookUuid = bookUuid,
                            trackId = trackId,
                            cookie = st.ybCookie,
                            token = st.ybToken
                        ) ?: throw IOException("Не удалось получить поток Яндекс Книг — проверьте вход или выберите другую озвучку")
                        val hdrs = LinkedHashMap<String, String>()
                        hdrs["Referer"] = "https://books.yandex.ru/"
                        if (st.ybCookie.isNotBlank()) hdrs["Cookie"] = st.ybCookie
                        if (st.ybToken.isNotBlank()) hdrs["Authorization"] = "OAuth ${st.ybToken}"
                        return dataSpec.buildUpon()
                            .setUri(Uri.parse(resolvedUrl))
                            .setHttpRequestHeaders(hdrs)
                            .build()
                    }
                    if (scheme == VkAudiobooksClient.TRACK_SCHEME) {
                        val spec = VkAudiobooksClient.extractTrackSpecFromUri(dataSpec.uri.toString())
                        val st = Store(this@PlaybackService)
                        val resolvedUrl = VkAudiobooksClient.resolveTrackStreamUrlBlocking(
                            trackSpec = spec,
                            vkCookie = st.vkCookie,
                            vkToken = st.vkToken,
                            vkUid = st.vkUid
                        ) ?: throw IOException("Не удалось получить аудиопоток ВК — войдите в ВК или выберите другую озвучку")
                        val hdrs = LinkedHashMap<String, String>()
                        hdrs["Referer"] = "https://m.vk.com/"
                        if (st.vkCookie.isNotBlank()) hdrs["Cookie"] = st.vkCookie
                        return dataSpec.buildUpon()
                            .setUri(Uri.parse(resolvedUrl))
                            .setHttpRequestHeaders(hdrs)
                            .build()
                    }
                    if (scheme == "http" || scheme == "https") {
                        val st = Store(this@PlaybackService)
                        val savedRef = st.currentStreamReferer
                        val hdrs = LinkedHashMap<String, String>(dataSpec.httpRequestHeaders)
                        if (savedRef != NO_REFERER_SENTINEL) {
                            val ref = savedRef.ifBlank { siteOrigin(dataSpec.uri.toString()) }
                            if (ref.isNotBlank()) hdrs.putIfAbsent("Referer", ref)
                        }
                        val savedCookie = st.currentStreamCookie.ifBlank {
                            Net.cookiesForUrl(dataSpec.uri.toString())
                        }
                        if (savedCookie.isNotBlank()) {
                            hdrs.putIfAbsent("Cookie", savedCookie)
                        }
                        if (hdrs.isNotEmpty()) {
                            return dataSpec.buildUpon()
                                .setHttpRequestHeaders(hdrs)
                                .build()
                        }
                    }
                    return dataSpec
                }
            }
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(resolvingFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(attrs, true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(store.back.coerceAtLeast(5) * 1000L)
            .setSeekForwardIncrementMs(store.fwd.coerceAtLeast(5) * 1000L)
            .build()
        activePlayer = player

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyAudioEffects(player)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    applyAudioEffects(player)
                }
                syncWidget(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val now = System.currentTimeMillis()
                if (!isPlaying) {
                    if (player.playbackState == Player.STATE_READY) {
                        pausedAtMs = now
                    }
                } else {
                    applyAudioEffects(player)
                    val pausedDuration = if (pausedAtMs > 0L) now - pausedAtMs else 0L
                    pausedAtMs = 0L
                    // Smart rewind after pause >= 60 seconds
                    val rewindSec = Store(this@PlaybackService).smartRewindSec
                    if (pausedDuration >= 60_000L && rewindSec > 0 && player.currentPosition > 2_000L) {
                        val target = (player.currentPosition - rewindSec * 1000L).coerceAtLeast(0L)
                        player.seekTo(target)
                    }
                }
                syncWidget(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncWidget(player)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                syncWidget(player)
            }
        })
        applyAudioEffects(player)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivityPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(SessionCommand(CMD_REWIND, Bundle.EMPTY))
                    .add(SessionCommand(CMD_FORWARD, Bundle.EMPTY))
                    .add(SessionCommand(CMD_SYNC_CONFIG, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.accept(
                    sessionCommands,
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                )
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                val st = Store(this@PlaybackService)
                when (customCommand.customAction) {
                    CMD_REWIND -> {
                        val deltaMs = st.back.coerceAtLeast(5) * 1000L
                        val target = (session.player.currentPosition - deltaMs).coerceAtLeast(0L)
                        session.player.seekTo(target)
                    }
                    CMD_FORWARD -> {
                        val deltaMs = st.fwd.coerceAtLeast(5) * 1000L
                        val dur = session.player.duration
                        val rawTarget = session.player.currentPosition + deltaMs
                        val target = if (dur > 0L) rawTarget.coerceAtMost(dur) else rawTarget
                        session.player.seekTo(target)
                    }
                    CMD_SYNC_CONFIG -> {
                        session.setCustomLayout(buildNotificationButtons(st.back, st.fwd))
                        (session.player as? ExoPlayer)?.let { applyAudioEffects(it) }
                        ShelestWidgetProvider.requestUpdate(this@PlaybackService)
                    }
                }
                return ImmediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        val mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPi)
            .setCallback(callback)
            .build()
        mediaSession.setCustomLayout(buildNotificationButtons(store.back, store.fwd))
        session = mediaSession
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        releaseAudioEffects()
        activePlayer = null
        Store(this).widgetPlaying = false
        ShelestWidgetProvider.requestUpdate(this)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
