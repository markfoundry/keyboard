package com.markfoundry.keyboard.ui

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings

/** The kinds of touch the keyboard answers with a buzz. */
enum class Tap { LETTER, DELETE, MODIFIER, LONG }

/** The haptic primitives the plans use. */
enum class Prim { TICK, LOW_TICK, CLICK }

/** One buzz: a primitive at a strength from 0 to 1. */
class Plan(val prim: Prim, val scale: Float)

/**
 * What each strength step buzzes. Plain numbers, so the table can be tested: a higher step is never weaker, and each kind
 * of touch has its own character (a sharp tick for letters, a deeper one for delete, a fuller click for modifier keys,
 * the fullest for a hold).
 */
object HapticLevels {
    val NAMES = listOf("Light", "Soft", "Medium", "Firm", "Strong")
    const val DEFAULT = 2

    private val LETTER = listOf(Plan(Prim.TICK, .45f), Plan(Prim.TICK, .85f), Plan(Prim.CLICK, .5f), Plan(Prim.CLICK, .75f), Plan(Prim.CLICK, 1f))
    private val DELETE = listOf(Plan(Prim.LOW_TICK, .5f), Plan(Prim.LOW_TICK, .8f), Plan(Prim.LOW_TICK, 1f), Plan(Prim.CLICK, .5f), Plan(Prim.CLICK, .7f))
    private val MODIFIER = listOf(Plan(Prim.CLICK, .45f), Plan(Prim.CLICK, .65f), Plan(Prim.CLICK, .8f), Plan(Prim.CLICK, .95f), Plan(Prim.CLICK, 1f))
    private val LONG = listOf(Plan(Prim.CLICK, .7f), Plan(Prim.CLICK, .85f), Plan(Prim.CLICK, 1f), Plan(Prim.CLICK, 1f), Plan(Prim.CLICK, 1f))

    fun plan(level: Int, tap: Tap): Plan {
        val l = level.coerceIn(0, NAMES.size - 1)
        return when (tap) { Tap.LETTER -> LETTER[l]; Tap.DELETE -> DELETE[l]; Tap.MODIFIER -> MODIFIER[l]; Tap.LONG -> LONG[l] }
    }

    /** For a motor that only does plain vibration: how long, and how hard (1 to 255). */
    fun durationMs(tap: Tap): Long = when (tap) { Tap.LETTER -> 9L; Tap.DELETE -> 7L; Tap.MODIFIER -> 12L; Tap.LONG -> 18L }
    fun amplitude(plan: Plan): Int = (plan.scale * 255f).toInt().coerceIn(1, 255)
}

/**
 * The keyboard's own buzz, in place of the system's one-size key tap: a crisp primitive at the strength the user chose
 * where the phone's motor can do it, a plain pulse where it only has amplitude control, and the stock effects after
 * that. Sent as touch vibration, so the phone's touch feedback setting still applies. [play] says whether it did
 * anything, so the caller can fall back to the view's own haptic.
 */
class KeyHaptics(private val context: Context) {
    private val vibrator: Vibrator? = context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
    private val effects = arrayOfNulls<VibrationEffect>(Tap.values().size)
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
    private var systemOn = true

    var level = HapticLevels.DEFAULT
        set(v) {
            val l = v.coerceIn(0, HapticLevels.NAMES.size - 1)
            if (l != field) effects.fill(null)
            field = l
            @Suppress("DEPRECATION") // the setting is deprecated in the SDK but still what the system's own touch feedback switch writes
            val on = Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
            systemOn = on
        }

    fun play(tap: Tap): Boolean {
        val v = vibrator ?: return false
        if (!systemOn) return true
        val e = effects[tap.ordinal] ?: build(v, tap)?.also { effects[tap.ordinal] = it } ?: return false
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else @Suppress("DEPRECATION") v.vibrate(e, audio)
        return true
    }

    private fun build(v: Vibrator, tap: Tap): VibrationEffect? {
        val plan = HapticLevels.plan(level, tap)
        val id = when (plan.prim) {
            Prim.TICK -> VibrationEffect.Composition.PRIMITIVE_TICK
            Prim.LOW_TICK -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
            Prim.CLICK -> VibrationEffect.Composition.PRIMITIVE_CLICK
        }
        if (v.areAllPrimitivesSupported(id)) return VibrationEffect.startComposition().addPrimitive(id, plan.scale).compose()
        if (v.hasAmplitudeControl()) return VibrationEffect.createOneShot(HapticLevels.durationMs(tap), HapticLevels.amplitude(plan))
        return try {
            VibrationEffect.createPredefined(when (tap) {
                Tap.LETTER, Tap.DELETE -> VibrationEffect.EFFECT_TICK
                Tap.MODIFIER -> VibrationEffect.EFFECT_CLICK
                Tap.LONG -> VibrationEffect.EFFECT_HEAVY_CLICK
            })
        } catch (e: Exception) {
            null
        }
    }
}
