package com.livesub.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 极简低功耗圣诞雪花粒子视图（~30fps，纯 Canvas 零外部依赖）
 * - 浅色主页底：柔和银霜微雪 + 六角冰晶，克制高级
 * - 深色悬浮窗底：纯净柔白微雪，完全不干扰白字字幕阅读
 */
class SnowfallView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Flake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speedY: Float,
        val driftX: Float,
        val phase: Float,
        val swayAmp: Float,
        val alpha: Int,
        val isCrystal: Boolean,
        var rotationDeg: Float,
        val rotSpeed: Float
    )

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val crystalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val flakes = mutableListOf<Flake>()
    private var darkBackground = true
    private var flakeCount = 24
    private var tick = 0f
    private var isRunning = false
    private val density = resources.displayMetrics.density

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isRunning || visibility != VISIBLE) return
            stepFlakes()
            invalidate()
            postDelayed(this, 33L) // ~30fps，极低 CPU/电量占用
        }
    }

    init {
        isClickable = false
        isFocusable = false
        crystalPaint.strokeWidth = 0.9f * density
        applyPalette()
    }

    fun configure(isDarkBackground: Boolean, count: Int) {
        darkBackground = isDarkBackground
        flakeCount = count
        applyPalette()
        if (width > 0 && height > 0) {
            initFlakes(width, height)
        }
        invalidate()
    }

    private fun applyPalette() {
        val baseColor = if (darkBackground) Color.WHITE else Color.rgb(113, 113, 122)
        dotPaint.color = baseColor
        crystalPaint.color = baseColor
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            initFlakes(w, h)
        }
    }

    private fun initFlakes(w: Int, h: Int) {
        flakes.clear()
        val minR = (if (darkBackground) 1.1f else 1.4f) * density
        val maxR = (if (darkBackground) 2.5f else 3.2f) * density
        val minAlpha = if (darkBackground) 62 else 52
        val maxAlpha = if (darkBackground) 168 else 135

        for (i in 0 until flakeCount) {
            flakes.add(
                Flake(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    radius = minR + Random.nextFloat() * (maxR - minR),
                    speedY = (0.38f + Random.nextFloat() * 0.62f) * density,
                    driftX = (Random.nextFloat() - 0.5f) * 0.28f * density,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    swayAmp = (0.18f + Random.nextFloat() * 0.35f) * density,
                    alpha = Random.nextInt(minAlpha, maxAlpha + 1),
                    isCrystal = Random.nextFloat() < 0.30f,
                    rotationDeg = Random.nextFloat() * 180f,
                    rotSpeed = (Random.nextFloat() - 0.5f) * 1.1f
                )
            )
        }
    }

    private fun stepFlakes() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        tick += 0.032f
        val margin = 8f * density
        for (f in flakes) {
            f.y += f.speedY
            f.x += f.driftX + sin((tick + f.phase).toDouble()).toFloat() * f.swayAmp
            f.rotationDeg = (f.rotationDeg + f.rotSpeed) % 360f

            if (f.y > h + margin) {
                f.y = -margin
                f.x = Random.nextFloat() * w
            }
            if (f.x < -margin) f.x = w + margin
            if (f.x > w + margin) f.x = -margin
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || flakes.isEmpty()) return

        for (f in flakes) {
            if (f.isCrystal) {
                crystalPaint.alpha = f.alpha
                val arm = f.radius * 1.45f
                canvas.save()
                canvas.translate(f.x, f.y)
                canvas.rotate(f.rotationDeg)
                for (k in 0 until 3) {
                    canvas.drawLine(-arm, 0f, arm, 0f, crystalPaint)
                    canvas.rotate(60f)
                }
                canvas.restore()
            } else {
                dotPaint.alpha = f.alpha
                canvas.drawCircle(f.x, f.y, f.radius, dotPaint)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) startLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            startLoop()
        } else {
            stopLoop()
        }
    }

    private fun startLoop() {
        if (isRunning) return
        isRunning = true
        removeCallbacks(frameRunnable)
        post(frameRunnable)
    }

    private fun stopLoop() {
        isRunning = false
        removeCallbacks(frameRunnable)
    }
}
