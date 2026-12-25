package com.universalprint.app

import java.io.File

/**
 * Structural sanity check for the monochrome ZjStream emitted by our foo2zjs JNI bridge.
 * It deliberately validates framing and page/JBIG ordering, not printer-specific semantics.
 */
internal object ZjStreamValidator {
    private val magic = byteArrayOf('J'.code.toByte(), 'Z'.code.toByte(), 'J'.code.toByte(), 'Z'.code.toByte())
    private const val HEADER_SIZE = 16
    private const val MAX_PJL_PREFIX = 4096

    fun validate(file: File): Boolean {
        if (!file.isFile || file.length() < (4 + HEADER_SIZE).toLong()) return false
        return runCatching { validateBytes(file.readBytes()) }.getOrDefault(false)
    }

    internal fun validateBytes(data: ByteArray): Boolean {
        if (data.size < 4 + HEADER_SIZE) return false
        val magicOffset = findMagic(data) ?: return false
        var offset = magicOffset + magic.size
        var documentStarted = false
        var documentEnded = false
        var pageOpen = false
        var pageCount = 0
        var pageHasBih = false
        var pageHasBid = false
        var jbigEnded = false

        while (offset + HEADER_SIZE <= data.size) {
            if (documentEnded) return true
            val recordSize = readU32(data, offset)
            val type = readU32(data, offset + 4)
            val items = readU32(data, offset + 8)
            val signature0 = data[offset + 14].toInt() and 0xff
            val signature1 = data[offset + 15].toInt() and 0xff
            if (signature0 != 0x5a || signature1 != 0x5a) return false
            if (recordSize < HEADER_SIZE || recordSize > (data.size - offset).toLong()) return false
            if (type > 10L && type != 11L && type != 12L) return false
            val payloadSize = recordSize - HEADER_SIZE
            val payloadOffset = offset + HEADER_SIZE

            when (type.toInt()) {
                0 -> { // START_DOC
                    if (documentStarted || pageOpen) return false
                    documentStarted = true
                }
                1 -> { // END_DOC
                    if (!documentStarted || pageOpen || pageCount == 0 || items != 0L || payloadSize != 0L) return false
                    documentEnded = true
                }
                2 -> { // START_PAGE
                    if (!documentStarted || pageOpen || documentEnded) return false
                    pageOpen = true
                    pageCount++
                    pageHasBih = false
                    pageHasBid = false
                    jbigEnded = false
                }
                3 -> { // END_PAGE
                    if (!pageOpen || !jbigEnded) return false
                    pageOpen = false
                }
                4 -> { // JBIG_BIH
                    if (!pageOpen || pageHasBih || payloadSize != 20L) return false
                    val width = readU32(data, payloadOffset + 4)
                    val height = readU32(data, payloadOffset + 8)
                    if (width == 0L || height == 0L || width > 100000L || height > 100000L) return false
                    pageHasBih = true
                }
                5 -> { // JBIG_BID
                    if (!pageOpen || !pageHasBih || jbigEnded || payloadSize == 0L) return false
                    pageHasBid = true
                }
                6 -> { // END_JBIG
                    if (!pageOpen || !pageHasBih || !pageHasBid || jbigEnded) return false
                    jbigEnded = true
                }
                9 -> { // START_PLANE (not emitted by current JNI -P path)
                    if (!pageOpen || jbigEnded) return false
                }
                10 -> { // END_PLANE
                    if (!pageOpen || !jbigEnded) return false
                }
                else -> {
                    if (!documentStarted || documentEnded) return false
                }
            }
            offset += recordSize.toInt()
        }
        return documentEnded
    }

    private fun findMagic(data: ByteArray): Int? {
        val last = minOf(MAX_PJL_PREFIX, data.size - magic.size)
        for (i in 0..last) {
            if (data[i] == magic[0] && data[i + 1] == magic[1] &&
                data[i + 2] == magic[2] && data[i + 3] == magic[3]) return i
        }
        return null
    }

    private fun readU32(data: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > data.size) return -1L
        return ((data[offset].toLong() and 0xffL) shl 24) or
            ((data[offset + 1].toLong() and 0xffL) shl 16) or
            ((data[offset + 2].toLong() and 0xffL) shl 8) or
            (data[offset + 3].toLong() and 0xffL)
    }
}
