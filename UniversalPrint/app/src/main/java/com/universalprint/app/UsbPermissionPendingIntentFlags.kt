package com.universalprint.app

import android.app.PendingIntent

/**
 * UsbManager supplies result extras to the permission broadcast.
 * Such PendingIntents must be mutable on Android 12+, while Android 11
 * and older must use the legacy flags only.
 */
internal object UsbPermissionPendingIntentFlags {
    private const val ANDROID_12_API = 31

    fun forSdk(sdkInt: Int): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (sdkInt >= ANDROID_12_API) PendingIntent.FLAG_MUTABLE else 0)
}
