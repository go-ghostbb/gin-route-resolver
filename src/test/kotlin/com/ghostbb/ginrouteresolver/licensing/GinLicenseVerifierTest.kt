package com.ghostbb.ginrouteresolver.licensing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

/**
 * 沒有真的 JetBrains 授權可測，這裡確認：根憑證能載入、偽造或格式錯誤的戳記一律被拒。
 */
class GinLicenseVerifierTest {

    @Test
    fun rootCertificatesLoad() {
        assertEquals(listOf("CN=JetProfile CA", "CN=License Servers CA"), GinLicenseVerifier.rootCertificateSubjects())
    }

    @Test
    fun prefixAloneIsNotEnough() {
        for (stamp in listOf("", "key:", "stamp:", "eval:", "eval:99999999999999", "key:a-b-c-d", "stamp:a:1:a:SHA1withRSA:AA:AA", "unknown:x")) {
            assertFalse(stamp, GinLicenseVerifier.isValid(stamp))
        }
    }

    /** 自己產生金鑰與自簽憑證簽出的授權：簽章本身正確，但憑證不是 JetBrains 簽發的，必須被拒。 */
    @Test
    fun selfSignedLicenseIsRejected() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val license = """{"licenseId":"FAKE123","products":[{"code":"PGINROUTERESOLV"}]}""".toByteArray()
        val signature = Signature.getInstance("SHA1withRSA").apply { initSign(keys.private); update(license) }.sign()
        val b64 = Base64.getEncoder()
        // 憑證部分用 JetBrains 根憑證本身：可以解析，但它不是簽這份授權的金鑰，簽章驗證會失敗
        val rootPem = GinLicenseVerifier::class.java.getResource("/licensing/jetprofile-ca.pem")!!.readText()
        val rootDer = rootPem.lines().filter { !it.startsWith("-----") }.joinToString("")
        val stamp = "key:FAKE123-${b64.encodeToString(license)}-${b64.encodeToString(signature)}-$rootDer"
        assertFalse(GinLicenseVerifier.isValid(stamp))
    }
}
