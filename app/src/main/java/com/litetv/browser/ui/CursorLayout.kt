package com.litetv.browser.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Wraps WebView to provide:
 * 1. Smooth 60fps D-pad virtual cursor with edge auto-scroll.
 * 2. Hold OK (DPAD_CENTER / ENTER) to grab the page and drag/scroll in 4 directions with D-pad.
 *    Supports both:
 *    - Chorded remotes: Hold OK + press D-pad -> release OK to exit.
 *    - Single-key remotes: Long-press OK (>300ms) and release -> stays latched in Grab Mode
 *      so D-pad scrolls the page; press OK or Back once to exit.
 */
class CursorLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var targetWebView: WebView? = null
    var fullscreenTargetView: View? = null

    private val activeTouchTarget: View?
        get() = fullscreenTargetView ?: targetWebView

    var cursorEnabled: Boolean = false
        set(value) {
            field = value
            if (!value) {
                exitGrabMode()
                stopAllDirections()
            }
            invalidate()
        }

    var speedMultiplier: Float = 1.0f
    var grabSpeedMultiplier: Float = 1.0f
    var grabFeatureEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) exitGrabMode()
        }
    var onGrabModeChanged: ((Boolean) -> Unit)? = null
    var onTopEdgeReached: (() -> Unit)? = null

    fun setAccentColor(color: Int) {
        cursorCenterDotPaint.color = color
        grabRingPaint.color = color
        grabFillPaint.color = (color and 0x00FFFFFF) or (0xCC shl 24)
        invalidate()
    }

    private var cursorX: Float = 0f
    private var cursorY: Float = 0f
    private var cursorInitialized = false

    // Active D-pad directions
    private var dirUp = false
    private var dirDown = false
    private var dirLeft = false
    private var dirRight = false

    // Smooth velocity & acceleration
    private var holdFrames = 0
    private var isTicking = false
    private var lastFrameTimeMs = 0L

    // Hold-OK Grab-to-Scroll state
    private var okPressed = false
    private var isGrabMode = false
    private var grabLatched = false
    private var draggedDuringHold = false

    // Synthetic touch-drag state for smooth scrolling on modern web apps (Facebook, news, etc.)
    private var touchDragActive = false
    private var touchDownTime = 0L
    private var touchDragX = 0f
    private var touchDragY = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        if (okPressed && cursorEnabled && grabFeatureEnabled && !isGrabMode) {
            enterGrabMode()
        }
    }

    // Coji-style circular TV pointer paints (zero bitmap allocation)
    private val cursorShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66000000")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55FFFFFF")
        style = Paint.Style.FILL
    }
    private val cursorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }
    private val cursorCenterDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.FILL
    }
    private val grabRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }
    private val grabFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC16A34A")
        style = Paint.Style.FILL
    }
    private val grabDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!cursorEnabled || (!dirUp && !dirDown && !dirLeft && !dirRight)) {
                isTicking = false
                holdFrames = 0
                if (!isGrabMode) endTouchDragStroke()
                return
            }

            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameTimeMs).coerceIn(8L, 48L)) / 16.67f
            lastFrameTimeMs = now
            holdFrames++

            val dxDir = (if (dirRight) 1f else 0f) - (if (dirLeft) 1f else 0f)
            val dyDir = (if (dirDown) 1f else 0f) - (if (dirUp) 1f else 0f)

            if (isGrabMode) {
                if (okPressed) draggedDuringHold = true
                val scrollSpeed = (BASE_GRAB_SPEED + (holdFrames.coerceAtMost(35) * 0.45f)) * grabSpeedMultiplier * dt
                performGrabDrag(dxDir * scrollSpeed, dyDir * scrollSpeed)
            } else {
                val cursorSpeed = (BASE_CURSOR_SPEED + (holdFrames.coerceAtMost(30) * 0.55f)) * speedMultiplier * dt
                moveCursor(dxDir * cursorSpeed, dyDir * cursorSpeed)
            }

            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!cursorInitialized && w > 0 && h > 0) {
            cursorX = w / 2f
            cursorY = h / 2f
            cursorInitialized = true
        } else if (w > 0 && h > 0) {
            cursorX = cursorX.coerceIn(0f, w.toFloat())
            cursorY = cursorY.coerceIn(0f, h.toFloat())
        }
    }

    fun isInGrabMode(): Boolean = isGrabMode

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (!cursorEnabled) return false

        val keyCode = event.keyCode
        val action = event.action

        // Back key exits latched grab mode first
        if (keyCode == KeyEvent.KEYCODE_BACK && isGrabMode) {
            if (action == KeyEvent.ACTION_UP) {
                exitGrabMode()
            }
            return true
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> return handleDirectionKey(action) { dirUp = it }
            KeyEvent.KEYCODE_DPAD_DOWN -> return handleDirectionKey(action) { dirDown = it }
            KeyEvent.KEYCODE_DPAD_LEFT -> return handleDirectionKey(action) { dirLeft = it }
            KeyEvent.KEYCODE_DPAD_RIGHT -> return handleDirectionKey(action) { dirRight = it }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount == 0) {
                        if (isGrabMode && grabLatched) {
                            // Single tap OK exits latched grab mode
                            exitGrabMode()
                            return true
                        }
                        okPressed = true
                        draggedDuringHold = false
                        handler.removeCallbacks(longPressRunnable)
                        handler.postDelayed(longPressRunnable, HOLD_OK_THRESHOLD_MS)
                    }
                    return true
                } else if (action == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(longPressRunnable)
                    val wasPressed = okPressed
                    okPressed = false
                    if (!wasPressed) return true

                    if (isGrabMode) {
                        if (draggedDuringHold) {
                            // Chorded hold-OK + D-pad finished -> release OK exits grab mode
                            exitGrabMode()
                        } else {
                            // Long-pressed OK without D-pad -> latch grab mode for single-key remotes
                            grabLatched = true
                        }
                    } else {
                        // Normal short click at cursor position
                        dispatchTapAtCursor()
                    }
                    return true
                }
            }
        }
        return false
    }

    private inline fun handleDirectionKey(action: Int, setter: (Boolean) -> Unit): Boolean {
        if (action == KeyEvent.ACTION_DOWN) {
            setter(true)
            startTickingIfNeeded()
            return true
        } else if (action == KeyEvent.ACTION_UP) {
            setter(false)
            if (!isGrabMode && !dirUp && !dirDown && !dirLeft && !dirRight) {
                endTouchDragStroke()
            }
            return true
        }
        return false
    }

    private fun startTickingIfNeeded() {
        if (!isTicking) {
            isTicking = true
            holdFrames = 0
            lastFrameTimeMs = SystemClock.uptimeMillis()
            postOnAnimation(frameRunnable)
        }
    }

    private fun stopAllDirections() {
        dirUp = false
        dirDown = false
        dirLeft = false
        dirRight = false
        isTicking = false
        holdFrames = 0
        endTouchDragStroke()
    }

    private fun enterGrabMode() {
        isGrabMode = true
        grabLatched = false
        beginFingerHoldAtCursor()
        onGrabModeChanged?.invoke(true)
        invalidate()
    }

    private fun beginFingerHoldAtCursor() {
        val target = activeTouchTarget ?: return
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        if (w <= 0f || h <= 0f || touchDragActive) return

        val now = SystemClock.uptimeMillis()
        touchDownTime = now
        touchDragX = cursorX.coerceIn(48f, (w - 48f).coerceAtLeast(48f))
        touchDragY = cursorY.coerceIn(48f, (h - 48f).coerceAtLeast(48f))
        val downEvent = MotionEvent.obtain(
            touchDownTime, now, MotionEvent.ACTION_DOWN, touchDragX, touchDragY, 0
        ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        target.dispatchTouchEvent(downEvent)
        downEvent.recycle()
        touchDragActive = true
    }

    fun exitGrabMode() {
        if (!isGrabMode && !grabLatched) return
        isGrabMode = false
        grabLatched = false
        draggedDuringHold = false
        endTouchDragStroke()
        onGrabModeChanged?.invoke(false)
        invalidate()
    }

    private fun moveCursor(dx: Float, dy: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val nextX = (cursorX + dx).coerceIn(0f, w)
        val nextY = (cursorY + dy).coerceIn(0f, h)

        // Auto-scroll when pushing against top/bottom screen edge (only when not in fullscreen video)
        if (fullscreenTargetView == null) {
            val edgeMargin = 28f
            if (dy > 0 && nextY >= h - edgeMargin) {
                targetWebView?.scrollBy(0, (dy * 1.4f).toInt())
            } else if (dy < 0 && nextY <= edgeMargin) {
                val webView = targetWebView
                if (webView != null && webView.scrollY > 0) {
                    webView.scrollBy(0, (dy * 1.4f).toInt())
                } else if (abs(dy) > 2f && holdFrames > 8) {
                    onTopEdgeReached?.invoke()
                }
            }
        }

        cursorX = nextX
        cursorY = nextY
    }

    /**
     * Simulates natural touch dragging on the WebView so inner scrollable containers
     * (like Facebook feed, comments, news articles) scroll smoothly in all 4 directions.
     */
    private fun performGrabDrag(scrollDx: Float, scrollDy: Float) {
        val target = activeTouchTarget ?: return
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        if (!touchDragActive) {
            touchDownTime = now
            touchDragX = w / 2f
            touchDragY = h / 2f
            val downEvent = MotionEvent.obtain(
                touchDownTime, now, MotionEvent.ACTION_DOWN, touchDragX, touchDragY, 0
            ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            target.dispatchTouchEvent(downEvent)
            downEvent.recycle()
            touchDragActive = true
        }

        // Pressing D-pad DOWN scrolls page down -> finger drags UP (negative Y)
        touchDragX -= scrollDx
        touchDragY -= scrollDy

        val moveEvent = MotionEvent.obtain(
            touchDownTime, now, MotionEvent.ACTION_MOVE, touchDragX, touchDragY, 0
        ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        target.dispatchTouchEvent(moveEvent)
        moveEvent.recycle()

        // If synthetic finger nears target bounds, seamlessly lift and re-anchor at center
        val safeMargin = 96f
        if (touchDragX < safeMargin || touchDragX > w - safeMargin ||
            touchDragY < safeMargin || touchDragY > h - safeMargin
        ) {
            endTouchDragStroke()
        }
    }

    private fun endTouchDragStroke() {
        if (!touchDragActive) return
        val target = activeTouchTarget
        if (target != null) {
            val now = SystemClock.uptimeMillis()
            val upEvent = MotionEvent.obtain(
                touchDownTime, now, MotionEvent.ACTION_UP, touchDragX, touchDragY, 0
            ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            target.dispatchTouchEvent(upEvent)
            upEvent.recycle()
        }
        touchDragActive = false
    }

    private fun dispatchTapAtCursor() {
        val target = activeTouchTarget ?: return
        val x = cursorX.coerceIn(0f, target.width.toFloat())
        val y = cursorY.coerceIn(0f, target.height.toFloat())
        val downTime = SystemClock.uptimeMillis()

        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        val up = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        target.dispatchTouchEvent(down)
        target.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!cursorEnabled || !cursorInitialized) return

        val density = resources.displayMetrics.density
        if (isGrabMode) {
            // Draw Grab / Pan indicator (Coji green ring + 4 directional dots)
            val radius = 19f * density
            canvas.drawCircle(cursorX, cursorY, radius, grabFillPaint)
            canvas.drawCircle(cursorX, cursorY, radius, grabRingPaint)

            val dotOffset = 10.5f * density
            val dotRadius = 2.6f * density
            canvas.drawCircle(cursorX, cursorY - dotOffset, dotRadius, grabDotPaint)
            canvas.drawCircle(cursorX, cursorY + dotOffset, dotRadius, grabDotPaint)
            canvas.drawCircle(cursorX - dotOffset, cursorY, dotRadius, grabDotPaint)
            canvas.drawCircle(cursorX + dotOffset, cursorY, dotRadius, grabDotPaint)
            canvas.drawCircle(cursorX, cursorY, 3.2f * density, grabDotPaint)
        } else {
            // Draw Coji-style circular translucent TV cursor
            val radius = (if (okPressed) 12.5f else 15f) * density
            canvas.drawCircle(cursorX, cursorY, radius + 1.5f * density, cursorShadowPaint)
            canvas.drawCircle(cursorX, cursorY, radius, cursorFillPaint)
            canvas.drawCircle(cursorX, cursorY, radius, cursorRingPaint)
            canvas.drawCircle(cursorX, cursorY, 3.2f * density, cursorCenterDotPaint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(longPressRunnable)
        stopAllDirections()
    }

    companion object {
        private const val HOLD_OK_THRESHOLD_MS = 280L
        private const val BASE_CURSOR_SPEED = 9.5f
        private const val BASE_GRAB_SPEED = 14.0f
    }
}
