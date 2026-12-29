package com.kmnexus.quotameter.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

enum class WidgetLayoutVariant(
    val referenceSize: DpSize,
    val fieldCapacity: Int,
) {
    ThreeByOne(DpSize(width = 180.dp, height = 60.dp), fieldCapacity = 1),
    FourByOne(DpSize(width = 300.dp, height = 60.dp), fieldCapacity = 2),
    ThreeByTwo(DpSize(width = 180.dp, height = 150.dp), fieldCapacity = 3),
    FourByTwo(DpSize(width = 300.dp, height = 150.dp), fieldCapacity = 4);

    companion object {
        val referenceSizes: Set<DpSize> = entries.map { it.referenceSize }.toSet()

        private val RESPONSIVE_WIDTHS = listOf(180.dp, 300.dp)
        private val RESPONSIVE_HEIGHTS = listOf(60.dp, 150.dp, 240.dp, 320.dp, 400.dp)

        // 2 x 5 = 10 sizes, comfortably within Glance's 16-size SizeMode.Responsive limit.
        val allResponsiveSizes: Set<DpSize> = buildSet {
            RESPONSIVE_WIDTHS.forEach { width ->
                RESPONSIVE_HEIGHTS.forEach { height ->
                    add(DpSize(width = width, height = height))
                }
            }
        }

        internal val WIDE_THRESHOLD = 250.dp
        private val TALL_THRESHOLD = 110.dp

        fun fromSize(size: DpSize): WidgetLayoutVariant {
            val wide = size.width >= WIDE_THRESHOLD
            val tall = size.height >= TALL_THRESHOLD
            return when {
                wide && tall -> FourByTwo
                wide && !tall -> FourByOne
                !wide && tall -> ThreeByTwo
                else -> ThreeByOne
            }
        }
    }
}

data class MultiAccountLayoutSpec(
    val maxVisibleRows: Int,
    val showResetTime: Boolean,
) {
    fun hiddenAccountCount(totalAccounts: Int): Int =
        (totalAccounts - maxVisibleRows).coerceAtLeast(0)

    companion object {
        private val TWO_ROW_THRESHOLD = 110.dp
        private val THREE_ROW_THRESHOLD = 220.dp
        private val FOUR_ROW_THRESHOLD = 300.dp
        private val SIX_ROW_THRESHOLD = 380.dp
        private const val THREE_ROWS = 3
        private const val FOUR_ROWS = 4

        fun fromSize(size: DpSize): MultiAccountLayoutSpec {
            val rows = when {
                size.height >= SIX_ROW_THRESHOLD -> WIDGET_MAX_ACCOUNTS
                size.height >= FOUR_ROW_THRESHOLD -> FOUR_ROWS
                size.height >= THREE_ROW_THRESHOLD -> THREE_ROWS
                size.height >= TWO_ROW_THRESHOLD -> 2
                else -> 1
            }
            return MultiAccountLayoutSpec(
                maxVisibleRows = rows,
                showResetTime = size.width >= WidgetLayoutVariant.WIDE_THRESHOLD,
            )
        }
    }
}
