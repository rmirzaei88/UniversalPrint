package com.universalprint.app

import android.app.PendingIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPermissionPendingIntentFlagsTest {
    @Test
    fun android11UsesLegacyMutableBehaviorWithoutFlagMutable() {
        val flags = UsbPermissionPendingIntentFlags.forSdk(30)

        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, flags)
        assertFalse(flags and PendingIntent.FLAG_MUTABLE != 0)
    }

    @Test
    fun android12AndNewerUseMutablePermissionBroadcast() {
        val flags = UsbPermissionPendingIntentFlags.forSdk(31)

        assertEquals(
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            flags
        )
        assertTrue(flags and PendingIntent.FLAG_MUTABLE != 0)
    }
}
