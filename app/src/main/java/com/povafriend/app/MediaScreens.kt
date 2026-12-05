package com.povafriend.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executor

@Composable
fun PlayerScreen(command: String, commandId: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    var source by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("الصق رابط فيديو أو قائمة تشغيل من YouTube ثم اضغط تحميل.") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }

    LaunchedEffect(commandId, pageReady) {
        if (pageReady && command.isNotBlank()) {
            val js = when (command) {
                "PLAY" -> "playVideo"
                "PAUSE" -> "pauseVideo"
                "NEXT" -> "nextVideo"
                "PREVIOUS" -> "previousVideo"
                else -> ""
            }
            if (js.isNotEmpty()) webView?.evaluateJavascript("window.povaCommand && window.povaCommand('$js')", null)
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("رجوع") }
            Text("مشغّل Pova", style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(
            value = source,
            onValueChange = { source = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("رابط YouTube") },
            singleLine = true
        )
        Button(onClick = {
            val config = youtubeConfig(source)
            if (config == null) message = "الرابط غير واضح. استخدم رابط فيديو watch?v=... أو قائمة playlist?list=..."
            else {
                pageReady = false
                message = "جاري تحميل مشغّل YouTube…"
                webView?.loadDataWithBaseURL("https://www.youtube.com", playerHtml(config), "text/html", "UTF-8", null)
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("تحميل الفيديو / القائمة") }
        Text(message, style = MaterialTheme.typography.bodySmall)
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            message = "المشغّل جاهز. قد يتطلب YouTube ضغطة تشغيل أولى بسبب قيود التشغيل التلقائي."
                        }
                    }
                    webView = this
                }
            },
            update = { webView = it }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            OutlinedButton(onClick = { webView?.evaluateJavascript("window.povaCommand('previousVideo')", null) }) { Text("السابق") }
            Button(onClick = { webView?.evaluateJavascript("window.povaCommand('playVideo')", null) }) { Text("تشغيل") }
            OutlinedButton(onClick = { webView?.evaluateJavascript("window.povaCommand('pauseVideo')", null) }) { Text("إيقاف") }
            OutlinedButton(onClick = { webView?.evaluateJavascript("window.povaCommand('nextVideo')", null) }) { Text("التالي") }
        }
        Text("الأوامر الصوتية للتشغيل والتنقل تعمل عند تحميل المحتوى هنا. التحكم بتطبيق YouTube الخارجي غير مضمون.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun CameraScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var result by remember { mutableStateOf("وجّه الكاميرا واضغط التقاط، أو قل «بوفا، صوّر» بعد منح الإذن.") }

    LaunchedEffect(previewView, lifecycleOwner) {
        val view = previewView ?: return@LaunchedEffect
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                imageCapture = capture
            } catch (e: Exception) {
                result = "تعذر تشغيل الكاميرا: ${e.localizedMessage ?: "خطأ غير معروف"}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("رجوع") }
            Text("كاميرا Pova", style = MaterialTheme.typography.titleLarge)
        }
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx -> PreviewView(ctx).also { previewView = it } },
            update = { previewView = it }
        )
        Text(result, style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                val capture = imageCapture
                if (capture == null) { result = "الكاميرا ما زالت تجهز…"; return@Button }
                val directory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
                if (!directory.exists()) directory.mkdirs()
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
                val file = File(directory, "POVA_$timestamp.jpg")
                val options = ImageCapture.OutputFileOptions.Builder(file).build()
                capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        result = "تم حفظ الصورة داخل مساحة التطبيق: ${file.name}"
                    }
                    override fun onError(exception: ImageCaptureException) {
                        result = "فشل التقاط الصورة: ${exception.localizedMessage ?: "خطأ"}"
                    }
                })
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("التقاط صورة") }
    }
}

private fun youtubeConfig(input: String): String? {
    val uri = try { Uri.parse(input.trim()) } catch (_: Exception) { return null }
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    if (!(host == "youtu.be" || host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com"))) return null
    val playlist = uri.getQueryParameter("list")
    if (!playlist.isNullOrBlank()) return "playlist:$playlist"
    val videoId = when {
        host == "youtu.be" -> uri.pathSegments.firstOrNull()
        uri.path == "/watch" -> uri.getQueryParameter("v")
        uri.pathSegments.firstOrNull() in listOf("embed", "shorts", "live") -> uri.pathSegments.getOrNull(1)
        else -> null
    }
    return videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) }?.let { "video:$it" }
}

private fun playerHtml(config: String): String {
    val target = if (config.startsWith("playlist:")) {
        "listType:'playlist',list:'${config.removePrefix("playlist:")}'"
    } else {
        "videoId:'${config.removePrefix("video:")}'"
    }
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body,#player{margin:0;width:100%;height:100%;background:#000}iframe{width:100%;height:100%}</style>
        </head><body><div id="player"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
          var player;
          function onYouTubeIframeAPIReady(){
            player = new YT.Player('player',{height:'100%',width:'100%',$target,
              playerVars:{playsinline:1,controls:1,autoplay:0},
              events:{onReady:function(){},onError:function(){document.body.insertAdjacentHTML('beforeend','<p style="color:white">تعذر تشغيل هذا المحتوى في المشغّل المضمن.</p>')}}});
          }
          window.povaCommand=function(action){if(!player)return;try{player[action]();}catch(e){}};
        </script></body></html>
    """.trimIndent()
}
