package com.kmnexus.quotameter.ui.components

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.qmdeve.liquidglass.Config
import com.qmdeve.liquidglass.LiquidGlass

enum class LiquidGlassSurfaceRole {
    Hero,
    Card,
    Navigation,
}

@Composable
fun QmLiquidGlassSurface(
    modifier: Modifier = Modifier,
    role: LiquidGlassSurfaceRole,
    cornerRadius: Dp,
    contentPadding: PaddingValues,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = when (role) {
        LiquidGlassSurfaceRole.Hero -> QuotaMeterShapes.xl
        LiquidGlassSurfaceRole.Card -> RoundedCornerShape(cornerRadius)
        LiquidGlassSurfaceRole.Navigation -> QuotaMeterShapes.pill
    }
    val radiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    val isDark = QuotaMeterTheme.colors.isDark
    Box(modifier = modifier.clip(shape)) {
        LiquidGlassFallback(
            role = role,
            radiusPx = radiusPx,
            modifier = Modifier.matchParentSize(),
        )
        val useRealGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !(isDark && role == LiquidGlassSurfaceRole.Navigation)
        if (useRealGlass) {
            AndroidView(
                factory = { context -> QmLiquidGlassHostView(context) },
                update = { view ->
                    view.configure(
                        role = role,
                        cornerRadiusPx = radiusPx,
                        isDark = isDark,
                    )
                },
                onRelease = { view -> view.release() },
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 1.dp,
                    color = QuotaMeterTheme.colors.glassStrokeLight.copy(alpha = if (isDark) 0.10f else 0.48f),
                    shape = shape,
                )
                .padding(0.5.dp)
                .border(
                    width = 0.5.dp,
                    color = QuotaMeterTheme.colors.glassStrokeCool.copy(alpha = if (isDark) 0.20f else 0.36f),
                    shape = shape,
                ),
        )
        Box(
            modifier = Modifier
                .padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun QuotaMeterBackdrop(modifier: Modifier = Modifier) {
    val surfaceSoft = QuotaMeterTheme.colors.surfaceSoft
    val neutral = QuotaMeterTheme.colors.neutral
    val neutralAlt = QuotaMeterTheme.colors.neutralAlt
    val tintBlue = QuotaMeterTheme.colors.glassTintBlue
    val tintCyan = QuotaMeterTheme.colors.glassTintCyan
    val glow = QuotaMeterTheme.colors.surface
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    surfaceSoft,
                    neutral,
                    neutralAlt,
                ),
            ),
        )
        drawCircle(
            color = tintBlue.copy(alpha = 0.18f),
            radius = size.minDimension * 0.46f,
            center = Offset(size.width * 0.92f, size.height * 0.03f),
        )
        drawCircle(
            color = tintCyan.copy(alpha = 0.10f),
            radius = size.minDimension * 0.35f,
            center = Offset(size.width * 0.08f, size.height * 0.22f),
        )
        drawCircle(
            color = glow.copy(alpha = 0.62f),
            radius = size.minDimension * 0.28f,
            center = Offset(size.width * 0.12f, size.height * 0.02f),
        )
    }
}

@Composable
private fun LiquidGlassFallback(
    role: LiquidGlassSurfaceRole,
    radiusPx: Float,
    modifier: Modifier = Modifier,
) {
    val glassBase = QuotaMeterTheme.colors.glassBase
    val surface = QuotaMeterTheme.colors.surface
    val surfaceSoft = QuotaMeterTheme.colors.surfaceSoft
    val neutralAlt = QuotaMeterTheme.colors.neutralAlt
    val tintBlue = QuotaMeterTheme.colors.glassTintBlue
    val tintCyan = QuotaMeterTheme.colors.glassTintCyan
    val strokeLight = QuotaMeterTheme.colors.glassStrokeLight
    val strokeCool = QuotaMeterTheme.colors.glassStrokeCool
    val isDark = QuotaMeterTheme.colors.isDark
    Canvas(modifier = modifier) {
        val baseColors = when (role) {
            LiquidGlassSurfaceRole.Hero -> listOf(
                glassBase.copy(alpha = 0.58f),
                glassBase.copy(alpha = 0.50f),
                surfaceSoft.copy(alpha = 0.46f),
            )
            LiquidGlassSurfaceRole.Card -> listOf(
                surfaceSoft.copy(alpha = 0.70f),
                glassBase.copy(alpha = 0.48f),
                surface.copy(alpha = 0.56f),
            )
            LiquidGlassSurfaceRole.Navigation -> listOf(
                surfaceSoft.copy(alpha = 0.90f),
                glassBase.copy(alpha = 0.82f),
                neutralAlt.copy(alpha = 0.88f),
            )
        }
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = baseColors,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
        )
        if (role == LiquidGlassSurfaceRole.Navigation && !isDark) {
            drawCircle(
                color = tintBlue.copy(alpha = 0.05f),
                radius = size.minDimension * 0.52f,
                center = Offset(size.width * 0.18f, size.height * 0.30f),
            )
            drawCircle(
                color = tintCyan.copy(alpha = 0.04f),
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.72f, size.height * 0.40f),
            )
        }
        val topSheenAlpha = when {
            isDark -> 0.05f
            role == LiquidGlassSurfaceRole.Hero -> 0.16f
            else -> 0.18f
        }
        val sheenHeight = size.height * 0.44f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = topSheenAlpha), Color.Transparent),
                startY = 1.2f,
                endY = 1.2f + sheenHeight,
            ),
            topLeft = Offset(1.2f, 1.2f),
            size = androidx.compose.ui.geometry.Size(
                width = (size.width - 2.4f).coerceAtLeast(0f),
                height = sheenHeight.coerceAtLeast(0f),
            ),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
        )
        if (role == LiquidGlassSurfaceRole.Navigation) {
            drawRoundRect(
                color = Color.White.copy(alpha = if (isDark) 0.05f else 0.10f),
                topLeft = Offset(1.8.dp.toPx(), 1.8.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(
                    width = (size.width - 3.6.dp.toPx()).coerceAtLeast(0f),
                    height = (size.height - 3.6.dp.toPx()).coerceAtLeast(0f),
                ),
                cornerRadius = CornerRadius(radiusPx * 0.92f, radiusPx * 0.92f),
            )
        }
        drawRoundRect(
            color = strokeLight.copy(alpha = if (isDark) 0.16f else 0.62f),
            style = Stroke(width = 1.dp.toPx()),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
        )
        if (role == LiquidGlassSurfaceRole.Hero) {
            drawRoundRect(
                color = strokeCool.copy(alpha = if (isDark) 0.26f else 0.48f),
                topLeft = Offset(1.6.dp.toPx(), 1.6.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(
                    width = (size.width - 3.2.dp.toPx()).coerceAtLeast(0f),
                    height = (size.height - 3.2.dp.toPx()).coerceAtLeast(0f),
                ),
                style = Stroke(width = 0.8.dp.toPx()),
                cornerRadius = CornerRadius(radiusPx * 0.94f, radiusPx * 0.94f),
            )
        }
    }
}

internal class QmLiquidGlassHostView(
    context: Context,
    private val hardwareAcceleratedChecker: (View) -> Boolean = View::isHardwareAccelerated,
) : FrameLayout(context) {
    private val sourceContainer = FrameLayout(context)
    private val sourceView = LiquidGlassSourceView(context)
    private val glassConfig = Config().apply {
        CORNER_RADIUS_PX = DEFAULT_UNBOUND_CORNER_RADIUS_DP * context.resources.displayMetrics.density
    }
    private val glassView = LiquidGlass(context, glassConfig)
    private val glassContainer = QmLiquidGlassLayerContainer(
        context = context,
        initialCornerRadiusPx = glassConfig.CORNER_RADIUS_PX,
        glassView = glassView,
    )
    private var bound = false
    private var bindFailed = false
    private var lastRole: LiquidGlassSurfaceRole? = null
    private var lastCornerRadiusPx: Float = Float.NaN
    private var lastIsDark: Boolean? = null
    private var lastConfiguredWidth: Int = 0
    private var lastConfiguredHeight: Int = 0

    init {
        clipChildren = false
        clipToPadding = false
        disableInteractionAndAccessibility(this, disableEnabled = false)
        disableInteractionAndAccessibility(sourceContainer, disableEnabled = true)
        disableInteractionAndAccessibility(sourceView, disableEnabled = true)
        disableInteractionAndAccessibility(glassContainer, disableEnabled = true)
        disableInteractionAndAccessibility(glassView, disableEnabled = true)
        sourceContainer.addView(
            sourceView,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            sourceContainer,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            glassContainer,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    fun configure(
        role: LiquidGlassSurfaceRole,
        cornerRadiusPx: Float,
        isDark: Boolean,
    ) {
        val currentWidth = width
        val currentHeight = height
        val unchanged = lastRole == role &&
            lastCornerRadiusPx == cornerRadiusPx &&
            lastIsDark == isDark &&
            lastConfiguredWidth == currentWidth &&
            lastConfiguredHeight == currentHeight
        if (unchanged && bound) {
            return
        }
        lastRole = role
        lastCornerRadiusPx = cornerRadiusPx
        lastIsDark = isDark
        lastConfiguredWidth = currentWidth
        lastConfiguredHeight = currentHeight
        alpha = roleAlpha(role)
        sourceView.isDark = isDark
        sourceView.role = role
        val wasBound = bound
        bindWhenLaidOut(role = role, cornerRadiusPx = cornerRadiusPx, isDark = isDark)
        if (!bound) {
            return
        }
        if (wasBound) {
            configureLiquidGlass(
                config = glassConfig,
                spec = LiquidGlassRenderSpec(
                    role = role,
                    cornerRadiusPx = cornerRadiusPx,
                    isDark = isDark,
                    density = resources.displayMetrics.density.coerceAtLeast(1f),
                    targetWidth = currentWidth,
                    targetHeight = currentHeight,
                ),
            )
            glassContainer.updateCornerRadius(glassConfig.CORNER_RADIUS_PX)
            updateGlassParametersSafely()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncGlassConfiguration()
    }

    private fun syncGlassConfiguration() {
        val role = lastRole
        val dark = lastIsDark
        if (role != null && dark != null && !lastCornerRadiusPx.isNaN()) {
            configure(role = role, cornerRadiusPx = lastCornerRadiusPx, isDark = dark)
        }
    }

    private fun bindWhenLaidOut(
        role: LiquidGlassSurfaceRole,
        cornerRadiusPx: Float,
        isDark: Boolean,
    ) {
        val hasBounds = width > 0 && height > 0
        val canBind = !bound && !bindFailed && hardwareAcceleratedChecker(this)
        if (!hasBounds || !canBind) {
            return
        }
        try {
            configureLiquidGlass(
                config = glassConfig,
                spec = LiquidGlassRenderSpec(
                    role = role,
                    cornerRadiusPx = cornerRadiusPx,
                    isDark = isDark,
                    density = resources.displayMetrics.density.coerceAtLeast(1f),
                    targetWidth = width,
                    targetHeight = height,
                ),
            )
            glassContainer.updateCornerRadius(glassConfig.CORNER_RADIUS_PX)
            // Drive LiquidGlass directly instead of LiquidGlassView, whose rebuild/post
            // queue races onSizeChanged and detach with a null glass reference.
            glassView.init(sourceContainer)
            bound = true
        } catch (_: RuntimeException) {
            markBindFailed()
        }
    }

    private fun updateGlassParametersSafely() {
        try {
            glassView.updateParameters()
        } catch (_: RuntimeException) {
            markBindFailed()
        }
    }

    private fun markBindFailed() {
        bound = false
        bindFailed = true
        visibility = GONE
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (width != oldWidth || height != oldHeight) {
            syncGlassConfiguration()
        }
    }

    fun release() {
        bound = false
        bindFailed = false
        lastRole = null
        lastCornerRadiusPx = Float.NaN
        lastIsDark = null
        lastConfiguredWidth = 0
        lastConfiguredHeight = 0
        removeView(glassContainer)
        removeAllViews()
    }
}

private class QmLiquidGlassLayerContainer(
    context: Context,
    initialCornerRadiusPx: Float,
    glassView: LiquidGlass,
) : FrameLayout(context) {
    private var cornerRadiusPx: Float = initialCornerRadiusPx
    private val clipPath = Path()
    private val clipRect = RectF()

    init {
        clipChildren = false
        clipToPadding = false
        setLayerType(LAYER_TYPE_HARDWARE, null)
        addView(
            glassView,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    fun updateCornerRadius(radiusPx: Float) {
        if (cornerRadiusPx != radiusPx) {
            cornerRadiusPx = radiusPx
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: AndroidCanvas) {
        clipRect.set(0f, 0f, width.toFloat(), height.toFloat())
        clipPath.reset()
        clipPath.addRoundRect(clipRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        val saveCount = canvas.save()
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveCount)
    }
}

private fun disableInteractionAndAccessibility(
    view: View,
    disableEnabled: Boolean,
) {
    view.isClickable = false
    view.isFocusable = false
    if (disableEnabled) {
        view.isEnabled = false
    }
    view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

private data class LiquidGlassRenderSpec(
    val role: LiquidGlassSurfaceRole,
    val cornerRadiusPx: Float,
    val isDark: Boolean,
    val density: Float,
    val targetWidth: Int,
    val targetHeight: Int,
)

private fun configureLiquidGlass(
    config: Config,
    spec: LiquidGlassRenderSpec,
) {
    val style = roleGlassStyle(role = spec.role, isDark = spec.isDark, density = spec.density)
    val maxCornerRadius = if (spec.targetWidth > 0 && spec.targetHeight > 0) {
        minOf(spec.targetWidth, spec.targetHeight) / 2f
    } else if (spec.targetHeight > 0) {
        spec.targetHeight / 2f
    } else {
        MAX_CORNER_RADIUS_DP * spec.density
    }
    val clampedCornerRadius = spec.cornerRadiusPx.coerceIn(0f, maxCornerRadius)
    val clampedRefractionHeight = style.refractionHeight.coerceIn(
        MIN_REFRACTION_HEIGHT_DP * spec.density,
        MAX_REFRACTION_HEIGHT_DP * spec.density,
    )
    val clampedRefractionOffset = -style.refractionOffset.coerceIn(
        MIN_REFRACTION_OFFSET_DP * spec.density,
        MAX_REFRACTION_OFFSET_DP * spec.density,
    )
    val clampedBlurRadius = style.blurRadius.coerceIn(MIN_BLUR_RADIUS, MAX_BLUR_RADIUS)
    val clampedDispersion = style.dispersion.coerceIn(0f, 1f)
    config.configure(
        Config.Overrides()
            .noFilter()
            .contrast(0f)
            .whitePoint(0f)
            .chromaMultiplier(1f)
            .blurRadius(clampedBlurRadius)
            .cornerRadius(clampedCornerRadius)
            .refractionHeight(clampedRefractionHeight)
            .refractionOffset(clampedRefractionOffset)
            .tintAlpha(style.tintAlpha)
            .tintColorRed(style.tintRed)
            .tintColorGreen(style.tintGreen)
            .tintColorBlue(style.tintBlue)
            .dispersion(clampedDispersion)
            .size(spec.targetWidth.coerceAtLeast(1), spec.targetHeight.coerceAtLeast(1)),
    )
}

private fun roleAlpha(role: LiquidGlassSurfaceRole): Float =
    when (role) {
        LiquidGlassSurfaceRole.Hero -> ALPHA_HERO
        LiquidGlassSurfaceRole.Card -> ALPHA_CARD
        LiquidGlassSurfaceRole.Navigation -> ALPHA_NAVIGATION
    }

private fun roleGlassStyle(
    role: LiquidGlassSurfaceRole,
    isDark: Boolean,
    density: Float,
): RoleGlassStyle {
    val tintRed = if (isDark) DARK_TINT_RED else LIGHT_TINT_RED
    val tintGreen = if (isDark) DARK_TINT_GREEN else LIGHT_TINT_GREEN
    val tintBlue = if (isDark) DARK_TINT_BLUE else LIGHT_TINT_BLUE
    return when (role) {
        LiquidGlassSurfaceRole.Hero -> RoleGlassStyle(
            refractionHeight = HERO_REFRACTION_HEIGHT_DP * density,
            refractionOffset = HERO_REFRACTION_OFFSET_DP * density,
            dispersion = HERO_DISPERSION,
            blurRadius = HERO_BLUR_RADIUS_DP * density,
            tintRed = tintRed,
            tintGreen = tintGreen,
            tintBlue = tintBlue,
            tintAlpha = if (isDark) HERO_DARK_TINT_ALPHA else HERO_LIGHT_TINT_ALPHA,
        )
        LiquidGlassSurfaceRole.Card -> RoleGlassStyle(
            refractionHeight = CARD_REFRACTION_HEIGHT_DP * density,
            refractionOffset = CARD_REFRACTION_OFFSET_DP * density,
            dispersion = CARD_DISPERSION,
            blurRadius = CARD_BLUR_RADIUS_DP * density,
            tintRed = tintRed,
            tintGreen = tintGreen,
            tintBlue = tintBlue,
            tintAlpha = if (isDark) CARD_DARK_TINT_ALPHA else CARD_LIGHT_TINT_ALPHA,
        )
        LiquidGlassSurfaceRole.Navigation -> RoleGlassStyle(
            refractionHeight = NAV_REFRACTION_HEIGHT_DP * density,
            refractionOffset = NAV_REFRACTION_OFFSET_DP * density,
            dispersion = NAV_DISPERSION,
            blurRadius = NAV_BLUR_RADIUS_DP * density,
            tintRed = tintRed,
            tintGreen = tintGreen,
            tintBlue = tintBlue,
            tintAlpha = if (isDark) NAV_DARK_TINT_ALPHA else NAV_LIGHT_TINT_ALPHA,
        )
    }
}

private data class RoleGlassStyle(
    val refractionHeight: Float,
    val refractionOffset: Float,
    val dispersion: Float,
    val blurRadius: Float,
    val tintRed: Float,
    val tintGreen: Float,
    val tintBlue: Float,
    val tintAlpha: Float,
)

private const val DEFAULT_UNBOUND_CORNER_RADIUS_DP = 40f
private const val MAX_CORNER_RADIUS_DP = 99f
private const val MIN_REFRACTION_HEIGHT_DP = 12f
private const val MAX_REFRACTION_HEIGHT_DP = 50f
private const val MIN_REFRACTION_OFFSET_DP = 20f
private const val MAX_REFRACTION_OFFSET_DP = 120f
private const val MIN_BLUR_RADIUS = 0.01f
private const val MAX_BLUR_RADIUS = 50f

private const val ALPHA_HERO = 0.54f
private const val ALPHA_CARD = 0.46f
private const val ALPHA_NAVIGATION = 0.52f

private const val HERO_REFRACTION_HEIGHT_DP = 28f
private const val CARD_REFRACTION_HEIGHT_DP = 18f
private const val NAV_REFRACTION_HEIGHT_DP = 20f

private const val HERO_REFRACTION_OFFSET_DP = 70f
private const val CARD_REFRACTION_OFFSET_DP = 42f
private const val NAV_REFRACTION_OFFSET_DP = 50f

private const val HERO_DISPERSION = 0.22f
private const val CARD_DISPERSION = 0.14f
private const val NAV_DISPERSION = 0.30f

private const val HERO_BLUR_RADIUS_DP = 7.2f
private const val CARD_BLUR_RADIUS_DP = 6.4f
private const val NAV_BLUR_RADIUS_DP = 5.8f

private const val DARK_TINT_RED = 0.10f
private const val DARK_TINT_GREEN = 0.13f
private const val DARK_TINT_BLUE = 0.19f
private const val LIGHT_TINT_RED = 0.94f
private const val LIGHT_TINT_GREEN = 0.98f
private const val LIGHT_TINT_BLUE = 1f

private const val HERO_DARK_TINT_ALPHA = 0.34f
private const val HERO_LIGHT_TINT_ALPHA = 0.15f
private const val CARD_DARK_TINT_ALPHA = 0.30f
private const val CARD_LIGHT_TINT_ALPHA = 0.13f
private const val NAV_DARK_TINT_ALPHA = 0.38f
private const val NAV_LIGHT_TINT_ALPHA = 0.18f

private class LiquidGlassSourceView(context: Context) : View(context) {
    var role: LiquidGlassSurfaceRole = LiquidGlassSurfaceRole.Hero
        set(value) {
            field = value
            invalidate()
        }

    var isDark: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: AndroidCanvas) {
        super.onDraw(canvas)
        val width = width.toFloat().coerceAtLeast(1f)
        val height = height.toFloat().coerceAtLeast(1f)
        val baseColors = if (isDark) {
            intArrayOf(
                android.graphics.Color.rgb(28, 38, 54),
                android.graphics.Color.rgb(20, 28, 41),
                android.graphics.Color.rgb(34, 46, 64),
            )
        } else {
            intArrayOf(
                android.graphics.Color.rgb(232, 243, 255),
                android.graphics.Color.rgb(216, 234, 251),
                android.graphics.Color.rgb(241, 248, 255),
            )
        }
        paint.shader = LinearGradient(
            0f,
            0f,
            width,
            height,
            baseColors,
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)
        if (role == LiquidGlassSurfaceRole.Navigation) {
            drawLens(canvas, width * 0.22f, height * 0.34f, height * 0.66f, android.graphics.Color.argb(22, 93, 184, 255))
            drawLens(canvas, width * 0.74f, height * 0.40f, height * 0.52f, android.graphics.Color.argb(16, 126, 244, 232))
        }
        val sheenAlpha = if (isDark) 22 else if (role == LiquidGlassSurfaceRole.Hero) 76 else 78
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            height * 0.56f,
            android.graphics.Color.argb(sheenAlpha, 255, 255, 255),
            android.graphics.Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height * 0.56f, paint)
        paint.shader = null
    }

    private fun drawLens(canvas: AndroidCanvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.shader = RadialGradient(
            x,
            y,
            radius,
            color,
            android.graphics.Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, radius, paint)
    }
}
