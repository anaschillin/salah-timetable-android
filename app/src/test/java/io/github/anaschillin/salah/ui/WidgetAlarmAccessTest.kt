package io.github.anaschillin.salah.ui

import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class WidgetAlarmAccessTest {
    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun onlyTheExplicitSettingsActionCanRequestSpecialAccess() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val shadow = shadowOf(activity)
            fun pane() = texts(SettingsPane(activity, null, {}, {}, {}).view())
            val labels = pane()
            assertNull(shadow.nextStartedActivity)
            val action = labels.singleOrNull { it.text.toString() == "Alarms & reminders" }
            if (Build.VERSION.SDK_INT < 31) {
                assertNull(action)
            } else {
                assertTrue(labels.any { "Without access" in it.text })
                requireNotNull(action).performClick()
                val intent = shadow.nextStartedActivity
                assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, intent.action)
                assertEquals("package:" + activity.packageName, intent.dataString)
                pane()
                assertNull(shadow.nextStartedActivity)
            }
        } finally { controller.pause().stop().destroy() }
    }
}
