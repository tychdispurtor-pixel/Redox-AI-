package com.redox.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.util.*
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private lateinit var statusText: TextView

    private val pickLogoLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val imageUri: Uri? = result.data?.data
            if (imageUri != null) {
                contentResolver.takePersistableUriPermission(imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                getSharedPreferences("RedoxPrefs", MODE_PRIVATE).edit()
                    .putString("custom_logo_uri", imageUri.toString())
                    .apply()
                Toast.makeText(this, "Naya Logo Save Ho Gaya Master!", Toast.LENGTH_SHORT).show()
                speak("Naya logo set ho gaya hai Master.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 40, 40, 40)
        }

        val title = TextView(this).apply {
            text = "🤖 REDOX AI - Phase 2 (Vosk Offline Engine)"
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }

        statusText = TextView(this).apply {
            text = "Status: Ready Master"
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 25)
        }

        val btnSelectLogo = Button(this).apply {
            text = "1. Custom Logo Chunein (Gallery)"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                pickLogoLauncher.launch(intent)
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "2. App Control Permission ON Karein (Accessibility)"
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Installed Apps mein jaakar 'Redox AI' ON karein", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnStartVoice = Button(this).apply {
            text = "3. Redox Voice Engine ON Karein"
            setOnClickListener {
                checkPermissionsAndPrepareModel()
            }
        }

        val btnDirectWakeup = Button(this).apply {
            text = "4. Direct Wakeup (Screen Par Logo Layein)"
            setOnClickListener {
                val intent = Intent(this@MainActivity, FloatingLogoService::class.java).apply {
                    action = "ACTION_WAKEUP"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                statusText.text = "Status: Awake! Logo screen par hai"
            }
        }

        val btnStopVoice = Button(this).apply {
            text = "5. Redox Sleep Mode (OFF)"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingLogoService::class.java))
                statusText.text = "Status: Sleeping... Goodnight Master"
                speak("Goodnight Master, main sone ja raha hoon.")
            }
        }

        val memoryLabel = TextView(this).apply {
            text = "\n🧠 Master Ke Baare Mein Jaankari (Memory):"
            textSize = 16f
            setPadding(0, 25, 0, 10)
        }

        val prefs = getSharedPreferences("RedoxPrefs", MODE_PRIVATE)
        val memoryInput = EditText(this).apply {
            hint = "Apne baare mein likhein (Naam, pasand, kaam, city)..."
            setText(prefs.getString("master_memory", ""))
            minLines = 3
        }

        val btnSaveMemory = Button(this).apply {
            text = "Save Master Memory"
            setOnClickListener {
                prefs.edit().putString("master_memory", memoryInput.text.toString()).apply()
                Toast.makeText(this@MainActivity, "Memory Saved Master!", Toast.LENGTH_SHORT).show()
                speak("Ji Master, maine aapki baatein yaad rakh li hain.")
            }
        }

        val commandsGuide = TextView(this).apply {
            text = "\n🗣️ Voice Commands (Bina Beep ke 24/7 Sunega):\n" +
                    "• ON: 'Wakeup Redox'\n" +
                    "• OFF: 'Goodnight Redox' / 'Chalo Redox So jaoo ab' / 'Subhratri'\n" +
                    "• App Open: 'Open WhatsApp' / 'Instagram kholo' / 'Camera open karo'\n" +
                    "• App Close: 'Close app' / 'App band karo'\n" +
                    "• In-App Task: 'Click [button]' / 'Type [text]' / 'Scroll down' / 'Go back'\n" +
                    "• YouTube Video: 'YouTube par [video/topic] chalao'\n" +
                    "• Spotify: 'Play [song] on Spotify'\n" +
                    "• Google: 'Google par search karo [topic]'"
            textSize = 13f
            setPadding(0, 25, 0, 20)
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(btnSelectLogo)
        layout.addView(btnAccessibility)
        layout.addView(btnStartVoice)
        layout.addView(btnDirectWakeup)
        layout.addView(btnStopVoice)
        layout.addView(memoryLabel)
        layout.addView(memoryInput)
        layout.addView(btnSaveMemory)
        layout.addView(commandsGuide)

        scrollView.addView(layout)
        setContentView(scrollView)
    }

    private fun checkPermissionsAndPrepareModel() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Please 'Display over other apps' permission ON karein", Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
            return
        }

        val modelDir = File(filesDir, "vosk-model-small-en-in-0.4")
        if (modelDir.exists() && File(modelDir, "am/final.mdl").exists()) {
            startRedoxService()
        } else {
            statusText.text = "Status: Downloading Offline Voice Brain (40MB)... Ek minute rukein Master"
            speak("Master, pehli baar apna offline voice brain download kar raha hoon, ek minute rukiye.")
            downloadAndExtractModel(modelDir)
        }
    }

    private fun downloadAndExtractModel(targetDir: File) {
        thread {
            try {
                val zipFile = File(cacheDir, "vosk_model.zip")
                val url = URL("https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip")
                url.openStream().use { input ->
                    FileOutputStream(zipFile).use { output ->
                        input.copyTo(output)
                    }
                }
                ZipInputStream(zipFile.inputStream()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val newFile = File(filesDir, entry.name)
                        if (entry.isDirectory) {
                            newFile.mkdirs()
                        } else {
                            newFile.parentFile?.mkdirs()
                            FileOutputStream(newFile).use { fos ->
                                zis.copyTo(fos)
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
                zipFile.delete()
                runOnUiThread {
                    startRedoxService()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Error: Internet check karein aur dubara dabayein (${e.message})"
                    speak("Master, voice brain download nahi ho paya, internet check kijiye.")
                }
            }
        }
    }

    private fun startRedoxService() {
        val serviceIntent = Intent(this, FloatingLogoService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        statusText.text = "Status: Active! Boliye 'Wakeup Redox'"
        speak("Voice Engine taiyar hai Master! Mujhe bulane ke liye Wakeup Redox bolein.")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            greetMasterByTime()
        }
    }

    private fun greetMasterByTime() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good Morning Master! Aaj kya plan hai?"
            in 12..16 -> "Good Afternoon Master! Kaise hain aap?"
            in 17..20 -> "Good Evening Master! Bataiye kya seva karun?"
            else -> "Hello Master! Raat ho gayi hai, main aapki kya madad kar sakta hoon?"
        }
        speak(greeting)
    }

    private fun speak(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    override fun onDestroy() {
        tts.stop()
        tts.shutdown()
        super.onDestroy()
    }
}


