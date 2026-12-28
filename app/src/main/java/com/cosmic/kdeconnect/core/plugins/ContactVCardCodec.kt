package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ContactRecord(
    val uid: String,
    val displayName: String,
    val lastUpdatedMs: Long,
    val phones: List<Pair<String, String>>,
)

/**
 * Pure Kotlin vCard 3.0 ve KDE Connect rehber paket üreticisi.
 * Samsung/Android rehber kayıtlarını PC tarafındaki `contacts.rs` ayrıştırıcısıyla %100 uyumlu
 * `BEGIN:VCARD` metnine dönüştürür.
 */
object ContactVCardCodec {
    fun buildVCard30(contact: ContactRecord): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCARD\r\n")
        sb.append("VERSION:3.0\r\n")
        sb.append("UID:").append(escapeVCardValue(contact.uid)).append("\r\n")
        sb.append("FN:").append(escapeVCardValue(contact.displayName.ifBlank { "İsimsiz" })).append("\r\n")
        sb.append("N:;").append(escapeVCardValue(contact.displayName.ifBlank { "İsimsiz" })).append(";;;\r\n")
        contact.phones.distinctBy { it.second.trim() }.forEach { (typeLabel, number) ->
            val cleanNum = number.trim()
            if (cleanNum.isNotEmpty()) {
                val safeType = typeLabel.uppercase().filter { it.isLetterOrDigit() }.ifEmpty { "CELL" }
                sb.append("TEL;TYPE=").append(safeType).append(":").append(cleanNum).append("\r\n")
            }
        }
        sb.append("END:VCARD\r\n")
        return sb.toString()
    }

    fun buildUidsTimestampsPacket(entries: List<Pair<String, Long>>): NetworkPacket {
        return NetworkPacket(
            type = "kdeconnect.contacts.response_uids_timestamps",
            body = buildJsonObject {
                put(
                    "uids",
                    buildJsonArray {
                        entries.forEach { (uid, _) -> add(JsonPrimitive(uid)) }
                    },
                )
                entries.forEach { (uid, ts) ->
                    put(uid, ts)
                }
            },
        )
    }

    fun buildVCardsResponsePacket(vcardsByUid: Map<String, String>): NetworkPacket {
        return NetworkPacket(
            type = "kdeconnect.contacts.response_vcards",
            body = buildJsonObject {
                put(
                    "uids",
                    buildJsonArray {
                        vcardsByUid.keys.forEach { add(JsonPrimitive(it)) }
                    },
                )
                vcardsByUid.forEach { (uid, vcard) ->
                    put(uid, vcard)
                }
            },
        )
    }

    private fun escapeVCardValue(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("\r", "")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")
    }
}
