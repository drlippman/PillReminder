# Pill Reminder (Android)

A simple full-screen pill timer for an old phone (made with a Pixel 3 on Android 12 in mind), designed for pills that need to be taken at non-necessarily-equal intervals starting when the first pill is taken.

## What it does

1. **Setup page** (opens from the app icon): choose how many pills per day and the
   time between each pair (hours + minutes). These are remembered. The Alarm sound settings let you select an alarm tone. You can adjust the time the alarm sounds, and how frequently to repeat it until dismissed. "Test alarm sound"
   plays the alarm. **START** goes to the reminder screen.
2. **Reminder screen** (full screen, pinned, always on). The whole screen is the button:
   - **Blue: "PILL 1 – Tap the screen when you take it."** A tap starts the timer for the next pill.
   - **Green: "Next: PILL 2" with a countdown.** A tap asks *"Did you already take PILL 2?"*
     with big YES / NO buttons. YES = start the timer for the following pill; NO = keep counting.
     (If nobody answers within 30 seconds, it's treated as NO.)
   - **Flashing red: "Time for PILL 2 – Tap to stop the alarm."** Plays the chosen alarm sound
     (defaults to the phone's default alarm sound; beep burst is also available in setup) for
     5 seconds, then repeats every 30 seconds at full alarm volume with no vibration until tapped.
     After the tap it goes back to blue ("PILL 2 – Tap the screen when you take it").
   - After the alarm for the **last** pill is silenced (or the last pill is confirmed early):
     **"See you tomorrow"** for 1 hour, then back to "PILL 1".
   - Along the way, you can press and hold the faint back arrow in the top-left corner to move back to the previous stage. 
3. To leave the reminder screen, **press and hold the faint ⚙ in the top-right corner** and confirm.
   This stops the day's schedule and returns to setup.

The schedule is saved continuously, so if the app is closed or the phone restarts it picks up where it left off. A backup alarm (Android's alarm-clock system) wakes the phone and brings the screen back if a countdown ends while the app isn't showing.

## Building and installing (about 20–30 minutes the first time)

1. Install **Android Studio** (free): https://developer.android.com/studio
2. Unzip this folder, then in Android Studio choose **File → Open** and pick the `PillReminder` folder.
   Let it finish "Gradle sync" (it downloads what it needs). If it offers to upgrade the Android Gradle
   Plugin, accepting is fine.
3. On the Pixel 3: **Settings → About phone → tap "Build number" 7 times** to unlock Developer options,
   then **Settings → System → Developer options → turn on USB debugging**.
4. Plug the phone into the computer, tap **Allow** on the phone's USB-debugging prompt.
5. In Android Studio, pick the Pixel 3 in the device menu at the top and press the green **Run ▶** button.
   The app installs and opens. It stays installed after you unplug.

(To make a file you can copy to the phone instead: **Build → Build App Bundle(s)/APK(s) → Build APK(s)**,
then copy `app/build/outputs/apk/debug/app-debug.apk` to the phone and tap it.)

## Set up the phone for this job

- **App pinning:** Settings → Security → Advanced → **App pinning → On** (turn off "Ask for unlock pattern
  before unpinning" if you don't want a lock screen). When you press START the phone asks to pin the app;
  tap **Got it / Pin**. To unpin by hand: swipe up and hold (gesture navigation) or hold Back + Overview.
- **Screen lock:** Settings → Security → Screen lock → **None** (or Swipe), so the reminder is never hidden
  behind a PIN.
- **Battery:** Settings → Apps → Pill Reminder → Battery → **Unrestricted**.
- **Alarms & reminders** permission (Settings → Apps → Pill Reminder): should already be on in Android 12.
- **Do Not Disturb:** if you use it, make sure Alarms are allowed.
- Leave it **plugged in** on a stand. Turn on **Adaptive Charging** (Settings → Battery) if offered, and keep
  an eye out for a swollen battery on an old phone that's charging all the time.

## Easy changes

| What | Where |
|---|---|
| Length of "See you tomorrow" | `Store.kt` → `RESET_MINUTES` |
| Default time between pills | `Store.kt` → `DEFAULT_MINUTES` |
| Alarm play duration, repeat time, beep burst settings | `Beeper.kt` → `PLAY_MS`, `REPEAT_MS`, `BEEPS`, `BEEP_MS` |
| Beep burst sound | `Beeper.kt` → `ToneGenerator.TONE_DTMF_D` (try `TONE_CDMA_HIGH_L` etc.) |
| Wording and colors on screen | `RunActivity.kt` → `render()` and the colors at the top |
| "Did you already take it?" timeout | `RunActivity.kt` → `CONFIRM_TIMEOUT_MS` |

Tip for testing: set the times to 0 h 1 m so you can walk through the whole day in a few minutes.
