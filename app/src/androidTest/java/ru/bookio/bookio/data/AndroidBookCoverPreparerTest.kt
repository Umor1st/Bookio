package ru.bookio.bookio.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.data.local.AndroidBookCoverPreparer
import ru.bookio.bookio.domain.repository.SelectedBookCover

@RunWith(AndroidJUnit4::class)
class AndroidBookCoverPreparerTest {
    @Test
    fun largePngIsResizedProportionallyAndEncodedAsWebpWithinLimit() = runBlocking {
        val width = 2400
        val height = 1600
        val random = Random(42)
        val pixels = IntArray(width * height) { random.nextInt() or 0xff000000.toInt() }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val source = try {
            ByteArrayOutputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        assertTrue(source.size > 2 * 1024 * 1024)

        assertWebp(SelectedBookCover { source.inputStream() }, width = 1200, height = 800)
    }

    @Test
    fun smallJpegKeepsItsSizeAndAppliesExifOrientation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("cover", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)
            try {
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally {
                bitmap.recycle()
            }
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            assertWebp(SelectedBookCover { file.inputStream() }, width = 40, height = 60)
        } finally {
            file.delete()
        }
        Unit
    }

    @Test
    fun invalidUnsupportedAndUnreadableSourcesFailPreparation() = runBlocking {
        val gif = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7", 0)
        val sources = listOf(
            SelectedBookCover { "damaged".byteInputStream() },
            SelectedBookCover { gif.inputStream() },
            SelectedBookCover { throw IOException("Cannot read selected file") },
            SelectedBookCover { throw SecurityException("Picker permission revoked") },
        )
        for (source in sources) {
            assertNull(AndroidBookCoverPreparer.prepare(source))
        }
    }

    private suspend fun assertWebp(image: SelectedBookCover, width: Int, height: Int) {
        val result = requireNotNull(AndroidBookCoverPreparer.prepare(image))
        assertTrue(result.size in 12..2 * 1024 * 1024)
        assertEquals("RIFF", result.decodeToString(0, 4))
        assertEquals("WEBP", result.decodeToString(8, 12))
        val decoded = requireNotNull(BitmapFactory.decodeByteArray(result, 0, result.size))
        try {
            assertEquals(width, decoded.width)
            assertEquals(height, decoded.height)
        } finally {
            decoded.recycle()
        }
    }
}
