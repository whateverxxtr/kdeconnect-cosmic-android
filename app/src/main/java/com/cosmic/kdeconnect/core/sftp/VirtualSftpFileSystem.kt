package com.cosmic.kdeconnect.core.sftp

import org.apache.sshd.common.file.FileSystemView
import org.apache.sshd.common.file.SshFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.EnumMap
import java.util.EnumSet

/**
 * Saf `DocumentFile` ve JVM `java.io.File` arasında ortak soyut dosya düğümü.
 * Böylece sanal çok-köklü SFTP dosya sistemi hem Android SAF'ta hem de JVM birim testlerinde
 * birebir aynı mantıkla çalışır.
 */
interface VirtualFsNode {
    val name: String
    val exists: Boolean
    val isDirectory: Boolean
    val isFile: Boolean
    val canRead: Boolean
    val canWrite: Boolean
    val size: Long
    val lastModifiedMs: Long

    fun listChildren(): List<VirtualFsNode>
    fun child(childName: String): VirtualFsNode
    fun mkdir(): Boolean
    fun createFile(): Boolean
    fun delete(): Boolean
    fun renameTo(targetParent: VirtualFsNode, newName: String): Boolean
    fun truncate()
    fun openInputStream(offset: Long): InputStream
    fun openOutputStream(offset: Long): OutputStream
}

/**
 * Pure JVM `java.io.File` tabanlı arka uç (birim testler ve OpenSSH 9.6 canlı doğrulaması için).
 */
class JavaFileVirtualNode(private val file: File) : VirtualFsNode {
    override val name: String get() = file.name
    override val exists: Boolean get() = file.exists()
    override val isDirectory: Boolean get() = file.isDirectory
    override val isFile: Boolean get() = file.isFile
    override val canRead: Boolean get() = file.canRead()
    override val canWrite: Boolean get() = file.canWrite() || (!file.exists() && file.parentFile?.canWrite() == true)
    override val size: Long get() = if (file.isFile) file.length() else 0L
    override val lastModifiedMs: Long get() = file.lastModified()

    override fun listChildren(): List<VirtualFsNode> =
        file.listFiles()?.map { JavaFileVirtualNode(it) } ?: emptyList()

    override fun child(childName: String): VirtualFsNode =
        JavaFileVirtualNode(File(file, childName))

    override fun mkdir(): Boolean = file.mkdirs()

    override fun createFile(): Boolean {
        file.parentFile?.mkdirs()
        return runCatching { file.createNewFile() }.getOrDefault(false)
    }

    override fun delete(): Boolean = file.delete()

    override fun renameTo(targetParent: VirtualFsNode, newName: String): Boolean {
        val dst = (targetParent as? JavaFileVirtualNode)?.file ?: return false
        return file.renameTo(File(dst, newName))
    }

    override fun truncate() {
        if (file.isFile) {
            RandomAccessFile(file, "rw").use { it.setLength(0L) }
        }
    }

    override fun openInputStream(offset: Long): InputStream {
        val fis = FileInputStream(file)
        if (offset > 0L) {
            fis.channel.position(offset)
        }
        return fis
    }

    override fun openOutputStream(offset: Long): OutputStream {
        file.parentFile?.mkdirs()
        if (offset <= 0L) {
            return FileOutputStream(file, false)
        }
        val raf = RandomAccessFile(file, "rw")
        raf.seek(offset)
        return object : OutputStream() {
            override fun write(b: Int) = raf.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = raf.write(b, off, len)
            override fun close() = raf.close()
        }
    }
}

/**
 * `/` sanal kökü altında kullanıcının paylaştığı her klasörü (`/DCIM`, `/Download` vb.)
 * ayrı alt dizin olarak sunan Apache MINA SSHD `FileSystemView`.
 */
class VirtualSftpFileSystemView(
    private val rootsProvider: () -> Map<String, VirtualFsNode>,
    private val username: String = "kdeconnect",
) : FileSystemView {

    override fun getFile(file: String): SshFile {
        val normalized = normalizePath(file)
        return resolveSshFile(normalized)
    }

    override fun getFile(baseDir: SshFile, file: String): SshFile {
        val combined = if (file.startsWith("/")) {
            file
        } else {
            val base = baseDir.absolutePath.trimEnd('/')
            if (base.isEmpty()) "/$file" else "$base/$file"
        }
        return resolveSshFile(normalizePath(combined))
    }

    override fun getNormalizedView(): FileSystemView = this

    private fun resolveSshFile(absPath: String): SshFile {
        val roots = rootsProvider()
        if (absPath == "/") {
            return VirtualRootSshFile(roots)
        }
        val segments = absPath.trimStart('/').split('/').filter { it.isNotEmpty() }
        val mountName = segments.first()
        val rootNode = roots[mountName] ?: return MissingVirtualSshFile(absPath)

        var current = rootNode
        for (i in 1 until segments.size) {
            current = current.child(segments[i])
        }
        val parentPath = if (segments.size <= 1) "/" else "/" + segments.dropLast(1).joinToString("/")
        return NodeBackedSshFile(
            absPath = absPath,
            displayName = segments.last(),
            parentPath = parentPath,
            node = current,
            isMountRoot = segments.size == 1,
        )
    }

    private inner class VirtualRootSshFile(
        private val roots: Map<String, VirtualFsNode>,
    ) : BaseVirtualSshFile("/", "") {
        override fun isDirectory(): Boolean = true
        override fun isFile(): Boolean = false
        override fun doesExist(): Boolean = true
        override fun isReadable(): Boolean = true
        override fun isWritable(): Boolean = false
        override fun isExecutable(): Boolean = true
        override fun isRemovable(): Boolean = false
        override fun getParentFile(): SshFile = this
        override fun getLastModified(): Long = System.currentTimeMillis()
        override fun getSize(): Long = 0L

        override fun listSshFiles(): List<SshFile> =
            roots.entries.map { (mountName, node) ->
                NodeBackedSshFile(
                    absPath = "/$mountName",
                    displayName = mountName,
                    parentPath = "/",
                    node = node,
                    isMountRoot = true,
                )
            }
    }

    private inner class MissingVirtualSshFile(absPath: String) : BaseVirtualSshFile(
        absPath,
        absPath.substringAfterLast('/'),
    ) {
        override fun isDirectory(): Boolean = false
        override fun isFile(): Boolean = false
        override fun doesExist(): Boolean = false
        override fun isReadable(): Boolean = false
        override fun isWritable(): Boolean = false
        override fun isExecutable(): Boolean = false
        override fun isRemovable(): Boolean = false
        override fun getParentFile(): SshFile = resolveSshFile("/")
        override fun getLastModified(): Long = 0L
        override fun getSize(): Long = 0L
        override fun listSshFiles(): List<SshFile> = emptyList()
    }

    private inner class NodeBackedSshFile(
        absPath: String,
        displayName: String,
        private val parentPath: String,
        val node: VirtualFsNode,
        private val isMountRoot: Boolean,
    ) : BaseVirtualSshFile(absPath, displayName) {

        override fun isDirectory(): Boolean = node.isDirectory
        override fun isFile(): Boolean = node.isFile
        override fun doesExist(): Boolean = node.exists
        override fun isReadable(): Boolean = node.canRead
        override fun isWritable(): Boolean = node.canWrite
        override fun isExecutable(): Boolean = node.isDirectory
        override fun isRemovable(): Boolean = !isMountRoot && node.canWrite
        override fun getParentFile(): SshFile = resolveSshFile(parentPath)
        override fun getLastModified(): Long = node.lastModifiedMs
        override fun getSize(): Long = node.size

        override fun mkdir(): Boolean = if (isMountRoot) false else node.mkdir()
        override fun delete(): Boolean = if (isMountRoot) false else node.delete()
        override fun create(): Boolean = if (isMountRoot) false else node.createFile()
        override fun truncate() {
            if (!isMountRoot) node.truncate()
        }

        override fun move(destination: SshFile): Boolean {
            if (isMountRoot) return false
            val dstFile = destination as? NodeBackedSshFile ?: return false
            val dstParent = dstFile.parentFile as? NodeBackedSshFile ?: return false
            return node.renameTo(dstParent.node, dstFile.name)
        }

        override fun listSshFiles(): List<SshFile> {
            if (!node.isDirectory) return emptyList()
            val base = absolutePath.trimEnd('/')
            return node.listChildren().map { child ->
                NodeBackedSshFile(
                    absPath = "$base/${child.name}",
                    displayName = child.name,
                    parentPath = absolutePath,
                    node = child,
                    isMountRoot = false,
                )
            }
        }

        override fun createInputStream(offset: Long): InputStream = node.openInputStream(offset)
        override fun createOutputStream(offset: Long): OutputStream = node.openOutputStream(offset)
    }

    private abstract inner class BaseVirtualSshFile(
        private val absPath: String,
        private val fileName: String,
    ) : SshFile {
        override fun getAbsolutePath(): String = absPath
        override fun getName(): String = fileName
        override fun getOwner(): String = username
        override fun setLastModified(time: Long): Boolean = true
        override fun mkdir(): Boolean = false
        override fun delete(): Boolean = false
        override fun create(): Boolean = false
        override fun truncate() = Unit
        override fun move(destination: SshFile): Boolean = false
        override fun createOutputStream(offset: Long): OutputStream =
            throw IOException("Salt okunur veya geçersiz hedef: $absPath")
        override fun createInputStream(offset: Long): InputStream =
            throw IOException("Okunamayan yol: $absPath")
        override fun handleClose() = Unit
        override fun readSymbolicLink(): String = throw UnsupportedOperationException()
        override fun createSymbolicLink(destination: SshFile) = throw UnsupportedOperationException()
        override fun setAttributes(attributes: MutableMap<SshFile.Attribute, Any>?) = Unit
        override fun setAttribute(attribute: SshFile.Attribute?, value: Any?) = Unit

        override fun getAttributes(followLinks: Boolean): Map<SshFile.Attribute, Any> {
            val map = EnumMap<SshFile.Attribute, Any>(SshFile.Attribute::class.java)
            map[SshFile.Attribute.Size] = getSize()
            map[SshFile.Attribute.Uid] = 1000
            map[SshFile.Attribute.Owner] = username
            map[SshFile.Attribute.Gid] = 1000
            map[SshFile.Attribute.Group] = username
            map[SshFile.Attribute.IsDirectory] = isDirectory()
            map[SshFile.Attribute.IsRegularFile] = isFile()
            map[SshFile.Attribute.IsSymbolicLink] = false
            map[SshFile.Attribute.CreationTime] = getLastModified()
            map[SshFile.Attribute.LastModifiedTime] = getLastModified()
            map[SshFile.Attribute.LastAccessTime] = getLastModified()
            map[SshFile.Attribute.NLink] = 1

            val perms = EnumSet.noneOf(SshFile.Permission::class.java)
            if (isReadable()) {
                perms.add(SshFile.Permission.UserRead)
                perms.add(SshFile.Permission.GroupRead)
            }
            if (isWritable()) {
                perms.add(SshFile.Permission.UserWrite)
                perms.add(SshFile.Permission.GroupWrite)
            }
            if (isExecutable()) {
                perms.add(SshFile.Permission.UserExecute)
                perms.add(SshFile.Permission.GroupExecute)
            }
            map[SshFile.Attribute.Permissions] = perms
            return map
        }

        override fun getAttribute(attribute: SshFile.Attribute, followLinks: Boolean): Any? =
            getAttributes(followLinks)[attribute]
    }

    companion object {
        fun normalizePath(raw: String): String {
            val parts = ArrayDeque<String>()
            for (seg in raw.replace('\\', '/').split('/')) {
                when {
                    seg.isEmpty() || seg == "." -> Unit
                    seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                    else -> parts.addLast(seg)
                }
            }
            return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
        }
    }
}
