@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.audiobooks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fmtDate(ts: Long): String {
    if (ts <= 0L) return ""
    return runCatching {
        SimpleDateFormat("dd.MM, HH:mm", Locale("ru")).format(Date(ts))
    }.getOrDefault("")
}

fun formatSeriesBadge(series: String, num: String): String {
    if (!isValidSeriesName(series)) return ""
    return if (num.isNotBlank()) "Цикл: $series · Книга $num" else "Цикл: $series"
}

private fun genreIcon(genre: String): ImageVector = when {
    genre.contains("Фантастика", true) || genre.contains("Научная", true) -> Icons.Rounded.RocketLaunch
    genre.contains("Фэнтези", true) -> Icons.Rounded.AutoFixHigh
    genre.contains("Детектив", true) -> Icons.Rounded.Search
    genre.contains("Триллер", true) -> Icons.Rounded.Bolt
    genre.contains("Ужас", true) -> Icons.Rounded.NightsStay
    genre.contains("Романтика", true) -> Icons.Rounded.FavoriteBorder
    genre.contains("Историч", true) -> Icons.Rounded.AccountBalance
    genre.contains("Приключ", true) -> Icons.Rounded.Explore
    genre.contains("Психолог", true) -> Icons.Rounded.Psychology
    genre.contains("Саморазв", true) -> Icons.Rounded.SelfImprovement
    genre.contains("Бизнес", true) -> Icons.AutoMirrored.Rounded.TrendingUp
    genre.contains("Биограф", true) -> Icons.Rounded.PersonOutline
    genre.contains("Классик", true) -> Icons.AutoMirrored.Rounded.MenuBook
    genre.contains("Юмор", true) -> Icons.Rounded.SentimentSatisfied
    genre.contains("Детск", true) -> Icons.Rounded.ChildCare
    else -> Icons.Rounded.School
}

/**
 * Screen 1: Main Forest Glass Bento Hub.
 */
@Composable
fun HubHomeScreen(
    userName: String,
    totalListenedMs: Long,
    hist: List<Entry>,
    favs: List<Entry>,
    cur: Book?,
    pos: Long,
    dur: Long,
    playing: Boolean,
    sleepMinutes: Int,
    sleepEndOfChapter: Boolean,
    popular: List<Book>,
    popularLoading: Boolean,
    dlSizeBytes: Long,
    activeSourcesCount: Int,
    tgBooksCount: Int,
    tgChannelsCount: Int,
    ybConnectedLogin: String,
    vkConnectedLogin: String,
    availableRelease: ReleaseInfo?,
    store: Store,
    onOpenOtaDialog: () -> Unit,
    onDismissOtaBanner: () -> Unit,
    onOpenTelegram: (Int) -> Unit,
    onOpenYandexBooks: () -> Unit,
    onOpenVk: () -> Unit,
    onOpenSearch: (SearchMode) -> Unit,
    onOpenSources: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenOffline: () -> Unit,
    onOpenHistoryStats: () -> Unit,
    onOpenPlayer: () -> Unit,
    onResume: (Entry) -> Unit,
    onToggleCurrentPlay: () -> Unit,
    onSelectSleep: (Int, Boolean) -> Unit,
    onOpenBook: (Book) -> Unit,
    onOpenPopularAll: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val libraryCovers = remember(favs, hist, popular.size) {
        (favs.map { it.b.cover } + hist.map { it.b.cover } + popular.map { it.cover })
            .filter { !it.isNullOrBlank() }
            .distinct()
            .take(4)
    }
    val uniqueBooksCount = remember(favs, hist) {
        (favs.map { it.b.url } + hist.map { it.b.url }).distinct().size
    }
    val offlineCount = remember(favs, hist, dlSizeBytes) {
        (favs.map { it.b } + hist.map { it.b }).distinctBy { it.url }.count { store.hasOfflineBook(it.url) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 18.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "Ш Е Л Е С Т",
                showLeaf = true,
                actions = {
                    GlassCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = "Поиск",
                        onClick = { onOpenSearch(SearchMode.ALL) }
                    )
                    GlassCircleButton(
                        icon = Icons.Outlined.Notifications,
                        contentDescription = "Источники",
                        onClick = onOpenSources
                    )
                }
            )
        }

        // User Listening Stats Glass Pill
        item {
            ForestGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                onClick = onOpenHistoryStats
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(skin.accent.copy(alpha = 0.2f))
                            .border(1.dp, skin.accent.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Person, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$userName · ${fmtHoursShort(totalListenedMs)} прослушано",
                        color = cs.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(skin.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.LocalFireDepartment, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // OTA Update Banner when a newer GitHub Release is available
        if (availableRelease != null) {
            item {
                OtaUpdateBanner(
                    release = availableRelease,
                    onOpen = onOpenOtaDialog,
                    onDismiss = onDismissOtaBanner
                )
            }
        }

        // Bento Row 1: Моя библиотека + Поиск & Циклы
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BentoLibraryCard(
                    covers = libraryCovers,
                    countLabel = if (uniqueBooksCount > 0) "Книг: $uniqueBooksCount · Закладки" else "Книги · Закладки · История",
                    onClick = onOpenLibrary,
                    modifier = Modifier.weight(1.12f)
                )
                BentoCatalogCard(
                    onClick = { onOpenSearch(SearchMode.ALL) },
                    modifier = Modifier.weight(0.95f)
                )
            }
        }

        // Bento Row 2: Офлайн-режим + История и статистика
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val dlMb = dlSizeBytes / 1048576
                BentoUtilityCard(
                    title = "Офлайн-\nрежим",
                    subtitle = if (dlMb > 0) "$dlMb МБ в памяти" else "Скачанные книги",
                    icon = Icons.Rounded.Download,
                    badge = if (offlineCount > 0) "$offlineCount кн." else "",
                    onClick = onOpenOffline,
                    modifier = Modifier.weight(1f)
                )
                BentoUtilityCard(
                    title = "История и\nстатистика",
                    subtitle = "Активность · Достижения",
                    icon = Icons.AutoMirrored.Rounded.ShowChart,
                    badge = if (hist.isNotEmpty()) "${hist.size}" else "",
                    onClick = onOpenHistoryStats,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Now Playing / Continue Listening Card
        item {
            val activeBook = cur
            val latest = hist.firstOrNull()
            val entryToShow = when {
                activeBook != null -> Entry(activeBook, latest?.takeIf { it.b.url == activeBook.url }?.ch ?: 0, pos)
                latest != null -> latest
                else -> null
            }

            if (entryToShow != null) {
                val isCurrent = cur?.url == entryToShow.b.url
                val effDur = if (isCurrent && dur > 0L) dur else store.savedDurMs(entryToShow.b.url)
                val effPos = if (isCurrent) pos else entryToShow.pos
                val progress = if (effDur > 0L) (effPos.toFloat() / effDur.toFloat()) else 0.22f
                HubNowPlayingCard(
                    entry = entryToShow.copy(pos = effPos),
                    displayTitle = store.resolveDisplayTitle(entryToShow.b.url, entryToShow.b.title),
                    author = entryToShow.b.author.ifBlank { store.author(entryToShow.b.url) },
                    progress = progress,
                    isPlaying = isCurrent && playing,
                    onPlayClick = {
                        if (isCurrent) onToggleCurrentPlay() else onResume(entryToShow)
                    },
                    onCardClick = {
                        if (isCurrent) onOpenPlayer() else onResume(entryToShow)
                    }
                )
            } else {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    brush = skin.nowPlayingGradient,
                    onClick = { onOpenSearch(SearchMode.ALL) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(skin.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Headphones, null, tint = skin.accent, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Начните прослушивание", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "Точный поиск книг и циклов по $activeSourcesCount сайтам",
                                color = skin.subtleText,
                                fontSize = 12.sp
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = skin.accent)
                    }
                }
            }
        }

        item {
            HubSleepTimerCard(
                sleepMinutes = sleepMinutes,
                sleepEndOfChapter = sleepEndOfChapter,
                onSelectSleep = onSelectSleep
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val tgBadge = when {
                    tgBooksCount > 0 && tgChannelsCount > 0 -> "$tgBooksCount кн. · $tgChannelsCount кан."
                    tgBooksCount > 0 -> "$tgBooksCount кн."
                    tgChannelsCount > 0 -> "$tgChannelsCount кан."
                    else -> "Поделиться · Каналы"
                }
                HubMenuRow(
                    title = "Telegram & Свои книги",
                    leadingIcon = Icons.AutoMirrored.Rounded.Send,
                    trailingIcon = Icons.Rounded.ChevronRight,
                    badge = tgBadge,
                    onClick = { onOpenTelegram(0) }
                )
                HubMenuRow(
                    title = "Яндекс Книги",
                    leadingIcon = Icons.Rounded.AutoStories,
                    trailingIcon = Icons.Rounded.ChevronRight,
                    badge = if (ybConnectedLogin.isNotBlank()) ybConnectedLogin else "Ссылка · Поиск",
                    onClick = onOpenYandexBooks
                )
                HubMenuRow(
                    title = "ВК Аудиокниги",
                    leadingIcon = Icons.Rounded.Headphones,
                    trailingIcon = Icons.Rounded.ChevronRight,
                    badge = if (vkConnectedLogin.isNotBlank()) vkConnectedLogin else "Без входа · Поиск",
                    onClick = onOpenVk
                )
                HubMenuRow(
                    title = "Настройки & Звук",
                    leadingIcon = Icons.Outlined.Settings,
                    trailingIcon = Icons.Rounded.Tune,
                    onClick = onOpenSettings
                )
                HubMenuRow(
                    title = "Источники книг",
                    leadingIcon = Icons.Outlined.FolderOpen,
                    trailingIcon = Icons.Rounded.Dns,
                    badge = "$activeSourcesCount/${SITES.size}",
                    onClick = onOpenSources
                )
            }
        }

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Популярное и новинки",
                        color = cs.onBackground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenPopularAll)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Все", color = skin.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Rounded.ChevronRight, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                    }
                }

                val shelf = popular.distinctBy { it.url }.take(12)
                if (shelf.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shelf) { book ->
                            PopularBookCard(
                                book = book,
                                displayTitle = store.resolveDisplayTitle(book.url, book.title),
                                subtitle = book.author.ifBlank { store.author(book.url).ifBlank { book.site } },
                                onClick = { onOpenBook(book) }
                            )
                        }
                    }
                } else if (popularLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = skin.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Загружаем свежие книги…", color = skin.subtleText, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/**
 * Screen 2: Completely Redesigned Unified Search & Catalog Hub in Forest Glass Bento style.
 * Combines precision Search (with Cycle mode, relevance filtering, cycle bundling) and Catalog seamlessly.
 */
@Composable
fun SearchHubScreen(
    q: String,
    onQChange: (String) -> Unit,
    searchMode: SearchMode,
    onSearchModeChange: (SearchMode) -> Unit,
    genreFilter: GenreFilter,
    onGenreFilterChange: (GenreFilter) -> Unit,
    onRunGenreSearch: () -> Unit,
    onResetGenreFilter: () -> Unit,
    onlyFullBooks: Boolean,
    onOnlyFullBooksChange: (Boolean) -> Unit,
    showResults: Boolean,
    resultsTitle: String,
    isFeedView: Boolean,
    busy: Boolean,
    done: Int,
    activeCount: Int,
    filteredOutCount: Int,
    failedSources: List<Pair<String, String>> = emptyList(),
    onRetryFailed: () -> Unit = {},
    results: List<Book>,
    msg: String,
    queries: List<String>,
    pool: List<String>,
    recs: List<String>,
    favUrls: Set<String>,
    activeSourcesCount: Int,
    store: Store,
    onSearch: () -> Unit,
    onResetToCatalog: () -> Unit,
    onVoiceClick: () -> Unit,
    onOpenByLinkClick: () -> Unit,
    onQueryClick: (String, SearchMode) -> Unit,
    onGenreClick: (String) -> Unit,
    onOpenPopularAll: () -> Unit,
    onOpenGroup: (Book, List<Book>) -> Unit,
    onQuickPlayGroup: (Book, List<Book>) -> Unit,
    onToggleFav: (Book) -> Unit,
    onOpenExternal: (String) -> Unit,
    onHideRec: (String) -> Unit,
    onClearQueries: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    var resultTab by remember(showResults, searchMode) {
        mutableStateOf(if (searchMode == SearchMode.CYCLE && !isFeedView) 1 else 0)
    }
    var sortMode by remember { mutableStateOf(0) } // 0=По точности, 1=По озвучкам, 2=А-Я, 3=По порядку в цикле
    var sortMenu by remember { mutableStateOf(false) }
    var genreBuilderExpanded by remember(searchMode, showResults) {
        mutableStateOf(searchMode == SearchMode.GENRE && !showResults)
    }

    val modeTabs = listOf(SearchMode.ALL, SearchMode.CYCLE, SearchMode.BOOK, SearchMode.PERSON, SearchMode.GENRE)

    val allGroupedRaw = remember(results.size, sortMode, searchMode) {
        val g = groupBooks(results)
        when {
            sortMode == 1 -> g.sortedWith(compareByDescending<List<Book>> { it.size }.thenByDescending { it.first().score })
            sortMode == 2 -> g.sortedBy { store.resolveDisplayTitle(it.first().url, it.first().title).lowercase() }
            sortMode == 3 || searchMode == SearchMode.CYCLE -> g.sortedWith(
                compareBy<List<Book>> { grp ->
                    val lead = grp.first()
                    extractBookOrderNumber(
                        lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) },
                        store.resolveDisplayTitle(lead.url, lead.title),
                        lead.snippet
                    )
                }.thenByDescending { it.first().score }
            )
            else -> g
        }
    }

    val hiddenFragmentsCount = remember(allGroupedRaw, onlyFullBooks, isFeedView) {
        if (!onlyFullBooks || isFeedView) 0
        else allGroupedRaw.count { grp ->
            val lead = grp.first()
            lead.isFragment || store.isFragment(lead.url)
        }
    }

    val groupedAll = remember(allGroupedRaw, onlyFullBooks, isFeedView, searchMode, genreFilter.formatFilter, genreFilter.durationFilter) {
        var list = if (!onlyFullBooks || isFeedView) allGroupedRaw
        else allGroupedRaw.filter { grp ->
            val lead = grp.first()
            !lead.isFragment && !store.isFragment(lead.url)
        }
        if (searchMode == SearchMode.GENRE && !isFeedView) {
            if (genreFilter.formatFilter == 1) {
                list = list.filter { grp ->
                    val lead = grp.first()
                    lead.series.isNotBlank() || store.bookSeries(lead.url).isNotBlank() ||
                        extractBookOrderNumber(lead.seriesNum, lead.title, lead.snippet) < 500.0
                }
            } else if (genreFilter.formatFilter == 2) {
                list = list.filter { grp ->
                    val lead = grp.first()
                    lead.series.isBlank() && store.bookSeries(lead.url).isBlank() &&
                        extractBookOrderNumber(lead.seriesNum, lead.title, lead.snippet) >= 500.0
                }
            }
            if (genreFilter.durationFilter > 0) {
                list = list.filter { grp ->
                    val lead = grp.first()
                    val mins = parseDurationMinutes(lead.dur.ifBlank { store.bookDurStr(lead.url) })
                    if (mins <= 0) true
                    else when (genreFilter.durationFilter) {
                        1 -> mins <= 300
                        2 -> mins in 301..900
                        3 -> mins > 900
                        else -> true
                    }
                }
            }
        }
        list
    }

    val cycleBundles = remember(groupedAll) {
        buildCycleBundles(groupedAll, store)
    }

    val authorMatches = remember(groupedAll, q) {
        val term = foldSearchText(q)
        if (term.isBlank()) emptyList()
        else groupedAll.filter { grp ->
            val lead = grp.first()
            val au = foldSearchText(lead.author.ifBlank { store.author(lead.url) })
            val rd = foldSearchText(lead.reader.ifBlank { store.reader(lead.url) })
            au.contains(term) || rd.contains(term)
        }
    }

    val placeholder = when (searchMode) {
        SearchMode.CYCLE -> "Название цикла (напр., Ведьмак, Древний)..."
        SearchMode.BOOK -> "Название книги..."
        SearchMode.PERSON -> "Имя автора или чтеца..."
        else -> "Книга, цикл, автор или ссылка..."
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 22.dp)
    ) {
        // Unified Forest Glass Header
        item {
            ForestScreenHeader(
                title = if (showResults && isFeedView) resultsTitle else "П О И С К",
                subtitle = if (showResults && !isFeedView) "Режим: ${searchMode.label}" else "$activeSourcesCount активных источников",
                onBack = if (showResults) onResetToCatalog else null,
                showLeaf = !showResults,
                actions = {
                    if (showResults && !isFeedView) {
                        Box {
                            GlassCircleButton(
                                icon = Icons.Rounded.Tune,
                                contentDescription = "Сортировка",
                                highlighted = sortMode > 0,
                                onClick = { sortMenu = true }
                            )
                            DropdownMenu(
                                expanded = sortMenu,
                                onDismissRequest = { sortMenu = false },
                                modifier = Modifier.background(skin.cardBg)
                            ) {
                                listOf("По точности", "По числу озвучек", "По алфавиту (А–Я)", "По порядку в цикле").forEachIndexed { idx, label ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (sortMode == idx) skin.accent else cs.onSurface,
                                                fontWeight = if (sortMode == idx) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = { sortMode = idx; sortMenu = false }
                                    )
                                }
                            }
                        }
                    }
                    GlassCircleButton(
                        icon = Icons.Rounded.AddLink,
                        contentDescription = "Добавить книгу по ссылке",
                        highlighted = false,
                        onClick = onOpenByLinkClick
                    )
                    GlassCircleButton(
                        icon = Icons.Outlined.Mic,
                        contentDescription = "Голосовой поиск",
                        highlighted = true,
                        onClick = onVoiceClick
                    )
                }
            )
        }

        // Hero Forest Glass Search Bento Card
        item {
            ForestGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                brush = skin.nowPlayingGradient,
                highlightBorder = searchMode == SearchMode.CYCLE || searchMode == SearchMode.GENRE,
                contentPadding = PaddingValues(14.dp)
            ) {
                if (searchMode != SearchMode.GENRE) {
                    ShelestSearchPill(
                        value = q,
                        onValueChange = onQChange,
                        onSearch = onSearch,
                        placeholder = placeholder,
                        onVoiceClick = onVoiceClick
                    )
                    Spacer(Modifier.height(10.dp))
                }

                // 5-mode Forest Glass selector: Всё | Циклы | Книги | Авторы | Жанры
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    modeTabs.forEach { m ->
                        val lbl = when (m) {
                            SearchMode.ALL -> "Всё"
                            SearchMode.CYCLE -> "Циклы"
                            SearchMode.BOOK -> "Книги"
                            SearchMode.PERSON -> "Авторы"
                            SearchMode.GENRE -> "Жанры"
                        }
                        ForestChip(
                            label = lbl,
                            selected = searchMode == m,
                            leadingIcon = when (m) {
                                SearchMode.CYCLE -> Icons.AutoMirrored.Rounded.LibraryBooks
                                SearchMode.GENRE -> Icons.Rounded.AutoAwesome
                                else -> null
                            },
                            onClick = {
                                onSearchModeChange(m)
                                if (m == SearchMode.GENRE) genreBuilderExpanded = true
                            }
                        )
                    }
                }

                if (searchMode != SearchMode.GENRE) {
                    val isQueryLink = remember(q) { normalizeBookLink(q) != null }
                    Spacer(Modifier.height(10.dp))
                    GoldenActionButton(
                        text = when {
                            isQueryLink -> "Открыть по ссылке"
                            searchMode == SearchMode.CYCLE -> "Найти цикл"
                            else -> "Найти"
                        },
                        icon = when {
                            isQueryLink -> Icons.Rounded.AddLink
                            searchMode == SearchMode.CYCLE -> Icons.AutoMirrored.Rounded.LibraryBooks
                            else -> Icons.Rounded.Search
                        },
                        onClick = onSearch,
                        modifier = Modifier.fillMaxWidth(),
                        height = 46.dp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ForestChip(
                            label = "По ссылке",
                            selected = isQueryLink,
                            leadingIcon = Icons.Rounded.AddLink,
                            onClick = onOpenByLinkClick
                        )
                        ForestChip(
                            label = "Только полные",
                            selected = onlyFullBooks,
                            leadingIcon = Icons.Rounded.Verified,
                            onClick = { onOnlyFullBooksChange(!onlyFullBooks) }
                        )
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ForestChip(
                            label = if (genreBuilderExpanded) "Скрыть фильтры" else "Настроить жанры",
                            selected = genreBuilderExpanded,
                            leadingIcon = Icons.Rounded.Tune,
                            onClick = { genreBuilderExpanded = !genreBuilderExpanded }
                        )
                        ForestChip(
                            label = "По ссылке",
                            leadingIcon = Icons.Rounded.AddLink,
                            onClick = onOpenByLinkClick
                        )
                        ForestChip(
                            label = "Только полные",
                            selected = onlyFullBooks,
                            leadingIcon = Icons.Rounded.Verified,
                            onClick = { onOnlyFullBooksChange(!onlyFullBooks) }
                        )
                    }
                }
            }
        }

        // Interactive Detailed Genre Builder Card
        if (searchMode == SearchMode.GENRE && genreBuilderExpanded) {
            item {
                GenreSearchBuilderCard(
                    filter = genreFilter,
                    onFilterChange = onGenreFilterChange,
                    onRunGenreSearch = {
                        genreBuilderExpanded = false
                        onRunGenreSearch()
                    },
                    onReset = onResetGenreFilter
                )
            }
        }

        // Live suggestions while typing (only when not currently loading results)
        if (q.trim().length >= 2 && !busy && !showResults) {
            val suggestions = pool.filter { it.contains(q.trim(), true) && !it.equals(q.trim(), true) }.take(6)
            if (suggestions.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.forEach { term ->
                            ForestChip(
                                label = term,
                                leadingIcon = Icons.Rounded.Search,
                                onClick = { onQueryClick(term, searchMode) }
                            )
                        }
                    }
                }
            }
        }

        if (showResults) {
            // Live Search Progress & Precision Noise-Filter Status Card
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (busy) {
                        val total = activeCount.coerceAtLeast(1)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Ищем: $done из $total сайтов",
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Точных: ${groupedAll.size}",
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        LinearProgressIndicator(
                            progress = { (done.toFloat() / total.toFloat()).coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(CircleShape),
                            color = skin.accent,
                            trackColor = skin.cardBorder
                        )
                        if (filteredOutCount > 0) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = "Автофильтр уже отсеял $filteredOutCount нерелевантных записей",
                                color = skin.subtleText,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (groupedAll.isNotEmpty()) Icons.Rounded.Verified else Icons.Rounded.SearchOff,
                                contentDescription = null,
                                tint = skin.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isFeedView) "$resultsTitle (${groupedAll.size})"
                                    else "Найдено точных: ${groupedAll.size}" + if (cycleBundles.isNotEmpty()) " · циклов: ${cycleBundles.size}" else "",
                                    color = cs.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (!isFeedView && (filteredOutCount > 0 || hiddenFragmentsCount > 0)) {
                                    val noteParts = listOfNotNull(
                                        if (hiddenFragmentsCount > 0) "скрыто отрывков: $hiddenFragmentsCount" else null,
                                        if (filteredOutCount > 0) "шума: $filteredOutCount" else null
                                    ).joinToString(" · ")
                                    Text(
                                        text = "Отсеяно: $noteParts",
                                        color = skin.subtleText,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            ForestChip(
                                label = "Каталог",
                                leadingIcon = Icons.Rounded.GridView,
                                onClick = onResetToCatalog
                            )
                        }
                    }
                }
            }

            // Sources that did not answer (timeouts, rate limits, blocks) + retry
            if (!busy && !isFeedView && failedSources.isNotEmpty()) {
                item {
                    var failedExpanded by remember { mutableStateOf(false) }
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = skin.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { failedExpanded = !failedExpanded }
                            ) {
                                Text(
                                    text = "Не ответили источники: ${failedSources.size}",
                                    color = cs.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (failedExpanded) "Нажмите, чтобы свернуть" else "Нажмите, чтобы посмотреть причины",
                                    color = skin.subtleText,
                                    fontSize = 11.sp
                                )
                            }
                            ForestChip(
                                label = "Повторить",
                                leadingIcon = Icons.Rounded.Refresh,
                                onClick = onRetryFailed
                            )
                        }
                        if (failedExpanded) {
                            Spacer(Modifier.height(6.dp))
                            failedSources.forEach { (name, reason) ->
                                Text(
                                    text = "$name — $reason",
                                    color = skin.subtleText,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Results sub-filter pills
            if (!isFeedView && (groupedAll.isNotEmpty() || cycleBundles.isNotEmpty())) {
                item {
                    val resLabels = listOf(
                        "Все (${groupedAll.size})",
                        "Циклы (${cycleBundles.size})",
                        "Книги (${groupedAll.size})",
                        "Авторы (${authorMatches.size})"
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        resLabels.forEachIndexed { idx, label ->
                            ForestChip(
                                label = label,
                                selected = resultTab == idx,
                                onClick = { resultTab = idx }
                            )
                        }
                    }
                }
            }

            // Empty state
            if (groupedAll.isEmpty() && !busy) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(22.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.SearchOff, null, tint = skin.accent, modifier = Modifier.size(42.dp))
                            Text(
                                text = msg.ifBlank { "Точных совпадений не найдено" },
                                color = cs.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (searchMode == SearchMode.CYCLE)
                                    "Попробуйте сократить название цикла до 1–2 ключевых слов или переключиться в режим «Всё»."
                                else
                                    "Лишний шум с сайтов скрыт. Проверьте написание или переключите режим поиска.",
                                color = skin.subtleText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            if (searchMode != SearchMode.ALL) {
                                Spacer(Modifier.height(4.dp))
                                ForestOutlineButton(
                                    text = "Повторить в режиме «Всё»",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = {
                                        onSearchModeChange(SearchMode.ALL)
                                        onQueryClick(q, SearchMode.ALL)
                                    }
                                )
                            }
                        }
                    }
                }
            } else if (resultTab == 1 && !isFeedView) {
                // Dedicated Cycles grouped view!
                if (cycleBundles.isEmpty()) {
                    item {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(18.dp)
                        ) {
                            Text(
                                text = "Сайты не указали явный тег цикла для этих книг, но подходящие книги показаны во вкладке «Все».",
                                color = skin.subtleText,
                                fontSize = 13.sp
                            )
                        }
                    }
                    items(groupedAll) { grp ->
                        val lead = grp.first()
                        val cleanTitle = store.resolveDisplayTitle(lead.url, lead.title)
                        val author = lead.author.ifBlank { store.author(lead.url) }
                        val reader = lead.reader.ifBlank { store.reader(lead.url) }
                        val sub = listOfNotNull(author.ifBlank { null }, if (reader.isNotBlank()) "чит. $reader" else null).joinToString(" · ")
                        val dur = lead.dur.ifBlank { store.bookDurStr(lead.url) }
                        val badge = listOfNotNull(
                            if (grp.size > 1) "${grp.size} озвучки" else lead.site,
                            dur.ifBlank { null }
                        ).joinToString(" · ")
                        ForestSearchResultCard(
                            book = lead,
                            displayTitle = cleanTitle,
                            subtitle = sub,
                            seriesLine = formatSeriesBadge(lead.series.ifBlank { store.bookSeries(lead.url) }, lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) }),
                            badgeLine = badge,
                            isFav = lead.url in favUrls,
                            isFragment = lead.isFragment || store.isFragment(lead.url),
                            onPlayClick = { onQuickPlayGroup(lead, grp) },
                            onOpenCard = { onOpenGroup(lead, grp) },
                            onToggleFav = { onToggleFav(lead) },
                            onOpenSource = { onOpenExternal(lead.url) }
                        )
                    }
                } else {
                    items(cycleBundles) { bundle ->
                        CycleBundleCard(
                            bundle = bundle,
                            store = store,
                            onOpenGroup = onOpenGroup,
                            onQuickPlayGroup = onQuickPlayGroup
                        )
                    }
                }
            } else {
                // If in "Все" tab and we found strong cycle bundles in CYCLE mode, show the top Cycle Bundle first!
                if (resultTab == 0 && !isFeedView && cycleBundles.isNotEmpty() && searchMode == SearchMode.CYCLE) {
                    items(cycleBundles.take(2)) { bundle ->
                        CycleBundleCard(
                            bundle = bundle,
                            store = store,
                            onOpenGroup = onOpenGroup,
                            onQuickPlayGroup = onQuickPlayGroup
                        )
                    }
                }

                val listToShow = when (resultTab) {
                    3 -> if (authorMatches.isNotEmpty()) authorMatches else groupedAll
                    else -> groupedAll
                }
                items(listToShow) { grp ->
                    val lead = grp.first()
                    val cleanTitle = store.resolveDisplayTitle(lead.url, lead.title)
                    val author = lead.author.ifBlank { store.author(lead.url) }
                    val reader = lead.reader.ifBlank { store.reader(lead.url) }
                    val sub = listOfNotNull(
                        author.ifBlank { null },
                        if (reader.isNotBlank()) "чит. $reader" else null
                    ).joinToString(" · ")
                    val dur = lead.dur.ifBlank { store.bookDurStr(lead.url) }
                    val seriesLine = formatSeriesBadge(
                        lead.series.ifBlank { store.bookSeries(lead.url) },
                        lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) }
                    )
                    val badge = listOfNotNull(
                        if (grp.size > 1) "${grp.size} озвучки · ${grp.map { it.site }.distinct().take(2).joinToString()}" else lead.site,
                        dur.ifBlank { null }
                    ).joinToString(" · ")

                    ForestSearchResultCard(
                        book = lead,
                        displayTitle = cleanTitle,
                        subtitle = sub,
                        seriesLine = seriesLine,
                        badgeLine = badge,
                        isFav = lead.url in favUrls,
                        isFragment = lead.isFragment || store.isFragment(lead.url),
                        onPlayClick = { onQuickPlayGroup(lead, grp) },
                        onOpenCard = { onOpenGroup(lead, grp) },
                        onToggleFav = { onToggleFav(lead) },
                        onOpenSource = { onOpenExternal(lead.url) }
                    )
                }
            }
        } else {
            // Catalog & Discovery View (Unified Forest Glass Bento)

            // Quick Bento discovery pair: Популярное & Новинки + Поиск по циклу
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ForestGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .height(104.dp),
                        cornerRadius = 20.dp,
                        brush = skin.catalogBentoGradient,
                        highlightBorder = true,
                        onClick = onOpenPopularAll
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            Column {
                                Text("Популярное", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("Свежие книги", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                            }
                        }
                    }
                    ForestGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .height(104.dp),
                        cornerRadius = 20.dp,
                        brush = skin.libraryBentoGradient,
                        onClick = { onSearchModeChange(SearchMode.CYCLE) }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.LibraryBooks, null, tint = skin.accent, modifier = Modifier.size(22.dp))
                            Column {
                                Text("Режим циклов", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("Книги по порядку", color = skin.subtleText, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            // Recent search queries
            if (queries.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Недавний поиск", color = cs.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("Очистить", color = skin.subtleText, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onClearQueries))
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            queries.take(8).forEach { term ->
                                ForestChip(
                                    label = term,
                                    leadingIcon = Icons.Rounded.History,
                                    onClick = { onQueryClick(term, searchMode) }
                                )
                            }
                        }
                    }
                }
            }

            // Personal recommendations
            if (recs.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Для вас", color = cs.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recs.forEach { term ->
                                ForestChip(
                                    label = term,
                                    onClick = { onQueryClick(term, SearchMode.ALL) },
                                    onRemove = { onHideRec(term) }
                                )
                            }
                        }
                    }
                }
            }

            // Smart tags
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Тематики", color = cs.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SMART_TAGS.forEach { tag ->
                            ForestChip(
                                label = tag,
                                leadingIcon = Icons.Rounded.AutoAwesome,
                                onClick = { onQueryClick(tag, SearchMode.GENRE) }
                            )
                        }
                    }
                }
            }

            // Genres Bento Grid (with subgenre counts + detailed builder trigger)
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Жанры и поджанры",
                        color = cs.onBackground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Подробный фильтр",
                        color = skin.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            onSearchModeChange(SearchMode.GENRE)
                            genreBuilderExpanded = true
                        }
                    )
                }
            }

            items(GENRE_CATEGORIES.chunked(2)) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { cat ->
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            onClick = {
                                onGenreClick(cat.name)
                                genreBuilderExpanded = true
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(skin.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(genreIcon(cat.name), null, tint = skin.accent, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = cat.name,
                                        color = cs.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 15.sp
                                    )
                                    Text(
                                        text = "${cat.subgenres.size} поджанров",
                                        color = skin.subtleText,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (row.size < 2) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * Screen 3: Book & Cycle Detail Screen — unified Forest Glass Bento style.
 */
@Composable
fun BookDetailScreen(
    book: Book,
    info: Meta,
    alts: List<Book>,
    chapters: List<Pair<String, String>>,
    msg: String,
    dlMsg: String,
    dling: Boolean,
    loadingAudio: Boolean,
    searchingAlts: Boolean,
    cycleBooks: List<List<Book>>,
    loadingCycle: Boolean,
    isFav: Boolean,
    isFragment: Boolean,
    audioNote: String = "",
    ybConnected: Boolean,
    vkConnected: Boolean,
    status: Int,
    resumeEntry: Entry?,
    store: Store,
    onBack: () -> Unit,
    onOpenExternal: (String) -> Unit,
    onFindFullBook: () -> Unit,
    onSearchMoreVoiceovers: () -> Unit,
    onSearchTerm: (String, SearchMode) -> Unit,
    onPlayChapter: (Int) -> Unit,
    onResume: (Entry) -> Unit,
    onToggleFav: () -> Unit,
    onDownloadAll: () -> Unit,
    onDeleteDl: () -> Unit,
    onToggleStatus: (Int) -> Unit,
    onSelectAlt: (Book) -> Unit,
    onOpenCycleBook: (Book, List<Book>) -> Unit,
    onPlayCycleBook: (Book, List<Book>) -> Unit,
    onOpenYandexBooksAuth: () -> Unit,
    onOpenVkAuth: () -> Unit,
    onDeleteLocalBook: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val cleanTitle = remember(book.url, book.title, info.title) {
        when {
            isHumanReadableTitle(info.title) -> info.title
            else -> store.resolveDisplayTitle(book.url, book.title)
        }
    }
    val cleanAuthor = remember(info.author, book.author, book.url) {
        info.author.ifBlank { book.author }.ifBlank { store.author(book.url) }
    }
    val cleanReader = remember(info.reader, book.reader, book.url) {
        info.reader.ifBlank { book.reader }.ifBlank { store.reader(book.url) }
    }
    val cleanSeries = remember(info.series, book.series, book.url) {
        info.series.takeIf { isValidSeriesName(it) }
            ?: book.series.takeIf { isValidSeriesName(it) }
            ?: store.bookSeries(book.url)
    }
    val cleanSeriesNum = remember(info.seriesNum, book.seriesNum, book.url) {
        info.seriesNum.ifBlank { book.seriesNum }.ifBlank { store.bookSeriesNum(book.url) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "Аудиокнига",
                subtitle = book.site,
                onBack = onBack,
                actions = {
                    GlassCircleButton(
                        icon = if (isFav) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Избранное",
                        highlighted = isFav,
                        onClick = onToggleFav
                    )
                    if (!book.url.startsWith("local://")) {
                        GlassCircleButton(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Открыть источник",
                            onClick = { onOpenExternal(book.url) }
                        )
                    }
                }
            )
        }

        // Hero Book Forest Glass Card
        item {
            ForestGlassCard(
                modifier = Modifier.fillMaxWidth(),
                brush = skin.nowPlayingGradient,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    BookCover(
                        url = book.cover,
                        title = cleanTitle,
                        modifier = Modifier.size(104.dp, 146.dp),
                        cornerRadius = 15.dp
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = cleanTitle,
                            color = cs.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 22.sp
                        )
                        if (cleanAuthor.isNotBlank()) {
                            Text(
                                text = cleanAuthor,
                                color = skin.accent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { onSearchTerm(cleanAuthor, SearchMode.PERSON) }
                            )
                        }
                        if (cleanReader.isNotBlank()) {
                            Text(
                                text = "Читает: $cleanReader",
                                color = cs.onSurface.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                modifier = Modifier.clickable { onSearchTerm(cleanReader, SearchMode.PERSON) }
                            )
                        }
                        val metaParts = listOfNotNull(
                            if (cleanSeriesNum.isNotBlank()) "Книга $cleanSeriesNum" else null,
                            info.dur.ifBlank { book.dur }.ifBlank { null },
                            if (chapters.isNotEmpty()) "${chapters.size} ч." else null
                        )
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                color = skin.subtleText,
                                fontSize = 12.sp
                            )
                        }
                        if (info.genre.isNotBlank()) {
                            Text(info.genre, color = skin.subtleText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (resumeEntry != null) {
                    GoldenActionButton(
                        text = "Продолжить · ${fmt(resumeEntry.pos)}",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = { onResume(resumeEntry) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val btnText = when {
                        chapters.isNotEmpty() -> "Слушать"
                        loadingAudio -> "Поиск аудио…"
                        else -> "Озвучка недоступна"
                    }
                    GoldenActionButton(
                        text = btnText,
                        icon = Icons.Rounded.PlayArrow,
                        enabled = chapters.isNotEmpty(),
                        onClick = { if (chapters.isNotEmpty()) onPlayChapter(0) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Яндекс Книги sign-in card when viewing a Yandex Books item without login
        if (YandexBooksClient.isYandexBooksUrl(book.url) && !ybConnected) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    highlightBorder = true,
                    brush = skin.libraryBentoGradient,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.accentGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoStories, null, tint = Color(0xFF141006), modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Аккаунт Яндекс Книг",
                                color = cs.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Войдите в Яндекс Книги для доступа к вашей полке — либо сразу нажимайте «Слушать», Шелест уже подобрал доступные главы для плеера.",
                                color = skin.subtleText,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    ForestOutlineButton(
                        text = "Войти в Яндекс Книги",
                        icon = Icons.Rounded.Login,
                        onClick = onOpenYandexBooksAuth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Optional VK sign-in card when viewing a VK item without VK auth
        if (VkAudiobooksClient.isVkUrl(book.url) && !vkConnected) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    brush = skin.libraryBentoGradient,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.accentGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Headphones, null, tint = Color(0xFF141006), modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ВКонтакте (вход необязателен)",
                                color = cs.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Книга уже готова к прослушиванию в плеере. При желании можно войти в ВК, чтобы открыть ваши аудиозаписи и плейлисты.",
                                color = skin.subtleText,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    ForestOutlineButton(
                        text = "Войти в ВКонтакте",
                        icon = Icons.Rounded.Login,
                        onClick = onOpenVkAuth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Prominent Alternative Voiceovers Card whenever audio is unavailable, fragment, or searching/has other readers
        val audioUnavailable = !loadingAudio && chapters.isEmpty() && !book.url.startsWith("local://")
        if ((audioUnavailable || isFragment || searchingAlts || alts.size > 1) && !book.url.startsWith("local://")) {
            item {
                AlternativeVoiceoversCard(
                    currentBook = book,
                    alts = alts,
                    audioUnavailable = audioUnavailable,
                    isFragment = isFragment,
                    searchingAlts = searchingAlts,
                    store = store,
                    reason = audioNote,
                    onSelectAlt = onSelectAlt,
                    onSearchMoreVoiceovers = onSearchMoreVoiceovers,
                    onManualSearch = onFindFullBook
                )
            }
        }

        // Full-book confirmation strip when audio IS available and full
        if (!isFragment && chapters.isNotEmpty()) {
            item {
                val isLocal = book.url.startsWith("local://")
                val isHls = chapters.any { it.second.contains(".m3u8", ignoreCase = true) }
                val label = when {
                    isLocal -> "${book.site} · Офлайн · ${chapters.size} ${if (chapters.size == 1) "файл" else "частей"}"
                    isHls -> "Полная книга · Потоковое аудио"
                    else -> "Полная книга · ${chapters.size} ${if (chapters.size == 1) "файл" else "частей"}"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = skin.accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, skin.accent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Verified, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                        Text(
                            text = label,
                            color = skin.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isLocal) {
                            Text(
                                text = "Другая озвучка",
                                color = cs.onSurface.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(onClick = onSearchMoreVoiceovers)
                            )
                        }
                    }
                }
            }
        }

        // Dedicated Cycle In-Order Section (shows Book 1, Book 2, Book 3... strictly in order!)
        if (cleanSeries.isNotBlank()) {
            item {
                CycleOrderSection(
                    seriesName = cleanSeries,
                    currentBookUrl = book.url,
                    currentBookTitle = cleanTitle,
                    cycleBooks = cycleBooks,
                    loadingCycle = loadingCycle,
                    store = store,
                    onOpenCycleBook = onOpenCycleBook,
                    onPlayCycleBook = onPlayCycleBook,
                    onOpenFullCycleSearch = { onSearchTerm(cleanSeries, SearchMode.CYCLE) }
                )
            }
        }

        // Unified Forest Chips for Status, Voiceover & Offline
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ForestChip(
                        label = if (isFav) "В избранном" else "В избранное",
                        selected = isFav,
                        leadingIcon = if (isFav) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                        onClick = onToggleFav
                    )
                    if (!book.url.startsWith("local://")) {
                        ForestChip(
                            label = if (searchingAlts) "Ищу озвучки…" else "Другие озвучки",
                            enabled = !searchingAlts,
                            leadingIcon = Icons.Rounded.RecordVoiceOver,
                            onClick = onSearchMoreVoiceovers
                        )
                        ForestChip(
                            label = if (dling) "Загрузка…" else "Офлайн",
                            enabled = !dling && chapters.isNotEmpty(),
                            leadingIcon = Icons.Rounded.Download,
                            onClick = onDownloadAll
                        )
                        if (chapters.any { store.local(it.second) != null }) {
                            ForestChip(
                                label = "Удалить файлы",
                                leadingIcon = Icons.Rounded.DeleteOutline,
                                onClick = onDeleteDl
                            )
                        }
                    } else if (onDeleteLocalBook != null) {
                        ForestChip(
                            label = "Удалить книгу",
                            leadingIcon = Icons.Rounded.DeleteOutline,
                            onClick = onDeleteLocalBook
                        )
                    }
                    ForestChip(
                        label = "Прослушано",
                        selected = status == 1,
                        leadingIcon = Icons.Rounded.CheckCircle,
                        onClick = { onToggleStatus(1) }
                    )
                    ForestChip(
                        label = "Отложить",
                        selected = status == 2,
                        leadingIcon = Icons.Rounded.Schedule,
                        onClick = { onToggleStatus(2) }
                    )
                }
                if (dlMsg.isNotBlank()) {
                    Text(dlMsg, color = skin.accent, fontSize = 12.sp)
                }
            }
        }

        if (info.desc.isNotBlank()) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = info.desc,
                        color = cs.onSurface.copy(alpha = 0.86f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }
        }

        if (msg.isNotBlank()) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (msg.contains("Ищу") || msg.contains("Загружаю")) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                        }
                        Text(msg, color = skin.subtleText, fontSize = 13.sp)
                    }
                }
            }
        }

        if (chapters.isNotEmpty()) {
            item {
                Text(
                    text = "Главы и части (${chapters.size})",
                    color = cs.onBackground,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            itemsIndexed(chapters) { idx, part ->
                val isOffline = book.url.startsWith("local://") || store.local(part.second) != null
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = { onPlayChapter(idx) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(skin.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = part.first,
                            color = cs.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (isOffline) {
                            Icon(Icons.Rounded.DownloadDone, "Офлайн", tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Screen 4: Моя библиотека — unified Forest Glass Bento style.
 */
@Composable
fun LibraryScreen(
    favs: List<Entry>,
    hist: List<Entry>,
    marks: List<Mark>,
    localBooks: List<LocalBook>,
    stv: Int,
    initialCat: Int,
    store: Store,
    onOpenBook: (Book) -> Unit,
    onResume: (Entry) -> Unit,
    onOpenTelegram: () -> Unit,
    onEditMark: (Mark, String) -> Unit,
    onDeleteMark: (Mark) -> Unit,
    onClearMarks: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val clipboard = LocalClipboardManager.current
    var libQ by remember { mutableStateOf("") }
    var libCat by remember(initialCat) { mutableStateOf(initialCat) }
    var sortByTitle by remember { mutableStateOf(false) }
    var editingMark by remember { mutableStateOf<Mark?>(null) }
    var editMarkDraft by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }

    val cats = listOf("Все", "В процессе", "Избранное", "Загрузки", "Telegram", "Закладки", "По циклам", "Прослушано", "Отложено", "Не прослушано")

    val allUniqueBooks = remember(favs, hist, localBooks, stv, sortByTitle) {
        val list = (localBooks.map { it.toBook() } + favs.map { it.b } + hist.map { it.b }).distinctBy { it.url }
        if (sortByTitle) list.sortedBy { store.resolveDisplayTitle(it.url, it.title).lowercase() } else list
    }
    val offlineCount = remember(allUniqueBooks, stv) {
        allUniqueBooks.count { store.hasOfflineBook(it.url) }
    }

    fun matches(b: Book): Boolean {
        if (libQ.isBlank()) return true
        val term = libQ.trim()
        val display = store.resolveDisplayTitle(b.url, b.title)
        return display.contains(term, true) ||
            b.author.ifBlank { store.author(b.url) }.contains(term, true) ||
            b.series.ifBlank { store.bookSeries(b.url) }.contains(term, true) ||
            b.site.contains(term, true)
    }

    fun progressFor(e: Entry): Float {
        val d = store.savedDurMs(e.b.url)
        return if (d > 0L) (e.pos.toFloat() / d.toFloat()).coerceIn(0.02f, 1f) else 0.15f
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "Б И Б Л И О Т Е К А",
                showLeaf = true,
                actions = {
                    ForestChip(
                        label = "Telegram",
                        leadingIcon = Icons.AutoMirrored.Rounded.Send,
                        onClick = onOpenTelegram
                    )
                    ForestChip(
                        label = if (sortByTitle) "А–Я" else "Новые",
                        selected = sortByTitle,
                        onClick = { sortByTitle = !sortByTitle }
                    )
                }
            )
        }

        // Bento summary strip matching the Hub aesthetic
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ForestBentoStatTile("Всего", "${allUniqueBooks.size}", Icons.AutoMirrored.Rounded.MenuBook, Modifier.weight(1f))
                ForestBentoStatTile("Избранное", "${favs.size}", Icons.Rounded.Star, Modifier.weight(1f))
                ForestBentoStatTile("Офлайн", "$offlineCount", Icons.Rounded.DownloadDone, Modifier.weight(1f))
            }
        }

        item {
            ShelestSearchPill(
                value = libQ,
                onValueChange = { libQ = it },
                onSearch = {},
                placeholder = "Поиск по книгам и циклам...",
                showClearButton = true
            )
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                cats.forEachIndexed { i, label ->
                    ForestChip(
                        label = label,
                        selected = libCat == i,
                        onClick = { libCat = i }
                    )
                }
            }
        }

        if (allUniqueBooks.isEmpty() && marks.isEmpty()) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(22.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = skin.accent, modifier = Modifier.size(38.dp))
                        Text("Библиотека пока пуста", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            "Откройте любую аудиокнигу и добавьте её в избранное или начните прослушивание.",
                            color = skin.subtleText,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        if (libCat == 0 || libCat == 1) {
            val hList = hist.filter { matches(it.b) }.let {
                if (sortByTitle) it.sortedBy { e -> store.resolveDisplayTitle(e.b.url, e.b.title).lowercase() } else it
            }
            if (hList.isNotEmpty()) {
                item { Text("В процессе (${hList.size})", color = cs.onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                items(hList) { e ->
                    LibraryBookRow(
                        book = e.b,
                        displayTitle = store.resolveDisplayTitle(e.b.url, e.b.title),
                        subtitle = e.b.author.ifBlank { store.author(e.b.url).ifBlank { e.b.site } },
                        seriesLine = formatSeriesBadge(e.b.series.ifBlank { store.bookSeries(e.b.url) }, e.b.seriesNum.ifBlank { store.bookSeriesNum(e.b.url) }),
                        accentSub = "Часть ${e.ch + 1} · ${fmt(e.pos)}",
                        progressFraction = progressFor(e),
                        isOffline = store.hasOfflineBook(e.b.url),
                        onClick = { onResume(e) }
                    )
                }
            }
        }

        if (libCat == 0 || libCat == 2) {
            val fList = favs.filter { matches(it.b) }.let {
                if (sortByTitle) it.sortedBy { e -> store.resolveDisplayTitle(e.b.url, e.b.title).lowercase() } else it
            }
            if (fList.isNotEmpty()) {
                item { Text("Избранное (${fList.size})", color = cs.onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                items(fList) { e ->
                    LibraryBookRow(
                        book = e.b,
                        displayTitle = store.resolveDisplayTitle(e.b.url, e.b.title),
                        subtitle = e.b.author.ifBlank { store.author(e.b.url).ifBlank { e.b.site } },
                        seriesLine = formatSeriesBadge(e.b.series.ifBlank { store.bookSeries(e.b.url) }, e.b.seriesNum.ifBlank { store.bookSeriesNum(e.b.url) }),
                        accentSub = "Избранное",
                        isOffline = store.hasOfflineBook(e.b.url),
                        onClick = { onOpenBook(e.b) }
                    )
                }
            }
        }

        if (libCat == 3) {
            val downloaded = allUniqueBooks.filter { matches(it) && store.hasOfflineBook(it.url) }
            if (downloaded.isEmpty()) {
                item { Text("Нет скачанных офлайн-книг. Откройте книгу и нажмите «Офлайн».", color = skin.subtleText, fontSize = 13.sp) }
            } else {
                items(downloaded) { b ->
                    LibraryBookRow(
                        book = b,
                        displayTitle = store.resolveDisplayTitle(b.url, b.title),
                        subtitle = b.author.ifBlank { store.author(b.url).ifBlank { b.site } },
                        seriesLine = formatSeriesBadge(b.series.ifBlank { store.bookSeries(b.url) }, b.seriesNum.ifBlank { store.bookSeriesNum(b.url) }),
                        accentSub = "Доступно без интернета",
                        isOffline = true,
                        onClick = { onOpenBook(b) }
                    )
                }
            }
        }

        if (libCat == 0 || libCat == 4) {
            val tgList = localBooks.map { it.toBook() }.filter { matches(it) }.let {
                if (sortByTitle) it.sortedBy { b -> b.title.lowercase() } else it
            }
            if (tgList.isNotEmpty()) {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Telegram и свои книги (${tgList.size})", color = cs.onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("Добавить", color = skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenTelegram))
                    }
                }
                items(tgList) { b ->
                    val lb = localBooks.firstOrNull { "local://${it.id}" == b.url }
                    val partsLabel = lb?.let { "${it.chapters.size} ч." } ?: ""
                    LibraryBookRow(
                        book = b,
                        displayTitle = b.title,
                        subtitle = listOfNotNull(b.author.ifBlank { null }, b.site).joinToString(" · "),
                        accentSub = listOfNotNull(partsLabel.ifBlank { null }, b.dur.ifBlank { null }).joinToString(" · ").ifBlank { "Доступно офлайн" },
                        isOffline = true,
                        onClick = { onOpenBook(b) }
                    )
                }
            } else if (libCat == 4) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(18.dp),
                        onClick = onOpenTelegram
                    ) {
                        Text("Нет книг из Telegram", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Нажмите сюда, чтобы подключить папку Telegram, выбрать аудиофайлы или добавить каналы.",
                            color = skin.subtleText,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // Dedicated Cycle Folders view ("По циклам")
        if (libCat == 6) {
            val matching = allUniqueBooks.filter { matches(it) }
            val byCycle = LinkedHashMap<String, Pair<String, MutableList<Book>>>()
            val standalone = mutableListOf<Book>()
            for (b in matching) {
                val ser = b.series.ifBlank { store.bookSeries(b.url) }
                if (isValidSeriesName(ser)) {
                    val key = foldSearchText(ser)
                    val bucket = byCycle.getOrPut(key) { ser to mutableListOf() }
                    bucket.second.add(b)
                } else {
                    standalone.add(b)
                }
            }
            val cycleEntries = byCycle.values.map { (name, list) ->
                val ordered = list.sortedWith(
                    compareBy<Book> { b ->
                        extractBookOrderNumber(
                            b.seriesNum.ifBlank { store.bookSeriesNum(b.url) },
                            store.resolveDisplayTitle(b.url, b.title),
                            b.snippet
                        )
                    }.thenBy { store.resolveDisplayTitle(it.url, it.title).lowercase() }
                )
                name to ordered
            }.sortedByDescending { it.second.size }

            if (cycleEntries.isEmpty() && standalone.isEmpty()) {
                item { Text("В библиотеке пока нет книг по циклам.", color = skin.subtleText, fontSize = 13.sp) }
            } else {
                if (cycleEntries.isNotEmpty()) {
                    item {
                        Text(
                            text = "Циклы в библиотеке (${cycleEntries.size})",
                            color = cs.onBackground,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                    items(cycleEntries) { (cycleName, orderedBooks) ->
                        LibraryCycleFolderCard(
                            cycleName = cycleName,
                            books = orderedBooks,
                            store = store,
                            onOpenBook = onOpenBook
                        )
                    }
                }
                if (standalone.isNotEmpty()) {
                    item {
                        Text(
                            text = "Вне циклов (${standalone.size})",
                            color = cs.onBackground,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                    items(standalone) { b ->
                        LibraryBookRow(
                            book = b,
                            displayTitle = store.resolveDisplayTitle(b.url, b.title),
                            subtitle = b.author.ifBlank { store.author(b.url).ifBlank { b.site } },
                            isOffline = store.hasOfflineBook(b.url),
                            onClick = { onOpenBook(b) }
                        )
                    }
                }
            }
        }

        if (libCat in 7..9) {
            val targetStatus = when (libCat) {
                7 -> 1
                8 -> 2
                else -> 0
            }
            val filtered = allUniqueBooks.filter { stv >= 0 && matches(it) && store.status(it.url) == targetStatus }
            if (filtered.isEmpty()) {
                item { Text("В этой категории пока нет книг.", color = skin.subtleText, fontSize = 13.sp) }
            } else {
                items(filtered) { b ->
                    LibraryBookRow(
                        book = b,
                        displayTitle = store.resolveDisplayTitle(b.url, b.title),
                        subtitle = b.author.ifBlank { store.author(b.url).ifBlank { b.site } },
                        seriesLine = formatSeriesBadge(b.series.ifBlank { store.bookSeries(b.url) }, b.seriesNum.ifBlank { store.bookSeriesNum(b.url) }),
                        isOffline = store.hasOfflineBook(b.url),
                        onClick = { onOpenBook(b) }
                    )
                }
            }
        }

        if ((libCat == 0 || libCat == 5) && marks.isNotEmpty()) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Закладки и цитаты (${marks.size})", color = cs.onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (copiedNotice) {
                        Text("Скопировано ✓", color = skin.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 10.dp))
                    }
                    Text("Очистить", color = skin.subtleText, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onClearMarks))
                }
            }
            items(marks.filter { matches(it.b) }) { m ->
                val cleanT = store.resolveDisplayTitle(m.b.url, m.b.title)
                BookmarkQuoteCard(
                    mark = m,
                    displayTitle = cleanT,
                    dateStr = fmtDate(m.t),
                    onJump = { onResume(Entry(m.b, m.ch, m.pos)) },
                    onCopy = {
                        val txt = buildString {
                            append(cleanT)
                            append(" — Часть ${m.ch + 1}, ${fmt(m.pos)}")
                            if (m.note.isNotBlank()) append("\n${m.note}")
                        }
                        clipboard.setText(AnnotatedString(txt))
                        copiedNotice = true
                    },
                    onEdit = {
                        editingMark = m
                        editMarkDraft = m.note
                    },
                    onDelete = { onDeleteMark(m) }
                )
            }
        }
    }

    val toEdit = editingMark
    if (toEdit != null) {
        AlertDialog(
            onDismissRequest = { editingMark = null },
            containerColor = skin.cardBg,
            title = { Text("Редактировать заметку", color = cs.onSurface) },
            text = {
                OutlinedTextField(
                    value = editMarkDraft,
                    onValueChange = { editMarkDraft = it },
                    placeholder = { Text("Цитата или заметка...") },
                    maxLines = 4
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onEditMark(toEdit, editMarkDraft.trim())
                    editingMark = null
                }) { Text("Сохранить", color = skin.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingMark = null }) { Text("Отмена", color = skin.subtleText) }
            }
        )
    }
}

/**
 * Screen 5: History & Statistics — unified Forest Glass Bento style.
 */
@Composable
fun HistoryStatsScreen(
    totalListenedMs: Long,
    weeklyStats: List<DayListenStat>,
    hist: List<Entry>,
    favs: List<Entry>,
    stv: Int,
    msg: String,
    store: Store,
    onBack: () -> Unit,
    onResume: (Entry) -> Unit,
    onClearHistory: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val finishedCount = remember(hist, favs, stv) {
        (hist.map { it.b } + favs.map { it.b }).distinctBy { it.url }.count { store.status(it.url) == 1 }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 22.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "История и статистика",
                onBack = onBack,
                actions = {
                    if (hist.isNotEmpty()) {
                        ForestOutlineButton(text = "Очистить", onClick = onClearHistory)
                    }
                }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ForestBentoStatTile("Время", fmtHoursShort(totalListenedMs), Icons.Rounded.Schedule, Modifier.weight(1f))
                ForestBentoStatTile("В истории", "${hist.size}", Icons.Rounded.History, Modifier.weight(1f))
                ForestBentoStatTile("Дослушано", "$finishedCount", Icons.Rounded.EmojiEvents, Modifier.weight(1f))
            }
        }

        item {
            WeeklyStatsCard(days = weeklyStats)
        }

        if (msg.isNotBlank()) {
            item { Text(msg, color = skin.accent, fontSize = 13.sp) }
        }

        if (hist.isEmpty()) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(22.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.History, null, tint = skin.accent, modifier = Modifier.size(38.dp))
                        Text("История прослушивания пуста", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Здесь появятся все ваши книги и точное место остановки.", color = skin.subtleText, fontSize = 13.sp)
                    }
                }
            }
        } else {
            items(hist) { e ->
                val dateStr = fmtDate(e.t)
                val sub = listOfNotNull(
                    e.b.author.ifBlank { store.author(e.b.url).ifBlank { e.b.site } },
                    dateStr.ifBlank { null }
                ).joinToString(" · ")
                val d = store.savedDurMs(e.b.url)
                val pct = if (d > 0L) (e.pos.toFloat() / d.toFloat()).coerceIn(0.02f, 1f) else null
                LibraryBookRow(
                    book = e.b,
                    displayTitle = store.resolveDisplayTitle(e.b.url, e.b.title),
                    subtitle = sub,
                    seriesLine = formatSeriesBadge(e.b.series.ifBlank { store.bookSeries(e.b.url) }, e.b.seriesNum.ifBlank { store.bookSeriesNum(e.b.url) }),
                    accentSub = "Часть ${e.ch + 1} · ${fmt(e.pos)}",
                    progressFraction = pct,
                    isOffline = store.hasOfflineBook(e.b.url),
                    onClick = { onResume(e) }
                )
            }
        }
    }
}

/**
 * Screen 6: Настройки, Режимы & 31 Источник — unified Forest Glass Bento style.
 */
@Composable
fun MenuSettingsScreen(
    initialSection: Int,
    userName: String,
    ver: String,
    verCode: Long,
    upd: String,
    availableRelease: ReleaseInfo?,
    otaChecking: Boolean,
    autoCheckUpdates: Boolean,
    mode: Int,
    acc: Int,
    ts: Float,
    speed: Float,
    boostDb: Int,
    skipSilence: Boolean,
    voiceClarity: Boolean,
    smartRewindSec: Int,
    back: Int,
    fwd: Int,
    wifiOnly: Boolean,
    autoNext: Boolean,
    autoNextBook: Boolean,
    seriesWatch: Boolean = true,
    weeklyStats: List<DayListenStat>,
    sleepFadeOut: Boolean,
    shakeExtendSleep: Boolean,
    sleepScheduleEnabled: Boolean,
    sleepScheduleStartMin: Int,
    sleepScheduleEndMin: Int,
    sleepScheduleDurationMin: Int,
    sleepScheduleEndChapter: Boolean,
    sleepScheduleActiveNow: Boolean,
    onlyFullBooks: Boolean,
    saveQueries: Boolean,
    dlSizeBytes: Long,
    dlMsg: String,
    backupMsg: String,
    syncProvider: Int,
    syncAuto: Boolean,
    syncBusy: Boolean,
    syncMsg: String,
    lastSyncMs: Long,
    off: Set<String>,
    stat: Map<String, String>,
    checkingSources: Boolean,
    onUserNameChange: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenOtaDialog: () -> Unit,
    onAutoCheckUpdates: (Boolean) -> Unit,
    onTheme: (Int, Int) -> Unit,
    onTextScale: (Float) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onBoostChange: (Int) -> Unit,
    onSkipSilenceChange: (Boolean) -> Unit,
    onVoiceClarityChange: (Boolean) -> Unit,
    onSmartRewindChange: (Int) -> Unit,
    onBackSec: (Int) -> Unit,
    onFwdSec: (Int) -> Unit,
    onWifiOnly: (Boolean) -> Unit,
    onAutoNext: (Boolean) -> Unit,
    onAutoNextBook: (Boolean) -> Unit,
    onSeriesWatch: (Boolean) -> Unit = {},
    onSeriesWatchNow: () -> Unit = {},
    onSleepFadeOut: (Boolean) -> Unit,
    onShakeExtendSleep: (Boolean) -> Unit,
    onToggleSleepSchedule: (Boolean) -> Unit,
    onSleepScheduleStartChange: (Int) -> Unit,
    onSleepScheduleEndChange: (Int) -> Unit,
    onSleepScheduleDurationChange: (Int, Boolean) -> Unit,
    onOnlyFullBooks: (Boolean) -> Unit,
    onSaveQueries: (Boolean) -> Unit,
    onOpenSyncDialog: () -> Unit,
    onSyncNow: () -> Unit,
    onToggleSyncAuto: (Boolean) -> Unit,
    onDisableSync: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearDownloads: () -> Unit,
    onClearCache: () -> Unit,
    onCheckSources: () -> Unit,
    onToggleSite: (String, Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    var section by remember(initialSection) { mutableStateOf(initialSection) }
    var nameDialog by remember { mutableStateOf(false) }
    var nameDraft by remember(userName) { mutableStateOf(userName) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "Н А С Т Р О Й К И",
                showLeaf = true
            )
        }

        item {
            ForestSegmentedBar(
                labels = listOf("Настройки & Звук", "Источники (${SITES.size - off.size}/${SITES.size})"),
                selectedIndex = section,
                onSelect = { section = it }
            )
        }

        if (section == 0) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    brush = skin.nowPlayingGradient
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ShelestBrandTile(size = 46.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Шелест", color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Версия $ver (Release · #$verCode) · ${SITES.size} источников", color = skin.subtleText, fontSize = 12.sp)
                            if (upd.isNotBlank()) {
                                Text(upd, color = skin.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        if (availableRelease != null) {
                            GoldenActionButton(
                                text = "Обновить",
                                icon = Icons.Rounded.SystemUpdate,
                                height = 38.dp,
                                onClick = onOpenOtaDialog
                            )
                        } else {
                            ForestOutlineButton(
                                text = if (otaChecking) "Проверка…" else "Проверить",
                                enabled = !otaChecking,
                                onClick = onCheckUpdate
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = skin.divider)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Обновления по воздуху (OTA)", color = cs.onSurface, fontSize = 14.sp)
                            Text("Автопроверка при запуске приложения", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = autoCheckUpdates, onCheckedChange = onAutoCheckUpdates)
                    }
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = skin.divider)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { nameDraft = userName; nameDialog = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Person, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Имя в профиле", color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(userName, color = skin.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.Edit, null, tint = skin.subtleText, modifier = Modifier.size(16.dp))
                    }
                }
            }

            item {
                WeeklyStatsCard(days = weeklyStats)
            }

            item {
                ForestGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Оформление", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ThemePreviewCard(
                            title = "Лесная\nтёмная",
                            isDarkPreview = true,
                            selected = mode == 2,
                            onClick = { onTheme(2, acc) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemePreviewCard(
                            title = "Лесная\nсветлая",
                            isDarkPreview = false,
                            selected = mode == 1,
                            onClick = { onTheme(1, acc) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemePreviewCard(
                            title = "Авто\nсистема",
                            isDarkPreview = false,
                            isAuto = true,
                            selected = mode == 0,
                            onClick = { onTheme(0, acc) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Акцент:", color = skin.subtleText, fontSize = 13.sp)
                        ACCENTS.forEachIndexed { idx, hex ->
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .then(
                                        if (idx == acc) Modifier.border(2.5.dp, cs.onBackground, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { onTheme(mode, idx) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Размер текста", color = skin.subtleText, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Малый" to 0.9f, "Обычный" to 1f, "Крупный" to 1.15f, "Макс" to 1.3f).forEach { (label, scale) ->
                            ForestChip(
                                label = label,
                                selected = kotlin.math.abs(ts - scale) < 0.02f,
                                onClick = { onTextScale(scale) }
                            )
                        }
                    }
                }
            }

            item {
                ForestGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Звук и плеер", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Скорость по умолчанию", color = skin.subtleText, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SPEEDS.forEach { v ->
                            val label = if (v == v.toInt().toFloat()) "${v.toInt()}.0x" else "${v}x"
                            ForestChip(
                                label = label,
                                selected = kotlin.math.abs(speed - v) < 0.01f,
                                onClick = { onSpeedChange(v) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Перемотка назад", color = cs.onSurface, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(10, 15, 30).forEach { v ->
                                ForestChip(label = "${v}с", selected = back == v, onClick = { onBackSec(v) })
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Перемотка вперёд", color = cs.onSurface, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 30, 60).forEach { v ->
                                ForestChip(label = "${v}с", selected = fwd == v, onClick = { onFwdSec(v) })
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = skin.divider)
                    Spacer(Modifier.height(10.dp))
                    Text("Усиление громкости (тихие озвучки)", color = skin.subtleText, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0, 3, 6, 9, 12, 15).forEach { db ->
                            ForestChip(
                                label = if (db == 0) "Выкл" else "+${db} дБ",
                                selected = boostDb == db,
                                onClick = { onBoostChange(db) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Пропуск тишины", color = cs.onSurface, fontSize = 14.sp)
                            Text("Убирает длинные паузы между фразами", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = skipSilence, onCheckedChange = onSkipSilenceChange)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Чёткий голос (эквалайзер)", color = cs.onSurface, fontSize = 14.sp)
                            Text("Подчёркивает речевой диапазон чтеца", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = voiceClarity, onCheckedChange = onVoiceClarityChange)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Умный откат после паузы (> 1 мин)", color = skin.subtleText, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "Выкл", 3 to "3с", 5 to "5с", 10 to "10с").forEach { (sec, lbl) ->
                            ForestChip(
                                label = lbl,
                                selected = smartRewindSec == sec,
                                onClick = { onSmartRewindChange(sec) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = skin.divider)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Автопереход к следующей части", color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(checked = autoNext, onCheckedChange = onAutoNext)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Автопереход на следующую книгу цикла", color = cs.onSurface, fontSize = 14.sp)
                            Text("Автоматически запускает продолжение цикла", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = autoNextBook, onCheckedChange = onAutoNextBook)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Уведомления о новых книгах в серии", color = cs.onSurface, fontSize = 14.sp)
                            Text("Раз в 12 часов проверяет циклы из истории и избранного", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = seriesWatch, onCheckedChange = onSeriesWatch)
                    }
                    if (seriesWatch) {
                        Text(
                            text = "Проверить сейчас",
                            color = skin.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { onSeriesWatchNow() }
                                .padding(vertical = 6.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Плавное затухание таймера сна", color = cs.onSurface, fontSize = 14.sp)
                            Text("Снижает громкость за 15 секунд до паузы", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = sleepFadeOut, onCheckedChange = onSleepFadeOut)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Встряхнуть для продления сна (+10 м)", color = cs.onSurface, fontSize = 14.sp)
                            Text("Работает только при активном таймере", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = shakeExtendSleep, onCheckedChange = onShakeExtendSleep)
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = skin.divider)
                    Spacer(Modifier.height(8.dp))
                    SleepScheduleEditorCard(
                        enabled = sleepScheduleEnabled,
                        startMin = sleepScheduleStartMin,
                        endMin = sleepScheduleEndMin,
                        durationMin = sleepScheduleDurationMin,
                        endChapter = sleepScheduleEndChapter,
                        isCurrentlyActiveWindow = sleepScheduleActiveNow,
                        onToggleEnabled = onToggleSleepSchedule,
                        onStartMinChange = onSleepScheduleStartChange,
                        onEndMinChange = onSleepScheduleEndChange,
                        onDurationChange = onSleepScheduleDurationChange
                    )
                }
            }

            item {
                val syncActive = syncProvider != SyncManager.PROVIDER_NONE
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlightBorder = syncActive,
                    brush = if (syncActive) skin.libraryBentoGradient else skin.darkBentoGradient
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (syncActive) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                            contentDescription = null,
                            tint = skin.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Синхронизация позиции", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (syncActive) {
                                    val ts = SyncManager.formatSyncTime(lastSyncMs)
                                    listOfNotNull(
                                        SyncManager.providerDisplayName(syncProvider),
                                        if (ts.isNotBlank()) "обновлено $ts" else null
                                    ).joinToString(" · ")
                                } else {
                                    "GitHub Gist (приватный) или Яндекс Диск / WebDAV"
                                },
                                color = if (syncActive) skin.accent else skin.subtleText,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Автоматически объединяет позицию прослушивания (по самому свежему времени), избранное, закладки, статусы книг и статистику между всеми устройствами.",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    if (syncMsg.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (syncBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), color = skin.accent, strokeWidth = 2.dp)
                            }
                            Text(
                                text = syncMsg,
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    if (syncActive) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Автосинхронизация", color = cs.onSurface, fontSize = 14.sp)
                                Text("При запуске, на паузе и во время прослушивания", color = skin.subtleText, fontSize = 11.sp)
                            }
                            Switch(checked = syncAuto, onCheckedChange = onToggleSyncAuto)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GoldenActionButton(
                                text = if (syncBusy) "Синхронизация…" else "Синхронизировать",
                                icon = Icons.Rounded.Sync,
                                height = 42.dp,
                                enabled = !syncBusy,
                                onClick = onSyncNow,
                                modifier = Modifier.weight(1.3f)
                            )
                            ForestOutlineButton(
                                text = "Изм.",
                                icon = Icons.Rounded.Tune,
                                enabled = !syncBusy,
                                onClick = onOpenSyncDialog,
                                modifier = Modifier.height(42.dp)
                            )
                            ForestOutlineButton(
                                text = "",
                                icon = Icons.Rounded.CloudOff,
                                enabled = !syncBusy,
                                onClick = onDisableSync,
                                modifier = Modifier.height(42.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                        GoldenActionButton(
                            text = "Подключить облачную синхронизацию",
                            icon = Icons.Rounded.CloudSync,
                            height = 44.dp,
                            onClick = onOpenSyncDialog,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlightBorder = backupMsg.isNotBlank()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CloudSync, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                        Text("Резервная копия", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Сохраняет прогресс прослушивания, избранное, закладки и цитаты, каналы Telegram, статистику и все настройки (включая метаданные книг) в один файл JSON.",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    if (backupMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = backupMsg,
                            color = skin.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 16.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GoldenActionButton(
                            text = "Экспорт",
                            icon = Icons.Rounded.UploadFile,
                            height = 42.dp,
                            onClick = onExportBackup,
                            modifier = Modifier.weight(1f)
                        )
                        ForestOutlineButton(
                            text = "Импорт",
                            icon = Icons.Rounded.Download,
                            onClick = onImportBackup,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        )
                    }
                }
            }

            item {
                ForestGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Загрузки и память", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Загрузка только по Wi-Fi", color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(checked = wifiOnly, onCheckedChange = onWifiOnly)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Только полные книги", color = cs.onSurface, fontSize = 14.sp)
                            Text("Скрывать ознакомительные фрагменты", color = skin.subtleText, fontSize = 11.sp)
                        }
                        Switch(checked = onlyFullBooks, onCheckedChange = onOnlyFullBooks)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Сохранять историю поиска", color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(checked = saveQueries, onCheckedChange = onSaveQueries)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Загрузки: ${dlSizeBytes / 1048576} МБ", color = cs.onSurface, fontSize = 14.sp)
                            if (dlMsg.isNotBlank()) Text(dlMsg, color = skin.accent, fontSize = 12.sp)
                        }
                        ForestOutlineButton(text = "Очистить", onClick = onClearDownloads)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Кэш страниц и поиска", color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        ForestOutlineButton(text = "Сбросить", onClick = onClearCache)
                    }
                }
            }
        } else {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Активно ${SITES.size - off.size} из ${SITES.size}", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("Отключите медленные или недоступные сайты", color = skin.subtleText, fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        GoldenActionButton(
                            text = if (checkingSources) "Проверка…" else "Проверить",
                            height = 38.dp,
                            enabled = !checkingSources,
                            onClick = onCheckSources
                        )
                    }
                }
            }

            items(SITES) { site ->
                val stText = stat[site.name]
                val isBad = stText?.startsWith("✗") == true
                val isGood = stText?.startsWith("✓") == true
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(site.name, color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = stText ?: site.url,
                                fontSize = 11.sp,
                                color = when {
                                    isBad -> cs.error
                                    isGood -> skin.accent
                                    else -> skin.subtleText
                                }
                            )
                        }
                        Switch(
                            checked = site.name !in off,
                            onCheckedChange = { enabled -> onToggleSite(site.name, enabled) }
                        )
                    }
                }
            }
        }
    }

    if (nameDialog) {
        AlertDialog(
            onDismissRequest = { nameDialog = false },
            containerColor = skin.cardBg,
            title = { Text("Имя в профиле", color = cs.onSurface) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    placeholder = { Text("Например, Роман") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onUserNameChange(nameDraft)
                    nameDialog = false
                }) { Text("Сохранить", color = skin.accent) }
            },
            dismissButton = {
                TextButton(onClick = { nameDialog = false }) { Text("Отмена", color = skin.subtleText) }
            }
        )
    }
}


/**
 * Screen 7: Telegram & Local Audiobooks Hub (Forest Glass Bento style).
 * Tab 0: Imported Telegram books (1-tap MediaStore auto-scan + Share -> Shelest + ZIP/audio picker + SAF folders)
 * Tab 1: Public & Private Telegram Channels feed, per-channel diagnostics, search, pagination & 1-tap Telegram open.
 */
@Composable
fun TelegramHubScreen(
    initialTab: Int,
    localBooks: List<LocalBook>,
    tgFolders: List<Pair<String, String>>,
    tgChannels: List<TgChannel>,
    tgPosts: List<TgPost>,
    tgBusy: Boolean,
    tgMsg: String,
    tgChannelNotes: Map<String, String>,
    tgOldestPostId: Long,
    selectedChannelFilter: String,
    tgSearchQuery: String,
    scanOnlyTgDownloads: Boolean,
    onScanOnlyTgDownloadsChange: (Boolean) -> Unit,
    onTgSearchQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onAutoScanDevice: () -> Unit,
    onPickAudioFiles: () -> Unit,
    onPickTelegramFolder: () -> Unit,
    onRescanFolders: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onOpenLocalBook: (LocalBook) -> Unit,
    onPlayLocalBook: (LocalBook) -> Unit,
    onRenameLocalBook: (String, String, String) -> Unit,
    onDeleteLocalBook: (String) -> Unit,
    onAddChannel: (String) -> Unit,
    onRemoveChannel: (String) -> Unit,
    onSelectChannelFilter: (String) -> Unit,
    onRefreshChannels: () -> Unit,
    onSearchChannels: () -> Unit,
    onLoadOlderPosts: () -> Unit,
    onOpenChannelInTelegram: (TgChannel) -> Unit,
    onOpenPostInTelegram: (TgPost) -> Unit,
    onPlayDirectPost: (TgPost) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    var subTab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 1)) }
    var channelDraft by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<LocalBook?>(null) }
    var renameTitle by remember { mutableStateOf("") }
    var renameAuthor by remember { mutableStateOf("") }

    val selectedChannelObj = remember(tgChannels, selectedChannelFilter) {
        if (selectedChannelFilter.isBlank()) null
        else tgChannels.firstOrNull { it.username == selectedChannelFilter }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "T E L E G R A M",
                subtitle = if (subTab == 0) "Импорт книг · Офлайн" else "Каналы аудиокниг",
                onBack = onBack,
                actions = {
                    if (subTab == 0) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Сканировать заново",
                            onClick = {
                                onAutoScanDevice()
                                if (tgFolders.isNotEmpty()) onRescanFolders()
                            }
                        )
                    } else if (tgChannels.isNotEmpty()) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Обновить ленту",
                            onClick = onRefreshChannels
                        )
                    }
                }
            )
        }

        item {
            ForestSegmentedBar(
                labels = listOf("Мои книги (${localBooks.size})", "Каналы (${tgChannels.size})"),
                selectedIndex = subTab,
                onSelect = { subTab = it }
            )
        }

        if (subTab == 0) {
            // Hero Forest Glass Import Card
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    brush = skin.libraryBentoGradient,
                    highlightBorder = true,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.accentGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, null, tint = Color(0xFF141006), modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Добавить книги из Telegram",
                                color = cs.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "В Telegram нажмите «Поделиться → Шелест» (подходит для MP3, M4B и ZIP) или «Сохранить в загрузки / музыку» и нажмите кнопку ниже.",
                                color = skin.subtleText,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Primary 1-tap MediaStore Auto-Scan (bypasses Android 11+ SAF Download folder block!)
                    GoldenActionButton(
                        text = if (tgBusy) "Ищем аудиокниги…" else "Найти в Telegram и памяти",
                        icon = Icons.Rounded.Search,
                        height = 46.dp,
                        enabled = !tgBusy,
                        onClick = onAutoScanDevice,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestChip(
                            label = "Telegram и Загрузки",
                            selected = scanOnlyTgDownloads,
                            onClick = { onScanOnlyTgDownloadsChange(true) }
                        )
                        ForestChip(
                            label = "Вся аудиопамять",
                            selected = !scanOnlyTgDownloads,
                            onClick = { onScanOnlyTgDownloadsChange(false) }
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Выбрать аудио / ZIP",
                            icon = Icons.Rounded.AudioFile,
                            onClick = onPickAudioFiles,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        )
                        ForestOutlineButton(
                            text = "Папка",
                            icon = Icons.Rounded.CreateNewFolder,
                            onClick = onPickTelegramFolder,
                            modifier = Modifier.height(42.dp)
                        )
                    }
                }
            }

            // Linked SAF folders
            if (tgFolders.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Подключённые папки (${tgFolders.size})",
                                color = cs.onBackground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Обновить",
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(onClick = onRescanFolders)
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            tgFolders.forEach { (uriStr, name) ->
                                ForestChip(
                                    label = name,
                                    leadingIcon = Icons.Rounded.Folder,
                                    onClick = onRescanFolders,
                                    onRemove = { onRemoveFolder(uriStr) }
                                )
                            }
                        }
                    }
                }
            }

            // Status / Progress card
            if (tgBusy || tgMsg.isNotBlank()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (tgBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Verified, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = tgMsg.ifBlank { "Сканируем аудиофайлы…" },
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            // Local & Telegram Books list
            if (localBooks.isEmpty()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.LibraryMusic, null, tint = skin.accent, modifier = Modifier.size(40.dp))
                            Text(
                                text = "Пока нет книг из Telegram",
                                color = cs.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "3 способа добавить книгу:\n1. В Telegram выделите файлы книги (или ZIP) → Поделиться → Шелест.\n2. В Telegram нажмите «Сохранить в загрузки / музыку» → здесь нажмите «Найти в Telegram и памяти».\n3. Нажмите «Выбрать аудио / ZIP» вручную.",
                                color = skin.subtleText,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            } else {
                items(localBooks, key = { it.id }) { lb ->
                    var menuOpen by remember { mutableStateOf(false) }
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(11.dp),
                        onClick = { onOpenLocalBook(lb) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BookCover(
                                url = lb.coverPath?.let { "file://$it" },
                                title = lb.title,
                                modifier = Modifier.size(56.dp, 76.dp),
                                cornerRadius = 11.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = lb.title,
                                    color = cs.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (lb.author.isNotBlank()) {
                                    Text(
                                        text = lb.author,
                                        color = cs.onSurface.copy(alpha = 0.82f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val metaLine = listOfNotNull(
                                    "${lb.chapters.size} ч.",
                                    lb.dur.ifBlank { null },
                                    lb.sourceLabel.ifBlank { null }
                                ).joinToString(" · ")
                                Text(
                                    text = metaLine,
                                    color = skin.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(skin.accentGradient)
                                    .clickable { onPlayLocalBook(lb) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "Слушать", tint = Color(0xFF141006), modifier = Modifier.size(22.dp))
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.MoreVert, "Меню", tint = skin.subtleText, modifier = Modifier.size(19.dp))
                                }
                                DropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    modifier = Modifier.background(skin.cardBg)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Переименовать", color = cs.onSurface) },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = skin.accent) },
                                        onClick = {
                                            menuOpen = false
                                            renameTarget = lb
                                            renameTitle = lb.title
                                            renameAuthor = lb.author
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Удалить из Шелеста", color = cs.error) },
                                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error) },
                                        onClick = {
                                            menuOpen = false
                                            onDeleteLocalBook(lb.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // TAB 1: Public & Private Telegram Audiobook Channels Feed & Search
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    brush = skin.nowPlayingGradient,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "Добавить канал Telegram",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Поддерживаются @канал, t.me/канал и приватные приглашения t.me/+...",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShelestSearchPill(
                            value = channelDraft,
                            onValueChange = { channelDraft = it },
                            onSearch = {
                                if (channelDraft.isNotBlank()) {
                                    onAddChannel(channelDraft)
                                    channelDraft = ""
                                }
                            },
                            placeholder = "@канал или t.me/...",
                            modifier = Modifier.weight(1f)
                        )
                        GoldenActionButton(
                            text = "Добавить",
                            height = 48.dp,
                            onClick = {
                                if (channelDraft.isNotBlank()) {
                                    onAddChannel(channelDraft)
                                    channelDraft = ""
                                }
                            }
                        )
                    }
                }
            }

            if (tgChannels.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestChip(
                            label = "Все (${tgChannels.size})",
                            selected = selectedChannelFilter.isBlank(),
                            onClick = { onSelectChannelFilter("") }
                        )
                        tgChannels.forEach { ch ->
                            val chipName = ch.title.ifBlank {
                                if (ch.isPrivate) "Приватный" else "@${ch.username}"
                            }.take(24)
                            ForestChip(
                                label = chipName,
                                selected = selectedChannelFilter == ch.username,
                                leadingIcon = if (ch.isPrivate) Icons.Rounded.Lock else null,
                                onClick = { onSelectChannelFilter(ch.username) },
                                onRemove = { onRemoveChannel(ch.username) }
                            )
                        }
                    }
                }

                // Quick open button when a specific channel is selected (always works, even if web preview is disabled!)
                if (selectedChannelObj != null) {
                    val noteForSelected = tgChannelNotes[selectedChannelObj.username].orEmpty()
                    item {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            highlightBorder = noteForSelected.isNotBlank() || selectedChannelObj.isPrivate,
                            contentPadding = PaddingValues(13.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedChannelObj.title.ifBlank {
                                            if (selectedChannelObj.isPrivate) "Приватный канал" else "@${selectedChannelObj.username}"
                                        },
                                        color = cs.onSurface,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (noteForSelected.isNotBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = noteForSelected,
                                            color = skin.subtleText,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                ForestOutlineButton(
                                    text = "В Telegram",
                                    icon = Icons.AutoMirrored.Rounded.Send,
                                    onClick = { onOpenChannelInTelegram(selectedChannelObj) }
                                )
                            }
                        }
                    }
                }

                // Search inside public channels
                if (tgChannels.any { !it.isPrivate }) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShelestSearchPill(
                                value = tgSearchQuery,
                                onValueChange = onTgSearchQueryChange,
                                onSearch = onSearchChannels,
                                placeholder = "Поиск книги по каналам Telegram...",
                                modifier = Modifier.weight(1f)
                            )
                            ForestOutlineButton(
                                text = "Искать",
                                icon = Icons.Rounded.Search,
                                onClick = onSearchChannels,
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }
            }

            // Show per-channel warnings when viewing "All" and some channels disabled web preview
            if (selectedChannelFilter.isBlank() && tgChannelNotes.isNotEmpty() && !tgBusy) {
                val blockedChannels = tgChannels.filter { !tgChannelNotes[it.username].isNullOrBlank() }
                if (blockedChannels.isNotEmpty()) {
                    item {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Text(
                                text = "Каналы без веб-ленты (открываются прямо в Telegram):",
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                blockedChannels.forEach { ch ->
                                    ForestChip(
                                        label = ch.title.ifBlank { "@${ch.username}" }.take(22),
                                        leadingIcon = Icons.AutoMirrored.Rounded.Send,
                                        onClick = { onOpenChannelInTelegram(ch) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (tgBusy || tgMsg.isNotBlank()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (tgBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            }
                            Text(
                                text = tgMsg.ifBlank { "Загружаем посты каналов…" },
                                color = skin.subtleText,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            if (tgChannels.isEmpty()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(22.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, null, tint = skin.accent, modifier = Modifier.size(40.dp))
                            Text("Добавьте ваш первый канал", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "Публичные каналы с открытым веб-просмотром показывают ленту и поиск прямо здесь. Закрытые каналы (t.me/+...) открываются в Telegram в 1 нажатие — отправляйте книги оттуда через «Поделиться → Шелест».",
                                color = skin.subtleText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else if (tgPosts.isNotEmpty()) {
                items(tgPosts) { post ->
                    TgPostCard(
                        post = post,
                        onOpenInTelegram = { onOpenPostInTelegram(post) },
                        onPlayDirect = if (post.directAudioUrl.isNotBlank()) {
                            { onPlayDirectPost(post) }
                        } else null,
                        onSearchTag = { tagOrPerson ->
                            onTgSearchQueryChange(tagOrPerson)
                            onSearchChannels()
                        }
                    )
                }

                // Load older posts pagination button when viewing a single public channel
                if (selectedChannelObj != null && !selectedChannelObj.isPrivate && tgOldestPostId > 1L && !tgBusy) {
                    item {
                        ForestOutlineButton(
                            text = "Загрузить более старые посты",
                            icon = Icons.Rounded.History,
                            onClick = onLoadOlderPosts,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        )
                    }
                }
            }
        }
    }

    val editing = renameTarget
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = skin.cardBg,
            title = { Text("Переименовать книгу", color = cs.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameTitle,
                        onValueChange = { renameTitle = it },
                        label = { Text("Название") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = renameAuthor,
                        onValueChange = { renameAuthor = it },
                        label = { Text("Автор") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameLocalBook(editing.id, renameTitle, renameAuthor)
                    renameTarget = null
                }) { Text("Сохранить", color = skin.accent) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Отмена", color = skin.subtleText) }
            }
        )
    }
}


/**
 * Screen 8: Яндекс Книги (books.yandex.ru) Hub (Forest Glass Bento style).
 */
@Composable
fun YandexBooksScreen(
    ybConnected: Boolean,
    ybLogin: String,
    ybHasPlus: Boolean,
    ybSearchQ: String,
    onYbSearchQChange: (String) -> Unit,
    ybResults: List<Book>,
    ybShelfBooks: List<Book>,
    ybBusy: Boolean,
    ybMsg: String,
    favUrls: Set<String>,
    onBack: () -> Unit,
    onOpenAuth: () -> Unit,
    onLogout: () -> Unit,
    onAddByLink: (String) -> Unit,
    onSearch: () -> Unit,
    onRefreshShelf: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onPlayBook: (Book) -> Unit,
    onToggleFav: (Book) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current

    var linkDraft by remember { mutableStateOf("") }
    var subTab by remember { mutableStateOf(0) } // 0 = Поиск и ссылка, 1 = Мои книги

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "Я Н Д Е К С   К Н И Г И",
                subtitle = if (ybConnected) {
                    val plusTag = if (ybHasPlus) "Подписка активна" else "Аккаунт подключён"
                    "${ybLogin.ifBlank { "Яндекс ID" }} · $plusTag"
                } else {
                    "Аудиокниги по ссылке и поиску"
                },
                onBack = onBack,
                actions = {
                    if (ybConnected) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Обновить полку",
                            onClick = onRefreshShelf
                        )
                    }
                }
            )
        }

        // Account status & login card
        item {
            ForestGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                brush = skin.nowPlayingGradient,
                highlightBorder = ybConnected,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoStories, null, tint = Color(0xFF141006), modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (ybConnected) ybLogin.ifBlank { "Яндекс Книги подключены" } else "Авторизация в Яндекс Книгах",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (ybConnected) {
                                "Полка синхронизирована · все выбранные книги проигрываются прямо в плеере Шелеста."
                            } else {
                                "Войдите в Яндекс Книги для синхронизации вашей полки — или сразу ищите и слушайте книги без входа."
                            },
                            color = skin.subtleText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (ybConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Обновить мою полку",
                            icon = Icons.Rounded.Refresh,
                            onClick = onRefreshShelf,
                            modifier = Modifier.weight(1f)
                        )
                        ForestOutlineButton(
                            text = "Выйти",
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            onClick = onLogout
                        )
                    }
                } else {
                    GoldenActionButton(
                        text = "Войти в Яндекс Книги",
                        icon = Icons.Rounded.Login,
                        height = 44.dp,
                        onClick = onOpenAuth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (ybConnected) {
            item {
                ForestSegmentedBar(
                    labels = listOf("Поиск и ссылка", "Мои книги (${ybShelfBooks.size})"),
                    selectedIndex = subTab,
                    onSelect = { subTab = it }
                )
            }
        }

        if (!ybConnected || subTab == 0) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    brush = skin.libraryBentoGradient,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "Добавить книгу по ссылке",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "В приложении Яндекс Книги нажмите «Поделиться → Шелест» или вставьте ссылку вида books.yandex.ru/audiobooks/...",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    ShelestSearchPill(
                        value = linkDraft,
                        onValueChange = { linkDraft = it },
                        onSearch = {
                            if (linkDraft.isNotBlank()) {
                                onAddByLink(linkDraft)
                                linkDraft = ""
                            }
                        },
                        placeholder = "https://books.yandex.ru/audiobooks/..."
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Вставить",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isNotBlank()) linkDraft = clip
                            },
                            modifier = Modifier.height(44.dp)
                        )
                        GoldenActionButton(
                            text = "Добавить и открыть",
                            icon = Icons.Rounded.AddLink,
                            height = 44.dp,
                            enabled = linkDraft.isNotBlank() && !ybBusy,
                            onClick = {
                                onAddByLink(linkDraft)
                                linkDraft = ""
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "Поиск в Яндекс Книгах",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShelestSearchPill(
                            value = ybSearchQ,
                            onValueChange = onYbSearchQChange,
                            onSearch = onSearch,
                            placeholder = "Название книги или автор...",
                            modifier = Modifier.weight(1f)
                        )
                        GoldenActionButton(
                            text = "Найти",
                            height = 48.dp,
                            enabled = ybSearchQ.isNotBlank() && !ybBusy,
                            onClick = onSearch
                        )
                    }
                }
            }

            if (ybBusy || ybMsg.isNotBlank()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (ybBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Info, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = ybMsg.ifBlank { "Загружаем данные из Яндекс Книг…" },
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            if (ybResults.isNotEmpty()) {
                item {
                    Text(
                        text = "Найдено в Яндекс Книгах (${ybResults.size})",
                        color = cs.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(ybResults, key = { it.url }) { book ->
                    val isFav = book.url in favUrls
                    ForestSearchResultCard(
                        book = book,
                        displayTitle = book.title,
                        subtitle = listOfNotNull(
                            book.author.ifBlank { null },
                            if (book.reader.isNotBlank()) "чит. ${book.reader}" else null
                        ).joinToString(" · "),
                        seriesLine = "",
                        badgeLine = listOfNotNull(book.site, book.dur.ifBlank { null }).joinToString(" · "),
                        isFav = isFav,
                        isFragment = false,
                        onPlayClick = { onPlayBook(book) },
                        onOpenCard = { onOpenBook(book) },
                        onToggleFav = { onToggleFav(book) },
                        onOpenSource = { onOpenBook(book) }
                    )
                }
            }
        } else {
            if (ybBusy) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            Text("Загружаем вашу полку из Яндекс Книг…", color = skin.subtleText, fontSize = 13.sp)
                        }
                    }
                }
            } else if (ybShelfBooks.isEmpty()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AutoStories, null, tint = skin.accent, modifier = Modifier.size(40.dp))
                            Text("Полка пока пуста", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "Добавьте аудиокниги на полку в Яндекс Книгах и нажмите «Обновить», либо найдите их на вкладке «Поиск и ссылка».",
                                color = skin.subtleText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(ybShelfBooks, key = { it.url }) { book ->
                    val isFav = book.url in favUrls
                    ForestSearchResultCard(
                        book = book,
                        displayTitle = book.title,
                        subtitle = book.author,
                        seriesLine = "",
                        badgeLine = listOfNotNull("Моя полка Яндекс Книг", book.dur.ifBlank { null }).joinToString(" · "),
                        isFav = isFav,
                        isFragment = false,
                        onPlayClick = { onPlayBook(book) },
                        onOpenCard = { onOpenBook(book) },
                        onToggleFav = { onToggleFav(book) },
                        onOpenSource = { onOpenBook(book) }
                    )
                }
            }
        }
    }
}

/**
 * Screen 9: ВК Аудиокниги Hub (Forest Glass Bento style).
 * Works immediately WITHOUT authorization for search, VK links & playback in player,
 * while offering optional VK sign-in to access the user's personal VK audio playlists & tracks.
 */
@Composable
fun VkAudiobooksScreen(
    vkConnected: Boolean,
    vkLogin: String,
    vkSearchQ: String,
    onVkSearchQChange: (String) -> Unit,
    vkResults: List<Book>,
    vkMyBooks: List<Book>,
    vkBusy: Boolean,
    vkMsg: String,
    favUrls: Set<String>,
    onBack: () -> Unit,
    onOpenAuth: () -> Unit,
    onLogout: () -> Unit,
    onAddByLink: (String) -> Unit,
    onSearch: () -> Unit,
    onRefreshMy: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onPlayBook: (Book) -> Unit,
    onToggleFav: (Book) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current

    var linkDraft by remember { mutableStateOf("") }
    var subTab by remember { mutableStateOf(0) } // 0 = Поиск и ссылка, 1 = Мои в ВК

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        item {
            ForestScreenHeader(
                title = "В К   А У Д И О К Н И Г И",
                subtitle = if (vkConnected) {
                    "${vkLogin.ifBlank { "Аккаунт ВК" }} · Подключён"
                } else {
                    "Работает без входа · Поиск и ссылки ВК"
                },
                onBack = onBack,
                actions = {
                    if (vkConnected) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Обновить аудиозаписи ВК",
                            onClick = onRefreshMy
                        )
                    }
                }
            )
        }

        // Optional VK Account Card
        item {
            ForestGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                brush = skin.nowPlayingGradient,
                highlightBorder = vkConnected,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Headphones, null, tint = Color(0xFF141006), modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (vkConnected) vkLogin.ifBlank { "ВКонтакте подключён" } else "Аккаунт ВКонтакте (необязательно)",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (vkConnected) {
                                "Доступны ваши плейлисты, аудиозаписи и закрытые записи ВК прямо в плеере."
                            } else {
                                "Поиск, посты и ссылки ВК работают и проигрываются в плеере без входа. Войдите только если нужны ваши личные аудиозаписи ВК."
                            },
                            color = skin.subtleText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (vkConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Обновить мои в ВК",
                            icon = Icons.Rounded.Refresh,
                            onClick = onRefreshMy,
                            modifier = Modifier.weight(1f)
                        )
                        ForestOutlineButton(
                            text = "Выйти",
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            onClick = onLogout
                        )
                    }
                } else {
                    ForestOutlineButton(
                        text = "Войти в ВКонтакте (по желанию)",
                        icon = Icons.Rounded.Login,
                        onClick = onOpenAuth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (vkConnected) {
            item {
                ForestSegmentedBar(
                    labels = listOf("Поиск и ссылка", "Мои в ВК (${vkMyBooks.size})"),
                    selectedIndex = subTab,
                    onSelect = { subTab = it }
                )
            }
        }

        if (!vkConnected || subTab == 0) {
            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    brush = skin.libraryBentoGradient,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "Добавить книгу по ссылке ВК",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "В ВК нажмите «Поделиться → Шелест» на посте с книгой или вставьте ссылку (vk.com/wall..., плейлист или подкаст).",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    ShelestSearchPill(
                        value = linkDraft,
                        onValueChange = { linkDraft = it },
                        onSearch = {
                            if (linkDraft.isNotBlank()) {
                                onAddByLink(linkDraft)
                                linkDraft = ""
                            }
                        },
                        placeholder = "https://vk.com/wall-..."
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Вставить",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isNotBlank()) linkDraft = clip
                            },
                            modifier = Modifier.height(44.dp)
                        )
                        GoldenActionButton(
                            text = "Добавить и открыть",
                            icon = Icons.Rounded.AddLink,
                            height = 44.dp,
                            enabled = linkDraft.isNotBlank() && !vkBusy,
                            onClick = {
                                onAddByLink(linkDraft)
                                linkDraft = ""
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                ForestGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "Поиск аудиокниг в ВК",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShelestSearchPill(
                            value = vkSearchQ,
                            onValueChange = onVkSearchQChange,
                            onSearch = onSearch,
                            placeholder = "Название книги или автор...",
                            modifier = Modifier.weight(1f)
                        )
                        GoldenActionButton(
                            text = "Найти",
                            height = 48.dp,
                            enabled = vkSearchQ.isNotBlank() && !vkBusy,
                            onClick = onSearch
                        )
                    }
                }
            }

            if (vkBusy || vkMsg.isNotBlank()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (vkBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Info, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = vkMsg.ifBlank { "Ищем аудиокниги в ВКонтакте…" },
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            if (vkResults.isNotEmpty()) {
                item {
                    Text(
                        text = "Найдено в ВК (${vkResults.size})",
                        color = cs.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(vkResults, key = { it.url }) { book ->
                    val isFav = book.url in favUrls
                    ForestSearchResultCard(
                        book = book,
                        displayTitle = book.title,
                        subtitle = book.author,
                        seriesLine = "",
                        badgeLine = listOfNotNull(book.site, book.dur.ifBlank { null }).joinToString(" · "),
                        isFav = isFav,
                        isFragment = false,
                        onPlayClick = { onPlayBook(book) },
                        onOpenCard = { onOpenBook(book) },
                        onToggleFav = { onToggleFav(book) },
                        onOpenSource = { onOpenBook(book) }
                    )
                }
            }
        } else {
            if (vkBusy) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                            Text("Загружаем ваши плейлисты и аудиозаписи ВК…", color = skin.subtleText, fontSize = 13.sp)
                        }
                    }
                }
            } else if (vkMyBooks.isEmpty()) {
                item {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.LibraryMusic, null, tint = skin.accent, modifier = Modifier.size(40.dp))
                            Text("Плейлисты не найдены", color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "Добавьте плейлисты с аудиокнигами в разделе «Музыка» ВКонтакте и нажмите «Обновить», либо ищите книги на вкладке «Поиск и ссылка».",
                                color = skin.subtleText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(vkMyBooks, key = { it.url }) { book ->
                    val isFav = book.url in favUrls
                    ForestSearchResultCard(
                        book = book,
                        displayTitle = book.title,
                        subtitle = book.author,
                        seriesLine = "",
                        badgeLine = listOfNotNull("Мои аудиозаписи ВК", book.dur.ifBlank { null }).joinToString(" · "),
                        isFav = isFav,
                        isFragment = false,
                        onPlayClick = { onPlayBook(book) },
                        onOpenCard = { onOpenBook(book) },
                        onToggleFav = { onToggleFav(book) },
                        onOpenSource = { onOpenBook(book) }
                    )
                }
            }
        }
    }
}
