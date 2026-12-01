package com.allenxr.cinderwatchxr.content

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal enum class SfxKind {
    BOW, CANNON, ZAP, SWORD, COIN, BUILD, HORN, BOSS_HORN, CRUMBLE, CLICK, DENY
}

/**
 * Lightweight native procedural AudioTrack synthesizer (22.05 kHz mono, zero asset files).
 * Generates continuous warm fire crackle + wind ambience plus tactical combat & UI SFX.
 */
internal class CinderwatchAudio {
    companion object {
        private const val SAMPLE_RATE = 22050
        private const val CHUNK_SAMPLES = 512
    }

    private data class Voice(
        val kind: SfxKind,
        val gain: Float,
        var age: Int = 0,
        val duration: Int,
        val pitch: Float,
        var phase: Float = 0f,
    )

    @Volatile
    var muted: Boolean = false

    @Volatile
    private var running = false

    private val queue = ConcurrentLinkedQueue<Voice>()
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ runAudioLoop() }, "CinderwatchAudio").apply {
            priority = Thread.NORM_PRIORITY + 1
            start()
        }
    }

    fun play(kind: SfxKind, gain: Float = 0.7f) {
        if (muted || !running) return
        if (queue.size > 16) return
        val durMs = when (kind) {
            SfxKind.BOW -> 110
            SfxKind.CANNON -> 360
            SfxKind.ZAP -> 180
            SfxKind.SWORD -> 120
            SfxKind.COIN -> 200
            SfxKind.BUILD -> 280
            SfxKind.HORN -> 650
            SfxKind.BOSS_HORN -> 920
            SfxKind.CRUMBLE -> 780
            SfxKind.CLICK -> 70
            SfxKind.DENY -> 140
        }
        val pitch = 0.93f + Random.nextFloat() * 0.14f
        queue.add(Voice(kind, gain.coerceIn(0.05f, 1.0f), 0, (SAMPLE_RATE * durMs) / 1000, pitch))
    }

    fun close() {
        running = false
        runCatching { thread?.join(300) }
        thread = null
        runCatching {
            track?.pause()
            track?.flush()
            track?.release()
        }
        track = null
    }

    private fun runAudioLoop() {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        val audioTrack = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.e(LOG_TAG, "AudioTrack init failed", e)
            running = false
            return
        }
        track = audioTrack

        try {
            audioTrack.play()
            val pcm = ShortArray(CHUNK_SAMPLES)
            val voices = ArrayList<Voice>(16)
            val rng = Random(42)
            var lpWind = 0f
            var lpFire = 0f
            var popEnv = 0f
            var sampleClock = 0L

            while (running) {
                while (voices.size < 14) {
                    val v = queue.poll() ?: break
                    voices.add(v)
                }

                for (i in 0 until CHUNK_SAMPLES) {
                    val tSec = sampleClock.toFloat() / SAMPLE_RATE
                    sampleClock++

                    if (muted) {
                        pcm[i] = 0
                        continue
                    }

                    // Gentle campfire & night wind bed
                    val white = rng.nextFloat() * 2f - 1f
                    lpWind += (white - lpWind) * 0.032f
                    lpFire += (white - lpFire) * 0.14f
                    if (rng.nextFloat() < 0.00055f) popEnv = 0.22f + rng.nextFloat() * 0.25f
                    popEnv *= 0.988f
                    val windSw = 0.65f + 0.35f * sin(tSec * 0.42f)
                    var mix = lpWind * 0.055f * windSw + lpFire * 0.028f + white * popEnv * 0.22f

                    var vi = voices.size - 1
                    while (vi >= 0) {
                        val v = voices[vi]
                        val u = v.age.toFloat() / v.duration.coerceAtLeast(1)
                        val env = exp(-u * 4.5f) * (if (v.age < 40) v.age / 40f else 1f)
                        val s = when (v.kind) {
                            SfxKind.BOW -> {
                                val freq = (420f - 220f * u) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.55f + white * 0.35f * (1f - u)) * env
                            }
                            SfxKind.CANNON -> {
                                val freq = (135f * exp(-u * 2.8f) + 34f) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.85f + lpFire * 0.9f) * exp(-u * 3.1f)
                            }
                            SfxKind.ZAP -> {
                                val freq = (1450f + sin(u * 48f) * 520f) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.45f + white * 0.45f) * env
                            }
                            SfxKind.SWORD -> {
                                val freq = (1180f - 320f * u) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.6f + sin(v.phase * 2.3f) * 0.3f) * env
                            }
                            SfxKind.COIN -> {
                                val freq = (if (u < 0.38f) 1175f else 1568f) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                sin(v.phase) * exp(-u * 4.2f) * 0.55f
                            }
                            SfxKind.BUILD -> {
                                val freq = (if (u < 0.45f) 262f else 392f) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.65f + lpFire * 0.35f * (1f - u)) * exp(-u * 3.2f)
                            }
                            SfxKind.HORN, SfxKind.BOSS_HORN -> {
                                val base = if (v.kind == SfxKind.BOSS_HORN) 98f else 146.8f
                                v.phase += (2f * PI.toFloat() * base * v.pitch) / SAMPLE_RATE
                                val hEnv = sin((u * PI).toFloat()).coerceAtLeast(0f)
                                (sin(v.phase) * 0.5f + sin(v.phase * 1.5f) * 0.35f + sin(v.phase * 2f) * 0.2f) * hEnv * 0.65f
                            }
                            SfxKind.CRUMBLE -> {
                                val freq = (72f - 28f * u) * v.pitch
                                v.phase += (2f * PI.toFloat() * freq) / SAMPLE_RATE
                                (sin(v.phase) * 0.55f + lpWind * 1.4f) * sin((u * PI).toFloat()).coerceAtLeast(0f)
                            }
                            SfxKind.CLICK -> {
                                v.phase += (2f * PI.toFloat() * 780f * v.pitch) / SAMPLE_RATE
                                sin(v.phase) * exp(-u * 7f) * 0.45f
                            }
                            SfxKind.DENY -> {
                                v.phase += (2f * PI.toFloat() * 195f * v.pitch) / SAMPLE_RATE
                                sin(v.phase) * exp(-u * 5f) * 0.5f
                            }
                        }
                        mix += s * v.gain * 0.42f
                        v.age++
                        if (v.age >= v.duration) {
                            voices.removeAt(vi)
                        }
                        vi--
                    }

                    // Soft clip to prevent any harsh distortion
                    val clipped = (mix / (1f + kotlin.math.abs(mix) * 0.45f)).coerceIn(-0.98f, 0.98f)
                    pcm[i] = (clipped * 32767f).toInt().toShort()
                }
                audioTrack.write(pcm, 0, CHUNK_SAMPLES)
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Audio loop stopped: ${e.message}")
        }
    }
}
