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

data class StravaActivity(
    val id: Long,
    val name: String,
    val sportType: String,
    val startTime: Instant,
    val elapsedSeconds: Long,
    val distanceMeters: Double,
    val caloriesKcal: Double,
    val avgHeartRate: Long?
)

class StravaClient {

    companion object {
        const val REDIRECT_URI = "sehatibridge://oauth/strava"

        fun buildAuthorizeUrl(clientId: String): String {
            val params = listOf(
                "client_id" to clientId,
                "redirect_uri" to REDIRECT_URI,
                "response_type" to "code",
                "approval_prompt" to "auto",
                "scope" to "activity:read_all"
            ).joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            return "https://www.strava.com/oauth/authorize?$params"
        }
    }

    suspend fun exchangeAuthorizationCode(
        clientId: String,
        clientSecret: String,
        code: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val postData = formEncode(
            listOf(
                "client_id" to clientId,
                "client_secret" to clientSecret,
                "code" to code,
                "grant_type" to "authorization_code"
            )
        )
        requestToken(postData, fallbackRefresh = "")
    }

    suspend fun fetchRecentActivities(
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        daysBack: Long = 7
    ): Pair<String, List<StravaActivity>> = withContext(Dispatchers.IO) {
        val (accessToken, newRefreshToken) = refreshAccessToken(clientId, clientSecret, refreshToken)

        val afterEpoch = Instant.now().epochSecond - (daysBack * 86400L)
        val url = URL("https://www.strava.com/api/v3/athlete/activities?after=$afterEpoch&per_page=30")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $accessToken")
            connectTimeout = 15000
            readTimeout = 15000
        }

        val code = conn.responseCode
        val body = readResponse(conn)
        if (code !in 200..299) {
            throw IllegalStateException("Gagal ambil data Strava (HTTP $code): $body")
        }

        val arr = JSONArray(body)
        val result = mutableListOf<StravaActivity>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = obj.getLong("id")
            val name = obj.optString("name", "Olahraga Huawei")
            val sportType = obj.optString("sport_type", obj.optString("type", "Workout"))
            val startStr = obj.getString("start_date")
            val elapsed = obj.optLong("elapsed_time", 1800L)
            val distance = obj.optDouble("distance", 0.0)
            val kilojoules = obj.optDouble("kilojoules", 0.0)
            val avgHr = if (obj.has("average_heartrate") && !obj.isNull("average_heartrate")) {
                obj.optDouble("average_heartrate", 0.0).toLong().takeIf { it > 0L }
            } else {
                null
            }

            result.add(
                StravaActivity(
                    id = id,
                    name = name,
                    sportType = sportType,
                    startTime = Instant.parse(startStr),
                    elapsedSeconds = elapsed,
                    distanceMeters = distance,
                    caloriesKcal = kilojoules,
                    avgHeartRate = avgHr
                )
            )
        }
        Pair(newRefreshToken, result)
    }

    private fun refreshAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String
    ): Pair<String, String> {
        val postData = formEncode(
            listOf(
                "client_id" to clientId,
                "client_secret" to clientSecret,
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken
            )
        )
        return requestToken(postData, fallbackRefresh = refreshToken)
    }

    private fun requestToken(postData: String, fallbackRefresh: String): Pair<String, String> {
        val url = URL("https://www.strava.com/oauth/token")
        val conn = (url.openConnection() as HttpURLConnection).apply {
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
            throw IllegalStateException("Token Strava ditolak (HTTP $code): $body")
        }

        val json = JSONObject(body)
        val accessToken = json.getString("access_token")
        val updatedRefresh = json.optString("refresh_token", fallbackRefresh).ifEmpty { fallbackRefresh }
        return Pair(accessToken, updatedRefresh)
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
