package com.winlator.inputcontrols

import android.view.InputDevice
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DisabledControllerFilterTest {
    @Test
    fun disabledPadIsNotAGameController() {
        val device = mock<InputDevice>()
        whenever(device.isEnabled()).thenReturn(false)
        whenever(device.isVirtual()).thenReturn(false)

        assertFalse(ControllerManager.isGameController(device))
        assertFalse(ExternalController.isGameController(device))
    }
}
