package com.example.drowsyguard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sqrt

class DetectionActivity : AppCompatActivity() {

    private lateinit var viewFinder: PreviewView
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var faceLandmarker: FaceLandmarker
    private lateinit var drowsinessEngine: DrowsinessEngine
    @Volatile
    private var isDetectionActive = false
    private var mediaPlayer: MediaPlayer? = null

    // Referensi hidung untuk hitung angle (sama dengan training Python)
    private var noseRefX: Float = -1f
    private var noseRefY: Float = -1f

    // Filter durasi: alarm hanya bunyi kalau KANTUK > 1 detik terus-menerus
    private var drowsyStartTime: Long = 0
    private var isDrowsyTimerRunning = false

    private val cameraPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) startCamera()
        else {
            Toast.makeText(this, "Izin kamera ditolak.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detection)

        viewFinder = findViewById(R.id.viewFinder)

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_berhenti).setOnClickListener { finish() }

        cameraExecutor   = Executors.newSingleThreadExecutor()
        drowsinessEngine = DrowsinessEngine(this)
        setupMediaPipe()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) startCamera()
        else cameraPermissionRequest.launch(Manifest.permission.CAMERA)
    }

    private fun setupMediaPipe() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("face_landmarker.task")
            .build()

        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setResultListener { result, inputImage ->
                // 1. Proses data wajah menggunakan BiLSTM Engine
                processFaceLandmarks(result)

                // 2. WAJIB: Tutup MPImage milik MediaPipe setelah selesai agar frame kamera bergulir
                inputImage.close()
            }
            .build()

        faceLandmarker = FaceLandmarker.createFromOptions(this, options)
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(viewFinder.surfaceProvider)
            }
            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also {
                    it.setAnalyzer(cameraExecutor) { imageProxy -> detectFace(imageProxy) }
                }
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, imageAnalyzer)

                // Set true HANYA jika kamera berhasil terikat sempurna ke lifecycle
                isDetectionActive = true

            } catch (e: Exception) {
                Log.e(DrowsinessEngine.TAG, "Gagal menyalakan kamera", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun detectFace(imageProxy: ImageProxy) {
        // Pengaman 1: Jika deteksi tidak aktif, langsung bebaskan frame kamera
        if (!isDetectionActive || !::faceLandmarker.isInitialized) {
            imageProxy.close()
            return
        }

        try {
            val bitmap = imageProxy.toBitmap()
            val mpImage = BitmapImageBuilder(bitmap).build()

            // Pengaman 2: Double-check sebelum dikirim ke background thread MediaPipe
            if (isDetectionActive) {
                // Kirim ke MediaPipe (MediaPipe yang akan bertanggung jawab menutup mpImage di ResultListener)
                faceLandmarker.detectAsync(mpImage, imageProxy.imageInfo.timestamp)
            } else {
                mpImage.close()
            }
        } catch (e: Exception) {
            Log.e(DrowsinessEngine.TAG, "Gagal memproses deteksi wajah", e)
        } finally {
            // PENTING: imageProxy milik CameraX HARUS selalu ditutup di akhir fungsi ini
            imageProxy.close()
        }
    }

    private fun processFaceLandmarks(result: FaceLandmarkerResult) {
        if (result.faceLandmarks().isEmpty()) {
            resetDrowsyTimer()
            stopAlarm()
            runOnUiThread { updateUI(DrowsinessEngine.STATUS_SAFE, noFace = true) }
            return
        }

        val lm = result.faceLandmarks()[0]

        // ── EAR — 6 landmark per mata, sama dengan training ──────────────────
        // Kiri: 362,385,387,263,373,380 | Kanan: 33,160,158,133,153,144
        val earLeft  = (dist(lm[385], lm[380]) + dist(lm[387], lm[373])) /
                (2f * dist(lm[362], lm[263]) + 1e-6f)
        val earRight = (dist(lm[160], lm[144]) + dist(lm[158], lm[153])) /
                (2f * dist(lm[33],  lm[133]) + 1e-6f)
        val ear = (earLeft + earRight) / 2f

        // ── MAR — 3 jarak vertikal, sama dengan training ──────────────────────
        // Landmark 13=atas, 14=bawah, 311/402, 81/318, 61=kiri, 291=kanan
        val mar = (dist(lm[13], lm[14]) + dist(lm[311], lm[402]) + dist(lm[81], lm[318])) /
                (3f * dist(lm[61], lm[291]) + 1e-6f)

        // ── Angle X & Y — dari pergerakan ujung hidung (landmark 1) ──────────
        // FIX: formula ini sama persis dengan compute_angles() di Python training
        // Training pakai arctan2 dari delta posisi hidung terhadap referensi awal
        val noseX = lm[1].x()
        val noseY = lm[1].y()

        // Set referensi pertama kali wajah terdeteksi
        if (noseRefX < 0f) {
            noseRefX = noseX
            noseRefY = noseY
            Log.d(DrowsinessEngine.TAG, "Referensi hidung diset: ($noseRefX, $noseRefY)")
        }

        // arctan2 dalam derajat — konsisten dengan Python Math.degrees(Math.atan2(...))
        val angleX = Math.toDegrees(
            atan2((noseY - noseRefY).toDouble(), 1.0)   // delta Y / frame height ~1.0 di normalized
        ).toFloat()
        val angleY = Math.toDegrees(
            atan2((noseX - noseRefX).toDouble(), 1.0)   // delta X / frame width
        ).toFloat()

        val status = drowsinessEngine.processFeatures(ear, mar, angleX, angleY)

        runOnUiThread {
            // Update nilai fitur di UI
            findViewById<TextView>(R.id.tv_ear).text     = String.format("%.2f", ear)
            findViewById<TextView>(R.id.tv_mar).text     = String.format("%.2f", mar)
            findViewById<TextView>(R.id.tv_angle_x).text = String.format("%.1f°", angleX)
            findViewById<TextView>(R.id.tv_angle_y).text = String.format("%.1f°", angleY)

            updateUI(status)
        }
    }

    // ── Update tampilan berdasarkan status ────────────────────────────────────
    private fun updateUI(status: String, noFace: Boolean = false) {
        val tvTitle   = findViewById<TextView>(R.id.tv_status_title)
        val tvDesc    = findViewById<TextView>(R.id.tv_status_desc)
        val cardStatus = findViewById<LinearLayout>(R.id.card_status)

        when {
            noFace -> {
                tvTitle.text = "MENCARI"
                tvDesc.text  = "Wajah tidak terdeteksi"
                cardStatus.setBackgroundColor(android.graphics.Color.parseColor("#FF9800"))
                resetDrowsyTimer()
                stopAlarm()
            }
            status == DrowsinessEngine.STATUS_COLLECTING -> {
                tvTitle.text = "MEMUAT"
                tvDesc.text  = "Mengumpulkan data..."
                cardStatus.setBackgroundColor(android.graphics.Color.parseColor("#607D8B"))
            }
            status == DrowsinessEngine.STATUS_DROWSY -> {
                tvTitle.text = "BAHAYA"
                tvDesc.text  = "Terdeteksi Kantuk!"
                cardStatus.setBackgroundColor(android.graphics.Color.parseColor("#D32F2F"))

                // Alarm hanya bunyi setelah kantuk bertahan > 1 detik
                if (!isDrowsyTimerRunning) {
                    drowsyStartTime      = System.currentTimeMillis()
                    isDrowsyTimerRunning = true
                } else if (System.currentTimeMillis() - drowsyStartTime >= 1000L) {
                    playAlarm()
                }
            }
            status == DrowsinessEngine.STATUS_ERROR -> {
                tvTitle.text = "ERROR"
                tvDesc.text  = "Model gagal dimuat"
                cardStatus.setBackgroundColor(android.graphics.Color.parseColor("#9E9E9E"))
            }
            else -> {  // AMAN
                tvTitle.text = "AMAN"
                tvDesc.text  = "Kondisi Anda Aman"
                cardStatus.setBackgroundColor(android.graphics.Color.parseColor("#4CAF50"))
                resetDrowsyTimer()
                stopAlarm()
            }
        }
    }

    private fun resetDrowsyTimer() {
        drowsyStartTime      = 0
        isDrowsyTimerRunning = false
    }

    private fun playAlarm() {
        val sharedPref  = getSharedPreferences("DrowsyPrefs", Context.MODE_PRIVATE)
        if (!sharedPref.getBoolean("ALARM_ON", true)) return
        if (mediaPlayer != null) return  // sudah bunyi

        mediaPlayer = MediaPlayer.create(this, R.raw.alarm_sound)?.apply {
            isLooping = true
            val vol = sharedPref.getFloat("ALARM_VOL", 70f) / 100f
            setVolume(vol, vol)
            start()
        }
        Log.d(DrowsinessEngine.TAG, "ALARM BUNYI")
    }

    private fun stopAlarm() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
    }

    private fun dist(
        p1: com.google.mediapipe.tasks.components.containers.NormalizedLandmark,
        p2: com.google.mediapipe.tasks.components.containers.NormalizedLandmark
    ): Float = sqrt((p1.x()-p2.x()).pow(2) + (p1.y()-p2.y()).pow(2))

    override fun onResume() {
        super.onResume()
        // Reload model jika pengguna baru saja ganti model di Settings
        drowsinessEngine.loadModel()
        // Reset referensi hidung agar angle dihitung ulang
        noseRefX = -1f
        noseRefY = -1f
    }

    override fun onPause() {
        isDetectionActive = false
        super.onPause()
        resetDrowsyTimer()
        stopAlarm()
    }

    override fun onDestroy() {
        isDetectionActive = false
        super.onDestroy()
        cameraExecutor.shutdown()
        drowsinessEngine.close()
        // FIX: tutup faceLandmarker untuk hindari memory leak
        if (::faceLandmarker.isInitialized) faceLandmarker.close()
        stopAlarm()
    }
}