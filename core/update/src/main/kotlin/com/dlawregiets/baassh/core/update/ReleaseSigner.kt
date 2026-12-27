package com.dlawregiets.baassh.core.update

import java.security.MessageDigest

object ReleaseSigner {
    // Lowercase hex SHA-256 of the release signing certificate DER.
    // Dev checkouts keep zeros; scripts/verify-release-apk.sh refuses zeros.
    const val EXPECTED_SHA256 = "0128f4a147768881aadfb39d718188eba1e941b278dc27fc4fce3cab116ffeaf"

    private val HEX_64 = Regex("^[0-9a-f]{64}$")

    fun matches(
        certDer: ByteArray,
        expectedSha256Hex: String,
    ): Boolean {
        if (!HEX_64.matches(expectedSha256Hex)) return false
        val actual =
            MessageDigest
                .getInstance("SHA-256")
                .digest(certDer)
                .joinToString("") { "%02x".format(it) }
        return actual == expectedSha256Hex
    }

    fun isTrusted(certDer: ByteArray): Boolean = matches(certDer, EXPECTED_SHA256)
}
