package io.github.nesterovba.orgnotes

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import io.github.nesterovba.orgnotes.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLaunchTest {
    // T-001
    @Test
    fun launcherActivityReachesResumedState() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }
}
