package com.openlauncher.app.ui.screen

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.data.MAX_MEDIA_PAUSE_TIMEOUT_MINUTES
import com.openlauncher.app.data.MIN_MEDIA_PAUSE_TIMEOUT_MINUTES
import com.openlauncher.app.data.SettingsRepository
import com.openlauncher.app.data.SpeedCameraRepository
import com.openlauncher.app.data.WeatherRepository
import com.openlauncher.app.data.effectiveUiScale
import com.openlauncher.app.data.resolvedAccentColor
import com.openlauncher.app.mediastation.MediaStationCard
import com.openlauncher.app.mediastation.MediaStationState
import com.openlauncher.app.mediastation.ui.MediaStationViewModel
import com.openlauncher.app.mediastation.ui.MoviesScreen
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.ui.components.CockpitCardShape
import com.openlauncher.app.ui.components.DrivingAlertBanner
import com.openlauncher.app.ui.theme.*
import com.openlauncher.app.ui.widget.NowPlayingWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val WEATHER_TRIGGER_DELAY_MS = 15_000L
private const val WEATHER_TIMER_POLL_MS = 500L

enum class DashboardLayoutMode {
    PORTRAIT,
    LANDSCAPE_STANDARD,
    ULTRAWIDE
}

private enum class ExpandedDashboardWidget {
    MAP,
    MEDIA_STATION,
    NOW_PLAYING
}

fun resolveDashboardLayoutMode(widthDp: Dp, heightDp: Dp): DashboardLayoutMode {
    val aspectRatio = if (heightDp > 0.dp) widthDp / heightDp else 1.77f
    return when {
        aspectRatio < 1.1f -> DashboardLayoutMode.PORTRAIT
        aspectRatio >= 2.1f -> DashboardLayoutMode.ULTRAWIDE
        else -> DashboardLayoutMode.LANDSCAPE_STANDARD
    }
}

/**
 * Single-activity universal adaptive layout preserving active Map, ExoPlayer, and MediaSession
 * instances across all aspect ratios (Portrait < 1.1, Landscape 1.1..2.1, Ultrawide >= 2.1).
 */
@Composable
fun HomeScreen(
    settings: AppSettings,
    nowPlaying: NowPlayingState?,
    mediaStationState: MediaStationState,
    mediaStationViewModel: MediaStationViewModel,
    onMediaStationStateChange: (MediaStationState) -> Unit,
    homePressTrigger: Int = 0,
    closeMapSearchTrigger: Int = 0,
    collapseWidgetTrigger: Int = 0,
    locationPermissionTrigger: Int = 0,
    navigationEngine: NavigationEngine,
    isHomeVisible: Boolean = true,
    onMapSearchOpenChanged: (Boolean) -> Unit = {},
    onWidgetExpandedChanged: (Boolean) -> Unit = {},
    isCompactHeight: Boolean = LocalPhysicalScreenMetrics.current.isCompactHeight,
    layoutMode: DashboardLayoutMode = resolveDashboardLayoutMode(
        LocalPhysicalScreenMetrics.current.screenWidthDp,
        LocalPhysicalScreenMetrics.current.screenHeightDp
    ),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalCockpitColors.current
    val accent = settings.resolvedAccentColor(colors.isLight)
    val settingsRepo = remember(context) { SettingsRepository(context.applicationContext) }
    val uiScope = rememberCoroutineScope()

    val weatherData by WeatherRepository.weatherState.collectAsStateWithLifecycle()
    val weatherLoading by WeatherRepository.isLoading.collectAsStateWithLifecycle()
    val cachedCameras by SpeedCameraRepository.cameras.collectAsStateWithLifecycle()
    val currentSpeedKmh by navigationEngine.currentSpeedKmh.collectAsStateWithLifecycle()
    val moviesUiState by mediaStationViewModel.uiState.collectAsStateWithLifecycle()
    val youTubeUiState by mediaStationViewModel.youTubeState.collectAsStateWithLifecycle()
    val isVideoPlayingRaw by mediaStationViewModel.isVideoPlaying.collectAsStateWithLifecycle()

    val isVideoPlayerOpen = (mediaStationState == MediaStationState.MOVIES && moviesUiState.screen == MoviesScreen.PLAYER) ||
        (mediaStationState == MediaStationState.YOUTUBE && youTubeUiState.activeStream != null)
    val isVideoActivelyPlaying = isVideoPlayerOpen && isVideoPlayingRaw
    val isMediaHubEligible = mediaStationState == MediaStationState.IDLE && !isVideoPlayerOpen && !isVideoPlayingRaw
    val isMusicActivelyPlaying = nowPlaying?.controller != null && nowPlaying.title.isNotBlank() && nowPlaying.isPlaying

    val clampedPauseTimeoutMinutes = settings.mediaPauseTimeoutMinutes.coerceIn(
        MIN_MEDIA_PAUSE_TIMEOUT_MINUTES,
        MAX_MEDIA_PAUSE_TIMEOUT_MINUTES
    )
    val latestPauseTimeoutMs = rememberUpdatedState(clampedPauseTimeoutMinutes * 60_000L)
    val latestOnMediaStationStateChange by rememberUpdatedState(onMediaStationStateChange)

    var videoWeatherTriggered by remember { mutableStateOf(false) }
    var videoWeatherDismissed by remember { mutableStateOf(false) }
    val latestIsVideoPlaying = rememberUpdatedState(isVideoActivelyPlaying)

    LaunchedEffect(isVideoPlayerOpen) {
        if (!isVideoPlayerOpen) {
            videoWeatherTriggered = false
            videoWeatherDismissed = false
            return@LaunchedEffect
        }
        runPlaybackWeatherTimer(
            isPlayingProvider = { latestIsVideoPlaying.value },
            pauseTimeoutMsProvider = { latestPauseTimeoutMs.value },
            onTriggeredChanged = { videoWeatherTriggered = it },
            onDismissedReset = { videoWeatherDismissed = false },
            onPauseTimeoutExpired = {
                mediaStationViewModel.resetAllToIdle()
                latestOnMediaStationStateChange(MediaStationState.IDLE)
            }
        )
    }

    var musicWeatherTriggered by remember { mutableStateOf(false) }
    var musicWeatherDismissed by remember { mutableStateOf(false) }
    val latestIsMusicPlaying = rememberUpdatedState(isMusicActivelyPlaying)

    LaunchedEffect(isMediaHubEligible) {
        if (!isMediaHubEligible) {
            musicWeatherTriggered = false
            musicWeatherDismissed = false
            return@LaunchedEffect
        }
        runPlaybackWeatherTimer(
            isPlayingProvider = { latestIsMusicPlaying.value },
            pauseTimeoutMsProvider = { latestPauseTimeoutMs.value },
            onTriggeredChanged = { musicWeatherTriggered = it },
            onDismissedReset = { musicWeatherDismissed = false }
        )
    }

    val showWeatherInNowPlaying = isVideoPlayerOpen && videoWeatherTriggered && !videoWeatherDismissed
    val showWeatherInMediaHub = isMediaHubEligible && musicWeatherTriggered && !musicWeatherDismissed

    var expandedWidget by remember { mutableStateOf<ExpandedDashboardWidget?>(null) }
    LaunchedEffect(expandedWidget) {
        onWidgetExpandedChanged(expandedWidget != null)
    }
    LaunchedEffect(homePressTrigger, collapseWidgetTrigger) {
        if (homePressTrigger > 0 || collapseWidgetTrigger > 0) {
            expandedWidget = null
        }
    }
    val toggleExpanded: (ExpandedDashboardWidget) -> Unit = { target ->
        expandedWidget = if (expandedWidget == target) null else target
    }

    val refreshWeather: (Boolean) -> Unit = { force ->
        val lat = navigationEngine.currentLat
        val lon = navigationEngine.currentLon
        uiScope.launch {
            WeatherRepository.refreshIfNeeded(
                lat = lat,
                lon = lon,
                forceRefresh = force
            )
        }
    }

    val hasGpsFix = navigationEngine.hasGpsFix
    LaunchedEffect(navigationEngine, hasGpsFix) {
        while (true) {
            val lat = navigationEngine.currentLat
            val lon = navigationEngine.currentLon
            WeatherRepository.refreshIfNeeded(lat, lon, forceRefresh = false)
            delay(60_000L)
        }
    }

    LaunchedEffect(navigationEngine, hasGpsFix, settings.radarAlertsEnabled) {
        if (!settings.radarAlertsEnabled) return@LaunchedEffect
        while (true) {
            val lat = navigationEngine.currentLat
            val lon = navigationEngine.currentLon
            SpeedCameraRepository.refreshIfNeeded(lat, lon, forceRefresh = false)
            delay(45_000L)
        }
    }

    var dismissedCameraIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var dismissedWeatherTimestamp by remember { mutableStateOf<Long?>(null) }

    val activeCameraAlert = remember(
        cachedCameras,
        navigationEngine.currentLat,
        navigationEngine.currentLon,
        settings.radarAlertsEnabled,
        dismissedCameraIds
    ) {
        if (!settings.radarAlertsEnabled) null
        else SpeedCameraRepository.findNearestAlert(
            lat = navigationEngine.currentLat,
            lon = navigationEngine.currentLon,
            alertRadiusMeters = 450
        )?.takeIf { it.camera.id !in dismissedCameraIds }
    }

    val activeWeatherAlert = remember(weatherData, settings.weatherAlertsEnabled, dismissedWeatherTimestamp) {
        val data = weatherData ?: return@remember null
        if (!settings.weatherAlertsEnabled) return@remember null
        if (data.rainAlertCategory == null) return@remember null
        if (dismissedWeatherTimestamp == data.fetchedAtElapsedMs) return@remember null
        data
    }

    LaunchedEffect(showWeatherInNowPlaying, showWeatherInMediaHub) {
        if (showWeatherInNowPlaying || showWeatherInMediaHub) {
            val lat = navigationEngine.currentLat
            val lon = navigationEngine.currentLon
            WeatherRepository.refreshIfNeeded(lat, lon, forceRefresh = false)
        }
    }

    val physicalMetrics = LocalPhysicalScreenMetrics.current
    val baseDensity = physicalMetrics.baseDensity
    val effectiveUiScale = settings.effectiveUiScale()
    val physicalScreenScale = (minOf(physicalMetrics.screenHeightDp.value, physicalMetrics.screenWidthDp.value) / 480f)
        .coerceIn(0.75f, 1.30f)
    val outerPadPhysical = if (isCompactHeight) (4f * physicalScreenScale).dp.coerceAtLeast(4.dp) else (6f * physicalScreenScale).dp
    val gapPhysical = if (isCompactHeight) (6f * physicalScreenScale).dp.coerceAtLeast(6.dp) else (10f * physicalScreenScale).dp
    val outerPad = (outerPadPhysical.value / effectiveUiScale).dp
    val gapPx = with(baseDensity) { gapPhysical.roundToPx() }
    val maxRightPanelPhysical = when (layoutMode) {
        DashboardLayoutMode.ULTRAWIDE -> 460.dp
        DashboardLayoutMode.LANDSCAPE_STANDARD -> 500.dp
        DashboardLayoutMode.PORTRAIT -> physicalMetrics.screenWidthDp
    }
    val maxRightPanelScaled = (maxRightPanelPhysical.value / effectiveUiScale).dp
    val maxRightPanelPx = with(baseDensity) { maxRightPanelPhysical.roundToPx() }
    val moduleShape = CockpitCardShape

    Box(modifier = modifier.fillMaxSize()) {
        Layout(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = outerPad, bottom = outerPad, end = outerPad),
            content = {
            // Child 0: Native MapLibre Turn-by-Turn Navigator
            Box(modifier = Modifier.fillMaxSize()) {
                NativeNavigatorPanel(
                    accent = accent,
                    accentColorHex = settings.accentColorHex,
                    avoidTolls = settings.avoidTolls,
                    voiceGuidanceEnabled = settings.voiceGuidanceEnabled,
                    nav3dViewEnabled = settings.nav3dViewEnabled,
                    drivingAvatar = settings.drivingAvatar,
                    homeAddressLabel = settings.homeAddressLabel,
                    homeLat = settings.homeLat,
                    homeLon = settings.homeLon,
                    onSaveHomeAddress = { label, lat, lon ->
                        uiScope.launch {
                            settingsRepo.setHomeAddress(label, lat, lon)
                        }
                    },
                    onClearHomeAddress = {
                        uiScope.launch {
                            settingsRepo.clearHomeAddress()
                        }
                    },
                    onToggleAvoidTolls = { enabled ->
                        uiScope.launch {
                            settingsRepo.updateSettings { it.copy(avoidTolls = enabled) }
                        }
                    },
                    onToggleVoiceGuidance = { enabled ->
                        uiScope.launch {
                            settingsRepo.updateSettings { it.copy(voiceGuidanceEnabled = enabled) }
                        }
                    },
                    onToggleNav3dView = { enabled ->
                        uiScope.launch {
                            settingsRepo.updateSettings { it.copy(nav3dViewEnabled = enabled) }
                        }
                    },
                    onSelectDrivingAvatar = { avatar ->
                        uiScope.launch {
                            settingsRepo.updateSettings { it.copy(drivingAvatar = avatar) }
                        }
                    },
                    isCompactHeight = isCompactHeight,
                    moduleShape = moduleShape,
                    homePressTrigger = homePressTrigger,
                    closeSearchTrigger = closeMapSearchTrigger,
                    locationPermissionTrigger = locationPermissionTrigger,
                    navigationEngine = navigationEngine,
                    isHomeVisible = isHomeVisible,
                    onSearchOverlayChanged = onMapSearchOpenChanged,
                    uiScale = effectiveUiScale,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 10.dp)
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.cardSurface.copy(alpha = 0.82f))
                        .border(1.dp, colors.hairlineBorder, RoundedCornerShape(10.dp))
                        .clickable { toggleExpanded(ExpandedDashboardWidget.MAP) }
                ) {
                    Icon(
                        imageVector = if (expandedWidget == ExpandedDashboardWidget.MAP) {
                            Icons.Default.CloseFullscreen
                        } else {
                            Icons.Default.OpenInFull
                        },
                        contentDescription = null,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Child 1: Top/Upper Media Station Card (Movies & TV / YouTube / Contextual Weather)
            MediaStationCard(
                state = mediaStationState,
                onStateChange = onMediaStationStateChange,
                mediaStationViewModel = mediaStationViewModel,
                showWeather = showWeatherInMediaHub,
                weather = weatherData,
                isWeatherLoading = weatherLoading,
                accent = accent,
                onRefreshWeather = { refreshWeather(true) },
                onDismissWeather = { musicWeatherDismissed = true },
                mediaPauseTimeoutMinutes = clampedPauseTimeoutMinutes,
                onMediaPauseTimeoutChange = { minutes ->
                    val clamped = minutes.coerceIn(
                        MIN_MEDIA_PAUSE_TIMEOUT_MINUTES,
                        MAX_MEDIA_PAUSE_TIMEOUT_MINUTES
                    )
                    uiScope.launch {
                        settingsRepo.updateSettings { it.copy(mediaPauseTimeoutMinutes = clamped) }
                    }
                },
                isCompactHeight = isCompactHeight,
                isHomeVisible = isHomeVisible,
                isExpanded = expandedWidget == ExpandedDashboardWidget.MEDIA_STATION,
                onToggleExpand = { toggleExpanded(ExpandedDashboardWidget.MEDIA_STATION) },
                cardShape = moduleShape,
                modifier = (if (expandedWidget == ExpandedDashboardWidget.MEDIA_STATION) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.widthIn(max = maxRightPanelScaled)
                }).onDoubleTapAnywhere {
                    toggleExpanded(ExpandedDashboardWidget.MEDIA_STATION)
                }
            )

            // Child 2: Bottom Music Card (NowPlayingWidget / Contextual Weather)
            Box(
                modifier = (if (expandedWidget == ExpandedDashboardWidget.NOW_PLAYING) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.widthIn(max = maxRightPanelScaled)
                })
                    .clip(moduleShape)
                    .background(colors.cardSurface)
                    .border(1.dp, colors.cardBorderBrush, moduleShape)
                    .onDoubleTapAnywhere {
                        toggleExpanded(ExpandedDashboardWidget.NOW_PLAYING)
                    }
            ) {
                NowPlayingWidget(
                    state = nowPlaying,
                    accent = accent,
                    showWeather = showWeatherInNowPlaying,
                    weather = weatherData,
                    isWeatherLoading = weatherLoading,
                    onRefreshWeather = { refreshWeather(true) },
                    onDismissWeather = { videoWeatherDismissed = true },
                    isCompactHeight = isCompactHeight,
                    isExpanded = expandedWidget == ExpandedDashboardWidget.NOW_PLAYING,
                    onDoubleClick = {},
                    homePressTrigger = homePressTrigger,
                    modifier = Modifier.fillMaxSize()
                )
                if (expandedWidget == ExpandedDashboardWidget.NOW_PLAYING) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.elevatedSurface.copy(alpha = 0.85f))
                            .border(1.dp, colors.hairlineBorder, RoundedCornerShape(10.dp))
                            .clickable { expandedWidget = null }
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloseFullscreen,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val totalW = constraints.maxWidth
        val totalH = constraints.maxHeight

        val activeExpanded = expandedWidget
        if (activeExpanded != null) {
            val fullConstraints = Constraints.fixed(totalW, totalH)
            val hiddenConstraints = Constraints.fixed(1, 1)
            val targetIdx = when (activeExpanded) {
                ExpandedDashboardWidget.MAP -> 0
                ExpandedDashboardWidget.MEDIA_STATION -> 1
                ExpandedDashboardWidget.NOW_PLAYING -> 2
            }
            val placeables = measurables.mapIndexed { idx, measurable ->
                measurable.measure(if (idx == targetIdx) fullConstraints else hiddenConstraints)
            }
            layout(totalW, totalH) {
                placeables[targetIdx].placeRelative(0, 0)
            }
        } else when (layoutMode) {
            DashboardLayoutMode.PORTRAIT -> {
                val availH = (totalH - gapPx).coerceAtLeast(2)
                val mapH = (availH * 0.54f).roundToInt()
                val mediaAreaH = (availH - mapH).coerceAtLeast(2)
                val mediaAvailH = (mediaAreaH - gapPx).coerceAtLeast(2)
                val stationH = (mediaAvailH * 0.58f).roundToInt()
                val nowPlayingH = (mediaAvailH - stationH).coerceAtLeast(1)

                val mapPlaceable = measurables[0].measure(Constraints.fixed(totalW, mapH))
                val stationPlaceable = measurables[1].measure(Constraints.fixed(totalW, stationH))
                val nowPlayingPlaceable = measurables[2].measure(Constraints.fixed(totalW, nowPlayingH))

                layout(totalW, totalH) {
                    mapPlaceable.placeRelative(0, 0)
                    val mediaTopY = mapH + gapPx
                    stationPlaceable.placeRelative(0, mediaTopY)
                    nowPlayingPlaceable.placeRelative(0, mediaTopY + stationH + gapPx)
                }
            }

            DashboardLayoutMode.ULTRAWIDE,
            DashboardLayoutMode.LANDSCAPE_STANDARD -> {
                val mapFraction = if (layoutMode == DashboardLayoutMode.ULTRAWIDE) 0.62f else 0.50f
                val availW = (totalW - gapPx).coerceAtLeast(2)
                val rawRightW = (availW * (1f - mapFraction)).roundToInt()
                val rightW = rawRightW.coerceAtMost(maxRightPanelPx).coerceIn(1, (availW - 1).coerceAtLeast(1))
                val mapW = (availW - rightW).coerceAtLeast(1)
                val rightAvailH = (totalH - gapPx).coerceAtLeast(2)
                val stationH = (rightAvailH * 0.58f).roundToInt()
                val nowPlayingH = (rightAvailH - stationH).coerceAtLeast(1)

                val mapPlaceable = measurables[0].measure(Constraints.fixed(mapW, totalH))
                val stationPlaceable = measurables[1].measure(Constraints.fixed(rightW, stationH))
                val nowPlayingPlaceable = measurables[2].measure(Constraints.fixed(rightW, nowPlayingH))

                layout(totalW, totalH) {
                    mapPlaceable.placeRelative(0, 0)
                    val rightX = mapW + gapPx
                    stationPlaceable.placeRelative(rightX, 0)
                    nowPlayingPlaceable.placeRelative(rightX, stationH + gapPx)
                }
            }
        }
    }

        DrivingAlertBanner(
            cameraAlert = activeCameraAlert,
            currentSpeedKmh = currentSpeedKmh,
            weatherAlert = activeWeatherAlert,
            onDismissCamera = { camId -> dismissedCameraIds = dismissedCameraIds + camId },
            onDismissWeather = { dismissedWeatherTimestamp = weatherData?.fetchedAtElapsedMs },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = outerPad + 8.dp, start = 12.dp, end = 12.dp)
        )
    }
}

/**
 * Accumulates active playback time up to [WEATHER_TRIGGER_DELAY_MS] while keeping paused media
 * and contextual weather alive up to the configured timeout before resetting back to idle.
 */
private suspend fun runPlaybackWeatherTimer(
    isPlayingProvider: () -> Boolean,
    pauseTimeoutMsProvider: () -> Long,
    onTriggeredChanged: (Boolean) -> Unit,
    onDismissedReset: () -> Unit,
    onPauseTimeoutExpired: () -> Unit = {}
) {
    var activeAccumMs = 0L
    var pausedAccumMs = 0L
    var triggered = false
    var lastTickMs = SystemClock.elapsedRealtime()

    while (true) {
        if (isPlayingProvider()) {
            if (!triggered) {
                val now = SystemClock.elapsedRealtime()
                val delta = (now - lastTickMs).coerceIn(0L, 2_000L)
                lastTickMs = now
                pausedAccumMs = 0L
                activeAccumMs += delta
                if (activeAccumMs >= WEATHER_TRIGGER_DELAY_MS) {
                    triggered = true
                    onTriggeredChanged(true)
                } else {
                    delay(WEATHER_TIMER_POLL_MS)
                }
            } else {
                pausedAccumMs = 0L
                snapshotFlow { isPlayingProvider() }.first { !it }
                lastTickMs = SystemClock.elapsedRealtime()
            }
        } else {
            val now = SystemClock.elapsedRealtime()
            if (activeAccumMs == 0L && !triggered) {
                snapshotFlow { isPlayingProvider() }.first { it }
                lastTickMs = SystemClock.elapsedRealtime()
                pausedAccumMs = 0L
            } else {
                val rawDelta = (now - lastTickMs).coerceAtLeast(0L)
                lastTickMs = now
                pausedAccumMs += rawDelta
                if (pausedAccumMs >= pauseTimeoutMsProvider()) {
                    activeAccumMs = 0L
                    pausedAccumMs = 0L
                    if (triggered) {
                        triggered = false
                        onTriggeredChanged(false)
                    }
                    onDismissedReset()
                    onPauseTimeoutExpired()
                } else {
                    delay(WEATHER_TIMER_POLL_MS)
                }
            }
        }
    }
}

/**
 * Observes double-taps anywhere inside a dashboard widget on [PointerEventPass.Initial]
 * without consuming single taps, scrolling, or inner button clicks.
 */
private fun Modifier.onDoubleTapAnywhere(
    onDoubleTap: () -> Unit
): Modifier = pointerInput(onDoubleTap) {
    val maxGapMs = 320L
    val maxSlopPx = 48.dp.toPx()
    var lastTapTimeMs = 0L
    var lastTapPos = Offset.Zero
    var downPos = Offset.Zero
    var downTimeMs = 0L

    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue
            if (event.changes.size > 1) continue

            if (change.changedToDownIgnoreConsumed()) {
                downPos = change.position
                downTimeMs = SystemClock.uptimeMillis()
            } else if (change.changedToUpIgnoreConsumed()) {
                val upTime = SystemClock.uptimeMillis()
                val moveDist = (change.position - downPos).getDistance()
                val isShortTap = (upTime - downTimeMs) <= 260L && moveDist <= maxSlopPx
                if (isShortTap) {
                    val isSecondTap = (upTime - lastTapTimeMs) <= maxGapMs &&
                        (change.position - lastTapPos).getDistance() <= maxSlopPx
                    if (isSecondTap) {
                        lastTapTimeMs = 0L
                        onDoubleTap()
                    } else {
                        lastTapTimeMs = upTime
                        lastTapPos = change.position
                    }
                }
            }
        }
    }
}
