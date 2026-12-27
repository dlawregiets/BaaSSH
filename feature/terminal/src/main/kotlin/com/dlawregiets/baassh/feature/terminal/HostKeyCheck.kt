package com.dlawregiets.baassh.feature.terminal

import com.dlawregiets.baassh.core.data.KnownHost

internal enum class HostKeyVerdict { Trusted, Unknown, Mismatch, TypeChanged, Missing }

internal object HostKeyCheck {
    /**
     * [known] holds every trusted key for the host and port. A host that is
     * known under any key type is never offered as first use: a different key
     * type is how a man-in-the-middle sidesteps a per-type mismatch check, so
     * [HostKeyVerdict.TypeChanged] needs an explicit warning before trusting.
     */
    fun evaluate(known: List<KnownHost>, keyType: String, fingerprint: String): HostKeyVerdict {
        if (keyType.isBlank() || keyType == "unknown" || fingerprint.isBlank()) return HostKeyVerdict.Missing
        if (known.isEmpty()) return HostKeyVerdict.Unknown
        val sameType = known.firstOrNull { it.keyType == keyType } ?: return HostKeyVerdict.TypeChanged
        return if (sameType.fingerprintSha256 == fingerprint) HostKeyVerdict.Trusted else HostKeyVerdict.Mismatch
    }
}
