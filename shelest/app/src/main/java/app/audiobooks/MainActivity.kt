package app.audiobooks

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var ctrl by mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var resumeTick by mutableStateOf(0)
    private var sharedUris by mutableStateOf<List<Uri>>(emptyList())
    private var sharedText by mutableStateOf("")
    private var shareEventTick by mutableStateOf(0)
    private var openPlayerTick by mutableStateOf(0)
    private var resumeLastTick by mutableStateOf(0)

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false)) {
            intent.removeExtra(PlaybackService.EXTRA_OPEN_PLAYER)
            openPlayerTick++
        }
        if (intent.getBooleanExtra(PlaybackService.EXTRA_RESUME_LAST, false)) {
            intent.removeExtra(PlaybackService.EXTRA_RESUME_LAST)
            resumeLastTick++
        }
        val action = intent.action ?: return
        val isShare = action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
        val isView = action == Intent.ACTION_VIEW
        if (!isShare && !isView) return

        val uris = LinkedHashSet<Uri>()
        if (isShare) {
            if (action == Intent.ACTION_SEND) {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
            } else if (action == Intent.ACTION_SEND_MULTIPLE) {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                list?.forEach { uris.add(it) }
            }
            val clip = intent.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            }
        } else if (isView) {
            // Handle "Open with" from file explorer
            intent.data?.let { uris.add(it) }
            intent.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            }
        }
        val txt = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()

        if (uris.isNotEmpty() || txt.isNotBlank()) {
            sharedUris = uris.toList()
            sharedText = txt
            shareEventTick++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        val st = Store(this)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        SeriesWatch.schedule(this, st.seriesWatch)
        val future = MediaController.Builder(
            this,
            SessionToken(this, ComponentName(this, PlaybackService::class.java))
        ).buildAsync()
        controllerFuture = future
        future.addListener(
            { runCatching { ctrl = future.get() } },
            ContextCompat.getMainExecutor(this)
        )

        setContent {
            var mode by remember { mutableStateOf(st.mode) }
            var acc by remember { mutableStateOf(st.accent.coerceIn(0, ACCENTS.size - 1)) }
            var ts by remember { mutableStateOf(st.textScale) }
            val dark = mode == 2 || (mode == 0 && isSystemInDarkTheme())
            val skin = remember(dark, acc) { buildSkin(dark, ACCENTS[acc]) }

            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (dark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }

            CompositionLocalProvider(LocalShelestSkin provides skin) {
                MaterialTheme(colorScheme = scheme(dark, ACCENTS[acc])) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, density.fontScale * ts)
                    ) {
                        ShelestRoot(
                            c = ctrl,
                            st = st,
                            resumeTick = resumeTick,
                            openPlayerTick = openPlayerTick,
                            resumeLastTick = resumeLastTick,
                            sharedUris = sharedUris,
                            sharedText = sharedText,
                            shareEventTick = shareEventTick,
                            onShareConsumed = {
                                sharedUris = emptyList()
                                sharedText = ""
                            },
                            mode = mode,
                            acc = acc,
                            ts = ts,
                            onTs = { ts = it; st.textScale = it },
                            onTheme = { m, a ->
                                mode = m
                                acc = a
                                st.mode = m
                                st.accent = a
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ShelestRoot(
    c: MediaController?,
    st: Store,
    resumeTick: Int,
    openPlayerTick: Int,
    resumeLastTick: Int,
    sharedUris: List<Uri>,
    sharedText: String,
    shareEventTick: Int,
    onShareConsumed: () -> Unit,
    mode: Int,
    acc: Int,
    ts: Float,
    onTs: (Float) -> Unit,
    onTheme: (Int, Int) -> Unit
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val scope = rememberCoroutineScope()

    // Bottom tabs: 0=Главная, 1=Поиск, 2=Плеер, 3=Библиотека, 4=Меню
    var tab by remember { mutableStateOf(0) }
    var historyOpen by remember { mutableStateOf(false) }
    var telegramOpen by remember { mutableStateOf(false) }
    var telegramInitialTab by remember { mutableStateOf(0) }
    var yandexBooksOpen by remember { mutableStateOf(false) }
    var vkOpen by remember { mutableStateOf(false) }

    // Яндекс Книги state
    var ybCookie by remember { mutableStateOf(st.ybCookie) }
    var ybToken by remember { mutableStateOf(st.ybToken) }
    var ybLogin by remember { mutableStateOf(st.ybLogin) }
    var ybHasPlus by remember { mutableStateOf(st.ybHasPlus) }
    var showYbAuth by remember { mutableStateOf(false) }
    var ybAuthChecking by remember { mutableStateOf(false) }
    var ybAuthError by remember { mutableStateOf("") }
    var ybSearchQ by remember { mutableStateOf("") }
    var ybResults by remember { mutableStateOf<List<Book>>(emptyList()) }
    var ybShelfBooks by remember { mutableStateOf<List<Book>>(emptyList()) }
    var ybBusy by remember { mutableStateOf(false) }
    var ybMsg by remember { mutableStateOf("") }

    // ВК Аудиокниги state (works both without login and with optional VK login)
    var vkCookie by remember { mutableStateOf(st.vkCookie) }
    var vkToken by remember { mutableStateOf(st.vkToken) }
    var vkLogin by remember { mutableStateOf(st.vkLogin) }
    var vkUid by remember { mutableStateOf(st.vkUid) }
    var showVkAuth by remember { mutableStateOf(false) }
    var vkAuthChecking by remember { mutableStateOf(false) }
    var vkAuthError by remember { mutableStateOf("") }
    var vkSearchQ by remember { mutableStateOf("") }
    var vkResults by remember { mutableStateOf<List<Book>>(emptyList()) }
    var vkMyBooks by remember { mutableStateOf<List<Book>>(emptyList()) }
    var vkBusy by remember { mutableStateOf(false) }
    var vkMsg by remember { mutableStateOf("") }
    var libraryInitialCat by remember { mutableStateOf(0) }
    var menuInitialSection by remember { mutableStateOf(0) }

    // Telegram & Local Books state
    var localBooks by remember { mutableStateOf(st.localBooks) }
    var tgFolders by remember { mutableStateOf(st.tgFolders) }
    var tgChannels by remember { mutableStateOf(st.tgChannels) }
    var tgPosts by remember { mutableStateOf<List<TgPost>>(emptyList()) }
    var tgBusy by remember { mutableStateOf(false) }
    var tgMsg by remember { mutableStateOf("") }
    var tgChannelFilter by remember { mutableStateOf("") }
    var tgSearchQuery by remember { mutableStateOf("") }
    val tgChannelNotes = remember { mutableStateMapOf<String, String>() }
    var tgOldestPostId by remember { mutableStateOf(0L) }
    var scanOnlyTgDownloads by remember { mutableStateOf(true) }

    // Share / File Import Dialog state
    var showTgImport by remember { mutableStateOf(false) }
    var tgImporting by remember { mutableStateOf(false) }
    var tgCopiedCount by remember { mutableStateOf(0) }
    var tgTotalCount by remember { mutableStateOf(0) }
    var tgCurrentFile by remember { mutableStateOf("") }
    var tgImportedBook by remember { mutableStateOf<LocalBook?>(null) }
    var tgImportError by remember { mutableStateOf("") }

    // Unified Search State
    var q by remember { mutableStateOf("") }
    var showAddLinkDialog by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(SearchMode.ALL) }
    var genreFilter by remember { mutableStateOf(GenreFilter()) }
    var showSearchResults by remember { mutableStateOf(false) }
    var isFeedView by remember { mutableStateOf(false) }
    var searchHeader by remember { mutableStateOf("Результаты поиска") }
    val res = remember { mutableStateListOf<Book>() }
    var done by remember { mutableStateOf(0) }
    var activeSearchCount by remember { mutableStateOf(SITES.size) }
    var filteredOutCount by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val failedSources = remember { mutableStateListOf<Pair<String, String>>() }
    var lastSearchTerm by remember { mutableStateOf("") }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var sel by remember { mutableStateOf<Book?>(null) }
    var alts by remember { mutableStateOf<List<Book>>(emptyList()) }
    var selCh by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selAudioSourceUrl by remember { mutableStateOf("") }
    var selStreamReferer by remember { mutableStateOf("") }
    var selStreamCookie by remember { mutableStateOf("") }
    var playerError by remember { mutableStateOf("") }
    var failedSourceUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var consecutivePlayerErrors by remember { mutableStateOf(0) }
    var autoSwitchOnErrorTick by remember { mutableStateOf(0) }
    var selInfo by remember { mutableStateOf(Meta()) }
    var selIsFragment by remember { mutableStateOf(false) }
    var selLoadingAudio by remember { mutableStateOf(false) }
    var searchingAlts by remember { mutableStateOf(false) }
    var altSearchJob by remember { mutableStateOf<Job?>(null) }
    var cycleBooks by remember { mutableStateOf<List<List<Book>>>(emptyList()) }
    var cycleSeriesLoaded by remember { mutableStateOf("") }
    var loadingCycle by remember { mutableStateOf(false) }
    var cycleJob by remember { mutableStateOf<Job?>(null) }
    var openJob by remember { mutableStateOf<Job?>(null) }

    var cur by remember { mutableStateOf<Book?>(null) }
    var curCh by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var curInfo by remember { mutableStateOf(Meta()) }
    var curIndex by remember { mutableStateOf(0) }

    var msg by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var pos by remember { mutableStateOf(0L) }
    var dur by remember { mutableStateOf(0L) }
    var full by remember { mutableStateOf(false) }

    var userName by remember { mutableStateOf(st.userName) }
    var totalListenedMs by remember { mutableStateOf(st.totalListenedMs) }

    var speed by remember { mutableStateOf(st.speed) }
    var boostDb by remember { mutableStateOf(st.boostDb) }
    var skipSilence by remember { mutableStateOf(st.skipSilence) }
    var voiceClarity by remember { mutableStateOf(st.voiceClarity) }
    var smartRewindSec by remember { mutableStateOf(st.smartRewindSec) }
    var autoNextBook by remember { mutableStateOf(st.autoNextBook) }
    var seriesWatch by remember { mutableStateOf(st.seriesWatch) }
    var selAudioNote by remember { mutableStateOf("") }
    var sleepFadeOut by remember { mutableStateOf(st.sleepFadeOut) }
    var shakeExtendSleep by remember { mutableStateOf(st.shakeExtendSleep) }
    var roadMode by remember { mutableStateOf(st.roadMode) }
    var sleep by remember { mutableStateOf(0) }
    var sleepRemainingSec by remember { mutableStateOf(0) }
    var sleepEndChapter by remember { mutableStateOf(false) }
    var sleepJob by remember { mutableStateOf<Job?>(null) }
    var bookEndedTick by remember { mutableStateOf(0) }

    // Sleep Schedule State
    var sleepScheduleEnabled by remember { mutableStateOf(st.sleepScheduleEnabled) }
    var sleepScheduleStartMin by remember { mutableStateOf(st.sleepScheduleStartMin) }
    var sleepScheduleEndMin by remember { mutableStateOf(st.sleepScheduleEndMin) }
    var sleepScheduleDurationMin by remember { mutableStateOf(st.sleepScheduleDurationMin) }
    var sleepScheduleEndChapter by remember { mutableStateOf(st.sleepScheduleEndChapter) }
    var sleepManuallyCancelled by remember { mutableStateOf(false) }

    // Cast / DLNA State
    var activeCastDevice by remember { mutableStateOf<CastDevice?>(null) }
    var castDevices by remember { mutableStateOf<List<CastDevice>>(emptyList()) }
    var castScanning by remember { mutableStateOf(false) }
    var castStatusMsg by remember { mutableStateOf("") }
    var castPlaying by remember { mutableStateOf(false) }

    // Backup & Cloud Sync State
    var backupMsg by remember { mutableStateOf("") }
    var syncProvider by remember { mutableStateOf(st.syncProvider) }
    var syncAuto by remember { mutableStateOf(st.syncAuto) }
    var syncBusy by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf("") }
    var lastSyncMs by remember { mutableStateOf(st.lastSyncMs) }
    var showSyncDialog by remember { mutableStateOf(false) }
    var syncDialogError by remember { mutableStateOf("") }
    var syncDebounceJob by remember { mutableStateOf<Job?>(null) }

    var favs by remember { mutableStateOf(st.fav) }
    var hist by remember { mutableStateOf(st.hist) }
    var off by remember { mutableStateOf(st.off) }
    val stat = remember { mutableStateMapOf<String, String>() }
    var checkingSources by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf(st.marks) }
    var dlg by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var queries by remember { mutableStateOf(st.queries) }

    var upd by remember { mutableStateOf("") }
    var otaChecking by remember { mutableStateOf(false) }
    var autoCheckUpdates by remember { mutableStateOf(st.autoCheckUpdates) }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var bannerDismissed by remember { mutableStateOf(false) }
    var showOtaDialog by remember { mutableStateOf(false) }
    var otaPhase by remember { mutableStateOf(OtaPhase.AVAILABLE) }
    var otaDownloadedBytes by remember { mutableStateOf(0L) }
    var otaTotalBytes by remember { mutableStateOf(0L) }
    var otaApkFile by remember { mutableStateOf<File?>(null) }
    var otaError by remember { mutableStateOf("") }
    var otaDownloadJob by remember { mutableStateOf<Job?>(null) }
    var dlMsg by remember { mutableStateOf("") }
    var dling by remember { mutableStateOf(false) }
    var stv by remember { mutableStateOf(0) }
    var hid by remember { mutableStateOf(st.hidden) }
    var back by remember { mutableStateOf(st.back) }
    var fwd by remember { mutableStateOf(st.fwd) }
    var wifiOnly by remember { mutableStateOf(st.wifiOnly) }
    var autoNext by remember { mutableStateOf(st.autoNext) }
    var onlyFullBooks by remember { mutableStateOf(st.onlyFullBooks) }
    var saveQueries by remember { mutableStateOf(st.saveQueries) }

    val popular = remember { mutableStateListOf<Book>() }
    var popularLoading by remember { mutableStateOf(true) }

    val favUrls = remember(favs) { favs.map { it.b.url }.toSet() }
    val names = remember(hist, favs, stv) {
        (hist.map { it.b } + favs.map { it.b })
            .distinctBy { it.url }
            .flatMap { listOf(it.author.ifBlank { st.author(it.url) }, it.reader.ifBlank { st.reader(it.url) }, it.series.ifBlank { st.bookSeries(it.url) }) }
            .filter { it.isNotBlank() }
    }
    val pool = remember(queries, names, hist, favs) {
        (queries + GENRES + hist.map { st.resolveDisplayTitle(it.b.url, it.b.title) } + favs.map { st.resolveDisplayTitle(it.b.url, it.b.title) } + names).distinct()
    }
    val recs = remember(names, hid) {
        names.filter { it !in hid }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(8)
    }
    val weeklyStats = remember(totalListenedMs, stv) { st.last7DaysStats() }
    val dlSize = remember(dlMsg, stv) {
        File(ctx.filesDir, "dl").walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    LaunchedEffect(Unit) {
        popularLoading = true
        val preferred = listOf("Akniga", "Книга в ухе", "AudioKniga.one", "Слушкин Ру", "КнигоРай", "Baza книг (зеркало)")
        val srcs = preferred.mapNotNull { n -> SITES.find { it.name.equals(n, ignoreCase = true) } }
        val loaded = srcs.map { s ->
            async { withTimeoutOrNull(12000L) { loadNews(s) } ?: emptyList() }
        }.awaitAll()
        loaded.forEach { list ->
            list.forEach { st.cacheBookCardHints(it) }
            popular.addAll(list)
        }
        popularLoading = false
    }

    val ver = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "4.0"
    }
    val verCode = remember {
        runCatching { PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0)) }.getOrDefault(0L)
    }

    fun applySyncedStoreToUi() {
        favs = st.fav
        hist = st.hist
        marks = st.marks
        totalListenedMs = st.totalListenedMs
        tgChannels = st.tgChannels
        lastSyncMs = st.lastSyncMs
        stv++
    }

    fun runCloudSync(pullOnly: Boolean = false, silent: Boolean = false) {
        if (syncBusy || !SyncManager.isConfigured(st)) return
        syncBusy = true
        if (!silent) syncMsg = "Синхронизируем с облаком…"
        scope.launch {
            val resSync = SyncManager.syncNow(ctx, st, pullOnly = pullOnly)
            syncBusy = false
            if (resSync.ok) {
                applySyncedStoreToUi()
                syncMsg = resSync.message
                syncDialogError = ""
            } else if (!silent) {
                syncMsg = resSync.message
                syncDialogError = resSync.message
            }
        }
    }

    fun scheduleAutoSync() {
        if (!syncAuto || !SyncManager.isConfigured(st)) return
        syncDebounceJob?.cancel()
        syncDebounceJob = scope.launch {
            delay(4000L)
            if (isOnline(ctx)) {
                runCloudSync(pullOnly = false, silent = true)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (st.syncAuto && SyncManager.isConfigured(st) && isOnline(ctx)) {
            delay(1500L)
            runCloudSync(pullOnly = false, silent = true)
        }
    }

    DisposableEffect(c, sleepEndChapter, autoNext) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (!isPlaying) {
                    cur?.let {
                        st.touch(it, c?.currentMediaItemIndex ?: 0, c?.currentPosition ?: 0L)
                        hist = st.hist
                        scheduleAutoSync()
                    }
                }
            }

            override fun onMediaMetadataChanged(m: MediaMetadata) {
                title = m.subtitle?.toString()?.takeIf { it.isNotBlank() }
                    ?: curCh.getOrNull(c?.currentMediaItemIndex ?: 0)?.first
                    ?: m.title?.toString().orEmpty()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                curIndex = c?.currentMediaItemIndex ?: 0
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    if (sleepEndChapter) {
                        c?.pause()
                        sleepEndChapter = false
                    } else if (!autoNext) {
                        c?.pause()
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    consecutivePlayerErrors = 0
                    playerError = ""
                    if (msg.contains("Не удалось загрузить часть") || msg.contains("Ошибка") || msg.contains("аудиопоток")) {
                        msg = ""
                    }
                    val p = c
                    if (p != null && p.isCurrentMediaItemLive) {
                        if (p.hasNextMediaItem()) {
                            msg = "Обнаружен сторонний радиопоток — пропущен"
                            p.seekToNextMediaItem()
                            p.prepare()
                            p.play()
                        } else {
                            p.pause()
                            val radioErr = "Источник отдал радиопоток вместо книги — выберите другую озвучку"
                            msg = radioErr
                            playerError = radioErr
                        }
                    }
                } else if (state == Player.STATE_ENDED) {
                    cur?.let {
                        st.setStatus(it.url, 1)
                        stv++
                    }
                    bookEndedTick++
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val p = c ?: return
                consecutivePlayerErrors++
                val causeMsg = runCatching {
                    val cause = error.cause
                    val httpCode = cause?.javaClass?.fields?.firstOrNull { it.name == "responseCode" }?.get(cause) as? Int
                    when {
                        httpCode != null -> "HTTP $httpCode"
                        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "HTTP ошибка"
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "нет связи с сервером"
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "таймаут сервера"
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "неподдерживаемый формат"
                        else -> error.errorCodeName
                    }
                }.getOrDefault(error.errorCodeName)

                if (consecutivePlayerErrors < 2 && p.hasNextMediaItem()) {
                    msg = "Часть не загрузилась ($causeMsg) — пробуем следующую…"
                    p.seekToNextMediaItem()
                    p.prepare()
                    p.play()
                } else {
                    p.pause()
                    val errText = "Источник не отдал аудиопоток ($causeMsg) — выберите другую озвучку ниже"
                    msg = errText
                    playerError = errText
                    val badUrl = selAudioSourceUrl.ifBlank { cur?.url.orEmpty() }
                    if (badUrl.isNotBlank()) failedSourceUrls = failedSourceUrls + badUrl
                    autoSwitchOnErrorTick++
                }
            }
        }
        c?.addListener(l)
        onDispose { c?.removeListener(l) }
    }

    LaunchedEffect(c, openPlayerTick) {
        val p = c
        if (p != null) {
            playing = p.isPlaying
            if (p.mediaItemCount > 0 && cur == null) {
                val restored = hist.firstOrNull()?.b
                if (restored != null) {
                    cur = restored
                    curIndex = p.currentMediaItemIndex.coerceAtLeast(0)
                    curCh = (0 until p.mediaItemCount).map { idx ->
                        val item = p.getMediaItemAt(idx)
                        val lbl = item.mediaMetadata.subtitle?.toString()?.ifBlank { null }
                            ?: "Часть ${idx + 1}"
                        lbl to (item.localConfiguration?.uri?.toString() ?: "")
                    }
                    title = curCh.getOrNull(curIndex)?.first ?: ""
                }
            }
            if (openPlayerTick > 0 && cur != null) {
                full = true
            }
        }
    }

    LaunchedEffect(c) {
        c?.setPlaybackSpeed(st.speed)
        var ticks = 0
        while (true) {
            pos = c?.currentPosition ?: 0L
            dur = c?.duration?.coerceAtLeast(0L) ?: 0L
            curIndex = c?.currentMediaItemIndex ?: curIndex
            if (dur > 0L) cur?.let { st.setSavedDurMs(it.url, dur) }
            if (playing) {
                ticks++
                if (ticks % 10 == 0) {
                    st.addListenedMs(5000L)
                    totalListenedMs = st.totalListenedMs
                    cur?.let {
                        st.touch(it, c?.currentMediaItemIndex ?: 0, pos)
                        hist = st.hist
                    }
                    if (ticks % 180 == 0) {
                        scheduleAutoSync()
                    }
                }
            }
            delay(500)
        }
    }

    BackHandler(full) { full = false }
    BackHandler(sel != null && !full) { sel = null }
    BackHandler(historyOpen && sel == null && !full) { historyOpen = false }
    BackHandler(telegramOpen && sel == null && !historyOpen && !full) { telegramOpen = false }
    BackHandler(yandexBooksOpen && sel == null && !historyOpen && !telegramOpen && !full) { yandexBooksOpen = false }
    BackHandler(vkOpen && sel == null && !historyOpen && !telegramOpen && !yandexBooksOpen && !full) { vkOpen = false }
    BackHandler(tab == 1 && showSearchResults && sel == null && !historyOpen && !full) {
        searchJob?.cancel()
        busy = false
        showSearchResults = false
    }

    fun playChapters(
        book: Book,
        chapters: List<Pair<String, String>>,
        bookMeta: Meta,
        index: Int,
        at: Long = 0L,
        sourceUrlForReferer: String = "",
        streamReferer: String = "",
        streamCookie: String = ""
    ) {
        consecutivePlayerErrors = 0
        playerError = ""
        val effSourceUrl = sourceUrlForReferer.ifBlank { book.url }
        st.currentStreamReferer = when {
            streamReferer.isNotBlank() -> streamReferer
            effSourceUrl.startsWith("http") -> effSourceUrl
            else -> ""
        }
        st.currentStreamCookie = streamCookie.ifBlank {
            if (effSourceUrl.startsWith("http")) Net.cookiesForUrl(effSourceUrl) else ""
        }
        val p = c ?: return
        if (chapters.isEmpty()) return
        val healedTitle = st.resolveDisplayTitle(book.url, bookMeta.title.ifBlank { book.title })
        val healedBook = book.copy(
            title = healedTitle,
            author = bookMeta.author.ifBlank { book.author },
            reader = bookMeta.reader.ifBlank { book.reader },
            series = bookMeta.series.ifBlank { book.series },
            seriesNum = bookMeta.seriesNum.ifBlank { book.seriesNum }
        )
        cur = healedBook
        curCh = chapters
        curInfo = bookMeta
        curIndex = index.coerceIn(0, chapters.size - 1)
        val artistText = healedBook.author.ifBlank { healedBook.site }
        val artworkUri = healedBook.cover?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }

        p.setMediaItems(
            chapters.map { (chName, url) ->
                val uri = when {
                    url.startsWith("content://") || url.startsWith("file://") -> url
                    else -> st.local(url)?.let { "file://$it" } ?: url
                }
                MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(healedTitle)
                            .setDisplayTitle(healedTitle)
                            .setArtist(listOfNotNull(artistText.ifBlank { null }, chName.ifBlank { null }).joinToString(" · "))
                            .setSubtitle(chName)
                            .setAlbumTitle(healedTitle)
                            .setArtworkUri(artworkUri)
                            .build()
                    )
                    .build()
            },
            curIndex,
            at
        )
        p.setPlaybackSpeed(speed)
        p.prepare()
        p.play()
        st.touch(healedBook, curIndex, at)
        hist = st.hist
    }

    fun search(
        queryOverride: String? = null,
        modeOverride: SearchMode? = null,
        headerTitle: String = "Результаты поиска"
    ) {
        val term = (queryOverride ?: q).trim()
        if (term.isBlank()) return
        val effectiveMode = modeOverride ?: searchMode
        q = term
        searchMode = effectiveMode
        searchJob?.cancel()
        res.clear()
        done = 0
        filteredOutCount = 0
        busy = true
        sel = null
        historyOpen = false
        telegramOpen = false
        yandexBooksOpen = false
                        vkOpen = false
        isFeedView = false
        showSearchResults = true
        searchHeader = headerTitle
        msg = ""
        tab = 1
        failedSources.clear()
        lastSearchTerm = term
        st.addQuery(term)
        queries = st.queries
        val active = SITES.filter { it.name !in off }.sortedByDescending { it.priority }
        activeSearchCount = active.size
        searchJob = scope.launch {
            active.map { s ->
                async {
                    val outcome = withTimeoutOrNull(14000L) { searchSite(s, term, effectiveMode) }
                        ?: SiteSearchOutcome(emptyList(), 0, error = "не ответил за 14 с")
                    outcome.error?.let { failedSources.add(s.name to it) }
                    outcome.relevant.forEach { st.cacheBookCardHints(it) }
                    res.addAll(outcome.relevant)
                    filteredOutCount += outcome.filteredOut
                    done++
                }
            }.awaitAll()
            busy = false
            if (res.isEmpty()) {
                msg = when {
                    active.isNotEmpty() && failedSources.size >= active.size ->
                        "Не удалось связаться ни с одним источником — проверьте интернет и повторите"
                    failedSources.isNotEmpty() ->
                        "По запросу «$term» ничего не найдено, но ${failedSources.size} источников не ответили — можно повторить"
                    else -> "По запросу «$term» точных совпадений не найдено"
                }
            }
        }
    }

    /** Повторный поиск только по источникам, которые не ответили в последнем текстовом поиске. */
    fun retryFailedSources() {
        if (busy || failedSources.isEmpty()) return
        val term = lastSearchTerm.trim()
        if (term.isBlank()) return
        val names = failedSources.map { it.first }.toSet()
        val retrySites = SITES.filter { it.name in names && it.name !in off }
        failedSources.clear()
        if (retrySites.isEmpty()) return
        val mode = searchMode
        busy = true
        done = 0
        activeSearchCount = retrySites.size
        msg = ""
        searchJob = scope.launch {
            retrySites.map { s ->
                async {
                    val outcome = withTimeoutOrNull(14000L) { searchSite(s, term, mode) }
                        ?: SiteSearchOutcome(emptyList(), 0, error = "не ответил за 14 с")
                    outcome.error?.let { failedSources.add(s.name to it) }
                    outcome.relevant.forEach { st.cacheBookCardHints(it) }
                    val known = res.map { it.url }.toSet()
                    res.addAll(outcome.relevant.filter { it.url !in known })
                    filteredOutCount += outcome.filteredOut
                    done++
                }
            }.awaitAll()
            busy = false
            if (res.isEmpty()) {
                msg = if (failedSources.isNotEmpty())
                    "По запросу «$term» ничего не найдено, но ${failedSources.size} источников всё ещё не отвечают"
                else "По запросу «$term» точных совпадений не найдено"
            }
        }
    }

    fun searchByGenre(filterOverride: GenreFilter? = null) {
        val f = filterOverride ?: genreFilter
        if (!f.hasQuery()) return
        genreFilter = f
        searchMode = SearchMode.GENRE
        searchJob?.cancel()
        res.clear()
        done = 0
        filteredOutCount = 0
        busy = true
        sel = null
        historyOpen = false
        telegramOpen = false
        yandexBooksOpen = false
                        vkOpen = false
        isFeedView = false
        showSearchResults = true
        searchHeader = f.summaryTitle()
        failedSources.clear()
        msg = ""
        tab = 1
        onlyFullBooks = f.fullOnly
        st.onlyFullBooks = f.fullOnly

        val active = SITES.filter { it.name !in off }.sortedByDescending { it.priority }
        activeSearchCount = active.size
        searchJob = scope.launch {
            active.map { s ->
                async {
                    val outcome = withTimeoutOrNull(14000L) { searchSiteByGenre(s, f) }
                        ?: SiteSearchOutcome(emptyList(), 0)
                    outcome.relevant.forEach { st.cacheBookCardHints(it) }
                    res.addAll(outcome.relevant)
                    filteredOutCount += outcome.filteredOut
                    done++
                }
            }.awaitAll()
            busy = false
            if (res.isEmpty()) {
                msg = "По выбранным фильтрам жанра книги не найдены — попробуйте убрать часть ограничений"
            }
        }
    }

    fun openFeed(itemsList: List<Book>, headerTitle: String) {
        searchJob?.cancel()
        res.clear()
        res.addAll(itemsList)
        done = SITES.size
        filteredOutCount = 0
        busy = false
        sel = null
        historyOpen = false
        isFeedView = true
        showSearchResults = true
        searchHeader = headerTitle
        failedSources.clear()
        msg = if (itemsList.isEmpty()) "Пока не удалось загрузить подборку" else ""
        tab = 1
    }

    fun findMoreVoiceovers(targetBook: Book, authorHint: String) {
        if (targetBook.url.startsWith("local://")) return
        altSearchJob?.cancel()
        searchingAlts = true
        val active = SITES.filter { it.name !in off }
        val existingUrls = (alts.map { it.url } + targetBook.url).toSet()
        altSearchJob = scope.launch {
            findAlternativeVoiceovers(
                book = targetBook,
                authorHint = authorHint,
                activeSites = active,
                existingUrls = existingUrls
            ) { foundAlt ->
                st.cacheBookCardHints(foundAlt)
                withContext(Dispatchers.Main) {
                    if (sel?.url == targetBook.url && alts.none { it.url == foundAlt.url }) {
                        alts = (alts + foundAlt).distinctBy { it.url }
                    }
                }
            }
            searchingAlts = false
        }
    }

    fun loadCycleForBook(targetBook: Book, seriesName: String, seriesUrl: String) {
        if (targetBook.url.startsWith("local://")) return
        val cleanS = cleanDisplayText(seriesName)
        if (cleanS.isBlank() && seriesUrl.isBlank()) return
        val key = foldSearchText(cleanS).ifBlank { seriesUrl }
        if (cycleSeriesLoaded == key && cycleBooks.size > 1) return

        cycleJob?.cancel()
        loadingCycle = true
        val active = SITES.filter { it.name !in off }
        cycleJob = scope.launch {
            val loaded = loadCycleBooks(
                seriesName = cleanS,
                seriesUrl = seriesUrl,
                currentBook = targetBook,
                activeSites = active
            )
            loaded.flatten().forEach { st.cacheBookCardHints(it) }
            if (sel?.url == targetBook.url) {
                cycleBooks = loaded
                cycleSeriesLoaded = key
            }
            loadingCycle = false
        }
    }

    fun openBook(
        b: Book,
        versions: List<Book> = emptyList(),
        autoPlay: Boolean = false,
        allowAutoSwitch: Boolean = true,
        preserveCycle: Boolean = false
    ) {
        openJob?.cancel()
        altSearchJob?.cancel()
        searchingAlts = false
        st.cacheBookCardHints(b)

        val orderedAlts = if (versions.size > 1) {
            versions.sortedWith(
                compareBy<Book> { it.isFragment || st.isFragment(it.url) }
                    .thenBy { SITES.find { s -> s.name == it.site }?.previewHeavy == true }
                    .thenByDescending { it.score }
            )
        } else {
            listOf(b)
        }

        fun prepareBook(raw: Book): Book {
            val cleanT = st.resolveDisplayTitle(raw.url, raw.title)
            return raw.copy(
                title = cleanT,
                author = raw.author.ifBlank { st.author(raw.url) },
                reader = raw.reader.ifBlank { st.reader(raw.url) },
                series = raw.series.ifBlank { st.bookSeries(raw.url) },
                seriesNum = raw.seriesNum.ifBlank { st.bookSeriesNum(raw.url) },
                seriesUrl = raw.seriesUrl.ifBlank { st.bookSeriesUrl(raw.url) }
            )
        }

        // Instant offline open for Telegram / local audiobooks
        if (b.url.startsWith("local://")) {
            val lb = st.localBookByUrl(b.url)
            if (lb != null) {
                val localAsBook = lb.toBook()
                sel = localAsBook
                alts = emptyList()
                selCh = lb.chapters
                selIsFragment = false
                selLoadingAudio = false
                cycleBooks = emptyList()
                cycleSeriesLoaded = ""
                loadingCycle = false
                dlMsg = ""
                msg = if (lb.chapters.isEmpty()) "Файлы книги не найдены — пересканируйте папку" else ""
                selInfo = Meta(
                    title = lb.title,
                    author = lb.author,
                    reader = lb.reader,
                    dur = lb.dur,
                    series = lb.series,
                    isFragment = false
                )
                if (autoPlay && lb.chapters.isNotEmpty()) {
                    playChapters(localAsBook, lb.chapters, selInfo, 0, 0L)
                    full = true
                }
                return
            }
        }

        val initialBook = prepareBook(b)
        if (!preserveCycle) {
            val newKey = foldSearchText(initialBook.series)
            if (newKey.isBlank() || newKey != cycleSeriesLoaded) {
                cycleJob?.cancel()
                cycleBooks = emptyList()
                cycleSeriesLoaded = ""
                loadingCycle = false
            }
        }

        val offlineCachedCh = st.offlineChapters(initialBook.url).filter { st.local(it.second) != null }
        val localCovUri = st.localCover(initialBook.url)?.let { "file://$it" }
        val initialWithLocalCov = if (localCovUri != null) initialBook.copy(cover = localCovUri) else initialBook
        val cachedOfflineMeta = Meta(
            title = initialWithLocalCov.title,
            author = initialWithLocalCov.author,
            reader = initialWithLocalCov.reader,
            dur = initialWithLocalCov.dur.ifBlank { st.bookDurStr(b.url) },
            genre = st.bookGenre(b.url),
            series = initialWithLocalCov.series,
            seriesNum = initialWithLocalCov.seriesNum,
            seriesUrl = initialWithLocalCov.seriesUrl,
            desc = st.bookDesc(b.url),
            cover = localCovUri ?: initialWithLocalCov.cover.orEmpty(),
            isFragment = initialWithLocalCov.isFragment || st.isFragment(initialWithLocalCov.url)
        )

        // True Offline Mode: open downloaded books instantly without network!
        if (!isOnline(ctx)) {
            sel = initialWithLocalCov
            alts = orderedAlts.distinctBy { it.url }
            selCh = offlineCachedCh
            selAudioSourceUrl = initialWithLocalCov.url
            selIsFragment = false
            selLoadingAudio = false
            dlMsg = if (offlineCachedCh.isNotEmpty()) "Доступно офлайн: ${offlineCachedCh.size} ч." else ""
            msg = if (offlineCachedCh.isNotEmpty()) {
                "Офлайн-режим · загружено из памяти устройства"
            } else {
                "Нет подключения к интернету — эта книга не скачана для офлайн-прослушивания"
            }
            selInfo = cachedOfflineMeta
            if (autoPlay && offlineCachedCh.isNotEmpty()) {
                playChapters(initialWithLocalCov, offlineCachedCh, cachedOfflineMeta, 0, 0L)
                full = true
            }
            return
        }

        if (allowAutoSwitch) failedSourceUrls = emptySet()
        sel = initialWithLocalCov
        alts = orderedAlts.distinctBy { it.url }
        selCh = offlineCachedCh
        selAudioSourceUrl = initialWithLocalCov.url
        selStreamReferer = ""
        selStreamCookie = ""
        selIsFragment = initialWithLocalCov.isFragment || st.isFragment(initialWithLocalCov.url)
        selLoadingAudio = offlineCachedCh.isEmpty()
        selAudioNote = ""
        dlMsg = if (offlineCachedCh.isNotEmpty()) "Скачано офлайн: ${offlineCachedCh.size} ч." else ""
        msg = if (offlineCachedCh.isNotEmpty()) "" else "Загружаю полную книгу…"
        selInfo = cachedOfflineMeta

        if (initialBook.series.isNotBlank() || initialBook.seriesUrl.isNotBlank()) {
            loadCycleForBook(initialBook, initialBook.series, initialBook.seriesUrl)
        }

        openJob = scope.launch {
            val metaJob = async { meta(initialBook, ctx) }
            val audioJob = async { audio(ctx, initialBook) }

            val loadedMeta = metaJob.await()
            st.saveBookMeta(initialBook.url, loadedMeta)
            val resolvedCover = initialBook.cover?.takeIf { it.isNotBlank() } ?: loadedMeta.cover.ifBlank { null }
            var activeBook = if (isHumanReadableTitle(loadedMeta.title)) {
                initialBook.copy(
                    title = loadedMeta.title,
                    cover = resolvedCover,
                    author = loadedMeta.author.ifBlank { initialBook.author },
                    reader = loadedMeta.reader.ifBlank { initialBook.reader },
                    series = loadedMeta.series.ifBlank { initialBook.series },
                    seriesNum = loadedMeta.seriesNum.ifBlank { initialBook.seriesNum },
                    seriesUrl = loadedMeta.seriesUrl.ifBlank { initialBook.seriesUrl },
                    isFragment = loadedMeta.isFragment
                )
            } else initialBook.copy(
                cover = resolvedCover,
                seriesUrl = loadedMeta.seriesUrl.ifBlank { initialBook.seriesUrl },
                isFragment = loadedMeta.isFragment
            )

            sel = activeBook
            selInfo = loadedMeta
            if (cur?.url == activeBook.url) {
                cur = activeBook
                curInfo = loadedMeta
            }
            val currentFavs = st.fav
            if (currentFavs.any { it.b.url == activeBook.url }) {
                val healedFavs = currentFavs.map { e ->
                    if (e.b.url == activeBook.url) e.copy(b = activeBook) else e
                }
                st.fav = healedFavs
                favs = healedFavs
            } else {
                favs = currentFavs
            }
            hist = st.hist
            stv++

            // If metadata revealed a cycle or cycle page URL, load the ordered books of the cycle!
            val effectiveSeries = loadedMeta.series.ifBlank { activeBook.series }
            val effectiveSeriesUrl = loadedMeta.seriesUrl.ifBlank { activeBook.seriesUrl }
            if (effectiveSeries.isNotBlank() || effectiveSeriesUrl.isNotBlank()) {
                loadCycleForBook(activeBook, effectiveSeries, effectiveSeriesUrl)
            }

            var audioRes = audioJob.await()
            var effectiveFrag = audioRes.isFragment || loadedMeta.isFragment
            st.setFragment(activeBook.url, effectiveFrag)

            // For Яндекс Книги or ВК Аудиокниги: if direct stream is DRM-protected or unauthenticated,
            // automatically resolve playable full-book chapters so the book plays right inside Shelest's player!
            val isExternalHubBook = YandexBooksClient.isYandexBooksUrl(activeBook.url) || VkAudiobooksClient.isVkUrl(activeBook.url)
            if (isExternalHubBook && audioRes.chapters.isEmpty()) {
                msg = "Подбираем доступный аудиопоток для плеера…"
                val active = SITES.filter { it.name !in off }
                val discovered = findAlternativeVoiceovers(
                    book = activeBook,
                    authorHint = loadedMeta.author.ifBlank { activeBook.author },
                    activeSites = active,
                    existingUrls = setOf(activeBook.url)
                ) { foundAlt ->
                    st.cacheBookCardHints(foundAlt)
                    withContext(Dispatchers.Main) {
                        if (sel?.url == activeBook.url && alts.none { it.url == foundAlt.url }) {
                            alts = (alts + foundAlt).distinctBy { it.url }
                        }
                    }
                }
                for (candRaw in discovered.take(5)) {
                    val cand = prepareBook(candRaw)
                    val altAudio = audio(ctx, cand)
                    val altMeta = meta(cand)
                    val altFrag = altAudio.isFragment || altMeta.isFragment
                    st.saveBookMeta(cand.url, altMeta)
                    st.setFragment(cand.url, altFrag)
                    if (altAudio.chapters.isNotEmpty()) {
                        val firstUrl = altAudio.chapters.first().second
                        val streamOk = withContext(Dispatchers.IO) {
                            verifyPlayableAudioStreamBlocking(firstUrl, referer = siteOrigin(cand.url))
                        }
                        if (!streamOk) continue
                        if (!altFrag) {
                            audioRes = altAudio
                            effectiveFrag = false
                            selAudioSourceUrl = cand.url
                            if (sel?.url == activeBook.url && alts.none { it.url == cand.url }) {
                                alts = (alts + cand).distinctBy { it.url }
                            }
                            break
                        } else if (audioRes.chapters.isEmpty()) {
                            audioRes = altAudio
                            effectiveFrag = altFrag
                            selAudioSourceUrl = cand.url
                        }
                    }
                }
            }

            // If this source only has a fragment or 0 tracks, auto-try other full sources already in alts!
            if (allowAutoSwitch && (effectiveFrag || audioRes.chapters.isEmpty()) && orderedAlts.size > 1) {
                val backupCandidates = orderedAlts.filter { it.url != activeBook.url }.take(3)
                for (candRaw in backupCandidates) {
                    val cand = prepareBook(candRaw)
                    msg = if (effectiveFrag) {
                        "На ${activeBook.site} только отрывок — проверяю полную книгу на ${cand.site}…"
                    } else {
                        "Озвучка недоступна на ${activeBook.site} — проверяю ${cand.site}…"
                    }
                    val altAudio = audio(ctx, cand)
                    val altMeta = meta(cand)
                    val altFrag = altAudio.isFragment || altMeta.isFragment
                    st.saveBookMeta(cand.url, altMeta)
                    st.setFragment(cand.url, altFrag)

                    if (altAudio.chapters.isNotEmpty() && !altFrag) {
                        activeBook = cand.copy(
                            title = if (isHumanReadableTitle(altMeta.title)) altMeta.title else cand.title,
                            author = altMeta.author.ifBlank { cand.author },
                            reader = altMeta.reader.ifBlank { cand.reader },
                            series = altMeta.series.ifBlank { cand.series },
                            seriesNum = altMeta.seriesNum.ifBlank { cand.seriesNum },
                            seriesUrl = altMeta.seriesUrl.ifBlank { cand.seriesUrl },
                            isFragment = false
                        )
                        sel = activeBook
                        selInfo = altMeta
                        audioRes = altAudio
                        effectiveFrag = false
                        selAudioSourceUrl = cand.url
                        stv++
                        break
                    } else if (audioRes.chapters.isEmpty() && altAudio.chapters.isNotEmpty()) {
                        activeBook = cand
                        sel = activeBook
                        selInfo = altMeta
                        audioRes = altAudio
                        effectiveFrag = altFrag
                    }
                }
            }

            val resolvedCh = if (audioRes.chapters.isNotEmpty()) audioRes.chapters else offlineCachedCh
            if (audioRes.chapters.isEmpty() && offlineCachedCh.isNotEmpty()) {
                effectiveFrag = false
            }
            selCh = resolvedCh
            selStreamReferer = audioRes.workingReferer
            selStreamCookie = audioRes.streamCookie
            selIsFragment = effectiveFrag
            selLoadingAudio = false
            selAudioNote = if (resolvedCh.isEmpty()) {
                audioRes.note.ifBlank { "Аудио не найдено на ${activeBook.site}" }
            } else ""
            msg = when {
                resolvedCh.isEmpty() -> audioRes.note.ifBlank { "Озвучка недоступна на ${activeBook.site} — выберите другую озвучку ниже" }
                audioRes.chapters.isEmpty() && offlineCachedCh.isNotEmpty() -> "Открыто из офлайн-памяти (${offlineCachedCh.size} ч.)"
                effectiveFrag -> "На ${activeBook.site} доступен только ознакомительный фрагмент"
                else -> ""
            }

            // AUTOMATICALLY search other sites for alternative voiceovers whenever audio is unavailable or a fragment!
            if ((audioRes.chapters.isEmpty() || effectiveFrag) && !VkAudiobooksClient.isVkBlockedTitleOrPage(activeBook.title)) {
                findMoreVoiceovers(activeBook, selInfo.author.ifBlank { activeBook.author })
            } else if (VkAudiobooksClient.isVkUrl(activeBook.url) && VkAudiobooksClient.isVkBlockedTitleOrPage(activeBook.title)) {
                msg = "ВК скрыл эту страницу за экраном входа VK ID — войдите в ВКонтакте выше или найдите книгу по названию"
            }

            if (autoPlay && resolvedCh.isNotEmpty() && !effectiveFrag) {
                playChapters(
                    activeBook,
                    resolvedCh,
                    selInfo,
                    0,
                    0L,
                    sourceUrlForReferer = selAudioSourceUrl,
                    streamReferer = selStreamReferer,
                    streamCookie = selStreamCookie
                )
                full = true
            }
        }
    }

    fun resumeEntry(e: Entry, expandPlayer: Boolean = false) {
        if (e.b.url.startsWith("local://")) {
            val lb = st.localBookByUrl(e.b.url)
            if (lb != null && lb.chapters.isNotEmpty()) {
                val m = Meta(title = lb.title, author = lb.author, reader = lb.reader, dur = lb.dur, series = lb.series)
                msg = ""
                playChapters(lb.toBook(), lb.chapters, m, e.ch.coerceAtMost(lb.chapters.size - 1), e.pos)
                if (expandPlayer) full = true
                return
            }
        }
        val offlineCh = st.offlineChapters(e.b.url).filter { st.local(it.second) != null }
        val localCov = st.localCover(e.b.url)?.let { "file://$it" }
        val resumeMeta = Meta(
            title = st.resolveDisplayTitle(e.b.url, e.b.title),
            author = e.b.author.ifBlank { st.author(e.b.url) },
            reader = e.b.reader.ifBlank { st.reader(e.b.url) },
            dur = e.b.dur.ifBlank { st.bookDurStr(e.b.url) },
            genre = st.bookGenre(e.b.url),
            series = e.b.series.ifBlank { st.bookSeries(e.b.url) },
            seriesNum = e.b.seriesNum.ifBlank { st.bookSeriesNum(e.b.url) },
            desc = st.bookDesc(e.b.url),
            cover = localCov ?: e.b.cover.orEmpty()
        )
        if (offlineCh.isNotEmpty()) {
            val offlineBook = if (localCov != null) e.b.copy(cover = localCov) else e.b
            msg = ""
            playChapters(offlineBook, offlineCh, resumeMeta, e.ch.coerceAtMost(offlineCh.size - 1), e.pos)
            if (expandPlayer) full = true
            return
        }
        if (!isOnline(ctx)) {
            msg = "Нет подключения к интернету — скачайте книгу заранее для офлайн-режима"
            return
        }
        msg = "Загружаю аудио…"
        scope.launch {
            val m = resumeMeta
            var audioRes = audio(ctx, e.b)
            if (audioRes.chapters.isEmpty() && (YandexBooksClient.isYandexBooksUrl(e.b.url) || VkAudiobooksClient.isVkUrl(e.b.url))) {
                val active = SITES.filter { it.name !in off }
                val foundList = findAlternativeVoiceovers(
                    book = e.b,
                    authorHint = m.author,
                    activeSites = active,
                    existingUrls = setOf(e.b.url)
                ) {}
                var resolvedRef = e.b.url
                for (cand in foundList.take(4)) {
                    val altAudio = audio(ctx, cand)
                    if (altAudio.chapters.isNotEmpty()) {
                        val ok = withContext(Dispatchers.IO) {
                            verifyPlayableAudioStreamBlocking(altAudio.chapters.first().second, referer = siteOrigin(cand.url))
                        }
                        if (ok) {
                            audioRes = altAudio
                            resolvedRef = cand.url
                            break
                        }
                    }
                }
                val a = audioRes.chapters
                if (a.isEmpty()) {
                    msg = audioRes.note.ifBlank { "Аудио не найдено на источнике" }
                    return@launch
                }
                msg = ""
                playChapters(e.b, a, m, e.ch.coerceAtMost(a.size - 1), e.pos, sourceUrlForReferer = resolvedRef, streamReferer = audioRes.workingReferer, streamCookie = audioRes.streamCookie)
                if (expandPlayer) full = true
                return@launch
            }
            val a = audioRes.chapters
            if (a.isEmpty()) {
                msg = audioRes.note.ifBlank { "Аудио не найдено на источнике" }
                return@launch
            }
            msg = ""
            playChapters(e.b, a, m, e.ch.coerceAtMost(a.size - 1), e.pos, sourceUrlForReferer = e.b.url, streamReferer = audioRes.workingReferer, streamCookie = audioRes.streamCookie)
            if (expandPlayer) full = true
            if (m.author.isBlank() || m.reader.isBlank() || m.series.isBlank()) {
                val fresh = meta(e.b)
                st.saveBookMeta(e.b.url, fresh)
                if (cur?.url == e.b.url) {
                    curInfo = fresh
                    if (isHumanReadableTitle(fresh.title)) cur = cur?.copy(title = fresh.title)
                }
            }
        }
    }

    fun toggleFav(b: Book) {
        st.cacheBookCardHints(b)
        val healed = b.copy(title = st.resolveDisplayTitle(b.url, b.title))
        val exists = favs.any { it.b.url == b.url }
        if (exists) {
            st.markFavRemoved(b.url)
            favs = favs.filter { it.b.url != b.url }
        } else {
            st.clearFavRemoved(b.url)
            favs = listOf(Entry(healed, t = System.currentTimeMillis())) + favs
        }
        st.fav = favs
        scheduleAutoSync()
    }

    fun openBookByLink(
        rawUrl: String,
        customTitle: String = "",
        addToFavorites: Boolean = true
    ): String? {
        val normalized = normalizeBookLink(rawUrl)
            ?: return "Введите корректную ссылку, например https://knigavuhe.org/book/..."
        val book = buildBookFromLink(normalized, customTitle)
            ?: return "Не удалось распознать ссылку"

        st.cacheBookCardHints(book)
        if (addToFavorites && favs.none { it.b.url == book.url }) {
            val nextFavs = listOf(Entry(book)) + favs
            favs = nextFavs
            st.fav = nextFavs
        }
        historyOpen = false
        telegramOpen = false
        yandexBooksOpen = false
                        vkOpen = false
        openBook(book, listOf(book), autoPlay = false, allowAutoSwitch = false)
        return null
    }


    fun loadYandexBooksShelf() {
        if (ybCookie.isBlank() && ybToken.isBlank()) return
        scope.launch {
            ybBusy = true
            val shelf = YandexBooksClient.fetchMyShelfBooks(ybCookie, ybToken)
            shelf.forEach { st.cacheBookCardHints(it) }
            ybShelfBooks = shelf
            ybBusy = false
        }
    }

    fun verifyAndSaveYandexBooksCredentials(rawCookie: String, rawTokenInput: String) {
        val extractedToken = if (rawTokenInput.isNotBlank()) {
            YandexBooksClient.extractTokenFromText(rawTokenInput).orEmpty()
        } else ""
        if (rawCookie.isBlank() && extractedToken.isBlank()) {
            ybAuthError = "Не удалось получить сессию или токен. Войдите в Яндекс ID в окне выше."
            return
        }
        ybAuthChecking = true
        ybAuthError = ""
        scope.launch {
            val resAcc = YandexBooksClient.verifySession(rawCookie, extractedToken)
            ybAuthChecking = false
            resAcc.onSuccess { accInfo ->
                st.ybCookie = rawCookie
                st.ybToken = extractedToken
                st.ybLogin = accInfo.displayName.ifBlank { accInfo.login }
                st.ybHasPlus = accInfo.hasPlus
                ybCookie = rawCookie
                ybToken = extractedToken
                ybLogin = st.ybLogin
                ybHasPlus = accInfo.hasPlus
                showYbAuth = false
                ybMsg = "Подключён аккаунт Яндекс Книг: ${ybLogin}"
                loadYandexBooksShelf()
                sel?.let { opened ->
                    if (YandexBooksClient.isYandexBooksUrl(opened.url)) {
                        openBook(opened, alts, autoPlay = false, allowAutoSwitch = false)
                    }
                }
            }.onFailure { err ->
                ybAuthError = err.message ?: "Не удалось проверить вход в Яндекс Книги"
            }
        }
    }

    fun searchYandexBooks() {
        val term = ybSearchQ.trim()
        if (term.isBlank()) return
        scope.launch {
            ybBusy = true
            ybMsg = "Ищем аудиокниги в Яндекс Книгах…"
            val list = YandexBooksClient.searchAudiobooks(term, ybCookie, ybToken)
            list.forEach { st.cacheBookCardHints(it) }
            ybResults = list
            ybBusy = false
            ybMsg = if (list.isEmpty()) "По запросу «$term» ничего не найдено в Яндекс Книгах" else ""
        }
    }

    fun addYandexBookByLink(rawInput: String) {
        scope.launch {
            ybBusy = true
            ybMsg = "Загружаем книгу из Яндекс Книг…"
            val resolved = YandexBooksClient.resolveBookFromLink(rawInput)
            if (resolved == null) {
                ybBusy = false
                ybMsg = "Не удалось распознать ссылку Яндекс Книг. Нужна ссылка вида books.yandex.ru/audiobooks/..."
                return@launch
            }
            val (bookId, canonicalUrl) = resolved
            val detail = YandexBooksClient.fetchBookDetail(bookId, ybCookie, ybToken)
            ybBusy = false
            if (detail == null) {
                ybMsg = "Не удалось загрузить книгу из Яндекс Книг"
                return@launch
            }
            val book = detail.book.copy(url = canonicalUrl)
            st.cacheBookCardHints(book)
            st.saveBookMeta(book.url, detail.meta)
            if (favs.none { it.b.url == book.url }) {
                val nextFavs = listOf(Entry(book)) + favs
                favs = nextFavs
                st.fav = nextFavs
            }
            ybMsg = ""
            yandexBooksOpen = false
            openBook(book, listOf(book), autoPlay = false, allowAutoSwitch = false)
        }
    }

    LaunchedEffect(yandexBooksOpen, ybCookie, ybToken) {
        if (yandexBooksOpen && (ybCookie.isNotBlank() || ybToken.isNotBlank()) && ybShelfBooks.isEmpty() && !ybBusy) {
            loadYandexBooksShelf()
        }
    }

    fun loadVkMyBooks() {
        if (vkCookie.isBlank() && vkToken.isBlank()) return
        scope.launch {
            vkBusy = true
            val mine = VkAudiobooksClient.fetchMyVkAudiobooks(vkCookie, vkToken, vkUid)
            mine.forEach { st.cacheBookCardHints(it) }
            vkMyBooks = mine
            vkBusy = false
        }
    }

    fun verifyAndSaveVkCredentials(rawCookie: String, rawTokenInput: String) {
        val extractedToken = if (rawTokenInput.isNotBlank()) {
            VkAudiobooksClient.extractTokenFromText(rawTokenInput).orEmpty()
        } else ""
        if (rawCookie.isBlank() && extractedToken.isBlank()) {
            vkAuthError = "Не удалось получить сессию или токен ВК."
            return
        }
        vkAuthChecking = true
        vkAuthError = ""
        scope.launch {
            val resAcc = VkAudiobooksClient.verifyVkSession(rawCookie, extractedToken)
            vkAuthChecking = false
            resAcc.onSuccess { accInfo ->
                st.vkCookie = rawCookie
                st.vkToken = extractedToken
                st.vkLogin = accInfo.displayName
                st.vkUid = accInfo.uid
                vkCookie = rawCookie
                vkToken = extractedToken
                vkLogin = accInfo.displayName
                vkUid = accInfo.uid
                showVkAuth = false
                vkMsg = "Подключён аккаунт ВК: ${vkLogin}"
                loadVkMyBooks()
                sel?.let { opened ->
                    if (VkAudiobooksClient.isVkUrl(opened.url)) {
                        openBook(opened, alts, autoPlay = false, allowAutoSwitch = false)
                    }
                }
            }.onFailure { err ->
                vkAuthError = err.message ?: "Не удалось проверить вход в ВКонтакте"
            }
        }
    }

    fun searchVkBooks() {
        val term = vkSearchQ.trim()
        if (term.isBlank()) return
        scope.launch {
            vkBusy = true
            vkMsg = "Ищем аудиокниги в ВКонтакте…"
            val list = VkAudiobooksClient.searchAudiobooks(term, vkCookie, vkToken, vkUid)
            list.forEach { st.cacheBookCardHints(it) }
            vkResults = list
            vkBusy = false
            vkMsg = if (list.isEmpty()) {
                if (vkCookie.isBlank() && vkToken.isBlank()) {
                    "ВК ограничивает поиск без входа. Нажмите «Войти в ВКонтакте» выше или вставьте прямую ссылку на пост/подкаст ВК."
                } else {
                    "По запросу «$term» ничего не найдено в ВК"
                }
            } else ""
        }
    }

    fun addVkBookByLink(rawInput: String) {
        val normalized = normalizeBookLink(rawInput)
        if (normalized == null || !VkAudiobooksClient.isVkUrl(normalized)) {
            vkMsg = "Введите ссылку вида vk.com/wall..., vk.com/music/playlist/... или vk.com/podcasts..."
            return
        }
        scope.launch {
            vkBusy = true
            vkMsg = "Загружаем книгу из ВКонтакте…"
            val detail = VkAudiobooksClient.fetchVkLinkDetail(ctx, normalized, vkCookie, vkToken, vkUid)
            vkBusy = false
            if (detail == null) {
                vkMsg = if (vkCookie.isBlank() && vkToken.isBlank()) {
                    "ВК перенаправил ссылку на вход VK ID. Нажмите «Войти в ВКонтакте» выше (или найдите эту книгу по названию в Поиске)."
                } else {
                    "ВК закрыл доступ к этой записи или истекла сессия — перевойдите в ВКонтакте выше либо найдите книгу по названию."
                }
                return@launch
            }
            val book = detail.book
            st.cacheBookCardHints(book)
            if (detail != null) st.saveBookMeta(book.url, detail.meta)
            if (favs.none { it.b.url == book.url }) {
                val nextFavs = listOf(Entry(book)) + favs
                favs = nextFavs
                st.fav = nextFavs
            }
            vkMsg = ""
            vkOpen = false
            openBook(book, listOf(book), autoPlay = false, allowAutoSwitch = false)
        }
    }

    LaunchedEffect(vkOpen, vkCookie, vkToken) {
        if (vkOpen && (vkCookie.isNotBlank() || vkToken.isNotBlank()) && vkMyBooks.isEmpty() && !vkBusy) {
            loadVkMyBooks()
        }
    }

    fun syncAudioConfig() {
        c?.sendCustomCommand(SessionCommand(PlaybackService.CMD_SYNC_CONFIG, Bundle.EMPTY), Bundle.EMPTY)
    }

    fun startSleepCountdown(totalSeconds: Int) {
        sleepJob?.cancel()
        c?.volume = 1f
        sleepRemainingSec = totalSeconds
        if (totalSeconds <= 0) return
        sleepJob = scope.launch {
            while (sleepRemainingSec > 0) {
                if (sleepFadeOut && sleepRemainingSec <= 15) {
                    c?.volume = (sleepRemainingSec / 15f).coerceIn(0.06f, 1f)
                } else {
                    if (c?.volume != 1f) c?.volume = 1f
                }
                delay(1000L)
                sleepRemainingSec = (sleepRemainingSec - 1).coerceAtLeast(0)
            }
            c?.pause()
            delay(250L)
            c?.volume = 1f
            sleep = 0
            sleepRemainingSec = 0
        }
    }

    fun setSleepTimer(minutes: Int, endOfChapter: Boolean, fromSchedule: Boolean = false) {
        sleepJob?.cancel()
        c?.volume = 1f
        sleep = minutes
        sleepEndChapter = endOfChapter
        if (!fromSchedule) {
            sleepManuallyCancelled = (minutes == 0 && !endOfChapter)
        }
        if (minutes > 0 && !endOfChapter) {
            startSleepCountdown(minutes * 60)
        } else {
            sleepRemainingSec = 0
        }
    }

    // Reset manual-cancel guard when switching to a different book
    LaunchedEffect(cur?.url) {
        sleepManuallyCancelled = false
    }

    // Automatic Sleep Schedule activation whenever playback starts inside the scheduled night window
    LaunchedEffect(
        playing,
        sleepScheduleEnabled,
        sleepScheduleStartMin,
        sleepScheduleEndMin,
        sleepScheduleDurationMin,
        sleepScheduleEndChapter
    ) {
        if (playing && sleepScheduleEnabled && !sleepManuallyCancelled && sleep == 0 && !sleepEndChapter) {
            if (st.isWithinSleepSchedule()) {
                setSleepTimer(sleepScheduleDurationMin, sleepScheduleEndChapter, fromSchedule = true)
            }
        }
    }

    // Cast / DLNA helpers
    fun scanCastDevices() {
        if (castScanning) return
        castScanning = true
        castStatusMsg = ""
        scope.launch {
            val found = CastManager.discoverDlnaDevices(ctx)
            castDevices = found
            castScanning = false
        }
    }

    fun castCurrentToDevice(device: CastDevice) {
        val streamUrl = curCh.getOrNull(curIndex)?.second.orEmpty()
        val bookCur = cur ?: return
        val displayT = st.resolveDisplayTitle(bookCur.url, bookCur.title)
        val chName = curCh.getOrNull(curIndex)?.first.orEmpty()
        val fullTitle = if (chName.isNotBlank()) "$displayT — $chName" else displayT
        val authorTxt = curInfo.author.ifBlank { bookCur.author }.ifBlank { bookCur.site }

        castStatusMsg = "Подключаемся к ${device.name}…"
        scope.launch {
            val effectiveStream = when {
                YandexBooksClient.isYandexBookTrackUri(streamUrl) -> withContext(Dispatchers.IO) {
                    val (bUuid, tId) = YandexBooksClient.parseTrackUri(streamUrl)
                    YandexBooksClient.resolveTrackStreamUrlBlocking(bUuid, tId, st.ybCookie, st.ybToken).orEmpty()
                }
                VkAudiobooksClient.isVkTrackUri(streamUrl) -> withContext(Dispatchers.IO) {
                    val spec = VkAudiobooksClient.extractTrackSpecFromUri(streamUrl)
                    VkAudiobooksClient.resolveTrackStreamUrlBlocking(spec, st.vkCookie, st.vkToken, st.vkUid).orEmpty()
                }
                else -> streamUrl
            }
            val resCast = CastManager.castStream(device, effectiveStream, fullTitle, authorTxt)
            resCast.onSuccess {
                c?.pause()
                activeCastDevice = device
                castPlaying = true
                castStatusMsg = "Воспроизведение передано на ${device.name}"
                if (pos > 3_000L) {
                    delay(700L)
                    CastManager.seekDlna(device, pos)
                }
            }.onFailure { err ->
                castStatusMsg = err.message ?: "Не удалось подключиться к ${device.name}"
            }
        }
    }

    fun toggleCastPlayPause() {
        val dev = activeCastDevice ?: return
        val targetAction = if (castPlaying) "Pause" else "Play"
        scope.launch {
            val ok = CastManager.sendTransportAction(dev, targetAction)
            if (ok) {
                castPlaying = !castPlaying
            } else {
                castStatusMsg = "Устройство ${dev.name} не ответило"
            }
        }
    }

    fun disconnectCast() {
        val dev = activeCastDevice ?: return
        activeCastDevice = null
        castPlaying = false
        castStatusMsg = ""
        scope.launch {
            CastManager.sendTransportAction(dev, "Stop")
        }
    }

    // Full Backup Export / Import (SharedPreferences JSON)
    fun reloadAllFromStore() {
        onTheme(st.mode, st.accent.coerceIn(0, ACCENTS.size - 1))
        onTs(st.textScale)
        userName = st.userName
        totalListenedMs = st.totalListenedMs
        speed = st.speed
        c?.setPlaybackSpeed(speed)
        boostDb = st.boostDb
        skipSilence = st.skipSilence
        voiceClarity = st.voiceClarity
        smartRewindSec = st.smartRewindSec
        back = st.back
        fwd = st.fwd
        wifiOnly = st.wifiOnly
        autoNext = st.autoNext
        autoNextBook = st.autoNextBook
        sleepFadeOut = st.sleepFadeOut
        shakeExtendSleep = st.shakeExtendSleep
        sleepScheduleEnabled = st.sleepScheduleEnabled
        sleepScheduleStartMin = st.sleepScheduleStartMin
        sleepScheduleEndMin = st.sleepScheduleEndMin
        sleepScheduleDurationMin = st.sleepScheduleDurationMin
        sleepScheduleEndChapter = st.sleepScheduleEndChapter
        roadMode = st.roadMode
        onlyFullBooks = st.onlyFullBooks
        saveQueries = st.saveQueries
        autoCheckUpdates = st.autoCheckUpdates
        favs = st.fav
        hist = st.hist
        marks = st.marks
        queries = st.queries
        off = st.off
        hid = st.hidden
        tgChannels = st.tgChannels
        stv++
        syncAudioConfig()
        ShelestWidgetProvider.requestUpdate(ctx)
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val resExport = withContext(Dispatchers.IO) {
                runCatching {
                    val (json, summary) = st.exportBackupJson()
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Не удалось открыть файл для записи")
                    summary
                }
            }
            backupMsg = resExport.fold(
                onSuccess = { s ->
                    "Копия сохранена: история ${s.historyCount}, избранное ${s.favCount}, закладки ${s.marksCount}, ключей ${s.keysCount}"
                },
                onFailure = { e -> "Ошибка экспорта: ${e.message ?: "нет доступа"}" }
            )
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val resImport = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Не удалось прочитать файл")
                    st.importBackupJson(raw).getOrThrow()
                }
            }
            resImport.onSuccess { s ->
                reloadAllFromStore()
                backupMsg = "Восстановлено: история ${s.historyCount}, избранное ${s.favCount}, закладки ${s.marksCount}, ключей ${s.keysCount}"
            }.onFailure { e ->
                backupMsg = "Ошибка импорта: ${e.message ?: "неверный файл"}"
            }
        }
    }

    // Shake phone gently to extend an active sleep timer by +10 minutes (only listens while timer is running!)
    DisposableEffect(sleep, shakeExtendSleep) {
        if (sleep <= 0 || !shakeExtendSleep) {
            onDispose { }
        } else {
            val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            var lastShakeMs = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    val gForce = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
                    val now = System.currentTimeMillis()
                    if (gForce > 2.35 && now - lastShakeMs > 2500L && sleepRemainingSec > 0) {
                        lastShakeMs = now
                        val nextSec = sleepRemainingSec + 600
                        sleep = (nextSec + 59) / 60
                        startSleepCountdown(nextSec)
                        msg = "Таймер сна продлён на 10 мин"
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE))
                            } else {
                                @Suppress("DEPRECATION")
                                val vib = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                                vib?.vibrate(VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE))
                            }
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (sm != null && accel != null) {
                sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
            }
            onDispose {
                if (sm != null) sm.unregisterListener(listener)
            }
        }
    }

    // Ensure cycle books are loaded in background whenever a book from a cycle starts playing
    LaunchedEffect(cur?.url) {
        val playingB = cur ?: return@LaunchedEffect
        val ser = curInfo.series.ifBlank { playingB.series }.ifBlank { st.bookSeries(playingB.url) }
        val serUrl = curInfo.seriesUrl.ifBlank { playingB.seriesUrl }.ifBlank { st.bookSeriesUrl(playingB.url) }
        if (ser.isNotBlank() || serUrl.isNotBlank()) {
            loadCycleForBook(playingB, ser, serUrl)
        }
    }

    // Auto-advance to the NEXT book in the cycle when the current book finishes!
    LaunchedEffect(bookEndedTick) {
        if (bookEndedTick == 0 || !autoNextBook) return@LaunchedEffect
        val finished = cur ?: return@LaunchedEffect
        if (cycleBooks.size < 2) return@LaunchedEffect
        val finNorm = norm(st.resolveDisplayTitle(finished.url, finished.title))
        val curIdx = cycleBooks.indexOfFirst { grp -> grp.any { it.url == finished.url } }.let { idx ->
            if (idx >= 0) idx else cycleBooks.indexOfFirst { grp ->
                val t = norm(st.resolveDisplayTitle(grp.first().url, grp.first().title))
                t.isNotBlank() && t == finNorm
            }
        }
        if (curIdx >= 0 && curIdx + 1 < cycleBooks.size) {
            val nextGrp = cycleBooks[curIdx + 1]
            // Продолжаем в голосе того же чтеца, если у следующей книги есть такая озвучка.
            fun readerTokens(raw: String): Set<String> =
                raw.lowercase().replace('ё', 'е')
                    .split(Regex("[^\\p{L}\\p{N}]+"))
                    .filter { it.length > 2 }
                    .toSet()
            val finReader = readerTokens(
                curInfo.reader.ifBlank { finished.reader }.ifBlank { st.reader(finished.url) }
            )
            val sameVoice = if (finReader.isEmpty()) null else nextGrp.firstOrNull { cand ->
                val candReader = readerTokens(cand.reader.ifBlank { st.reader(cand.url) })
                !cand.isFragment && candReader.isNotEmpty() &&
                    (finReader.containsAll(candReader) || candReader.containsAll(finReader))
            }
            val nextLead = sameVoice ?: nextGrp.first()
            val voiceNote = if (sameVoice != null) " (тот же чтец)" else ""
            msg = "Автопереход на следующую книгу цикла$voiceNote: ${st.resolveDisplayTitle(nextLead.url, nextLead.title)}"
            openBook(nextLead, nextGrp, autoPlay = true, allowAutoSwitch = true, preserveCycle = true)
        }
    }

    // If playback fails 2 times in a row on the current source, automatically search/switch to another voiceover!
    LaunchedEffect(autoSwitchOnErrorTick) {
        if (autoSwitchOnErrorTick == 0) return@LaunchedEffect
        val failedBook = cur ?: sel ?: return@LaunchedEffect
        val nextAlt = alts.firstOrNull {
            it.url != failedBook.url &&
                it.url != selAudioSourceUrl &&
                it.url !in failedSourceUrls &&
                !it.isFragment
        }
        if (nextAlt != null) {
            msg = "Автопереключение на озвучку: ${nextAlt.site}…"
            openBook(nextAlt, alts, autoPlay = true, allowAutoSwitch = false, preserveCycle = true)
        } else {
            findMoreVoiceovers(failedBook, curInfo.author.ifBlank { failedBook.author })
        }
    }

    // Handle Home Screen Widget cold-start Play button
    LaunchedEffect(c, resumeLastTick) {
        if (resumeLastTick == 0 || c == null) return@LaunchedEffect
        if (cur != null) {
            c.play()
            full = true
        } else if (hist.isNotEmpty()) {
            resumeEntry(hist.first(), expandPlayer = true)
        }
    }

    fun checkSources() {
        if (checkingSources) return
        checkingSources = true
        stat.clear()
        scope.launch {
            SITES.map { s ->
                async {
                    val t0 = System.currentTimeMillis()
                    val ok = withContext(Dispatchers.IO) { Net.get(s.url, true) } != null
                    stat[s.name] = if (ok) "✓ ${System.currentTimeMillis() - t0} мс" else "✗ недоступен"
                }
            }.awaitAll()
            off = off + stat.filter { it.value.startsWith("✗") }.keys
            st.off = off
            checkingSources = false
        }
    }

    fun onWifi(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val nc = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun checkUpdate(silent: Boolean = false) {
        if (otaChecking) return
        scope.launch {
            otaChecking = true
            if (!silent) upd = "Проверяю обновления…"
            st.lastUpdateCheckMs = System.currentTimeMillis()
            when (val r = OtaUpdater.checkLatest(verCode, ver)) {
                is OtaCheckResult.Available -> {
                    availableRelease = r.release
                    upd = "Доступна версия ${r.release.versionName}"
                    otaError = ""
                    if (otaPhase != OtaPhase.DOWNLOADING && otaPhase != OtaPhase.READY_TO_INSTALL) {
                        otaPhase = OtaPhase.AVAILABLE
                    }
                    if (!silent) {
                        bannerDismissed = false
                        showOtaDialog = true
                    } else if (st.skippedUpdateTag == r.release.tagName) {
                        bannerDismissed = true
                    }
                }
                is OtaCheckResult.UpToDate -> {
                    availableRelease = null
                    if (!silent) upd = "Установлена актуальная версия ($ver)"
                }
                is OtaCheckResult.Error -> {
                    if (!silent) upd = r.message
                }
            }
            otaChecking = false
        }
    }

    fun startOtaDownload(release: ReleaseInfo) {
        otaDownloadJob?.cancel()
        otaPhase = OtaPhase.DOWNLOADING
        otaDownloadedBytes = 0L
        otaTotalBytes = release.apkSizeBytes
        otaError = ""
        otaDownloadJob = scope.launch {
            val resFile = OtaUpdater.downloadApk(ctx, release) { dl, total ->
                otaDownloadedBytes = dl
                if (total > 0L) otaTotalBytes = total
            }
            val file = resFile.getOrElse { err ->
                if (err is CancellationException) {
                    otaPhase = OtaPhase.AVAILABLE
                } else {
                    otaError = err.message ?: "Ошибка загрузки обновления"
                    otaPhase = OtaPhase.ERROR
                }
                return@launch
            }
            otaPhase = OtaPhase.VERIFYING
            val verify = withContext(Dispatchers.IO) { OtaUpdater.verifyApk(ctx, file, verCode) }
            when (verify) {
                is ApkVerifyResult.Valid -> {
                    otaApkFile = file
                    if (OtaUpdater.canInstallPackages(ctx)) {
                        otaPhase = OtaPhase.READY_TO_INSTALL
                        OtaUpdater.installApk(ctx, file)
                    } else {
                        otaPhase = OtaPhase.PERMISSION_NEEDED
                    }
                }
                is ApkVerifyResult.Invalid -> {
                    file.delete()
                    otaError = verify.reason
                    otaPhase = OtaPhase.ERROR
                }
            }
        }
    }

    fun triggerOtaInstall() {
        val file = otaApkFile ?: return
        if (!file.exists()) {
            otaPhase = OtaPhase.AVAILABLE
            return
        }
        if (!OtaUpdater.canInstallPackages(ctx)) {
            otaPhase = OtaPhase.PERMISSION_NEEDED
            OtaUpdater.openUnknownSourcesSettings(ctx)
            return
        }
        val launched = OtaUpdater.installApk(ctx, file)
        if (!launched) {
            otaError = "Не удалось запустить системный установщик APK"
            otaPhase = OtaPhase.ERROR
        }
    }

    // Cleanup old cached APKs & silently check for OTA updates on startup (once per 6h)
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { OtaUpdater.cleanupOldUpdates(ctx, verCode) }
        val elapsed = System.currentTimeMillis() - st.lastUpdateCheckMs
        if (st.autoCheckUpdates && (st.lastUpdateCheckMs == 0L || elapsed > 6L * 3600L * 1000L)) {
            delay(2500L)
            checkUpdate(silent = true)
        }
    }

    // Automatically detect when user returns from Android's "Install unknown apps" settings
    LaunchedEffect(resumeTick) {
        if (otaPhase == OtaPhase.PERMISSION_NEEDED && otaApkFile?.exists() == true && OtaUpdater.canInstallPackages(ctx)) {
            otaPhase = OtaPhase.READY_TO_INSTALL
        }
    }

    fun downloadSelectedBook(book: Book) {
        scope.launch {
            if (!isOnline(ctx)) {
                dlMsg = "Нет подключения к интернету"
                return@launch
            }
            if (st.wifiOnly && !onWifi()) {
                dlMsg = "Включите Wi-Fi или снимите ограничение в Настройках"
                return@launch
            }
            dling = true
            val hlsItems = selCh.filter { it.second.contains(".m3u8", ignoreCase = true) }
            val directItems = selCh.filter { !it.second.contains(".m3u8", ignoreCase = true) }
            val items = directItems + hlsItems
            if (items.isEmpty()) {
                dlMsg = "Нет доступных для скачивания глав — выберите другую озвучку"
                dling = false
                return@launch
            }
            val ref = selStreamReferer.ifBlank { siteOrigin(selAudioSourceUrl.ifBlank { book.url }) }
            downloadCover(ctx, book.cover ?: selInfo.cover, book.url)?.let { covPath ->
                st.setLocalCover(book.url, covPath)
            }
            items.forEachIndexed { idx, part ->
                dlMsg = "Загрузка ${idx + 1}/${items.size}…"
                if (st.local(part.second) == null) {
                    val isHls = part.second.contains(".m3u8", ignoreCase = true)
                    val path = if (isHls) {
                        downloadHls(ctx, part.second, "${part.second.hashCode()}", referer = ref)
                    } else {
                        download(ctx, part.second, "${part.second.hashCode()}.bin", referer = ref)
                    }
                    path?.let { st.setLocal(part.second, it) }
                }
            }
            val downloadedItems = items.filter { st.local(it.second) != null }
            val count = downloadedItems.size
            if (count > 0) {
                st.saveBookMeta(book.url, selInfo)
                st.saveOfflineChapters(book.url, downloadedItems)
                st.setOfflineBook(book.url, true)
                if (favs.none { it.b.url == book.url } && hist.none { it.b.url == book.url }) {
                    st.touch(book, 0, 0L)
                    hist = st.hist
                }
            }
            dlMsg = if (count > 0) {
                "Готово: $count/${items.size} доступно полностью без интернета"
            } else {
                "Не удалось скачать файлы с этого сайта — попробуйте другую озвучку"
            }
            dling = false
            stv++
        }
    }

    fun deleteSelectedDownloads(book: Book) {
        val allCh = (selCh + st.offlineChapters(book.url)).distinctBy { it.second }
        allCh.forEach { part ->
            st.local(part.second)?.let { File(it).delete() }
            st.dropLocal(part.second)
        }
        st.dropOfflineChapters(book.url)
        st.dropLocalCover(book.url)
        st.setOfflineBook(book.url, false)
        dlMsg = "Загрузки книги удалены"
        stv++
    }

    fun openExternal(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    // =========================================================================
    // TELEGRAM & LOCAL AUDIOBOOK HANDLERS
    // =========================================================================

    fun startTgAudioImport(uris: List<Uri>, sourceLabel: String = "Telegram") {
        if (uris.isEmpty()) return
        showTgImport = true
        tgImporting = true
        tgCopiedCount = 0
        tgTotalCount = uris.size
        tgCurrentFile = ""
        tgImportedBook = null
        tgImportError = ""
        scope.launch {
            val resBook = runCatching {
                TelegramImporter.importSharedUris(
                    ctx = ctx,
                    uris = uris,
                    sourceLabel = sourceLabel
                ) { doneCnt, totalCnt, fileName ->
                    tgCopiedCount = doneCnt
                    tgTotalCount = totalCnt
                    tgCurrentFile = fileName
                }
            }
            tgImporting = false
            resBook.onFailure { err ->
                tgImportError = "Ошибка чтения файлов (${err.localizedMessage ?: "нет доступа"}). Попробуйте сохранить файлы в Загрузки и нажать «Найти в Telegram и памяти»."
            }.onSuccess { imported ->
                if (imported == null) {
                    tgImportError = "Не удалось найти аудиофайлы (MP3, M4B, M4A, OGG, OPUS или ZIP с аудио) среди выбранных файлов."
                } else {
                    tgImportedBook = imported
                }
            }
        }
    }

    fun runMediaStoreScan(onlyTgAndDownloads: Boolean = scanOnlyTgDownloads) {
        scope.launch {
            tgBusy = true
            tgMsg = if (onlyTgAndDownloads) {
                "Ищем книги в папках Telegram и Загрузки…"
            } else {
                "Сканируем все аудиофайлы в памяти телефона…"
            }
            val found = TelegramImporter.scanMediaStoreAudio(ctx, onlyTelegramAndDownloads = onlyTgAndDownloads)
            localBooks = st.upsertLocalBooksForFolder(TelegramImporter.MEDIASTORE_SOURCE_TAG, found)
            tgBusy = false
            tgMsg = if (found.isEmpty()) {
                if (onlyTgAndDownloads) {
                    "В папках Telegram и Загрузки аудиокниги не найдены. Сохраните аудио в Telegram («Сохранить в загрузки / музыку») или переключите на «Вся аудиопамять»."
                } else {
                    "Аудиофайлы в памяти не найдены. Используйте «Поделиться → Шелест» в Telegram или «Выбрать аудио / ZIP»."
                }
            } else {
                "Найдено аудиокниг в памяти: ${found.size}"
            }
            stv++
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runMediaStoreScan(scanOnlyTgDownloads)
        } else {
            tgMsg = "Без доступа к аудио автопоиск не работает. Используйте «Поделиться → Шелест» в Telegram или «Выбрать аудио / ZIP»."
        }
    }

    fun requestMediaStoreScan() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            runMediaStoreScan(scanOnlyTgDownloads)
        } else {
            audioPermLauncher.launch(perm)
        }
    }

    fun scanSingleFolder(treeUri: Uri, label: String) {
        scope.launch {
            tgBusy = true
            tgMsg = "Сканирую папку «$label»…"
            val found = TelegramImporter.scanSafFolder(ctx, treeUri, label)
            localBooks = st.upsertLocalBooksForFolder(treeUri.toString(), found)
            tgBusy = false
            tgMsg = if (found.isEmpty()) {
                "В папке «$label» пока нет аудиофайлов"
            } else {
                "Найдено книг в «$label»: ${found.size}"
            }
            stv++
        }
    }

    fun rescanAllFolders() {
        if (tgFolders.isEmpty()) return
        scope.launch {
            tgBusy = true
            tgMsg = "Обновляю подключённые папки…"
            var total = 0
            for ((uriStr, label) in tgFolders) {
                val u = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
                val found = TelegramImporter.scanSafFolder(ctx, u, label)
                localBooks = st.upsertLocalBooksForFolder(uriStr, found)
                total += found.size
            }
            tgBusy = false
            tgMsg = "Обновлено книг из папок: $total"
            stv++
        }
    }

    fun loadTelegramChannelsFeed(
        channelFilter: String = tgChannelFilter,
        query: String = tgSearchQuery,
        beforePostId: Long = 0L
    ) {
        val targets = if (channelFilter.isNotBlank()) {
            tgChannels.filter { it.username == channelFilter }
        } else {
            tgChannels
        }
        if (targets.isEmpty()) {
            tgPosts = emptyList()
            tgOldestPostId = 0L
            return
        }
        val appendOlder = beforePostId > 0L
        scope.launch {
            tgBusy = true
            tgMsg = when {
                appendOlder -> "Загружаем более старые посты…"
                query.isBlank() -> "Загружаем ленту каналов…"
                else -> "Ищем «$query» в Telegram…"
            }
            val results = targets.map { ch ->
                async {
                    val fetched = withTimeoutOrNull(20_000L) {
                        TelegramImporter.fetchChannelFeed(ch, query, beforePostId)
                    } ?: TgChannelFetchResult(
                        username = ch.username,
                        channelTitle = ch.title.ifBlank { "@${ch.username}" },
                        posts = emptyList(),
                        statusNote = "Таймаут загрузки канала @${ch.username} — проверьте сеть или VPN"
                    )
                    ch to fetched
                }
            }.awaitAll()

            // Persist resolved channel titles & update per-channel diagnostic notes
            val titleUpdates = LinkedHashMap<String, String>()
            for ((ch, fetched) in results) {
                if (fetched.channelTitle.isNotBlank() && fetched.channelTitle != ch.title) {
                    titleUpdates[ch.username] = fetched.channelTitle
                }
                if (fetched.statusNote.isNotBlank()) {
                    tgChannelNotes[ch.username] = fetched.statusNote
                } else {
                    tgChannelNotes.remove(ch.username)
                }
            }
            if (titleUpdates.isNotEmpty()) {
                val updatedChannels = tgChannels.map { ch ->
                    val t = titleUpdates[ch.username]
                    if (!t.isNullOrBlank()) ch.copy(title = t) else ch
                }
                tgChannels = updatedChannels
                st.tgChannels = updatedChannels
            }

            val incomingPosts = results.flatMap { it.second.posts }
            tgPosts = if (appendOlder) {
                (tgPosts + incomingPosts).distinctBy { "${it.channelUsername}:${it.postId}" }
            } else {
                incomingPosts
            }

            tgOldestPostId = if (targets.size == 1) {
                val newestOldest = results.firstOrNull()?.second?.oldestPostId ?: 0L
                if (newestOldest > 0L) newestOldest else 0L
            } else {
                0L
            }

            tgBusy = false
            tgMsg = if (tgPosts.isEmpty()) {
                val firstNote = results.firstNotNullOfOrNull { it.second.statusNote.takeIf { s -> s.isNotBlank() } }
                firstNote ?: if (query.isBlank()) {
                    "Посты не найдены — откройте канал в Telegram напрямую"
                } else {
                    "По запросу «$query» постов не найдено"
                }
            } else {
                ""
            }
        }
    }

    fun addTelegramChannel(raw: String) {
        when (val parsed = TelegramImporter.parseChannelInput(raw)) {
            is ParsedChannelInput.Error -> {
                tgMsg = parsed.message
            }
            is ParsedChannelInput.Public -> {
                val u = parsed.username
                if (tgChannels.none { it.username == u }) {
                    tgChannels = listOf(TgChannel(username = u)) + tgChannels
                    st.tgChannels = tgChannels
                }
                tgChannelFilter = u
                tgSearchQuery = ""
                tgOldestPostId = 0L
                loadTelegramChannelsFeed(u, "", 0L)
            }
            is ParsedChannelInput.PrivateInvite -> {
                val key = parsed.key
                if (tgChannels.none { it.username == key }) {
                    tgChannels = listOf(
                        TgChannel(
                            username = key,
                            title = "Приватный канал",
                            isPrivate = true,
                            inviteUrl = parsed.inviteUrl
                        )
                    ) + tgChannels
                    st.tgChannels = tgChannels
                }
                tgChannelFilter = key
                tgSearchQuery = ""
                tgPosts = emptyList()
                tgOldestPostId = 0L
                tgChannelNotes[key] = "Приватный канал добавлен! Нажмите «В Telegram», чтобы открыть его и переслать книги через «Поделиться → Шелест»."
                tgMsg = ""
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val label = TelegramImporter.queryFolderName(ctx, treeUri)
        val uriStr = treeUri.toString()
        val updated = (listOf(uriStr to label) + tgFolders.filter { it.first != uriStr })
        tgFolders = updated
        st.tgFolders = updated
        scanSingleFolder(treeUri, label)
    }

    val audioFilesPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            startTgAudioImport(uris, "Файлы")
        }
    }

    // Consume incoming "Поделиться -> Шелест" intents from Telegram
    LaunchedEffect(shareEventTick) {
        if (shareEventTick == 0) return@LaunchedEffect
        val urisSnapshot = sharedUris
        val textSnapshot = sharedText
        onShareConsumed()

        if (urisSnapshot.isNotEmpty()) {
            full = false
            sel = null
            historyOpen = false
            telegramInitialTab = 0
            telegramOpen = true
            startTgAudioImport(urisSnapshot, "Telegram")
        } else if (textSnapshot.isNotBlank()) {
            val asLink = normalizeBookLink(textSnapshot)
            val isTgText = textSnapshot.contains("t.me", ignoreCase = true) ||
                textSnapshot.contains("telegram.me", ignoreCase = true) ||
                textSnapshot.trim().startsWith("@")
            if (isTgText && TelegramImporter.parseChannelInput(textSnapshot) !is ParsedChannelInput.Error) {
                full = false
                sel = null
                historyOpen = false
                telegramInitialTab = 1
                telegramOpen = true
                addTelegramChannel(textSnapshot)
            } else if (asLink != null && YandexBooksClient.isYandexBooksUrl(asLink)) {
                full = false
                sel = null
                historyOpen = false
                telegramOpen = false
                yandexBooksOpen = false
                vkOpen = false
                addYandexBookByLink(asLink)
            } else if (asLink != null && VkAudiobooksClient.isVkUrl(asLink)) {
                full = false
                sel = null
                historyOpen = false
                telegramOpen = false
                yandexBooksOpen = false
                vkOpen = false
                addVkBookByLink(asLink)
            } else if (asLink != null) {
                full = false
                sel = null
                historyOpen = false
                telegramOpen = false
                yandexBooksOpen = false
                        vkOpen = false
                openBookByLink(asLink, addToFavorites = true)
            }
        }
    }

    // Auto-load Telegram channels feed when opening TelegramHubScreen if channels exist and feed is empty
    LaunchedEffect(telegramOpen, tgChannels.size) {
        if (telegramOpen && tgChannels.isNotEmpty() && tgPosts.isEmpty() && !tgBusy) {
            loadTelegramChannelsFeed(tgChannelFilter, tgSearchQuery, 0L)
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim() ?: return@rememberLauncherForActivityResult
        val lower = spoken.lowercase()
        when {
            lower == "пауза" || lower == "стоп" -> c?.pause()
            lower == "продолжить" || lower == "играть" || lower == "воспроизвести" -> c?.play()
            lower.contains("следующая часть") || lower.contains("следующая глава") -> c?.seekToNext()
            lower.contains("предыдущая часть") || lower.contains("предыдущая глава") -> c?.seekToPrevious()
            lower.contains("перемотать назад") -> c?.seekTo((c.currentPosition - st.back * 1000L).coerceAtLeast(0L))
            lower.contains("перемотать вперёд") || lower.contains("перемотать вперед") -> c?.seekTo(c.currentPosition + st.fwd * 1000L)
            else -> {
                val isCycleQuery = lower.contains("цикл") || lower.contains("серия") || lower.contains("серию")
                val cleaned = spoken
                    .replace(
                        Regex("^(найди|покажи|поищи)\\s+(мне\\s+)?(аудиокниги|аудиокнигу|книги|книгу|цикл|серию|серия)?\\s*(с\\s+озвучкой|в\\s+озвучке)?\\s*", RegexOption.IGNORE_CASE),
                        ""
                    )
                    .trim()
                if (cleaned.isNotBlank()) {
                    search(cleaned, if (isCycleQuery) SearchMode.CYCLE else searchMode)
                }
            }
        }
    }

    fun launchVoice() {
        runCatching {
            voiceLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Назовите цикл, книгу, автора или чтеца")
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.bgGradient)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .statusBarsPadding()
            ) {
                val activeDetail = sel
                when {
                    activeDetail != null -> {
                        BookDetailScreen(
                            book = activeDetail,
                            info = selInfo,
                            alts = alts,
                            chapters = selCh,
                            msg = msg,
                            dlMsg = dlMsg,
                            dling = dling,
                            loadingAudio = selLoadingAudio,
                            searchingAlts = searchingAlts,
                            cycleBooks = cycleBooks,
                            loadingCycle = loadingCycle,
                            isFav = activeDetail.url in favUrls,
                            isFragment = selIsFragment,
                            audioNote = selAudioNote,
                            ybConnected = ybCookie.isNotBlank() || ybToken.isNotBlank(),
                            vkConnected = vkCookie.isNotBlank() || vkToken.isNotBlank(),
                            status = if (stv >= 0) st.status(activeDetail.url) else 0,
                            resumeEntry = hist.firstOrNull { it.b.url == activeDetail.url },
                            store = st,
                            onBack = {
                                openJob?.cancel()
                                altSearchJob?.cancel()
                                cycleJob?.cancel()
                                sel = null
                            },
                            onOpenExternal = { openExternal(it) },
                            onFindFullBook = {
                                onlyFullBooks = true
                                st.onlyFullBooks = true
                                val term = st.resolveDisplayTitle(activeDetail.url, activeDetail.title)
                                search(term, SearchMode.BOOK, "Полная версия")
                            },
                            onSearchMoreVoiceovers = {
                                findMoreVoiceovers(activeDetail, selInfo.author.ifBlank { activeDetail.author })
                            },
                            onSearchTerm = { term, modeForTerm -> search(term, modeForTerm) },
                            onPlayChapter = { idx ->
                                playChapters(
                                    activeDetail,
                                    selCh,
                                    selInfo,
                                    idx,
                                    0L,
                                    sourceUrlForReferer = selAudioSourceUrl,
                                    streamReferer = selStreamReferer,
                                    streamCookie = selStreamCookie
                                )
                            },
                            onResume = { e -> resumeEntry(e) },
                            onToggleFav = { toggleFav(activeDetail) },
                            onDownloadAll = { downloadSelectedBook(activeDetail) },
                            onDeleteDl = { deleteSelectedDownloads(activeDetail) },
                            onToggleStatus = { target ->
                                val next = if (st.status(activeDetail.url) == target) 0 else target
                                st.setStatus(activeDetail.url, next)
                                stv++
                                scheduleAutoSync()
                            },
                            onSelectAlt = { alt -> openBook(alt, alts, autoPlay = false, allowAutoSwitch = false, preserveCycle = true) },
                            onOpenCycleBook = { lead, grp -> openBook(lead, grp, autoPlay = false, allowAutoSwitch = true, preserveCycle = true) },
                            onPlayCycleBook = { lead, grp -> openBook(lead, grp, autoPlay = true, allowAutoSwitch = true, preserveCycle = true) },
                            onOpenYandexBooksAuth = { ybAuthError = ""; showYbAuth = true },
                            onOpenVkAuth = { vkAuthError = ""; showVkAuth = true },
                            onDeleteLocalBook = if (activeDetail.url.startsWith("local://")) {
                                {
                                    val id = activeDetail.url.removePrefix("local://")
                                    if (cur?.url == activeDetail.url) {
                                        c?.stop()
                                        cur = null
                                    }
                                    localBooks = st.deleteLocalBook(ctx, id)
                                    favs = st.fav
                                    hist = st.hist
                                    marks = st.marks
                                    sel = null
                                    stv++
                                }
                            } else null
                        )
                    }

                    historyOpen -> {
                        HistoryStatsScreen(
                            totalListenedMs = totalListenedMs,
                            weeklyStats = weeklyStats,
                            hist = hist,
                            favs = favs,
                            stv = stv,
                            msg = msg,
                            store = st,
                            onBack = { historyOpen = false },
                            onResume = { resumeEntry(it, expandPlayer = true) },
                            onClearHistory = { st.hist = emptyList(); hist = emptyList() }
                        )
                    }

                    telegramOpen -> {
                        TelegramHubScreen(
                            initialTab = telegramInitialTab,
                            localBooks = localBooks,
                            tgFolders = tgFolders,
                            tgChannels = tgChannels,
                            tgPosts = tgPosts,
                            tgBusy = tgBusy,
                            tgMsg = tgMsg,
                            tgChannelNotes = tgChannelNotes,
                            tgOldestPostId = tgOldestPostId,
                            selectedChannelFilter = tgChannelFilter,
                            tgSearchQuery = tgSearchQuery,
                            scanOnlyTgDownloads = scanOnlyTgDownloads,
                            onScanOnlyTgDownloadsChange = { scanOnlyTgDownloads = it },
                            onTgSearchQueryChange = { tgSearchQuery = it },
                            onBack = { telegramOpen = false },
                            onAutoScanDevice = { requestMediaStoreScan() },
                            onPickAudioFiles = {
                                audioFilesPickerLauncher.launch(arrayOf("*/*"))
                            },
                            onPickTelegramFolder = {
                                runCatching { folderPickerLauncher.launch(null) }.onFailure {
                                    tgMsg = "Системный выбор папок недоступен — нажмите «Найти в Telegram и памяти» или «Выбрать аудио / ZIP»."
                                }
                            },
                            onRescanFolders = { rescanAllFolders() },
                            onRemoveFolder = { uriStr ->
                                tgFolders = tgFolders.filter { it.first != uriStr }
                                st.tgFolders = tgFolders
                                localBooks = localBooks.filter { it.folderUri != uriStr }
                                st.localBooks = localBooks
                                stv++
                            },
                            onOpenLocalBook = { lb -> openBook(lb.toBook()) },
                            onPlayLocalBook = { lb -> openBook(lb.toBook(), autoPlay = true) },
                            onRenameLocalBook = { id, newT, newAu ->
                                localBooks = st.renameLocalBook(id, newT, newAu)
                                stv++
                            },
                            onDeleteLocalBook = { id ->
                                if (cur?.url == "local://$id") {
                                    c?.stop()
                                    cur = null
                                }
                                localBooks = st.deleteLocalBook(ctx, id)
                                favs = st.fav
                                hist = st.hist
                                marks = st.marks
                                stv++
                            },
                            onAddChannel = { raw -> addTelegramChannel(raw) },
                            onRemoveChannel = { username ->
                                tgChannels = tgChannels.filter { it.username != username }
                                st.tgChannels = tgChannels
                                tgChannelNotes.remove(username)
                                if (tgChannelFilter == username) tgChannelFilter = ""
                                tgPosts = tgPosts.filter { it.channelUsername != username }
                            },
                            onSelectChannelFilter = { f ->
                                tgChannelFilter = f
                                tgOldestPostId = 0L
                                loadTelegramChannelsFeed(f, tgSearchQuery, 0L)
                            },
                            onRefreshChannels = {
                                tgOldestPostId = 0L
                                loadTelegramChannelsFeed(tgChannelFilter, tgSearchQuery, 0L)
                            },
                            onSearchChannels = {
                                tgOldestPostId = 0L
                                loadTelegramChannelsFeed(tgChannelFilter, tgSearchQuery, 0L)
                            },
                            onLoadOlderPosts = {
                                if (tgOldestPostId > 1L) {
                                    loadTelegramChannelsFeed(tgChannelFilter, tgSearchQuery, tgOldestPostId)
                                }
                            },
                            onOpenChannelInTelegram = { ch ->
                                TelegramImporter.openChannelInTelegram(ctx, ch)
                            },
                            onOpenPostInTelegram = { post ->
                                TelegramImporter.openInTelegram(ctx, post.tgDeepLink, post.postUrl)
                            },
                            onPlayDirectPost = { post ->
                                if (post.directAudioUrl.isNotBlank()) {
                                    val b = Book(
                                        title = post.title,
                                        url = post.postUrl,
                                        cover = post.cover,
                                        site = "Telegram · @${post.channelUsername}"
                                    )
                                    playChapters(b, listOf(post.title to post.directAudioUrl), Meta(title = post.title), 0, 0L)
                                    full = true
                                }
                            }
                        )
                    }

                    yandexBooksOpen -> {
                        YandexBooksScreen(
                            ybConnected = ybCookie.isNotBlank() || ybToken.isNotBlank(),
                            ybLogin = ybLogin,
                            ybHasPlus = ybHasPlus,
                            ybSearchQ = ybSearchQ,
                            onYbSearchQChange = { ybSearchQ = it },
                            ybResults = ybResults,
                            ybShelfBooks = ybShelfBooks,
                            ybBusy = ybBusy,
                            ybMsg = ybMsg,
                            favUrls = favUrls,
                            onBack = { yandexBooksOpen = false },
                            onOpenAuth = { ybAuthError = ""; showYbAuth = true },
                            onLogout = {
                                st.clearYandexBooksAccount()
                                ybCookie = ""
                                ybToken = ""
                                ybLogin = ""
                                ybHasPlus = false
                                ybShelfBooks = emptyList()
                                ybMsg = "Вы вышли из аккаунта Яндекс Книг"
                            },
                            onAddByLink = { rawUrl -> addYandexBookByLink(rawUrl) },
                            onSearch = { searchYandexBooks() },
                            onRefreshShelf = { loadYandexBooksShelf() },
                            onOpenBook = { b ->
                                yandexBooksOpen = false
                                openBook(b, listOf(b), autoPlay = false, allowAutoSwitch = false)
                            },
                            onPlayBook = { b ->
                                yandexBooksOpen = false
                                openBook(b, listOf(b), autoPlay = true, allowAutoSwitch = false)
                            },
                            onToggleFav = { toggleFav(it) }
                        )
                    }

                    vkOpen -> {
                        VkAudiobooksScreen(
                            vkConnected = vkCookie.isNotBlank() || vkToken.isNotBlank(),
                            vkLogin = vkLogin,
                            vkSearchQ = vkSearchQ,
                            onVkSearchQChange = { vkSearchQ = it },
                            vkResults = vkResults,
                            vkMyBooks = vkMyBooks,
                            vkBusy = vkBusy,
                            vkMsg = vkMsg,
                            favUrls = favUrls,
                            onBack = { vkOpen = false },
                            onOpenAuth = { vkAuthError = ""; showVkAuth = true },
                            onLogout = {
                                st.clearVkAccount()
                                vkCookie = ""
                                vkToken = ""
                                vkLogin = ""
                                vkUid = 0L
                                vkMyBooks = emptyList()
                                vkMsg = "Вы вышли из аккаунта ВКонтакте"
                            },
                            onAddByLink = { rawUrl -> addVkBookByLink(rawUrl) },
                            onSearch = { searchVkBooks() },
                            onRefreshMy = { loadVkMyBooks() },
                            onOpenBook = { b ->
                                vkOpen = false
                                openBook(b, listOf(b), autoPlay = false, allowAutoSwitch = false)
                            },
                            onPlayBook = { b ->
                                vkOpen = false
                                openBook(b, listOf(b), autoPlay = true, allowAutoSwitch = false)
                            },
                            onToggleFav = { toggleFav(it) }
                        )
                    }

                    else -> when (tab) {
                        0 -> HubHomeScreen(
                            userName = userName,
                            totalListenedMs = totalListenedMs,
                            hist = hist,
                            favs = favs,
                            cur = cur,
                            pos = pos,
                            dur = dur,
                            playing = playing,
                            sleepMinutes = sleep,
                            sleepEndOfChapter = sleepEndChapter,
                            popular = popular,
                            popularLoading = popularLoading,
                            dlSizeBytes = dlSize,
                            activeSourcesCount = SITES.size - off.size,
                            tgBooksCount = localBooks.size,
                            tgChannelsCount = tgChannels.size,
                            ybConnectedLogin = ybLogin,
                            vkConnectedLogin = vkLogin,
                            availableRelease = if (!bannerDismissed) availableRelease else null,
                            store = st,
                            onOpenOtaDialog = { showOtaDialog = true },
                            onDismissOtaBanner = {
                                bannerDismissed = true
                                availableRelease?.let { st.skippedUpdateTag = it.tagName }
                            },
                            onOpenTelegram = { initT ->
                                telegramInitialTab = initT
                                telegramOpen = true
                            },
                            onOpenYandexBooks = { yandexBooksOpen = true },
                            onOpenVk = { vkOpen = true },
                            onOpenSearch = { m ->
                                searchMode = m
                                tab = 1
                            },
                            onOpenSources = { menuInitialSection = 1; tab = 4 },
                            onOpenSettings = { menuInitialSection = 0; tab = 4 },
                            onOpenLibrary = { libraryInitialCat = 0; tab = 3 },
                            onOpenOffline = { libraryInitialCat = 3; tab = 3 },
                            onOpenHistoryStats = { historyOpen = true },
                            onOpenPlayer = { full = true },
                            onResume = { resumeEntry(it) },
                            onToggleCurrentPlay = { if (playing) c?.pause() else c?.play() },
                            onSelectSleep = { m, endCh -> setSleepTimer(m, endCh) },
                            onOpenBook = { openBook(it) },
                            onOpenPopularAll = { openFeed(popular.distinctBy { it.url }, "Популярное и новинки") }
                        )

                        1 -> SearchHubScreen(
                            q = q,
                            onQChange = { q = it },
                            searchMode = searchMode,
                            onSearchModeChange = { nextMode ->
                                searchMode = nextMode
                                if (nextMode != SearchMode.GENRE && showSearchResults && !isFeedView && q.isNotBlank()) {
                                    search(q, nextMode)
                                }
                            },
                            genreFilter = genreFilter,
                            onGenreFilterChange = { genreFilter = it },
                            onRunGenreSearch = { searchByGenre(genreFilter) },
                            onResetGenreFilter = {
                                genreFilter = GenreFilter(fullOnly = onlyFullBooks)
                                showSearchResults = false
                                res.clear()
                            },
                            onlyFullBooks = onlyFullBooks,
                            onOnlyFullBooksChange = { enabled ->
                                onlyFullBooks = enabled
                                st.onlyFullBooks = enabled
                                genreFilter = genreFilter.copy(fullOnly = enabled)
                            },
                            showResults = showSearchResults,
                            resultsTitle = searchHeader,
                            isFeedView = isFeedView,
                            busy = busy,
                            done = done,
                            activeCount = activeSearchCount,
                            filteredOutCount = filteredOutCount,
                            failedSources = failedSources,
                            onRetryFailed = { retryFailedSources() },
                            results = res,
                            msg = msg,
                            queries = queries,
                            pool = pool,
                            recs = recs,
                            favUrls = favUrls,
                            activeSourcesCount = SITES.size - off.size,
                            store = st,
                            onSearch = {
                                val asLink = normalizeBookLink(q)
                                if (asLink != null) {
                                    val isTgLink = (asLink.contains("t.me/", ignoreCase = true) ||
                                        asLink.contains("telegram.me/", ignoreCase = true)) && !isDirectAudioStreamUrl(asLink)
                                    if (isTgLink) {
                                        telegramInitialTab = 1
                                        telegramOpen = true
                                        addTelegramChannel(asLink)
                                    } else {
                                        openBookByLink(asLink, addToFavorites = false)
                                    }
                                } else {
                                    search()
                                }
                            },
                            onResetToCatalog = {
                                searchJob?.cancel()
                                busy = false
                                showSearchResults = false
                            },
                            onVoiceClick = { launchVoice() },
                            onOpenByLinkClick = { showAddLinkDialog = true },
                            onQueryClick = { term, m -> search(term, m) },
                            onGenreClick = { g ->
                                val nextF = genreFilter.copy(mainGenre = g, subgenres = emptySet(), fullOnly = onlyFullBooks)
                                genreFilter = nextF
                                searchMode = SearchMode.GENRE
                                searchByGenre(nextF)
                            },
                            onOpenPopularAll = { openFeed(popular.distinctBy { it.url }, "Популярное и новинки") },
                            onOpenGroup = { lead, grp -> openBook(lead, grp) },
                            onQuickPlayGroup = { lead, grp -> openBook(lead, grp, autoPlay = true) },
                            onToggleFav = { toggleFav(it) },
                            onOpenExternal = { openExternal(it) },
                            onHideRec = { r -> hid = hid + r; st.hidden = hid },
                            onClearQueries = { st.queries = emptyList(); queries = emptyList() }
                        )

                        2 -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ForestGlassCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 24.dp,
                                    brush = skin.nowPlayingGradient,
                                    contentPadding = PaddingValues(24.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Headphones, null, tint = skin.accent, modifier = Modifier.size(52.dp))
                                        Text(
                                            text = "Плеер ждёт книгу",
                                            color = cs.onSurface,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Выберите любую аудиокнигу в поиске или библиотеке, чтобы начать прослушивание.",
                                            color = skin.subtleText,
                                            fontSize = 14.sp,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        GoldenActionButton(
                                            text = "Перейти к поиску",
                                            icon = Icons.Rounded.Search,
                                            onClick = { tab = 1 },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        3 -> LibraryScreen(
                            favs = favs,
                            hist = hist,
                            marks = marks,
                            localBooks = localBooks,
                            stv = stv,
                            initialCat = libraryInitialCat,
                            store = st,
                            onOpenBook = { openBook(it) },
                            onResume = { resumeEntry(it, expandPlayer = true) },
                            onOpenTelegram = {
                                telegramInitialTab = 0
                                telegramOpen = true
                            },
                            onEditMark = { target, newNote ->
                                marks = marks.map { m -> if (m == target) m.copy(note = newNote) else m }
                                st.marks = marks
                            },
                            onDeleteMark = { target ->
                                marks = marks.filter { it != target }
                                st.marks = marks
                            },
                            onClearMarks = { st.marks = emptyList(); marks = emptyList() }
                        )

                        else -> MenuSettingsScreen(
                            initialSection = menuInitialSection,
                            userName = userName,
                            ver = ver,
                            verCode = verCode,
                            upd = upd,
                            availableRelease = availableRelease,
                            otaChecking = otaChecking,
                            autoCheckUpdates = autoCheckUpdates,
                            mode = mode,
                            acc = acc,
                            ts = ts,
                            speed = speed,
                            boostDb = boostDb,
                            skipSilence = skipSilence,
                            voiceClarity = voiceClarity,
                            smartRewindSec = smartRewindSec,
                            back = back,
                            fwd = fwd,
                            wifiOnly = wifiOnly,
                            autoNext = autoNext,
                            autoNextBook = autoNextBook,
                            seriesWatch = seriesWatch,
                            weeklyStats = weeklyStats,
                            sleepFadeOut = sleepFadeOut,
                            shakeExtendSleep = shakeExtendSleep,
                            sleepScheduleEnabled = sleepScheduleEnabled,
                            sleepScheduleStartMin = sleepScheduleStartMin,
                            sleepScheduleEndMin = sleepScheduleEndMin,
                            sleepScheduleDurationMin = sleepScheduleDurationMin,
                            sleepScheduleEndChapter = sleepScheduleEndChapter,
                            sleepScheduleActiveNow = st.isWithinSleepSchedule(),
                            onlyFullBooks = onlyFullBooks,
                            saveQueries = saveQueries,
                            dlSizeBytes = dlSize,
                            dlMsg = dlMsg,
                            backupMsg = backupMsg,
                            syncProvider = syncProvider,
                            syncAuto = syncAuto,
                            syncBusy = syncBusy,
                            syncMsg = syncMsg,
                            lastSyncMs = lastSyncMs,
                            off = off,
                            stat = stat,
                            checkingSources = checkingSources,
                            onUserNameChange = { n ->
                                st.userName = n
                                userName = st.userName
                            },
                            onCheckUpdate = { checkUpdate(silent = false) },
                            onOpenOtaDialog = { showOtaDialog = true },
                            onAutoCheckUpdates = { enabled ->
                                autoCheckUpdates = enabled
                                st.autoCheckUpdates = enabled
                            },
                            onTheme = onTheme,
                            onTextScale = onTs,
                            onSpeedChange = { s ->
                                speed = s
                                st.speed = s
                                c?.setPlaybackSpeed(s)
                            },
                            onBoostChange = { db ->
                                boostDb = db
                                st.boostDb = db
                                syncAudioConfig()
                            },
                            onSkipSilenceChange = { enabled ->
                                skipSilence = enabled
                                st.skipSilence = enabled
                                syncAudioConfig()
                            },
                            onVoiceClarityChange = { enabled ->
                                voiceClarity = enabled
                                st.voiceClarity = enabled
                                syncAudioConfig()
                            },
                            onSmartRewindChange = { sec ->
                                smartRewindSec = sec
                                st.smartRewindSec = sec
                            },
                            onBackSec = {
                                back = it
                                st.back = it
                                syncAudioConfig()
                            },
                            onFwdSec = {
                                fwd = it
                                st.fwd = it
                                syncAudioConfig()
                            },
                            onWifiOnly = { wifiOnly = it; st.wifiOnly = it },
                            onAutoNext = { autoNext = it; st.autoNext = it },
                            onAutoNextBook = { autoNextBook = it; st.autoNextBook = it },
                            onSeriesWatch = {
                                seriesWatch = it
                                st.seriesWatch = it
                                SeriesWatch.schedule(ctx, it)
                            },
                            onSeriesWatchNow = {
                                SeriesWatch.runNow(ctx)
                                msg = "Проверяю серии — итог придёт уведомлением"
                            },
                            onSleepFadeOut = { sleepFadeOut = it; st.sleepFadeOut = it },
                            onShakeExtendSleep = { shakeExtendSleep = it; st.shakeExtendSleep = it },
                            onToggleSleepSchedule = { enabled ->
                                sleepScheduleEnabled = enabled
                                st.sleepScheduleEnabled = enabled
                                sleepManuallyCancelled = false
                            },
                            onSleepScheduleStartChange = { m ->
                                sleepScheduleStartMin = m
                                st.sleepScheduleStartMin = m
                            },
                            onSleepScheduleEndChange = { m ->
                                sleepScheduleEndMin = m
                                st.sleepScheduleEndMin = m
                            },
                            onSleepScheduleDurationChange = { mins, endCh ->
                                sleepScheduleDurationMin = mins
                                sleepScheduleEndChapter = endCh
                                st.sleepScheduleDurationMin = mins
                                st.sleepScheduleEndChapter = endCh
                            },
                            onOnlyFullBooks = { onlyFullBooks = it; st.onlyFullBooks = it },
                            onSaveQueries = { saveQueries = it; st.saveQueries = it },
                            onOpenSyncDialog = {
                                syncDialogError = ""
                                showSyncDialog = true
                            },
                            onSyncNow = { runCloudSync(pullOnly = false, silent = false) },
                            onToggleSyncAuto = { enabled ->
                                syncAuto = enabled
                                st.syncAuto = enabled
                                if (enabled) scheduleAutoSync()
                            },
                            onDisableSync = {
                                st.clearSyncSettings()
                                syncProvider = SyncManager.PROVIDER_NONE
                                lastSyncMs = 0L
                                syncMsg = "Облачная синхронизация отключена"
                            },
                            onExportBackup = {
                                val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                backupExportLauncher.launch("shelest-backup-$stamp.json")
                            },
                            onImportBackup = {
                                backupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onClearDownloads = {
                                File(ctx.filesDir, "dl").deleteRecursively()
                                st.clearAllOfflineMeta()
                                dlMsg = "Все загрузки очищены"
                                stv++
                            },
                            onClearCache = {
                                Net.clearCache()
                                dlMsg = "Кэш очищен"
                            },
                            onCheckSources = { checkSources() },
                            onToggleSite = { name, enabled ->
                                off = if (enabled) off - name else off + name
                                st.off = off
                            }
                        )
                    }
                }
            }

            val showMini = cur != null && !(tab == 0 && sel == null && !historyOpen && !telegramOpen && !yandexBooksOpen && !vkOpen)
            if (showMini) {
                cur?.let { b ->
                    MiniPlayerBar(
                        book = b,
                        displayTitle = st.resolveDisplayTitle(b.url, b.title),
                        subtitle = curInfo.author.ifBlank { b.author.ifBlank { title.ifBlank { b.site } } },
                        progress = if (dur > 0L) pos.toFloat() / dur.toFloat() else 0f,
                        isPlaying = playing,
                        onPlayPause = { if (playing) c?.pause() else c?.play() },
                        onExpand = { full = true }
                    )
                }
            }

            FloatingGlassBottomNav(
                currentTab = tab,
                hasOverlay = sel != null || historyOpen || telegramOpen || yandexBooksOpen || vkOpen,
                isPlaying = playing,
                onSelect = { idx ->
                    if (idx == 2) {
                        when {
                            cur != null -> full = true
                            hist.isNotEmpty() -> resumeEntry(hist.first(), expandPlayer = true)
                            else -> {
                                tab = 2
                                sel = null
                                historyOpen = false
                                telegramOpen = false
                                yandexBooksOpen = false
                        vkOpen = false
                            }
                        }
                    } else {
                        if (idx == 3) libraryInitialCat = 0
                        if (idx == 4) menuInitialSection = 0
                        tab = idx
                        sel = null
                        historyOpen = false
                        telegramOpen = false
                        yandexBooksOpen = false
                        vkOpen = false
                    }
                }
            )
        }

        val playingBook = cur
        if (full && playingBook != null) {
            val resolvedTitle = st.resolveDisplayTitle(playingBook.url, playingBook.title)
            val seriesText = formatSeriesBadge(
                curInfo.series.ifBlank { playingBook.series }.ifBlank { st.bookSeries(playingBook.url) },
                curInfo.seriesNum.ifBlank { playingBook.seriesNum }.ifBlank { st.bookSeriesNum(playingBook.url) }
            )
            FullPlayerScreen(
                book = playingBook,
                displayTitle = resolvedTitle,
                seriesLine = seriesText,
                chapterTitle = title.ifBlank { curCh.getOrNull(curIndex)?.first ?: "" },
                chapters = curCh,
                currentChapterIndex = curIndex,
                author = curInfo.author.ifBlank { playingBook.author }.ifBlank { st.author(playingBook.url) },
                reader = curInfo.reader.ifBlank { playingBook.reader }.ifBlank { st.reader(playingBook.url) },
                pos = pos,
                dur = dur,
                isPlaying = playing,
                speed = speed,
                boostDb = boostDb,
                skipSilence = skipSilence,
                voiceClarity = voiceClarity,
                smartRewindSec = smartRewindSec,
                sleepMinutes = sleep,
                sleepRemainingSec = sleepRemainingSec,
                sleepEndOfChapter = sleepEndChapter,
                sleepFadeOut = sleepFadeOut,
                shakeExtendSleep = shakeExtendSleep,
                sleepScheduleEnabled = sleepScheduleEnabled,
                sleepScheduleStartMin = sleepScheduleStartMin,
                sleepScheduleEndMin = sleepScheduleEndMin,
                sleepScheduleDurationMin = sleepScheduleDurationMin,
                sleepScheduleEndChapter = sleepScheduleEndChapter,
                sleepScheduleActiveNow = st.isWithinSleepSchedule(),
                activeCastDevice = activeCastDevice,
                castDevices = castDevices,
                castScanning = castScanning,
                castStatusMsg = castStatusMsg,
                castPlaying = castPlaying,
                roadMode = roadMode,
                backSec = back,
                fwdSec = fwd,
                bookMarks = marks.filter { it.b.url == playingBook.url },
                onCollapse = { full = false },
                onOpenSettings = {
                    full = false
                    sel = null
                    historyOpen = false
                    telegramOpen = false
                    yandexBooksOpen = false
                        vkOpen = false
                    menuInitialSection = 0
                    tab = 4
                },
                onPlayPause = { if (playing) c?.pause() else c?.play() },
                onSeekTo = { target -> c?.seekTo(target) },
                onSkipBack = { c?.seekTo((c.currentPosition - back * 1000L).coerceAtLeast(0L)) },
                onSkipFwd = { c?.seekTo(c.currentPosition + fwd * 1000L) },
                onPrevChapter = { c?.seekToPrevious() },
                onNextChapter = { c?.seekToNext() },
                onSelectChapter = { idx ->
                    c?.seekTo(idx, 0L)
                    c?.play()
                },
                onSelectSpeed = { s ->
                    speed = s
                    st.speed = s
                    c?.setPlaybackSpeed(s)
                },
                onSelectBoost = { db ->
                    boostDb = db
                    st.boostDb = db
                    syncAudioConfig()
                },
                onToggleSkipSilence = { enabled ->
                    skipSilence = enabled
                    st.skipSilence = enabled
                    syncAudioConfig()
                },
                onToggleVoiceClarity = { enabled ->
                    voiceClarity = enabled
                    st.voiceClarity = enabled
                    syncAudioConfig()
                },
                onSelectSmartRewind = { sec ->
                    smartRewindSec = sec
                    st.smartRewindSec = sec
                },
                onSelectSleep = { m, endCh -> setSleepTimer(m, endCh) },
                onToggleSleepFade = { enabled ->
                    sleepFadeOut = enabled
                    st.sleepFadeOut = enabled
                },
                onToggleShakeExtend = { enabled ->
                    shakeExtendSleep = enabled
                    st.shakeExtendSleep = enabled
                },
                onToggleSleepSchedule = { enabled ->
                    sleepScheduleEnabled = enabled
                    st.sleepScheduleEnabled = enabled
                    sleepManuallyCancelled = false
                },
                onSleepScheduleStartChange = { m ->
                    sleepScheduleStartMin = m
                    st.sleepScheduleStartMin = m
                },
                onSleepScheduleEndChange = { m ->
                    sleepScheduleEndMin = m
                    st.sleepScheduleEndMin = m
                },
                onSleepScheduleDurationChange = { mins, endCh ->
                    sleepScheduleDurationMin = mins
                    sleepScheduleEndChapter = endCh
                    st.sleepScheduleDurationMin = mins
                    st.sleepScheduleEndChapter = endCh
                },
                onScanCastDevices = { scanCastDevices() },
                onCastToDevice = { dev -> castCurrentToDevice(dev) },
                onCastPlayPause = { toggleCastPlayPause() },
                onDisconnectCast = { disconnectCast() },
                onOpenSystemOutput = { CastManager.openSystemOutputSwitcher(ctx) },
                onOpenCastSettings = { CastManager.openCastSettings(ctx) },
                onShareToExternalCast = {
                    val streamUrl = curCh.getOrNull(curIndex)?.second.orEmpty()
                    CastManager.shareStreamToExternalCastApp(ctx, streamUrl, resolvedTitle)
                },
                onToggleRoadMode = { enabled ->
                    roadMode = enabled
                    st.roadMode = enabled
                },
                onAddBookmark = { note = ""; dlg = true },
                onJumpBookmark = { mark ->
                    c?.seekTo(mark.ch.coerceIn(0, (curCh.size - 1).coerceAtLeast(0)), mark.pos)
                    c?.play()
                },
                onDeleteBookmark = { mark ->
                    marks = marks.filter { it != mark }
                    st.marks = marks
                },
                playerErrorMsg = playerError,
                onChooseOtherVoiceover = {
                    full = false
                    openBook(playingBook, alts, autoPlay = false, allowAutoSwitch = false)
                    findMoreVoiceovers(playingBook, curInfo.author.ifBlank { playingBook.author })
                }
            )
        }

        if (dlg) {
            AlertDialog(
                onDismissRequest = { dlg = false },
                containerColor = skin.cardBg,
                title = { Text("Новая закладка", color = cs.onSurface) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Часть ${(c?.currentMediaItemIndex ?: 0) + 1} · ${fmt(c?.currentPosition ?: 0L)}",
                            color = skin.accent,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Цитата", "Важный момент", "Персонаж", "Переслушать").forEach { tag ->
                                ForestChip(
                                    label = tag,
                                    onClick = {
                                        note = if (note.isBlank()) "[$tag] " else "$note [$tag] "
                                    }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            placeholder = { Text("Цитата или комментарий...") },
                            singleLine = false,
                            maxLines = 4
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        cur?.let { b ->
                            marks = listOf(
                                Mark(
                                    b = b.copy(title = st.resolveDisplayTitle(b.url, b.title)),
                                    ch = c?.currentMediaItemIndex ?: 0,
                                    pos = c?.currentPosition ?: 0L,
                                    note = note.trim(),
                                    t = System.currentTimeMillis()
                                )
                            ) + marks
                            st.marks = marks
                            scheduleAutoSync()
                        }
                        dlg = false
                    }) { Text("Сохранить", color = skin.accent) }
                },
                dismissButton = {
                    TextButton(onClick = { dlg = false }) { Text("Отмена", color = skin.subtleText) }
                }
            )
        }

        val otaRel = availableRelease
        if (showOtaDialog && otaRel != null) {
            OtaUpdateDialog(
                currentVersionName = ver,
                release = otaRel,
                phase = otaPhase,
                downloadedBytes = otaDownloadedBytes,
                totalBytes = otaTotalBytes,
                errorMessage = otaError,
                onStartDownload = { startOtaDownload(otaRel) },
                onCancelDownload = {
                    otaDownloadJob?.cancel()
                    otaPhase = OtaPhase.AVAILABLE
                },
                onOpenPermissionSettings = { OtaUpdater.openUnknownSourcesSettings(ctx) },
                onInstallNow = { triggerOtaInstall() },
                onSkipVersion = {
                    st.skippedUpdateTag = otaRel.tagName
                    bannerDismissed = true
                    showOtaDialog = false
                },
                onDismiss = { showOtaDialog = false }
            )
        }

        if (showYbAuth) {
            YandexBooksAuthDialog(
                checking = ybAuthChecking,
                errorMessage = ybAuthError,
                onCredentialsCaptured = { ck, tk -> verifyAndSaveYandexBooksCredentials(ck, tk) },
                onOpenInBrowser = { YandexBooksClient.openOAuthInBrowser(ctx) },
                onDismiss = { showYbAuth = false }
            )
        }

        if (showVkAuth) {
            VkAuthDialog(
                checking = vkAuthChecking,
                errorMessage = vkAuthError,
                onCredentialsCaptured = { ck, tk -> verifyAndSaveVkCredentials(ck, tk) },
                onOpenInBrowser = { VkAudiobooksClient.openOAuthInBrowser(ctx) },
                onDismiss = { showVkAuth = false }
            )
        }

        if (showSyncDialog) {
            CloudSyncSetupDialog(
                initialProvider = syncProvider,
                initialGithubToken = st.syncGithubToken,
                initialWebdavUrl = st.syncWebdavUrl,
                initialWebdavUser = st.syncWebdavUser,
                initialWebdavPass = st.syncWebdavPass,
                syncBusy = syncBusy,
                errorMessage = syncDialogError,
                onOpenUrl = { SyncManager.openExternalUrl(ctx, it) },
                onSaveGithub = { tokenIn ->
                    syncDialogError = ""
                    val prevProv = st.syncProvider
                    val prevTok = st.syncGithubToken
                    val prevGist = st.syncGistId
                    st.syncProvider = SyncManager.PROVIDER_GITHUB_GIST
                    st.syncGithubToken = tokenIn
                    if (prevTok != tokenIn) st.syncGistId = ""
                    syncBusy = true
                    scope.launch {
                        val resSync = SyncManager.syncNow(ctx, st, pullOnly = false)
                        syncBusy = false
                        if (resSync.ok) {
                            syncProvider = SyncManager.PROVIDER_GITHUB_GIST
                            applySyncedStoreToUi()
                            syncMsg = resSync.message
                            showSyncDialog = false
                        } else {
                            st.syncProvider = prevProv
                            st.syncGithubToken = prevTok
                            st.syncGistId = prevGist
                            syncDialogError = resSync.message
                        }
                    }
                },
                onSaveWebdav = { urlIn, userIn, passIn ->
                    syncDialogError = ""
                    val prevProv = st.syncProvider
                    val prevUrl = st.syncWebdavUrl
                    val prevUser = st.syncWebdavUser
                    val prevPass = st.syncWebdavPass
                    st.syncProvider = SyncManager.PROVIDER_WEBDAV
                    st.syncWebdavUrl = urlIn
                    st.syncWebdavUser = userIn
                    st.syncWebdavPass = passIn
                    syncBusy = true
                    scope.launch {
                        val resSync = SyncManager.syncNow(ctx, st, pullOnly = false)
                        syncBusy = false
                        if (resSync.ok) {
                            syncProvider = SyncManager.PROVIDER_WEBDAV
                            applySyncedStoreToUi()
                            syncMsg = resSync.message
                            showSyncDialog = false
                        } else {
                            st.syncProvider = prevProv
                            st.syncWebdavUrl = prevUrl
                            st.syncWebdavUser = prevUser
                            st.syncWebdavPass = prevPass
                            syncDialogError = resSync.message
                        }
                    }
                },
                onDismiss = { showSyncDialog = false }
            )
        }

        if (showAddLinkDialog) {
            AddBookByLinkDialog(
                initialUrl = normalizeBookLink(q) ?: "",
                onConfirm = { urlIn, titleIn, saveFav ->
                    val asLink = normalizeBookLink(urlIn)
                    if (asLink != null && (asLink.contains("t.me/", ignoreCase = true) ||
                            asLink.contains("telegram.me/", ignoreCase = true)) && !isDirectAudioStreamUrl(asLink)
                    ) {
                        telegramInitialTab = 1
                        telegramOpen = true
                        addTelegramChannel(asLink)
                        null
                    } else if (asLink != null && YandexBooksClient.isYandexBooksUrl(asLink)) {
                        addYandexBookByLink(asLink)
                        null
                    } else if (asLink != null && VkAudiobooksClient.isVkUrl(asLink)) {
                        addVkBookByLink(asLink)
                        null
                    } else {
                        openBookByLink(urlIn, titleIn, saveFav)
                    }
                },
                onDismiss = { showAddLinkDialog = false }
            )
        }

        if (showTgImport) {
            TgImportDialog(
                importing = tgImporting,
                copiedCount = tgCopiedCount,
                totalCount = tgTotalCount,
                currentFileName = tgCurrentFile,
                importedBook = tgImportedBook,
                existingBooks = localBooks,
                errorMessage = tgImportError,
                onConfirmNew = { titleIn, authorIn ->
                    tgImportedBook?.let { raw ->
                        val finalized = raw.copy(
                            title = titleIn.trim().ifBlank { raw.title },
                            author = authorIn.trim()
                        )
                        localBooks = st.upsertLocalBook(finalized)
                        tgMsg = "Добавлена книга «${finalized.title}» (${finalized.chapters.size} ч.)"
                        stv++
                    }
                    tgImportedBook = null
                    showTgImport = false
                },
                onMergeInto = { targetId ->
                    tgImportedBook?.let { raw ->
                        localBooks = st.appendChaptersToLocalBook(targetId, raw.chapters)
                        tgMsg = "Добавлено глав: ${raw.chapters.size}"
                        stv++
                    }
                    tgImportedBook = null
                    showTgImport = false
                },
                onPlayNow = { titleIn, authorIn ->
                    tgImportedBook?.let { raw ->
                        val finalized = raw.copy(
                            title = titleIn.trim().ifBlank { raw.title },
                            author = authorIn.trim()
                        )
                        localBooks = st.upsertLocalBook(finalized)
                        stv++
                        tgImportedBook = null
                        showTgImport = false
                        openBook(finalized.toBook(), autoPlay = true)
                    }
                },
                onCancel = {
                    tgImportedBook?.let { raw ->
                        TelegramImporter.deleteLocalBookFiles(ctx, raw.id)
                    }
                    tgImportedBook = null
                    showTgImport = false
                }
            )
        }
    }
}
