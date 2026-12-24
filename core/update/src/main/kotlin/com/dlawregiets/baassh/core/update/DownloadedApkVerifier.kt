package com.dlawregiets.baassh.core.update

object DownloadedApkVerifier {
    fun verify(
        update: Update,
        versionCode: Long,
        signerCertDer: ByteArray?,
        expectedSha256Hex: String = ReleaseSigner.EXPECTED_SHA256,
    ): String? {
        if (signerCertDer == null) return "Downloaded APK has no signer certificate"
        if (!ReleaseSigner.matches(signerCertDer, expectedSha256Hex)) {
            return "Downloaded APK is not signed by the release key"
        }
        if (versionCode != update.versionCode.toLong()) {
            return "Downloaded APK version does not match the release"
        }
        return null
    }
}
