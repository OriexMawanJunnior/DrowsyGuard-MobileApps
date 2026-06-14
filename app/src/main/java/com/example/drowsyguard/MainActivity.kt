package com.example.drowsyguard

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Membuat timer delay selama 3 detik untuk Splash Screen
        Handler(Looper.getMainLooper()).postDelayed({
            // Berpindah dari MainActivity (Splash) ke HomeActivity
            val intent = Intent(this, HomeActivity::class.java)
            startActivity(intent)

            // Menutup Splash Screen agar tidak bisa di-back oleh user
            finish()
        }, 3000)
    }
}