package app.bleapp.service

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import app.bleapp.MainActivity
import app.bleapp.ble.CallPhase
import app.bleapp.ble.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.hypot

object CallOverlayBridge {
    val minimized = MutableStateFlow(false)
}

object CallOverlayController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var timerView: TextView? = null
    private var subView: TextView? = null
    private var avatarView: TextView? = null
    private var snapAnimator: ValueAnimator? = null
    private var currentPeerName: String = ""
    private var currentPhase: CallPhase = CallPhase.ACTIVE
    private var currentConnectedAt: Long? = null
    private var currentMuted: Boolean = false

    private val ticker = object : Runnable {
        override fun run() {
            if (bubbleView == null) return
            updateTexts()
            mainHandler.postDelayed(this, 500L)
        }
    }

    fun canDraw(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun update(context: Context, show: Boolean, peerName: String, call: CallState?) {
        if (!show || call == null || !canDraw(context)) {
            hide()
            return
        }
        currentPeerName = peerName
        currentPhase = call.phase
        currentConnectedAt = call.connectedAt
        currentMuted = call.muted
        if (bubbleView != null) {
            updateTexts()
            return
        }
        runCatching { createBubble(context) }
            .onFailure { hide() }
    }

    fun hide() {
        mainHandler.removeCallbacks(ticker)
        snapAnimator?.cancel()
        snapAnimator = null
        bubbleView?.let { v -> runCatching { windowManager?.removeView(v) } }
        bubbleView = null
        timerView = null
        subView = null
        avatarView = null
        windowManager = null
    }

    private fun updateTexts() {
        val seconds = (((currentConnectedAt ?: System.currentTimeMillis()).let { System.currentTimeMillis() - it }) / 1000).coerceAtLeast(0)
        timerView?.text = when (currentPhase) {
            CallPhase.ACTIVE -> "%02d:%02d".format(seconds / 60, seconds % 60)
            CallPhase.OUTGOING -> "呼叫中"
            CallPhase.INCOMING -> "来电中"
        }
        subView?.text = when {
            currentMuted -> "已静音"
            currentPhase == CallPhase.ACTIVE -> "通话中"
            else -> "语音通话"
        }
        subView?.setTextColor(if (currentMuted) Color.parseColor("#FBBF24") else Color.parseColor("#93C5FD"))
        avatarView?.text = currentPeerName.trim().take(1).ifEmpty { "友" }
    }

    @Suppress("DEPRECATION")
    private fun createBubble(appContext: Context) {
        val wm = appContext.getSystemService(WindowManager::class.java) ?: return
        val density = appContext.resources.displayMetrics.density
        fun Int.dp(): Int = (this * density).toInt()

        val screenWidth = appContext.resources.displayMetrics.widthPixels
        val screenHeight = appContext.resources.displayMetrics.heightPixels
        val bubbleW = 118.dp()
        val bubbleH = 52.dp()
        val margin = 10.dp()
        val statusBarRes = appContext.resources.getIdentifier("status_bar_height", "dimen", "android")
        val topInset = if (statusBarRes > 0) appContext.resources.getDimensionPixelSize(statusBarRes) else 24.dp()
        val minX = margin
        val maxX = (screenWidth - bubbleW - margin).coerceAtLeast(minX)
        val minY = topInset + margin
        val maxY = (screenHeight - bubbleH - margin * 3).coerceAtLeast(minY)

        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dp(), 0, 10.dp(), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 26.dp().toFloat()
                setColor(Color.parseColor("#FF14294B"))
                setStroke(1.dp(), Color.parseColor("#7360A5FA"))
            }
            elevation = 10.dp().toFloat()
        }

        val avatar = TextView(appContext).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF3B82F6"))
            }
        }
        root.addView(avatar, LinearLayout.LayoutParams(30.dp(), 30.dp()))

        val textCol = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8.dp(), 0, 0, 0)
        }
        val timer = TextView(appContext).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val sub = TextView(appContext).apply { textSize = 11f }
        textCol.addView(timer, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        textCol.addView(sub, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val lp = WindowManager.LayoutParams(
            bubbleW,
            bubbleH,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = maxX
            y = (screenHeight * 0.24f).toInt().coerceIn(minY, maxY)
        }

        val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
        root.setOnTouchListener(object : View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var startX = 0
            private var startY = 0
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        snapAnimator?.cancel()
                        snapAnimator = null
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = lp.x
                        startY = lp.y
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!moved && hypot(dx, dy) > touchSlop) moved = true
                        if (moved) {
                            lp.x = (startX + dx).toInt().coerceIn(minX, maxX)
                            lp.y = (startY + dy).toInt().coerceIn(minY, maxY)
                            runCatching { wm.updateViewLayout(v, lp) }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            expandToApp(appContext)
                        } else {
                            val targetX = if (lp.x + bubbleW / 2f < screenWidth / 2f) minX else maxX
                            snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
                                duration = 200L
                                interpolator = DecelerateInterpolator()
                                addUpdateListener { anim ->
                                    lp.x = anim.animatedValue as Int
                                    runCatching { wm.updateViewLayout(v, lp) }
                                }
                                start()
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        val targetX = if (lp.x + bubbleW / 2f < screenWidth / 2f) minX else maxX
                        lp.x = targetX
                        runCatching { wm.updateViewLayout(v, lp) }
                        return true
                    }
                }
                return false
            }
        })

        wm.addView(root, lp)
        windowManager = wm
        bubbleView = root
        timerView = timer
        subView = sub
        avatarView = avatar
        updateTexts()
        mainHandler.removeCallbacks(ticker)
        mainHandler.postDelayed(ticker, 500L)
    }

    private fun expandToApp(appContext: Context) {
        CallOverlayBridge.minimized.value = false
        runCatching {
            val intent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_EXPAND_CALL, true)
            }
            appContext.startActivity(intent)
        }
    }
}
