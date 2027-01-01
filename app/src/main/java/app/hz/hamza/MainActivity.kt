package app.hz.hamza

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var secrets: SecretStore
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var micButton: Button
    private lateinit var keyButton: Button
    private lateinit var accessibilityButton: Button
    private lateinit var batteryButton: Button
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        secrets = SecretStore(this)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#F1F8F4"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        root.addView(TextView(this).apply {
            text = "حمزه ستين"
            textSize = 28f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#123229"))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.developer_name)
            textSize = 13f
            setTextColor(Color.parseColor("#4E7468"))
            gravity = Gravity.CENTER
        })

        status = TextView(this).apply {
            text = getString(R.string.status_ready)
            textSize = 16f
            setTextColor(Color.parseColor("#168B5B"))
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(12))
        }
        root.addView(status)

        transcript = TextView(this).apply {
            text = "قل: «افتح واتساب وأرسل رسالة إلى أحمد أقول له أنني في الطريق»"
            textSize = 15f
            setTextColor(Color.parseColor("#26483E"))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.WHITE)
        }
        root.addView(transcript, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(18)
        })

        micButton = bigButton(getString(R.string.tap_to_speak), "#168B5B") { startListening() }
        root.addView(micButton, LinearLayout.LayoutParams(-1, dp(64)).apply {
            bottomMargin = dp(10)
        })

        keyButton = smallButton(getString(R.string.setup_key)) { showKeyDialog() }
        accessibilityButton = smallButton(getString(R.string.accessibility_permission)) { openAccessibilitySettings() }
        batteryButton = smallButton(getString(R.string.battery_permission)) { openBatterySettings() }
        root.addView(keyButton)
        root.addView(accessibilityButton)
        root.addView(batteryButton)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
        setupTts()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        status.text = when {
            secrets.geminiKey.isNullOrBlank() -> getString(R.string.status_key_needed)
            HamzaAccessibilityService.instance == null -> getString(R.string.status_access_needed)
            else -> getString(R.string.status_ready)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun bigButton(label: String, color: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor(color))
            setOnClickListener { action() }
        }

    private fun smallButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.parseColor("#168B5B"))
            setOnClickListener { action() }
        }

    private fun setupTts() {
        tts = TextToSpeech(this) { state ->
            if (state == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag("ar")
            }
        }
    }

    private fun startListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        val key = secrets.geminiKey
        if (key.isNullOrBlank()) {
            showKeyDialog()
            return
        }
        if (HamzaAccessibilityService.instance == null) {
            Toast.makeText(this, getString(R.string.status_access_needed), Toast.LENGTH_LONG).show()
            openAccessibilitySettings()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, getString(R.string.mic_error), Toast.LENGTH_LONG).show()
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    status.text = getString(R.string.status_listening)
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) {
                    status.text = getString(R.string.status_ready)
                    Toast.makeText(this@MainActivity, getString(R.string.mic_error), Toast.LENGTH_LONG).show()
                }
                override fun onResults(results: Bundle) {
                    val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotBlank()) process(text)
                }
                override fun onPartialResults(partialResults: Bundle) {
                    val text = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotBlank()) transcript.text = text
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }
        recognizer?.startListening(intent)
    }

    private fun process(text: String) {
        transcript.text = "أنت: $text"
        status.text = getString(R.string.status_thinking)
        val key = secrets.geminiKey ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val context = HamzaAccessibilityService.instance?.screenContext().orEmpty()
                    GeminiClient(key).decide(text, context)
                }
            }
            result.fold(
                onSuccess = { answer ->
                    status.text = getString(R.string.status_done)
                    transcript.text = "${transcript.text}\n\nHZ: ${answer.spoken}"
                    tts?.speak(answer.spoken, TextToSpeech.QUEUE_FLUSH, null, "hz-${System.currentTimeMillis()}")
                    scope.launch(Dispatchers.Default) {
                        answer.actions.forEach { action ->
                            HamzaAccessibilityService.instance?.execute(action)
                            kotlinx.coroutines.delay(700)
                        }
                    }
                },
                onFailure = { error ->
                    status.text = getString(R.string.status_ready)
                    val message = if (error is IllegalArgumentException && error.message?.startsWith("HTTP") == true)
                        getString(R.string.key_invalid) else getString(R.string.network_error)
                    transcript.text = "${transcript.text}\n\n$message"
                    tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "hz-error")
                },
            )
        }
    }

    private fun showKeyDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.key_hint)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.setup_key)
            .setView(input)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.open_key_page, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim()
                if (value.isEmpty()) {
                    input.error = getString(R.string.key_hint)
                    return@setOnClickListener
                }
                dialog.dismiss()
                status.text = getString(R.string.status_thinking)
                scope.launch {
                    val valid = withContext(Dispatchers.IO) {
                        runCatching { GeminiClient(value).test() }.getOrDefault(false)
                    }
                    if (valid) {
                        secrets.geminiKey = value
                        status.text = getString(R.string.status_ready)
                        Toast.makeText(this@MainActivity, R.string.key_saved, Toast.LENGTH_LONG).show()
                        refreshStatus()
                    } else {
                        status.text = getString(R.string.status_key_needed)
                        Toast.makeText(this@MainActivity, R.string.key_invalid, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
    }

    private fun openBatterySettings() {
        val pm = getSystemService(PowerManager::class.java)
        val intent = if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        } else {
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName"),
            )
        }
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
