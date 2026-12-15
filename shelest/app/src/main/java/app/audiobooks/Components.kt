@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.audiobooks

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage

/**
 * Minimalist Shelest leaf emblem matching the Forest Glass Bento Hub header.
 */
@Composable
fun ShelestLeafMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalShelestSkin.current.accent
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val leaf = Path().apply {
            moveTo(w * 0.22f, h * 0.80f)
            cubicTo(w * 0.14f, h * 0.42f, w * 0.36f, h * 0.16f, w * 0.84f, h * 0.16f)
            cubicTo(w * 0.84f, h * 0.62f, w * 0.58f, h * 0.86f, w * 0.22f, h * 0.80f)
            close()
        }
        drawPath(leaf, color = tint, style = stroke)
        drawLine(
            color = tint,
            start = Offset(w * 0.16f, h * 0.86f),
            end = Offset(w * 0.68f, h * 0.32f),
            strokeWidth = w * 0.075f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ShelestBrandTile(modifier: Modifier = Modifier, size: Dp = 46.dp) {
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(size * 0.30f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (skin.isDark) Brush.linearGradient(listOf(Color(0xFF152A20), Color(0xFF0A140F)))
                else Brush.linearGradient(listOf(Color(0xFFC7E2D1), Color(0xFFAED2BC)))
            )
            .border(1.dp, skin.accent.copy(alpha = 0.55f), shape),
        contentAlignment = Alignment.Center
    ) {
        ShelestLeafMark(size = size * 0.56f, tint = skin.accent)
    }
}

/**
 * Unified Forest Glass container used on every screen to match the Hub Bento style.
 */
@Composable
fun ForestGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    highlightBorder: Boolean = false,
    brush: Brush? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(cornerRadius)
    val bgBrush = brush ?: skin.darkBentoGradient
    val borderColor = if (highlightBorder) skin.accent.copy(alpha = 0.52f) else skin.cardBorder

    Column(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Circular glass icon button matching the Forest Glass visual language across all headers.
 */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    highlighted: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (highlighted) skin.accent.copy(alpha = 0.18f) else skin.cardBg)
            .border(
                1.dp,
                if (highlighted) skin.accent.copy(alpha = 0.7f) else skin.cardBorder,
                CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) skin.accent else cs.onBackground.copy(alpha = 0.9f),
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Unified top header bar matching the main Hub screen across the whole app.
 */
@Composable
fun ForestScreenHeader(
    title: String,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    showLeaf: Boolean = onBack == null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Назад",
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
        } else if (showLeaf) {
            ShelestLeafMark(size = 24.dp, tint = skin.accent)
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = cs.onBackground,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (showLeaf && onBack == null) 1.8.sp else 0.3.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = skin.subtleText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions
        )
    }
}

/**
 * Unified Forest Glass pill chip — replaces all default Material3 FilterChip/AssistChip/InputChip.
 */
@Composable
fun ForestChip(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    onRemove: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(16.dp)
    val contentAlpha = if (enabled) 1f else 0.45f

    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.background(skin.accentGradient)
                else Modifier.background(skin.cardBgAlt)
            )
            .border(
                1.dp,
                if (selected) skin.accent else skin.cardBorder,
                shape
            )
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val fg = if (selected) Color(0xFF141006) else cs.onSurface.copy(alpha = 0.92f * contentAlpha)
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (selected) Color(0xFF141006) else skin.accent.copy(alpha = contentAlpha),
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        if (onRemove != null) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Скрыть",
                tint = fg.copy(alpha = 0.75f),
                modifier = Modifier
                    .size(15.dp)
                    .clickable(onClick = onRemove)
            )
        }
    }
}

/**
 * Unified Forest Glass segmented control bar.
 */
@Composable
fun ForestSegmentedBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalShelestSkin.current
    val outerShape = RoundedCornerShape(18.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(skin.cardBg)
            .border(1.dp, skin.cardBorder, outerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val pillShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(pillShape)
                    .then(
                        if (active) Modifier.background(skin.accentGradient)
                        else Modifier.background(Color.Transparent)
                    )
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (active) Color(0xFF141006) else skin.subtleText,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ForestBentoStatTile(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    ForestGlassCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(12.dp)
    ) {
        Icon(icon, null, tint = skin.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(6.dp))
        Text(value, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = skin.subtleText, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun BookCover(
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    if (skin.isDark) listOf(Color(0xFF1F382C), Color(0xFF101D17))
                    else listOf(Color(0xFFC6DFCF), Color(0xFFAECDBB))
                )
            )
            .border(0.75.dp, skin.cardBorder.copy(alpha = 0.65f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoStories,
            contentDescription = null,
            tint = skin.accent.copy(alpha = 0.4f),
            modifier = Modifier.size(24.dp)
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
fun ShelestSearchPill(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    placeholder: String = "Название, цикл, автор или чтец...",
    onVoiceClick: (() -> Unit)? = null,
    showClearButton: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(shape)
            .background(skin.searchBg)
            .border(1.dp, skin.cardBorder, shape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "Поиск",
            tint = skin.accent,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = skin.subtleText,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(skin.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (showClearButton && value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(skin.subtleText.copy(alpha = 0.25f))
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Очистить",
                    tint = cs.onSurface,
                    modifier = Modifier.size(15.dp)
                )
            }
        } else if (onVoiceClick != null) {
            IconButton(
                onClick = onVoiceClick,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Голосовой поиск",
                    tint = skin.accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun GoldenActionButton(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    enabled: Boolean = true
) {
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(height)
            .shadow(
                elevation = if (enabled && skin.isDark) 8.dp else 2.dp,
                shape = shape,
                ambientColor = skin.accent,
                spotColor = skin.accent
            )
            .clip(shape)
            .background(
                if (enabled) skin.accentGradient
                else Brush.horizontalGradient(listOf(skin.cardBgAlt, skin.cardBgAlt))
            )
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            val fg = if (enabled) Color(0xFF141006) else skin.subtleText
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                text = text,
                color = fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ForestOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(skin.cardBgAlt)
            .border(1.dp, skin.accent.copy(alpha = if (enabled) 0.5f else 0.2f), shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = skin.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = if (enabled) cs.onSurface else skin.subtleText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun VoiceCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val skin = LocalShelestSkin.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(skin.cardBgAlt)
            .border(1.2.dp, skin.accent.copy(alpha = 0.75f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Mic,
            contentDescription = "Голосовой поиск",
            tint = skin.accent,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
fun BentoLibraryCard(
    covers: List<String?>,
    countLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .height(148.dp)
            .clip(shape)
            .background(skin.libraryBentoGradient)
            .border(1.dp, skin.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Моя библиотека",
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val slots = (0 until 4).map { idx -> covers.getOrNull(idx) }
                slots.forEach { url ->
                    BookCover(
                        url = url,
                        title = "",
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        cornerRadius = 7.dp
                    )
                }
            }

            Text(
                text = countLabel,
                color = if (skin.isDark) Color(0xFFD0DDD4) else skin.subtleText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BentoCatalogCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .height(148.dp)
            .clip(shape)
            .background(skin.catalogBentoGradient)
            .border(1.dp, skin.accent.copy(alpha = 0.45f), shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = "Поиск &\nЦиклы",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.sp
                )
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }

            Text(
                text = "Жанры · ${SITES.size} источников",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BentoUtilityCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badge: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .height(126.dp)
            .clip(shape)
            .background(skin.darkBentoGradient)
            .border(1.dp, skin.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                if (badge.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = skin.accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = badge,
                            color = skin.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = skin.accent,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = skin.subtleText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun HubNowPlayingCard(
    entry: Entry,
    displayTitle: String,
    author: String,
    progress: Float,
    isPlaying: Boolean,
    onPlayClick: () -> Unit,
    onCardClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        brush = skin.nowPlayingGradient,
        onClick = onCardClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(
                url = entry.b.cover,
                title = displayTitle,
                modifier = Modifier.size(66.dp, 76.dp),
                cornerRadius = 12.dp
            )
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = author.ifBlank { entry.b.site },
                            color = skin.subtleText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (isPlaying) skin.accentButton.copy(alpha = 0.94f) else skin.accent.copy(alpha = 0.20f))
                            .border(1.dp, skin.accent.copy(alpha = 0.6f), CircleShape)
                            .clickable(onClick = onPlayClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                            tint = if (isPlaying) Color(0xFF141006) else skin.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0.02f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(CircleShape),
                    color = skin.accent,
                    trackColor = skin.cardBorder
                )
                Text(
                    text = "${fmt(entry.pos)} · часть ${entry.ch + 1}",
                    color = skin.subtleText,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
fun HubSleepTimerCard(
    sleepMinutes: Int,
    sleepEndOfChapter: Boolean,
    onSelectSleep: (Int, Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Таймер сна", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (sleepMinutes > 0 || sleepEndOfChapter) {
                    Text(
                        text = if (sleepEndOfChapter) "активен" else "$sleepMinutes мин",
                        color = skin.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.Timer,
                contentDescription = null,
                tint = if (sleepMinutes > 0 || sleepEndOfChapter) skin.accent else skin.subtleText,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val pills = listOf(
                Triple("15 м.", 15, false),
                Triple("30 м.", 30, false),
                Triple("До конца главы", 0, true)
            )
            pills.forEach { (label, mins, endCh) ->
                val active = (endCh && sleepEndOfChapter) || (!endCh && !sleepEndOfChapter && sleepMinutes == mins)
                Surface(
                    modifier = Modifier
                        .weight(if (endCh) 1.6f else 1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            if (active) onSelectSleep(0, false) else onSelectSleep(mins, endCh)
                        },
                    shape = RoundedCornerShape(18.dp),
                    color = if (active) skin.accentButton else skin.cardBgAlt,
                    border = BorderStroke(1.dp, if (active) skin.accent else skin.cardBorder)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(
                            text = label,
                            color = if (active) Color(0xFF141006) else cs.onSurface.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HubMenuRow(
    title: String,
    leadingIcon: ImageVector,
    trailingIcon: ImageVector,
    badge: String = "",
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(skin.darkBentoGradient)
            .border(1.dp, skin.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = skin.accent,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = cs.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (badge.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = skin.accent.copy(alpha = 0.16f)
            ) {
                Text(
                    text = badge,
                    color = skin.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = skin.subtleText,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun PopularBookCard(
    book: Book,
    displayTitle: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    Column(
        modifier = Modifier
            .width(108.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BookCover(
            url = book.cover,
            title = displayTitle,
            modifier = Modifier
                .fillMaxWidth()
                .height(138.dp),
            cornerRadius = 14.dp
        )
        Text(
            text = displayTitle,
            color = cs.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 16.sp
        )
        Text(
            text = subtitle,
            color = skin.subtleText,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Unified Forest Glass Search Result Card (matching the main Hub Bento glass style).
 */
@Composable
fun ForestSearchResultCard(
    book: Book,
    displayTitle: String,
    subtitle: String,
    seriesLine: String,
    badgeLine: String,
    isFav: Boolean,
    isFragment: Boolean = false,
    onPlayClick: () -> Unit,
    onOpenCard: () -> Unit,
    onToggleFav: () -> Unit,
    onOpenSource: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    var menuExpanded by remember { mutableStateOf(false) }

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(11.dp),
        onClick = onOpenCard
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCover(
                url = book.cover,
                title = displayTitle,
                modifier = Modifier.size(58.dp, 80.dp),
                cornerRadius = 11.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = displayTitle,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp
                )
                if (seriesLine.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = skin.accent.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = seriesLine,
                            color = skin.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = cs.onSurface.copy(alpha = 0.82f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isFragment) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.error.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "Фрагмент",
                                color = cs.error,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = badgeLine,
                        color = skin.subtleText,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(skin.accentGradient)
                    .clickable(onClick = onPlayClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Слушать",
                    tint = Color(0xFF141006),
                    modifier = Modifier.size(22.dp)
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Меню",
                        tint = skin.subtleText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(skin.cardBg)
                ) {
                    DropdownMenuItem(
                        text = { Text("Открыть карточку", color = cs.onSurface) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = skin.accent) },
                        onClick = { menuExpanded = false; onOpenCard() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isFav) "Убрать из избранного" else "В избранное", color = cs.onSurface) },
                        leadingIcon = { Icon(if (isFav) Icons.Rounded.Star else Icons.Outlined.StarOutline, null, tint = skin.accent) },
                        onClick = { menuExpanded = false; onToggleFav() }
                    )
                    DropdownMenuItem(
                        text = { Text("Открыть источник", color = cs.onSurface) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = skin.subtleText) },
                        onClick = { menuExpanded = false; onOpenSource() }
                    )
                }
            }
        }
    }
}

/**
 * Dedicated Forest Glass Cycle Bento Card that displays all found books of a cycle in order.
 */
@Composable
fun CycleBundleCard(
    bundle: CycleBundle,
    store: Store,
    onOpenGroup: (Book, List<Book>) -> Unit,
    onQuickPlayGroup: (Book, List<Book>) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        highlightBorder = true,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(skin.accent.copy(alpha = 0.2f))
                    .border(1.dp, skin.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.LibraryBooks, null, tint = skin.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ЦИКЛ · КНИГ НАЙДЕНО: ${bundle.books.size}",
                    color = skin.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = bundle.cycleName,
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = skin.divider, thickness = 0.8.dp)
        Spacer(Modifier.height(8.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            bundle.books.forEachIndexed { idx, grp ->
                val lead = grp.first()
                val title = store.resolveDisplayTitle(lead.url, lead.title)
                val rawNum = lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) }
                val ord = extractBookOrderNumber(rawNum, title, lead.snippet)
                val numLabel = formatOrderLabel(ord, rawNum).ifBlank { "${idx + 1}" }
                val author = lead.author.ifBlank { store.author(lead.url) }
                val badge = listOfNotNull(
                    "Книга $numLabel",
                    author.ifBlank { null },
                    if (grp.size > 1) "${grp.size} озвучки" else lead.site
                ).joinToString(" · ")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(skin.cardBg.copy(alpha = 0.78f))
                        .border(0.75.dp, skin.cardBorder, RoundedCornerShape(14.dp))
                        .clickable { onOpenGroup(lead, grp) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(skin.accent.copy(alpha = 0.18f))
                            .border(1.dp, skin.accent.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = numLabel.take(3),
                            color = skin.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    BookCover(
                        url = lead.cover,
                        title = title,
                        modifier = Modifier.size(40.dp, 54.dp),
                        cornerRadius = 8.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            color = cs.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = badge,
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(skin.accentGradient)
                            .clickable { onQuickPlayGroup(lead, grp) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, "Слушать", tint = Color(0xFF141006), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryBookRow(
    book: Book,
    displayTitle: String,
    subtitle: String,
    seriesLine: String = "",
    accentSub: String = "",
    progressFraction: Float? = null,
    isOffline: Boolean = false,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(11.dp),
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(
                url = book.cover,
                title = displayTitle,
                modifier = Modifier.size(54.dp, 72.dp),
                cornerRadius = 11.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = displayTitle,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isOffline) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Офлайн",
                            tint = skin.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (seriesLine.isNotBlank()) {
                    Text(
                        text = seriesLine,
                        color = skin.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (accentSub.isNotBlank()) {
                    Text(
                        text = accentSub,
                        color = skin.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (progressFraction != null) {
                    val pct = (progressFraction.coerceIn(0f, 1f) * 100).toInt()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { progressFraction.coerceIn(0.02f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape),
                            color = skin.accent,
                            trackColor = skin.cardBorder
                        )
                        Text(
                            text = "$pct%",
                            color = skin.subtleText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = skin.subtleText,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    book: Book,
    displayTitle: String,
    subtitle: String,
    progress: Float,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onExpand: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(18.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .clickable(onClick = onExpand),
        shape = shape,
        color = skin.cardBg,
        border = BorderStroke(1.dp, skin.cardBorder),
        shadowElevation = 6.dp
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = skin.accent,
                trackColor = skin.cardBorder
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookCover(
                    url = book.cover,
                    title = displayTitle,
                    modifier = Modifier.size(40.dp),
                    cornerRadius = 8.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayTitle,
                        color = cs.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle.ifBlank { book.site },
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                        tint = skin.accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = onExpand, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Открыть плеер",
                        tint = skin.subtleText,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SeekCircleButton(
    seconds: Int,
    forward: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val strokeW = 2.3.dp.toPx()
            val pad = strokeW
            val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
            val topLeft = Offset(pad, pad)

            if (forward) {
                drawArc(
                    color = cs.onBackground,
                    startAngle = -65f,
                    sweepAngle = 305f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                val tipX = size.width * 0.67f
                val tipY = size.height * 0.14f
                drawLine(cs.onBackground, Offset(tipX - 5.dp.toPx(), tipY - 2.dp.toPx()), Offset(tipX, tipY), strokeW, StrokeCap.Round)
                drawLine(cs.onBackground, Offset(tipX - 1.dp.toPx(), tipY + 5.dp.toPx()), Offset(tipX, tipY), strokeW, StrokeCap.Round)
            } else {
                drawArc(
                    color = cs.onBackground,
                    startAngle = -115f,
                    sweepAngle = -305f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                val tipX = size.width * 0.33f
                val tipY = size.height * 0.14f
                drawLine(cs.onBackground, Offset(tipX + 5.dp.toPx(), tipY - 2.dp.toPx()), Offset(tipX, tipY), strokeW, StrokeCap.Round)
                drawLine(cs.onBackground, Offset(tipX + 1.dp.toPx(), tipY + 5.dp.toPx()), Offset(tipX, tipY), strokeW, StrokeCap.Round)
            }
        }
        Text(
            text = "$seconds",
            color = cs.onBackground,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.offset(y = 1.dp)
        )
    }
}

@Composable
fun ThemePreviewCard(
    title: String,
    isDarkPreview: Boolean,
    isAuto: Boolean = false,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalShelestSkin.current
    val bgBrush = when {
        isAuto -> Brush.linearGradient(listOf(Color(0xFF1B3427), Color(0xFFD6E9DC)))
        isDarkPreview -> Brush.verticalGradient(listOf(Color(0xFF172D22), Color(0xFF0A140F)))
        else -> Brush.verticalGradient(listOf(Color(0xFFE7F3EB), Color(0xFFC5DFCE)))
    }
    val txtColor = when {
        isAuto -> if (skin.isDark) Color(0xFFF2F6F3) else Color(0xFF10241A)
        isDarkPreview -> Color(0xFFF2F6F3)
        else -> Color(0xFF10241A)
    }
    val iconTint = when {
        isDarkPreview -> Color(0xFFE6AD4F)
        isAuto -> skin.accent
        else -> Color(0xFFA66D12)
    }
    val borderColor = if (selected) skin.accent else skin.cardBorder
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .height(104.dp)
            .shadow(if (selected) 4.dp else 0.dp, shape)
            .clip(shape)
            .background(bgBrush)
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = when {
                    isAuto -> Icons.Rounded.BrightnessAuto
                    isDarkPreview -> Icons.Rounded.DarkMode
                    else -> Icons.Rounded.LightMode
                },
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                color = txtColor,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
fun FloatingGlassBottomNav(
    currentTab: Int,
    hasOverlay: Boolean,
    isPlaying: Boolean,
    onSelect: (Int) -> Unit
) {
    val skin = LocalShelestSkin.current
    val items = listOf(
        Triple("Главная", Icons.Rounded.Home, Icons.Outlined.Home),
        Triple("Поиск", Icons.Rounded.Search, Icons.Outlined.Search),
        Triple("Плеер", Icons.Rounded.PlayArrow, Icons.Rounded.PlayArrow),
        Triple("Библиотека", Icons.AutoMirrored.Rounded.MenuBook, Icons.AutoMirrored.Outlined.MenuBook),
        Triple("Меню", Icons.Rounded.Menu, Icons.Rounded.Menu)
    )
    val pillShape = RoundedCornerShape(26.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = pillShape,
            color = skin.navBg.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, skin.navBorder),
            shadowElevation = 12.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { idx, (label, activeIcon, inactiveIcon) ->
                    val selected = currentTab == idx && !hasOverlay
                    val tint = when {
                        selected -> skin.accent
                        idx == 2 && isPlaying -> skin.accent.copy(alpha = 0.85f)
                        else -> skin.subtleText
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (selected) skin.accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onSelect(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (selected) activeIcon else inactiveIcon,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = label,
                            color = tint,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}


enum class OtaPhase {
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    PERMISSION_NEEDED,
    READY_TO_INSTALL,
    ERROR
}

/**
 * Compact golden-accented Forest Glass OTA notification banner for the Home Hub.
 */
@Composable
fun OtaUpdateBanner(
    release: ReleaseInfo,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        highlightBorder = true,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        onClick = onOpen
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(skin.accentGradient),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = Color(0xFF141006),
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Доступно обновление ${release.versionName}",
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = listOfNotNull(
                    "Установить по воздуху",
                    OtaUpdater.fmtSizeMb(release.apkSizeBytes).ifBlank { null }
                ).joinToString(" · ")
                Text(
                    text = sub,
                    color = skin.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Скрыть",
                    tint = skin.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Full in-app Forest Glass OTA Update Modal with changelog, live download progress,
 * APK compatibility check, and Android unknown-sources permission helper.
 */
@Composable
fun OtaUpdateDialog(
    currentVersionName: String,
    release: ReleaseInfo,
    phase: OtaPhase,
    downloadedBytes: Long,
    totalBytes: Long,
    errorMessage: String,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onInstallNow: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(26.dp)

    Dialog(onDismissRequest = {
        if (phase != OtaPhase.DOWNLOADING && phase != OtaPhase.VERIFYING) onDismiss()
    }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(18.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShelestBrandTile(size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Обновление Шелест",
                            color = cs.onBackground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$currentVersionName  →  ${release.versionName}",
                            color = skin.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (phase != OtaPhase.DOWNLOADING && phase != OtaPhase.VERIFYING) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            size = 34.dp,
                            onClick = onDismiss
                        )
                    }
                }

                // Meta strip: size + date + safe preservation badge
                val metaLine = listOfNotNull(
                    OtaUpdater.fmtSizeMb(release.apkSizeBytes).ifBlank { null },
                    release.publishedAt.ifBlank { null },
                    "Библиотека сохранится"
                ).joinToString(" · ")
                Text(
                    text = metaLine,
                    color = skin.subtleText,
                    fontSize = 11.sp
                )

                // Changelog box
                ForestGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 70.dp, max = 170.dp),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Text(
                        text = "ЧТО НОВОГО",
                        color = skin.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(Modifier.height(5.dp))
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = release.changelog,
                            color = cs.onSurface.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                // Phase-specific status & actions
                when (phase) {
                    OtaPhase.AVAILABLE -> {
                        GoldenActionButton(
                            text = "Скачать и установить",
                            icon = Icons.Rounded.Download,
                            onClick = onStartDownload,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ForestOutlineButton(
                                text = "Позже",
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f)
                            )
                            ForestOutlineButton(
                                text = "Пропустить",
                                onClick = onSkipVersion,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OtaPhase.DOWNLOADING -> {
                        val effectiveTotal = if (totalBytes > 0L) totalBytes else release.apkSizeBytes
                        val frac = if (effectiveTotal > 0L) {
                            (downloadedBytes.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val pct = (frac * 100).toInt()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Загрузка APK…",
                                    color = cs.onBackground,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (effectiveTotal > 0L) {
                                        "${OtaUpdater.fmtSizeMb(downloadedBytes)} / ${OtaUpdater.fmtSizeMb(effectiveTotal)} ($pct%)"
                                    } else {
                                        OtaUpdater.fmtSizeMb(downloadedBytes)
                                    },
                                    color = skin.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (effectiveTotal > 0L) {
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = skin.accent,
                                    trackColor = skin.cardBorder
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = skin.accent,
                                    trackColor = skin.cardBorder
                                )
                            }
                        }
                        ForestOutlineButton(
                            text = "Отменить загрузку",
                            icon = Icons.Rounded.Close,
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OtaPhase.VERIFYING -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = skin.accent,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Проверка совместимости APK…",
                                color = cs.onBackground,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    OtaPhase.PERMISSION_NEEDED -> {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            highlightBorder = true,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Text(
                                text = "APK скачан и проверен. Разрешите установку обновлений из «Шелест» в настройках Android, затем вернитесь сюда.",
                                color = cs.onSurface,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                        GoldenActionButton(
                            text = "Разрешить установку",
                            icon = Icons.Rounded.Verified,
                            onClick = onOpenPermissionSettings,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ForestOutlineButton(
                            text = "Попробовать установить",
                            onClick = onInstallNow,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OtaPhase.READY_TO_INSTALL -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Verified, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                            Text(
                                text = "APK проверен и совместим с текущей версией",
                                color = skin.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        GoldenActionButton(
                            text = "Установить обновление",
                            icon = Icons.Rounded.SystemUpdate,
                            onClick = onInstallNow,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ForestOutlineButton(
                            text = "Позже",
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OtaPhase.ERROR -> {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Text(
                                text = errorMessage.ifBlank { "Не удалось загрузить обновление" },
                                color = cs.error,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GoldenActionButton(
                                text = "Повторить",
                                icon = Icons.Rounded.Refresh,
                                onClick = onStartDownload,
                                modifier = Modifier.weight(1f),
                                height = 42.dp
                            )
                            ForestOutlineButton(
                                text = "Закрыть",
                                onClick = onDismiss,
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                    }
                }
            }
        }
    }
}


/**
 * Forest Glass modal for importing audio files shared from Telegram ("Поделиться -> Шелест")
 * or picked manually from the phone.
 */
@Composable
fun TgImportDialog(
    importing: Boolean,
    copiedCount: Int,
    totalCount: Int,
    currentFileName: String,
    importedBook: LocalBook?,
    existingBooks: List<LocalBook>,
    errorMessage: String,
    onConfirmNew: (title: String, author: String) -> Unit,
    onMergeInto: (targetBookId: String) -> Unit,
    onPlayNow: (title: String, author: String) -> Unit,
    onCancel: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val shape = RoundedCornerShape(26.dp)

    var titleDraft by remember(importedBook?.id) { mutableStateOf(importedBook?.title ?: "") }
    var authorDraft by remember(importedBook?.id) { mutableStateOf(importedBook?.author ?: "") }
    var mergeTargetId by remember(importedBook?.id) { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = { if (!importing) onCancel() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(18.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (importing) "Импорт из Telegram" else "Книга добавлена",
                            color = cs.onBackground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val sub = when {
                            importing -> "Копируем файлы в офлайн-библиотеку"
                            importedBook != null -> "${importedBook.chapters.size} ч." + if (importedBook.dur.isNotBlank()) " · ${importedBook.dur}" else ""
                            else -> "Telegram → Шелест"
                        }
                        Text(text = sub, color = skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (!importing) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            size = 34.dp,
                            onClick = onCancel
                        )
                    }
                }

                when {
                    importing -> {
                        val effTotal = totalCount.coerceAtLeast(1)
                        val frac = (copiedCount.toFloat() / effTotal.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = currentFileName.ifBlank { "Чтение тегов и обложки…" },
                                    color = cs.onSurface,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "$copiedCount / $effTotal",
                                    color = skin.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = skin.accent,
                                trackColor = skin.cardBorder
                            )
                        }
                    }

                    errorMessage.isNotBlank() -> {
                        ForestGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Text(errorMessage, color = cs.error, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        ForestOutlineButton(
                            text = "Закрыть",
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    importedBook != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BookCover(
                                url = importedBook.coverPath?.let { "file://$it" },
                                title = titleDraft,
                                modifier = Modifier.size(56.dp, 74.dp),
                                cornerRadius = 11.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = titleDraft,
                                    onValueChange = { titleDraft = it },
                                    label = { Text("Название книги", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = authorDraft,
                                    onValueChange = { authorDraft = it },
                                    label = { Text("Автор (необязательно)", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // Optional merge into an existing Telegram book (handy when Telegram splits a book into batches)
                        val mergeable = existingBooks.filter { it.id != importedBook.id && it.folderUri.isBlank() }.take(5)
                        if (mergeable.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Или добавить главы к существующей книге:",
                                    color = skin.subtleText,
                                    fontSize = 11.sp
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ForestChip(
                                        label = "Новая книга",
                                        selected = mergeTargetId == null,
                                        onClick = { mergeTargetId = null }
                                    )
                                    mergeable.forEach { eb ->
                                        ForestChip(
                                            label = eb.title.take(24),
                                            selected = mergeTargetId == eb.id,
                                            onClick = { mergeTargetId = eb.id }
                                        )
                                    }
                                }
                            }
                        }

                        val target = mergeTargetId
                        if (target != null) {
                            GoldenActionButton(
                                text = "Добавить главы в книгу",
                                icon = Icons.Rounded.LibraryAdd,
                                onClick = { onMergeInto(target) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            GoldenActionButton(
                                text = "Слушать сейчас",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { onPlayNow(titleDraft, authorDraft) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            ForestOutlineButton(
                                text = "Сохранить в библиотеку",
                                icon = Icons.AutoMirrored.Rounded.MenuBook,
                                onClick = { onConfirmNew(titleDraft, authorDraft) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Forest Glass Card for a post from a public Telegram audiobook channel.
 */
@Composable
fun TgPostCard(
    post: TgPost,
    onOpenInTelegram: () -> Unit,
    onPlayDirect: (() -> Unit)? = null,
    onSearchTag: (String) -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(13.dp),
        onClick = onOpenInTelegram
    ) {
        Row(verticalAlignment = Alignment.Top) {
            if (!post.cover.isNullOrBlank()) {
                BookCover(
                    url = post.cover,
                    title = post.title,
                    modifier = Modifier.size(64.dp, 88.dp),
                    cornerRadius = 11.dp
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = skin.accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "@${post.channelUsername}",
                            color = skin.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (post.date.isNotBlank()) {
                        Text(post.date, color = skin.subtleText, fontSize = 10.sp)
                    }
                }
                Text(
                    text = post.title,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp
                )

                // Structured parsed metadata directly under title: Author, Reader, Duration
                if (post.author.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.clickable { onSearchTag(post.author) }
                    ) {
                        Icon(Icons.Rounded.Person, null, tint = skin.accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = post.author,
                            color = skin.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (post.reader.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.clickable { onSearchTag(post.reader) }
                    ) {
                        Icon(Icons.Rounded.RecordVoiceOver, null, tint = skin.subtleText, modifier = Modifier.size(13.dp))
                        Text(
                            text = "Читает: ${post.reader}",
                            color = cs.onSurface.copy(alpha = 0.86f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (post.duration.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Schedule, null, tint = skin.subtleText, modifier = Modifier.size(13.dp))
                        Text(
                            text = post.duration,
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (post.hashtags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        post.hashtags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = skin.cardBgAlt,
                                border = BorderStroke(0.7.dp, skin.accent.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSearchTag(tag) }
                            ) {
                                Text(
                                    text = tag,
                                    color = skin.accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                if (post.text.isNotBlank()) {
                    Text(
                        text = post.text,
                        color = cs.onSurface.copy(alpha = 0.76f),
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        if (post.audioHints.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                post.audioHints.forEach { fileTitle ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = skin.cardBgAlt,
                        border = BorderStroke(0.75.dp, skin.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.AudioFile, null, tint = skin.accent, modifier = Modifier.size(13.dp))
                            Text(
                                text = fileTitle.take(32),
                                color = cs.onSurface.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (post.hasHiddenMedia && post.audioHints.isEmpty() && post.directAudioUrl.isBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = skin.accent.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, null, tint = skin.accent, modifier = Modifier.size(14.dp))
                    Text(
                        text = "Аудиофайлы в посте Telegram · Нажмите «Поделиться → Шелест»",
                        color = skin.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (post.directAudioUrl.isNotBlank() && onPlayDirect != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GoldenActionButton(
                    text = "Слушать",
                    icon = Icons.Rounded.PlayArrow,
                    height = 40.dp,
                    onClick = onPlayDirect,
                    modifier = Modifier.weight(1f)
                )
                ForestOutlineButton(
                    text = "В Telegram",
                    icon = Icons.AutoMirrored.Rounded.Send,
                    onClick = onOpenInTelegram,
                    modifier = Modifier.height(40.dp)
                )
            }
        } else {
            GoldenActionButton(
                text = "Открыть пост в Telegram",
                icon = Icons.AutoMirrored.Rounded.Send,
                height = 40.dp,
                onClick = onOpenInTelegram,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}


/**
 * Forest Glass Bento card for choosing another voiceover / audio source right inside BookDetailScreen.
 * Automatically surfaces when audio is unavailable or only a fragment is found, and can be used anytime to switch readers.
 */
@Composable
fun AlternativeVoiceoversCard(
    currentBook: Book,
    alts: List<Book>,
    audioUnavailable: Boolean,
    isFragment: Boolean,
    searchingAlts: Boolean,
    store: Store,
    reason: String = "",
    onSelectAlt: (Book) -> Unit,
    onSearchMoreVoiceovers: () -> Unit,
    onManualSearch: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val otherAlts = remember(alts, currentBook.url) {
        alts.filter { it.url != currentBook.url }.distinctBy { it.url }
    }

    val isAlert = audioUnavailable || isFragment
    val headline = when {
        audioUnavailable -> "Озвучка недоступна — выберите другую"
        isFragment -> "На этом сайте только отрывок"
        else -> "Выбор озвучки и источника (${alts.size})"
    }
    val subline = when {
        audioUnavailable && otherAlts.isNotEmpty() ->
            "Найдены другие озвучки этой книги (${otherAlts.size}). Нажмите на любую, чтобы переключиться:"
        audioUnavailable && searchingAlts ->
            "Ищем рабочую озвучку этой книги на других сайтах…"
        audioUnavailable && reason.isNotBlank() ->
            "$reason\nНажмите «Найти другие озвучки», чтобы подобрать рабочий источник."
        audioUnavailable ->
            "Этот источник не отдал аудио. Нажмите «Найти другие озвучки», чтобы подобрать рабочий источник."
        isFragment && otherAlts.isNotEmpty() ->
            "Переключитесь на полную бесплатную озвучку ниже:"
        isFragment ->
            "Ищем полную версию этой книги на других сайтах…"
        else ->
            "Переключайте чтеца или сайт, если текущая запись не подходит"
    }

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        highlightBorder = isAlert,
        brush = if (isAlert) skin.nowPlayingGradient else skin.darkBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isAlert) cs.error.copy(alpha = 0.16f) else skin.accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isAlert) Icons.Rounded.RecordVoiceOver else Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = if (isAlert) cs.error else skin.accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    color = if (isAlert) cs.error else cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subline,
                    color = skin.subtleText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }

        if (searchingAlts) {
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = skin.accent, strokeWidth = 2.dp)
                Text(
                    text = "Поиск других озвучек по базе сайтов…",
                    color = skin.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (otherAlts.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                otherAlts.take(8).forEach { alt ->
                    val readerName = alt.reader.ifBlank { store.reader(alt.url) }
                    val altDur = alt.dur.ifBlank { store.bookDurStr(alt.url) }
                    val altFrag = alt.isFragment || store.isFragment(alt.url)
                    val titleRow = if (readerName.isNotBlank()) "Читает: $readerName" else "Озвучка · ${alt.site}"
                    val metaRow = listOfNotNull(
                        alt.site,
                        altDur.ifBlank { null },
                        if (altFrag) "Фрагмент" else "Полная"
                    ).joinToString(" · ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(skin.cardBgAlt)
                            .border(0.8.dp, skin.cardBorder, RoundedCornerShape(14.dp))
                            .clickable { onSelectAlt(alt) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (altFrag) skin.subtleText else skin.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleRow,
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = metaRow,
                                color = if (altFrag) cs.error.copy(alpha = 0.85f) else skin.subtleText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = skin.accent.copy(alpha = 0.18f),
                            border = BorderStroke(0.8.dp, skin.accent.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "Выбрать",
                                color = skin.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GoldenActionButton(
                text = if (searchingAlts) "Ищем озвучки…" else "Найти другие озвучки",
                icon = Icons.Rounded.RecordVoiceOver,
                height = 42.dp,
                enabled = !searchingAlts,
                onClick = onSearchMoreVoiceovers,
                modifier = Modifier.weight(1f)
            )
            if (isAlert) {
                ForestOutlineButton(
                    text = "Поиск",
                    icon = Icons.Rounded.Search,
                    onClick = onManualSearch,
                    modifier = Modifier.height(42.dp)
                )
            }
        }
    }
}

/**
 * Forest Glass Bento card inside BookDetailScreen showing all books in the cycle STRICTLY IN ORDER (1, 2, 3...).
 * Highlights the current book and provides a 1-tap "Следующая книга цикла" button.
 */
@Composable
fun CycleOrderSection(
    seriesName: String,
    currentBookUrl: String,
    currentBookTitle: String,
    cycleBooks: List<List<Book>>,
    loadingCycle: Boolean,
    store: Store,
    onOpenCycleBook: (Book, List<Book>) -> Unit,
    onPlayCycleBook: (Book, List<Book>) -> Unit,
    onOpenFullCycleSearch: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val currentNorm = remember(currentBookTitle) { norm(currentBookTitle) }
    val currentIdx = remember(cycleBooks, currentBookUrl, currentNorm) {
        val byUrl = cycleBooks.indexOfFirst { grp -> grp.any { it.url == currentBookUrl } }
        if (byUrl >= 0) byUrl
        else cycleBooks.indexOfFirst { grp ->
            val t = norm(store.resolveDisplayTitle(grp.first().url, grp.first().title))
            t.isNotBlank() && t == currentNorm
        }
    }
    val nextGroup = remember(cycleBooks, currentIdx) {
        if (currentIdx >= 0 && currentIdx + 1 < cycleBooks.size) cycleBooks[currentIdx + 1] else null
    }

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        highlightBorder = true,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenFullCycleSearch),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(skin.accent.copy(alpha = 0.2f))
                    .border(1.dp, skin.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.LibraryBooks, null, tint = skin.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (cycleBooks.isNotEmpty()) "ЦИКЛ ПО ПОРЯДКУ · КНИГ: ${cycleBooks.size}" else "ЦИКЛ / СЕРИЯ",
                    color = skin.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
                Text(
                    text = seriesName,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = skin.accent)
        }

        if (loadingCycle) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = skin.accent, strokeWidth = 2.dp)
                Text("Загружаем порядок книг цикла…", color = skin.subtleText, fontSize = 12.sp)
            }
        } else if (cycleBooks.size > 1) {
            if (nextGroup != null) {
                val nextLead = nextGroup.first()
                val nextTitle = store.resolveDisplayTitle(nextLead.url, nextLead.title)
                Spacer(Modifier.height(10.dp))
                GoldenActionButton(
                    text = "Следующая: ${nextTitle.take(26)}",
                    icon = Icons.Rounded.SkipNext,
                    height = 42.dp,
                    onClick = { onOpenCycleBook(nextLead, nextGroup) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = skin.divider, thickness = 0.8.dp)
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                cycleBooks.forEachIndexed { idx, grp ->
                    val lead = grp.first()
                    val isCurrent = idx == currentIdx
                    val title = store.resolveDisplayTitle(lead.url, lead.title)
                    val rawNum = lead.seriesNum.ifBlank { store.bookSeriesNum(lead.url) }
                    val ord = extractBookOrderNumber(rawNum, title, lead.snippet)
                    val numLabel = formatOrderLabel(ord, rawNum).ifBlank { "${idx + 1}" }
                    val dur = lead.dur.ifBlank { store.bookDurStr(lead.url) }
                    val sub = listOfNotNull(
                        if (isCurrent) "Текущая книга" else "Книга $numLabel",
                        if (grp.size > 1) "${grp.size} озвучки" else lead.site,
                        dur.ifBlank { null }
                    ).joinToString(" · ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isCurrent) skin.accent.copy(alpha = 0.16f) else skin.cardBg.copy(alpha = 0.82f))
                            .border(
                                width = if (isCurrent) 1.2.dp else 0.75.dp,
                                color = if (isCurrent) skin.accent else skin.cardBorder,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { if (!isCurrent) onOpenCycleBook(lead, grp) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (isCurrent) skin.accentButton else skin.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = numLabel.take(3),
                                color = if (isCurrent) Color(0xFF141006) else skin.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = title,
                                color = if (isCurrent) skin.accent else cs.onSurface,
                                fontSize = 13.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sub,
                                color = if (isCurrent) skin.accent.copy(alpha = 0.85f) else skin.subtleText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isCurrent) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(skin.accentGradient)
                                    .clickable { onPlayCycleBook(lead, grp) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "Слушать", tint = Color(0xFF141006), modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive Forest Glass Detailed Genre Search Builder:
 * Main Genre -> Multi-select Subgenres -> Format (All/Cycles/Single) -> Duration -> Optional Keywords.
 */
@Composable
fun GenreSearchBuilderCard(
    filter: GenreFilter,
    onFilterChange: (GenreFilter) -> Unit,
    onRunGenreSearch: () -> Unit,
    onReset: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val activeCategory = remember(filter.mainGenre) {
        GENRE_CATEGORIES.firstOrNull { it.name == filter.mainGenre } ?: GENRE_CATEGORIES.first()
    }

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        highlightBorder = true,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = skin.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Подробный поиск по жанрам",
                color = cs.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (filter.hasQuery() || filter.formatFilter != 0 || filter.durationFilter != 0) {
                Text(
                    text = "Сбросить",
                    color = skin.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onReset)
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("1. Основной жанр", color = skin.subtleText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            GENRE_CATEGORIES.forEach { cat ->
                val selected = filter.mainGenre == cat.name
                ForestChip(
                    label = cat.name,
                    selected = selected,
                    onClick = {
                        onFilterChange(
                            filter.copy(
                                mainGenre = cat.name,
                                subgenres = emptySet()
                            )
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(11.dp))
        val subHeader = if (filter.mainGenre.isNotBlank()) {
            "2. Поджанры · ${activeCategory.name} (можно выбрать несколько)"
        } else {
            "2. Выберите жанр выше или популярный поджанр"
        }
        Text(subHeader, color = skin.subtleText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))

        val subgenresList = if (filter.mainGenre.isNotBlank()) activeCategory.subgenres else SMART_TAGS
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            subgenresList.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    rowItems.forEach { sg ->
                        val picked = sg in filter.subgenres
                        ForestChip(
                            label = sg,
                            selected = picked,
                            onClick = {
                                val next = if (picked) filter.subgenres - sg else filter.subgenres + sg
                                onFilterChange(filter.copy(subgenres = next))
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(11.dp))
        Text("3. Формат и длительность", color = skin.subtleText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            listOf("Любые" to 0, "Только циклы" to 1, "Одиночные" to 2).forEach { (lbl, code) ->
                ForestChip(
                    label = lbl,
                    selected = filter.formatFilter == code,
                    onClick = { onFilterChange(filter.copy(formatFilter = code)) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            listOf("Любая длина" to 0, "До 5 ч" to 1, "5–15 ч" to 2, "Более 15 ч" to 3).forEach { (lbl, code) ->
                ForestChip(
                    label = lbl,
                    selected = filter.durationFilter == code,
                    onClick = { onFilterChange(filter.copy(durationFilter = code)) }
                )
            }
        }

        Spacer(Modifier.height(11.dp))
        ShelestSearchPill(
            value = filter.extraKeywords,
            onValueChange = { onFilterChange(filter.copy(extraKeywords = it)) },
            onSearch = onRunGenreSearch,
            placeholder = "Уточнить: автор, чтец, мир, тег..."
        )

        Spacer(Modifier.height(12.dp))
        GoldenActionButton(
            text = "Подобрать книги",
            icon = Icons.Rounded.Search,
            height = 46.dp,
            enabled = filter.hasQuery(),
            onClick = onRunGenreSearch,
            modifier = Modifier.fillMaxWidth()
        )
    }
}


/**
 * Forest Glass modal for adding/opening any audiobook by URL right from the Search screen.
 * Supports full audiobook web pages (any of 50+ sites), direct .mp3/.m4b/.m3u8 audio links, .m3u playlists, and Telegram links.
 */
@Composable
fun AddBookByLinkDialog(
    initialUrl: String = "",
    onConfirm: (url: String, customTitle: String, addToFavorites: Boolean) -> String?,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current
    val shape = RoundedCornerShape(26.dp)

    var urlDraft by remember(initialUrl) { mutableStateOf(initialUrl) }
    var titleDraft by remember { mutableStateOf("") }
    var saveToFav by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }

    val parsedPreview = remember(urlDraft) { normalizeBookLink(urlDraft) }

    fun submit() {
        val err = onConfirm(urlDraft.trim(), titleDraft.trim(), saveToFav)
        if (err.isNullOrBlank()) {
            onDismiss()
        } else {
            errorMsg = err
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(18.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddLink,
                            contentDescription = null,
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Книга по ссылке",
                            color = cs.onBackground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Яндекс Книги, ВК, сайты книг, MP3, M4B",
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    GlassCircleButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        size = 34.dp,
                        onClick = onDismiss
                    )
                }

                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = {
                        urlDraft = it
                        errorMsg = ""
                    },
                    label = { Text("Ссылка на книгу или аудио", fontSize = 12.sp) },
                    placeholder = { Text("https://knigavuhe.org/book/...", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ForestOutlineButton(
                        text = "Вставить из буфера",
                        icon = Icons.Rounded.ContentPaste,
                        onClick = {
                            val clipText = clipboard.getText()?.text?.trim().orEmpty()
                            if (clipText.isNotBlank()) {
                                urlDraft = clipText
                                errorMsg = ""
                            } else {
                                errorMsg = "Буфер обмена пуст"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (urlDraft.isNotBlank()) {
                        ForestOutlineButton(
                            text = "Очистить",
                            onClick = { urlDraft = ""; errorMsg = "" }
                        )
                    }
                }

                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Название (необязательно)", fontSize = 12.sp) },
                    placeholder = { Text("Определится автоматически", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ForestChip(
                        label = if (saveToFav) "Сохранить в избранное" else "Только открыть",
                        selected = saveToFav,
                        leadingIcon = if (saveToFav) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                        onClick = { saveToFav = !saveToFav }
                    )
                }

                if (parsedPreview != null && errorMsg.isBlank()) {
                    val hint = when {
                        YandexBooksClient.isYandexBooksUrl(parsedPreview) -> "Яндекс Книги — загрузим обложку, автора и главы"
                        VkAudiobooksClient.isVkUrl(parsedPreview) -> "ВК Аудиокниги — загрузим пост, главы и запустим в плеере"
                        isDirectAudioStreamUrl(parsedPreview) -> "Прямой аудиопоток — откроется мгновенно"
                        isDirectM3uPlaylistUrl(parsedPreview) -> "Плейлист M3U — загрузим все главы"
                        else -> "Веб-страница книги — извлечём обложку, описание и главы"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Verified, null, tint = skin.accent, modifier = Modifier.size(16.dp))
                        Text(hint, color = skin.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }

                if (errorMsg.isNotBlank()) {
                    Text(
                        text = errorMsg,
                        color = cs.error,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }

                GoldenActionButton(
                    text = if (saveToFav) "Добавить и открыть" else "Открыть книгу",
                    icon = Icons.Rounded.AddLink,
                    enabled = urlDraft.isNotBlank(),
                    onClick = { submit() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}


/**
 * Collapsible Forest Glass Cycle Folder for "Моя библиотека" (groups cycle books strictly in order 1, 2, 3...).
 */
@Composable
fun LibraryCycleFolderCard(
    cycleName: String,
    books: List<Book>,
    store: Store,
    onOpenBook: (Book) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    var expanded by remember(cycleName) { mutableStateOf(true) }

    val finishedCount = remember(books) { books.count { store.status(it.url) == 1 } }

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        highlightBorder = true,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(skin.accent.copy(alpha = 0.2f))
                    .border(1.dp, skin.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.LibraryBooks, null, tint = skin.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ЦИКЛ · КНИГ: ${books.size}" + if (finishedCount > 0) " · ПРОСЛУШАНО: $finishedCount" else "",
                    color = skin.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
                Text(
                    text = cycleName,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = skin.accent
            )
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = skin.divider, thickness = 0.8.dp)
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                books.forEachIndexed { idx, b ->
                    val title = store.resolveDisplayTitle(b.url, b.title)
                    val rawNum = b.seriesNum.ifBlank { store.bookSeriesNum(b.url) }
                    val ord = extractBookOrderNumber(rawNum, title, b.snippet)
                    val numLabel = formatOrderLabel(ord, rawNum).ifBlank { "${idx + 1}" }
                    val statusVal = store.status(b.url)
                    val isOffline = store.hasOfflineBook(b.url)
                    val author = b.author.ifBlank { store.author(b.url) }
                    val sub = listOfNotNull(
                        when (statusVal) {
                            1 -> "Прослушано ✓"
                            2 -> "Отложено"
                            else -> "Книга $numLabel"
                        },
                        author.ifBlank { null },
                        if (isOffline) "Офлайн" else b.site
                    ).joinToString(" · ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(skin.cardBg.copy(alpha = 0.84f))
                            .border(0.75.dp, skin.cardBorder, RoundedCornerShape(14.dp))
                            .clickable { onOpenBook(b) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (statusVal == 1) skin.accentButton else skin.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = numLabel.take(3),
                                color = if (statusVal == 1) Color(0xFF141006) else skin.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        BookCover(
                            url = b.cover,
                            title = title,
                            modifier = Modifier.size(36.dp, 48.dp),
                            cornerRadius = 7.dp
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = title,
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sub,
                                color = if (statusVal == 1) skin.accent else skin.subtleText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = skin.subtleText, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * Enhanced Bookmark / Quote card with Copy, Edit, and Delete actions for LibraryScreen.
 */
@Composable
fun BookmarkQuoteCard(
    mark: Mark,
    displayTitle: String,
    dateStr: String,
    onJump: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    ForestGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(12.dp),
        onClick = onJump
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(
                url = mark.b.cover,
                title = displayTitle,
                modifier = Modifier.size(44.dp, 58.dp),
                cornerRadius = 9.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = displayTitle,
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull("Часть ${mark.ch + 1} · ${fmt(mark.pos)}", dateStr.ifBlank { null }).joinToString(" · "),
                    color = skin.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Icon(Icons.Rounded.PlayArrow, "Перейти", tint = skin.accent, modifier = Modifier.size(22.dp))
        }

        if (mark.note.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = skin.cardBgAlt,
                border = BorderStroke(0.75.dp, skin.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = mark.note,
                    color = cs.onSurface.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ForestOutlineButton(
                text = "Копировать",
                icon = Icons.Rounded.ContentCopy,
                onClick = onCopy,
                modifier = Modifier.weight(1f)
            )
            ForestOutlineButton(
                text = "Изм.",
                icon = Icons.Rounded.Edit,
                onClick = onEdit
            )
            ForestOutlineButton(
                text = "",
                icon = Icons.Rounded.DeleteOutline,
                onClick = onDelete
            )
        }
    }
}


/**
 * Forest Glass 7-day listening activity bar chart card (Settings & History/Stats).
 */
@Composable
fun WeeklyStatsCard(
    days: List<DayListenStat>,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    val totalWeekMs = remember(days) { days.sumOf { it.listenedMs } }
    val maxDayMs = remember(days) { days.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L }

    ForestGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        brush = skin.libraryBentoGradient,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(skin.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ShowChart, null, tint = skin.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Статистика за 7 дней",
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "По дням недели",
                    color = skin.subtleText,
                    fontSize = 11.sp
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = skin.accent.copy(alpha = 0.16f),
                border = BorderStroke(0.8.dp, skin.accent.copy(alpha = 0.45f))
            ) {
                Text(
                    text = fmtHoursShort(totalWeekMs),
                    color = skin.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            days.forEach { d ->
                val mins = (d.listenedMs / 60_000L).toInt()
                val frac = if (totalWeekMs > 0L) (d.listenedMs.toFloat() / maxDayMs.toFloat()).coerceIn(0f, 1f) else 0f
                val barHeight = if (d.listenedMs > 0L) (12f + frac * 62f).dp else 6.dp
                val valueLabel = when {
                    mins >= 60 -> "${mins / 60}ч"
                    mins > 0 -> "${mins}м"
                    else -> ""
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = valueLabel,
                        color = if (d.isToday) skin.accent else skin.subtleText,
                        fontSize = 9.sp,
                        fontWeight = if (d.isToday) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .height(barHeight)
                            .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                            .then(
                                when {
                                    d.isToday && d.listenedMs > 0L -> Modifier.background(skin.accentVerticalGradient)
                                    d.listenedMs > 0L -> Modifier.background(skin.accent.copy(alpha = 0.65f))
                                    else -> Modifier.background(skin.cardBorder.copy(alpha = 0.6f))
                                }
                            )
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = d.dayLabel,
                        color = if (d.isToday) skin.accent else skin.subtleText,
                        fontSize = 11.sp,
                        fontWeight = if (d.isToday) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Данные по дням накапливаются с этого обновления.",
            color = skin.subtleText,
            fontSize = 10.sp
        )
    }
}

/**
 * Reusable Sleep Timer Schedule editor used in both Player Sleep Sheet and Settings.
 */
@Composable
fun SleepScheduleEditorCard(
    enabled: Boolean,
    startMin: Int,
    endMin: Int,
    durationMin: Int,
    endChapter: Boolean,
    isCurrentlyActiveWindow: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onStartMinChange: (Int) -> Unit,
    onEndMinChange: (Int) -> Unit,
    onDurationChange: (Int, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Расписание таймера сна", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (enabled) {
                        val durLabel = if (endChapter) "до конца главы" else "$durationMin мин"
                        val nowTag = if (isCurrentlyActiveWindow) " · сейчас активно" else ""
                        "С ${fmtClockMin(startMin)} до ${fmtClockMin(endMin)} ($durLabel)$nowTag"
                    } else {
                        "Автоматически запускает таймер сна ночью"
                    },
                    color = if (enabled && isCurrentlyActiveWindow) skin.accent else skin.subtleText,
                    fontSize = 11.sp
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggleEnabled)
        }

        if (enabled) {
            // Quick overnight presets
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple("21:30–06:00", 21 * 60 + 30, 6 * 60),
                    Triple("22:30–06:00", 22 * 60 + 30, 6 * 60),
                    Triple("23:00–07:00", 23 * 60, 7 * 60),
                    Triple("00:00–07:00", 0, 7 * 60)
                ).forEach { (lbl, sM, eM) ->
                    ForestChip(
                        label = lbl,
                        selected = startMin == sM && endMin == eM,
                        onClick = {
                            onStartMinChange(sM)
                            onEndMinChange(eM)
                        }
                    )
                }
            }

            // Fine +/- 30 min steppers for Start and End
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = skin.cardBgAlt,
                    border = BorderStroke(0.8.dp, skin.cardBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { onStartMinChange(((startMin - 30) % 1440 + 1440) % 1440) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, "Раньше", tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Начало", color = skin.subtleText, fontSize = 10.sp)
                            Text(fmtClockMin(startMin), color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { onStartMinChange((startMin + 30) % 1440) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Add, "Позже", tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = skin.cardBgAlt,
                    border = BorderStroke(0.8.dp, skin.cardBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { onEndMinChange(((endMin - 30) % 1440 + 1440) % 1440) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, "Раньше", tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Конец", color = skin.subtleText, fontSize = 10.sp)
                            Text(fmtClockMin(endMin), color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { onEndMinChange((endMin + 30) % 1440) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Add, "Позже", tint = skin.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Scheduled duration selector
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(15, 30, 45, 60).forEach { m ->
                    ForestChip(
                        label = "$m мин",
                        selected = !endChapter && durationMin == m,
                        onClick = { onDurationChange(m, false) }
                    )
                }
                ForestChip(
                    label = "До конца главы",
                    selected = endChapter,
                    onClick = { onDurationChange(durationMin, true) }
                )
            }
        }
    }
}


/**
 * Forest Glass in-app Яндекс Книги (books.yandex.ru) login dialog.
 * Tab 0: Built-in WebView on passport.yandex.ru -> books.yandex.ru capturing session cookies + any OAuth token.
 * Tab 1: Fallback OAuth token / redirect URL paste.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YandexBooksAuthDialog(
    checking: Boolean,
    errorMessage: String,
    onCredentialsCaptured: (cookie: String, token: String) -> Unit,
    onOpenInBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current
    val shape = RoundedCornerShape(26.dp)

    var authTab by remember { mutableStateOf(0) } // 0 = Войти здесь (WebView), 1 = По токену
    var tokenDraft by remember { mutableStateOf("") }
    var capturedOnce by remember { mutableStateOf(false) }

    fun collectYandexCookies(): String {
        val cm = CookieManager.getInstance()
        val parts = listOf(
            cm.getCookie("https://books.yandex.ru").orEmpty(),
            cm.getCookie("https://music.yandex.ru").orEmpty(),
            cm.getCookie("https://yandex.ru").orEmpty()
        ).filter { it.isNotBlank() }
        val dedup = LinkedHashMap<String, String>()
        for (p in parts) {
            for (pair in p.split(';')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim()
                    val v = pair.substring(eq + 1).trim()
                    if (k.isNotBlank()) dedup[k] = v
                }
            }
        }
        return dedup.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    Dialog(onDismissRequest = { if (!checking) onDismiss() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoStories,
                            contentDescription = null,
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Вход в Яндекс Книги",
                            color = cs.onBackground,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Для синхронизации полки и прямого доступа",
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!checking) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            size = 34.dp,
                            onClick = onDismiss
                        )
                    }
                }

                ForestSegmentedBar(
                    labels = listOf("Войти здесь", "По токену"),
                    selectedIndex = authTab,
                    onSelect = { authTab = it }
                )

                if (checking) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = skin.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Проверяем аккаунт Яндекс Книг…", color = cs.onBackground, fontSize = 13.sp)
                    }
                } else if (authTab == 0) {
                    Text(
                        text = "Войдите в Яндекс ID ниже. После перехода на books.yandex.ru сессия сохранится автоматически (или нажмите «Подтвердить вход»).",
                        color = skin.subtleText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, skin.cardBorder, RoundedCornerShape(16.dp))
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { viewCtx ->
                                WebView(viewCtx).apply {
                                    val cm = CookieManager.getInstance()
                                    cm.setAcceptCookie(true)
                                    cm.setAcceptThirdPartyCookies(this, true)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.userAgentString = Net.realChromeUa(viewCtx)
                                    webViewClient = object : WebViewClient() {
                                        private fun checkState(u: String?) {
                                            if (u.isNullOrBlank() || capturedOnce) return
                                            val tk = YandexBooksClient.extractTokenFromText(u).orEmpty()
                                            val ck = collectYandexCookies()
                                            val onBooks = u.contains("books.yandex.ru", ignoreCase = true) &&
                                                !u.contains("passport.yandex", ignoreCase = true)
                                            if (tk.isNotBlank() || (onBooks && ("Session_id=" in ck || "yandex_login=" in ck))) {
                                                capturedOnce = true
                                                onCredentialsCaptured(ck, tk)
                                            }
                                        }

                                        override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                            checkState(req.url?.toString())
                                            return false
                                        }

                                        override fun onPageFinished(v: WebView, url: String?) {
                                            CookieManager.getInstance().flush()
                                            checkState(url)
                                        }
                                    }
                                    loadUrl(YandexBooksClient.LOGIN_URL)
                                }
                            }
                        )
                    }
                    GoldenActionButton(
                        text = "Подтвердить вход",
                        icon = Icons.Rounded.Verified,
                        height = 42.dp,
                        onClick = {
                            CookieManager.getInstance().flush()
                            onCredentialsCaptured(collectYandexCookies(), "")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "1. Нажмите «Открыть Яндекс OAuth» и войдите в браузере.\n2. Скопируйте адресную строку целиком (#access_token=...) и вставьте ниже.",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    ForestOutlineButton(
                        text = "Открыть Яндекс OAuth в браузере",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = onOpenInBrowser,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("Ссылка из браузера или токен", fontSize = 12.sp) },
                        placeholder = { Text("https://music.yandex.ru/#access_token=...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Вставить",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isNotBlank()) tokenDraft = clip
                            },
                            modifier = Modifier.weight(1f)
                        )
                        GoldenActionButton(
                            text = "Подключить",
                            icon = Icons.Rounded.Verified,
                            height = 38.dp,
                            enabled = tokenDraft.isNotBlank(),
                            onClick = { onCredentialsCaptured("", tokenDraft) },
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }

                if (errorMessage.isNotBlank()) {
                    Text(
                        text = errorMessage,
                        color = cs.error,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

/**
 * Forest Glass optional VK login dialog (for accessing personal VK audio playlists & direct VK wall streams).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VkAuthDialog(
    checking: Boolean,
    errorMessage: String,
    onCredentialsCaptured: (cookie: String, token: String) -> Unit,
    onOpenInBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current
    val shape = RoundedCornerShape(26.dp)

    var authTab by remember { mutableStateOf(0) } // 0 = Войти здесь (WebView), 1 = По токену
    var tokenDraft by remember { mutableStateOf("") }
    var capturedOnce by remember { mutableStateOf(false) }

    fun collectVkCookies(): String {
        val cm = CookieManager.getInstance()
        val parts = listOf(
            cm.getCookie("https://m.vk.com").orEmpty(),
            cm.getCookie("https://vk.com").orEmpty(),
            cm.getCookie("https://m.vk.ru").orEmpty(),
            cm.getCookie("https://vk.ru").orEmpty(),
            cm.getCookie("https://id.vk.com").orEmpty(),
            cm.getCookie("https://id.vk.ru").orEmpty()
        ).filter { it.isNotBlank() }
        val dedup = LinkedHashMap<String, String>()
        for (p in parts) {
            for (pair in p.split(';')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim()
                    val v = pair.substring(eq + 1).trim()
                    if (k.isNotBlank()) dedup[k] = v
                }
            }
        }
        return dedup.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    Dialog(onDismissRequest = { if (!checking) onDismiss() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Вход в ВКонтакте",
                            color = cs.onBackground,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Необязательно · открывает «Мои в ВК»",
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!checking) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            size = 34.dp,
                            onClick = onDismiss
                        )
                    }
                }

                ForestSegmentedBar(
                    labels = listOf("Войти здесь", "По токену"),
                    selectedIndex = authTab,
                    onSelect = { authTab = it }
                )

                if (checking) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = skin.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Проверяем аккаунт ВКонтакте…", color = cs.onBackground, fontSize = 13.sp)
                    }
                } else if (authTab == 0) {
                    Text(
                        text = "Войдите в ВКонтакте ниже — после загрузки ленты сессия сохранится автоматически (или нажмите «Подтвердить вход»).",
                        color = skin.subtleText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, skin.cardBorder, RoundedCornerShape(16.dp))
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { viewCtx ->
                                WebView(viewCtx).apply {
                                    val cm = CookieManager.getInstance()
                                    cm.setAcceptCookie(true)
                                    cm.setAcceptThirdPartyCookies(this, true)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.userAgentString = Net.realChromeUa(viewCtx)
                                    webViewClient = object : WebViewClient() {
                                        private fun checkState(u: String?) {
                                            if (u.isNullOrBlank() || capturedOnce) return
                                            val tk = VkAudiobooksClient.extractTokenFromText(u).orEmpty()
                                            val ck = collectVkCookies()
                                            val onAuthPage = u.contains("id.vk.", ignoreCase = true) ||
                                                u.contains("/login", ignoreCase = true) ||
                                                u.contains("/auth", ignoreCase = true)
                                            if (tk.isNotBlank() || (!onAuthPage && "remixsid=" in ck)) {
                                                capturedOnce = true
                                                onCredentialsCaptured(ck, tk)
                                            }
                                        }

                                        override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                            checkState(req.url?.toString())
                                            return false
                                        }

                                        override fun onPageFinished(v: WebView, url: String?) {
                                            CookieManager.getInstance().flush()
                                            checkState(url)
                                        }
                                    }
                                    loadUrl(VkAudiobooksClient.LOGIN_URL)
                                }
                            }
                        )
                    }
                    GoldenActionButton(
                        text = "Подтвердить вход",
                        icon = Icons.Rounded.Verified,
                        height = 42.dp,
                        onClick = {
                            CookieManager.getInstance().flush()
                            onCredentialsCaptured(collectVkCookies(), "")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "1. Нажмите «Открыть ВК OAuth» и разрешите доступ.\n2. Скопируйте адресную строку целиком (#access_token=...) и вставьте ниже.",
                        color = skin.subtleText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    ForestOutlineButton(
                        text = "Открыть ВК OAuth в браузере",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = onOpenInBrowser,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("Ссылка из браузера или токен ВК", fontSize = 12.sp) },
                        placeholder = { Text("https://oauth.vk.com/blank.html#access_token=...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Вставить",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isNotBlank()) tokenDraft = clip
                            },
                            modifier = Modifier.weight(1f)
                        )
                        GoldenActionButton(
                            text = "Подключить",
                            icon = Icons.Rounded.Verified,
                            height = 38.dp,
                            enabled = tokenDraft.isNotBlank(),
                            onClick = { onCredentialsCaptured("", tokenDraft) },
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }

                if (errorMessage.isNotBlank()) {
                    Text(
                        text = errorMessage,
                        color = cs.error,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}


/**
 * Forest Glass dialog for configuring automatic cloud position & library sync
 * via private GitHub Gist OR WebDAV (Яндекс Диск / Nextcloud / etc.).
 */
@Composable
fun CloudSyncSetupDialog(
    initialProvider: Int,
    initialGithubToken: String,
    initialWebdavUrl: String,
    initialWebdavUser: String,
    initialWebdavPass: String,
    syncBusy: Boolean,
    errorMessage: String,
    onOpenUrl: (String) -> Unit,
    onSaveGithub: (token: String) -> Unit,
    onSaveWebdav: (url: String, user: String, pass: String) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val skin = LocalShelestSkin.current
    val clipboard = LocalClipboardManager.current
    val shape = RoundedCornerShape(26.dp)

    var providerTab by remember(initialProvider) {
        mutableStateOf(if (initialProvider == SyncManager.PROVIDER_WEBDAV) 1 else 0)
    }
    var ghToken by remember(initialGithubToken) { mutableStateOf(initialGithubToken) }
    var wdUrl by remember(initialWebdavUrl) {
        mutableStateOf(initialWebdavUrl.ifBlank { SyncManager.DEFAULT_WEBDAV_URL })
    }
    var wdUser by remember(initialWebdavUser) { mutableStateOf(initialWebdavUser) }
    var wdPass by remember(initialWebdavPass) { mutableStateOf(initialWebdavPass) }

    Dialog(onDismissRequest = { if (!syncBusy) onDismiss() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(skin.bgGradient)
                .border(1.2.dp, skin.accent.copy(alpha = 0.55f), shape)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudSync,
                            contentDescription = null,
                            tint = Color(0xFF141006),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Синхронизация позиции",
                            color = cs.onBackground,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Прогресс, избранное и закладки в облаке",
                            color = skin.subtleText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!syncBusy) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            size = 34.dp,
                            onClick = onDismiss
                        )
                    }
                }

                ForestSegmentedBar(
                    labels = listOf("GitHub Gist", "Яндекс Диск / WebDAV"),
                    selectedIndex = providerTab,
                    onSelect = { providerTab = it }
                )

                if (syncBusy) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = skin.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Проверяем подключение и синхронизируем…", color = cs.onBackground, fontSize = 13.sp)
                    }
                } else if (providerTab == 0) {
                    Text(
                        text = "Хранит данные в вашем приватном (секретном) GitHub Gist — безопасно и бесплатно. На втором устройстве введите тот же токен, и Шелест найдёт копию сам.",
                        color = skin.subtleText,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    ForestOutlineButton(
                        text = "Создать токен GitHub (право gist)",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { onOpenUrl(SyncManager.GITHUB_TOKEN_CREATE_URL) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ghToken,
                        onValueChange = { ghToken = it },
                        label = { Text("GitHub Personal Access Token", fontSize = 12.sp) },
                        placeholder = { Text("ghp_...", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ForestOutlineButton(
                            text = "Вставить",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isNotBlank()) ghToken = clip
                            },
                            modifier = Modifier.weight(0.9f)
                        )
                        GoldenActionButton(
                            text = "Подключить",
                            icon = Icons.Rounded.CloudDone,
                            height = 38.dp,
                            enabled = ghToken.trim().length >= 12,
                            onClick = { onSaveGithub(ghToken.trim()) },
                            modifier = Modifier.weight(1.3f)
                        )
                    }
                } else {
                    Text(
                        text = "Для Яндекс Диска укажите логин Яндекса и специальный «Пароль приложения» (раздел WebDAV). Также подходит Nextcloud или свой сервер WebDAV.",
                        color = skin.subtleText,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    ForestOutlineButton(
                        text = "Создать пароль приложения Яндекса",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { onOpenUrl(SyncManager.YANDEX_APPPASS_URL) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = wdUrl,
                        onValueChange = { wdUrl = it },
                        label = { Text("Адрес WebDAV", fontSize = 12.sp) },
                        placeholder = { Text("https://webdav.yandex.ru", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = wdUser,
                        onValueChange = { wdUser = it },
                        label = { Text("Логин / Email", fontSize = 12.sp) },
                        placeholder = { Text("user@yandex.ru", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = wdPass,
                        onValueChange = { wdPass = it },
                        label = { Text("Пароль приложения", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GoldenActionButton(
                        text = "Подключить и синхронизировать",
                        icon = Icons.Rounded.CloudDone,
                        height = 42.dp,
                        enabled = wdUrl.isNotBlank() && wdUser.isNotBlank() && wdPass.isNotBlank(),
                        onClick = { onSaveWebdav(wdUrl.trim(), wdUser.trim(), wdPass) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMessage.isNotBlank()) {
                    Text(
                        text = errorMessage,
                        color = cs.error,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}
