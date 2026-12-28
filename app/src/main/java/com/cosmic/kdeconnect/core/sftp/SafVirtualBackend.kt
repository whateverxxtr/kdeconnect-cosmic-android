package com.cosmic.kdeconnect.core.sftp

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Android SAF (`DocumentFile` + `ContentResolver`) tabanlı `VirtualFsNode`.
 * `MANAGE_EXTERNAL_STORAGE` gerektirmeden Samsung One UI / Android 14-15 üzerinde
 * seçili DCIM, Download ve kullanıcı klasörlerini okuma/yazma destekli SFTP olarak sunar.
 */
class SafDocumentVirtualNode(
    private val context: Context,
    private val doc: DocumentFile?,
    private val parentDoc: DocumentFile?,
    private val fallbackName: String,
) : VirtualFsNode {
    private val appContext = context.applicationContext

    override val name: String
        get() = doc?.name ?: fallbackName

    override val exists: Boolean
        get() = doc?.exists() == true

    override val isDirectory: Boolean
        get() = doc?.isDirectory == true

    override val isFile: Boolean
        get() = doc?.isFile == true

    override val canRead: Boolean
        get() = doc?.canRead() == true

    override val canWrite: Boolean
        get() = (doc?.canWrite() == true) || (doc == null && parentDoc?.canWrite() == true)

    override val size: Long
        get() = if (isFile) (doc?.length() ?: 0L) else 0L

    override val lastModifiedMs: Long
        get() = doc?.lastModified() ?: 0L

    override fun listChildren(): List<VirtualFsNode> {
        val current = doc ?: return emptyList()
        if (!current.isDirectory) return emptyList()
        return runCatching {
            current.listFiles().mapNotNull { child ->
                val cname = child.name ?: return@mapNotNull null
                SafDocumentVirtualNode(appContext, child, current, cname)
            }
        }.getOrDefault(emptyList())
    }

    override fun child(childName: String): VirtualFsNode {
        val current = doc ?: return SafDocumentVirtualNode(appContext, null, null, childName)
        val found = runCatching { current.findFile(childName) }.getOrNull()
        return SafDocumentVirtualNode(appContext, found, current, childName)
    }

    override fun mkdir(): Boolean {
        if (exists) return isDirectory
        val parent = parentDoc ?: return false
        return runCatching { parent.createDirectory(fallbackName) != null }.getOrDefault(false)
    }

    override fun createFile(): Boolean {
        if (exists) return isFile
        val parent = parentDoc ?: return false
        val mime = guessMime(fallbackName)
        return runCatching { parent.createFile(mime, fallbackName) != null }.getOrDefault(false)
    }

    override fun delete(): Boolean =
        runCatching { doc?.delete() == true }.getOrDefault(false)

    override fun renameTo(targetParent: VirtualFsNode, newName: String): Boolean {
        val current = doc ?: return false
        return runCatching { current.renameTo(newName) }.getOrDefault(false)
    }

    override fun truncate() {
        val target = resolveOrCreateDoc() ?: return
        runCatching {
            appContext.contentResolver.openOutputStream(target.uri, "wt")?.close()
        }
    }

    override fun openInputStream(offset: Long): InputStream {
        val current = doc ?: throw IOException("Dosya bulunamadı: $fallbackName")
        val input = appContext.contentResolver.openInputStream(current.uri)
            ?: throw IOException("Dosya okunamadı: ${current.name}")
        if (offset > 0L) {
            var remaining = offset
            val skipBuf = ByteArray(16 * 1024)
            while (remaining > 0L) {
                val skipped = input.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val r = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                    if (r <= 0) break
                    remaining -= r
                }
            }
        }
        return input
    }

    override fun openOutputStream(offset: Long): OutputStream {
        val target = resolveOrCreateDoc()
            ?: throw IOException("Dosya oluşturulamadı: $fallbackName")
        val mode = if (offset > 0L) "wa" else "wt"
        return appContext.contentResolver.openOutputStream(target.uri, mode)
            ?: appContext.contentResolver.openOutputStream(target.uri, "w")
            ?: throw IOException("Dosyaya yazılamadı: ${target.name}")
    }

    private fun resolveOrCreateDoc(): DocumentFile? {
        if (doc != null && doc.exists()) return doc
        val parent = parentDoc ?: return null
        return runCatching {
            parent.findFile(fallbackName) ?: parent.createFile(guessMime(fallbackName), fallbackName)
        }.getOrNull()
    }

    private fun guessMime(filename: String): String {
        val ext = filename.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty() || ext == filename.lowercase()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    companion object {
        fun fromTreeUri(context: Context, treeUriStr: String, mountName: String): VirtualFsNode? {
            val uri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return null
            val doc = runCatching { DocumentFile.fromTreeUri(context.applicationContext, uri) }.getOrNull()
                ?: return null
            if (!doc.exists() || !doc.isDirectory) return null
            return SafDocumentVirtualNode(context.applicationContext, doc, null, mountName)
        }
    }
}
