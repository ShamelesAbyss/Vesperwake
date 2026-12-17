package com.shamelessabyss.vesperwake

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** View's real accessibility-node initializer requires attachment to a window. */
internal fun <T> withAttachedAccessibilityFixture(
    activity: Activity,
    probe: (FrameLayout) -> T,
): T {
    check(Looper.myLooper() === Looper.getMainLooper())
    val content = checkNotNull(activity.findViewById<ViewGroup>(android.R.id.content))
    check(content.isAttachedToWindow) { "The smoke activity must already have a window" }
    val fixture = FrameLayout(activity)
    content.addView(fixture)
    try {
        check(fixture.isAttachedToWindow)
        return probe(fixture)
    } finally {
        content.removeView(fixture)
    }
}

internal fun FrameLayout.mountAccessibilityFixture(view: View) {
    removeAllViews()
    addView(view)
    check(view.isAttachedToWindow) { "Accessibility probe view is detached" }
}
