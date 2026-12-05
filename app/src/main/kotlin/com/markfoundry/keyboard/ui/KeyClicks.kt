package com.markfoundry.keyboard.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The key click: a short, dry tock in three pitches (letters, delete, everything else), made here from two decaying
 * tones and a hint of noise, so no recorded sound is bundled. Played on the system sound volume, so silent mode mutes it.
 */
object ClickSynth {
    const val LETTER = 0
    const val DELETE = 1
    const val MODIFIER = 2
    const val RATE = 44_100

    private class Voice(val hz: Double, val tauMs: Double, val bodyMs: Double)

    private val VOICES = arrayOf(
        Voice(hz = 2150.0, tauMs = 3.4, bodyMs = 26.0),
        Voice(hz = 1450.0, tauMs = 4.6, bodyMs = 32.0),
        Voice(hz = 1150.0, tauMs = 4.2, bodyMs = 30.0),
    )

    /** Mono 16 bit samples, peaking at about 60% of full scale. */
    fun pcm(kind: Int): ShortArray {
        val v = VOICES[kind]
        val n = (RATE * (v.bodyMs + 12.0) / 1000.0).toInt()
        val out = DoubleArray(n)
        var seed = 12345L + kind
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val ms = t * 1000.0
            val env = exp(-ms / v.tauMs)
            val tone = sin(2 * PI * v.hz * t) + 0.38 * sin(2 * PI * v.hz * 2.31 * t)
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            val noise = (seed.toDouble() / 0x7fffffffL) * 2 - 1
            // A 1.5 ms burst of noise gives the touch its snap; a 0.4 ms ramp in and a fade at the end avoid clicks of their own.
            val snap = noise * 0.45 * exp(-ms / 0.9)
            val ramp = minOf(1.0, ms / 0.4)
            val tail = minOf(1.0, (n - i) / (RATE * 0.004))
            out[i] = (tone * env + snap) * ramp * tail
        }
        val peak = out.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-9)
        return ShortArray(n) { (out[it] / peak * 0.6 * Short.MAX_VALUE).toInt().toShort() }
    }

    fun wav(samples: ShortArray): ByteArray {
        val data = samples.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        samples.forEach { b.putShort(it) }
        return b.array()
    }
}

/** The three click files on disk. The sounds never change between runs, so files that still match are reused. */
object ClickFiles {
    /** The files for [ClickSynth.LETTER], [ClickSynth.DELETE] and [ClickSynth.MODIFIER], or null when they cannot be written (full storage, no directory). Never throws. */
    fun ensure(dir: File): Array<File>? = try {
        if (!dir.isDirectory && !dir.mkdirs()) null
        else Array(3) { kind ->
            val bytes = ClickSynth.wav(ClickSynth.pcm(kind))
            val f = File(dir, "click$kind.wav")
            if (!(f.isFile && f.length() == bytes.size.toLong() && f.readBytes().contentEquals(bytes))) {
                // Written beside the real name and renamed, so a write cut short never leaves a broken sound behind.
                val tmp = File(dir, "click$kind.wav.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw IOException("cannot rename ${tmp.name}") }
            }
            f
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * Plays the clicks. The files are checked and the sounds loaded on a background thread, so a slow or full disk never
 * holds up opening the keyboard; until they are ready (or if they never load) presses are simply silent.
 */
class KeyClicks(context: Context) {
    private val app = context.applicationContext
    private val lock = Any()
    @Volatile private var pool: SoundPool? = null
    private var released = false // guarded by lock
    private val ids = IntArray(3)
    private val loaded = BooleanArray(3) // written and read on the main thread (SoundPool reports there)

    init {
        Thread({ build() }, "key-clicks").apply { isDaemon = true }.start()
    }

    private fun build() {
        try {
            // Even finding the cache directory may touch the disk, so it is looked up here too.
            val files = ClickFiles.ensure(File(app.cacheDir, "clicks")) ?: run { Log.w(TAG, "build: click files unavailable"); return }
            val p = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .build()
            synchronized(lock) {
                if (released) { p.release(); return }
                p.setOnLoadCompleteListener { _, id, status ->
                    if (status == 0) synchronized(lock) { ids.indexOf(id).let { if (it >= 0) loaded[it] = true } }
                }
                for (kind in 0..2) ids[kind] = p.load(files[kind].path, 1)
                pool = p
            }
        } catch (t: Throwable) {
            Log.w(TAG, "build: ${t.message}")
        }
    }

    fun play(kind: Int) {
        val p = pool ?: return
        try {
            if (loaded[kind]) p.play(ids[kind], 1f, 1f, 1, 0, 1f)
        } catch (e: Exception) {
            // A released or broken pool only means no click.
        }
    }

    /** Frees the sounds; safe to call more than once and before loading has finished. */
    fun release() {
        synchronized(lock) {
            released = true
            val p = pool
            pool = null
            try { p?.release() } catch (e: Exception) { /* nothing left to free */ }
        }
    }

    private companion object {
        const val TAG = "KB"
    }
}
