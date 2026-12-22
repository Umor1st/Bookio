package ru.bookio.bookio.presentation.bookcovers

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import ru.bookio.bookio.R

@Composable
internal fun RemoteCoverImage(url: String?, title: String, modifier: Modifier = Modifier, placeholder: @Composable () -> Unit) {
    val inspection = LocalInspectionMode.current
    val image by produceState<Bitmap?>(initialValue = null, url, inspection) {
        value = null
        if (!inspection && !url.isNullOrBlank()) value = CoverImageLoader.load(url)
    }
    Box(modifier) {
        val loaded = image
        if (loaded == null) placeholder()
        else Image(loaded.asImageBitmap(), contentDescription = stringResource(R.string.a11y_book_cover, title), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
