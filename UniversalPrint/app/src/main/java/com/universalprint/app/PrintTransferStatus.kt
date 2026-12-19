package com.universalprint.app

/** Shared success predicate for the user-visible USB transfer result. */
object PrintTransferStatus {
    fun isSuccessful(message: String): Boolean = message.startsWith("داده ")
}
