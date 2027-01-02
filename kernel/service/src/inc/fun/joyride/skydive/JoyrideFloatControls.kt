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
   