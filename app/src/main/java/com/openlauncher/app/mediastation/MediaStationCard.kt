package com.openlauncher.app.mediastation

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.R
import com.openlauncher.app.data.DEFAULT_MEDIA_PAUSE_TIMEOUT_MINUTES
import com.openlauncher.app.data.WeatherData
import com.openlauncher.app.mediastation.ui.MediaStationViewModel
import com.openlauncher.app.mediastation.ui.MoviesHubView
import com.openlauncher.app.ui.components.CockpitCardShape
import com.openlauncher.app.ui.components.CockpitWeatherCard
import com.openlauncher.app.ui.theme.LocalCockpitColors

/** Top-level states of the Media Station card. */
enum class MediaStationState { IDLE, MOVIES, YOUTUBE }

private enum class MediaStationDisplayMode { IDLE, WEATHER, MOVIES, YOUTUBE }

private val CardShape = CockpitCardShape

/**
 * Top-right "Media Station" card. IDLE shows a split Movies | YouTube chooser (or contextual
 * live weather when triggered by sustained audio playback); each sub-view cross-fades within
 * the same rounded perimeter.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaStationCard(
    state: MediaStationState,
    onStateChange: (MediaStationState) -> Unit,
    mediaStationViewModel: MediaStationViewModel,
    showWeather: Boolean = false,
    weather: WeatherData? = null,
    isWeatherLoading: Boolean = false,
    accent: Color = Color(0xFF2979FF),
    onRefreshWeather: () -> Unit = {},
    onDismissWeather: () -> Unit = {},
    mediaPauseTimeoutMinutes: Int = DEFAULT_MEDIA_PAUSE_TIMEOUT_MINUTES,
    onMediaPauseTimeoutChange: (Int) -> Unit = {},
    isCompactHeight: Boolean = false,
    isHomeVisible: Boolean = true,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    cardShape: RoundedCornerShape = CardShape,
    modifier: Modifier = Modifier
) {
    val colors = LocalCockpitColors.current
    val displayMode = when {
        state == MediaStationState.MOVIES -> MediaStationDisplayMode.MOVIES
        state == MediaStationState.YOUTUBE -> MediaStationDisplayMode.YOUTUBE
        showWeather -> MediaStationDisplayMode.WEATHER
        else -> MediaStationDisplayMode.IDLE
    }

    Box(
        modifier = modifier
            .clip(cardShape)
            .background(colors.cardSurface)
            .border(1.dp, colors.cardBorderBrush, cardShape)
    ) {
        AnimatedContent(
            targetState = displayMode,
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(200)) },
            label = "mediaStation",
            modifier = Modifier.fillMaxSize()
        ) { target ->
            when (target) {
                MediaStationDisplayMode.IDLE -> IdleSplit(
                    isCompactHeight = isCompactHeight,
                    onMovies = { onStateChange(MediaStationState.MOVIES) },
                    onYouTube = { onStateChange(MediaStationState.YOUTUBE) },
                    onDoubleClick = onToggleExpand
                )
                MediaStationDisplayMode.WEATHER -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .combinedClickable(onClick = {}, onDoubleClick = onToggleExpand)
                ) {
                    CockpitWeatherCard(
                        weather = weather,
                        isLoading = isWeatherLoading,
                        accent = accent,
                        returnIcon = Icons.Default.VideoLibrary,
                        returnLabel = stringResource(R.string.weather_return_media),
                        returnContentDescription = stringResource(R.string.weather_return_media_desc),
                        onReturnClick = onDismissWeather,
                        onRefreshClick = onRefreshWeather,
                        isCompactHeight = isCompactHeight,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                MediaStationDisplayMode.MOVIES -> MoviesHubView(
                    viewModel = mediaStationViewModel,
                    mediaPauseTimeoutMinutes = mediaPauseTimeoutMinutes,
                    onMediaPauseTimeoutChange = onMediaPauseTimeoutChange,
                    isCompactHeight = isCompactHeight,
                    isHomeVisible = isHomeVisible,
                    onClose = {
                        mediaStationViewModel.resetToCatalog()
                        onStateChange(MediaStationState.IDLE)
                    }
                )
                MediaStationDisplayMode.YOUTUBE -> YouTubeView(
                    viewModel = mediaStationViewModel,
                    isCompactHeight = isCompactHeight,
                    isHomeVisible = isHomeVisible,
                    onClose = {
                        mediaStationViewModel.resetYouTubeState()
                        onStateChange(MediaStationState.IDLE)
                    }
                )
            }
        }

        // Subtle fullscreen toggle when Movies or YouTube is open (or when card is expanded)
        if (displayMode == MediaStationDisplayMode.MOVIES ||
            displayMode == MediaStationDisplayMode.YOUTUBE ||
            isExpanded
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = if (displayMode == MediaStationDisplayMode.IDLE || displayMode == MediaStationDisplayMode.WEATHER) 8.dp else 0.dp, end = if (displayMode == MediaStationDisplayMode.MOVIES || displayMode == MediaStationDisplayMode.YOUTUBE) 48.dp else 8.dp)
                    .size(if (displayMode == MediaStationDisplayMode.MOVIES || displayMode == MediaStationDisplayMode.YOUTUBE) (if (isCompactHeight) 28.dp else 32.dp) else 34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (displayMode == MediaStationDisplayMode.MOVIES || displayMode == MediaStationDisplayMode.YOUTUBE)
                            Color.Transparent
                        else
                            colors.elevatedSurface.copy(alpha = 0.85f)
                    )
                    .clickable(onClick = onToggleExpand)
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun IdleSplit(
    isCompactHeight: Boolean,
    onMovies: () -> Unit,
    onYouTube: () -> Unit,
    onDoubleClick: () -> Unit = {}
) {
    val colors = LocalCockpitColors.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = isCompactHeight || maxHeight < 180.dp
        val iconSize = if (maxHeight < 130.dp) 44.dp else 52.dp
        val labelFontSize = if (compact) 13.sp else 15.sp
        val spacing = if (compact) 8.dp else 10.dp

        Row(Modifier.fillMaxSize()) {
            HalfButton(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                iconRes = R.drawable.ic_dashboard_movies,
                label = stringResource(R.string.card_movies_tv),
                iconSize = iconSize,
                labelFontSize = labelFontSize,
                spacing = spacing,
                onClick = onMovies,
                onDoubleClick = onDoubleClick
            )
            HalfButton(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                iconRes = R.drawable.ic_dashboard_youtube,
                label = stringResource(R.string.card_youtube),
                iconSize = iconSize,
                labelFontSize = labelFontSize,
                spacing = spacing,
                onClick = onYouTube,
                onDoubleClick = onDoubleClick
            )
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .width(1.dp)
                .fillMaxHeight(0.72f)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            colors.hairlineBorder.copy(alpha = 0.85f),
                            Color.Transparent
                        )
                    )
                )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HalfButton(
    modifier: Modifier,
    @DrawableRes iconRes: Int,
    label: String,
    iconSize: Dp,
    labelFontSize: TextUnit,
    spacing: Dp,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit = {}
) {
    val colors = LocalCockpitColors.current
    Box(
        modifier = modifier
            .combinedClickable(onClick = onClick, onDoubleClick = onDoubleClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(iconSize)
            )
            Text(
                text = label,
                color = colors.textPrimary,
                fontSize = labelFontSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Thin top bar with title and "✕" close button, shared by sub-views. */
@Composable
internal fun MediaTopBar(
    title: String,
    onClose: () -> Unit,
    isCompactHeight: Boolean = false
) {
    val colors = LocalCockpitColors.current
    val barHeight = if (isCompactHeight) 28.dp else 32.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(colors.elevatedSurface)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = barHeight)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Text("\u2715", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}