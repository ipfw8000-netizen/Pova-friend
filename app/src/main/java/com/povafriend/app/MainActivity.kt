package com.povafriend.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.ContextCompat.startForegroundService

class MainActivity : AppCompatActivity() {
    private var screen by mutableStateOf(AppScreen.HOME)
    private var assistantState by mutableStateOf("جاهز — اضغط بدء الاستماع")
    private var lastCommand by mutableStateOf("")
    private var playerCommand by mutableStateOf("")
    private var playerCommandId by mutableIntStateOf(0)

    private lateinit var audioPermissionLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>
    private lateinit var cameraPermissionLauncher: androidx.activity.result.ActivityResultLauncher<String>

    private val assistantReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                VoiceAssistantService.ACTION_STATE -> {
                    assistantState = intent.getStringExtra(VoiceAssistantService.EXTRA_STATE) ?: assistantState
                }
                VoiceAssistantService.ACTION_COMMAND -> {
                    val command = intent.getStringExtra(VoiceAssistantService.EXTRA_COMMAND) ?: return
                    lastCommand = command
                    handleVoiceCommand(command)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.RECORD_AUDIO] == true || hasPermission(Manifest.permission.RECORD_AUDIO)) {
                beginAssistant()
            } else {
                toast("إذن الميكروفون ضروري للاستماع إلى كلمة التنبيه والأوامر.")
            }
        }
        cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) screen = AppScreen.CAMERA else toast("إذن الكاميرا مطلوب لتنفيذ أمر صوّر.")
        }
        assistantState = getSharedPreferences("pova", MODE_PRIVATE)
            .getString("state", "جاهز — اضغط بدء الاستماع") ?: "جاهز — اضغط بدء الاستماع"

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = androidx.compose.ui.graphics.Color(0xFF86E1D2),
                secondary = androidx.compose.ui.graphics.Color(0xFFFFC857),
                background = androidx.compose.ui.graphics.Color(0xFF101820),
                surface = androidx.compose.ui.graphics.Color(0xFF182630)
            )) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    when (screen) {
                        AppScreen.HOME -> HomeScreen(
                            status = assistantState,
                            lastCommand = lastCommand,
                            onStart = ::requestAssistantPermissions,
                            onStop = ::stopAssistant,
                            onPlayer = { screen = AppScreen.PLAYER },
                            onCamera = ::requestCamera
                        )
                        AppScreen.PLAYER -> {
                            BackHandler { screen = AppScreen.HOME }
                            PlayerScreen(
                                command = playerCommand,
                                commandId = playerCommandId,
                                onBack = { screen = AppScreen.HOME }
                            )
                        }
                        AppScreen.CAMERA -> {
                            BackHandler { screen = AppScreen.HOME }
                            CameraScreen(onBack = { screen = AppScreen.HOME })
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(VoiceAssistantService.ACTION_STATE)
            addAction(VoiceAssistantService.ACTION_COMMAND)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(assistantReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(assistantReceiver, filter)
    }

    override fun onStop() {
        try { unregisterReceiver(assistantReceiver) } catch (_: IllegalArgumentException) { }
        super.onStop()
    }

    private fun requestAssistantPermissions() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.all(::hasPermission)) beginAssistant() else audioPermissionLauncher.launch(needed.toTypedArray())
    }

    private fun beginAssistant() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("خدمة التعرف على الكلام غير متاحة على هذا الجهاز.")
            return
        }
        val intent = Intent(this, VoiceAssistantService::class.java).setAction(VoiceAssistantService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(this, intent) else startService(intent)
        } catch (e: Exception) {
            toast("تعذر بدء الاستماع. افتح التطبيق وحاول مرة أخرى: ${e.localizedMessage ?: ""}")
        }
    }

    private fun stopAssistant() {
        stopService(Intent(this, VoiceAssistantService::class.java))
        assistantState = "متوقف"
    }

    private fun requestCamera() {
        if (hasPermission(Manifest.permission.CAMERA)) screen = AppScreen.CAMERA
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun handleVoiceCommand(command: String) {
        when (command) {
            "OPEN_YOUTUBE" -> openYouTube()
            "PLAY", "PAUSE", "NEXT", "PREVIOUS" -> {
                screen = AppScreen.PLAYER
                playerCommand = command
                playerCommandId++
                if (command == "PLAY") toast("قل شغّل مرة أخرى إذا لم يبدأ الفيديو؛ قد يمنع YouTube التشغيل التلقائي.")
            }
            "CAMERA" -> requestCamera()
            else -> toast("لم أتعرف على الأمر. جرّب: افتح يوتيوب، شغّل، أوقف، المقطع التالي، صوّر.")
        }
    }

    private fun openYouTube() {
        try {
            val launch = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            if (launch != null) startActivity(launch)
            else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
        } catch (_: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
        }
    }

    private fun hasPermission(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

private enum class AppScreen { HOME, PLAYER, CAMERA }

@Composable
private fun HomeScreen(
    status: String,
    lastCommand: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPlayer: () -> Unit,
    onCamera: () -> Unit
) {
    val active = status.contains("يستمع") || status.contains("قل الأمر") || status.contains("نعم") || status.contains("ينفذ")
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        Text("Pova", fontSize = 42.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("مساعدك الصوتي", fontSize = 18.sp)
        Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (active) "●" else "○", fontSize = 30.sp, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("قل: «بوفا» أو Pova، ثم انتظر «نعم» وقل أمراً واضحاً.", modifier = Modifier.padding(top = 10.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onStart) { Text("بدء الاستماع") }
            OutlinedButton(onClick = onStop) { Text("إيقاف") }
        }
        if (lastCommand.isNotBlank()) Text("آخر أمر: ${commandArabic(lastCommand)}")
        HorizontalDivider(Modifier.padding(vertical = 2.dp))
        Text("أوامر Pova", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("افتح يوتيوب • شغّل • أوقف • المقطع التالي • المقطع السابق • صوّر", lineHeight = 24.sp)
        OutlinedButton(onClick = onPlayer, modifier = Modifier.fillMaxWidth()) { Text("مشغّل YouTube داخل Pova") }
        OutlinedButton(onClick = onCamera, modifier = Modifier.fillMaxWidth()) { Text("فتح كاميرا Pova") }
        Text(
            "ملاحظة: استماع الخلفية يظهر بإشعار دائم. تحكم الفيديو مضمون داخل مشغّل Pova؛ لا يمكن ضمان التحكم بتطبيق YouTube الخارجي بلا صلاحيات خاصة.",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
    }
}

private fun commandArabic(command: String) = when (command) {
    "OPEN_YOUTUBE" -> "افتح يوتيوب"
    "PLAY" -> "شغّل"
    "PAUSE" -> "أوقف"
    "NEXT" -> "المقطع التالي"
    "PREVIOUS" -> "المقطع السابق"
    "CAMERA" -> "صوّر"
    else -> command
}
