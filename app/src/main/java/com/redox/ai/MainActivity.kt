package com.redox.ai

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.util.*

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private lateinit var statusText: TextView

    // Gallery se apna pyara sa logo choose karne ke liye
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

        // Simple & Clean UI Code
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
        }

        val title = TextView(this).apply {
            text = "🤖 REDOX AI - Phase 1"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 30)
        }

        statusText = TextView(this).apply {
            text = "Status: Ready Master"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        }

        val btnSelectLogo = Button(this).apply {
            text = "1. Apna Custom Logo Chunein (Gallery)"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                pickLogoLauncher.launch(intent)
            }
        }

        val btnStartLogo = Button(this).apply {
            text = "2. Motile Logo Screen Par Layein (Wakeup)"
            setOnClickListener {
                checkOverlayAndStart()
            }
        }

        val btnStopLogo = Button(this).apply {
            text = "3. Logo Hatayein (Goodnight Redox)"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingLogoService::class.java))
                statusText.text = "Status: Sleeping... Goodnight Master"
                speak("Goodnight Master, main sone ja raha hoon.")
            }
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(btnSelectLogo)
        layout.addView(btnStartLogo)
        layout.addView(btnStopLogo)

        setContentView(layout)
    }

    private fun checkOverlayAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Please 'Display over other apps' permission ON karein", Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
        } else {
            val serviceIntent = Intent(this, FloatingLogoService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            statusText.text = "Status: Active! Logo screen par hai"
            speak("Yes Master! Main taiyar hoon.")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN") // Hindi + Hinglish Natural Accent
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
