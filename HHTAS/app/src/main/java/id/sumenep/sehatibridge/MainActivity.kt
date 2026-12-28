package id.sumenep.sehatibridge

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var healthManager: HealthConnectManager
    private val huaweiClient = HuaweiHealthClient()
    private val stravaClient = StravaClient()

    private lateinit var tvStatus: TextView
    private lateinit var tvTodaySummary: TextView

    private lateinit var toggleModeGroup: MaterialButtonToggleGroup
    private lateinit var cardHuawei: MaterialCardView
    private lateinit var cardStrava: MaterialCardView
    private lateinit var cardManual: MaterialCardView

    // Huawei Views
    private lateinit var spinnerHuaweiRegion: Spinner
    private lateinit var etHuaweiClientId: TextInputEditText
    private lateinit var etHuaweiClientSecret: TextInputEditText
    private lateinit var etHuaweiRefreshToken: TextInputEditText
    private lateinit var tvHuaweiLog: TextView

    // Strava Views
    private lateinit var etStravaClientId: TextInputEditText
    private lateinit var etStravaClientSecret: TextInputEditText
    private lateinit var etStravaRefreshToken: TextInputEditText
    private lateinit var cbEstimateSteps: CheckBox
    private lateinit var tvStravaLog: TextView

    // Manual Views
    private lateinit var btnPickDate: MaterialButton
    private lateinit var etSteps: TextInputEditText
    private lateinit var etCalories: TextInputEditText
    private lateinit var etDistanceKm: TextInputEditText
    private lateinit var etHeartRate: TextInputEditText
    private lateinit var etDurationMin: TextInputEditText
    private lateinit var spinnerWorkoutType: Spinner

    private var selectedDate: LocalDate = LocalDate.now()

    private val huaweiRegions = listOf(
        "Global / Asia (Indonesia)" to "https://health-api.cloud.huawei.com",
        "Eropa (EU)" to "https://health-api.cloud.huawei.eu",
        "China (CN)" to "https://health-api.cloud.huawei.com.cn"
    )

    private val workoutOptions = listOf(
        "Jalan Sehat" to ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
        "Lari / Jogging" to ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        "Mini Soccer / Futsal" to ExerciseSessionRecord.EXERCISE_TYPE_SOCCER,
        "Bersepeda" to ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        "Olahraga Lainnya" to ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
    )

    private val permissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.containsAll(healthManager.requiredPermissions)) {
            toast("Izin Health Connect aktif!")
        } else {
            toast("Sebagian izin Health Connect belum disetujui.")
        }
        refreshStatusAndSummary()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        healthManager = HealthConnectManager(this)
        bindViews()
        setupSpinners()
        loadSavedPrefs()
        setupTabs()
        setupActions()
        updateDateButtonText()
        refreshStatusAndSummary()

        handleOAuthIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun bindViews() {
        tvStatus = findViewById(R.id.tvStatus)
        tvTodaySummary = findViewById(R.id.tvTodaySummary)

        toggleModeGroup = findViewById(R.id.toggleModeGroup)
        cardHuawei = findViewById(R.id.cardHuawei)
        cardStrava = findViewById(R.id.cardStrava)
        cardManual = findViewById(R.id.cardManual)

        spinnerHuaweiRegion = findViewById(R.id.spinnerHuaweiRegion)
        etHuaweiClientId = findViewById(R.id.etHuaweiClientId)
        etHuaweiClientSecret = findViewById(R.id.etHuaweiClientSecret)
        etHuaweiRefreshToken = findViewById(R.id.etHuaweiRefreshToken)
        tvHuaweiLog = findViewById(R.id.tvHuaweiLog)

        etStravaClientId = findViewById(R.id.etStravaClientId)
        etStravaClientSecret = findViewById(R.id.etStravaClientSecret)
        etStravaRefreshToken = findViewById(R.id.etStravaRefreshToken)
        cbEstimateSteps = findViewById(R.id.cbEstimateSteps)
        tvStravaLog = findViewById(R.id.tvStravaLog)

        btnPickDate = findViewById(R.id.btnPickDate)
        etSteps = findViewById(R.id.etSteps)
        etCalories = findViewById(R.id.etCalories)
        etDistanceKm = findViewById(R.id.etDistanceKm)
        etHeartRate = findViewById(R.id.etHeartRate)
        etDurationMin = findViewById(R.id.etDurationMin)
        spinnerWorkoutType = findViewById(R.id.spinnerWorkoutType)
    }

    private fun setupSpinners() {
        spinnerHuaweiRegion.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            huaweiRegions.map { it.first }
        )
        spinnerWorkoutType.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            workoutOptions.map { it.first }
        )
    }

    private fun setupTabs() {
        toggleModeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            cardHuawei.visibility = if (checkedId == R.id.btnTabHuawei) View.VISIBLE else View.GONE
            cardStrava.visibility = if (checkedId == R.id.btnTabStrava) View.VISIBLE else View.GONE
            cardManual.visibility = if (checkedId == R.id.btnTabManual) View.VISIBLE else View.GONE
        }
    }

    private fun setupActions() {
        findViewById<MaterialButton>(R.id.btnGrantPermission).setOnClickListener {
            if (!healthManager.isAvailable()) {
                toast("Health Connect belum terpasang / perlu update di Play Store.")
                return@setOnClickListener
            }
            permissionLauncher.launch(healthManager.requiredPermissions)
        }

        findViewById<MaterialButton>(R.id.btnRefreshSummary).setOnClickListener {
            refreshStatusAndSummary()
        }

        // Huawei OAuth & Sync
        findViewById<MaterialButton>(R.id.btnHuaweiOAuth).setOnClickListener {
            val clientId = etHuaweiClientId.text?.toString()?.trim().orEmpty()
            val clientSecret = etHuaweiClientSecret.text?.toString()?.trim().orEmpty()
            if (clientId.isEmpty() || clientSecret.isEmpty()) {
                toast("Isi Huawei Client ID dan Client Secret terlebih dulu.")
                return@setOnClickListener
            }
            saveHuaweiPrefs(
                clientId,
                clientSecret,
                etHuaweiRefreshToken.text?.toString()?.trim().orEmpty(),
                spinnerHuaweiRegion.selectedItemPosition
            )
            val authUrl = HuaweiHealthClient.buildAuthorizeUrl(clientId)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
        }

        findViewById<MaterialButton>(R.id.btnSyncHuawei).setOnClickListener {
            syncFromHuawei()
        }

        // Strava OAuth & Sync
        findViewById<MaterialButton>(R.id.btnStravaOAuth).setOnClickListener {
            val clientId = etStravaClientId.text?.toString()?.trim().orEmpty()
            val clientSecret = etStravaClientSecret.text?.toString()?.trim().orEmpty()
            if (clientId.isEmpty() || clientSecret.isEmpty()) {
                toast("Isi Strava Client ID dan Client Secret terlebih dulu.")
                return@setOnClickListener
            }
            saveStravaPrefs(
                clientId,
                clientSecret,
                etStravaRefreshToken.text?.toString()?.trim().orEmpty()
            )
            val authUrl = StravaClient.buildAuthorizeUrl(clientId)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
        }

        findViewById<MaterialButton>(R.id.btnSyncStrava).setOnClickListener {
            syncFromStrava()
        }

        // Manual entry
        btnPickDate.setOnClickListener {
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    selectedDate = LocalDate.of(year, month + 1, day)
                    updateDateButtonText()
                },
                selectedDate.year,
                selectedDate.monthValue - 1,
                selectedDate.dayOfMonth
            ).show()
        }

        findViewById<MaterialButton>(R.id.btnPushManual).setOnClickListener {
            pushManualData()
        }
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "sehatibridge" || uri.host != "oauth") return

        val code = uri.getQueryParameter("code")
        val error = uri.getQueryParameter("error")
        val provider = uri.path?.trim('/') ?: ""

        if (error != null) {
            toast("Login $provider dibatalkan / gagal: $error")
            return
        }
        if (code.isNullOrBlank()) return

        when (provider) {
            "huawei" -> {
                toggleModeGroup.check(R.id.btnTabHuawei)
                val clientId = etHuaweiClientId.text?.toString()?.trim().orEmpty()
                val clientSecret = etHuaweiClientSecret.text?.toString()?.trim().orEmpty()
                tvHuaweiLog.text = "Menukar kode otorisasi Huawei menjadi Refresh Token..."
                lifecycleScope.launch {
                    try {
                        val (_, refreshToken) = huaweiClient.exchangeAuthorizationCode(
                            clientId = clientId,
                            clientSecret = clientSecret,
                            code = code
                        )
                        etHuaweiRefreshToken.setText(refreshToken)
                        saveHuaweiPrefs(
                            clientId,
                            clientSecret,
                            refreshToken,
                            spinnerHuaweiRegion.selectedItemPosition
                        )
                        tvHuaweiLog.text = "Login Huawei berhasil! Tekan 'Sinkron 7 Hari' untuk menarik data."
                        toast("Huawei Health terhubung!")
                    } catch (e: Exception) {
                        tvHuaweiLog.text = "Gagal tukar token Huawei: ${e.message}"
                    }
                }
            }
            "strava" -> {
                toggleModeGroup.check(R.id.btnTabStrava)
                val clientId = etStravaClientId.text?.toString()?.trim().orEmpty()
                val clientSecret = etStravaClientSecret.text?.toString()?.trim().orEmpty()
                tvStravaLog.text = "Menukar kode otorisasi Strava menjadi Refresh Token..."
                lifecycleScope.launch {
                    try {
                        val (_, refreshToken) = stravaClient.exchangeAuthorizationCode(
                            clientId = clientId,
                            clientSecret = clientSecret,
                            code = code
                        )
                        etStravaRefreshToken.setText(refreshToken)
                        saveStravaPrefs(clientId, clientSecret, refreshToken)
                        tvStravaLog.text = "Login Strava berhasil! Tekan 'Sinkron 7 Hari' untuk menarik olahraga."
                        toast("Strava terhubung!")
                    } catch (e: Exception) {
                        tvStravaLog.text = "Gagal tukar token Strava: ${e.message}"
                    }
                }
            }
        }
    }

    private fun syncFromHuawei() {
        val clientId = etHuaweiClientId.text?.toString()?.trim().orEmpty()
        val clientSecret = etHuaweiClientSecret.text?.toString()?.trim().orEmpty()
        val refreshToken = etHuaweiRefreshToken.text?.toString()?.trim().orEmpty()
        val regionIdx = spinnerHuaweiRegion.selectedItemPosition
        val baseUrl = huaweiRegions[regionIdx].second

        if (clientId.isEmpty() || clientSecret.isEmpty() || refreshToken.isEmpty()) {
            toast("Lengkapi Client ID, Client Secret, dan Refresh Token (atau klik Login Huawei).")
            return
        }

        saveHuaweiPrefs(clientId, clientSecret, refreshToken, regionIdx)
        tvHuaweiLog.text = "Menarik rekap langkah, kalori, jarak & olahraga dari Huawei Cloud..."

        lifecycleScope.launch {
            if (!healthManager.hasAllPermissions()) {
                toast("Berikan izin Health Connect terlebih dulu.")
                permissionLauncher.launch(healthManager.requiredPermissions)
                return@launch
            }
            try {
                val payload = huaweiClient.fetchRecentData(
                    baseUrl = baseUrl,
                    clientId = clientId,
                    clientSecret = clientSecret,
                    refreshToken = refreshToken,
                    daysBack = 7
                )
                saveHuaweiPrefs(clientId, clientSecret, payload.newRefreshToken, regionIdx)
                etHuaweiRefreshToken.setText(payload.newRefreshToken)

                if (payload.dailyMetrics.isEmpty() && payload.workouts.isEmpty()) {
                    tvHuaweiLog.text = "Tidak ada data baru dari Huawei Health dalam 7 hari terakhir."
                    return@launch
                }

                val (daysCount, workoutsCount) = healthManager.insertHuaweiPayload(
                    dailyMetrics = payload.dailyMetrics,
                    workouts = payload.workouts
                )
          val extra = payload.warning?.let { "\nCatatan: $it" } ?: ""
                tvHuaweiLog.text = "Sinkron Huawei selesai: $daysCount hari rekap + $workoutsCount sesi olahraga masuk ke Health Connect.$extra"
                toast("Sinkron Huawei selesai! Buka ASN Sehati untuk cek.")
                refreshStatusAndSummary()
            } catch (e: Exception) {
                tvHuaweiLog.text = "Gagal sinkron Huawei: ${e.message}"
            }
        }
    }

    private fun syncFromStrava() {
        val clientId = etStravaClientId.text?.toString()?.trim().orEmpty()
        val clientSecret = etStravaClientSecret.text?.toString()?.trim().orEmpty()
        val refreshToken = etStravaRefreshToken.text?.toString()?.trim().orEmpty()

        if (clientId.isEmpty() || clientSecret.isEmpty() || refreshToken.isEmpty()) {
            toast("Lengkapi Client ID, Client Secret, dan Refresh Token (atau klik Login Strava).")
            return
        }

        saveStravaPrefs(clientId, clientSecret, refreshToken)
        tvStravaLog.text = "Menarik data aktivitas olahraga dari Strava..."

        lifecycleScope.launch {
            if (!healthManager.hasAllPermissions()) {
                toast("Berikan izin Health Connect terlebih dulu.")
                permissionLauncher.launch(healthManager.requiredPermissions)
                return@launch
            }
            try {
                val (newRefresh, activities) = stravaClient.fetchRecentActivities(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    refreshToken = refreshToken,
                    daysBack = 7
                )
                saveStravaPrefs(clientId, clientSecret, newRefresh)
                etStravaRefreshToken.setText(newRefresh)

                if (activities.isEmpty()) {
                    tvStravaLog.text = "Tidak ada aktivitas Strava dalam 7 hari terakhir."
                    return@launch
                }

                val synced = healthManager.insertStravaActivities(
                    activities = activities,
                    estimateSteps = cbEstimateSteps.isChecked
                )
                tvStravaLog.text = "Sinkron Strava selesai: $synced sesi olahraga masuk ke Health Connect."
                toast("Sinkron Strava selesai ($synced sesi).")
                refreshStatusAndSummary()
            } catch (e: Exception) {
                tvStravaLog.text = "Gagal sinkron Strava: ${e.message}"
            }
        }
    }

    private fun pushManualData() {
        val steps = etSteps.text?.toString()?.trim()?.toLongOrNull()
        val calories = etCalories.text?.toString()?.trim()?.replace(",", ".")?.toDoubleOrNull()
        val distanceKm = etDistanceKm.text?.toString()?.trim()?.replace(",", ".")?.toDoubleOrNull()
        val hr = etHeartRate.text?.toString()?.trim()?.toLongOrNull()
        val duration = etDurationMin.text?.toString()?.trim()?.toLongOrNull()

        if (steps == null && calories == null && distanceKm == null && hr == null && duration == null) {
            toast("Isi minimal satu metrik terlebih dulu.")
            return
        }

        val selectedWorkout = workoutOptions[spinnerWorkoutType.selectedItemPosition]

        lifecycleScope.launch {
            if (!healthManager.hasAllPermissions()) {
                toast("Berikan izin Health Connect terlebih dulu.")
                permissionLauncher.launch(healthManager.requiredPermissions)
                return@launch
            }
            try {
                val count = healthManager.insertManualRecord(
                    date = selectedDate,
                    steps = steps,
                    caloriesKcal = calories,
                    distanceKm = distanceKm,
                    avgHeartRate = hr,
                    durationMinutes = duration,
                    exerciseType = selectedWorkout.second,
                    workoutLabel = selectedWorkout.first
                )
                toast("Berhasil setor $count metrik ke Health Connect!")
                refreshStatusAndSummary()
            } catch (e: Exception) {
                toast("Gagal menyetor data: ${e.message}")
            }
        }
    }

    private fun updateDateButtonText() {
        val fmt = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale("id", "ID"))
        btnPickDate.text = "Tanggal: ${selectedDate.format(fmt)}"
    }

    private fun refreshStatusAndSummary() {
        lifecycleScope.launch {
            when (healthManager.getSdkStatus()) {
                HealthConnectClient.SDK_UNAVAILABLE -> {
                    tvStatus.text = "Health Connect tidak tersedia di perangkat ini."
                    return@launch
                }
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                    tvStatus.text = "Health Connect perlu dipasang/diperbarui lewat Play Store."
                    return@launch
                }
            }

            val granted = healthManager.hasAllPermissions()
            tvStatus.text = if (granted) {
                "Terhubung ke Health Connect (Semua izin aktif)."
            } else {
                "Izin Health Connect belum lengkap. Tekan 'Beri Izin' terlebih dulu."
            }

            if (granted) {
                try {
                    val summary = healthManager.readDailySummary(LocalDate.now())
                    tvTodaySummary.text = String.format(
                        Locale("id", "ID"),
                        "Rekap Hari Ini di Health Connect:
"Rekap Hari Ini di Health Connect:\n• Langkah: %,d\n• Kalori Aktif: %.1f kkal\n• Jarak: %.2f km",
                        summary.steps,
                        summary.caloriesKcal,
                        summary.distanceMeters / 1000.0
                    )
                } catch (e: Exception) {
                    tvTodaySummary.text = "Gagal membaca rekap: ${e.message}"
                }
            }
        }
    }

    private fun saveHuaweiPrefs(clientId: String, clientSecret: String, refreshToken: String, regionIdx: Int) {
        getSharedPreferences("sehati_prefs", Context.MODE_PRIVATE).edit()
            .putString("huawei_client_id", clientId)
            .putString("huawei_client_secret", clientSecret)
            .putString("huawei_refresh_token", refreshToken)
            .putInt("huawei_region_idx", regionIdx)
            .apply()
    }

    private fun saveStravaPrefs(clientId: String, clientSecret: String, refreshToken: String) {
        getSharedPreferences("sehati_prefs", Context.MODE_PRIVATE).edit()
            .putString("strava_client_id", clientId)
            .putString("strava_client_secret", clientSecret)
            .putString("strava_refresh_token", refreshToken)
            .apply()
    }

    private fun loadSavedPrefs() {
        val prefs = getSharedPreferences("sehati_prefs", Context.MODE_PRIVATE)
        etHuaweiClientId.setText(prefs.getString("huawei_client_id", ""))
        etHuaweiClientSecret.setText(prefs.getString("huawei_client_secret", ""))
        etHuaweiRefreshToken.setText(prefs.getString("huawei_refresh_token", ""))
        spinnerHuaweiRegion.setSelection(prefs.getInt("huawei_region_idx", 0).coerceIn(0, huaweiRegions.lastIndex))

        etStravaClientId.setText(prefs.getString("strava_client_id", ""))
        etStravaClientSecret.setText(prefs.getString("strava_client_secret", ""))
        etStravaRefreshToken.setText(prefs.getString("strava_refresh_token", ""))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
}
