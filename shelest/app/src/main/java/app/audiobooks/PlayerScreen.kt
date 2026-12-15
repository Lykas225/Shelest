@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.audiobooks

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FullPlayerScreen(
    book: Book,
    displayTitle: String,
    seriesLine: String,
    chapterTitle: String,
    chapters: List<Pair<String, String>>,
    currentChapterIndex: Int,
    author: String,
    reader: String,
    pos: Long,
    dur: Long,
    isPlaying: Boolean,
    speed: Float,
    boostDb: Int,
    skipSilence: Boolean,
    voiceClarity: Boolean,
    smartRewindSec: Int,
    sleepMinutes: Int,
    sleepRemainingSec: Int,
    sleepEndOfChapter: Boolean,
    sleepFadeOut: Boolean,
    shakeExtendSleep: Boolean,
    sleepScheduleEnabled: Boolean,
    sleepScheduleStartMin: Int,
    sleepScheduleEndMin: Int,
    sleepScheduleDurationMin: Int,
    sleepScheduleEndChapter: Boolean,
    sleepScheduleActiveNow: Boolean,
    activeCastDevice: CastDevice?,
    castDevices: List<CastDevice>,
    castScanning: Boolean,
    castStatusMsg: String,
    castPlaying: Boolean,
    roadMode: Boolean,
    backSec: Int,
    fwdSec: Int,
    bookMarks: List<Mark>,
    onCollapse: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBack: () -> Unit,
    onSkipFwd: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectBoost: (Int) -> Unit,
    onToggleSkipSilence: (Boolean) -> Unit,
    onToggleVoiceClarity: (Boolean) -> Unit,
    onSelectSmartRewind: (Int) -> Unit,
    onSelectSleep: (Int, Boolean) -> Unit,
    onToggleSleepFade: (Boolean) -> Unit,
    onToggleShakeExtend: (Boolean) -> Unit,
    onToggleSleepSchedule: (Boolean) -> Unit,
    onSleepScheduleStartChange: (Int) -> Unit,
    onSleepScheduleEndChange: (Int) -> Unit,
    onSleepScheduleDurationChange: (Int, Boolean) -> Unit,
    onScanCastDevices: () -> Unit,
    onCastToDevice: (CastDevice) -> Unit,
    onCastPlayPause: () -> Unit,
    onDisconnectCast: () -> Unit,
    onOpenSystemOutput: () -> Unit,
    onOpenCastSettings: () -> Unit,
    onShareToExternalCast: () -> Unit,
    onToggleRoadMode: (Boolean) -> Unit,
    onAddBookmark: () -> Unit,
    onJumpBookmark: (Mark) -> Unit,
    onDeleteBookmark: (Mark) -> Unit,
    playerErrorMsg: String = "",
    onChooseOtherVoiceover: () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val ctx = LocalContext.current

    var showAudioSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showMarksSheet by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }

    // Keep screen awake while Road Mode is active
    DisposableEffect(roadMode) {
        val win = (ctx as? Activity)?.window
        if (roadMode) {
            win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (roadMode) {
                win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val audioEnhancementsActive = speed != 1.0f || boostDb > 0 || skipSilence || voiceClarity

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = cs.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(skin.bgGradient)
        ) {
            if (roadMode) {
                // =============================================================
                // ROAD MODE — High-contrast giant controls for driving/commuting
                // =============================================================
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GlassCircleButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Свернуть",
                            size = 46.dp,
                            onClick = onCollapse
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = skin.accent.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, skin.accent.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.DirectionsCar, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "РЕЖИМ В ДОРОГЕ",
                                    color = skin.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Выйти из режима в дороге",
                            size = 46.dp,
                            highlighted = true,
                            onClick = { onToggleRoadMode(false) }
                        )
                    }

                    // Book & Chapter title + thick progress bar
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = displayTitle,
                            color = cs.onBackground,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            lineHeight = 30.sp
                        )
                        Text(
                            text = chapterTitle.ifBlank { author.ifBlank { book.site } },
                            color = skin.subtleText,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape),
                            color = skin.accent,
                            trackColor = skin.cardBorder
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(fmt(pos), color = cs.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(if (dur > 0L) fmt(dur) else "0:00", color = skin.subtleText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Giant Play / Pause Button (118dp)
                    Box(
                        modifier = Modifier
                            .size(118.dp)
                            .shadow(18.dp, CircleShape, ambientColor = skin.accent, spotColor = skin.accent)
                            .clip(CircleShape)
                            .background(skin.accentVerticalGradient)
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(62.dp)
                        )
                    }

                    // Giant Side-by-Side Seek Buttons (-backSec / +fwdSec)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .height(88.dp),
                            cornerRadius = 24.dp,
                            highlightBorder = true,
                            brush = skin.nowPlayingGradient,
                            onClick = onSkipBack,
                            contentPadding = PaddingValues(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.Replay, null, tint = skin.accent, modifier = Modifier.size(32.dp))
                                Text("-${backSec} сек", color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .height(88.dp),
                            cornerRadius = 24.dp,
                            highlightBorder = true,
                            brush = skin.nowPlayingGradient,
                            onClick = onSkipFwd,
                            contentPadding = PaddingValues(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.Forward30, null, tint = skin.accent, modifier = Modifier.size(32.dp))
                                Text("+${fwdSec} сек", color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Giant Bottom Bar: Prev Chapter | Quick Bookmark | Next Chapter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp),
                            cornerRadius = 18.dp,
                            onClick = onPrevChapter,
                            contentPadding = PaddingValues(6.dp)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.SkipPrevious, "Пред. глава", tint = cs.onSurface, modifier = Modifier.size(32.dp))
                            }
                        }
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1.3f)
                                .height(62.dp),
                            cornerRadius = 18.dp,
                            highlightBorder = true,
                            onClick = onAddBookmark,
                            contentPadding = PaddingValues(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.BookmarkAdd, null, tint = skin.accent, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Закладка", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        ForestGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp),
                            cornerRadius = 18.dp,
                            onClick = onNextChapter,
                            contentPadding = PaddingValues(6.dp)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.SkipNext, "След. глава", tint = cs.onSurface, modifier = Modifier.size(32.dp))
                            }
                        }
                    }
                }
            } else {
                // =============================================================
                // STANDARD FOREST GLASS FULL PLAYER
                // =============================================================
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Unified Forest Glass Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GlassCircleButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Свернуть",
                            onClick = onCollapse
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "СЕЙЧАС ИГРАЕТ",
                                color = skin.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (chapterTitle.isNotBlank()) {
                                Text(
                                    text = chapterTitle,
                                    color = skin.subtleText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            GlassCircleButton(
                                icon = if (activeCastDevice != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                contentDescription = "Cast и устройства вывода",
                                highlighted = activeCastDevice != null,
                                onClick = {
                                    showCastSheet = true
                                    onScanCastDevices()
                                }
                            )
                            GlassCircleButton(
                                icon = Icons.Rounded.DirectionsCar,
                                contentDescription = "Режим в дороге",
                                highlighted = false,
                                onClick = { onToggleRoadMode(true) }
                            )
                            GlassCircleButton(
                                icon = Icons.Outlined.Settings,
                                contentDescription = "Настройки",
                                onClick = onOpenSettings
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Framed cover with forest ambient glow
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .aspectRatio(1f)
                            .shadow(
                                elevation = if (skin.isDark) 24.dp else 12.dp,
                                shape = RoundedCornerShape(26.dp),
                                ambientColor = skin.accent.copy(alpha = 0.35f),
                                spotColor = Color.Black
                            )
                    ) {
                        BookCover(
                            url = book.cover,
                            title = displayTitle,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 26.dp
                        )
                    }

                    Spacer(Modifier.height(20.dp))

                    if (seriesLine.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = skin.accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, skin.accent.copy(alpha = 0.35f)),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Text(
                                text = seriesLine,
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = displayTitle,
                        color = cs.onBackground,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        lineHeight = 26.sp
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = author.ifBlank { book.site },
                        color = cs.onBackground.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (reader.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Читает: $reader",
                            color = skin.subtleText,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }

                    if (activeCastDevice != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = skin.accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, skin.accent.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showCastSheet = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CastConnected, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Трансляция: ${activeCastDevice.name}",
                                    color = skin.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Управлять",
                                    color = cs.onSurface,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Active DSP chips strip (if boost, skip silence, or voice clarity is enabled)
                    if (boostDb > 0 || skipSilence || voiceClarity) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .clickable { showAudioSheet = true },
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (boostDb > 0) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = skin.accent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "+${boostDb} дБ",
                                        color = skin.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (skipSilence) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = skin.accent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "Без тишины",
                                        color = skin.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (voiceClarity) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = skin.accent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "Чёткий голос",
                                        color = skin.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (playerErrorMsg.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            highlightBorder = true,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Text(
                                text = playerErrorMsg,
                                color = cs.error,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            GoldenActionButton(
                                text = "Выбрать другую озвучку",
                                icon = Icons.Rounded.RecordVoiceOver,
                                height = 40.dp,
                                onClick = onChooseOtherVoiceover,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Forest Glass Transport + Progress Card
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 24.dp,
                        brush = skin.nowPlayingGradient,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Slider(
                            value = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f,
                            onValueChange = { frac -> if (dur > 0L) onSeekTo((frac * dur).toLong()) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = SliderDefaults.colors(
                                thumbColor = skin.accent,
                                activeTrackColor = skin.accent,
                                inactiveTrackColor = skin.cardBorder
                            )
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(fmt(pos), color = skin.subtleText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(if (dur > 0L) fmt(dur) else "0:00", color = skin.subtleText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onPrevChapter, enabled = chapters.size > 1) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Предыдущая часть",
                                    tint = if (chapters.size > 1) cs.onBackground.copy(alpha = 0.85f) else skin.subtleText.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            SeekCircleButton(seconds = backSec, forward = false, onClick = onSkipBack)

                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .shadow(14.dp, CircleShape, ambientColor = skin.accent, spotColor = skin.accent)
                                    .clip(CircleShape)
                                    .background(skin.accentVerticalGradient)
                                    .clickable(onClick = onPlayPause),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                                    tint = Color(0xFF141006),
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            SeekCircleButton(seconds = fwdSec, forward = true, onClick = onSkipFwd)

                            IconButton(onClick = onNextChapter, enabled = chapters.size > 1) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Следующая часть",
                                    tint = if (chapters.size > 1) cs.onBackground.copy(alpha = 0.85f) else skin.subtleText.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Forest Glass Bottom Utility Dock
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            val speedStr = if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0x" else "${speed}x"
                            PlayerDockAction(
                                icon = Icons.Rounded.GraphicEq,
                                label = if (boostDb > 0) "Звук\n$speedStr +${boostDb}" else "Звук\n$speedStr",
                                highlighted = audioEnhancementsActive,
                                onClick = { showAudioSheet = true },
                                modifier = Modifier.weight(1f)
                            )
                            PlayerDockAction(
                                icon = Icons.Outlined.Timer,
                                label = when {
                                    sleepEndOfChapter -> "До конца\nглавы"
                                    sleepRemainingSec > 0 -> "Таймер\n${fmt(sleepRemainingSec * 1000L)}"
                                    sleepMinutes > 0 -> "Таймер\n$sleepMinutes мин"
                                    else -> "Таймер\nсна"
                                },
                                highlighted = sleepMinutes > 0 || sleepEndOfChapter || sleepRemainingSec > 0,
                                onClick = { showSleepSheet = true },
                                modifier = Modifier.weight(1f)
                            )
                            PlayerDockAction(
                                icon = Icons.Outlined.BookmarkBorder,
                                label = if (bookMarks.isEmpty()) "Закладки" else "Закладки\n(${bookMarks.size})",
                                highlighted = bookMarks.isNotEmpty(),
                                onClick = { showMarksSheet = true },
                                modifier = Modifier.weight(1f)
                            )
                            PlayerDockAction(
                                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                label = if (chapters.isEmpty()) "Главы" else "Главы\n(${chapters.size})",
                                highlighted = false,
                                onClick = { showChaptersSheet = true },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }

    // Sound & Speed Bottom Sheet (Speed + Boost + Skip Silence + Voice Clarity + Smart Rewind)
    if (showAudioSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAudioSheet = false },
            containerColor = skin.cardBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Звук и скорость", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)

                Text("Скорость воспроизведения", fontSize = 13.sp, color = skin.subtleText, fontWeight = FontWeight.SemiBold)
                SPEEDS.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { v ->
                            val selected = kotlin.math.abs(speed - v) < 0.01f
                            val label = if (v == v.toInt().toFloat()) "${v.toInt()}.0x" else "${v}x"
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .then(
                                        if (selected) Modifier.background(skin.accentGradient)
                                        else Modifier.background(skin.cardBgAlt)
                                    )
                                    .clickable { onSelectSpeed(v) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color(0xFF141006) else cs.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }

                HorizontalDivider(color = skin.divider)

                Text("Усиление тихой озвучки (Loudness Boost)", fontSize = 13.sp, color = skin.subtleText, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    listOf(0, 3, 6, 9, 12, 15).forEach { db ->
                        ForestChip(
                            label = if (db == 0) "Выкл" else "+${db} дБ",
                            selected = boostDb == db,
                            onClick = { onSelectBoost(db) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Пропуск тишины", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Убирает длинные паузы чтеца", color = skin.subtleText, fontSize = 11.sp)
                    }
                    Switch(checked = skipSilence, onCheckedChange = onToggleSkipSilence)
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Чёткий голос", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Подчёркивает речевые частоты (эквалайзер)", color = skin.subtleText, fontSize = 11.sp)
                    }
                    Switch(checked = voiceClarity, onCheckedChange = onToggleVoiceClarity)
                }

                HorizontalDivider(color = skin.divider)

                Text("Умный откат после долгой паузы", fontSize = 13.sp, color = skin.subtleText, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    listOf(0 to "Выкл", 3 to "3 сек", 5 to "5 сек", 10 to "10 сек").forEach { (sec, lbl) ->
                        ForestChip(
                            label = lbl,
                            selected = smartRewindSec == sec,
                            onClick = { onSelectSmartRewind(sec) }
                        )
                    }
                }
            }
        }
    }

    // Sleep Timer Bottom Sheet (with Fade-Out & Shake-to-Extend toggles)
    if (showSleepSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepSheet = false },
            containerColor = skin.cardBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Таймер сна", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, modifier = Modifier.weight(1f))
                    if (sleepRemainingSec > 0) {
                        Text(
                            text = "Осталось ${fmt(sleepRemainingSec * 1000L)}",
                            color = skin.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                val opts = listOf(
                    Triple("Выключить таймер", 0, false),
                    Triple("10 минут", 10, false),
                    Triple("15 минут", 15, false),
                    Triple("30 минут", 30, false),
                    Triple("45 минут", 45, false),
                    Triple("60 минут", 60, false),
                    Triple("До конца текущей главы", 0, true)
                )
                opts.forEach { (label, mins, endCh) ->
                    val selected = (endCh && sleepEndOfChapter) || (!endCh && !sleepEndOfChapter && sleepMinutes == mins)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onSelectSleep(mins, endCh)
                                showSleepSheet = false
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) skin.accent.copy(alpha = 0.16f) else skin.cardBgAlt.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, if (selected) skin.accent.copy(alpha = 0.6f) else skin.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = if (selected) skin.accent else cs.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = skin.divider)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Плавное затухание (15 с)", color = cs.onSurface, fontSize = 14.sp)
                        Text("Мягко снижает громкость перед паузой", color = skin.subtleText, fontSize = 11.sp)
                    }
                    Switch(checked = sleepFadeOut, onCheckedChange = onToggleSleepFade)
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Встряхнуть для +10 мин", color = cs.onSurface, fontSize = 14.sp)
                        Text("Продление активного таймера встряхиванием", color = skin.subtleText, fontSize = 11.sp)
                    }
                    Switch(checked = shakeExtendSleep, onCheckedChange = onToggleShakeExtend)
                }

                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = skin.divider)
                Spacer(Modifier.height(4.dp))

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
    }

    if (showChaptersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChaptersSheet = false },
            containerColor = skin.cardBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Главы и части (${chapters.size})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                if (chapters.isEmpty()) {
                    Text("Список частей пока пуст", color = skin.subtleText, modifier = Modifier.padding(vertical = 16.dp))
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        itemsIndexed(chapters) { idx, item ->
                            val active = idx == currentChapterIndex
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        onSelectChapter(idx)
                                        showChaptersSheet = false
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = if (active) skin.accent.copy(alpha = 0.16f) else skin.cardBgAlt,
                                border = BorderStroke(1.dp, if (active) skin.accent.copy(alpha = 0.55f) else skin.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (active) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = if (active) skin.accent else skin.subtleText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = item.first,
                                        color = if (active) skin.accent else cs.onSurface,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMarksSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMarksSheet = false },
            containerColor = skin.cardBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Закладки и цитаты",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    GoldenActionButton(
                        text = "Добавить",
                        icon = Icons.Rounded.Add,
                        height = 38.dp,
                        onClick = {
                            showMarksSheet = false
                            onAddBookmark()
                        }
                    )
                }
                if (bookMarks.isEmpty()) {
                    Text(
                        text = "Для этой книги пока нет закладок. Нажмите «Добавить», чтобы сохранить текущий момент или цитату.",
                        color = skin.subtleText,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        itemsIndexed(bookMarks) { _, mark ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        showMarksSheet = false
                                        onJumpBookmark(mark)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = skin.cardBgAlt,
                                border = BorderStroke(1.dp, skin.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Bookmark, null, tint = skin.accent, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Часть ${mark.ch + 1} · ${fmt(mark.pos)}",
                                            color = cs.onSurface,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp
                                        )
                                        if (mark.note.isNotBlank()) {
                                            Text(
                                                text = mark.note,
                                                color = skin.subtleText,
                                                fontSize = 12.sp,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDeleteBookmark(mark) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, "Удалить", tint = skin.subtleText, modifier = Modifier.size(18.dp))
                                    }
                                    Icon(Icons.Rounded.PlayArrow, null, tint = skin.accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showCastSheet) {
        val connectedOutputs = remember(showCastSheet) { CastManager.listConnectedAudioOutputs(ctx) }
        val currentChUrl = chapters.getOrNull(currentChapterIndex)?.second.orEmpty()
        val isHttpStream = currentChUrl.startsWith("http://") || currentChUrl.startsWith("https://")

        ModalBottomSheet(
            onDismissRequest = { showCastSheet = false },
            containerColor = skin.cardBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (activeCastDevice != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        contentDescription = null,
                        tint = skin.accent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Cast и вывод звука",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    ForestOutlineButton(
                        text = if (castScanning) "Поиск…" else "Обновить",
                        icon = Icons.Rounded.Refresh,
                        enabled = !castScanning,
                        onClick = onScanCastDevices
                    )
                }

                if (activeCastDevice != null) {
                    ForestGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        highlightBorder = true,
                        brush = skin.libraryBentoGradient,
                        contentPadding = PaddingValues(13.dp)
                    ) {
                        Text(
                            text = "Подключено: ${activeCastDevice.name}",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeCastDevice.model,
                            color = skin.subtleText,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GoldenActionButton(
                                text = if (castPlaying) "Пауза на ТВ" else "Продолжить на ТВ",
                                icon = if (castPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                height = 42.dp,
                                onClick = onCastPlayPause,
                                modifier = Modifier.weight(1f)
                            )
                            ForestOutlineButton(
                                text = "Отключить",
                                icon = Icons.Rounded.Close,
                                onClick = onDisconnectCast,
                                modifier = Modifier.height(42.dp)
                            )
                        }
                    }
                }

                // System Output Switcher & Wireless Cast buttons
                GoldenActionButton(
                    text = "Выбрать устройство (Cast / Bluetooth)",
                    icon = Icons.Rounded.SpeakerGroup,
                    height = 46.dp,
                    onClick = {
                        showCastSheet = false
                        onOpenSystemOutput()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ForestOutlineButton(
                        text = "Трансляция Android",
                        icon = Icons.Rounded.Cast,
                        onClick = {
                            showCastSheet = false
                            onOpenCastSettings()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    )
                    if (isHttpStream) {
                        ForestOutlineButton(
                            text = "Внешний Cast",
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            onClick = {
                                showCastSheet = false
                                onShareToExternalCast()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        )
                    }
                }

                if (connectedOutputs.isNotEmpty()) {
                    Text("Текущие аудиовыходы", color = skin.subtleText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        connectedOutputs.forEach { route ->
                            ForestChip(
                                label = route.name,
                                selected = route.isExternal,
                                leadingIcon = if (route.isExternal) Icons.Rounded.Headphones else Icons.Rounded.PhoneAndroid,
                                onClick = onOpenSystemOutput
                            )
                        }
                    }
                }

                HorizontalDivider(color = skin.divider)

                Text(
                    text = "Устройства в Wi-Fi (DLNA / Smart TV)",
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )

                if (castStatusMsg.isNotBlank()) {
                    Text(castStatusMsg, color = skin.accent, fontSize = 12.sp, lineHeight = 16.sp)
                }

                if (castScanning) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = skin.accent, strokeWidth = 2.dp)
                        Text("Ищем Smart TV, Android TV и колонки в Wi-Fi…", color = skin.subtleText, fontSize = 12.sp)
                    }
                } else if (castDevices.isEmpty()) {
                    Text(
                        text = "DLNA-устройства в локальной Wi-Fi сети не найдены. Для Chromecast или Bluetooth-колонок используйте кнопку «Выбрать устройство» выше.",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        castDevices.forEach { dev ->
                            val isCurrent = activeCastDevice?.id == dev.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onCastToDevice(dev) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isCurrent) skin.accent.copy(alpha = 0.16f) else skin.cardBgAlt,
                                border = BorderStroke(1.dp, if (isCurrent) skin.accent else skin.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tv,
                                        contentDescription = null,
                                        tint = skin.accent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dev.name,
                                            color = cs.onSurface,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${dev.model} · ${dev.host}",
                                            color = skin.subtleText,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                    Text(
                                        text = if (isCurrent) "Активно" else "Передать",
                                        color = skin.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerDockAction(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalShelestSkin.current
    val cs = MaterialTheme.colorScheme
    val tint = if (highlighted) skin.accent else cs.onBackground.copy(alpha = 0.85f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) skin.accent.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = if (highlighted) skin.accent else skin.subtleText,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp,
            maxLines = 2
        )
    }
}
