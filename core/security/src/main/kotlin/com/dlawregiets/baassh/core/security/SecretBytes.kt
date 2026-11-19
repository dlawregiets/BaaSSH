package com.dlawregiets.baassh.core.security

import java.util.Arrays

class SecretBytes(private val bytes: ByteArray) : AutoCloseable {
    fun copy(): ByteArray = bytes.copyOf()

    fun use(block: (ByteArray) -> Unit) {
        block(bytes)
    }

    override fun close() {
        Arrays.fill(bytes, 0)
    }
}
