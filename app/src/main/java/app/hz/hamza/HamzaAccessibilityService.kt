package app.hz.hamza

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

class HamzaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun screenContext(limit: Int = 500): String {
        val root = rootInActiveWindow ?: return "الشاشة غير متاحة."
        val out = ArrayList<String>()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || out.size >= limit) return
            val text = node.text?.toString()?.trim()?.take(160)
            val desc = node.contentDescription?.toString()?.trim()?.take(160)
            val label = node.viewIdResourceName?.substringAfterLast('/')?.take(80)
            val value = text ?: desc
            if (!value.isNullOrBlank()) {
                val kind = if (node.isClickable) "زر/عنصر قابل للنقر" else "نص"
                out += "$kind: $value"
            } else if (!label.isNullOrBlank()) {
                out += "عنصر: $label"
            }
            for (i in 0 until node.childCount) {
                visit(node.getChild(i), depth + 1)
            }
        }
        visit(root, 0)
        val packageName = root.packageName?.toString().orEmpty()
        val result = if (out.isEmpty()) "الشاشة لا تحتوي نصوصًا قابلة للقراءة." else out.joinToString("\n")
        return "الحزمة: $packageName\n$result"
    }

    fun openApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    fun clickText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = ArrayList<AccessibilityNodeInfo>()
        collect(root, nodes)
        val match = nodes.firstOrNull { node ->
            val visible = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            visible.contains(text, ignoreCase = true) || desc.contains(text, ignoreCase = true)
        }
        val target = match ?: return false
        val clicked = target.performAction(
            if (target.isClickable) AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id
            else AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id,
        )
        return clicked
    }

    fun setText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = ArrayList<AccessibilityNodeInfo>()
        collect(root, nodes)
        val field = nodes.firstOrNull { it.isEditable }
            ?: nodes.firstOrNull { it.isFocused }
            ?: return false
        if (!field.isEditable) return false
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollDown(): Boolean = scroll(false)
    fun scrollUp(): Boolean = scroll(true)

    private fun scroll(up: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = ArrayList<AccessibilityNodeInfo>()
        collect(root, nodes)
        val target = nodes.firstOrNull {
            it.actionList.any { action ->
                action.id == if (up) {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
            }
        } ?: return false
        val action = if (up) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        return target.performAction(action)
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun execute(action: GeminiAction, delayMs: Long = 500L): Boolean {
        val result = when (action.type) {
            "open_app" -> action.packageName?.let(::openApp) ?: false
            "click_text" -> action.text?.let(::clickText) ?: false
            "set_text" -> action.text?.let(::setText) ?: false
            "scroll_down" -> scrollDown()
            "scroll_up" -> scrollUp()
            "back" -> goBack()
            "home" -> goHome()
            "tap" -> if (action.x != null && action.y != null) tap(action.x, action.y) else false
            "wait" -> {
                Handler(Looper.getMainLooper()).postDelayed({}, action.text?.toLongOrNull()?.coerceIn(100, 10000) ?: delayMs)
                true
            }
            else -> false
        }
        if (action.type != "wait") Handler(Looper.getMainLooper()).postDelayed({}, delayMs)
        return result
    }

    private fun collect(root: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        out += root
        for (i in 0 until root.childCount) collect(root.getChild(i), out)
    }

    companion object {
        @Volatile var instance: HamzaAccessibilityService? = null
    }
}
