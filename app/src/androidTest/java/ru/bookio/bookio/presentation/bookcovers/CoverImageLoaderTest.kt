package ru.bookio.bookio.presentation.bookcovers

import android.graphics.Bitmap
import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoverImageLoaderTest {
    private fun png(): ByteArray {
        val image = Bitmap.createBitmap(4, 5, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output); image.recycle(); output.toByteArray() }
    }

    @Test fun downloadsImageAndReusesUrlCache() = runBlocking {
        assumeTrue(
            "The local HTTP fixture requires cleartext loopback traffic",
            NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"),
        )
        val bytes = png()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}/cover.png"
        val worker = thread {
            server.use { socket -> socket.accept().use { connection ->
                val reader = connection.getInputStream().bufferedReader()
                while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                val out = connection.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(bytes); out.flush()
            } }
        }
        val image = CoverImageLoader.load(url)
        worker.join(5_000)
        assertNotNull(image)
        assertEquals(4, image!!.width)
        assertEquals(5, image.height)
        assertSame(image, CoverImageLoader.load(url))
    }

    @Test fun invalidImagesAndUrlsUseFallback() = runBlocking {
        assertNull(CoverImageLoader.decode(byteArrayOf(1, 2, 3)))
        assertNull(CoverImageLoader.decode(ByteArray(4 * 1024 * 1024 + 1)))
        assertNull(CoverImageLoader.load("file:///some/local/file"))
        assertNull(CoverImageLoader.load("https://invalid host/cover"))
    }
}
