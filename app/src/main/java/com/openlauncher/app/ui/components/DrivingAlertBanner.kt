package com.openlauncher.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.R
import com.openlauncher.app.data.WeatherData
import com.openlauncher.app.data.WmoConditionCategory
import com.openlauncher.app.ui.theme.LocalCockpitColors

/**
 * Clean floating automotive notification banner for 1-hour rain/thunderstorm forecasts.
 * Tapping the banner opens Google Weather; tapping the close icon dismisses it.
 */
@Composable
fun DrivingAlertBanner(
    weatherAlert: WeatherData?,
    onDismissWeather: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    AnimatedVisibility(
        visible = weatherAlert != null,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        if (weatherAlert != null) {
            WeatherAlertPill(
                weather = weatherAlert,
                onOpenWeather = { openGoogleWeather(context) },
                onDismiss = onDismissWeather
            )
        }
    }
}

@Composable
private fun WeatherAlertPill(
    weather: WeatherData,
    onOpenWeather: () -> Unit,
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
        isStorm -> stringResource(R.string.alert_storm_in_1h)
        hours <= 0 -> stringResource(R.string.alert_rain_now, prob)
        else -> stringResource(R.string.alert_rain_in_1h, prob)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .shadow(10.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(surfaceBg.copy(alpha = 0.95f))
            .border(1.dp, accentColor.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenWeather)
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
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

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun openGoogleWeather(context: Context) {
    // 1. Standalone Google Weather app (if installed)
    val weatherAppIntent = context.packageManager
        .getLaunchIntentForPackage("com.google.android.apps.weather")
        ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    if (weatherAppIntent != null && runCatching { context.startActivity(weatherAppIntent) }.isSuccess) {
        return
    }

    // 2. Google App built-in Weather experience
    val googleWeatherIntent = Intent(Intent.ACTION_VIEW, Uri.parse("dynact://velour/weather/ProxyActivity")).apply {
        setPackage("com.google.android.googlequicksearchbox")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(googleWeatherIntent) }.isSuccess) {
        return
    }

    // 3. Universal Google Weather web fallback
    val webFallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=weather")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(webFallback) }
}
