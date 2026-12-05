package com.mana.launcher

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Explicit opt-in starter-model download. The user taps the UI action before any network
 * transfer begins. Only the pinned official Hugging Face model repository is accepted.
 *
 * The locally recorded SHA-256 detects later corruption; it is not represented as a
 * publisher signature. TLS authenticates the download endpoint.
 */
internal class ManaStarterModelDownloader(
    private val modelDirectory: File
) {
    data class ResultModel(val file: File, val sha256: String, val bytes: Long)

    fun download(
        onProgress: (Long, Long) -> Unit,
        callback: (Result<ResultModel>) -> Unit
    ) {
        val delivered = AtomicBoolean(false)
        fun complete(result: Result<ResultModel>) {
            if (delivered.compareAndSet(false, true)) runCatching { callback(result) }
        }

        Thread({
            var connection: HttpURLConnection? = null
            val temporary = File(modelDirectory, MODEL_FILE + ".part")
            try {
                modelDirectory.mkdirs()
                require(modelDirectory.isDirectory && modelDirectory.canWrite()) {
                    "Не удалось подготовить папку локальных моделей."
                }
                require(modelDirectory.usableSpace >= MIN_MODEL_BYTES + RESERVED_BYTES) {
                    "Для загрузки нужно не менее 1,6 ГБ свободного места."
                }

                val response = openPinnedDownload()
                connection = response
                val code = response.responseCode
                require(code == HttpURLConnection.HTTP_OK) {
                    "Сервер модели вернул HTTP $code."
                }
                val expectedLength = response.contentLengthLong
                require(expectedLength in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                    "Размер модели не соответствует ожидаемому диапазону: $expectedLength байт."
                }
                require(modelDirectory.usableSpace >= expectedLength + RESERVED_BYTES) {
                    "Недостаточно места. Нужно примерно ${formatBytes(expectedLength + RESERVED_BYTES)}."
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                DigestInputStream(BufferedInputStream(response.inputStream), digest).use { input ->
                    FileOutputStream(temporary).use { raw ->
                        BufferedOutputStream(raw).use { output ->
                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                require(copied <= expectedLength && copied <= MAX_MODEL_BYTES) {
                                    "Загрузка превысила ожидаемый размер."
                                }
                                output.write(buffer, 0, count)
                                onProgress(copied, expectedLength)
                            }
                            output.flush()
                            raw.fd.sync()
                        }
                    }
                }
                require(copied == expectedLength) {
                    "Загрузка оборвалась: получено $copied из $expectedLength байт."
                }
                require(temporary.length() >= MIN_MODEL_BYTES) { "Файл модели слишком мал." }
                temporary.inputStream().use { input ->
                    val magic = ByteArray(4)
                    require(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                        "Файл не прошёл проверку формата GGUF."
                    }
                }

                val sha256 = digest.digest().joinToString("") {
                    (it.toInt() and 0xff).toString(16).padStart(2, '0')
                }
                val target = File(modelDirectory, MODEL_FILE)
                moveAtomically(temporary, target)
                writeAtomically(File(modelDirectory, "selected-model.sha256"), "$sha256  $MODEL_FILE\n")
                writeAtomically(File(modelDirectory, "selected-model.active"), "$MODEL_FILE\n")
                complete(Result.success(ResultModel(target, sha256, copied)))
            } catch (error: Exception) {
                temporary.delete()
                complete(Result.failure(error))
            } finally {
                connection?.disconnect()
            }
        }, "MANA-Starter-Model-Download").apply {
            isDaemon = true
            start()
        }
    }

    private fun openPinnedDownload(): HttpURLConnection {
        var current = URL(DOWNLOAD_URL)
        repeat(MAX_REDIRECTS + 1) { redirect ->
            require(current.protocol == "https" && isAllowedHost(current.host)) {
                "Сервер перенаправил загрузку на недоверенный адрес."
            }
            val connection = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "MANA-Android/4")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                require(!location.isNullOrBlank() && redirect < MAX_REDIRECTS) {
                    "Слишком много перенаправлений при загрузке модели."
                }
                current = URL(current, location)
            } else {
                return connection
            }
        }
        error("Не удалось открыть источник модели.")
    }

    private fun isAllowedHost(host: String): Boolean =
        host.equals("huggingface.co", ignoreCase = true) ||
            host.endsWith(".huggingface.co", ignoreCase = true) ||
            host.endsWith(".xethub.hf.co", ignoreCase = true)

    private fun moveAtomically(source: File, target: File) {
        try {
            java.nio.file.Files.move(
                source.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(
                source.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun writeAtomically(target: File, value: String) {
        val temporary = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(value.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        moveAtomically(temporary, target)
    }

    private fun formatBytes(bytes: Long): String =
        String.format(java.util.Locale.ROOT, "%.2f ГБ", bytes / 1024.0 / 1024.0 / 1024.0)

    private companion object {
        const val MODEL_FILE = "selected-model.gguf"
        const val DOWNLOAD_URL =
            "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
        const val MIN_MODEL_BYTES = 900L * 1024L * 1024L
        const val MAX_MODEL_BYTES = 1_300L * 1024L * 1024L
        const val RESERVED_BYTES = 512L * 1024L * 1024L
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 45_000
        const val MAX_REDIRECTS = 5
    }
}
