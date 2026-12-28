package id.sumenep.sehatibridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class HuaweiDailyMetrics(
    val date: LocalDate,
    val startTime: Instant,
    val endTime: Instant,
    val steps: Long,
    val caloriesKcal: Double,
    val distanceMeters: Double,
    val avgHeartRate: Long?
)

data class HuaweiWorkoutRecord(
    val id: String,
    val name: String,
    val activityType: Int,
    val startTime: Instant,
    val endTime: Instant
)

data class HuaweiSyncPayload(
    val newRefreshToken: String,
    val dailyMetrics: List<HuaweiDailyMetrics>,
    val workouts: List<HuaweiWorkoutRecord>,
    val warning: String? = null
)

class HuaweiHealthClient {

    companion object {
        const val REDIRECT_URI = "sehatibridge://oauth/huawei"
        private const val OAUTH_AUTH_URL = "https://oauth-login.cloud.huawei.com/oauth2/v3/authorize"
        private const val OAUTH_TOKEN_URL = "https://oauth-login.cloud.huawei.com/oauth2/v3/token"

        private val SCOPES = listOf(
            "openid",
            "https://www.huawei.com/healthkit/step.read",
            "https://www.huawei.com/healthkit/calories.read",
            "https://www.huawei.com/healthkit/distance.read",
            "https://www.huawei.com/healthkit/heartrate.read",
            "https://www.huawei.com/healthkit/activity.read"
        ).joinToString(" ")

        fun buildAuthorizeUrl(clientId: String): String {
            val params = listOf(
                "response_type" to "code",
                "client_id" to clientId,
                "redirect_uri" to REDIRECT_URI,
                "scope" to SCOPES,
                "access_type" to "offline"
            ).joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            return "$OAUTH_AUTH_URL?$params"
        }
    }

    suspend fun exchangeAuthorizationCode(
        clientId: String,
        clientSecret: String,
        code: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val postData = formEncode(
            listOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "client_id" to clientId,
                "client_secret" to clientSecret,
                "redirect_uri" to REDIRECT_URI
            )
        )
        requestToken(postData, fallbackRefresh = "")
    }

    suspend fun fetchRecentData(
        baseUrl: String,
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        daysBack: Long = 7
    ): HuaweiSyncPayload = withContext(Dispatchers.IO) {
        val (accessToken, updatedRefresh) = refreshAccessToken(clientId, clientSecret, refreshToken)

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startDate = today.minusDays(daysBack - 1)
        val startMillis = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = Instant.now().toEpochMilli()

        val dailyMetrics = fetchDailyPolymerized(baseUrl, accessToken, startMillis, endMillis, zone)

        var warningMsg: String? = null
        val workouts = try {
            fetchActivityRecords(baseUrl, accessToken, startMillis, endMillis)
        } catch (e: Exception) {
            warningMsg = "Data harian masuk, namun sesi olahraga dilewati (${e.message})"
            emptyList()
        }

        HuaweiSyncPayload(
            newRefreshToken = updatedRefresh,
            dailyMetrics = dailyMetrics,
            workouts = workouts,
            warning = warningMsg
        )
    }

    private fun refreshAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String
    ): Pair<String, String> {
        val postData = formEncode(
            listOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
                "client_id" to clientId,
                "client_secret" to clientSecret
            )
        )
        return requestToken(postData, fallbackRefresh = refreshToken)
    }

    private fun requestToken(postData: String, fallbackRefresh: String): Pair<String, String> {
        val conn = (URL(OAUTH_TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connectTimeout = 15000
            readTimeout = 15000
        }
        OutputStreamWriter(conn.outputStream).use { it.write(postData) }

        val code = conn.responseCode
        val body = readResponse(conn)
        if (code !in 200..299) {
            throw IllegalStateException("OAuth Huawei gagal (HTTP $code): $body")
        }

        val json = JSONObject(body)
        val accessToken = json.getString("access_token")
        val refreshToken = json.optString("refresh_token", fallbackRefresh).ifEmpty { fallbackRefresh }
        return Pair(accessToken, refreshToken)
    }

    private fun fetchDailyPolymerized(
        baseUrl: String,
        accessToken: String,
        startMillis: Long,
        endMillis: Long,
        zone: ZoneId
    ): List<HuaweiDailyMetrics> {
        val endpoint = "${baseUrl.trimEnd('/')}/healthkit/v1/sampleSet:polymerize"

        val payload = JSONObject().apply {
            put(
                "polymerizeWith",
                JSONArray().apply {
                    put(JSONObject().put("dataTypeName", "com.huawei.continuous.steps.delta"))
                    put(JSONObject().put("dataTypeName", "com.huawei.continuous.calories.burnt"))
                    put(JSONObject().put("dataTypeName", "com.huawei.continuous.distance.delta"))
                    put(JSONObject().put("dataTypeName", "com.huawei.instantaneous.heart_rate"))
                }
            )
            put("startTime", startMillis)
            put("endTime", endMillis)
            put("groupByTime", JSONObject().put("duration", 86400000L))
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 20000
            readTimeout = 20000
        }
        OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }

        val code = conn.responseCode
        val body = readResponse(conn)
        if (code !in 200..299) {
            throw IllegalStateException("Huawei polymerize gagal (HTTP $code): $body")
        }

        val root = JSONObject(body)
        val groups = root.optJSONArray("group") ?: return emptyList()
        val results = mutableListOf<HuaweiDailyMetrics>()

        for (i in 0 until groups.length()) {
            val group = groups.getJSONObject(i)
            val gStartMs = group.optLong("startTime", startMillis)
            val gEndMs = group.optLong("endTime", gStartMs + 86400000L)
            val sampleSets = group.optJSONArray("sampleSet") ?: continue

            var totalSteps = 0L
            var totalCalories = 0.0
            var totalDistance = 0.0
            var avgHr: Long? = null

            for (j in 0 until sampleSets.length()) {
                val sampleSet = sampleSets.getJSONObject(j)
                val typeName = sampleSet.optString("dataTypeName", "")
                val points = sampleSet.optJSONArray("samplePoints") ?: continue

                for (k in 0 until points.length()) {
                    val point = points.getJSONObject(k)
                    val values = point.optJSONArray("value") ?: continue
                    if (values.length() == 0) continue

                    val firstVal = values.getJSONObject(0)
                    when {
                        typeName.contains("steps", ignoreCase = true) -> {
                            totalSteps += extractLong(firstVal)
                        }
                        typeName.contains("calories", ignoreCase = true) -> {
                            totalCalories += extractDouble(firstVal)
                        }
                        typeName.contains("distance", ignoreCase = true) -> {
                            totalDistance += extractDouble(firstVal)
                        }
                        typeName.contains("heart_rate", ignoreCase = true) -> {
                            val hrVal = extractDouble(firstVal).toLong()
                            if (hrVal in 35L..220L) {
                                avgHr = hrVal
                            }
                        }
                    }
                }
            }

            // Normalisasi satuan kalori: beberapa endpoint Huawei mengembalikan 'cal' bukan 'kcal'
            val normalizedKcal = if (totalCalories > 10000.0) totalCalories / 1000.0 else totalCalories

            if (totalSteps > 0L || normalizedKcal > 0.0 || totalDistance > 0.0 || avgHr != null) {
                val startInst = Instant.ofEpochMilli(gStartMs)
                val endInst = Instant.ofEpochMilli(minOf(gEndMs, Instant.now().toEpochMilli()))
                val safeEnd = if (endInst.isAfter(startInst)) endInst else startInst.plusSeconds(60)
                val date = startInst.atZone(zone).toLocalDate()

                results.add(
                    HuaweiDailyMetrics(
                        date = date,
                        startTime = startInst,
                        endTime = safeEnd,
                        steps = totalSteps,
                        caloriesKcal = normalizedKcal,
                        distanceMeters = totalDistance,
                        avgHeartRate = avgHr
                    )
                )
            }
        }
        return results
    }

    private fun fetchActivityRecords(
        baseUrl: String,
        accessToken: String,
        startMillis: Long,
        endMillis: Long
    ): List<HuaweiWorkoutRecord> {
        val startNs = startMillis * 1_000_000L
        val endNs = endMillis * 1_000_000L
        val endpoint = "${baseUrl.trimEnd('/')}/healthkit/v1/activityRecords?startTime=$startNs&endTime=$endNs"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $accessToken")
            connectTimeout = 15000
            readTimeout = 15000
        }

        val code = conn.responseCode
        val body = readResponse(conn)
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code")
        }

        val root = JSONObject(body)
        val arr = root.optJSONArray("activityRecord") ?: return emptyList()
        val workouts = mutableListOf<HuaweiWorkoutRecord>()

        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val id = item.optString("id", "hw-$i")
            val name = item.optString("name", "Olahraga Huawei")
            val actType = item.optInt("activityType", 0)
            val rawStart = item.optLong("startTime", 0L)
            val rawEnd = item.optLong("endTime", 0L)
            if (rawStart <= 0L || rawEnd <= rawStart) continue

            // Huawei kadang mengirim ms (13 digit) atau ns (19 digit)
            val startMs = if (rawStart > 1_000_000_000_000_000L) rawStart / 1_000_000L else rawStart
            val endMs = if (rawEnd > 1_000_000_000_000_000L) rawEnd / 1_000_000L else rawEnd

            workouts.add(
                HuaweiWorkoutRecord(
                    id = id,
                    name = name.ifBlank { "Olahraga Huawei" },
                    activityType = actType,
                    startTime = Instant.ofEpochMilli(startMs),
                    endTime = Instant.ofEpochMilli(endMs)
                )
            )
        }
        return workouts
    }

    private fun extractLong(obj: JSONObject): Long {
        return when {
            obj.has("integerValue") -> obj.optLong("integerValue", 0L)
            obj.has("intValue") -> obj.optLong("intValue", 0L)
            obj.has("floatValue") -> obj.optDouble("floatValue", 0.0).toLong()
            else -> 0L
        }
    }

    private fun extractDouble(obj: JSONObject): Double {
        return when {
            obj.has("floatValue") -> obj.optDouble("floatValue", 0.0)
            obj.has("integerValue") -> obj.optLong("integerValue", 0L).toDouble()
            obj.has("intValue") -> obj.optLong("intValue", 0L).toDouble()
            else -> 0.0
        }
    }

    private fun formEncode(pairs: List<Pair<String, String>>): String {
        return pairs.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private fun readResponse(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
    }
}
