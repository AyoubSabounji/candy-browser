package dev.sk2andy.materialbrowser.ui

import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import dev.sk2andy.materialbrowser.BuildConfig
import dev.sk2andy.materialbrowser.browser.BrowserBlurTraceState
import dev.sk2andy.materialbrowser.browser.BrowserPerformanceTrace
import dev.sk2andy.materialbrowser.ui.theme.BrowserChromeSurfaceTokens
import dev.sk2andy.materialbrowser.ui.theme.CandyChromeTreatment
import dev.sk2andy.materialbrowser.ui.theme.CandyDesignLanguage
import eightbitlab.com.blurview.BlurTarget
import eightbitlab.com.blurview.BlurView

internal object BrowserChromeSurfaceTestTags {
    const val BackdropBlur = "browser_chrome_backdrop_blur"
}

private data class AndroidCandyChromeBackdropSource(
    val blurTarget: BlurTarget,
) : CandyChromeBackdropSource

private class BrowserChromeBlurView(context: Context) : BlurView(context) {
    private var appliedBlurRadiusPx = Float.NaN
    private var traceBlurEnabled = true
    private var opticsWidth = 0
    private var opticsHeight = 0
    private var opticsRadius = Float.NaN
    private var appliedCornerRadius = 0f
    private var appliedOverlayColor: Int? = null
    private var opticsEnabled = false
    private var optics: FocusGlassOptics? = null
    private var surfaceBackdrop: FocusSurfaceBackdrop? = null
    private var touchX = 0f
    private var touchY = 0f
    private var touchPressed = false

    fun bindFocusBackdrop(target: BlurTarget) {
        if (Build.VERSION.SDK_INT >= 33) {
            surfaceBackdrop = FocusSurfaceBackdrop(this, target) { native ->
                setBlurAutoUpdate(!native)
                opticsWidth = 0
                refreshOptics()
            }
            if (isAttachedToWindow) surfaceBackdrop?.start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshOptics()
    }

    private fun refreshOptics() {
        if (Build.VERSION.SDK_INT < 33 || width <= 0 || height <= 0) return
        val enabled = surfaceBackdrop?.hasSurface != true && context.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true
        if (width == opticsWidth && height == opticsHeight && opticsRadius == appliedCornerRadius && opticsEnabled == enabled) return
        opticsWidth = width
        opticsHeight = height
        opticsRadius = appliedCornerRadius
        opticsEnabled = enabled
        optics = if (enabled) runCatching {
            FocusGlassOptics(width, height, appliedCornerRadius, resources.displayMetrics.density)
        }.getOrNull() else null
        updateOpticalTouch()
    }

    private fun updateOpticalTouch() {
        if (Build.VERSION.SDK_INT < 33) return
        val current = optics
        if (current == null) setRenderEffect(null) else runCatching {
            current.setTouch(touchX, touchY, touchPressed)
            setRenderEffect(current.renderEffect())
        }.onFailure { setRenderEffect(null) }
        invalidate()
    }
    // The library listener updates geometry before drawing; this marker observes the same phase,
    // not the duration of its private listener. Controller snapshot/effect work is in draw below.
    private val tracePreDraw = ViewTreeObserver.OnPreDrawListener {
        BrowserPerformanceTrace.event(BrowserPerformanceTrace.Phase.BlurPreDraw)
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= 33) surfaceBackdrop?.start()
        if (BuildConfig.ENABLE_PERFORMANCE_DIAGNOSTICS) {
            viewTreeObserver.addOnPreDrawListener(tracePreDraw)
        }
        reportState()
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 33) surfaceBackdrop?.stop()
        if (BuildConfig.ENABLE_PERFORMANCE_DIAGNOSTICS) {
            viewTreeObserver.removeOnPreDrawListener(tracePreDraw)
        }
        BrowserPerformanceTrace.removeBlurParticipant(this)
        super.onDetachedFromWindow()
    }

    override fun draw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= 33 && surfaceBackdrop?.hasSurface == true) {
            surfaceBackdrop?.draw(canvas, appliedCornerRadius, appliedOverlayColor ?: 0, touchX, touchY, touchPressed)
            return
        }
        BrowserPerformanceTrace.section(BrowserPerformanceTrace.Phase.BlurDraw) {
            val phase = if (canvas.isHardwareAccelerated) {
                BrowserPerformanceTrace.Phase.BlurHardwareDraw
            } else {
                BrowserPerformanceTrace.Phase.BlurSoftwareDraw
            }
            BrowserPerformanceTrace.section(phase) {
                if (traceBlurEnabled) {
                    super.draw(canvas)
                } else {
                    BrowserPerformanceTrace.section(
                        BrowserPerformanceTrace.Phase.BlurReleasedControllerDraw,
                    ) {
                        super.draw(canvas)
                    }
                }
            }
        }
    }

    fun releaseBackdrop() {
        if (Build.VERSION.SDK_INT >= 33) surfaceBackdrop?.stop()
        surfaceBackdrop = null
        optics = null
        setRenderEffect(null)
        traceBlurEnabled = false
        reportState()
        setBlurAutoUpdate(false)
    }

    private fun reportState() {
        if (!isAttachedToWindow) return
        BrowserPerformanceTrace.updateBlurParticipant(
            identity = this,
            kind = BrowserBlurTraceState.Kind.View,
            enabled = traceBlurEnabled,
        )
    }

    fun updateAppearance(blurRadiusPx: Float, cornerRadiusPx: Float, overlayColor: Int, reflection: Offset) {
        BrowserPerformanceTrace.section(BrowserPerformanceTrace.Phase.BlurConfigure) {
            (background as? GradientDrawable)?.let { drawable ->
                if (drawable.cornerRadius != cornerRadiusPx) drawable.cornerRadius = cornerRadiusPx
            }
            if (appliedBlurRadiusPx != blurRadiusPx) {
                setBlurRadius(blurRadiusPx)
                appliedBlurRadiusPx = blurRadiusPx
            }
            if (appliedOverlayColor != overlayColor) {
                setOverlayColor(overlayColor)
                appliedOverlayColor = overlayColor
            }
            appliedCornerRadius = cornerRadiusPx
            val pressed = reflection != Offset.Unspecified && reflection.x.isFinite() && reflection.y.isFinite()
            val x = if (pressed) reflection.x else 0f
            val y = if (pressed) reflection.y else 0f
            val changed = x != touchX || y != touchY || pressed != touchPressed
            touchX = x; touchY = y; touchPressed = pressed
            refreshOptics()
            if (changed) updateOpticalTouch()
        }
    }
}

internal fun BlurTarget?.asCandyChromeBackdropSource(): CandyChromeBackdropSource? =
    this?.let(::AndroidCandyChromeBackdropSource)

internal object AndroidCandyChromeSurfaceRenderer : CandyChromeSurfaceRenderer {
    @Composable
    override fun render(
        backdropSource: CandyChromeBackdropSource?,
        tokens: BrowserChromeSurfaceTokens,
        modifier: Modifier,
        shape: Shape,
        blurCornerRadius: Dp,
        containerColor: Color,
        backdropBlurEnabled: Boolean,
        content: @Composable () -> Unit,
    ) {
        val blurTarget = (backdropSource as? AndroidCandyChromeBackdropSource)?.blurTarget
        val requestsBackdropBlur = tokens.treatment == CandyChromeTreatment.Backdrop && backdropBlurEnabled
        TraceChromeBlurConfiguration(requestsBackdropBlur)
        val drawsBackdropBlur = requestsBackdropBlur && blurTarget != null
        val blurCornerRadiusPx = with(LocalDensity.current) { blurCornerRadius.toPx() }
        val isGlass = tokens.treatment == CandyChromeTreatment.Backdrop
        val darkGlass = tokens.contentColor.luminance() > 0.5f
        val reflection = remember { mutableStateOf(Offset.Unspecified) }
        val reflectionModifier = if (isGlass) Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val touch = event.changes.firstOrNull { it.pressed }
                    reflection.value = touch?.position ?: Offset.Unspecified
                }
            }
        } else Modifier
        val edgeLight = Color.White.copy(alpha = if (darkGlass) 0.22f else 0.48f)
        val edgeShade = Color.Black.copy(alpha = if (darkGlass) 0.22f else 0.10f)
        val adaptiveColor = if (isGlass && drawsBackdropBlur) containerColor.copy(alpha = (containerColor.alpha * 0.62f).coerceIn(if (darkGlass) 0.23f else 0.16f, 0.62f)) else containerColor
        Surface(
            modifier = modifier,
            shape = shape,
            color = if (drawsBackdropBlur) Color.Transparent else adaptiveColor,
            contentColor = tokens.contentColor,
            tonalElevation = tokens.tonalElevation,
            shadowElevation = tokens.shadowElevation,
        ) {
            Box(modifier = reflectionModifier) {
                if (drawsBackdropBlur) {
                    key(blurTarget) {
                        AndroidView(
                            factory = { context ->
                                BrowserChromeBlurView(context).apply {
                                    importantForAccessibility =
                                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                    isClickable = false
                                    isFocusable = false
                                    background = GradientDrawable().apply {
                                        setColor(android.graphics.Color.TRANSPARENT)
                                        cornerRadius = blurCornerRadiusPx
                                    }
                                    outlineProvider = ViewOutlineProvider.BACKGROUND
                                    clipToOutline = true
                                    BrowserPerformanceTrace.section(
                                        BrowserPerformanceTrace.Phase.BlurBind,
                                    ) {
                                        setupWith(blurTarget, 1f, true)
                                    }
                                    bindFocusBackdrop(blurTarget)
                                }
                            },
                            update = { blurView ->
                                blurView.updateAppearance(
                                    blurRadiusPx = (tokens.blurRadiusPx * 0.28f).coerceAtLeast(1f),
                                    cornerRadiusPx = blurCornerRadiusPx,
                                    overlayColor = adaptiveColor.toArgb(),
                                    reflection = reflection.value,
                                )
                            },
                            onRelease = { blurView ->
                                BrowserPerformanceTrace.section(
                                    BrowserPerformanceTrace.Phase.BlurRelease,
                                ) {
                                    blurView.releaseBackdrop()
                                }
                            },
                            modifier = Modifier
                                .matchParentSize()
                                .clip(shape)
                                .testTag(BrowserChromeSurfaceTestTags.BackdropBlur),
                        )
                    }
                }
                if (isGlass) {
                    Box(
                        modifier = Modifier.matchParentSize().clip(shape)
                            .background(Brush.verticalGradient(listOf(edgeLight.copy(alpha = 0.13f), Color.Transparent, edgeShade.copy(alpha = 0.07f))))
                            .border(androidx.compose.ui.unit.Dp(0.5f), Brush.linearGradient(listOf(edgeLight, edgeLight.copy(alpha = 0.16f), edgeShade, edgeLight.copy(alpha = 0.42f))), shape)
                            .drawWithContent {
                                drawContent()
                                val point = reflection.value
                                if (point != Offset.Unspecified && point.x.isFinite() && point.y.isFinite() && size.minDimension > 0f) {
                                    val radius = size.minDimension * 1.35f
                                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = if (darkGlass) 0.08f else 0.12f), Color.Transparent), center = point, radius = radius), radius = radius, center = point)
                                }
                            },
                    )
                }
                Box(
                    modifier = Modifier.zIndex(1f),
                ) {
                    content()
                }
            }
        }
    }
}

/** Composed chrome records intent even when Clear creates no BlurView/BlurTarget. */
@Composable
private fun TraceChromeBlurConfiguration(requestsBackdropBlur: Boolean) {
    if (!BuildConfig.ENABLE_PERFORMANCE_DIAGNOSTICS) return
    val identity = remember { Any() }
    DisposableEffect(identity) {
        onDispose { BrowserPerformanceTrace.removeBlurParticipant(identity) }
    }
    SideEffect {
        BrowserPerformanceTrace.updateBlurParticipant(
            identity = identity,
            kind = BrowserBlurTraceState.Kind.Configuration,
            enabled = requestsBackdropBlur,
        )
    }
}

internal fun androidCandyChromeSurfaceRenderer(
    designLanguage: CandyDesignLanguage,
): CandyChromeSurfaceRenderer = when (designLanguage) {
    CandyDesignLanguage.MaterialExpressive -> AndroidCandyChromeSurfaceRenderer
    CandyDesignLanguage.LiquidGlass -> error(
        "Liquid Glass requires the iOS CandyChromeSurfaceRenderer.",
    )
}
