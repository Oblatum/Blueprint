package dev.jahir.blueprint.data.requests

import org.junit.Assert.assertFalse
import org.junit.Test

class StoreShortcutScannerDisabledTest {

    @Test
    fun storeChannelDisablesShortcutScanning() {
        assertFalse(ShortcutScanSupport.enabled)
    }
}
