package com.cosmic.kdeconnect.core.sftp

import org.apache.sshd.SshServer
import org.apache.sshd.common.NamedFactory
import org.apache.sshd.common.cipher.AES128CBC
import org.apache.sshd.common.cipher.AES128CTR
import org.apache.sshd.common.cipher.AES256CBC
import org.apache.sshd.common.cipher.AES256CTR
import org.apache.sshd.common.file.FileSystemFactory
import org.apache.sshd.common.io.mina.MinaServiceFactoryFactory
import org.apache.sshd.common.keyprovider.AbstractKeyPairProvider
import org.apache.sshd.common.mac.HMACSHA1
import org.apache.sshd.common.mac.HMACSHA256
import org.apache.sshd.common.mac.HMACSHA512
import org.apache.sshd.common.signature.SignatureECDSA
import org.apache.sshd.common.signature.SignatureRSA
import org.apache.sshd.common.util.SecurityUtils
import org.apache.sshd.server.PasswordAuthenticator
import org.apache.sshd.server.kex.DHG14
import org.apache.sshd.server.kex.DHGEX256
import org.apache.sshd.server.kex.ECDHP256
import org.apache.sshd.server.sftp.SftpSubsystem
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec

/**
 * Pure JVM / Android gömülü SFTP sunucusu (Apache MINA SSHD 0.14.0).
 * - Standart JCA (Conscrypt/SunJCE) kullanır (`SecurityUtils.setRegisterBouncyCastle(false)`).
 * - ECDSA P-256 (`ecdsa-sha2-nistp256`) + RSA-2048 (`ssh-rsa`) anahtar çifti ile hem modern
 *   OpenSSH 9+/10+ (Arch/CachyOS `sshfs`) hem de eski istemcilerle doğrudan el sıkışır.
 */
class CosmicSftpServer(
    private val rootsProvider: () -> Map<String, VirtualFsNode>,
    val username: String = DEFAULT_USER,
) {
    private val lock = Any()
    private var sshd: SshServer? = null
    private val hostKeyPairs: List<KeyPair> by lazy { generateHostKeyPairs() }

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var password: String = ""
        private set

    val isRunning: Boolean
        get() = synchronized(lock) { sshd != null }

    fun start(preferredFirstPort: Int = 1739): Result<Int> = synchronized(lock) {
        sshd?.let { return Result.success(port) }

        return runCatching {
            // Android'de sistemin kısmi "BC" sağlayıcısıyla çakışmaması için standart JCA'yı kullan
            SecurityUtils.setRegisterBouncyCastle(false)

            val freshPassword = generateRandomPassword()
            val candidatePorts = buildList {
                if (preferredFirstPort == 0) {
                    add(0)
                } else {
                    for (p in preferredFirstPort..1764) add(p)
                    add(0)
                }
            }

            var startedServer: SshServer? = null
            var lastError: Throwable? = null

            for (candidate in candidatePorts) {
                val server = buildServerInstance(candidate, freshPassword)
                try {
                    server.start()
                    startedServer = server
                    break
                } catch (err: Throwable) {
                    lastError = err
                    runCatching { server.stop(true) }
                }
            }

            val active = startedServer ?: throw (lastError ?: IllegalStateException("SFTP portu açılamadı"))
            sshd = active
            port = active.port
            password = freshPassword
            port
        }
    }

    fun stop() {
        synchronized(lock) {
            val current = sshd ?: return
            sshd = null
            port = 0
            password = ""
            runCatching { current.stop(true) }
        }
    }

    private fun buildServerInstance(bindPort: Int, expectedPassword: String): SshServer {
        val server = SshServer.setUpDefaultServer()
        server.ioServiceFactoryFactory = MinaServiceFactoryFactory()
        server.port = bindPort
        server.keyPairProvider = object : AbstractKeyPairProvider() {
            override fun loadKeys(): Iterable<KeyPair> = hostKeyPairs
        }
        server.keyExchangeFactories = listOf(
            ECDHP256.Factory(),
            DHGEX256.Factory(),
            DHG14.Factory(),
        )
        server.cipherFactories = listOf(
            AES128CTR.Factory(),
            AES256CTR.Factory(),
            AES128CBC.Factory(),
            AES256CBC.Factory(),
        )
        server.macFactories = listOf(
            HMACSHA256.Factory(),
            HMACSHA512.Factory(),
            HMACSHA1.Factory(),
        )
        server.signatureFactories = listOf(
            SignatureECDSA.NISTP256Factory(),
            SignatureRSA.Factory(),
        )
        server.subsystemFactories = listOf<NamedFactory<org.apache.sshd.server.Command>>(
            SftpSubsystem.Factory(),
        )
        server.fileSystemFactory = FileSystemFactory { _ ->
            VirtualSftpFileSystemView(rootsProvider = rootsProvider, username = username)
        }
        server.passwordAuthenticator = PasswordAuthenticator { user, pass, _ ->
            if (user != username || pass == null) return@PasswordAuthenticator false
            MessageDigest.isEqual(
                pass.toByteArray(Charsets.UTF_8),
                expectedPassword.toByteArray(Charsets.UTF_8),
            )
        }
        return server
    }

    private fun generateHostKeyPairs(): List<KeyPair> {
        val list = mutableListOf<KeyPair>()
        runCatching {
            val ecGen = KeyPairGenerator.getInstance("EC")
            ecGen.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            list.add(ecGen.generateKeyPair())
        }
        runCatching {
            val rsaGen = KeyPairGenerator.getInstance("RSA")
            rsaGen.initialize(2048, SecureRandom())
            list.add(rsaGen.generateKeyPair())
        }
        return list
    }

    private fun generateRandomPassword(length: Int = 24): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val rnd = SecureRandom()
        return buildString(length) {
            repeat(length) { append(alphabet[rnd.nextInt(alphabet.length)]) }
        }
    }

    companion object {
        const val DEFAULT_USER = "kdeconnect"
    }
}
