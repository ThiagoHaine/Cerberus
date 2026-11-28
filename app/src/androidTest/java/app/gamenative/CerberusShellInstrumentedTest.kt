package app.gamenative

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on an ARM64 device in the physical validation round.
 * It checks the installed identity before the longer catalogue-to-library walk.
 */
@RunWith(AndroidJUnit4::class)
class CerberusShellInstrumentedTest {
    @Test
    fun packageIsCerberus() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("app.cerberus", context.packageName)
    }
}
