package com.senan.ai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class SenanAutomationService : AccessibilityService() {

    companion object {
    @Volatile
    private var instance: SenanAutomationService? = null
@Volatile
var lastScanResult: String = "لم يتم فحص أي شاشة بعد"
    private set

@Volatile
var lastScanPackage: String = ""

@Volatile
var targetPackage: String = ""
    fun perform(action: String, value: String) {
    Handler(Looper.getMainLooper()).post {
        if (action.lowercase() == "scan") {
            instance?.executeAction(action, value)
        } else {
            actionApproved = false
            pendingAction = action
            pendingValue = value
        }
    }
}
    fun approvePendingAction() {
    Handler(Looper.getMainLooper()).post {
        val service = instance ?: return@post

        if (pendingAction.isBlank() ||
            targetPackage.isBlank() ||
            actionApproved
        ) return@post

        val intent = service.packageManager
            .getLaunchIntentForPackage(targetPackage)
            ?: return@post

        intent.addFlags(
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        )

        actionApproved = true

        try {
            service.startActivity(intent)
        } catch (e: Exception) {
            actionApproved = false
        }
    }
}
    fun rejectPendingAction() {
    actionApproved = false
    pendingAction = ""
    pendingValue = ""
}
@Volatile
var pendingAction: String = ""
 @Volatile
var pendingValue: String = ""       
@Volatile
var actionApproved: Boolean = false        
    }
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

 override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return

    val root = rootInActiveWindow ?: return
    val currentPackage = root.packageName?.toString() ?: return

    // تجاهل شاشة SENAN
    if (currentPackage == applicationContext.packageName) {
        return
    }

    // قراءة التطبيق المستهدف فقط
    if (targetPackage.isEmpty() ||
        currentPackage != targetPackage
    ) {
        return
    }

    // فحص الشاشة وحفظ النتائج
    scanScreen(root)

    // تنفيذ الأمر بعد موافقة المستخدم
    if (actionApproved) {
        val action = pendingAction
        val value = pendingValue

        if (action.isNotEmpty()) {
            actionApproved = false
            pendingAction = ""
            pendingValue = ""

            executeAction(action, value)
        }
    }
}
    private fun scanScreen(node: AccessibilityNodeInfo) {
    val result = StringBuilder()

    fun readNodes(current: AccessibilityNodeInfo) {
        val text = current.text?.toString().orEmpty()
        val description = current.contentDescription?.toString().orEmpty()
        val viewId = current.viewIdResourceName.orEmpty()

        if (
            text.isNotBlank() ||
            description.isNotBlank() ||
            current.isClickable
        ) {
            val line = "النص: $text | الوصف: $description | ID: $viewId | قابل للنقر: ${current.isClickable} | مفعّل: ${current.isEnabled}"

            result.append(line).append("\n")

            android.util.Log.d("SENAN_SCAN", line)
        }

        for (i in 0 until current.childCount) {
            val child = current.getChild(i) ?: continue
            readNodes(child)
            child.recycle()
        }
    }
readNodes(node)
lastScanPackage = node.packageName?.toString().orEmpty()

lastScanResult = if (result.isEmpty()) {
    "لم يتم العثور على عناصر قابلة للقراءة"
} else {
    result.toString()
}   
    }
    override fun onInterrupt() {
        // إيقاف التفاعل عند مقاطعة الخدمة
    }

    private fun executeAction(action: String, value: String) {
        when (action.lowercase()) {

            "click_text" -> {
                clickText(value)
            }

            "click_id" -> {
                clickId(value)
            }

            "back" -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }

            "home" -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }

            "scroll_forward" -> {
                rootInActiveWindow?.performAction(
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                )
            }

            "scroll_backward" -> {
                rootInActiveWindow?.performAction(
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                )
            }
"scan" -> {
    val root = rootInActiveWindow
    if (root != null) {
        scanScreen(root)
    }
}
            "tap" -> {
                val parts = value.split(",")
                if (parts.size == 2) {
                    val x = parts[0].trim().toFloatOrNull()
                    val y = parts[1].trim().toFloatOrNull()

                    if (x != null && y != null) {
                        tapScreen(x, y)
                    }
                }
            }
        }
    }

    private fun clickText(text: String) {
        val root = rootInActiveWindow ?: return
        val nodes = root.findAccessibilityNodeInfosByText(text)

        for (node in nodes) {
            if (clickNode(node)) return
        }
    }

    private fun clickId(id: String) {
        val root = rootInActiveWindow ?: return
        val nodes = root.findAccessibilityNodeInfosByViewId(id)

        for (node in nodes) {
            if (clickNode(node)) return
        }
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node

        while (current != null) {
            if (current.isClickable) {
                return current.performAction(
                    AccessibilityNodeInfo.ACTION_CLICK
                )
            }
            current = current.parent
        }

        return false
    }

    private fun tapScreen(x: Float, y: Float) {
        val path = Path().apply {
            moveTo(x, y)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    0,
                    100
                )
            )
            .build()

        dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
