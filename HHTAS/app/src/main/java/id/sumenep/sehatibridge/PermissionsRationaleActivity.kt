package id.sumenep.sehatibridge

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class PermissionsRationaleActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = "Kebijakan Izin SehatiBridge"
            textSize = 20f
            setPadding(0, 0, 0, 16)
        }

        val body = TextView(this).apply {
            text = "SehatiBridge hanya menulis rekap langkah, kalori aktif, jarak, detak jantung, " +
                "dan sesi olahraga dari Huawei Health Kit API / Strava API ke Android Health Connect " +
                "agar dapat dibaca oleh aplikasi ASN Sehati. Data disimpan lokal di perangkat Anda."
            textSize = 14f
            setPadding(0, 0, 0, 24)
        }

        val closeBtn = MaterialButton(this).apply {
            text = "Mengerti"
            setOnClickListener { finish() }
        }

        container.addView(title)
        container.addView(body)
        container.addView(closeBtn)
        setContentView(container)
    }
}
