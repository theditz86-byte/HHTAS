package id.sumenep.sehatibridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

data class DailySummary(
    val steps: Long,
    val caloriesKcal: Double,
    val distanceMeters: Double
)

class HealthConnectManager(private val context: Context) {

    val requiredPermissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class)
    )

    fun getSdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    fun isAvailable(): Boolean = getSdkStatus() == HealthConnectClient.SDK_AVAILABLE

    private fun client(): HealthConnectClient = HealthConnectClient.getOrCreate(context)

    suspend fun hasAllPermissions(): Boolean {
        if (!isAvailable()) return false
        val granted = client().permissionController.getGrantedPermissions()
        return granted.containsAll(requiredPermissions)
    }

    suspend fun readDailySummary(date: LocalDate): DailySummary {
        val zone = ZoneId.systemDefault()
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()

        val response = client().aggregate(
            AggregateRequest(
                metrics = setOf(
                    StepsRecord.COUNT_TOTAL,
                    ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                    DistanceRecord.DISTANCE_TOTAL
                ),
                timeRangeFilter = TimeRangeFilter.between(start, end)
            )
        )

        return DailySummary(
            steps = response[StepsRecord.COUNT_TOTAL] ?: 0L,
            caloriesKcal = response[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: 0.0,
            distanceMeters = response[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0
        )
    }

    suspend fun insertHuaweiPayload(
        dailyMetrics: List<HuaweiDailyMetrics>,
        workouts: List<HuaweiWorkoutRecord>
    ): Pair<Int, Int> {
        val zoneOffset: ZoneOffset = ZoneId.systemDefault().rules.getOffset(Instant.now())
        val huaweiDevice = Device(
            manufacturer = "Huawei",
            model = "Huawei Health Kit",
            type = Device.TYPE_WATCH
        )

        val records = mutableListOf<Record>()
        val version = System.currentTimeMillis()

        for (day in dailyMetrics) {
            val baseId = "huawei-day-${day.date}"
            if (day.steps > 0L) {
                records.add(
                    StepsRecord(
                        startTime = day.startTime,
                        startZoneOffset = zoneOffset,
                        endTime = day.endTime,
                        endZoneOffset = zoneOffset,
                        count = day.steps,
                        metadata = Metadata(
                            clientRecordId = "$baseId-steps",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            if (day.caloriesKcal > 0.0) {
                records.add(
                    ActiveCaloriesBurnedRecord(
                        startTime = day.startTime,
                        startZoneOffset = zoneOffset,
                        endTime = day.endTime,
                        endZoneOffset = zoneOffset,
                        energy = Energy.kilocalories(day.caloriesKcal),
                        metadata = Metadata(
                            clientRecordId = "$baseId-cal",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            if (day.distanceMeters > 0.0) {
                records.add(
                    DistanceRecord(
                        startTime = day.startTime,
                        startZoneOffset = zoneOffset,
                        endTime = day.endTime,
                        endZoneOffset = zoneOffset,
                        distance = Length.meters(day.distanceMeters),
                        metadata = Metadata(
                            clientRecordId = "$baseId-dist",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            if (day.avgHeartRate != null && day.avgHeartRate in 35L..220L) {
                records.add(
                    HeartRateRecord(
                        startTime = day.startTime,
                        startZoneOffset = zoneOffset,
                        endTime = day.endTime,
                        endZoneOffset = zoneOffset,
                        samples = listOf(
                            HeartRateRecord.Sample(time = day.startTime, beatsPerMinute = day.avgHeartRate),
                            HeartRateRecord.Sample(time = day.endTime, beatsPerMinute = day.avgHeartRate)
                        ),
                        metadata = Metadata(
                            clientRecordId = "$baseId-hr",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }
        }

        for (w in workouts) {
            records.add(
                ExerciseSessionRecord(
                    startTime = w.startTime,
                    startZoneOffset = zoneOffset,
                    endTime = w.endTime,
                    endZoneOffset = zoneOffset,
                    exerciseType = mapHuaweiActivityType(w.activityType),
                    title = w.name,
                    metadata = Metadata(
                        clientRecordId = "huawei-workout-${w.id}",
                        clientRecordVersion = version,
                        device = huaweiDevice
                    )
                )
            )
        }

        if (records.isNotEmpty()) {
            client().insertRecords(records)
        }
        return Pair(dailyMetrics.size, workouts.size)
    }

    suspend fun insertStravaActivities(
        activities: List<StravaActivity>,
        estimateSteps: Boolean
    ): Int {
        val zoneOffset: ZoneOffset = ZoneId.systemDefault().rules.getOffset(Instant.now())
        val huaweiDevice = Device(
            manufacturer = "Huawei",
            model = "Huawei Health via Strava",
            type = Device.TYPE_WATCH
        )

        val records = mutableListOf<Record>()
        val version = System.currentTimeMillis()

        for (act in activities) {
            val start = act.startTime
            val end = act.startTime.plusSeconds(act.elapsedSeconds.coerceAtLeast(60L))
            val baseId = "strava-${act.id}"

            records.add(
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = zoneOffset,
                    endTime = end,
                    endZoneOffset = zoneOffset,
                    exerciseType = mapStravaType(act.sportType),
                    title = act.name,
                    metadata = Metadata(
                        clientRecordId = "$baseId-session",
                        clientRecordVersion = version,
                        device = huaweiDevice
                    )
                )
            )

            if (act.distanceMeters > 0.0) {
                records.add(
                    DistanceRecord(
                        startTime = start,
                        startZoneOffset = zoneOffset,
                        endTime = end,
                        endZoneOffset = zoneOffset,
                        distance = Length.meters(act.distanceMeters),
                        metadata = Metadata(
                            clientRecordId = "$baseId-dist",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            val calories = if (act.caloriesKcal > 0.0) {
                act.caloriesKcal
            } else {
                (act.elapsedSeconds / 60.0) * 6.0
            }
            if (calories > 0.0) {
                records.add(
                    ActiveCaloriesBurnedRecord(
                        startTime = start,
                        startZoneOffset = zoneOffset,
                        endTime = end,
                        endZoneOffset = zoneOffset,
                        energy = Energy.kilocalories(calories),
                        metadata = Metadata(
                            clientRecordId = "$baseId-cal",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            if (act.avgHeartRate != null && act.avgHeartRate in 35L..220L) {
                records.add(
                    HeartRateRecord(
                        startTime = start,
                        startZoneOffset = zoneOffset,
                        endTime = end,
                        endZoneOffset = zoneOffset,
                        samples = listOf(
                            HeartRateRecord.Sample(time = start, beatsPerMinute = act.avgHeartRate),
                            HeartRateRecord.Sample(time = end, beatsPerMinute = act.avgHeartRate)
                        ),
                        metadata = Metadata(
                            clientRecordId = "$baseId-hr",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }

            if (estimateSteps && isFootSport(act.sportType) && act.distanceMeters > 0.0) {
                val estSteps = (act.distanceMeters * 1.32).toLong().coerceAtLeast(1L)
                records.add(
                    StepsRecord(
                        startTime = start,
                        startZoneOffset = zoneOffset,
                        endTime = end,
                        endZoneOffset = zoneOffset,
                        count = estSteps,
                        metadata = Metadata(
                            clientRecordId = "$baseId-steps",
                            clientRecordVersion = version,
                            device = huaweiDevice
                        )
                    )
                )
            }
        }

        if (records.isNotEmpty()) {
            client().insertRecords(records)
        }
        return activities.size
    }

    suspend fun insertManualRecord(
        date: LocalDate,
        steps: Long?,
        caloriesKcal: Double?,
        distanceKm: Double?,
        avgHeartRate: Long?,
        durationMinutes: Long?,
        exerciseType: Int,
        workoutLabel: String
    ): Int {
        val zone = ZoneId.systemDefault()
        val zoneOffset: ZoneOffset = zone.rules.getOffset(Instant.now())
        val minutes = (durationMinutes ?: 30L).coerceAtLeast(1L)

        val candidateStart = date.atTime(7, 0).atZone(zone).toInstant()
        val now = Instant.now()
        val endTime = if (candidateStart.plusSeconds(minutes * 60).isAfter(now)) {
            now
        } else {
            candidateStart.plusSeconds(minutes * 60)
        }
        val startTime = endTime.minusSeconds(minutes * 60)

        val huaweiDevice = Device(
            manufacturer = "Huawei",
            model = "Huawei Watch",
            type = Device.TYPE_WATCH
        )

        val tag = "manual-$date-${System.currentTimeMillis()}"
        val records = mutableListOf<Record>()

        if (steps != null && steps > 0L) {
            records.add(
                StepsRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    count = steps,
                    metadata = Metadata(clientRecordId = "$tag-steps", device = huaweiDevice)
                )
            )
        }

        if (caloriesKcal != null && caloriesKcal > 0.0) {
            records.add(
                ActiveCaloriesBurnedRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    energy = Energy.kilocalories(caloriesKcal),
                    metadata = Metadata(clientRecordId = "$tag-cal", device = huaweiDevice)
                )
            )
        }

        if (distanceKm != null && distanceKm > 0.0) {
            records.add(
                DistanceRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    distance = Length.meters(distanceKm * 1000.0),
                    metadata = Metadata(clientRecordId = "$tag-dist", device = huaweiDevice)
                )
            )
        }

        if (avgHeartRate != null && avgHeartRate in 35L..220L) {
            records.add(
                HeartRateRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    samples = listOf(
                        HeartRateRecord.Sample(time = startTime, beatsPerMinute = avgHeartRate),
                        HeartRateRecord.Sample(time = endTime, beatsPerMinute = avgHeartRate)
                    ),
                    metadata = Metadata(clientRecordId = "$tag-hr", device = huaweiDevice)
                )
            )
        }

        if (durationMinutes != null && durationMinutes > 0L) {
            records.add(
                ExerciseSessionRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    exerciseType = exerciseType,
                    title = "Huawei $workoutLabel",
                    metadata = Metadata(clientRecordId = "$tag-session", device = huaweiDevice)
                )
            )
        }

        if (records.isNotEmpty()) {
            client().insertRecords(records)
        }
        return records.size
    }

    private fun isFootSport(type: String): Boolean {
        return type.lowercase() in setOf("run", "trailrun", "walk", "hike", "soccer", "football")
    }

    private fun mapStravaType(type: String): Int {
        return when (type.lowercase()) {
            "run", "trailrun" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            "walk", "hike" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            "ride", "virtualride" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            "soccer", "football" -> ExerciseSessionRecord.EXERCISE_TYPE_SOCCER
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }

    private fun mapHuaweiActivityType(code: Int): Int {
        // Mapping kode aktivitas standar Huawei Health Kit
        return when (code) {
            7, 57, 58 -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            8, 59, 60 -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            1, 14, 15 -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            27 -> ExerciseSessionRecord.EXERCISE_TYPE_SOCCER
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }
}
