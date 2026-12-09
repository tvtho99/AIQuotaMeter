package com.kmnexus.quotameter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassPullToRefreshIndicator(
    isRefreshing: Boolean,
    state: PullToRefreshState,
    modifier: Modifier = Modifier,
) {
    PullToRefreshDefaults.IndicatorBox(
        state = state,
        isRefreshing = isRefreshing,
        modifier = modifier,
    ) {
        val fraction = state.distanceFraction.coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .size(44.dp)
                .graphicsLayer {
                    val scale = 0.6f + 0.4f * fraction
                    scaleX = scale
                    scaleY = scale
                    alpha = 0.3f + 0.7f * fraction
                }
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = QuotaMeterTheme.colors.glassShadow,
                    spotColor = QuotaMeterTheme.colors.glassShadow,
                )
                .background(QuotaMeterTheme.colors.glassBase, CircleShape)
                .border(1.dp, QuotaMeterTheme.colors.glassStrokeCool, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = QuotaMeterTheme.colors.glassTintBlue,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}
