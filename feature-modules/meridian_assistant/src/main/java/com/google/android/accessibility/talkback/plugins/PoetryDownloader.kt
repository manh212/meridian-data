package com.google.android.accessibility.talkback.plugins

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

/**
 * Tự động tải và giải nén kho thơ Việt Nam vào vùng lưu trữ nội bộ của ứng dụng.
 * Không có công tắc bật/tắt thủ công: tự khởi chạy ngầm ngay khi Trợ lý hoạt động.
 */
object PoetryDownloader {
  private const val DOWNLOAD_URL =
    "https://github.com/manh212/meridian-data/releases/download/poetry-v1/thovietnam_assistant_v1.zip"
  private const val DB_FILE_NAME = "thovietnam_assistant.db"
  private const val EXPECTED_DB_SHA256 =
    "a6735de6cd48186f99e9b393b2a043e86bf001b7553b95252c4a48b50535df53"
  private const val EXPECTED_VERSION_MARKER = "1:$EXPECTED_DB_SHA256"

  private val downloading = AtomicBoolean(false)
  @Volatile var progressPercent: Int = 0
    private set
  @Volatile var lastError: String? = null
    private set

  fun storageDir(context: Context): File {
    val base = context.noBackupFilesDir ?: context.filesDir
    return File(base, "meridian_poetry")
  }

  fun dbFile(context: Context): File = File(storageDir(context), DB_FILE_NAME)

  private fun markerFile(context: Context): File = File(storageDir(context), "version.txt")

  fun isReady(context: Context): Boolean {
    val db = dbFile(context)
    val marker = markerFile(context)
    if (!db.isFile || !marker.isFile) return false
    return runCatching { marker.readText().trim() == EXPECTED_VERSION_MARKER }.getOrDefault(false)
  }

  fun isDownloading(): Boolean = downloading.get()

  fun ensureStarted(context: Context) {
    val appCtx = context.applicationContext
    if (isReady(appCtx)) return
    if (!downloading.compareAndSet(false, true)) return

    Thread({
      try {
        lastError = null
        progressPercent = 0
        downloadAndInstall(appCtx)
      } catch (t: Throwable) {
        lastError = t.message ?: t.javaClass.simpleName
      } finally {
        downloading.set(false)
      }
    }, "MeridianPoetryDownload").apply {
      isDaemon = true
      start()
    }
  }

  private fun downloadAndInstall(context: Context) {
    val dir = storageDir(context)
    if (!dir.exists()) dir.mkdirs()

    val zipTmp = File(dir, "poetry_download.zip.tmp")
    val dbTmp = File(dir, "$DB_FILE_NAME.tmp")
    val dbFinal = dbFile(context)
    val marker = markerFile(context)

    try {
      var conn = (URL(DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 60_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "MeridianAssistant/1.0")
      }
      var redirects = 0
      while (conn.responseCode in 300..399 && redirects < 5) {
        val next = conn.getHeaderField("Location") ?: break
        conn.disconnect()
        conn = (URL(next).openConnection() as HttpURLConnection).apply {
          connectTimeout = 20_000
          readTimeout = 60_000
          instanceFollowRedirects = true
          setRequestProperty("User-Agent", "MeridianAssistant/1.0")
        }
        redirects++
      }
      if (conn.responseCode !in 200..299) {
        throw IllegalStateException("HTTP ${conn.responseCode}")
      }

      val totalBytes = conn.contentLengthLong
      var downloadedBytes = 0L
      conn.inputStream.use { input ->
        FileOutputStream(zipTmp).use { output ->
          val buf = ByteArray(64 * 1024)
          while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            output.write(buf, 0, read)
            downloadedBytes += read
            if (totalBytes > 0) {
              progressPercent = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 99)
            }
          }
        }
      }
      conn.disconnect()

      var extracted = false
      val digest = MessageDigest.getInstance("SHA-256")
      ZipInputStream(zipTmp.inputStream().buffered()).use { zis ->
        while (true) {
          val entry = zis.nextEntry ?: break
          if (entry.name == DB_FILE_NAME) {
            FileOutputStream(dbTmp).use { out ->
              val buf = ByteArray(64 * 1024)
              while (true) {
                val read = zis.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
                digest.update(buf, 0, read)
              }
            }
            extracted = true
            break
          }
        }
      }
      if (!extracted) {
        throw IllegalStateException("Missing $DB_FILE_NAME in archive")
      }

      val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
      if (sha256 != EXPECTED_DB_SHA256) {
        throw IllegalStateException("Checksum mismatch")
      }

      if (dbFinal.exists()) dbFinal.delete()
      if (!dbTmp.renameTo(dbFinal)) {
        dbTmp.copyTo(dbFinal, overwrite = true)
        dbTmp.delete()
      }
      marker.writeText(EXPECTED_VERSION_MARKER)
      progressPercent = 100
    } finally {
      if (zipTmp.exists()) zipTmp.delete()
      if (dbTmp.exists()) dbTmp.delete()
    }
  }
}
