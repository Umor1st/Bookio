package ru.bookio.bookio.presentation.components

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshableList(
    refreshing: Boolean,
    empty: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    canRefresh: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val emptyScroll = rememberScrollState()
    var requestedAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(refreshing, requestedAt) {
        val start = requestedAt
        if (start != null && !refreshing) {
            val remaining = 600L - (SystemClock.elapsedRealtime() - start)
            if (remaining > 0) delay(remaining.milliseconds)
            requestedAt = null
        }
    }
    PullToRefreshBox(
        isRefreshing = requestedAt != null,
        onRefresh = {
            if (canRefresh && !refreshing && requestedAt == null) {
                requestedAt = SystemClock.elapsedRealtime()
                onRefresh()
            }
        },
        modifier = modifier,
    ) {
        val contentModifier = if (empty) Modifier.verticalScroll(emptyScroll) else Modifier
        Box(Modifier.fillMaxSize().then(contentModifier), content = content)
    }
}
