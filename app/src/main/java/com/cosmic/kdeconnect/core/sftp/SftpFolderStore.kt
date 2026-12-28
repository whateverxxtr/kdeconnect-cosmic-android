package com.cosmic.kdeconnect.core.sftp

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class SftpSharedFolder(
    val id: String,
    val displayName: String,
    val mountName: String,
    val treeUri: String,
) {
    val virtualPath: String
        get() = "/$mountName"
}

/**
 * Kullanıcının Android SAF (`ACTION_OPEN_DOCUMENT_TREE`) üzerinden PC'ye paylaştığı
 * klasörleri (DCIM, Download vb.) kalıcı olarak saklar ve URI izinlerini yönetir.
 */
class SftpFolderStore(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }
    private val storeFile = File(File(appContext.filesDir, "cosmic_kdeconnect"), "sftp_folders.json")
    private val lock = Any()

    private val _folders = MutableStateFlow<List<SftpSharedFolder>>(emptyList())
    val folders: StateFlow<List<SftpSharedFolder>> = _folders.asStateFlow()

    init {
        storeFile.parentFile?.mkdirs()
        reload()
    }

    fun listFolders(): List<SftpSharedFolder> = _folders.value

    fun addTreeUri(treeUri: Uri, customLabel: String? = null): SftpSharedFolder? {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        }.onFailure {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }

        val uriStr = treeUri.toString()
        synchronized(lock) {
            val existing = _folders.value.firstOrNull { it.treeUri == uriStr }
            if (existing != null) return existing

            val docName = runCatching { DocumentFile.fromTreeUri(appContext, treeUri)?.name }.getOrNull()
            val rawName = customLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: docName?.trim()?.takeIf { it.isNotEmpty() }
                ?: inferNameFromUri(treeUri)

            val existingMounts = _folders.value.map { it.mountName.lowercase() }.toSet()
            val mountName = uniqueMountName(sanitizeMountSegment(rawName), existingMounts)

            val entry = SftpSharedFolder(
                id = UUID.randomUUID().toString(),
                displayName = rawName,
                mountName = mountName,
                treeUri = uriStr,
            )
            val next = _folders.value + entry
            _folders.value = next
            persistLocked(next)
            return entry
        }
    }

    fun removeFolder(id: String) {
        synchronized(lock) {
            val target = _folders.value.firstOrNull { it.id == id } ?: return
            val next = _folders.value.filterNot { it.id == id }
            _folders.value = next
            persistLocked(next)
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(target.treeUri), flags)
            }
        }
    }

    private fun reload() {
        synchronized(lock) {
            if (!storeFile.isFile) {
                _folders.value = emptyList()
                return
            }
            val loaded = runCatching {
                json.decodeFromString<List<SftpSharedFolder>>(storeFile.readText())
            }.getOrDefault(emptyList())
            _folders.value = loaded
        }
    }

    private fun persistLocked(items: List<SftpSharedFolder>) {
        runCatching { storeFile.writeText(json.encodeToString(items)) }
    }

    companion object {
        fun sanitizeMountSegment(raw: String): String {
            val clean = raw
                .trim()
                .trim('/', '\\')
                .replace('/', '_')
                .replace('\\', '_')
                .filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == ' ' || ch == '.' }
                .trim()
                .take(40)
            return clean.ifEmpty { "Klasor" }
        }

        fun uniqueMountName(base: String, existingLower: Set<String>): String {
            if (base.lowercase() !in existingLower) return base
            var idx = 2
            while ("${base}_$idx".lowercase() in existingLower) {
                idx++
            }
            return "${base}_$idx"
        }

        private fun inferNameFromUri(uri: Uri): String {
            val last = uri.lastPathSegment.orEmpty()
            val afterColon = last.substringAfterLast(':')
            val seg = afterColon.substringAfterLast('/').trim()
            return seg.ifEmpty { "Depolama" }
        }
    }
}
