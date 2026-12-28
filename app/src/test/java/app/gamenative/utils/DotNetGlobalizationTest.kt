package app.gamenative.utils

import com.winlator.core.envvars.EnvVars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DotNetGlobalizationTest {
    @Test
    fun setsNlsWhenUnset() {
        val env = EnvVars()
        DotNetGlobalization.applyIfUnset(env)
        assertEquals("1", env.get(DotNetGlobalization.USENLS))
        assertFalse(env.has(DotNetGlobalization.INVARIANT))
    }

    @Test
    fun keepsContainerNlsAndInvariant() {
        val nls = EnvVars().apply { put(DotNetGlobalization.USENLS, "0") }
        DotNetGlobalization.applyIfUnset(nls)
        assertEquals("0", nls.get(DotNetGlobalization.USENLS))

        val invariant = EnvVars().apply { put(DotNetGlobalization.INVARIANT, "1") }
        DotNetGlobalization.applyIfUnset(invariant)
        assertEquals("1", invariant.get(DotNetGlobalization.INVARIANT))
        assertFalse(invariant.has(DotNetGlobalization.USENLS))
    }
}
