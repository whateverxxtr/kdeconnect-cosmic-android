package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.crypto.DeviceCertificateManager
import com.cosmic.kdeconnect.core.crypto.PinStatus
import com.cosmic.kdeconnect.core.crypto.TrustedDeviceStore
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.PacketListener
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

class CoreNetworkEngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun networkPacketWireRoundTripAndSanitize() {
        assertEquals(
            "Galaxy S22 Ultra",
            NetworkPacket.sanitizeDeviceName("  Galaxy S22: Ultra! (Pro)  ").take(16),
        )
        assertEquals(
            "Galaxy S22 Ultra Pro",
            NetworkPacket.sanitizeDeviceName("Galaxy S22: Ultra! (Pro)"),
        )
        assertEquals("Android-COSMIC", NetworkPacket.sanitizeDeviceName("...!!!"))

        val pkt = NetworkPacket.identity(
            deviceId = "12345678_1234_4123_8123_123456789abc",
            deviceName = "S22 Ultra!",
            tcpPort = 1716,
        )
        val wire = pkt.toWire()
        assertTrue(wire.endsWith("\n"))

        val decoded = NetworkPacket.parseLine(wire)
        assertNotNull(decoded)
        assertEquals("kdeconnect.identity", decoded!!.type)
        assertEquals("12345678_1234_4123_8123_123456789abc", decoded.bodyString("deviceId"))
        assertEquals("S22 Ultra", decoded.bodyString("deviceName"))
        assertEquals(8, decoded.bodyInt("protocolVersion"))
        assertEquals(1716, decoded.bodyInt("tcpPort"))
    }

    @Test
    fun certificatePersistenceAndSymmetricV8VerificationKey() {
        val dirA = tempFolder.newFolder("certA")
        val dirB = tempFolder.newFolder("certB")

        val mgrA = DeviceCertificateManager(dirA)
        val firstA = mgrA.loadOrCreate()
        val reloadedA = mgrA.loadOrCreate()
        assertEquals(firstA.deviceId, reloadedA.deviceId)
        assertEquals(firstA.fingerprint, reloadedA.fingerprint)
        assertEquals(firstA.deviceId, CertificateUtils.extractCommonName(firstA.certificate))

        val idB = DeviceCertificateManager(dirB).loadOrCreate()
        val ts = 1_760_000_123L
        val keyFromA = CertificateUtils.computeV8VerificationKey(
            localPubKeyDer = firstA.certificate.publicKey.encoded,
            remotePubKeyDer = idB.certificate.publicKey.encoded,
            timestampSeconds = ts,
        )
        val keyFromB = CertificateUtils.computeV8VerificationKey(
            localPubKeyDer = idB.certificate.publicKey.encoded,
            remotePubKeyDer = firstA.certificate.publicKey.encoded,
            timestampSeconds = ts,
        )
        assertEquals(8, keyFromA.length)
        assertEquals(keyFromA, keyFromB)
    }

    @Test
    fun trustedDeviceStorePinVerifyMismatchAndReload() {
        val dir = tempFolder.newFolder("store")
        val store = TrustedDeviceStore(dir)
        val peerId = "cachyos_pc_0001_0002_0003_000400050006"
        val fp = "AA:BB:CC:DD:EE:FF:00:11"

        assertEquals(PinStatus.Untrusted, store.verify(peerId, fp))
        store.pin(peerId, "CachyOS-COSMIC", fp, "192.168.1.42", 1716)
        assertEquals(PinStatus.Trusted, store.verify(peerId, fp))
        assertTrue(store.verify(peerId, "11:22:33:44") is PinStatus.Mismatch)

        store.addManualHost("100.64.0.10:1716")
        val reloaded = TrustedDeviceStore(dir)
        assertEquals(PinStatus.Trusted, reloaded.verify(peerId, fp))
        assertEquals(listOf("100.64.0.10:1716"), reloaded.listManualHosts())

        reloaded.removeManualHost("100.64.0.10:1716")
        assertTrue(reloaded.listManualHosts().isEmpty())
    }

    @Test
    fun loopbackMtlsHandshakeBidirectionalPairingAndEncryptedPing() = runBlocking {
        val phoneDir = tempFolder.newFolder("phone_engine")
        val pcDir = tempFolder.newFolder("pc_engine")

        val phoneEngine = CosmicNetworkEngine(
            stateDir = phoneDir,
            deviceNameProvider = { "Galaxy S22 Ultra" },
            enableUdpDiscovery = false,
        )
        val pcEngine = CosmicNetworkEngine(
            stateDir = pcDir,
            deviceNameProvider = { "CachyOS-COSMIC" },
            enableUdpDiscovery = false,
        )

        val receivedOnPc = CopyOnWriteArrayList<NetworkPacket>()
        pcEngine.addPacketListener(
            PacketListener { _, packet, _ ->
                receivedOnPc.add(packet)
            },
        )

        try {
            phoneEngine.start(preferredTcpPort = 0)
            pcEngine.start(preferredTcpPort = 0)
            assertTrue(phoneEngine.localTcpPort > 0)
            assertTrue(pcEngine.localTcpPort > 0)

            // 1. Giden TCP -> açık kimlik -> rol dönüşümlü mTLS -> v8 şifreli kimlik
            phoneEngine.connectDirect("127.0.0.1", pcEngine.localTcpPort)

            assertTrue(
                "Telefon ve PC mTLS el sıkışması tamamlanamadı",
                waitUntil(8_000) {
                    phoneEngine.snapshot.value.connectedDevices.any { it.deviceId == pcEngine.identity.deviceId } &&
                        pcEngine.snapshot.value.connectedDevices.any { it.deviceId == phoneEngine.identity.deviceId }
                },
            )

            // Başlangıçta eşli olmamalı; eşli değilken gönderilen ping yok sayılmalı
            assertFalse(phoneEngine.snapshot.value.connectedDevices.first().paired)
            assertTrue(phoneEngine.sendPacket(pcEngine.identity.deviceId, NetworkPacket.ping("Reddedilmeli")))
            delay(250)
            assertTrue(receivedOnPc.isEmpty())

            // 2. Telefondan eşleştirme isteği + her iki tarafta aynı v8 doğrulama kodu
            phoneEngine.requestPair(pcEngine.identity.deviceId)
            assertTrue(
                "PC tarafında eşleştirme isteği alınamadı",
                waitUntil(5_000) {
                    pcEngine.snapshot.value.pendingPairRequests.any { it.deviceId == phoneEngine.identity.deviceId }
                },
            )

            val phoneCode = phoneEngine.snapshot.value.connectedDevices
                .first { it.deviceId == pcEngine.identity.deviceId }
                .outgoingVerificationKey
            val pcCode = pcEngine.snapshot.value.pendingPairRequests
                .first { it.deviceId == phoneEngine.identity.deviceId }
                .verificationKey
            assertNotNull(phoneCode)
            assertEquals(phoneCode, pcCode)

            // 3. PC eşleştirmeyi kabul edince iki tarafta da sertifika sabitlenir
            pcEngine.acceptPair(phoneEngine.identity.deviceId)
            assertTrue(
                "İki tarafta eşleştirme tamamlanamadı",
                waitUntil(5_000) {
                    phoneEngine.snapshot.value.connectedDevices.any {
                        it.deviceId == pcEngine.identity.deviceId && it.paired
                    } && pcEngine.snapshot.value.connectedDevices.any {
                        it.deviceId == phoneEngine.identity.deviceId && it.paired
                    }
                },
            )

            // 4. Şifreli kanal üzerinden ping iletimi
            assertTrue(phoneEngine.sendPacket(pcEngine.identity.deviceId, NetworkPacket.ping("Selam COSMIC!")))
            assertTrue(
                "Şifreli ping PC tarafında alınamadı",
                waitUntil(5_000) {
                    receivedOnPc.any {
                        it.type == "kdeconnect.ping" && it.bodyString("message") == "Selam COSMIC!"
                    }
                },
            )
        } finally {
            phoneEngine.stop()
            pcEngine.stop()
        }

        // 5. Yeniden başlatma sonrası sabitlenmiş sertifika ile otomatik eşli bağlantı
        val phoneRestarted = CosmicNetworkEngine(
            stateDir = phoneDir,
            deviceNameProvider = { "Galaxy S22 Ultra" },
            enableUdpDiscovery = false,
        )
        val pcRestarted = CosmicNetworkEngine(
            stateDir = pcDir,
            deviceNameProvider = { "CachyOS-COSMIC" },
            enableUdpDiscovery = false,
        )
        try {
            phoneRestarted.start(preferredTcpPort = 0)
            pcRestarted.start(preferredTcpPort = 0)
            phoneRestarted.connectDirect("127.0.0.1", pcRestarted.localTcpPort)

            assertTrue(
                "Sabitlenmiş eş otomatik eşli olarak yeniden bağlanamadı",
                waitUntil(8_000) {
                    phoneRestarted.snapshot.value.connectedDevices.any {
                        it.deviceId == pcRestarted.identity.deviceId && it.paired
                    }
                },
            )
        } finally {
            phoneRestarted.stop()
            pcRestarted.stop()
        }
    }

    @Test
    fun certificateMismatchRejectedOnReconnect() = runBlocking {
        val phoneDir = tempFolder.newFolder("phone_mismatch")
        val pcDir = tempFolder.newFolder("pc_mismatch")

        val phoneEngine = CosmicNetworkEngine(
            stateDir = phoneDir,
            deviceNameProvider = { "Galaxy S22 Ultra" },
            enableUdpDiscovery = false,
        )
        val pcEngine = CosmicNetworkEngine(
            stateDir = pcDir,
            deviceNameProvider = { "CachyOS-COSMIC" },
            enableUdpDiscovery = false,
        )

        // Telefon deposuna PC ID'si için sahte bir parmak izi sabitle
        phoneEngine.trustedStore.pin(
            deviceId = pcEngine.identity.deviceId,
            name = "CachyOS-COSMIC",
            fingerprint = "00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF",
        )

        try {
            phoneEngine.start(preferredTcpPort = 0)
            pcEngine.start(preferredTcpPort = 0)
            phoneEngine.connectDirect("127.0.0.1", pcEngine.localTcpPort)

            assertTrue(
                "Sertifika uyuşmazlığı günlüğe düşmedi",
                waitUntil(5_000) {
                    phoneEngine.snapshot.value.recentLogs.any { it.contains("Sertifika uyuşmazlığı") }
                },
            )
            assertTrue(phoneEngine.snapshot.value.connectedDevices.isEmpty())
        } finally {
            phoneEngine.stop()
            pcEngine.stop()
        }
    }

    @Test
    fun qrAutoPairConnectsAndRequestsPairAutomatically() = runBlocking {
        val phoneDir = tempFolder.newFolder("phone_qr")
        val pcDir = tempFolder.newFolder("pc_qr")

        val phoneEngine = CosmicNetworkEngine(
            stateDir = phoneDir,
            deviceNameProvider = { "Galaxy S22 Ultra" },
            enableUdpDiscovery = false,
        )
        val pcEngine = CosmicNetworkEngine(
            stateDir = pcDir,
            deviceNameProvider = { "CachyOS-COSMIC" },
            enableUdpDiscovery = false,
        )

        try {
            phoneEngine.start(preferredTcpPort = 0)
            pcEngine.start(preferredTcpPort = 0)

            phoneEngine.addManualHostAndConnect("127.0.0.1:${pcEngine.localTcpPort}", autoPair = true)

            assertTrue(
                "QR otomatik eşleştirme isteği PC tarafına ulaşmadı",
                waitUntil(8_000) {
                    pcEngine.snapshot.value.pendingPairRequests.any {
                        it.deviceId == phoneEngine.identity.deviceId && it.verificationKey != null
                    }
                },
            )
            assertTrue(phoneEngine.snapshot.value.manualHosts.contains("127.0.0.1:${pcEngine.localTcpPort}"))
        } finally {
            phoneEngine.stop()
            pcEngine.stop()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            delay(40)
        }
        return predicate()
    }
}
