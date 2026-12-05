package ru.bookio.bookio.data.local

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import ru.bookio.bookio.domain.repository.SelectedBookCover

internal object AndroidBookCoverPreparer {
    private const val MAX_SIDE = 1200
    private const val MAX_BYTES = 2 * 1024 * 1024
    private val sourceTypes = setOf("image/jpeg", "image/png", "image/webp")

    suspend fun prepare(image: SelectedBookCover): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            image.openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0 || bounds.outMimeType !in sourceTypes) return@withContext null

            val transform = if (bounds.outMimeType == "image/jpeg") {
                image.openStream().use { jpegOrientation(ExifInterface(it)) }
            } else {
                Matrix()
            }
            ensureActive()
            val longSide = maxOf(width, height)
            val options = BitmapFactory.Options().apply {
                // Уменьшаем изображение уже при декодировании, сохраняя разрешение для итоговой обложки.
                inSampleSize = 1
                while (longSide / inSampleSize / 2 >= MAX_SIDE) inSampleSize *= 2
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = image.openStream().use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@withContext null
            var bitmap = decoded
            try {
                var targetSide = minOf(longSide, MAX_SIDE)
                val output = ByteArrayOutputStream()
                while (targetSide > 0) {
                    ensureActive()
                    val scale = targetSide.toDouble() / longSide
                    val scaled = bitmap.scale(
                        width = (width * scale).roundToInt().coerceAtLeast(1),
                        height = (height * scale).roundToInt().coerceAtLeast(1),
                    )
                    if (scaled !== bitmap) bitmap.recycle()
                    bitmap = scaled

                    // Для дальнейшего уменьшения сохраняем изображение до поворота по EXIF.
                    val oriented = if (transform.isIdentity) bitmap else Bitmap.createBitmap(
                        bitmap, 0, 0, bitmap.width, bitmap.height, transform, true,
                    )
                    try {
                        for (quality in 90 downTo 30 step 15) {
                            ensureActive()
                            output.reset()
                            if (!oriented.compress(webpFormat(), quality, output)) return@withContext null
                            if (output.size() in 1..MAX_BYTES) return@withContext output.toByteArray()
                        }
                    } finally {
                        if (oriented !== bitmap) oriented.recycle()
                    }
                    targetSide = targetSide * 3 / 4
                }
                null
            } finally {
                bitmap.recycle()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun jpegOrientation(exif: ExifInterface) = Matrix().apply {
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }

    private fun webpFormat() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Bitmap.CompressFormat.WEBP_LOSSY
    } else {
        // На API 26–29 доступен только этот вариант кодирования WebP.
        Bitmap.CompressFormat.WEBP
    }
}
