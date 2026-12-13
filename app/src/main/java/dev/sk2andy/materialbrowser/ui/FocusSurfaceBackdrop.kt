package dev.sk2andy.materialbrowser.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** UI-thread signals keyed by actual Gecko surface. Navigation invalidates pixels. */
internal object FocusGlassFrameSignals {
    private class State {
        var ready = false
        val listeners = mutableSetOf<(Boolean) -> Unit>()
    }
    private val states = WeakHashMap<SurfaceView, State>()
    fun register(surface: SurfaceView) { states.getOrPut(surface) { State() } }
    fun contains(surface: SurfaceView): Boolean = states.containsKey(surface)
    fun ready(surface: SurfaceView): Boolean = states[surface]?.ready == true
    fun listen(surface: SurfaceView, listener: (Boolean) -> Unit) { states[surface]?.listeners?.add(listener) }
    fun unlisten(surface: SurfaceView, listener: (Boolean) -> Unit) { states[surface]?.listeners?.remove(listener) }
    fun publish(surface: SurfaceView, ready: Boolean? = null) {
        val state = states[surface] ?: return
        if (ready != null) state.ready = ready
        state.listeners.toList().forEach { it(state.ready) }
    }
}

/** Region-only capture of Gecko's separate SurfaceView, with no idle loop or disk storage. */
@RequiresApi(33)
internal class FocusSurfaceBackdrop(
    private val owner: View,
    private val root: View,
    private val modeChanged: (Boolean) -> Unit,
) {
    private data class Geometry(val x: Int, val y: Int, val w: Int, val h: Int, val sw: Int, val sh: Int)
    private data class Frame(val bitmap: Bitmap, val rect: Rect, val sw: Int, val sh: Int)
    private val main = Handler(Looper.getMainLooper())
    private val density = owner.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var surface: SurfaceView? = null
    private var observer: ViewTreeObserver? = null
    private var geometry: Geometry? = null
    private var frame: Frame? = null
    private var spare: Bitmap? = null
    private var bitmapShader: BitmapShader? = null
    private var bitmapForShader: Bitmap? = null
    private var lens: FocusGlassOptics? = null
    private var lensWidth = 0
    private var lensHeight = 0
    private var lensCorner = -1f
    private var pending = false
    private var dirty = false
    private var scheduled = false
    private var active = false
    private var epoch = 0L
    private var lastCopy = -100L
    private var retries = 0
    private val work = Runnable { scheduled = false; capture() }
    private val signal: (Boolean) -> Unit = { ready -> if (ready) requestFrame() else clearFrame() }
    private val preDraw = ViewTreeObserver.OnPreDrawListener { sync(); true }
    val hasSurface: Boolean get() = surface != null
    fun start() {
        if (active) return
        active = true
        observer = owner.viewTreeObserver.also { it.addOnPreDrawListener(preDraw) }
        sync()
    }
    fun stop() {
        active = false
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observer = null
        surface?.let { FocusGlassFrameSignals.unlisten(it, signal) }
        surface = null
        geometry = null
        clearFrame()
    }
    private fun findSurface(v: View): SurfaceView? {
        if (!v.isShown || v.alpha <= 0.01f) return null
        if (v is SurfaceView && FocusGlassFrameSignals.contains(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            findSurface(v.getChildAt(i))?.let { return it }
        }
        return null
    }
    private fun powerSaving(): Boolean =
        owner.context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    private fun measure(s: SurfaceView): Geometry? {
        if (!owner.isShown || !s.isShown || !s.holder.surface.isValid ||
            owner.width <= 0 || owner.height <= 0 || s.width <= 0 || s.height <= 0) return null
        val a = IntArray(2)
        val b = IntArray(2)
        owner.getLocationInWindow(a)
        s.getLocationInWindow(b)
        return Geometry(a[0]-b[0], a[1]-b[1], owner.width, owner.height, s.width, s.height)
    }
    private fun sync() {
        if (!active) return
        val next = findSurface(root)
        if (surface !== next) {
            surface?.let { FocusGlassFrameSignals.unlisten(it, signal) }
            clearFrame()
            surface = next
            geometry = null
            next?.let { FocusGlassFrameSignals.listen(it, signal) }
            modeChanged(next != null)
        }
        val s = surface ?: return
        val g = measure(s)
        if (g == null || powerSaving() || !FocusGlassFrameSignals.ready(s)) {
            if (frame != null || dirty || scheduled || pending) clearFrame()
            geometry = null
            return
        }
        if (g != geometry) { geometry = g; requestFrame() }
    }
    private fun clearFrame() {
        epoch++
        dirty = false
        scheduled = false
        retries = 0
        main.removeCallbacks(work)
        frame = null
        spare = null
        bitmapForShader = null
        bitmapShader = null
        lens = null
        paint.shader = null
        owner.invalidate()
    }
    private fun requestFrame() {
        if (!active || powerSaving()) return
        dirty = true
        if (pending || scheduled) return
        scheduled = true
        val delay = (34L - (SystemClock.uptimeMillis() - lastCopy)).coerceAtLeast(0L)
        main.postDelayed(work, delay)
    }
    private fun capture() {
        if (!active || !dirty || pending || powerSaving()) return
        dirty = false
        val s = surface ?: return
        if (!FocusGlassFrameSignals.ready(s)) return
        val g = measure(s) ?: return
        val visible = Rect(g.x, g.y, g.x+g.w, g.y+g.h)
        if (!visible.intersect(0, 0, g.sw, g.sh)) return
        val pad = (24f * density).roundToInt()
        val rect = Rect((visible.left-pad).coerceAtLeast(0), (visible.top-pad).coerceAtLeast(0),
            (visible.right+pad).coerceAtMost(g.sw), (visible.bottom+pad).coerceAtMost(g.sh))
        val buffer = s.holder.surfaceFrame
        val sx = buffer.width().toFloat()/g.sw
        val sy = buffer.height().toFloat()/g.sh
        if (sx <= 0f || sy <= 0f) return
        val src = Rect((rect.left*sx).roundToInt(), (rect.top*sy).roundToInt(),
            (rect.right*sx).roundToInt(), (rect.bottom*sy).roundToInt())
        if (src.isEmpty) return
        val scale = minOf(1f, 768f/rect.width(), 512f/rect.height())
        val w = (rect.width()*scale).roundToInt().coerceAtLeast(1)
        val h = (rect.height()*scale).roundToInt().coerceAtLeast(1)
        val bitmap = spare?.takeIf { it.width == w && it.height == h }
            ?: runCatching { Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
        spare = null
        val requestEpoch = epoch
        lastCopy = SystemClock.uptimeMillis()
        pending = true
        try {
            PixelCopy.request(s, src, bitmap, { result ->
                pending = false
                if (active && requestEpoch == epoch && surface === s &&
                    FocusGlassFrameSignals.ready(s) && !powerSaving() && result == PixelCopy.SUCCESS) {
                    spare = frame?.bitmap
                    frame = Frame(bitmap, rect, g.sw, g.sh)
                    retries = 0
                    owner.invalidate()
                } else if (active && requestEpoch == epoch && surface === s) {
                    frame = null
                    bitmapForShader = null
                    bitmapShader = null
                    lens = null
                    paint.shader = null
                    owner.invalidate()
                    if (result == PixelCopy.ERROR_SOURCE_NO_DATA && retries++ < 2) dirty = true
                }
                if (dirty) requestFrame()
            }, main)
        } catch (_: IllegalArgumentException) {
            pending = false
            clearFrame()
        }
    }
    fun draw(canvas: Canvas, corner: Float, overlay: Int, touchX: Float, touchY: Float, pressed: Boolean) {
        val s = surface
        val g = s?.let(::measure)
        val f = frame
        tint.color = overlay
        if (canvas.isHardwareAccelerated && s != null && g != null && f != null &&
            f.sw == g.sw && f.sh == g.sh && !powerSaving() && FocusGlassFrameSignals.ready(s)) {
            val dst = Rect(f.rect).apply { offset(-g.x, -g.y) }
            if (dst.right > 0 && dst.bottom > 0 && dst.left < owner.width && dst.top < owner.height) {
                runCatching {
                    val optics = lens?.takeIf { lensWidth == owner.width && lensHeight == owner.height && lensCorner == corner }
                        ?: FocusGlassOptics(owner.width, owner.height, corner, density).also {
                            lens = it; lensWidth = owner.width; lensHeight = owner.height; lensCorner = corner
                        }
                    val input = bitmapShader?.takeIf { bitmapForShader === f.bitmap }
                        ?: BitmapShader(f.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                            bitmapShader = it; bitmapForShader = f.bitmap
                        }
                    val matrix = Matrix().apply {
                        setScale(dst.width().toFloat()/f.bitmap.width, dst.height().toFloat()/f.bitmap.height)
                        postTranslate(dst.left.toFloat(), dst.top.toFloat())
                    }
                    input.setLocalMatrix(matrix)
                    optics.shader.setInputShader("backdrop", input)
                    optics.shader.setFloatUniform("sampleMin", dst.left+0.5f, dst.top+0.5f)
                    optics.shader.setFloatUniform("sampleMax", dst.right-0.5f, dst.bottom-0.5f)
                    optics.shader.setFloatUniform("soften", 1.15f*density)
                    optics.setTouch(touchX, touchY, pressed)
                    paint.shader = optics.shader
                    val save = canvas.save()
                    try {
                        canvas.clipRect(dst)
                        canvas.drawRect(0f,0f,owner.width.toFloat(),owner.height.toFloat(),paint)
                    } finally { canvas.restoreToCount(save) }
                }.onFailure { lens = null; paint.shader = null }
            }
        }
        canvas.drawRect(0f,0f,owner.width.toFloat(),owner.height.toFloat(),tint)
    }
}
