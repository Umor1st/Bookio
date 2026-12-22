package ru.bookio.bookio.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.R
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.CatalogColors

@Composable internal fun BookioNavigationBar(c: CatalogColors, onCatalog: () -> Unit, onProfile: () -> Unit, librarian: Boolean, profileSelected: Boolean, onStudents: (() -> Unit)? = null, studentsSelected: Boolean = false, onReservations: (() -> Unit)? = null, reservationsSelected: Boolean = false, enabled: Boolean = true, onRequests: (() -> Unit)? = null, requestsSelected: Boolean = false, onFavorites: (() -> Unit)? = null, favoritesSelected: Boolean = false) {
    Surface(color = c.surface) {
        Row(Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            CatalogNavigationItem(stringResource(R.string.nav_catalog), 0, selected = !profileSelected && !studentsSelected && !reservationsSelected && !requestsSelected && !favoritesSelected, available = enabled, c = c, modifier = Modifier.weight(1f), onClick = onCatalog)
            CatalogNavigationItem(stringResource(if (librarian) R.string.nav_requests else R.string.nav_favorites), if (librarian) 2 else 1, selected = if (librarian) requestsSelected else favoritesSelected, available = enabled && if (librarian) onRequests != null else onFavorites != null, c = c, modifier = Modifier.weight(1f), onClick = { if (librarian) onRequests?.invoke() else onFavorites?.invoke() })
            CatalogNavigationItem(stringResource(if (librarian) R.string.nav_students else R.string.nav_reservations), if (librarian) 4 else 2, selected = if (librarian) studentsSelected else reservationsSelected, available = enabled && if (librarian) onStudents != null else onReservations != null, c = c, modifier = Modifier.weight(1f), onClick = { if (librarian) onStudents?.invoke() else onReservations?.invoke() })
            CatalogNavigationItem(stringResource(R.string.nav_profile), 3, selected = profileSelected, available = enabled, c = c, modifier = Modifier.weight(1f), onClick = onProfile)
        }
    }
}


@Composable private fun CatalogNavigationItem(label: String, icon: Int, selected: Boolean, available: Boolean, c: CatalogColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = if (available) c.accent else c.muted.copy(alpha = 0.6f)
    Column(modifier.clickable(enabled = available, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(56.dp).height(32.dp).background(if (selected) c.insetSurface else BookioColors.transparent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            NavigationIcon(icon, tint)
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = BookioTextSize.navigationLabel, maxLines = 1)
    }
}

@Composable private fun NavigationIcon(icon: Int, tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width; val h = size.height; val line = 1.7.dp.toPx()
        when (icon) {
            0 -> { drawRoundRect(tint, topLeft = Offset(w * .2f, h * .12f), size = Size(w * .6f, h * .76f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .06f), style = Stroke(line)); drawLine(tint, Offset(w * .34f, h * .35f), Offset(w * .67f, h * .35f), line); drawLine(tint, Offset(w * .34f, h * .52f), Offset(w * .67f, h * .52f), line) }
            1 -> { val path = Path().apply { moveTo(w * .25f, h * .12f); lineTo(w * .75f, h * .12f); lineTo(w * .75f, h * .88f); lineTo(w * .5f, h * .7f); lineTo(w * .25f, h * .88f); close() }; drawPath(path, tint, style = Stroke(line)) }
            2 -> { listOf(.25f, .5f, .75f).forEach { y -> drawLine(tint, Offset(w * .17f, h * y), Offset(w * .83f, h * y), line) } }
            4 -> { drawCircle(tint, radius = w * .14f, center = Offset(w * .38f, h * .3f)); drawCircle(tint, radius = w * .12f, center = Offset(w * .7f, h * .34f)); val path = Path().apply { moveTo(w * .08f, h * .85f); quadraticTo(w * .08f, h * .54f, w * .38f, h * .54f); quadraticTo(w * .65f, h * .54f, w * .65f, h * .85f); close() }; drawPath(path, tint); val second = Path().apply { moveTo(w * .62f, h * .57f); quadraticTo(w * .94f, h * .54f, w * .94f, h * .85f); lineTo(w * .7f, h * .85f); quadraticTo(w * .7f, h * .66f, w * .62f, h * .57f); close() }; drawPath(second, tint) }
            else -> { drawCircle(tint, radius = w * .17f, center = Offset(w * .5f, h * .3f)); val path = Path().apply { moveTo(w * .18f, h * .85f); quadraticTo(w * .18f, h * .55f, w * .5f, h * .55f); quadraticTo(w * .82f, h * .55f, w * .82f, h * .85f); close() }; drawPath(path, tint) }
        }
    }
}

