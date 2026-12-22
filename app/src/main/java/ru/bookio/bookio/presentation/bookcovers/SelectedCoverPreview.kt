package ru.bookio.bookio.presentation.bookcovers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ru.bookio.bookio.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors

@Composable internal fun SelectedCoverPreview(uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val source = Uri.parse(uri)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
                options.inSampleSize = 1
                while (options.outWidth / options.inSampleSize > 600 || options.outHeight / options.inSampleSize > 600) options.inSampleSize *= 2
                options.inJustDecodeBounds = false
                context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (image != null) Image(image!!.asImageBitmap(), contentDescription = stringResource(R.string.a11y_selected_cover), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text("+", color = bookioCatalogColors().accent)
    }
}
