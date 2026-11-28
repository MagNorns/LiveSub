package com.livesub.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.livesub.databinding.LayoutFloatingOverlayBinding
import android.view.ContextThemeWrapper
import android.widget.Toast
import com.livesub.R
import kotlin.math.abs

/**
 * 极简悬浮字幕条管理器
 * 基于 WindowManager 与 TYPE_APPLICATION_OVERLAY
 * 包含 FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_NO_LIMITS，不抢占焦点
 * 支持拖动、双语/单语切换、字号与透明度调节、关闭按键以及错误提示
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onCloseClicked: () -> Unit
) {

    companion object {
        private const val TAG = "FloatingOverlay"
        private const val CLICK_DRAG_TOLERANCE = 10f
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var binding: LayoutFloatingOverlayBinding? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private var previousDisplay: String? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(fontSizeSp: Int, opacityPercent: Int) {
        if (isAttached) return

        try {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_LiveSub)
            binding = LayoutFloatingOverlayBinding.inflate(LayoutInflater.from(themedContext))
            val view = binding?.root ?: return

        val params = WindowManager.LayoutParams().apply {
            width = WindowManager.LayoutParams.WRAP_CONTENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
            type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 200
        }
        layoutParams = params

        // 样式初始化
        applyStyles(fontSizeSp, opacityPercent)

        // 拖动监听
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > CLICK_DRAG_TOLERANCE || abs(dy) > CLICK_DRAG_TOLERANCE) {
                        isDragging = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    if (isAttached) {
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (e: Exception) {
                            Log.e(TAG, "更新浮窗位置异常: ${e.message}")
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    true
                }
                else -> false
            }
        }

        // 关闭按钮
        binding?.btnClose?.setOnClickListener {
            onCloseClicked()
        }

            try {
                windowManager.addView(view, params)
                isAttached = true
            } catch (e: Exception) {
                Log.e(TAG, "悬浮窗添加到 WindowManager 失败: ${e.message}", e)
                mainHandler.post {
                    Toast.makeText(context, "悬浮窗显示失败: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "初始化悬浮窗布局失败: ${e.message}", e)
            mainHandler.post {
                Toast.makeText(context, "浮窗加载异常: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun applyStyles(fontSizeSp: Int, opacityPercent: Int) {
        val b = binding ?: return
        mainHandler.post {
            // 背景透明度 (20% - 90%)
            val clampedOpacity = opacityPercent.coerceIn(20, 90)
            val alpha = (clampedOpacity / 100f * 255).toInt()
            b.overlayContainer.background?.mutate()?.alpha = alpha

            // 字号设置
            b.tvCurrentSubtitle.textSize = fontSizeSp.toFloat()
            b.tvPreviousSubtitle.textSize = (fontSizeSp - 3).coerceAtLeast(11).toFloat()
        }
    }

    /**
     * 更新字幕展示（最新 2 句）
     */
    fun updateSubtitle(currentText: String, isBilingual: Boolean, originalText: String? = null) {
        val b = binding ?: return
        mainHandler.post {
            // 清理错误提示
            b.tvErrorIndicator.visibility = View.GONE
            b.tvStatus.text = "LiveSub 实时转写中"

            val displayText = if (isBilingual && !originalText.isNullOrBlank()) {
                "${originalText}\n${currentText}"
            } else {
                currentText
            }

            // 滚动轮播：若已有上一句，则显示在上一句位置
            if (!previousDisplay.isNullOrBlank()) {
                b.tvPreviousSubtitle.text = previousDisplay
                b.tvPreviousSubtitle.visibility = View.VISIBLE
            }

            b.tvCurrentSubtitle.text = displayText
            previousDisplay = displayText
        }
    }

    /**
     * 显示简短错误码（不闪退，状态提示）
     */
    fun showError(errorMessage: String) {
        val b = binding ?: return
        mainHandler.post {
            b.tvErrorIndicator.text = errorMessage
            b.tvErrorIndicator.visibility = View.VISIBLE
            b.tvStatus.text = "LiveSub [异常]"
        }
    }

    fun hide() {
        if (!isAttached) return
        val view = binding?.root
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (e: Exception) {
                Log.e(TAG, "移除悬浮窗异常: ${e.message}")
            }
        }
        isAttached = false
        binding = null
    }
}
