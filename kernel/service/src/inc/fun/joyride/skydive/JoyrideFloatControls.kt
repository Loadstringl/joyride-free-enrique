package inc.`fun`.joyride.skydive

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import inc.`fun`.joyride.MainActivity
import kotlin.math.roundToInt

internal class JoyrideFloatControls(private val ax: SkydiveWindows) {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private fun dp(v: Int) = (v * ax.resources.displayMetrics.density).roundToInt()
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false
    private var attached = false
    private val header: TextView
    private val card: LinearLayout
    private val input: EditText
    private val status: TextView
    private val commandRow: LinearLayout
    private val sendRow: LinearLayout

    init {
        header = TextView(ax).apply {
            text = "ENRIQUE AI"
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            background = pill(0xff111827.toInt(), dp(18))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnTouchListener { _, event -> onHeaderTouch(event) }
        }
        input = EditText(ax).apply {
            hint = "Type a task for ENRIQUE AI"
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(0xff94a4c2.toInt())
            background = pill(0xff0b0f19.toInt(), dp(10))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    send(input.text.toString())
                    true
                } else false
            }
        }
        status = TextView(ax).apply {
            text = "Ready"
            textSize = 11f
            setTextColor(0xff94a4c2.toInt())
        }
        commandRow = row(
            button("START") { startSession("") },
            button("STOP") { SkydiveForeground.active?.end("Stopped from floating panel") },
            button("CLOSE") { close() }
        )
        sendRow = row(button("SEND") { send(input.text.toString()) }, status)
        card = LinearLayout(ax).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xe6111827.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0x55ffffff)
            }
            setPadding(dp(10), dp(6), dp(10), dp(10))
            addView(header, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(6)) })
            addView(commandRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(sendRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(4), 0, 0) })
        }
        input.visibility = View.GONE
        commandRow.visibility = View.GONE
        sendRow.visibility = View.GONE
        val lp = WindowManager.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, TYPE_ACCESSIBILITY_OVERLAY,
            FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "ENRIQUE AI floating controls"
        }
        params = lp
        runCatching { wm.addView(card, lp) }
        attached = true
        instance = this
    }

    private fun pill(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), 0x55ffffff)
    }

    private fun button(label: String, onClick: (View) -> Unit) = TextView(ax).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        background = pill(0xff1c2840.toInt(), dp(8))
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener(onClick)
    }

    private fun row(vararg views: View) = LinearLayout(ax).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(dp(2), 0, dp(4), 0) }) }
    }

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragged = false
    private fun onHeaderTouch(event: MotionEvent): Boolean {
        val lp = params ?: return false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startX = lp.x
                startY = lp.y
                dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.x - downX).roundToInt()
                val dy = (event.y - downY).roundToInt()
                if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(6)) dragged = true
                lp.x = (startX + dx).coerceIn(0, (wm.maximumWindowMetrics.bounds.width() - card.width).coerceAtLeast(0))
                lp.y = (startY + dy).coerceIn(0, (wm.maximumWindowMetrics.bounds.height() - card.height).coerceAtLeast(0))
                runCatching { wm.updateViewLayout(card, lp) }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragged) setExpanded(!expanded)
                return true
            }
        }
        return false
    }

    private fun setExpanded(next: Boolean) {
        expanded = next
        input.visibility = if (next) View.VISIBLE else View.GONE
        commandRow.visibility = if (next) View.VISIBLE else View.GONE
        sendRow.visibility = if (next) View.VISIBLE else View.GONE
        val lp = params ?: return
        lp.flags = if (next) FLAG_LAYOUT_IN_SCREEN or FLAG_WATCH_OUTSIDE_TOUCH else FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or FLAG_WATCH_OUTSIDE_TOUCH
        runCatching { wm.updateViewLayout(card, lp) }
        header.text = if (next) "ENRIQUE AI  ▾" else "ENRIQUE AI  ▸"
        val b = CloudPhoneBridge
        val balance = if (b.gems > 0) " · 💎${b.gems} 💰${b.wallet}" else ""
        status.text = (if (SkydiveForeground.active != null) "Running" else "Ready") + balance
    }

    private fun send(text: String) {
        val task = text.trim()
        if (task.isEmpty()) return
        input.setText("")
        val active = SkydiveForeground.active
        if (active == null) {
            startSession(task)
        } else {
            active.submitTask(task)
            status.text = "Sent"
        }
    }

    private fun startSession(task: String) {
        val active = SkydiveForeground.active
        if (active != null) {
            active.resumeVoice()
            status.text = "Listening"
            return
        }
        val start = Intent(ax, SkydiveForeground::class.java)
            .putExtra("task", task)
            .putExtra("voice_loop", true)
        runCatching {
            ax.startForegroundService(start)
            status.text = "Starting..."
        }.onFailure {
            val launch = Intent(ax, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("float_task", task)
            ax.startActivity(launch)
            status.text = "Starting..."
        }
    }

    fun updateStatus(running: Boolean) {
        val b = CloudPhoneBridge
        val balance = if (b.gems > 0) " · 💎${b.gems} 💰${b.wallet}" else ""
        status.text = (if (running) "Running" else "Ready") + balance
    }

    fun close() {
        if (!attached) return
        attached = false
        runCatching { wm.removeViewImmediate(card) }
        if (instance === this) instance = null
    }

    companion object {
        @Volatile var instance: JoyrideFloatControls? = null
            private set
        fun ensure(ax: SkydiveWindows): JoyrideFloatControls {
            instance?.takeIf { it.attached }?.let { return it }
            return JoyrideFloatControls(ax)
        }
    }
}
