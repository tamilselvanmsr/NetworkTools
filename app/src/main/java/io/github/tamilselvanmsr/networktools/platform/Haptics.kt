package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Lets people feel what they do. It speaks to the motor itself: Android's own way depends on a setting for touches that many phones have
 * turned off or very weak. Whoever does not want it turns it off on the page of any device.
 */
class Haptics(context: Context, private val store: Store) {
    private val motor: Vibrator? = (if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java))?.takeIf { it.hasVibrator() }
    private val wanted = MutableStateFlow(store.flag(ON, true))
    val isOn: StateFlow<Boolean> = wanted

    /** Whether the phone can vibrate at all. */
    val isThere: Boolean = motor != null

    /** Until when an event is being told, which a touch does not cut short. */
    @Volatile
    private var busyUntil = 0L

    @Volatile
    private var notchedAt = 0L

    fun turn(on: Boolean) {
        wanted.value = on
        store.setFlag(ON, on)
        if (on) play(Buzz.STRONG)
    }

    fun play(buzz: Buzz) {
        val motor = motor ?: return
        val now = SystemClock.elapsedRealtime()
        if (!wanted.value || !buzz.isEvent && now < busyUntil) return
        if (buzz == Buzz.NOTCH) {
            // A motor needs a moment to come to rest.
            if (now - notchedAt < REST) return
            notchedAt = now
        }
        if (buzz.isEvent) busyUntil = now + buzz.length
        runCatching {
            val effect = effectOf(buzz, motor)
            if (Build.VERSION.SDK_INT >= 33) motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)) else motor.vibrate(effect)
        }
    }

    /** The maker of the phone knows best how a click feels, so those come from Android where it has them. */
    private fun effectOf(buzz: Buzz, motor: Vibrator): VibrationEffect {
        val own = when (buzz) {
            Buzz.NOTCH -> VibrationEffect.EFFECT_TICK
            Buzz.KEY -> VibrationEffect.EFFECT_CLICK
            Buzz.STRONG -> VibrationEffect.EFFECT_HEAVY_CLICK
            else -> null
        }
        if (own != null && Build.VERSION.SDK_INT >= 30 && motor.areAllEffectsSupported(own) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES) return VibrationEffect.createPredefined(own)
        val steps = buzz.steps.toLongArray()
        return if (motor.hasAmplitudeControl()) VibrationEffect.createWaveform(steps, buzz.strengths.toIntArray(), -1) else VibrationEffect.createWaveform(steps, -1)
    }

    private companion object {
        const val ON = "vibrates"
        const val REST = 35L
    }
}
