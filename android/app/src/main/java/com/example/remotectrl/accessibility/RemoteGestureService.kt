package com.example.remotectrl.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.example.remotectrl.util.GestureBus
import org.json.JSONObject

/**
 * 在"被控制手机"上运行, 真正执行来自控制端的点击/滑动指令。
 * 必须由用户在系统设置中手动开启("设置 -> 无障碍 -> 远程控制助手")。
 */
class RemoteGestureService : AccessibilityService() {

    companion object {
        /** 检查用户是否已在系统设置里手动启用了本无障碍服务 */
        fun isEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.contains(context.packageName + "/" + RemoteGestureService::class.java.name)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        GestureBus.setListener { data -> handleCommand(data) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        GestureBus.clearListener()
    }

    /** 控制端发来的坐标是 0~1 的归一化比例(相对于远程屏幕宽高), 这里换算成本机真实像素坐标 */
    private fun screenSize(): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun handleCommand(data: JSONObject) {
        val (w, h) = screenSize()
        when (data.optString("action")) {
            "tap" -> dispatchTap(
                (data.optDouble("x") * w).toFloat(),
                (data.optDouble("y") * h).toFloat()
            )
            "swipe" -> dispatchSwipe(
                (data.optDouble("x1") * w).toFloat(), (data.optDouble("y1") * h).toFloat(),
                (data.optDouble("x2") * w).toFloat(), (data.optDouble("y2") * h).toFloat(),
                data.optLong("durationMs", 200)
            )
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
    }

    private fun dispatchTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }
}
