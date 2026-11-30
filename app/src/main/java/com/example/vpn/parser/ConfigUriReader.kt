package com.example.vpn.parser

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

object ConfigUriReader {

  const val MAX_CONFIG_FILE_BYTES = 1_048_576 // 1 MB safety cap

  fun readTextFromUri(context: Context, uri: Uri): Result<String> =
    runCatching {
      if (uri.scheme.equals("paolock", ignoreCase = true)) {
        return@runCatching uri.toString().trim()
      }

      val bytes =
        context.contentResolver.openInputStream(uri)?.use { stream ->
          readBoundedBytes(stream, MAX_CONFIG_FILE_BYTES)
        }
          ?: run {
            if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
              val file = File(uri.path!!)
              require(file.exists() && file.canRead()) { "Unable to read config file." }
              require(file.length() <= MAX_CONFIG_FILE_BYTES) {
                "Config file is too large (max 1 MB)."
              }
              file.readBytes()
            } else {
              error("Unable to open selected config file.")
            }
          }

      val text = sanitizeConfigText(String(bytes, StandardCharsets.UTF_8))
      require(text.isNotEmpty()) { "Config file is empty." }
      text
    }

  fun resolveDisplayName(context: Context, uri: Uri): String? {
    if (uri.scheme.equals("content", ignoreCase = true)) {
      runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
          ?.use { cursor ->
            if (cursor.moveToFirst()) {
              val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
              if (idx >= 0) {
                val name = cursor.getString(idx)
                if (!name.isNullOrBlank()) return name
              }
            }
          }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }

  internal fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0
    while (true) {
      val read = stream.read(buffer)
      if (read < 0) break
      total += read
      require(total <= maxBytes) { "Config file is too large (max 1 MB)." }
      out.write(buffer, 0, read)
    }
    return out.toByteArray()
  }

  internal fun sanitizeConfigText(raw: String): String {
    return raw.removePrefix("\uFEFF").trim()
  }
}
