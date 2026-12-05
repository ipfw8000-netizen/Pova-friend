package com.povafriend.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import java.text.Normalizer
import java.util.Locale

class VoiceAssistantService : Service(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var phase = Phase.WAKE
    private var running = false
    private var ttsReady = false
    private var restartQueued = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(applicationContext, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else startForeground(NOTIFICATION_ID, notification())
            phase = Phase.WAKE
            setState("يستمع لكلمة بوفا")
            ensureRecognizer()
            listen()
        }
        return START_STICKY
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) tts?.language = Locale("ar")
    }

    private fun ensureRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setState("التعرف على الكلام غير متاح")
            stopSelf()
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).also { it.setRecognitionListener(listener) }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            setState(if (phase == Phase.WAKE) "يستمع لكلمة بوفا" else "نعم — قل الأمر الآن")
        }
        override fun onBeginningOfSpeech() { }
        override fun onRmsChanged(rmsdB: Float) { }
        override fun onBufferReceived(buffer: ByteArray?) { }
        override fun onEndOfSpeech() { setState("يعالج الكلام…") }
        override fun onError(error: Int) { scheduleListen(650) }
        override fun onResults(results: Bundle?) {
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            processHeard(heard)
        }
        override fun onPartialResults(partialResults: Bundle?) { }
        override fun onEvent(eventType: Int, params: Bundle?) { }
    }

    private fun processHeard(raw: String) {
        if (!running) return
        val text = normalize(raw)
        if (phase == Phase.WAKE) {
            if (containsWakeWord(text)) {
                phase = Phase.COMMAND
                setState("نعم — قل الأمر الآن")
                speakYes()
            } else {
                setState("يستمع لكلمة بوفا")
                scheduleListen(300)
            }
            return
        }
        val command = identifyCommand(text)
        if (command == null) {
            setState("لم أفهم الأمر — أعد كلمة بوفا")
            phase = Phase.WAKE
            scheduleListen(1000)
            return
        }
        sendBroadcast(Intent(ACTION_COMMAND).setPackage(packageName).putExtra(EXTRA_COMMAND, command))
        setState("ينفذ: ${commandLabel(command)}")
        phase = Phase.WAKE
        scheduleListen(900)
    }

    private fun speakYes() {
        if (!ttsReady) {
            scheduleListen(100)
            return
        }
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { }
            override fun onDone(utteranceId: String?) { handler.post { if (running) listen() } }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { handler.post { if (running) listen() } }
        })
        tts?.speak("نعم", TextToSpeech.QUEUE_FLUSH, null, "pova-yes")
        setState("نعم — قل الأمر الآن")
    }

    private fun listen() {
        if (!running || restartQueued) return
        restartQueued = false
        try {
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            scheduleListen(1200)
        }
    }

    private fun scheduleListen(delay: Long) {
        if (!running || restartQueued) return
        restartQueued = true
        handler.postDelayed({
            restartQueued = false
            if (running) {
                try { recognizer?.cancel() } catch (_: Exception) { }
                listen()
            }
        }, delay)
    }

    private fun setState(value: String) {
        getSharedPreferences("pova", MODE_PRIVATE).edit().putString("state", value).apply()
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra(EXTRA_STATE, value))
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(value))
    }

    private fun notification(state: String? = null): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, VoiceAssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Pova يستمع")
            .setContentText(state ?: "اضغط لإيقاف الاستماع")
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "إيقاف", stop)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Pova voice assistant", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
        tts?.stop(); tts?.shutdown(); tts = null
        getSharedPreferences("pova", MODE_PRIVATE).edit().putString("state", "متوقف").apply()
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra(EXTRA_STATE, "متوقف"))
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun normalize(value: String): String {
        val plain = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        return plain
    }

    private fun containsWakeWord(text: String) = text.contains("بوفا") || text.contains("بوفه") || text.split(' ').any { it == "pova" || it == "povah" }

    private fun identifyCommand(text: String): String? {
        return when {
            text.contains("افتح") && (text.contains("يوتيوب") || text.contains("youtube")) -> "OPEN_YOUTUBE"
            text.contains("المقطع التالي") || text.contains("التالي") -> "NEXT"
            text.contains("المقطع السابق") || text.contains("السابق") -> "PREVIOUS"
            text.contains("شغل") || text.contains("شغل") || text.contains("ابدأ") || text.contains("play") -> "PLAY"
            text.contains("اوقف") || text.contains("وقف") || text.contains("توقف") || text.contains("pause") -> "PAUSE"
            text.contains("صور") || text.contains("صوره") || text.contains("كاميرا") -> "CAMERA"
            else -> null
        }
    }

    private fun commandLabel(command: String) = when (command) {
        "OPEN_YOUTUBE" -> "فتح يوتيوب"
        "PLAY" -> "تشغيل"
        "PAUSE" -> "إيقاف مؤقت"
        "NEXT" -> "المقطع التالي"
        "PREVIOUS" -> "المقطع السابق"
        "CAMERA" -> "الكاميرا"
        else -> command
    }

    private enum class Phase { WAKE, COMMAND }

    companion object {
        const val ACTION_START = "com.povafriend.app.START_LISTENING"
        const val ACTION_STOP = "com.povafriend.app.STOP_LISTENING"
        const val ACTION_STATE = "com.povafriend.app.STATE"
        const val ACTION_COMMAND = "com.povafriend.app.COMMAND"
        const val EXTRA_STATE = "state"
        const val EXTRA_COMMAND = "command"
        private const val CHANNEL_ID = "pova_assistant"
        private const val NOTIFICATION_ID = 1001
    }
}
