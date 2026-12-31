package com.livesub.local

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * 本地模型文件管理器与高速断点/镜像下载器
 * 优先走国内加速镜像 hf-mirror.com，失败自动回退官方 huggingface.co
 */
class LocalModelManager(context: Context) {

    companion object {
        private const val TAG = "LocalModelManager"
        private val MIRRORS = listOf(
            "https://hf-mirror.com/",
            "https://huggingface.co/"
        )
    }

    private val rootDir = File(context.applicationContext.filesDir, "local_models").apply {
        if (!exists()) mkdirs()
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun getModelDir(spec: LocalModelSpec): File {
        return File(rootDir, spec.id)
    }

    fun isDownloaded(spec: LocalModelSpec): Boolean {
        val dir = getModelDir(spec)
        if (!dir.exists()) return false
        return spec.files.all { fileSpec ->
            val f = File(dir, fileSpec.fileName)
            f.exists() && f.length() > 1024L
        }
    }

    fun deleteModel(spec: LocalModelSpec) {
        getModelDir(spec).deleteRecursively()
    }

    suspend fun downloadModel(
        spec: LocalModelSpec,
        onProgress: (percent: Int, statusText: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val dir = getModelDir(spec)
        if (!dir.exists()) dir.mkdirs()

        try {
            val totalFiles = spec.files.size
            spec.files.forEachIndexed { index, fileSpec ->
                val targetFile = File(dir, fileSpec.fileName)
                if (targetFile.exists() && targetFile.length() > 1024L) {
                    return@forEachIndexed
                }
                val tmpFile = File(dir, "${fileSpec.fileName}.tmp")
                var lastError: Exception? = null
                var downloaded = false

                for (mirror in MIRRORS) {
                    val url = mirror + fileSpec.hfPath
                    try {
                        downloadSingleFile(url, tmpFile) { filePct, downloadedMb, totalMb ->
                            val overallPct = ((index * 100 + filePct) / totalFiles).coerceIn(0, 100)
                            val sizeInfo = if (totalMb > 0f) {
                                String.format("%.1f / %.1f MB", downloadedMb, totalMb)
                            } else {
                                String.format("%.1f MB", downloadedMb)
                            }
                            onProgress(overallPct, "下载中 (${index + 1}/$totalFiles) $sizeInfo")
                        }
                        if (tmpFile.exists() && tmpFile.length() > 0L) {
                            if (fileSpec.hfPath.endsWith(".gz")) {
                                onProgress(95, "解压模型 (${index + 1}/$totalFiles)...")
                                val unpackTmp = File(dir, "${fileSpec.fileName}.unpack")
                                try {
                                    GZIPInputStream(tmpFile.inputStream().buffered()).use { gzin ->
                                        unpackTmp.outputStream().buffered().use { out ->
                                            gzin.copyTo(out, 32 * 1024)
                                        }
                                    }
                                    tmpFile.delete()
                                    if (targetFile.exists()) targetFile.delete()
                                    unpackTmp.renameTo(targetFile)
                                } catch (gzErr: Exception) {
                                    unpackTmp.delete()
                                    throw gzErr
                                }
                            } else {
                                if (targetFile.exists()) targetFile.delete()
                                tmpFile.renameTo(targetFile)
                            }
                            downloaded = true
                            break
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "镜像 $mirror 下载 ${fileSpec.fileName} 失败: ${e.message}")
                        tmpFile.delete()
                        lastError = e
                    }
                }

                if (!downloaded) {
                    return@withContext Result.failure(lastError ?: IOException("下载 ${fileSpec.fileName} 失败"))
                }
            }
            onProgress(100, "下载完成")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "模型下载异常: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun downloadSingleFile(
        url: String,
        dest: File,
        onFileProgress: (percent: Int, downloadedMb: Float, totalMb: Float) -> Unit
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LiveSub-Android/3.0")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("空响应体")
            val totalBytes = body.contentLength()
            val totalMb = if (totalBytes > 0) totalBytes / (1024f * 1024f) else -1f

            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var readBytes: Int
                    var downloaded = 0L
                    var lastReportTime = 0L

                    while (input.read(buffer).also { readBytes = it } != -1) {
                        output.write(buffer, 0, readBytes)
                        downloaded += readBytes
                        val now = System.currentTimeMillis()
                        if (now - lastReportTime >= 150L) {
                            lastReportTime = now
                            val pct = if (totalBytes > 0) ((downloaded * 100) / totalBytes).toInt() else 0
                            onFileProgress(pct, downloaded / (1024f * 1024f), totalMb)
                        }
                    }
                    onFileProgress(100, downloaded / (1024f * 1024f), totalMb)
                }
            }
        }
    }
}
