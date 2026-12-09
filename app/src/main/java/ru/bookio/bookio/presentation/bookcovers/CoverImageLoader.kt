package ru.bookio.bookio.presentation.bookcovers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Публичные обложки по URL, без токена и без изменения данных книги. */
internal object CoverImageLoader {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_SIDE = 800
    private val slots = Semaphore(4)
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(url: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { return@withContext it }
        slots.withPermit {
            cache.get(url)?.let { return@withPermit it }
            val bitmap = try {
                val uri = URI(url)
                if (uri.scheme != "https" && uri.scheme != "http") return@withPermit null
                val connection = uri.toURL().openConnection() as? HttpURLConnection ?: return@withPermit null
                try {
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 15_000
                    connection.useCaches = true
                    if (connection.responseCode !in 200..299 || connection.contentLengthLong > MAX_BYTES) return@withPermit null
                    val bytes = connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > MAX_BYTES) return@withPermit null
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    decode(bytes)
                } finally { connection.disconnect() }
            } catch (_: IOException) { null } catch (_: java.net.URISyntaxException) { null } catch (_: IllegalArgumentException) { null } catch (_: SecurityException) { null }
            currentCoroutineContext().ensureActive()
            if (bitmap != null) cache.put(url, bitmap)
            bitmap
        }
    }

    internal fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inSampleSize = 1
        while (options.outWidth / options.inSampleSize > MAX_SIDE * 2 || options.outHeight / options.inSampleSize > MAX_SIDE * 2) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
