package dk.rohden.denz.testing

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/** Delivers a touch that lands outside every open popup window, as the platform does for a tap beside a popup. */
fun tapOutsideOpenPopups() {
    val globalClass = Class.forName("android.view.WindowManagerGlobal")
    val global = globalClass.getMethod("getInstance").invoke(null)
    val names = globalClass.getMethod("getViewRootNames").invoke(global) as Array<*>
    val getRootView = globalClass.getMethod("getRootView", String::class.java)
    val popups =
        names
            .mapNotNull {
                getRootView.invoke(global, it) as? View
            }.filter { it.javaClass.name.contains("PopupLayout") }
    check(popups.isNotEmpty()) { "no popup window is open" }
    popups.forEach { popup ->
        val now = SystemClock.uptimeMillis()
        val outside = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, -OUTSIDE_PX, -OUTSIDE_PX, 0)
        popup.dispatchTouchEvent(outside)
        outside.recycle()
    }
}

private const val OUTSIDE_PX = 10f
