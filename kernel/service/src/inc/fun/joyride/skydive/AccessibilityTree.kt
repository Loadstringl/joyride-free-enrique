package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.json.JSONArray
import org.json.JSONObject

/** Bounded snapshot of actionable UI elements on the focused screen (never reads password values). */
internal object AccessibilityTree {
    private const val MAX_ELEMENTS = 120
    private const val MAX_NODES = 400
    private const val MAX_DEPTH = 20

    fun snapshot(
        ax: AccessibilityService,
        ownPackage: String,
        screen: Rect,
        captureWidth: Int,
        captureHeight: Int,
    ): Pair<String, JSONArray> {
        val out = JSONArray()
        val window = ax.windows.firstOrNull { it.isFocused && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?: ax.windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?: return "" to out
        val root = window.root ?: return "" to out
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == ownPackage) return pkg to out
        if (!navigationAllowed(window.type, pkg, root) && window.type == AccessibilityWindowInfo.TYPE_SYSTEM) {
            return pkg to out
        }

        val wScreen = screen.width().coerceAtLeast(1).toFloat()
        val hScreen = screen.height().coerceAtLeast(1).toFloat()
        val sx = captureWidth.toFloat() / wScreen
        val sy = captureHeight.toFloat() / hScreen

        data class Item(val node: AccessibilityNodeInfo, val depth: Int)
        val stack = ArrayDeque<Item>()
        stack.addLast(Item(root, 0))

        var visited = 0
        var nextId = 1
        val rect = Rect()

        while (stack.isNotEmpty() && visited < MAX_NODES && out.length() < MAX_ELEMENTS) {
            val (node, depth) = stack.removeLast()
            visited++
            if (node.isPassword || SkydiveEditor.sensitive(node.inputType)) {
                // Expose only a redacted sentinel so SafetyGate rejects input without reading secret text.
                if (node.isVisibleToUser && out.length() < MAX_ELEMENTS) {
                    out.put(
                        JSONObject()
                            .put("id", nextId++)
                            .put("role", "PasswordField")
                            .put("label", "Password field")
                            .put("text", "")
                            .put("desc", "")
                            .put("x", captureWidth / 2)
                            .put("y", captureHeight / 2)
                            .put("w", 1)
                            .put("h", 1)
                            .put("clickable", false)
                            .put("editable", node.isEditable)
                            .put("scrollable", false)
                            .put("focused", node.isFocused)
                            .put("password", true)
                    )
                }
                continue
            }
            if (node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.intersect(screen)) {
                    val rawText = node.text?.toString()?.take(80).orEmpty()
                    val actualText = if (node.isShowingHintText) "" else rawText
                    val desc = node.contentDescription?.toString()?.take(80).orEmpty()
                    val hint = node.hintText?.toString()?.take(60).orEmpty()
                    val actionable = node.isClickable || node.isEditable || node.isScrollable ||
                        node.isLongClickable || actualText.isNotEmpty() || desc.isNotEmpty()
                    if (actionable && rect.width() >= 4 && rect.height() >= 4) {
                        val role = node.className?.toString()?.substringAfterLast('.') ?: "View"
                        val cx = ((rect.centerX() - screen.left) * sx).toInt().coerceIn(0, captureWidth - 1)
                        val cy = ((rect.centerY() - screen.top) * sy).toInt().coerceIn(0, captureHeight - 1)
                        val cw = (rect.width() * sx).toInt().coerceAtLeast(1)
                        val ch = (rect.height() * sy).toInt().coerceAtLeast(1)
                        out.put(
                            JSONObject()
                                .put("id", nextId++)
                                .put("role", role)
                                .put("label", actualText.ifEmpty { desc.ifEmpty { hint.ifEmpty { rawText } } })
                                .put("text", actualText)
                                .put("desc", desc)
                                .put("x", cx)
                                .put("y", cy)
                                .put("w", cw)
                                .put("h", ch)
                                .put("clickable", node.isClickable)
                                .put("editable", node.isEditable)
                                .put("scrollable", node.isScrollable)
                                .put("focused", node.isFocused)
                                .put("password", false)
                        )
                    }
                }
            }
            if (depth < MAX_DEPTH) {
                for (i in node.childCount - 1 downTo 0) {
                    node.getChild(i)?.let { stack.addLast(Item(it, depth + 1)) }
                }
            }
        }
        return pkg to out
    }
}
