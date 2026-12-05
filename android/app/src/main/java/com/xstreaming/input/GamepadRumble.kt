package com.xstreaming.input

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.CombinedVibration
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.InputDevice
import java.util.concurrent.Executors

/**
 * Controller / phone rumble: GamepadManager.vibrate() without the React Native
 * bridge. Same choices: a controller's own dual or quad (trigger) vibrators on
 * Android 12+, else its single vibrator, else the phone's.
 *
 * Motor values are 0..255 (xCloud/GFN rumble reports). [intensity] is the
 * user's 1 (very weak) .. 5 (very strong) setting, 3 being normal.
 *
 * The RN app keeps using GamepadManager.java until cutover; keep the two in step.
 */
class GamepadRumble(context: Context) {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    @Suppress("DEPRECATION")
    private val deviceVibrator: Vibrator? =
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    fun vibrate(
        durationMs: Int,
        lowFreqMotor: Int,
        highFreqMotor: Int,
        leftTrigger: Int = 0,
        rightTrigger: Int = 0,
        intensity: Int = 3,
    ) {
        val low = lowFreqMotor.toShort().toInt()
        val high = highFreqMotor.toShort().toInt()
        val lt = leftTrigger.toShort().toInt()
        val rt = rightTrigger.toShort().toInt()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            vibrateApi31(durationMs, low, high, lt, rt, intensity)
        } else {
            vibrateLegacy(durationMs, low, high, intensity)
        }
    }

    /** Stops every vibration this class may have started. */
    fun stop() = vibrate(STOP_DURATION_MS, 0, 0, 0, 0, 3)

    @SuppressLint("NewApi")
    private fun vibrateApi31(duration: Int, low: Int, high: Int, lt: Int, rt: Int, intensity: Int) {
        var hasRealGamepad = false
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            val isPad = dev.sources and InputDevice.SOURCE_JOYSTICK != 0 ||
                dev.sources and InputDevice.SOURCE_GAMEPAD != 0
            if (!isPad || !ControllerDevices.isGameController(dev)) continue
            hasRealGamepad = true

            val vm = dev.vibratorManager
            val ids = vm.vibratorIds
            val allAmplitude = ids.all { vm.getVibrator(it).hasAmplitudeControl() }
            val quad = ids.size == 4 && allAmplitude
            val dual = ids.size == 2 && allAmplitude
            val factor = when (intensity) {
                1 -> 0.2f
                2 -> 0.5f
                4 -> 2f
                5 -> 3f
                else -> 1f
            }

            if (quad || dual) {
                if (low == 0 && high == 0 && lt == 0 && rt == 0) {
                    vm.cancel()
                    continue
                }
                val amplitudes = if (quad) {
                    intArrayOf(clamp(high * factor), clamp(low * factor), clamp(lt * factor), clamp(rt * factor))
                } else {
                    intArrayOf(clamp(high * factor), clamp(low * factor))
                }
                // Vibrator order matches FF_RUMBLE on Xbox Series / PS3 / PS4 (USB+BT).
                val combo = CombinedVibration.startParallel()
                for (i in ids.indices) {
                    if (i < amplitudes.size && amplitudes[i] != 0) {
                        combo.addVibrator(ids[i], VibrationEffect.createOneShot(duration.toLong(), amplitudes[i]))
                    }
                }
                val attrs = VibrationAttributes.Builder()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    attrs.setUsage(VibrationAttributes.USAGE_MEDIA)
                }
                vm.vibrate(combo.combine(), attrs.build())
            } else if (dev.vibrator.hasVibrator()) {
                rumbleSingle(dev.vibrator, duration, low, high, intensity)
            } else {
                rumbleSingle(deviceVibrator, duration, low, high, intensity)
            }
        }
        if (!hasRealGamepad) {
            executor.execute {
                try {
                    rumbleSingle(deviceVibrator, duration, low, high, intensity)
                } catch (_: Exception) {
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateLegacy(duration: Int, low: Int, high: Int, intensity: Int) {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            val isPad = dev.sources and InputDevice.SOURCE_JOYSTICK != 0 ||
                dev.sources and InputDevice.SOURCE_GAMEPAD != 0
            if (!isPad) continue
            val vibrator = dev.vibrator.takeIf { it.hasVibrator() }
            if (vibrator != null) {
                // Android 11 controllers' own vibrators misbehave; use the phone's.
                rumbleSingle(
                    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R) deviceVibrator else vibrator,
                    duration, low, high, intensity,
                )
                break
            } else {
                executor.execute {
                    try {
                        rumbleSingle(deviceVibrator, duration, low, high, intensity)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error during vibration", e)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun rumbleSingle(vibrator: Vibrator?, duration: Int, low: Int, high: Int, intensity: Int) {
        vibrator ?: return
        val amplitude = singleAmplitude(low, high, intensity)
        if (amplitude == 0) {
            forceStop(vibrator)
            return
        }
        if (vibrator.hasAmplitudeControl()) {
            val effect = VibrationEffect.createOneShot(duration.toLong(), amplitude)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build())
            } else {
                vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            }
            return
        }
        // No amplitude control: a duration-based one-shot keeps rumble length predictable.
        val safe = maxOf(1, duration).toLong()
        val effect = VibrationEffect.createOneShot(safe, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect)
        } else {
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        }
    }

    private fun forceStop(vibrator: Vibrator) {
        try {
            vibrator.cancel()
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling vibrator", e)
        }
        val defaultVibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.cancel()
                vm?.defaultVibrator?.also { it.cancel() }
            } catch (e: Exception) {
                Log.e(TAG, "Error cancelling vibrator manager", e)
                null
            }
        } else {
            null
        }
        // Some devices keep a long media vibration alive after cancel(); a short
        // pulse replaces it, and is cancelled once the system has committed it.
        stopPulse(vibrator)
        defaultVibrator?.let { stopPulse(it) }
    }

    @Suppress("DEPRECATION")
    private fun stopPulse(vibrator: Vibrator) {
        try {
            vibrator.vibrate(VibrationEffect.createOneShot(STOP_PULSE_DURATION_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            Log.e(TAG, "Error during stop pulse", e)
        }
        handler.postDelayed({
            try {
                vibrator.cancel()
            } catch (e: Exception) {
                Log.e(TAG, "Error cancelling vibrator after stop pulse", e)
            }
        }, STOP_PULSE_CANCEL_DELAY_MS)
    }

    companion object {
        private const val TAG = "GamepadRumble"
        private const val STOP_DURATION_MS = 10
        private const val STOP_PULSE_DURATION_MS = 20L
        private const val STOP_PULSE_CANCEL_DELAY_MS = 40L

        private fun clamp(value: Float): Int = maxOf(1, minOf(255, value.toInt()))

        /** One-vibrator amplitude for the two motors, scaled by the intensity setting. */
        fun singleAmplitude(low: Int, high: Int, intensity: Int): Int = when (intensity) {
            1 -> minOf(255, (low * 0.5 + high * 0.4).toInt())
            2 -> minOf(255, (low * 0.9 + high * 0.8).toInt())
            4 -> minOf(255, (low * 1.5 + high * 2).toInt())
            5 -> minOf(255, (low * 2 + high * 2.5).toInt())
            else -> minOf(255, low + high)
        }
    }
}
