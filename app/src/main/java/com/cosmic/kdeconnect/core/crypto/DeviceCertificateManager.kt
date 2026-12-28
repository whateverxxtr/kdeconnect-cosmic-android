package com.cosmic.kdeconnect.core.crypto

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.UUID
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class LocalIdentity(
    val deviceId: String,
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val fingerprint: String,
) {
    val shortFingerprint: String
        get() = CertificateUtils.shortFingerprint(fingerprint)
}

object CertificateUtils {
    fun sha256Fingerprint(cert: X509Certificate): String = sha256Fingerprint(cert.encoded)

    fun sha256Fingerprint(der: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(der)
        return digest.joinToString(":") { b -> "%02X".format(b.toInt() and 0xFF) }
    }

    fun shortFingerprint(fp: String): String =
        fp.split(":").take(8).joinToString(":")

    /**
     * X.509 sertifikasının Subject CommonName (KDE Connect deviceId) alanını döndürür.
     */
    fun extractCommonName(cert: X509Certificate): String? {
        return try {
            val x500 = X500Name(cert.subjectX500Principal.name)
            val rdns = x500.getRDNs(BCStyle.CN)
            rdns.firstOrNull()?.first?.value?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            val dn = cert.subjectX500Principal.name
            Regex("""(?:^|,\s*)CN=([^,]+)""").find(dn)?.groupValues?.getOrNull(1)?.trim()
        }
    }

    /**
     * KDE Connect Protokol v8 eşleştirme doğrulama kodu (8 haneli SHA-256 hex).
     * Her iki cihaz da aynı iki açık anahtarı sözlük sırasıyla (büyük olan önce) + zaman damgasını
     * SHA-256'dan geçirerek birebir aynı doğrulama kodunu üretir.
     */
    fun computeV8VerificationKey(
        localPubKeyDer: ByteArray,
        remotePubKeyDer: ByteArray,
        timestampSeconds: Long,
    ): String {
        val cmp = compareUnsignedBytes(localPubKeyDer, remotePubKeyDer)
        val first = if (cmp >= 0) localPubKeyDer else remotePubKeyDer
        val second = if (cmp >= 0) remotePubKeyDer else localPubKeyDer
        val md = MessageDigest.getInstance("SHA-256")
        md.update(first)
        md.update(second)
        md.update(timestampSeconds.toString().toByteArray(Charsets.UTF_8))
        val digest = md.digest()
        return digest.take(4).joinToString("") { b -> "%02X".format(b.toInt() and 0xFF) }
    }

    private fun compareUnsignedBytes(a: ByteArray, b: ByteArray): Int {
        val minLen = minOf(a.size, b.size)
        for (i in 0 until minLen) {
            val av = a[i].toInt() and 0xFF
            val bv = b[i].toInt() and 0xFF
            if (av != bv) return av.compareTo(bv)
        }
        return a.size.compareTo(b.size)
    }
}

class DeviceCertificateManager(private val stateDir: File) {
    private val deviceIdFile = File(stateDir, "device_id.txt")
    private val keyFile = File(stateDir, "device_key.pkcs8")
    private val certFile = File(stateDir, "device_cert.der")

    fun loadOrCreate(): LocalIdentity {
        stateDir.mkdirs()
        val deviceId = loadOrCreateDeviceId()

        if (keyFile.isFile && certFile.isFile) {
            runCatching {
                val keyBytes = keyFile.readBytes()
                val certBytes = certFile.readBytes()
                val privateKey = decodePrivateKey(keyBytes)
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
                cert.checkValidity()
                if (CertificateUtils.extractCommonName(cert) == deviceId) {
                    return LocalIdentity(
                        deviceId = deviceId,
                        privateKey = privateKey,
                        certificate = cert,
                        fingerprint = CertificateUtils.sha256Fingerprint(cert),
                    )
                }
            }
        }

        val (privateKey, cert) = generateSelfSignedEcIdentity(deviceId)
        keyFile.writeBytes(privateKey.encoded)
        certFile.writeBytes(cert.encoded)
        return LocalIdentity(
            deviceId = deviceId,
            privateKey = privateKey,
            certificate = cert,
            fingerprint = CertificateUtils.sha256Fingerprint(cert),
        )
    }

    fun createSslContext(identity: LocalIdentity): SSLContext {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        val pass = "cosmic".toCharArray()
        ks.setKeyEntry("kdeconnect", identity.privateKey, pass, arrayOf(identity.certificate))

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, pass)

        // KDE Connect kendi sertifika sabitlemesini (TOFU + SHA-256 pinning) uygular;
        // CA doğrulaması yerine el sıkışma sonrası SHA-256 parmak izi TrustedDeviceStore ile denetlenir.
        val trustAllForPinning = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )

        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, trustAllForPinning, SecureRandom())
        return ctx
    }

    private fun loadOrCreateDeviceId(): String {
        if (deviceIdFile.isFile) {
            val existing = deviceIdFile.readText().trim()
            if (existing.length in 32..38 && existing.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
                return existing
            }
        }
        // KDE Connect v8 uyumlu UUIDv4 (tireler alt çizgiyle değiştirilmiş 36 karakter)
        val fresh = UUID.randomUUID().toString().replace('-', '_')
        deviceIdFile.writeText(fresh)
        return fresh
    }

    private fun decodePrivateKey(pkcs8: ByteArray): PrivateKey {
        val spec = PKCS8EncodedKeySpec(pkcs8)
        return runCatching { KeyFactory.getInstance("EC").generatePrivate(spec) }
            .getOrElse { KeyFactory.getInstance("RSA").generatePrivate(spec) }
    }

    private fun generateSelfSignedEcIdentity(deviceId: String): Pair<PrivateKey, X509Certificate> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair: KeyPair = kpg.generateKeyPair()

        val subject = X500NameBuilder(BCStyle.INSTANCE)
            .addRDN(BCStyle.CN, deviceId)
            .addRDN(BCStyle.O, "KDE Connect COSMIC")
            .addRDN(BCStyle.OU, "Android")
            .build()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)
        val serial = BigInteger(128, SecureRandom()).abs().max(BigInteger.ONE)

        val builder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            pair.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withECDSA").build(pair.private)
        val holder = builder.build(signer)
        val cert = JcaX509CertificateConverter().getCertificate(holder)
        return pair.private to cert
    }
}
