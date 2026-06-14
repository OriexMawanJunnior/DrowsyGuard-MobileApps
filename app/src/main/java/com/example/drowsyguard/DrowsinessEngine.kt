package com.example.drowsyguard

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.LinkedList
import java.util.Queue

class DrowsinessEngine(private val context: Context) {

    private var interpreter: Interpreter? = null
    private var lastProbability: Float = 0f

    private val sequenceLength = 30
    private val numFeatures    = 4

    private val frameBuffer: Queue<FloatArray> = LinkedList()

    private val sharedPref: SharedPreferences =
        context.getSharedPreferences("DrowsyPrefs", Context.MODE_PRIVATE)

    private val earThreshold: Float get() = sharedPref.getFloat("EAR_THRESH", 0.25f)
    private val marThreshold: Float get() = sharedPref.getFloat("MAR_THRESH", 0.35f)

    // Parameter MinMaxScaler dari timegan_scaler.json
    private val featureMin = floatArrayOf(
        0.04039999842643738f,
        0.16519999504089355f,
        -8.843763771057128f,
        -14.271200180053711f
    )
    private val featureMax = floatArrayOf(
        0.4921000003814697f,
        0.6554999947547913f,
        7.687399864196777f,
        11.681449298858617f
    )

    init {
        loadModel()
    }

    fun loadModel() {
        interpreter?.close()
        interpreter = null
        frameBuffer.clear()
        lastProbability = 0f

        try {
            // Langsung panggil bilstm.tflite tanpa cek SharedPreferences
            val fd = context.assets.openFd("bilstm.tflite")
            val buffer: MappedByteBuffer = FileInputStream(fd.fileDescriptor)
                .channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            interpreter = Interpreter(buffer)
            Log.d(TAG, "Model bilstm.tflite berhasil dimuat!")
        } catch (e: Exception) {
            Log.e(TAG, "Gagal memuat model bilstm.tflite di assets/", e)
            interpreter = null
        }
    }

    private fun normalizeWindow(raw: Array<FloatArray>): Array<FloatArray> {
        return Array(sequenceLength) { t ->
            FloatArray(numFeatures) { f ->
                val range = featureMax[f] - featureMin[f]
                if (range == 0f) 0f
                else ((raw[t][f] - featureMin[f]) / range).coerceIn(0f, 1f)
            }
        }
    }

    fun processFeatures(ear: Float, mar: Float, angleX: Float, angleY: Float): String {
        // Safe check: cegah crash jika interpreter gagal memuat di awal
        val currentInterpreter = interpreter ?: return STATUS_ERROR

        if (frameBuffer.size >= sequenceLength) frameBuffer.poll()
        frameBuffer.add(floatArrayOf(ear, mar, angleX, angleY))

        if (frameBuffer.size < sequenceLength) return STATUS_COLLECTING

        val rawWindow = Array(sequenceLength) { FloatArray(numFeatures) }
        frameBuffer.forEachIndexed { i, frame -> rawWindow[i] = frame }

        val inputTensor  = Array(1) { normalizeWindow(rawWindow) }
        val outputTensor = Array(1) { FloatArray(1) }

        currentInterpreter.run(inputTensor, outputTensor)
        lastProbability = outputTensor[0][0]

        var closedEye = 0; var yawning = 0
        frameBuffer.forEach { f ->
            if (f[0] < earThreshold) closedEye++
            if (f[1] > marThreshold) yawning++
        }
        val half = (sequenceLength * 0.5).toInt()

        Log.d(TAG, "EAR tutup=$closedEye | Menguap=$yawning | Prob=${"%.3f".format(lastProbability)}")

        return if (lastProbability >= 0.5f || closedEye >= half || yawning >= half)
            STATUS_DROWSY else STATUS_SAFE
    }

    fun getLastProbability(): Float = lastProbability
    fun resetBuffer()  { frameBuffer.clear(); lastProbability = 0f }
    fun close()        { interpreter?.close(); interpreter = null }

    companion object {
        const val TAG               = "DrowsyGuard_Log"
        const val STATUS_COLLECTING = "MENGUMPULKAN"
        const val STATUS_SAFE       = "AMAN"
        const val STATUS_DROWSY     = "KANTUK"
        const val STATUS_ERROR      = "ERROR"
    }
}