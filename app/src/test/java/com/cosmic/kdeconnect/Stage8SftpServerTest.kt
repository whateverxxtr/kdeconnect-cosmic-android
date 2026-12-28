package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.sftp.CosmicSftpServer
import com.cosmic.kdeconnect.core.sftp.JavaFileVirtualNode
import com.cosmic.kdeconnect.core.sftp.SftpFolderStore
import com.cosmic.kdeconnect.core.sftp.VirtualSftpFileSystemView
import org.apache.sshd.SshClient
import org.apache.sshd.client.SftpClient
import org.apache.sshd.common.util.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Stage8SftpServerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun virtualFilesystemNormalizesAndBlocksEscape() {
        assertEquals("/", VirtualSftpFileSystemView.normalizePath("/../../.."))
        assertEquals("/DCIM/Camera", VirtualSftpFileSystemView.normalizePath("/DCIM//sub/../Camera/"))
        assertEquals("DCIM", SftpFolderStore.sanitizeMountSegment("  DCIM/  "))
        assertEquals("DCIM_2", SftpFolderStore.uniqueMountName("DCIM", setOf("dcim")))

        val dcim = tempFolder.newFolder("dcim")
        File(dcim, "hello.txt").writeText("Merhaba COSMIC")

        val view = VirtualSftpFileSystemView(
            rootsProvider = { mapOf("DCIM" to JavaFileVirtualNode(dcim)) },
        )
        val root = view.getFile("/")
        assertTrue(root.isDirectory)
        assertEquals(listOf("DCIM"), root.listSshFiles().map { it.name })

        val file = view.getFile("/DCIM/hello.txt")
        assertTrue(file.doesExist())
        assertTrue(file.isFile)
        assertEquals(14L, file.size)

        val escaped = view.getFile("/DCIM/../../etc/passwd")
        assertFalse(escaped.doesExist())
    }

    @Test
    fun liveSftpServerLoopbackAuthListDownloadAndUpload() {
        SecurityUtils.setRegisterBouncyCastle(false)
        val dcim = tempFolder.newFolder("sftp_dcim")
        val download = tempFolder.newFolder("sftp_download")
        File(dcim, "foto.txt").writeText("S22 Ultra Foto Verisi 12345")

        val server = CosmicSftpServer(
            rootsProvider = {
                linkedMapOf(
                    "DCIM" to JavaFileVirtualNode(dcim),
                    "Download" to JavaFileVirtualNode(download),
                )
            },
        )
        val startRes = server.start(preferredFirstPort = 0)
        assertTrue("SFTP server failed to start: ${startRes.exceptionOrNull()}", startRes.isSuccess)
        val port = startRes.getOrThrow()
        assertTrue(port > 0)
        assertTrue(server.password.length >= 20)

        val client = SshClient.setUpDefaultClient()
        try {
            client.start()

            // 1. Yanlış parola reddedilmeli
            val badSession = client.connect(server.username, "127.0.0.1", port).await().session
            badSession.addPasswordIdentity("yanlis-parola")
            val badAuth = badSession.auth().await()
            assertFalse("Yanlış parola kabul edilmemeli", badAuth.isSuccess)
            badSession.close(true)

            // 2. Doğru parolayla SFTP bağlantısı, dizin listeleme, indirme ve yükleme
            val session = client.connect(server.username, "127.0.0.1", port).await().session
            session.addPasswordIdentity(server.password)
            val auth = session.auth().await()
            assertTrue("SFTP parola doğrulaması başarısız", auth.isSuccess)

            val sftp = session.createSftpClient()
            try {
                val rootNames = sftp.readDir("/").map { it.filename }.toSet()
                assertTrue(rootNames.contains("DCIM"))
                assertTrue(rootNames.contains("Download"))

                val dcimNames = sftp.readDir("/DCIM").map { it.filename }.toSet()
                assertTrue(dcimNames.contains("foto.txt"))

                // Dosya okuma (indirme)
                val downloaded = sftp.read("/DCIM/foto.txt").use { it.readBytes().toString(Charsets.UTF_8) }
                assertEquals("S22 Ultra Foto Verisi 12345", downloaded)

                // Dosya yazma (yükleme)
                sftp.write(
                    "/Download/pc_notu.txt",
                    java.util.EnumSet.of(
                        SftpClient.OpenMode.Write,
                        SftpClient.OpenMode.Create,
                        SftpClient.OpenMode.Truncate,
                    ),
                ).use { out ->
                    out.write("CachyOS PC'den geldi!".toByteArray(Charsets.UTF_8))
                }
                assertEquals("CachyOS PC'den geldi!", File(download, "pc_notu.txt").readText())
            } finally {
                sftp.close()
                session.close(true)
            }
        } finally {
            client.stop()
            server.stop()
        }
    }
}
