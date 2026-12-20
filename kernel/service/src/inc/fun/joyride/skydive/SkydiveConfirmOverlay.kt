package inc.`fun`.joyride.skydive

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
import android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred

/** Interactive overlay pill that pauses execution until the physical user approves or denies a risky step. */
internal class SkydiveConfirmOverlay(private val ax: SkydiveWindows) {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private val main = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var pendingDecision: CompletableDeferred<Boolean>? = null
    @Volatile var isShowing: Boolean = false
        private set

    private fun dp(context: Context, value: Int) =
        (context.resources.displayMetrics.density * value).toInt()

    suspend fun ask(reason: String, timeoutMs: Long = 15_000L): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        main.post { show(reason, deferred, timeoutMs) }
        return try {
            deferred.await()
        } finally {
            main.post { dismiss() }
        }
    }

    private fun show(reason: String, deferred: CompletableDeferred<Boolean>, timeoutMs: Long) {
        dismiss()
        pendingDecision = deferred
        val panel = LinearLayout(ax).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            val p = dp(ax, 14)
            setPadding(dp(ax, 16), p, dp(ax, 16), p)
            background = GradientDrawable().apply {
                cornerRadius = dp(ax, 20).toFloat()
                setColor(0xf216161c.toInt())
                setStroke(2, 0x99ff9f43.toInt())
            }
            elevation = dp(ax, 10).toFloat()
        }

        val title = TextView(ax).apply {
            text = "Confirm action"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(0xffffb86c.toInt())
        }
        val body = TextView(ax).apply {
            text = reason
            textSize = 14f
            setTextColor(Color.WHITE)
            maxLines = 3
        }
        val row = LinearLayout(ax).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        fun pillBtn(label: String, primary: Boolean, allow: Boolean) = Button(ax).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            filterTouchesWhenObscured = true
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            setPadding(dp(ax, 16), dp(ax, 6), dp(ax, 16), dp(ax, 6))
            minHeight = dp(ax, 38)
            background = GradientDrawable().apply {
                cornerRadius = dp(ax, 99).toFloat()
                setColor(if (primary) Color.WHITE else 0xff343440.toInt())
            }
            setOnClickListener {
                deferred.complete(allow)
                dismiss()
            }
        }
        val denyBtn = pillBtn("Deny", primary = false, allow = false)
        val allowBtn = pillBtn("Allow", primary = true, allow = true)
        row.addView(denyBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            marginEnd = dp(ax, 8)
        })
        row.addView(allowBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        panel.addView(title)
        panel.addView(body, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            topMargin = dp(ax, 4)
            bottomMargin = dp(ax, 10)
        })
        panel.addView(row)

        val topInset = wm.maximumWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
            .top
        val params = WindowManager.LayoutParams(
            WRAP_CONTENT,
            WRAP_CONTENT,
            TYPE_ACCESSIBILITY_OVERLAY,
            FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Position cleanly below SkydiveOverlays status pill (dp(6..46) + padding) to prevent overlap.
            y = topInset + dp(ax, 76)
            layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        currentView = panel
        isShowing = true
        runCatching { wm.addView(panel, params) }.onFailure {
            isShowing = false
            deferred.complete(false)
        }

        // Default fail-closed: timeout denies instead of approving.
        main.postDelayed({
            if (!deferred.isCompleted) {
                deferred.complete(false)
                dismiss()
            }
        }, timeoutMs)
    }

    fun cancel() {
        main.post {
            pendingDecision?.complete(false)
            dismiss()
        }
    }

    private fun dismiss() {
        main.removeCallbacksAndMessages(null)
        pendingDecision = null
        isShowing = false
        val v = currentView ?: return
        currentView = null
        if (v.parent != null) runCatching { wm.removeViewImmediate(v) }
    }
}
