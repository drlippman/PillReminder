package com.example.pillminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Setup screen: number of pills, time between each, test sound, and START. */
class SettingsActivity : Activity() {

    private lateinit var store: Store
    private lateinit var countText: TextView
    private lateinit var rows: LinearLayout
    private lateinit var soundText: TextView
    private lateinit var playField: EditText
    private lateinit var repeatField: EditText
    private lateinit var warning: TextView
    private val hourFields = mutableListOf<EditText>()
    private val minuteFields = mutableListOf<EditText>()
    private var count = 5
    private var testBeeper: Beeper? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (store.running) {
            // Already running (e.g. reopened from the app icon): go straight to the reminder.
            startActivity(Intent(this, RunActivity::class.java))
            finish()
            return
        }
        count = store.pillCount
        buildUi()
        setIntervalRows(store.intervals)
        updateSoundLabel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::warning.isInitialized && !Alarms.canExact(this)) {
            warning.text = "Note: \"Alarms & reminders\" permission is off for this app. " +
                    "Turn it on in Android Settings > Apps > Pill Reminder for the most reliable alarms."
        }
    }

    override fun onPause() {
        super.onPause()
        if (::rows.isInitialized) save()
        stopTest()
    }

    private fun buildUi() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        col.addView(label("Pill Reminder", 30f, bold = true))

        col.addView(label("Number of pills per day", 20f).apply { setPadding(0, dp(20), 0, dp(4)) })
        val countRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countRow.addView(button("−", 26f) { changeCount(-1) }, LinearLayout.LayoutParams(dp(72), dp(64)))
        countText = label("$count", 32f, bold = true).apply { gravity = Gravity.CENTER }
        countRow.addView(countText, LinearLayout.LayoutParams(dp(80), WRAP))
        countRow.addView(button("+", 26f) { changeCount(+1) }, LinearLayout.LayoutParams(dp(72), dp(64)))
        col.addView(countRow)

        col.addView(label("Time between pills (hours and minutes)", 20f).apply { setPadding(0, dp(24), 0, dp(4)) })
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(rows)

        col.addView(
            button("START", 28f) { start() },
            LinearLayout.LayoutParams(MATCH, dp(88)).apply { topMargin = dp(12) }
        )
        col.addView(label(
            "After you press START, the screen stays on in full-screen mode. " +
                    "To come back to this page, press and hold the faint ⚙ in the top-right corner.",
            15f
        ).apply { setPadding(0, dp(16), 0, 0) })

        col.addView(label("Alarm sound", 20f).apply { setPadding(0, dp(24), 0, dp(4)) })
        soundText = label("", 17f)
        col.addView(soundText)
        val soundButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        soundButtons.addView(
            button("Choose phone alarm", 16f) { pickAlarmSound() },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) }
        )
        soundButtons.addView(
            button("Use beep burst", 16f) { selectBeepBurst() },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) }
        )
        col.addView(soundButtons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        col.addView(label("Alarm timing (seconds)", 20f).apply { setPadding(0, dp(20), 0, dp(4)) })
        playField = numberField((store.playMs / 1000L).toInt(), maxLength = 4)
        val playRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playRow.addView(label("Play duration", 18f), LinearLayout.LayoutParams(0, WRAP, 1f))
        playRow.addView(playField, LinearLayout.LayoutParams(dp(88), WRAP))
        playRow.addView(label(" s", 18f))
        col.addView(playRow)

        repeatField = numberField((store.repeatMs / 1000L).toInt(), maxLength = 4)
        val repeatRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        repeatRow.addView(label("Repeat every", 18f), LinearLayout.LayoutParams(0, WRAP, 1f))
        repeatRow.addView(repeatField, LinearLayout.LayoutParams(dp(88), WRAP))
        repeatRow.addView(label(" s", 18f))
        col.addView(repeatRow)

        warning = label("", 16f).apply {
            setTextColor(Color.rgb(198, 40, 40))
            setPadding(0, dp(12), 0, 0)
        }
        col.addView(warning)

        col.addView(
            button("Test alarm sound", 18f) { testSound() },
            LinearLayout.LayoutParams(MATCH, dp(64)).apply { topMargin = dp(20) }
        )

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun changeCount(delta: Int) {
        val current = readIntervals()
        count = (count + delta).coerceIn(1, 12)
        countText.text = "$count"
        setIntervalRows(current)
    }

    private fun setIntervalRows(values: List<Int>) {
        rows.removeAllViews()
        hourFields.clear()
        minuteFields.clear()
        if (count == 1) {
            rows.addView(label("(Only one pill, so there are no timers.)", 16f))
            return
        }
        for (i in 1 until count) {
            val mins = values.getOrNull(i - 1) ?: Store.DEFAULT_MINUTES
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(label("Pill $i → ${i + 1}", 18f), LinearLayout.LayoutParams(0, WRAP, 1f))
            val h = numberField(mins / 60)
            val m = numberField(mins % 60)
            row.addView(h, LinearLayout.LayoutParams(dp(72), WRAP))
            row.addView(label(" h   ", 18f))
            row.addView(m, LinearLayout.LayoutParams(dp(72), WRAP))
            row.addView(label(" m", 18f))
            rows.addView(row)
            hourFields += h
            minuteFields += m
        }
    }

    private fun readIntervals(): List<Int> = hourFields.indices.map { i ->
        val h = hourFields[i].text.toString().toIntOrNull() ?: 0
        val m = minuteFields[i].text.toString().toIntOrNull() ?: 0
        h * 60 + m
    }

    private fun readPlaySeconds(): Int = playField.text.toString().toIntOrNull() ?: 0

    private fun readRepeatSeconds(): Int = repeatField.text.toString().toIntOrNull() ?: 0

    private fun save() {
        store.pillCount = count
        store.intervals = readIntervals()
        val playS = readPlaySeconds()
        val repeatS = readRepeatSeconds()
        if (playS >= 1) store.playMs = playS * 1000L
        if (repeatS >= 1) store.repeatMs = repeatS * 1000L
    }

    private fun validateAlarmTiming(): Boolean {
        val playS = readPlaySeconds()
        val repeatS = readRepeatSeconds()
        if (playS < 1 || repeatS < 1) {
            warning.text = "Alarm play duration and repeat time must be at least 1 second."
            return false
        }
        if (repeatS < playS) {
            warning.text = "Alarm repeat time must be at least as long as play duration."
            return false
        }
        return true
    }

    private fun start() {
        if (readIntervals().any { it < 1 }) {
            warning.text = "Each time between pills must be at least 1 minute."
            return
        }
        if (!validateAlarmTiming()) return
        save()
        stopTest()
        store.clearHistory()
        store.setState(Phase.WAIT_TAKE, 1, recordHistory = false)
        startActivity(Intent(this, RunActivity::class.java))
        finish()
    }

    @Deprecated("Framework Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_ALARM && resultCode == RESULT_OK) {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            store.alarmSound = uri?.toString()
            updateSoundLabel()
        }
    }

    private fun pickAlarmSound() {
        val current = when (val saved = store.alarmSound) {
            Store.SOUND_BEEP -> null
            null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            else -> Uri.parse(saved)
        }
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose alarm sound")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            )
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_ALARM)
        } catch (e: Exception) {
            warning.text = "No alarm sound picker is available on this device."
        }
    }

    private fun selectBeepBurst() {
        store.alarmSound = Store.SOUND_BEEP
        updateSoundLabel()
    }

    private fun updateSoundLabel() {
        val saved = store.alarmSound
        soundText.text = when (saved) {
            Store.SOUND_BEEP -> "Selected: Beep burst"
            null -> {
                val title = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?.let { ringtoneTitle(it) }
                if (title != null) "Selected: Default ($title)"
                else "Selected: Beep burst (no default alarm)"
            }
            else -> {
                val title = ringtoneTitle(Uri.parse(saved)) ?: "Unknown sound"
                "Selected: $title"
            }
        }
    }

    private fun ringtoneTitle(uri: Uri): String? = try {
        RingtoneManager.getRingtone(this, uri)?.getTitle(this)
    } catch (e: Exception) {
        null
    }

    private fun testSound() {
        stopTest()
        if (!validateAlarmTiming()) return
        warning.text = if (!Alarms.canExact(this)) {
            "Note: \"Alarms & reminders\" permission is off for this app. " +
                    "Turn it on in Android Settings > Apps > Pill Reminder for the most reliable alarms."
        } else {
            ""
        }
        val playMs = readPlaySeconds() * 1000L
        val repeatMs = readRepeatSeconds() * 1000L
        store.playMs = playMs
        store.repeatMs = repeatMs
        testBeeper = Beeper(this).also { it.start() }
        handler.postDelayed({ stopTest() }, playMs + 500L)
    }

    private fun stopTest() {
        handler.removeCallbacksAndMessages(null)
        testBeeper?.stop()
        testBeeper = null
    }

    companion object {
        private const val REQ_PICK_ALARM = 100
    }

    // ---- small view helpers ----

    private fun label(text: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = sp
        setTextColor(Color.rgb(33, 33, 33))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(text: String, sp: Float, onTap: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = sp
        isAllCaps = false
        setOnClickListener { onTap() }
    }

    private fun numberField(value: Int, maxLength: Int = 3) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(maxLength))
        setText(value.toString())
        textSize = 20f
        gravity = Gravity.CENTER
        setSelectAllOnFocus(true)
    }
}
