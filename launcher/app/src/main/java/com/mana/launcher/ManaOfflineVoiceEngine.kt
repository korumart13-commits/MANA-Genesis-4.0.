package com.mana.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bundled offline Russian female neural voice for MANA.
 *
 * Piper generation and playback are serialized on one worker. Output is converted to PCM16
 * because it is the most widely supported AudioTrack format across Android OEM devices.
 */
class ManaOfflineVoiceEngine(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "MANA-Offline-Voice").apply { isDaemon = true } }
    private val closed = AtomicBoolean(false)
    @Volatile private var tts: OfflineTts? = null

    fun initialize(callback: (Result<Unit>) -> Unit) {
        val delivered = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (delivered.compareAndSet(false, true)) runCatching { callback(result) }
        }
        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA voice engine is closed")))
            return
        }
        try {
            executor.execute {
                try {
                    val config = OfflineTtsConfig(
                        model = OfflineTtsModelConfig(
                            vits = OfflineTtsVitsModelConfig(
                                model = "mana_voice/ru_RU-irina-medium.onnx",
                                tokens = "mana_voice/tokens.txt",
                                dataDir = "mana_voice/espeak-ng-data"
                            ),
                            numThreads = 2,
                            debug = false,
                            provider = "cpu"
                        ),
                        maxNumSentences = 1
                    )
                    val candidate = OfflineTts(assetManager = app.assets, config = config)
                    if (closed.get()) {
                        runCatching { candidate.release() }
                        error("MANA voice engine was closed during initialization")
                    }
                    tts = candidate
                    complete(Result.success(Unit))
                } catch (error: Throwable) {
                    complete(Result.failure(error))
                }
            }
        } catch (error: RejectedExecutionException) {
            complete(Result.failure(IllegalStateException("MANA voice worker is not available", error)))
        }
    }

    fun speak(
        text: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (Throwable) -> Unit = {}
    ) {
        val clean = text.trim().take(2_000)
        if (clean.isEmpty()) return
        if (closed.get()) {
            runCatching { onError(IllegalStateException("MANA voice engine is closed")) }
            return
        }

        try {
            executor.execute {
                var track: AudioTrack? = null
                val finished = AtomicBoolean(false)
                fun notifyFinished() {
                    if (finished.compareAndSet(false, true)) runCatching { onFinished() }
                }

                try {
                    check(!closed.get()) { "MANA voice engine is closed" }
                    val engine = tts ?: error("Офлайн-голос Маны ещё загружается")
                    val audio = engine.generate(clean, sid = 0, speed = 0.94f)
                    if (closed.get()) return@execute
                    val samples = audio.samples
                    require(samples.isNotEmpty()) { "Офлайн-голос не вернул аудиоданные" }
                    require(audio.sampleRate > 0) { "Офлайн-голос вернул неверную частоту дискретизации" }

                    // AudioTrack PCM_FLOAT output is not consistently supported by OEM audio HALs.
                    // Converting Piper's float waveform to PCM16 avoids an unsupported-format crash.
                    val pcm = ShortArray(samples.size) { index ->
                        (samples[index].coerceIn(-1.0f, 1.0f) * Short.MAX_VALUE).toInt().toShort()
                    }
                    val minimumBuffer = AudioTrack.getMinBufferSize(
                        audio.sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    check(minimumBuffer > 0) { "Android AudioTrack rejected the voice sample rate: $minimumBuffer" }
                    val bufferBytes = maxOf(minimumBuffer, 16_384)

                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(audio.sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(bufferBytes)
                        .build()
                    check(track?.state == AudioTrack.STATE_INITIALIZED) {
                        "Android could not initialize audio output for MANA voice"
                    }

                    runCatching { onStarted() }
                    track?.play()
                    var offset = 0
                    while (offset < pcm.size && !closed.get()) {
                        val count = minOf(8_192, pcm.size - offset)
                        val written = checkNotNull(track).write(
                            pcm,
                            offset,
                            count,
                            AudioTrack.WRITE_BLOCKING
                        )
                        check(written > 0) { "AudioTrack PCM16 write failed: $written" }
                        offset += written
                    }
                    while (!closed.get() && checkNotNull(track).playbackHeadPosition.toLong() < pcm.size.toLong()) {
                        Thread.sleep(25L)
                    }
                } catch (error: Throwable) {
                    if (!closed.get()) runCatching { onError(error) }
                } finally {
                    track?.let { active ->
                        runCatching { active.pause() }
                        runCatching { active.flush() }
                        runCatching { active.release() }
                    }
                    notifyFinished()
                }
            }
        } catch (error: RejectedExecutionException) {
            runCatching { onError(IllegalStateException("MANA voice worker is not available", error)) }
            runCatching { onFinished() }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            executor.execute {
                runCatching { tts?.release() }
                tts = null
            }
            executor.shutdown()
        } catch (_: RejectedExecutionException) {
            runCatching { tts?.release() }
            tts = null
        }
    }
}
