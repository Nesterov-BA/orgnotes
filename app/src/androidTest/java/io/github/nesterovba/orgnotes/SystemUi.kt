package io.github.nesterovba.orgnotes

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

internal fun clickLabel(label: String) = awaitLabel(label, click = true)

internal fun awaitLabel(label: String, click: Boolean = false) {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val deadline = SystemClock.elapsedRealtime() + 15_000
    while (SystemClock.elapsedRealtime() < deadline) {
        val root = automation.rootInActiveWindow
        if (root != null) {
            for (node in root.descendants()) {
                if (node.text?.toString()?.equals(label, ignoreCase = true) != true) continue
                if (!click) return
                val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
                if (button?.isEnabled == true && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            }
        }
        SystemClock.sleep(150)
    }
    val visible = automation.rootInActiveWindow?.descendants()?.mapNotNull { it.text }?.toList()
    error("Could not ${if (click) "click" else "find"}: $label. Visible: $visible")
}

// Compose exposes virtual nodes that findAccessibilityNodeInfosByText may skip.
private fun AccessibilityNodeInfo.descendants(): Sequence<AccessibilityNodeInfo> = sequence {
    yield(this@descendants)
    for (index in 0 until childCount) getChild(index)?.let { yieldAll(it.descendants()) }
}

internal fun visibleLabels(): List<String> =
    InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
        ?.descendants()?.mapNotNull { it.text?.toString() }?.toList().orEmpty()
