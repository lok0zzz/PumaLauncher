package com.openlauncher.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.R
import com.openlauncher.app.data.ActiveCameraAlert
import com.openlauncher.app.data.CameraAlertType
import com.openlauncher.app.data.WeatherData
import com.openlauncher.app.data.WmoConditionCategory
import com.openlauncher.app.ui.theme.LocalCockpitColors

/**
 * Clean floating automotive notification banner for upcoming speed/red-light cameras
 * (highest priority) and 2-hour rain/thunderstorm weather alerts.
 */
@Composable
fun DrivingAlertBanner(
    cameraAlert: ActiveCameraAlert?,
    currentSpeedKmh: Int,
    weatherAlert: WeatherData?,
    onDismissCamera: (Long) -> Unit,
    onDismissWeather: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = cameraAlert != null || weatherAlert != null
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        when {
            cameraAlert != null -> RadarAlertPill(
                alert = cameraAlert,
                currentSpeedKmh = currentSpeedKmh,
                onDismiss = { onDismissCamera(cameraAlert.camera.id) }
            )
            weatherAlert != null -> WeatherAlertPill(
                weather = weatherAlert,
                onDismiss = onDismissWeather
            )
        }
    }
}

@Composable
private fun RadarAlertPill(
    alert: ActiveCameraAlert,
    currentSpeedKmh: Int,
    onDismiss: () -> Unit
) {
    val colors = LocalCockpitColors.current
    val cam = alert.camera
    val isRedLight = cam.type == CameraAlertType.RED_LIGHT
    val isOverspeeding = cam.maxSpeedKmh != null && currentSpeedKmh > cam.maxSpeedKmh

    val accentColor = when {
        isOverspeeding -> Color(0xFFFF1744)
        isRedLight -> Color(0xFFFF5252)
        else -> Color(0xFFFF9100)
    }
    val surfaceBg = if (isOverspeeding) {
        Color(0xFF3A0A12)
    } else if (colors.isLight) {
        Color(0xFFFDFEFE)
    } else {
        Color(0xFF151922)
    }
    val primaryText = if (isOverspeeding) Color.White else colors.textPrimary
    val secondaryText = if (isOverspeeding) Color(0xFFFFCDD2) else colors.textSecondary

    val title = when {
        isRedLight -> stringResource(R.string.alert_radar_red_light_title)
        cam.maxSpeedKmh != null -> stringResource(R.string.alert_radar_speed_limit_title, cam.maxSpeedKmh)
        else -> stringResource(R.string.alert_radar_speed_title)
    }
    val distLabel = stringResource(R.string.alert_radar_distance_meters, alert.distanceMeters)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .shadow(12.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(surfaceBg.copy(alpha = 0.96f))
            .border(1.5.dp, accentColor.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .widthIn(max = 460.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.20f))
                .border(1.dp, accentColor.copy(alpha = 0.75f), CircleShape)
        ) {
            Icon(
                imageVector = if (isRedLight) Icons.Default.Traffic else Icons.Default.PhotoCamera,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = title,
                color = primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = distLabel,
                color = secondaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }

        if (cam.maxSpeedKmh != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(3.dp, Color(0xFFD50000), CircleShape)
            ) {
                Text(
                    text = cam.maxSpeedKmh.toString(),
                    color = Color.Black,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }

        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.action_close),
            tint = secondaryText,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun WeatherAlertPill(
    weather: WeatherData,
    onDismiss: () -> Unit
) {
    val colors = LocalCockpitColors.current
    val isStorm = weather.rainAlertCategory == WmoConditionCategory.THUNDERSTORM
    val accentColor = if (isStorm) Color(0xFF7C4DFF) else Color(0xFF29B6F6)
    val surfaceBg = if (colors.isLight) Color(0xFFFDFEFE) else Color(0xFF131A26)
    val hours = weather.rainAlertInHours ?: 0
    val prob = weather.rainAlertProbability

    val message = when {
        isStorm && hours <= 0 -> stringResource(R.string.alert_storm_now)
        isStorm -> stringResource(R.string.alert_storm_in_hours, hours)
        hours <= 0 -> stringResource(R.string.alert_rain_now, prob)
        else -> stringResource(R.string.alert_rain_in_hours, hours, prob)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .shadow(10.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(surfaceBg.copy(alpha = 0.95f))
            .border(1.dp, accentColor.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .widthIn(max = 460.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.18f))
                .border(1.dp, accentColor.copy(alpha = 0.65f), CircleShape)
        ) {
            Icon(
                imageVector = if (isStorm) Icons.Default.Thunderstorm else Icons.Default.WaterDrop,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(19.dp)
            )
        }

        Text(
            text = message,
            color = colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )

        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.action_close),
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}
