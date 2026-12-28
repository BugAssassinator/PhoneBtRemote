package com.keyboardmouse.bthid.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.keyboardmouse.bthid.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Multi-touch trackpad supporting:
 * - 1-finger drag: relative cursor movement (dx, dy) with sub-pixel accumulation
 * - 1-finger tap: left mouse click
 * - 2-finger vertical drag: vertical scroll wheel events
 * - 2-finger tap: right mouse click (Back on Android TV)
 */
class TrackpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onCursorMove: ((dx: Int, dy: Int) -> Unit)? = null
    var onScroll: ((wheelDelta: Int) -> Unit)? = null
    var onLeftClick: (() -> Unit)? = null
    var onRightClick: (() -> Unit)? = null

    var pointerSensitivity: Float = 1.35f

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val cornerRadius = 20f * density
    private val dotSpacing = 24f * density
    private val scrollStepPx = 20f * density
    private val touchGlowRadius = 56f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.surface_card)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.stroke_subtle)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.trackpad_dot)
        style = Paint.Style.FILL
    }

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 12f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.14f
        isFakeBoldText = true
    }

    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        alpha = 180
        textSize = 12f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val hintTitle = context.getString(R.string.trackpad_hint_title)
    private val hintLines = context.getString(R.string.trackpad_hint_subtitle).split("\n")
    private val glowColor = ContextCompat.getColor(context, R.color.trackpad_glow)
    private val idleBorderColor = ContextCompat.getColor(context, R.color.stroke_subtle)
    private val activeBorderColor = ContextCompat.getColor(context, R.color.stroke_active)

    private val bounds = RectF()
    private val activePoints = mutableListOf<Pair<Float, Float>>()

    // Gesture tracking state
    private var gestureStartTime = 0L
    private var maxPointerCount = 0
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastTwoFingerMidY = 0f
    private var movedPastSlop = false
    private var isTouching = false

    // Sub-pixel / sub-step remainders so slow drags feel smooth
    private var moveRemainderX = 0f
    private var moveRemainderY = 0f
    private var scrollRemainderY = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = borderPaint.strokeWidth
        bounds.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Card background
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, bgPaint)

        // Subtle dot grid inside trackpad surface
        val dotRadius = 1.6f * density
        var y = dotSpacing
        while (y < height - dotSpacing / 2f) {
            var x = dotSpacing
            while (x < width - dotSpacing / 2f) {
                canvas.drawCircle(x, y, dotRadius, dotPaint)
                x += dotSpacing
            }
            y += dotSpacing
        }

        // Center instructional hint
        val centerX = width / 2f
        val centerY = height / 2f - 10f * density
        canvas.drawText(hintTitle, centerX, centerY, titlePaint)
        val lineHeight = 18f * density
        hintLines.forEachIndexed { index, line ->
            canvas.drawText(line, centerX, centerY + (index + 1.5f) * lineHeight, subtitlePaint)
        }

        // Active finger touch glow
        for ((px, py) in activePoints) {
            glowPaint.shader = RadialGradient(
                px, py, touchGlowRadius,
                glowColor, 0x00000000,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(px, py, touchGlowRadius, glowPaint)
        }

        // Outer border (highlights while active)
        borderPaint.color = if (isTouching) activeBorderColor else idleBorderColor
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        updateActivePoints(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                isTouching = true
                gestureStartTime = event.eventTime
                maxPointerCount = 1
                movedPastSlop = false
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                moveRemainderX = 0f
                moveRemainderY = 0f
                scrollRemainderY = 0f
                invalidate()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount > maxPointerCount) {
                    maxPointerCount = event.pointerCount
                }
                if (event.pointerCount == 2) {
                    lastTwoFingerMidY = twoFingerMidY(event)
                    scrollRemainderY = 0f
                }
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && maxPointerCount == 1) {
                    val dxRaw = event.x - lastX
                    val dyRaw = event.y - lastY
                    lastX = event.x
                    lastY = event.y

                    if (!movedPastSlop) {
                        val dist = hypot(event.x - downX, event.y - downY)
                        if (dist > touchSlop) {
                            movedPastSlop = true
                        }
                    }

                    if (movedPastSlop) {
                        val scaledX = dxRaw * pointerSensitivity + moveRemainderX
                        val scaledY = dyRaw * pointerSensitivity + moveRemainderY
                        val sendX = scaledX.toInt()
                        val sendY = scaledY.toInt()
                        moveRemainderX = scaledX - sendX
                        moveRemainderY = scaledY - sendY
                        if (sendX != 0 || sendY != 0) {
                            onCursorMove?.invoke(sendX, sendY)
                        }
                    }
                } else if (event.pointerCount >= 2) {
                    val midY = twoFingerMidY(event)
                    val dy = midY - lastTwoFingerMidY
                    lastTwoFingerMidY = midY

                    if (!movedPastSlop && abs(dy) > touchSlop * 0.5f) {
                        movedPastSlop = true
                    }

                    scrollRemainderY += dy
                    val steps = (scrollRemainderY / scrollStepPx).roundToInt()
                    if (steps != 0) {
                        scrollRemainderY -= steps * scrollStepPx
                        onScroll?.invoke(steps)
                    }
                }
                invalidate()
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // When dropping from 2 fingers back to 1, refresh anchor so cursor doesn't jump
                if (event.pointerCount == 2) {
                    val remainingIndex = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                }
                invalidate()
            }

            MotionEvent.ACTION_UP -> {
                val duration = event.eventTime - gestureStartTime
                if (maxPointerCount == 1 && !movedPastSlop && duration <= SINGLE_TAP_MAX_MS) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onLeftClick?.invoke()
                    performClick()
                } else if (maxPointerCount == 2 && !movedPastSlop && duration <= TWO_FINGER_TAP_MAX_MS) {
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    onRightClick?.invoke()
                }
                resetGestureState()
            }

            MotionEvent.ACTION_CANCEL -> {
                resetGestureState()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun twoFingerMidY(event: MotionEvent): Float {
        return (event.getY(0) + event.getY(1)) / 2f
    }

    private fun updateActivePoints(event: MotionEvent) {
        activePoints.clear()
        if (event.actionMasked != MotionEvent.ACTION_UP &&
            event.actionMasked != MotionEvent.ACTION_CANCEL
        ) {
            val upIndex = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
            for (i in 0 until event.pointerCount) {
                if (i != upIndex) {
                    activePoints.add(event.getX(i) to event.getY(i))
                }
            }
        }
    }

    private fun resetGestureState() {
        isTouching = false
        maxPointerCount = 0
        movedPastSlop = false
        moveRemainderX = 0f
        moveRemainderY = 0f
        scrollRemainderY = 0f
        activePoints.clear()
        invalidate()
    }

    companion object {
        private const val SINGLE_TAP_MAX_MS = 220L
        private const val TWO_FINGER_TAP_MAX_MS = 280L
    }
}
