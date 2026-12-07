package com.livesub.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.livesub.R
import com.livesub.databinding.LayoutFloatingOverlayBinding
import com.livesub.util.PreferencesHelper

/**
 * 升级版悬浮字幕条管理器
 * 特性：
 * 1. 中部 ScrollView 支持手指上下滑动回看本场历史字幕（自动贴底，上翻不抢滚）
 * 2. 顶部栏 & 底部留白区支持单指自由拖动浮窗位置
 * 3. 左下角手柄支持自由拖大/拖小窗口，并持久化记忆尺寸
 * 4. 右下角支持一键暂停/继续翻译（省费）
 * 5. 右上角支持一键关闭
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onCloseClicked: () -> Unit,
    private val onPauseToggled: (Boolean) -> Unit,
    private val onAudioSourceToggled: ((Boolean) -> Unit)? = null
) {

    companion object {
        private const val TAG = "FloatingOverlay"
        private const val MAX_HISTORY_ITEMS = 200
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = PreferencesHelper(context)

    private var binding: LayoutFloatingOverlayBinding? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var isPaused = false
    private var isUsingMic = false
    private var currentFontSizeSp = 16
    private var engineLabel = "LiveSub"
    private var isEnglishUi = false

    private val subtitleViews = mutableListOf<TextView>()

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    private fun pxToDp(px: Int): Int {
        return (px / context.resources.displayMetrics.density).toInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        fontSizeSp: Int,
        opacityPercent: Int,
        engineDisplayName: String = "LiveSub",
        englishUi: Boolean = false,
        initialUseMic: Boolean = false,
        canSwitchSource: Boolean = false
    ) {
        if (isAttached) return
        currentFontSizeSp = fontSizeSp
        engineLabel = engineDisplayName
        isEnglishUi = englishUi
        isUsingMic = initialUseMic

        try {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_LiveSub)
            binding = LayoutFloatingOverlayBinding.inflate(LayoutInflater.from(themedContext))
            val view = binding?.root ?: return

            val displayMetrics = context.resources.displayMetrics
            val screenWidth = displayMetrics.widthPixels
            val screenHeight = displayMetrics.heightPixels

            val savedWidthPx = dpToPx(prefs.overlayWidthDp).coerceIn(dpToPx(220), screenWidth - dpToPx(16))
            val savedHeightPx = dpToPx(prefs.overlayHeightDp).coerceIn(dpToPx(140), (screenHeight * 0.7f).toInt())

            val params = WindowManager.LayoutParams().apply {
                width = savedWidthPx
                height = savedHeightPx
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
                x = ((screenWidth - savedWidthPx) / 2).coerceAtLeast(16)
                y = dpToPx(90)
            }
            layoutParams = params

            applyStyles(fontSizeSp, opacityPercent)
            binding?.overlaySnowView?.apply {
                configure(isDarkBackground = true, count = 22)
                visibility = if (prefs.christmasSnowEnabled) View.VISIBLE else View.GONE
            }
            binding?.tvStatus?.text = liveHeaderText()
            if (isEnglishUi) {
                binding?.tvPlaceholder?.text = "Listening for live speech..."
            }

            // 1. 顶部栏 & 底部留白区：拖动移动浮窗位置
            val dragListener = createDragTouchListener(view, params)
            binding?.headerDragBar?.setOnTouchListener(dragListener)
            binding?.footerDragSpacer?.setOnTouchListener(dragListener)

            // 2. 左下角手柄：拖动缩放窗口大小（右边界固定，向左拉变宽、向下拉变高）
            binding?.btnResize?.setOnTouchListener(createBottomLeftResizeListener(view, params, screenWidth, screenHeight))

            // 3. 右上角：关闭按钮
            binding?.btnClose?.setOnClickListener {
                onCloseClicked()
            }

            // 4. 右下角：内录 ⇄ 麦克风 极简黑白线性图标胶囊
            binding?.btnSourceToggle?.let { pill ->
                val pillBg = GradientDrawable().apply {
                    cornerRadius = dpToPx(11).toFloat()
                    setColor(Color.parseColor("#26FFFFFF"))
                    setStroke(dpToPx(1) / 2, Color.parseColor("#2EFFFFFF"))
                }
                pill.background = pillBg
                pill.compoundDrawablePadding = dpToPx(4)
                if (canSwitchSource) {
                    pill.visibility = View.VISIBLE
                    applySourcePillUi(pill, isUsingMic)
                    pill.setOnClickListener {
                        isUsingMic = !isUsingMic
                        applySourcePillUi(pill, isUsingMic)
                        onAudioSourceToggled?.invoke(isUsingMic)
                    }
                } else {
                    pill.visibility = View.GONE
                }
            }

            // 5. 右下角：暂停 / 继续按钮
            binding?.btnPauseResume?.setOnClickListener {
                isPaused = !isPaused
                updatePauseUi()
                onPauseToggled(isPaused)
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

    @SuppressLint("ClickableViewAccessibility")
    private fun createDragTouchListener(
        rootView: View,
        params: WindowManager.LayoutParams
    ): View.OnTouchListener {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        return View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    safeUpdateLayout(rootView, params)
                    true
                }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBottomLeftResizeListener(
        rootView: View,
        params: WindowManager.LayoutParams,
        screenWidth: Int,
        screenHeight: Int
    ): View.OnTouchListener {
        var initialWidth = 0
        var initialHeight = 0
        var initialX = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        val minWidth = dpToPx(220)
        val maxWidth = screenWidth - dpToPx(16)
        val minHeight = dpToPx(130)
        val maxHeight = (screenHeight * 0.75f).toInt()

        return View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialWidth = params.width
                    initialHeight = params.height
                    initialX = params.x
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()

                    // 左下角拖动：向左拖动(dx < 0)宽度增加且 x 左移；向下拖动(dy > 0)高度增加
                    val targetWidth = (initialWidth - dx).coerceIn(minWidth, maxWidth)
                    val actualWidthDelta = targetWidth - initialWidth
                    val targetHeight = (initialHeight + dy).coerceIn(minHeight, maxHeight)

                    params.width = targetWidth
                    params.x = initialX - actualWidthDelta
                    params.height = targetHeight
                    safeUpdateLayout(rootView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.overlayWidthDp = pxToDp(params.width)
                    prefs.overlayHeightDp = pxToDp(params.height)
                    true
                }
                else -> false
            }
        }
    }

    private fun safeUpdateLayout(view: View, params: WindowManager.LayoutParams) {
        if (!isAttached) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: Exception) {
            Log.e(TAG, "更新浮窗布局异常: ${e.message}")
        }
    }

    private fun liveHeaderText(): String {
        return if (isEnglishUi) "● $engineLabel · Live" else "● $engineLabel · 实时转写"
    }

    private fun pausedHeaderText(): String {
        return if (isEnglishUi) "⏸ $engineLabel · Paused" else "⏸ $engineLabel · 已暂停"
    }

    private fun applySourcePillUi(pill: TextView, mic: Boolean) {
        pill.text = if (isEnglishUi) {
            if (mic) "MIC" else "SYS"
        } else {
            if (mic) "麦克风" else "内录"
        }
        val iconRes = if (mic) R.drawable.ic_source_mic else R.drawable.ic_source_sys
        pill.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0)
    }

    private fun updatePauseUi() {
        val b = binding ?: return
        mainHandler.post {
            if (isPaused) {
                b.btnPauseResume.setImageResource(R.drawable.ic_play)
                b.tvStatus.text = pausedHeaderText()
            } else {
                b.btnPauseResume.setImageResource(R.drawable.ic_pause)
                b.tvStatus.text = liveHeaderText()
            }
        }
    }

    fun applyStyles(fontSizeSp: Int, opacityPercent: Int) {
        currentFontSizeSp = fontSizeSp
        val b = binding ?: return
        mainHandler.post {
            val clampedOpacity = opacityPercent.coerceIn(20, 90)
            val alpha = (clampedOpacity / 100f * 255).toInt()
            b.overlayContainer.background?.mutate()?.alpha = alpha
            b.tvPlaceholder.textSize = fontSizeSp.toFloat()
        }
    }

    /**
     * 追加一条新字幕到可滚动历史区
     */
    fun updateSubtitle(currentText: String, isBilingual: Boolean, originalText: String? = null) {
        val b = binding ?: return
        mainHandler.post {
            b.tvErrorIndicator.visibility = View.GONE
            if (!isPaused) {
                b.tvStatus.text = liveHeaderText()
            }

            // 移除占位提示
            if (b.tvPlaceholder.visibility == View.VISIBLE) {
                b.tvPlaceholder.visibility = View.GONE
            }

            // 判断用户当前是否停留在底部附近（若是则追加后自动滚底，若正在上翻历史则不打断）
            val scrollView = b.scrollHistory
            val childHeight = b.llSubtitleList.height
            val scrollBottom = scrollView.scrollY + scrollView.height
            val isNearBottom = childHeight <= scrollView.height || (childHeight - scrollBottom) < dpToPx(60)

            // 将之前的最新一句淡化为历史样式
            subtitleViews.lastOrNull()?.let { prev ->
                prev.setTextColor(Color.parseColor("#B0E0E0E0"))
                prev.setTypeface(null, Typeface.NORMAL)
                prev.textSize = (currentFontSizeSp - 2).coerceAtLeast(11).toFloat()
            }

            val displayText = if (isBilingual && !originalText.isNullOrBlank()) {
                "${originalText}\n${currentText}"
            } else {
                currentText
            }

            val tv = TextView(b.root.context).apply {
                text = displayText
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                textSize = currentFontSizeSp.toFloat()
                setLineSpacing(4f, 1.0f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (subtitleViews.isEmpty()) 0 else dpToPx(8)
                }
            }

            b.llSubtitleList.addView(tv)
            subtitleViews.add(tv)

            // 限制内存中的浮窗历史条目上限
            if (subtitleViews.size > MAX_HISTORY_ITEMS) {
                val oldest = subtitleViews.removeAt(0)
                b.llSubtitleList.removeView(oldest)
            }

            if (isNearBottom) {
                scrollView.post {
                    scrollView.fullScroll(View.FOCUS_DOWN)
                }
            }
        }
    }

    fun updateStatus(statusText: String) {
        val b = binding ?: return
        mainHandler.post {
            if (!isPaused) {
                b.tvStatus.text = "● $engineLabel · $statusText"
            }
        }
    }

    fun showError(errorMessage: String) {
        val b = binding ?: return
        mainHandler.post {
            b.tvErrorIndicator.text = errorMessage
            b.tvErrorIndicator.visibility = View.VISIBLE
            b.tvStatus.text = if (isEnglishUi) "⚠ $engineLabel · Error" else "⚠ $engineLabel · 异常"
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
        subtitleViews.clear()
        binding = null
    }
}
