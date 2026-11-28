package com.buildxhue.smartguard.core.remote

/**
 * BLE message framing used by the config-write, ack and Wi-Fi provisioning characteristics.
 * Each chunk: byte0 = message id, byte1 = bit7 last-chunk flag | chunk index (0..127), then payload.
 * Mirrors sg::Reassembler in the firmware.
 */
object Framing {
    const val MAX_MESSAGE = 1024

    fun encode(message: ByteArray, messageId: Int, attPayload: Int): List<ByteArray> {
        require(message.size <= MAX_MESSAGE) { "message too large" }
        val per = (attPayload - 2).coerceIn(1, 180)
        val chunks = mutableListOf<ByteArray>()
        var off = 0
        var idx = 0
        do {
            val n = minOf(per, message.size - off)
            val last = off + n >= message.size
            val c = ByteArray(n + 2)
            c[0] = messageId.toByte()
            c[1] = ((idx and 0x7F) or (if (last) 0x80 else 0)).toByte()
            System.arraycopy(message, off, c, 2, n)
            chunks += c
            off += n; idx++
            require(idx <= 128) { "too many chunks" }
        } while (off < message.size)
        return chunks
    }

    class Reassembler {
        private val buf = java.io.ByteArrayOutputStream()
        private var msgId = -1
        private var expect = 0
        private var active = false

        /** Returns the complete message, or null if more chunks are needed / on error (state resets). */
        fun feed(chunk: ByteArray): ByteArray? {
            if (chunk.size < 2) { reset(); return null }
            val id = chunk[0].toInt() and 0xFF
            val idx = chunk[1].toInt() and 0x7F
            val last = (chunk[1].toInt() and 0x80) != 0
            if (idx == 0) { reset(); active = true; msgId = id }
            else if (!active || id != msgId || idx != expect) { reset(); return null }
            if (buf.size() + chunk.size - 2 > MAX_MESSAGE) { reset(); return null }
            buf.write(chunk, 2, chunk.size - 2)
            expect = idx + 1
            if (last) { val out = buf.toByteArray(); reset(); return out }
            return null
        }

        fun reset() { buf.reset(); msgId = -1; expect = 0; active = false }
    }
}
