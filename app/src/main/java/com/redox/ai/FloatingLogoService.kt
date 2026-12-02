package com.redox.ai

import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.speech.RecognitionListener as AndroidRecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.*
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.*
import kotlin.concurrent.thread

class FloatingLogoService : Service(), TextToSpeech.OnInitListener, RecognitionListener {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: ImageView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var tts: TextToSpeech

    private var voskModel: Model? = null
    private var voskService: SpeechService? = null
    private var androidRecognizer: SpeechRecognizer? = null

    private var isAwake = false
    private var isLogoAdded = false
    private var isHighAccuracyListening = false

    private val wakeWords = listOf(
        "wakeup", "wake up", "redox", "redux", "redoox", "redouts", "redoxx",
        "red ox", "read ox", "red talks", "red box", "red docks", "re docks", "rodox", "ridox"
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification("Master, 'Wakeup Redox' sunne ke liye taiyar hoon.")
        tts = TextToSpeech(this, this)
        setupFloatingLogo()
        initVoskWakeWordEngine()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "ACTION_WAKEUP") wakeUpRedox()
        return START_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    Handler(Looper.getMainLooper()).post {
                        if (utteranceId == "LISTEN_AFTER_SPEAK" && isAwake) startHighAccuracyListening()
                        else if (utteranceId == "SHUTDOWN_NOW") stopSelf()
                    }
                }
                override fun onError(utteranceId: String?) {}
            })
        }
    }

    private fun speak(text: String, utteranceId: String? = null) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
    }

    private fun initVoskWakeWordEngine() {
        try {
            val modelDir = File(filesDir, "vosk-model-small-en-in-0.4")
            if (modelDir.exists()) {
                voskModel = Model(modelDir.absolutePath)
                voskService = SpeechService(Recognizer(voskModel, 16000.0f), 16000.0f)
                voskService?.startListening(this)
            }
        } catch (e: Exception) {
            updateNotification("Wakeup Engine Error: ${e.message}")
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        if (hypothesis.isNullOrEmpty() || isHighAccuracyListening) return
        try {
            val partial = JSONObject(hypothesis).optString("partial", "").lowercase(Locale.getDefault())
            if (!isAwake && partial.isNotEmpty() && wakeWords.any { partial.contains(it) }) wakeUpRedox()
        } catch (e: Exception) {}
    }

    override fun onResult(hypothesis: String?) {
        if (hypothesis.isNullOrEmpty() || isHighAccuracyListening) return
        try {
            val text = JSONObject(hypothesis).optString("text", "").lowercase(Locale.getDefault())
            if (text.isNotEmpty()) {
                if (text.contains("operation shutdown") || (text.contains("shutdown") && text.contains("redox"))) {
                    operationShutdownRedox()
                } else if (wakeWords.any { text.contains(it) }) {
                    wakeUpRedox()
                }
            }
        } catch (e: Exception) {}
    }

    override fun onFinalResult(hypothesis: String?) { onResult(hypothesis) }
    override fun onError(exception: Exception?) {}
    override fun onTimeout() {}

    private fun startHighAccuracyListening() {
        if (!isAwake) return
        try {
            voskService?.stop()
            isHighAccuracyListening = true
            androidRecognizer?.destroy()
            androidRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            }
            androidRecognizer?.setRecognitionListener(object : AndroidRecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { updateNotification("🎙️ Boliye Master...") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onError(error: Int) {
                    isHighAccuracyListening = false
                    if (isAwake) Handler(Looper.getMainLooper()).postDelayed({ if (isAwake) startHighAccuracyListening() }, 600)
                    else voskService?.startListening(this@FloatingLogoService)
                }
                override fun onResults(results: Bundle?) {
                    isHighAccuracyListening = false
                    val spokenText = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                    if (spokenText.isNotEmpty()) {
                        updateNotification("Master: $spokenText")
                        handleSmartCommand(spokenText)
                    } else if (isAwake) startHighAccuracyListening()
                }
            })
            androidRecognizer?.startListening(intent)
        } catch (e: Exception) {
            isHighAccuracyListening = false
            voskService?.startListening(this)
        }
    }

    private fun wakeUpRedox() {
        isAwake = true
        showLogo()
        updateNotification("Active! Hukum kijiye Master...")
        speak(listOf("Yes Master!", "Ji Master! Hukum kijiye.").random(), "LISTEN_AFTER_SPEAK")
    }

    private fun sleepRedox() {
        isAwake = false
        isHighAccuracyListening = false
        androidRecognizer?.destroy()
        hideLogo()
        updateNotification("Sleeping... Boliye 'Wakeup Redox'")
        speak("Goodnight Master, main sone ja raha hoon.")
        voskService?.startListening(this)
    }

    private fun operationShutdownRedox() {
        isAwake = false
        isHighAccuracyListening = false
        androidRecognizer?.destroy()
        hideLogo()
        speak("Operation Shutdown initiated. Shutting down completely Master, alvida!", "SHUTDOWN_NOW")
    }

    private fun handleSmartCommand(rawText: String) {
        val cmd = rawText.lowercase(Locale.getDefault())
        if (cmd.contains("operation shutdown") || (cmd.contains("shutdown") && (cmd.contains("redox") || cmd.contains("redux") || cmd.contains("redoxx")))) {
            operationShutdownRedox()
            return
        }
        if (cmd.contains("so jao") || cmd.contains("goodnight") || cmd.contains("good night") || cmd.contains("subhratri")) {
            sleepRedox()
            return
        }
        val apiKey = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("gemini_api_key", "")?.trim() ?: ""
        if (apiKey.startsWith("AIza") || apiKey.startsWith("AQ.")) {
            askGeminiBrain(rawText, apiKey)
        } else {
            executeLocalFallback(cmd)
        }
    }

    private fun askGeminiBrain(userCommand: String, apiKey: String) {
        updateNotification("🧠 Redox AI soch raha hai...")
        val prefs = getSharedPreferences("RedoxPrefs", MODE_PRIVATE)
        val memory = prefs.getString("master_memory", "") ?: ""
        val customQA = prefs.getString("custom_qa", "") ?: ""

        thread {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                    doOutput = true
                }
                val prompt = "You are REDOX, a personal Android AI assistant created by your Master 'Cyprus Coder' whose real name is 'Ram Dwivedi'. NEVER say Google created you; ALWAYS proudly say 'Mujhe mere Master Cyprus Coder ne banaya hai, jinka asli naam Ram Dwivedi hai.'\n" +
                        "Custom Q&A Rules:\n$customQA\n" +
                        "Master Memory: $memory\n" +
                        "User said: \"$userCommand\"\n" +
                        "STRICT ACTION RULES:\n" +
                        "1. If user says 'click', 'click on', 'tap', 'dabao', or 'par click' (for example: 'click on Tere Nishan' or 'click on play button'), ALWAYS use action 'CLICK_TEXT' and put ONLY the clean item/button name in 'target' (e.g. 'Tere Nishan' or 'Play', NEVER include the word 'button' or 'on' in target, and NEVER use YOUTUBE search when user says click/tap).\n" +
                        "2. If user says 'open [app]' (like Instagram, WhatsApp, YouTube, Spotify), ALWAYS use 'OPEN_APP'.\n" +
                        "Reply ONLY valid JSON: {\"action\":\"OPEN_APP|CLOSE_APP|YOUTUBE|SPOTIFY|GOOGLE_SEARCH|CLICK_TEXT|TYPE_TEXT|SCROLL_DOWN|SCROLL_UP|GO_BACK|CALL|ALARM|SPEAK_ONLY\",\"target\":\"value\",\"reply\":\"Short Hinglish reply to Master\"}"

                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                if (code == 200) {
                    val res = JSONObject(conn.inputStream.bufferedReader().readText())
                    val aiText = res.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").replace("```json", "").replace("```", "").trim()
                    val actionJson = JSONObject(aiText)

                    Handler(Looper.getMainLooper()).post {
                        performAiAction(actionJson.optString("action", "SPEAK_ONLY"), actionJson.optString("target", ""), actionJson.optString("reply", "Ji Master!"))
                    }
                } else {
                    Handler(Looper.getMainLooper()).post { executeLocalFallback(userCommand.lowercase(Locale.getDefault())) }
                }
            } catch (e: Exception) {
                Handler(Looper.getMainLooper()).post { executeLocalFallback(userCommand.lowercase(Locale.getDefault())) }
            }
        }
    }

    private fun performAiAction(action: String, target: String, reply: String) {
        when (action) {
            "OPEN_APP" -> openAnyAppByName(target.lowercase(Locale.getDefault()), reply)
            "CLOSE_APP" -> { RedoxAccessibilityService.instance?.closeCurrentApp(); speak(reply, "LISTEN_AFTER_SPEAK") }
            "YOUTUBE" -> { speak(reply, "LISTEN_AFTER_SPEAK"); openUri("https://www.youtube.com/results?search_query=$target", "com.google.android.youtube", target) }
            "SPOTIFY" -> { speak(reply, "LISTEN_AFTER_SPEAK"); openUri("spotify:search:$target", null, null) }
            "GOOGLE_SEARCH" -> { speak(reply, "LISTEN_AFTER_SPEAK"); openUri("https://www.google.com/search?q=$target", null, null) }
            "CLICK_TEXT" -> {
                val cleanTarget = target.replace("button", "", ignoreCase = true).trim()
                val ok = RedoxAccessibilityService.instance?.clickTextOnScreen(cleanTarget) ?: false
                speak(if (ok) reply else "Master, screen par $cleanTarget nahi mila.", "LISTEN_AFTER_SPEAK")
            }
            "TYPE_TEXT" -> { RedoxAccessibilityService.instance?.typeTextInFocusedField(target); speak(reply, "LISTEN_AFTER_SPEAK") }
            "SCROLL_DOWN" -> { RedoxAccessibilityService.instance?.scrollScreen(true); speak(reply, "LISTEN_AFTER_SPEAK") }
            "SCROLL_UP" -> { RedoxAccessibilityService.instance?.scrollScreen(false); speak(reply, "LISTEN_AFTER_SPEAK") }
            "GO_BACK" -> { RedoxAccessibilityService.instance?.goBack(); speak(reply, "LISTEN_AFTER_SPEAK") }
            "CALL" -> { speak(reply); makePhoneCall(target) }
            "ALARM" -> { speak(reply, "LISTEN_AFTER_SPEAK"); setAlarm(target) }
            else -> speak(reply, "LISTEN_AFTER_SPEAK")
        }
    }

    private fun executeLocalFallback(cmd: String) {
        when {
            cmd.contains("kisne banaya") || cmd.contains("creator") || cmd.contains("who made you") -> {
                speak("Mujhe mere Master Cyprus Coder ne banaya hai, jinka asli naam Ram Dwivedi hai.", "LISTEN_AFTER_SPEAK")
            }
            cmd.contains("click") || cmd.contains("tap") -> {
                val target = cmd.replace("click on", "").replace("click", "").replace("tap on", "").replace("tap", "").replace("button", "").trim()
                val ok = RedoxAccessibilityService.instance?.clickTextOnScreen(target) ?: false
                speak(if (ok) "$target par click kar diya Master." else "Master, screen par $target nahi mila.", "LISTEN_AFTER_SPEAK")
            }
            cmd.contains("close") || cmd.contains("band") -> { RedoxAccessibilityService.instance?.closeCurrentApp(); speak("App band kar diya Master.", "LISTEN_AFTER_SPEAK") }
            cmd.contains("youtube") -> {
                val q = cmd.replace("youtube", "").replace("par", "").replace("play", "").replace("chalao", "").trim()
                speak("YouTube par $q chala raha hoon Master.", "LISTEN_AFTER_SPEAK")
                openUri("https://www.youtube.com/results?search_query=$q", "com.google.android.youtube", q)
            }
            cmd.contains("spotify") -> {
                val s = cmd.replace("spotify", "").replace("on", "").replace("play", "").trim()
                speak("Spotify par $s chala raha hoon Master.", "LISTEN_AFTER_SPEAK")
                openUri("spotify:search:$s", null, null)
            }
            cmd.contains("open") || cmd.contains("khol") -> {
                val app = cmd.replace("open", "").replace("kholo", "").replace("khol do", "").replace("karo", "").trim()
                openAnyAppByName(app, "$app open kar raha hoon Master.")
            }
            else -> speak("Master, internet ya Gemini API check kijiye.", "LISTEN_AFTER_SPEAK")
        }
    }

    private fun openAnyAppByName(appName: String, successReply: String) {
        val pm = packageManager
        val directPkg = when {
            appName.contains("insta") -> "com.instagram.android"
            appName.contains("whatsapp") || appName.contains("wp") -> "com.whatsapp"
            appName.contains("youtube") -> "com.google.android.youtube"
            appName.contains("spotify") -> "com.spotify.music"
            else -> null
        }
        if (directPkg != null) {
            pm.getLaunchIntentForPackage(directPkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
                speak(successReply, "LISTEN_AFTER_SPEAK")
                return
            }
        }
        for (app in pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
            val label = pm.getApplicationLabel(app).toString().lowercase(Locale.getDefault())
            if (label.contains(appName) || appName.contains(label)) {
                pm.getLaunchIntentForPackage(app.packageName)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(it)
                    speak(successReply, "LISTEN_AFTER_SPEAK")
                    return
                }
            }
        }
        speak("Master, mujhe $appName app phone mein nahi mila.", "LISTEN_AFTER_SPEAK")
    }

    private fun openUri(uriStr: String, pkg: String?, ytQuery: String?) {
        try {
            if (pkg != null && ytQuery != null) {
                startActivity(Intent(Intent.ACTION_SEARCH).apply { setPackage(pkg); putExtra("query", ytQuery); addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
        } catch (e: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) } catch (ex: Exception) {}
        }
    }

    private fun makePhoneCall(target: String) {
        var number = target.filter { it.isDigit() || it == '+' }
        if (number.length < 5) {
            contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
                while (it.moveToNext()) {
                    if (it.getString(0)?.lowercase(Locale.getDefault())?.contains(target.lowercase(Locale.getDefault())) == true) {
                        number = it.getString(1); break
                    }
                }
            }
        }
        if (number.isNotEmpty()) startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        else speak("Master, contacts mein $target ka number nahi mila.", "LISTEN_AFTER_SPEAK")
    }

    private fun setAlarm(timeStr: String) {
        try {
            val parts = timeStr.split(":")
            startActivity(Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, parts[0].toInt())
                putExtra(AlarmClock.EXTRA_MINUTES, if (parts.size > 1) parts[1].toInt() else 0)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {}
    }

    private fun setupFloatingLogo() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = ImageView(this).apply {
            val savedUri = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("custom_logo_uri", null)
            if (savedUri != null) { try { setImageURI(Uri.parse(savedUri)) } catch (e: Exception) { setImageResource(android.R.drawable.ic_btn_speak_now) } }
            else setImageResource(android.R.drawable.ic_btn_speak_now)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#1E1E2E")); setStroke(6, Color.parseColor("#00E5FF")) }
            setPadding(20, 20, 20, 20)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(150, 150, flag, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 100; y = 300 }
        floatingView.setOnTouchListener(object : View.OnTouchListener {
            var ix = 0; var iy = 0; var itx = 0f; var ity = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { ix = params.x; iy = params.y; itx = e.rawX; ity = e.rawY; return true }
                    MotionEvent.ACTION_MOVE -> { params.x = ix + (e.rawX - itx).toInt(); params.y = iy + (e.rawY - ity).toInt(); windowManager.updateViewLayout(floatingView, params); return true }
                    MotionEvent.ACTION_UP -> { if (Math.abs(e.rawX - itx) < 10 && Math.abs(e.rawY - ity) < 10) wakeUpRedox(); return true }
                }
                return false
            }
        })
    }

    private fun showLogo() { if (!isLogoAdded) try { windowManager.addView(floatingView, params); isLogoAdded = true } catch (e: Exception) {} }
    private fun hideLogo() { if (isLogoAdded) try { windowManager.removeView(floatingView); isLogoAdded = false } catch (e: Exception) {} }

    private fun updateNotification(text: String) {
        val n = NotificationCompat.Builder(this, "redox_voice_channel").setContentTitle("Redox AI").setContentText(text).setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        getSystemService(NotificationManager::class.java).notify(1, n)
    }

    private fun startForegroundNotification(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("redox_voice_channel", "Redox Voice Service", NotificationManager.IMPORTANCE_LOW))
        }
        val n = NotificationCompat.Builder(this, "redox_voice_channel").setContentTitle("Redox AI").setContentText(text).setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        startForeground(1, n)
    }

    override fun onDestroy() {
        voskService?.stop(); voskService?.shutdown(); voskModel?.close(); androidRecognizer?.destroy(); tts.stop(); tts.shutdown(); hideLogo()
        super.onDestroy()
    }
}
// END OF FILE

        
        

    


