package com.example.drowsyguard

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private lateinit var sharedPref: SharedPreferences
    private lateinit var ivEyeGuide: ImageView
    private lateinit var tvEyeDesc: TextView

    private lateinit var rgEyeSize: RadioGroup
    private lateinit var sliderEar: Slider
    private lateinit var switchManualEar: SwitchMaterial

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        sharedPref = getSharedPreferences("DrowsyPrefs", Context.MODE_PRIVATE)

        // Bind UI Components
        val btnBack        = findViewById<ImageView>(R.id.btn_back_settings)
        val rbEyeSmall     = findViewById<RadioButton>(R.id.rb_eye_small)
        val rbEyeNormal    = findViewById<RadioButton>(R.id.rb_eye_normal)
        val rbEyeLarge     = findViewById<RadioButton>(R.id.rb_eye_large)
        val switchAlarm    = findViewById<SwitchMaterial>(R.id.switch_alarm)
        val sliderVolume   = findViewById<Slider>(R.id.slider_volume)
        val btnSimpan      = findViewById<MaterialButton>(R.id.btn_simpan)

        rgEyeSize       = findViewById(R.id.rg_eye_size)
        sliderEar       = findViewById(R.id.slider_ear)
        switchManualEar = findViewById(R.id.switch_manual_ear)
        ivEyeGuide      = findViewById(R.id.iv_eye_guide)
        tvEyeDesc       = findViewById(R.id.tv_eye_desc)

        btnBack.setOnClickListener { finish() }

        // 1. Muat Status Tombol Sakelar Kunci EAR
        val isManualMode = sharedPref.getBoolean("EAR_MANUAL_MODE", false)
        switchManualEar.isChecked = isManualMode

        // 2. Tentukan Posisi Input EAR Sesuai Data Terakhir
        val currentEar = sharedPref.getFloat("EAR_THRESH", 0.20f)
        sliderEar.value = currentEar

        when {
            currentEar <= 0.14f -> {
                rbEyeSmall.isChecked = true
                updateEyeGuideVisual("sipit")
            }
            currentEar >= 0.24f -> {
                rbEyeLarge.isChecked = true
                updateEyeGuideVisual("lebar")
            }
            else -> {
                rbEyeNormal.isChecked = true
                updateEyeGuideVisual("normal")
            }
        }

        toggleEarInputViews(isManualMode)

        // 3. Muat Data Audio Alarm (Tanpa MAR)
        switchAlarm.isChecked = sharedPref.getBoolean("ALARM_ON", true)
        sliderVolume.value    = sharedPref.getFloat("ALARM_VOL", 70.0f)

        // 4. Listener Sakelar EAR
        switchManualEar.setOnCheckedChangeListener { _, isChecked ->
            toggleEarInputViews(isChecked)
        }

        rgEyeSize.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.rb_eye_small  -> updateEyeGuideVisual("sipit")
                R.id.rb_eye_normal -> updateEyeGuideVisual("normal")
                R.id.rb_eye_large  -> updateEyeGuideVisual("lebar")
            }
        }

        // 5. Simpan Pengaturan
        btnSimpan.setOnClickListener {
            val editor = sharedPref.edit()
            val manualActive = switchManualEar.isChecked

            editor.putBoolean("EAR_MANUAL_MODE", manualActive)

            if (manualActive) {
                editor.putFloat("EAR_THRESH", sliderEar.value)
            } else {
                val selectedEarThresh = when (rgEyeSize.checkedRadioButtonId) {
                    R.id.rb_eye_small  -> 0.15f
                    R.id.rb_eye_large  -> 0.25f
                    else               -> 0.20f
                }
                editor.putFloat("EAR_THRESH", selectedEarThresh)
            }

            // Simpan parameter sisa (MAR tidak ikut disimpan lagi)
            editor.putBoolean("ALARM_ON", switchAlarm.isChecked)
            editor.putFloat("ALARM_VOL", sliderVolume.value)

            val success = editor.commit()
            if (success) {
                Toast.makeText(this, "Pengaturan berhasil disimpan!", Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }

    private fun toggleEarInputViews(manualModeActive: Boolean) {
        sliderEar.isEnabled = manualModeActive
        for (i in 0 until rgEyeSize.childCount) {
            rgEyeSize.getChildAt(i).isEnabled = !manualModeActive
        }
        ivEyeGuide.alpha = if (manualModeActive) 0.4f else 1.0f
    }

    private fun updateEyeGuideVisual(kategori: String) {
        when (kategori) {
            "sipit" -> {
                tvEyeDesc.text = "Karakteristik: Kelopak tunggal (monolid) atau mata cenderung sipit saat melek normal."
                ivEyeGuide.setImageResource(R.drawable.guide_eye_small) // Aktif memuat gambar mata sipit
            }
            "lebar" -> {
                tvEyeDesc.text = "Karakteristik: Kelopak mata terbuka lebar, bulat besar, atau lipatan mata sangat tegas."
                ivEyeGuide.setImageResource(R.drawable.guide_eye_large) // Aktif memuat gambar mata lebar
            }
            else -> {
                tvEyeDesc.text = "Karakteristik: Bentuk proporsional standar Asia. Cocok untuk mayoritas pengguna."
                ivEyeGuide.setImageResource(R.drawable.guide_eye_normal) // Aktif memuat gambar mata normal
            }
        }
    }
}