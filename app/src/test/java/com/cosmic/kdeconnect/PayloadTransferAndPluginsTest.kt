package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.crypto.DeviceCertificateManager
import com.cosmic.kdeconnect.core.network.TlsPayloadTransfer
import com.cosmic.kdeconnect.core.plugins.SharePlugin
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

class PayloadTransferAndPluginsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stage4PacketsSerializeCleanly() {
        val bat = NetworkPacket.battery(currentCharge = 14, isCharging = false)
        val batDecoded = NetworkPacket.parseLine(bat.toWire())!!
        assertEquals("kdeconnect.battery", batDecoded.type)
        assertEquals(14, batDecoded.bodyInt("currentCharge"))
        assertEquals(false, batDecoded.bodyBool("isCharging"))
        assertEquals(1, batDecoded.bodyInt("thresholdEvent"))

        val sig = NetworkPacket.connectivityReport(mapOf("0" to ("5G" to 4)))
        val sigWire = sig.toWire()
        assertTrue(sigWire.contains("\"networkType\":\"5G\""))
        assertTrue(sigWire.contains("\"signalStrength\":4"))

        val clip = NetworkPacket.clipboardConnect("Merhaba COSMIC", timestampMs = 1760000111L)
        val clipDecoded = NetworkPacket.parseLine(clip.toWire())!!
        assertEquals("kdeconnect.clipboard.connect", clipDecoded.type)
        assertEquals("Merhaba COSMIC", clipDecoded.bodyString("content"))
        assertEquals(1760000111L, clipDecoded.bodyLong("timestamp"))

        val shareFile = NetworkPacket.shareFile("foto.jpg", payloadSize = 4096L, port = 1739)
        val shareDecoded = NetworkPacket.parseLine(shareFile.toWire())!!
        assertEquals("kdeconnect.share.request", shareDecoded.type)
        assertEquals("foto.jpg", shareDecoded.bodyString("filename"))
        assertEquals(4096L, shareDecoded.payloadSize)
        assertEquals(1739, shareDecoded.payloadTransferPort())
    }

    @Test
    fun sanitizeFilenameStripsTraversalAndIllegalChars() {
        assertEquals("passwd", TlsPayloadTransfer.sanitizeFilename("../../etc/passwd"))
        assertEquals("rapor_2026.pdf", TlsPayloadTransfer.sanitizeFilename("C:\\Users\\test\\rapor_2026.pdf"))
        assertEquals("foto1.png", TlsPayloadTransfer.sanitizeFilename("foto:1?.png"))
        assertTrue(TlsPayloadTransfer.sanitizeFilename("///").startsWith("dosya_"))
        assertEquals("1.50 MB", SharePlugin.formatBytes((1.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun loopbackMtlsFileTransferMatchesBytesAndProgress() = runBlocking {
        val phoneMgr = DeviceCertificateManager(tempFolder.newFolder("tx_phone"))
        val pcMgr = DeviceCertificateManager(tempFolder.newFolder("tx_pc"))
        val phoneId = phoneMgr.loadOrCreate()
        val pcId = pcMgr.loadOrCreate()
        val phoneSsl = phoneMgr.createSslContext(phoneId)
        val pcSsl = pcMgr.createSslContext(pcId)

        val payload = ByteArray(256 * 1024) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        val server = TlsPayloadTransfer.bindTransferServer(preferredFirstPort = 0)
        val port = server.localPort
        val progressTicks = AtomicInteger(0)

        val senderDeferred = async {
            TlsPayloadTransfer.servePayload(
                server = server,
                sslContext = phoneSsl,
                expectedFingerprint = pcId.fingerprint,
                inputStream = ByteArrayInputStream(payload),
                totalBytes = payload.size.toLong(),
                onProgress = { progressTicks.incrementAndGet() },
            )
        }

        val out = ByteArrayOutputStream(payload.size)
        val receiverResult = TlsPayloadTransfer.receivePayload(
            host = "127.0.0.1",
            port = port,
            sslContext = pcSsl,
            expectedFingerprint = phoneId.fingerprint,
            outputStream = out,
            expectedSize = payload.size.toLong(),
        )
        val senderResult = senderDeferred.await()

        assertTrue("Sender failed: ${senderResult.exceptionOrNull()}", senderResult.isSuccess)
        assertTrue("Receiver failed: ${receiverResult.exceptionOrNull()}", receiverResult.isSuccess)
        assertEquals(payload.size.toLong(), senderResult.getOrNull())
        assertEquals(payload.size.toLong(), receiverResult.getOrNull())
        assertArrayEquals(payload, out.toByteArray())
        assertTrue(progressTicks.get() >= 1)
    }

    @Test
    fun payloadTransferRejectsWrongFingerprint() = runBlocking {
        val phoneMgr = DeviceCertificateManager(tempFolder.newFolder("tx_bad_phone"))
        val pcMgr = DeviceCertificateManager(tempFolder.newFolder("tx_bad_pc"))
        val phoneId = phoneMgr.loadOrCreate()
        val pcId = pcMgr.loadOrCreate()
        val phoneSsl = phoneMgr.createSslContext(phoneId)
        val pcSsl = pcMgr.createSslContext(pcId)

        val server = TlsPayloadTransfer.bindTransferServer(preferredFirstPort = 0)
        val port = server.localPort

        val senderDeferred = async {
            TlsPayloadTransfer.servePayload(
                server = server,
                sslContext = phoneSsl,
                expectedFingerprint = pcId.fingerprint,
                inputStream = ByteArrayInputStream("gizli-veri".toByteArray()),
                totalBytes = 10L,
            )
        }

        val out = ByteArrayOutputStream()
        val recv = TlsPayloadTransfer.receivePayload(
            host = "127.0.0.1",
            port = port,
            sslContext = pcSsl,
            expectedFingerprint = "AA:BB:CC:DD:EE:FF:00:11",
            outputStream = out,
            expectedSize = 10L,
        )
        senderDeferred.await()

        assertTrue(recv.isFailure)
        val msg = recv.exceptionOrNull()?.message
        assertNotNull(msg)
        assertTrue(msg!!.contains("sertifika uyuşmazlığı"))
        assertEquals(0, out.size())
    }
}
