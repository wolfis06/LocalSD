package com.localsd.app

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

object ModelConfig {
    // SD-Turbo (SD 2.1 tabanli, 1-4 adimda calisir), f16 + q8_0 karisik GGUF, yaklasik 2 GB.
    const val URL =
        "https://huggingface.co/Green-Sky/SD-Turbo-GGUF/resolve/main/sd_turbo-f16-q8_0.gguf"
    const val FILE_NAME = "sd_turbo-f16-q8_0.gguf"
    const val APPROX_BYTES = 2_100_000_000L
}

sealed class DownloadResult {
    object Done : DownloadResult()
    object Cancelled : DownloadResult()
    data class Failed(val message: String) : DownloadResult()
}

/** Kesilirse kaldigi yerden devam eden basit indirici. */
class ModelDownloader(private val dir: File) {

    val modelFile: File get() = File(dir, ModelConfig.FILE_NAME)
    private val partFile: File get() = File(dir, ModelConfig.FILE_NAME + ".part")

    fun isReady(): Boolean = modelFile.exists() && modelFile.length() > 0

    fun partialBytes(): Long = if (partFile.exists()) partFile.length() else 0L

    fun deleteAll() {
        modelFile.delete()
        partFile.delete()
    }

    fun download(
        onProgress: (done: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean
    ): DownloadResult {
        dir.mkdirs()
        if (isReady()) return DownloadResult.Done

        val needed = ModelConfig.APPROX_BYTES - partialBytes()
        if (dir.usableSpace < needed + 100_000_000L) {
            return DownloadResult.Failed("Yeterli bos depolama alani yok.")
        }

        var lastError = ""
        repeat(6) { attempt ->
            if (isCancelled()) return DownloadResult.Cancelled
            try {
                return attemptDownload(onProgress, isCancelled)
            } catch (e: IOException) {
                lastError = e.message ?: e.javaClass.simpleName
                // Ag kopmasi: kisa beklemeden sonra kaldigi yerden dene.
                var waited = 0
                while (waited < 3000 * (attempt + 1)) {
                    if (isCancelled()) return DownloadResult.Cancelled
                    Thread.sleep(250)
                    waited += 250
                }
            }
        }
        return DownloadResult.Failed("Indirme basarisiz: $lastError")
    }

    @Throws(IOException::class)
    private fun attemptDownload(
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean
    ): DownloadResult {
        var existing = partialBytes()
        val conn = URL(ModelConfig.URL).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "LocalSD/0.1")
            if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")

            val code = conn.responseCode
            when {
                code == 416 -> {
                    // Kismi dosya gecersiz; bastan basla.
                    partFile.delete()
                    throw IOException("Sunucu devam etmeyi reddetti, bastan baslanacak")
                }
                code == 200 -> {
                    // Sunucu Range'i yok saydi; bastan yaz.
                    existing = 0
                }
                code == 206 -> { /* devam */ }
                else -> {
                    if (code in 400..499) {
                        // Tekrar denemek anlamsiz (ornegin 401/403/404).
                        return DownloadResult.Failed("Sunucu hatasi: HTTP $code")
                    }
                    throw IOException("HTTP $code")
                }
            }

            val total: Long = if (code == 206) {
                val cr = conn.getHeaderField("Content-Range") // bytes a-b/total
                cr?.substringAfter('/')?.trim()?.toLongOrNull()
                    ?: (existing + conn.contentLengthLong)
            } else {
                conn.contentLengthLong
            }

            RandomAccessFile(partFile, "rw").use { raf ->
                if (existing == 0L) raf.setLength(0)
                raf.seek(existing)
                var written = existing
                val buf = ByteArray(256 * 1024)
                var lastReport = 0L
                conn.inputStream.use { input ->
                    while (true) {
                        if (isCancelled()) return DownloadResult.Cancelled
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        written += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 300) {
                            lastReport = now
                            onProgress(written, total)
                        }
                    }
                }
                onProgress(written, total)
                if (total > 0 && written != total) {
                    throw IOException("Eksik indirildi ($written / $total)")
                }
            }

            if (modelFile.exists()) modelFile.delete()
            if (!partFile.renameTo(modelFile)) {
                return DownloadResult.Failed("Dosya yeniden adlandirilamadi.")
            }
            return DownloadResult.Done
        } finally {
            conn.disconnect()
        }
    }
}
