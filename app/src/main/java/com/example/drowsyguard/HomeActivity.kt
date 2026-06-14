package com.example.drowsyguard

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class HomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        // Mengenali tombol berdasarkan ID yang ada di file XML
        val btnMulaiDeteksi = findViewById<MaterialButton>(R.id.btn_mulai_deteksi)
        val btnPengaturan = findViewById<MaterialButton>(R.id.btn_pengaturan)

        // Logika saat tombol MULAI DETEKSI diklik
        btnMulaiDeteksi.setOnClickListener {
            val intent = Intent(this, DetectionActivity::class.java)
            startActivity(intent)
        }

        // Logika saat tombol PENGATURAN diklik
        btnPengaturan.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java)
            startActivity(intent)
        }
    }
}