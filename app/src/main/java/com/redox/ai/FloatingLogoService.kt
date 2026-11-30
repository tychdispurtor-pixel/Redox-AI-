package com.redox.ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.*
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import java.util.*

class FloatingLogoService : Service(), TextToSpeech.OnInitListener {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: ImageView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var tts: TextToSpeech
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var speechIntent: Intent

    private var isAwake = false
    private var isLogoAdded = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        tts = TextToSpeech(this, this)
        setupFloatingLogo()
        setupSpeechRecognizer()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            startListening()
        }
    }

    private fun speak(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    private fun setupFloatingLogo() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        floatingView = ImageView(this).apply {
            val savedUri = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("custom_logo_uri", null)
            if (savedUri != null) {
                try {
                    setImageURI(Uri.parse(savedUri))
                } catch (e: Exception) {
                    setImageResource(android.R.drawable.ic_btn_speak_now)
                }
            } else {
                setImageResource(android.R.drawable.ic_btn_speak_now)
            }

            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1E1E2E"))
                setStroke(6, Color.parseColor("#00E5FF"))
            }
            setPadding(20, 20, 20, 20)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            150,
            150,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 300
        }

        floatingView.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(floatingView, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val diffX = Math.abs(event.rawX - initialTouchX)
                        val diffY = Math.abs(event.rawY - initialTouchY)
                        if (diffX < 10 && diffY < 10) {
                            wakeUpRedox()
                        }
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun showLogo() {
        if (!isLogoAdded) {
            try {
                windowManager.addView(floatingView, params)
                isLogoAdded = true
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun hideLogo() {
        if (isLogoAdded) {
            try {
                windowManager.removeView(floatingView)
                isLogoAdded = false
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun setupSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                restartListeningDelayed()
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val spokenText = matches[0].lowercase(Locale.getDefault())
                    processCommand(spokenText)
                }
                restartListeningDelayed()
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun startListening() {
        mainHandler.post {
            try {
                speechRecognizer?.startListening(speechIntent)
            } catch (e: Exception) {
                restartListeningDelayed()
            }
        }
    }

    private fun restartListeningDelayed() {
        mainHandler.postDelayed({
            startListening()
        }, 600)
    }

    private fun wakeUpRedox() {
        isAwake = true
        showLogo()
        val replies = listOf("Yes Master!", "Ji Master! Hukum kijiye.")
        speak(replies.random())
    }

    private fun sleepRedox() {
        isAwake = false
        hideLogo()
        speak("Goodnight Master, main sone ja raha hoon.")
    }

    private fun processCommand(cmd: String) {
        // 1. WAKEUP COMMAND
        if (cmd.contains("wakeup redox") || cmd.contains("wake up redox") || cmd.contains("wakeup redux") || cmd.contains("wake up redux")) {
            wakeUpRedox()
            return
        }

        // 2. SLEEP / OFF COMMANDS
        if (cmd.contains("chalo redox so jao") || cmd.contains("goodnight redox") || cmd.contains("good night redox") || cmd.contains("subhratri") || cmd.contains("shubhratri")) {
            sleepRedox()
            return
        }

        if (!isAwake) return

        // 3. CLOSE CURRENT APP
        if (cmd.contains("close app") || cmd.contains("app band karo") || cmd.contains("close this app") || cmd.contains("band karo") || cmd.contains("go home")) {
            val accService = RedoxAccessibilityService.instance
            if (accService != null) {
                accService.closeCurrentApp()
                speak("App band kar diya hai Master.")
            } else {
                speak("Master, app band karne ke liye pehle Accessibility permission ON kijiye.")
            }
            return
        }

        // 4. IN-APP TASKS (CLICK, TYPE, SCROLL, BACK)
        if (cmd.startsWith("click ") || cmd.contains("par click karo")) {
            val target = cmd.replace("click ", "").replace("par click karo", "").trim()
            val clicked = RedoxAccessibilityService.instance?.clickTextOnScreen(target) ?: false
            if (clicked) speak("$target par click kar diya Master.")
            else speak("$target screen par nahi mila Master.")
            return
        }

        if (cmd.startsWith("type ") || cmd.startsWith("likho ")) {
            val textToType = cmd.replace("type ", "").replace("likho ", "").trim()
            val typed = RedoxAccessibilityService.instance?.typeTextInFocusedField(textToType) ?: false
            if (typed) speak("Type kar diya hai Master.")
            else speak("Master, pehle kisi text box par tap kijiye.")
            return
        }

        if (cmd.contains("scroll down") || cmd.contains("niche scroll")) {
            RedoxAccessibilityService.instance?.scrollScreen(true)
            return
        }
        if (cmd.contains("scroll up") || cmd.contains("upar scroll")) {
            RedoxAccessibilityService.instance?.scrollScreen(false)
            return
        }
        if (cmd.contains("go back") || cmd.contains("piche jao") || cmd.contains("back karo")) {
            RedoxAccessibilityService.instance?.goBack()
            return
        }

        // 5. SPOTIFY PLAY
        if (cmd.contains("spotify")) {
            val song = cmd.replace("play", "").replace("on spotify", "").replace("spotify par", "").replace("bajao", "").replace("chalao", "").trim()
            playOnSpotify(song)
            return
        }

        // 6. YOUTUBE ANY VIDEO / SONG PLAY
        if (cmd.contains("youtube")) {
            val query = cmd.replace("play", "").replace("on youtube", "").replace("youtube par", "").replace("video", "").replace("bajao", "").replace("chalao", "").trim()
            playOnYouTube(query)
            return
        }

        // 7. MUSIC PAUSE / RESUME
        if (cmd.contains("pause music") || cmd.contains("gaana roko") || cmd.contains("stop music") || cmd.contains("pause video")) {
            controlMedia(KeyEvent.KEYCODE_MEDIA_PAUSE)
            speak("Pause kar diya hai Master.")
            return
        }
        if (cmd.contains("resume music") || cmd.contains("play music") || cmd.contains("gaana chalao") || cmd.contains("resume video")) {
            controlMedia(KeyEvent.KEYCODE_MEDIA_PLAY)
            speak("Play kar diya hai Master.")
            return
        }

        // 8. GOOGLE SEARCH AUTOMATION
        if (cmd.contains("google") || cmd.contains("search")) {
            val query = cmd.replace("google par search karo", "")
                .replace("search on google", "")
                .replace("google search", "")
                .replace("search", "")
                .replace("google", "")
                .trim()
            if (query.isNotEmpty()) {
                searchOnGoogle(query)
            }
            return
        }

        // 9. OPEN ANY INSTALLED APP BY NAME
        if (cmd.startsWith("open ") || cmd.contains("kholo") || cmd.contains("open karo")) {
            val appName = cmd.replace("open ", "").replace("kholo", "").replace("open karo", "").trim()
            if (appName.isNotEmpty()) {
                openAnyAppByName(appName)
                return
            }
        }

        // 10. MASTER MEMORY RECALL
        if (cmd.contains("mere baare mein") || cmd.contains("who am i") || cmd.contains("main kaun hoon")) {
            val memory = getSharedPreferences("RedoxPrefs", MODE_PRIVATE).getString("master_memory", "")
            if (!memory.isNullOrEmpty()) {
                speak("Ji Master, mujhe yaad hai: $memory")
            } else {
                speak("Master, aapne abhi tak app mein apni details save nahi ki hain.")
            }
            return
        }
    }

    private fun openAnyAppByName(appName: String) {
        val pm = packageManager
        val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString().lowercase(Locale.getDefault())
            if (label.contains(appName)) {
                val launchIntent = pm.getLaunchIntentForPackage(appInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    speak("$label open kar raha hoon Master.")
                    return
                }
            }
        }
        speak("Master, mujhe $appName app phone mein nahi mila.")
    }

    private fun playOnSpotify(songName: String) {
        speak("Spotify par $songName chala raha hoon Master.")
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
        speak("YouTube par $query open kar raha hoon Master.")
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$query")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(webIntent)
        }
    }

    private fun searchOnGoogle(query: String) {
        speak("Google par $query search kar raha hoon Master.")
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(webIntent)
        }
    }

    private fun controlMedia(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun startForegroundNotification() {
        val channelId = "redox_voice_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Redox Voice Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Redox AI Listening")
            .setContentText("Master, main 'Wakeup Redox' sunne ke liye taiyar hoon.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()

        startForeground(1, notification)
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts.stop()
        tts.shutdown()
        hideLogo()
        super.onDestroy()
    }
}

