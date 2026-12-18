package com.openlauncher.app.data

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class CameraAlertType {
    SPEED,
    RED_LIGHT
}

data class SpeedCameraPoint(
    val id: Long,
    val lat: Double,
    val lon: Double,
    val type: CameraAlertType,
    val maxSpeedKmh: Int? = null
)

data class ActiveCameraAlert(
    val camera: SpeedCameraPoint,
    val distanceMeters: Int
)

/**
 * Queries OpenStreetMap Overpass API (free, no API key) for fixed speed cameras
 * and red-light cameras around the vehicle's live GPS position, with a 15-minute
 * / 3 km in-memory cache.
 */
object SpeedCameraRepository {

    private const val TAG = "PumaRadar"
    private const val SEARCH_RADIUS_METERS = 5000
    private const val CACHE_TTL_MS = 15L * 60L * 1000L
    private const val CACHE_DISTANCE_THRESHOLD_KM = 3.0
    private const val USER_AGENT = "PumaLauncher/0.1.3 (Android)"

    private val OVERPASS_ENDPOINTS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter"
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val fetchMutex = Mutex()
    private var lastFetchElapsedMs: Long = 0L
    private var lastFetchLat: Double = Double.NaN
    private var lastFetchLon: Double = Double.NaN

    private val _cameras = MutableStateFlow<List<SpeedCameraPoint>>(emptyList())
    val cameras: StateFlow<List<SpeedCameraPoint>> = _cameras.asStateFlow()

    suspend fun refreshIfNeeded(
        lat: Double,
        lon: Double,
        forceRefresh: Boolean = false
    ): List<SpeedCameraPoint> = withContext(Dispatchers.IO) {
        if (lat.isNaN() || lon.isNaN()) return@withContext _cameras.value
        if (!forceRefresh && isCacheValid(lat, lon)) return@withContext _cameras.value

        fetchMutex.withLock {
            if (!forceRefresh && isCacheValid(lat, lon)) return@withLock _cameras.value

            val query = String.format(
                Locale.US,
                "[out:json][timeout:12];(" +
                    "node[\"highway\"=\"speed_camera\"](around:%d,%.5f,%.5f);" +
                    "node[\"enforcement\"~\"maxspeed|traffic_signals\"](around:%d,%.5f,%.5f);" +
                    "node[\"traffic_signals:camera\"=\"yes\"](around:%d,%.5f,%.5f);" +
                    ");out body;",
                SEARCH_RADIUS_METERS, lat, lon,
                SEARCH_RADIUS_METERS, lat, lon,
                SEARCH_RADIUS_METERS, lat, lon
            )

            for (endpoint in OVERPASS_ENDPOINTS) {
                val parsed = queryEndpoint(endpoint, query)
                if (parsed != null) {
                    _cameras.value = parsed
                    lastFetchElapsedMs = SystemClock.elapsedRealtime()
                    lastFetchLat = lat
                    lastFetchLon = lon
                    return@withLock parsed
                }
            }
            _cameras.value
        }
    }

    fun findNearestAlert(
        lat: Double,
        lon: Double,
        alertRadiusMeters: Int = 450
    ): ActiveCameraAlert? {
        if (lat.isNaN() || lon.isNaN()) return null
        var best: ActiveCameraAlert? = null
        for (cam in _cameras.value) {
            val distM = (haversineKm(lat, lon, cam.lat, cam.lon) * 1000.0).roundToInt()
            if (distM <= alertRadiusMeters && (best == null || distM < best.distanceMeters)) {
                best = ActiveCameraAlert(camera = cam, distanceMeters = distM)
            }
        }
        return best
    }

    private fun queryEndpoint(endpoint: String, query: String): List<SpeedCameraPoint>? {
        return try {
            val body = ("data=" + java.net.URLEncoder.encode(query, "UTF-8"))
                .toRequestBody("application/x-www-form-urlencoded".toMediaType())
            val request = Request.Builder()
                .url(endpoint)
                .post(body)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Overpass HTTP ${response.code} from $endpoint")
                    return null
                }
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return null
                parseOverpassCameras(raw)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Overpass query failed ($endpoint): ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun parseOverpassCameras(json: String): List<SpeedCameraPoint> {
        val root = JSONObject(json)
        val elements = root.optJSONArray("elements") ?: return emptyList()
        val result = ArrayList<SpeedCameraPoint>(elements.length())
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val id = el.optLong("id", -1L)
            val lat = el.optDouble("lat", Double.NaN)
            val lon = el.optDouble("lon", Double.NaN)
            if (id < 0L || lat.isNaN() || lon.isNaN()) continue

            val tags = el.optJSONObject("tags")
            val enforcement = tags?.optString("enforcement").orEmpty().lowercase(Locale.ROOT)
            val tsCamera = tags?.optString("traffic_signals:camera").orEmpty().lowercase(Locale.ROOT)
            val type = if ("traffic_signals" in enforcement || tsCamera == "yes") {
                CameraAlertType.RED_LIGHT
            } else {
                CameraAlertType.SPEED
            }
            val maxSpeed = parseMaxSpeed(tags?.optString("maxspeed"))
            result.add(
                SpeedCameraPoint(
                    id = id,
                    lat = lat,
                    lon = lon,
                    type = type,
                    maxSpeedKmh = maxSpeed
                )
            )
        }
        return result.distinctBy { it.id }
    }

    private fun parseMaxSpeed(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("\\d+").find(raw) ?: return null
        val value = match.value.toIntOrNull() ?: return null
        val kmh = if (raw.contains("mph", ignoreCase = true)) (value * 1.60934).roundToInt() else value
        return kmh.takeIf { it in 10..200 }
    }

    private fun isCacheValid(lat: Double, lon: Double): Boolean {
        if (lastFetchElapsedMs == 0L || lastFetchLat.isNaN() || lastFetchLon.isNaN()) return false
        val elapsed = SystemClock.elapsedRealtime() - lastFetchElapsedMs
        if (elapsed < 0L || elapsed > CACHE_TTL_MS) return false
        return haversineKm(lastFetchLat, lastFetchLon, lat, lon) <= CACHE_DISTANCE_THRESHOLD_KM
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return earthRadiusKm * c
    }
}
