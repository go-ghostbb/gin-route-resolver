package com.ghostbb.ginrouteresolver.licensing

import java.io.ByteArrayInputStream
import java.security.Signature
import java.security.cert.CertPathBuilder
import java.security.cert.CertPathValidator
import java.security.cert.CertStore
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.util.Base64
import kotlin.math.abs

/**
 * 驗證 Marketplace 授權戳記（confirmation stamp）的簽章，避免戳記被偽造。
 * 邏輯照抄 JetBrains 官方範例 CheckLicense（marketplace-makemecoffee-plugin）：
 *
 *   - `key:...`   ：JetBrains Account 或啟用碼取得的授權，以 JetProfile CA 簽發的憑證簽章
 *   - `stamp:...` ：Floating License Server 的票證，以 License Servers CA 簽發的憑證簽章，且須在一小時內
 *   - 其他（包括 `eval:`）：無法驗證，一律視為沒有授權
 *
 * 根憑證放在 resources/licensing 底下的 .pem 檔（取自官方範例，已用 openssl 驗證自簽章）。
 */
internal object GinLicenseVerifier {
    private const val KEY_PREFIX = "key:"
    private const val STAMP_PREFIX = "stamp:"
    private const val TIMESTAMP_VALIDITY_PERIOD_MS = 60 * 60 * 1000L // 授權伺服器票證的有效期：1 小時
    private val ROOT_CERTIFICATE_RESOURCES = listOf("/licensing/jetprofile-ca.pem", "/licensing/license-servers-ca.pem")

    private val rootCertificates: List<X509Certificate> by lazy {
        val factory = CertificateFactory.getInstance("X.509")
        ROOT_CERTIFICATE_RESOURCES.map { path ->
            val bytes = GinLicenseVerifier::class.java.getResourceAsStream(path)?.use { it.readBytes() }
                ?: error("missing root certificate $path")
            factory.generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
        }
    }

    /** 戳記是否為 JetBrains 簽發的有效授權。 */
    fun isValid(stamp: String, now: Long = System.currentTimeMillis()): Boolean = when {
        stamp.startsWith(KEY_PREFIX) -> isKeyValid(stamp.removePrefix(KEY_PREFIX))
        stamp.startsWith(STAMP_PREFIX) -> isLicenseServerStampValid(stamp.removePrefix(STAMP_PREFIX), now)
        else -> false
    }

    /** 格式：`licenseId-授權內容(base64)-簽章(base64)-憑證(base64)`。 */
    private fun isKeyValid(key: String): Boolean {
        val parts = key.split("-")
        if (parts.size != 4) return false
        val (licenseId, licensePartBase64, signatureBase64, certBase64) = parts
        return runCatching {
            val decoder = Base64.getMimeDecoder()
            val sig = Signature.getInstance("SHA1withRSA")
            // 不檢查憑證是否過期（永久授權的 fallback 也用同一把 key），只確認是 JetBrains 簽發的
            sig.initVerify(createCertificate(decoder.decode(certBase64), emptyList(), checkValidityAtCurrentDate = false))
            val licenseBytes = decoder.decode(licensePartBase64)
            sig.update(licenseBytes)
            if (!sig.verify(decoder.decode(signatureBase64))) return false
            // 簽章內容中的 licenseId 必須與戳記開頭一致
            String(licenseBytes, Charsets.UTF_8).contains("\"licenseId\":\"$licenseId\"")
        }.getOrDefault(false)
    }

    /** 格式：`預期 machineId:時間戳:machineId:簽章演算法:簽章:憑證[:中繼憑證...]`（皆為 base64）。 */
    private fun isLicenseServerStampValid(serverStamp: String, now: Long): Boolean = runCatching {
        val parts = serverStamp.split(":")
        val decoder = Base64.getMimeDecoder()
        val expectedMachineId = parts[0]
        val timeStamp = parts[1].toLong()
        val machineId = parts[2]
        val signatureType = parts[3]
        val signatureBytes = decoder.decode(parts[4])
        val certBytes = decoder.decode(parts[5])
        val intermediate = parts.drop(6).map { decoder.decode(it) }

        val sig = Signature.getInstance(signatureType)
        // 授權伺服器的憑證過期就不可信，要檢查目前日期
        sig.initVerify(createCertificate(certBytes, intermediate, checkValidityAtCurrentDate = true))
        sig.update("$timeStamp:$machineId".toByteArray(Charsets.UTF_8))
        sig.verify(signatureBytes) && expectedMachineId == machineId && abs(now - timeStamp) < TIMESTAMP_VALIDITY_PERIOD_MS
    }.getOrDefault(false)

    /** 建立憑證並確認它能串到 JetBrains 根憑證；串不到時丟出例外。 */
    private fun createCertificate(certBytes: ByteArray, intermediateCerts: List<ByteArray>, checkValidityAtCurrentDate: Boolean): X509Certificate {
        val factory = CertificateFactory.getInstance("X.509")
        val cert = factory.generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
        val allCerts = HashSet<Certificate>()
        allCerts += cert
        intermediateCerts.forEach { allCerts += factory.generateCertificate(ByteArrayInputStream(it)) }

        val selector = X509CertSelector().apply { certificate = cert }
        val anchors = rootCertificates.map { TrustAnchor(it, null) }.toSet()
        val params = PKIXBuilderParameters(anchors, selector).apply {
            isRevocationEnabled = false
            // 不檢查目前日期時，改以憑證生效日驗證，結果不受檢查當下的時間影響
            if (!checkValidityAtCurrentDate) date = cert.notBefore
            addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(allCerts)))
        }
        val path = CertPathBuilder.getInstance("PKIX").build(params).certPath
        CertPathValidator.getInstance("PKIX").validate(path, params)
        return cert
    }

    /** 給測試用：根憑證都能載入。 */
    fun rootCertificateSubjects(): List<String> = rootCertificates.map { it.subjectX500Principal.name }
}
