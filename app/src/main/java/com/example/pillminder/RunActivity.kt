package com.example.pillminder

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * The full-screen reminder. The whole screen is the "button".
 *
 *  WAIT_TAKE  (blue)   "PILL N / Tap the screen when you take it"  -> tap starts the countdown
 *  COUNTDOWN  (green)  "Next: PILL N / 2:14:05"                    -> tap asks "Did you already take pill N?"
 *  ALARM      (flashing red) "Time for PILL N / Tap to stop"       -> tap silences
 *  DONE       (black)  "See you tomorrow"                          -> restarts after an hour
 */
class RunActivity : Activity() {

    companion object {
        @Volatile var isVisible = false
        private const val CONFIRM_TIMEOUT_MS = 15_000L

        private val BLUE = Color.rgb(13, 71, 161)
        private val GREEN = Color.rgb(27, 94, 32)
        private val RED = Color.rgb(183, 28, 28)
        private val YELLOW = Color.rgb(255, 235, 59)
    }

    private lateinit var store: Store
    private lateinit var beeper: Beeper
    private val handler = Handler(Looper.getMainLooper())
    private var askedToPin = false

    private lateinit var screen: LinearLayout
    private lateinit var titleText: TextView
    private lateinit var mainText: TextView
    private lateinit var hintText: TextView
    private lateinit var confirmPanel: LinearLayout
    private lateinit var confirmText: TextView
    private lateinit var backButton: TextView
    private var confirmShownAt = 0L

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        beeper = Beeper(this)
        if (!store.running) {
            startActivity(Intent(this, SettingsActivity::class.java))
            finish()
            return
        }
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        Alarms.dismissNotification(this)
        hideSystemBars()
        if (!askedToPin) {
            askedToPin = true
            startPinning()
        }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        isVisible = false
        handler.removeCallbacks(ticker)
        // The beeper keeps going if an alarm is ringing; the backup alarm covers countdowns.
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::beeper.isInitialized) beeper.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Back is disabled on the reminder screen")
    override fun onBackPressed() {
        // Do nothing: use the ⚙ corner to leave.
    }

    // ---------------- Layout ----------------

    private fun buildUi() {
        val root = FrameLayout(this)

        screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(56), dp(24), dp(48))
            setOnClickListener { onScreenTapped() }
        }
        titleText = bigText(this, 110, 2).apply { setTextColor(YELLOW) }
        mainText = bigText(this, 150, 3).apply { fontFeatureSettings = "tnum" }
        hintText = bigText(this, 44, 2)
        screen.addView(titleText, LinearLayout.LayoutParams(MATCH, 0, 3f))
        screen.addView(mainText, LinearLayout.LayoutParams(MATCH, 0, 4f))
        screen.addView(hintText, LinearLayout.LayoutParams(MATCH, 0, 2f))
        root.addView(screen, FrameLayout.LayoutParams(MATCH, MATCH))

        // "Did you already take pill N?" panel with huge YES / NO buttons
        confirmText = bigText(this, 90, 4)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val m = dp(10)
        buttons.addView(
            choiceButton("YES", Color.rgb(46, 125, 50)) { answerYes() },
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(m, m, m, m) }
        )
        buttons.addView(
            choiceButton("NO", RED) { hideConfirm() },
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(m, m, m, m) }
        )
        confirmPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(16), dp(56), dp(16), dp(32))
            visibility = View.GONE
            isClickable = true // taps that miss the buttons do nothing
        }
        confirmPanel.addView(confirmText, LinearLayout.LayoutParams(MATCH, 0, 3f))
        confirmPanel.addView(buttons, LinearLayout.LayoutParams(MATCH, 0, 2f))
        root.addView(confirmPanel, FrameLayout.LayoutParams(MATCH, MATCH))

        // Hidden undo: press and hold the faint back arrow in the top-left corner.
        backButton = TextView(this).apply {
            text = "←"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.argb(90, 255, 255, 255))
            setOnLongClickListener { askToGoBack(); true }
        }
        root.addView(backButton, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.START))

        // Hidden way out: press and hold the faint gear in the top-right corner.
        val exit = TextView(this).apply {
            text = "⚙"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.argb(90, 255, 255, 255))
            setOnLongClickListener { askToExit(); true }
        }
        root.addView(exit, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.END))

        setContentView(root)
    }

    private fun choiceButton(label: String, color: Int, onTap: () -> Unit): TextView =
        bigText(this, 120, 1).apply {
            text = label
            setBackgroundColor(color)
            isClickable = true
            setOnClickListener { onTap() }
        }

    // ---------------- Behaviour ----------------

    private fun onScreenTapped() {
        when (store.phase) {
            Phase.WAIT_TAKE -> tookPill(store.pill)
            Phase.COUNTDOWN -> showConfirm()
            Phase.ALARM -> silenceAlarm()
            Phase.DONE -> {}
        }
        render()
    }

    /** The person just took [pill]: start counting down to the next one, or finish the day. */
    private fun tookPill(pill: Int) {
        Alarms.cancel(this)
        if (pill >= store.pillCount) {
            finishDay()
            return
        }
        val endAt = System.currentTimeMillis() + store.minutesAfter(pill) * 60_000L
        store.setState(Phase.COUNTDOWN, pill + 1, endAt)
        Alarms.schedule(this, endAt)
    }

    private fun silenceAlarm() {
        beeper.stop()
        Alarms.dismissNotification(this)
        val pill = store.pill
        if (pill >= store.pillCount) finishDay() else store.setState(Phase.WAIT_TAKE, pill)
    }

    private fun finishDay() {
        Alarms.cancel(this)
        store.setState(Phase.DONE, 0, System.currentTimeMillis() + Store.RESET_MINUTES * 60_000L)
    }

    private fun showConfirm() {
        confirmText.text = "Did you already take PILL\u00A0${store.pill}?"
        confirmPanel.visibility = View.VISIBLE
        confirmShownAt = System.currentTimeMillis()
    }

    private fun hideConfirm() {
        confirmPanel.visibility = View.GONE
    }

    private fun answerYes() {
        hideConfirm()
        if (store.phase == Phase.COUNTDOWN) tookPill(store.pill)
        render()
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        when (store.phase) {
            Phase.COUNTDOWN -> if (now >= store.endAt) {
                hideConfirm()
                store.setState(Phase.ALARM, store.pill, recordHistory = false)
            }
            Phase.DONE -> if (now >= store.endAt) {
                store.clearHistory()
                store.setState(Phase.WAIT_TAKE, 1, recordHistory = false)
            }
            else -> {}
        }
        if (store.phase == Phase.ALARM) beeper.start() else beeper.stop()
        if (confirmPanel.visibility == View.VISIBLE && now - confirmShownAt > CONFIRM_TIMEOUT_MS) {
            hideConfirm() // nobody answered: treat as "No"
        }
        render()
    }

    private fun render() {
        val pill = store.pill
        val now = System.currentTimeMillis()
        backButton.visibility = if (store.canGoBack) View.VISIBLE else View.GONE
        when (store.phase) {
            Phase.WAIT_TAKE -> {
                mainText.maxLines = 3
                show(
                    BLUE, "PILL\u00A0$pill", "Tap the screen when you take it",
                    if (pill == 1) "First pill of the day" else ""
                )
            }
            Phase.COUNTDOWN -> {
                mainText.maxLines = 1
                show(
                    GREEN, "Next: PILL\u00A0$pill", formatLeft(store.endAt - now), "Tap if you already took it"
                )
            }
            Phase.ALARM -> {
                mainText.maxLines = 3
                val flash = (now / 700) % 2 == 0L
                show(if (flash) RED else Color.BLACK, "Time for PILL\u00A0$pill", "Tap to stop the alarm", "")
            }
            Phase.DONE -> {
                mainText.maxLines = 2
                show(Color.BLACK, "All done for today", "See you tomorrow", "")
            }
        }
    }

    private fun show(bg: Int, title: String, main: String, hint: String) {
        screen.setBackgroundColor(bg)
        if (titleText.text.toString() != title) titleText.text = title
        if (mainText.text.toString() != main) mainText.text = main
        if (hintText.text.toString() != hint) hintText.text = hint
    }

    private fun formatLeft(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    }

    // ---------------- Pinning / full screen / exit ----------------

    private fun startPinning() {
        val am = getSystemService(ActivityManager::class.java)
        if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
            try { startLockTask() } catch (e: Exception) { /* pinning not available */ }
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    private fun askToGoBack() {
        val prev = store.peekPreviousState() ?: return
        val now = System.currentTimeMillis()
        val message = when (prev.phase) {
            Phase.WAIT_TAKE -> "Return to waiting for PILL\u00A0${prev.pill}."
            Phase.COUNTDOWN -> if (prev.endAt > now) {
                "Return to the countdown for PILL\u00A0${prev.pill} (${formatLeft(prev.endAt - now)} left)."
            } else {
                "PILL\u00A0${prev.pill} is already due; the alarm will ring."
            }
            Phase.ALARM -> "Return to the alarm for PILL\u00A0${prev.pill}."
            Phase.DONE -> "Return to the \"All done for today\" screen."
        }
        AlertDialog.Builder(this)
            .setTitle("Go back to previous stage?")
            .setMessage(message)
            .setPositiveButton("Go back") { _, _ -> goBack() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun goBack() {
        hideConfirm()
        beeper.stop()
        Alarms.dismissNotification(this)
        Alarms.cancel(this)
        val prev = store.popPreviousState() ?: return
        if (prev.phase == Phase.COUNTDOWN && prev.endAt > System.currentTimeMillis()) {
            Alarms.schedule(this, prev.endAt)
        }
        tick()
    }

    private fun askToExit() {
        AlertDialog.Builder(this)
            .setTitle("Stop and go to settings?")
            .setMessage("This stops today's pill schedule.")
            .setPositiveButton("Stop") { _, _ -> exitToSettings() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exitToSettings() {
        beeper.stop()
        Alarms.cancel(this)
        store.stopRun()
        try { stopLockTask() } catch (e: Exception) { /* wasn't pinned */ }
        startActivity(Intent(this, SettingsActivity::class.java))
        finish()
    }
}
