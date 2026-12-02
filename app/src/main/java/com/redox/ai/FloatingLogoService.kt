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
        if (intent?.action == "ACTION_WAKEUP") {
            wakeUpRedox()
        }
        return START_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "LISTEN_AFTER_SPEAK" && isAwake) {
                        Handler(Looper.getMainLooper()).post {
                            startHighAccuracyListening()
                        }
                    } else if (utteranceId == "SHUTDOWN_NOW") {
                        Handler(Looper.getMainLooper()).post {
                            stopSelf()
                        }
                    }
                }
                override fun onError(utteranceId: String?) {}
            })
        }
    }

    private fun speak(text: String, utteranceId: String? = null) {
        val bundle = Bundle()
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, bundle, utteranceId)
    }

    private fun initVoskWakeWordEngine() {
        try {
            val modelDir = File(filesDir, "vosk-model-small-en-in-0.4")
            if (modelDir.exists()) {
                voskModel = Model(modelDir.absolutePath)
                val recognizer = Recognizer(voskModel, 16000.0f)
                voskService = SpeechService(recognizer, 16000.0f)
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
            if (partial.isNotEmpty()) {
                if (!isAwake && wakeWords.any { partial.contains(it) }) {
                    wakeUpRedox()
                }
            }
        } catch (e: Exception) {}
    }

    override fun onResult(hypothesis: String?) {
        if (hypothesis.isNullOrEmpty() || isHighAccuracyListening) return
        try {
            val text = JSONObject(hypothesis).optString("text", "").lowercase(Locale.getDefault())
            if (text.isNotEmpty()) {
                if (text.contains("operation shutdown") || (text.contains("shutdown") && text.contains("redox"))) {
                    operationShutdownRedox()
                    return
                }
                if (wakeWords.any { text.contains(it) }) {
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
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            androidRecognizer?.setRecognitionListener(object : AndroidRecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    updateNotification("🎙️ Boliye Master, main sun raha hoon...")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    isHighAccuracyListening = false
                    if (isAwake) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (isAwake) startHighAccuracyListening()
                        }, 600)
                    } else {
                        voskService?.startListening(this@FloatingLogoService)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isHighAccuracyListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spokenText = matches?.firstOrNull() ?: ""
                    if (spokenText.isNotEmpty()) {
                        updateNotification("Master: $spokenText")
                        handleSmartCommand(spokenText)
                    } else if (isAwake) {
                        startHighAccuracyListening()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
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
        val replies = listOf("Yes Master!", "Ji Master! Hukum kijiye.")
        speak(replies.random(), "LISTEN_AFTER_SPEAK")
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

        // 1. OPERATION SHUTDOWN REDOX
        if (cmd.contains("operation shutdown") || (cmd.contains("shutdown") && (cmd.contains("redox") || cmd.contains("redux") || cmd.contains("redoxx")))) {
            operationShutdownRedox()
            return
        }

        // 2. SLEEP / GOODNIGHT
        if (cmd.contains("so jao") || cmd.contains("goodnight") || cmd.contains("good night") || cmd.contains("subhratri") || cmd.contains("shubhratri")) {
            sleepRedox()
            return
        }

        // 3. GEMINI AI BRAIN CHECK
        val apiKey = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("gemini_api_key", "") ?: ""
        if (apiKey.isNotEmpty()) {
            askGeminiBrain(rawText, apiKey)
        } else {
            executeLocalFallback(cmd)
        }
    }

    private fun askGeminiBrain(userCommand: String, apiKey: String) {
        updateNotification("🧠 Redox AI soch raha hai...")
        val memory = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("master_memory", "") ?: ""

        thread {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true

                val systemPrompt = """
                    You are REDOX, a personal Android AI assistant for your 'Master'.
                    Master's Memory: $memory
                    User spoke (Hindi/English/Hinglish): "$userCommand"
                    
                    Understand the user's intent and reply ONLY with a valid JSON object (no markdown, no extra text) in this exact format:
                    {
                      "action": "OPEN_APP | CLOSE_APP | YOUTUBE | SPOTIFY | GOOGLE_SEARCH | CLICK_TEXT | TYPE_TEXT | SCROLL_DOWN | SCROLL_UP | GO_BACK | CALL | ALARM | SPEAK_ONLY",
                      "target": "app name / song or video query / search query / button text / text to type / contact name or number / time HH:MM",
                      "reply": "Short natural Hinglish reply addressing user as Master"
                    }
                    Examples:
                    - "WhatsApp khol do" -> {"action":"OPEN_APP","target":"whatsapp","reply":"WhatsApp open kar raha hoon Master."}
                    - "YouTube par Harry chalao" -> {"action":"YOUTUBE","target":"Harry","reply":"YouTube par Harry chala raha hoon Master."}
                    - "Last Night on Earth par tap karo" -> {"action":"CLICK_TEXT","target":"Last Night on Earth","reply":"Last Night on Earth par click kar diya Master."}
                    - "Subah 7 baje ka alarm laga do" -> {"action":"ALARM","target":"07:00","reply":"Subah 7 baje ka alarm laga diya hai Master."}
                    - "Mummy ko call lagao" -> {"action":"CALL","target":"Mummy","reply":"Mummy ko call laga raha hoon Master."}
                """.trimIndent()

                val body = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().apply {
                            put("text", systemPrompt)
                        }))
                    }))
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val responseText = conn.inputStream.bufferedReader().readText()
                val jsonResponse = JSONObject(responseText)
                var aiText = jsonResponse.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")

                aiText = aiText.replace("```json", "").replace("```", "").trim()
                val actionJson = JSONObject(aiText)

                val action = actionJson.optString("action", "SPEAK_ONLY")
                val target = actionJson.optString("target", "")
                val reply = actionJson.optString("reply", "Ji Master!")

                Handler(Looper.getMainLooper()).post {
                    performAiAction(action, target, reply)
                }
            } catch (e: Exception) {
                Handler(Looper.getMainLooper()).post {
                    executeLocalFallback(userCommand.lowercase(Locale.getDefault()))
                }
            }
        }
    }

    private fun performAiAction(action: String, target: String, reply: String) {
        when (action) {
            "OPEN_APP" -> openAnyAppByName(target.lowercase(Locale.getDefault()), reply)
            "CLOSE_APP" -> {
                RedoxAccessibilityService.instance?.closeCurrentApp()
                speak(reply, "LISTEN_AFTER_SPEAK")
            }
            "YOUTUBE" -> {
                speak(reply, "LISTEN_AFTER_SPEAK")
                playOnYouTube(target)
            }
            "SPOTIFY" -> {
                speak(reply, "LISTEN_AFTER_SPEAK")
                playOnSpotify(target)
            }
            "GOOGLE_SEARCH" -> {
                speak(reply, "LISTEN_AFTER_SPEAK")
                searchOnGoogle(target)
            }
            "CLICK_TEXT" -> {
                val clicked = RedoxAccessibilityService.instance?.clickTextOnScreen(target) ?: false
                if (clicked) speak(reply, "LISTEN_AFTER_SPEAK")
                else speak("Master, screen par $target nahi mila.", "LISTEN_AFTER_SPEAK")
            }
            "TYPE_TEXT" -> {
                RedoxAccessibilityService.instance?.typeTextInFocusedField(target)
                speak(reply, "LISTEN_AFTER_SPEAK")
            }
            "SCROLL_DOWN" -> {
                RedoxAccessibilityService.instance?.scrollScreen(true)
                speak(reply, "LISTEN_AFTER_SPEAK")
            }
            "SCROLL_UP" -> {
                RedoxAccessibilityService.instance?.scrollScreen(false)
                speak(reply, "LISTEN_AFTER_SPEAK")
            }
            "GO_BACK" -> {
                RedoxAccessibilityService.instance?.goBack()
                speak(reply, "LISTEN_AFTER_SPEAK")
            }
            "CALL" -> {
                speak(reply)
                makePhoneCall(target)
            }
            "ALARM" -> {
                speak(reply, "LISTEN_AFTER_SPEAK")
                setAlarm(target)
            }
            else -> speak(reply, "LISTEN_AFTER_SPEAK")
        }
    }

    private fun executeLocalFallback(cmd: String) {
        when {
            cmd.contains("close") || cmd.contains("band") -> {
                RedoxAccessibilityService.instance?.closeCurrentApp()
                speak("App band kar diya Master.", "LISTEN_AFTER_SPEAK")
            }
            cmd.contains("open") || cmd.contains("kholo") -> {
                val appName = cmd.replace("open", "").replace("kholo", "").replace("karo", "").trim()
                openAnyAppByName(appName, "$appName open kar raha hoon Master.")
            }
            cmd.contains("youtube") -> {
                val q = cmd.replace("youtube", "").replace("par", "").replace("chalao", "").replace("play", "").trim()
                speak("YouTube par $q chala raha hoon Master.", "LISTEN_AFTER_SPEAK")
                playOnYouTube(q)
            }
            cmd.contains("spotify") -> {
                val q = cmd.replace("spotify", "").replace("par", "").replace("chalao", "").replace("play", "").trim()
                speak("Spotify par $q chala raha hoon Master.", "LISTEN_AFTER_SPEAK")
                playOnSpotify(q)
            }
            else -> speak("Master, mujhe samajhne ke liye app mein Gemini API Key save kijiye.", "LISTEN_AFTER_SPEAK")
        }
    }

    private fun openAnyAppByName(appName: String, successReply: String) {
        val pm = packageManager
        val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString().lowercase(Locale.getDefault())
            if (label.contains(appName) || appName.contains(label)) {
                val launchIntent = pm.getLaunchIntentForPackage(appInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    speak(successReply, "LISTEN_AFTER_SPEAK")
                    return
                }
            }
        }
        speak("Master, mujhe $appName app phone mein nahi mila.", "LISTEN_AFTER_SPEAK")
    }

    private fun makePhoneCall(target: String) {
        var number = target.filter { it.isDigit() || it == '+' }
        if (number.length < 5) {
            val cursor = contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null
            )
            cursor?.use {
                while (it.moveToNext()) {
                    val name = it.getString(0)?.lowercase(Locale.getDefault()) ?: ""
                    if (name.contains(target.lowercase(Locale.getDefault()))) {
                        number = it.getString(1)
                        break
                    }
                }
            }
        }
        if (number.isNotEmpty()) {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } else {
            speak("Master, contacts mein $target ka number nahi mila.", "LISTEN_AFTER_SPEAK")
        }
    }

    private fun setAlarm(timeStr: String) {
        try {
            val parts = timeStr.split(":")
            val hour = parts[0].toInt()
            val minute = if (parts.size > 1) parts[1].toInt() else 0
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {}
    }

    private fun playOnSpotify(songName: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$songName")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/search/$songName")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(webIntent)
        }
    }

    private fun playOnYouTube(query: String) {
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TAS
    


