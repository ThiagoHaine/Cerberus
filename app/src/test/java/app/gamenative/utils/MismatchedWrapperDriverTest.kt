package app.gamenative.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MismatchedWrapperDriverTest {
    @Test
    fun maliRejectsWrapperMatchedToAnotherGpu() {
        assertTrue(
            ContainerUtils.shouldReplaceMismatchedWrapper(
                currentRenderer = "Mali-G615 MC6",
                matchedGpu = "ANGLE ((Samsung Xclipse 940) on Vulkan 1.3.304)",
                graphicsDriver = "Wrapper",
                adreno = false,
            ),
        )
    }

    @Test
    fun maliKeepsWrapperGamenativeAndMatchingWrapper() {
        assertFalse(
            ContainerUtils.shouldReplaceMismatchedWrapper(
                currentRenderer = "Mali-G615 MC6",
                matchedGpu = "ANGLE ((Samsung Xclipse 940) on Vulkan 1.3.304)",
                graphicsDriver = "Wrapper-gamenative",
                adreno = false,
            ),
        )
        assertFalse(
            ContainerUtils.shouldReplaceMismatchedWrapper(
                currentRenderer = "Mali-G615 MC6",
                matchedGpu = "Mali-G615 MC6",
                graphicsDriver = "Wrapper",
                adreno = false,
            ),
        )
    }

    @Test
    fun adrenoKeepsWrapper() {
        assertFalse(
            ContainerUtils.shouldReplaceMismatchedWrapper(
                currentRenderer = "Adreno (TM) 740",
                matchedGpu = "ANGLE ((Samsung Xclipse 940) on Vulkan 1.3.304)",
                graphicsDriver = "Wrapper",
                adreno = true,
            ),
        )
    }
}
