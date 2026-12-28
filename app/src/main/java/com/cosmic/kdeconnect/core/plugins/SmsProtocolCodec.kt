package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class SmsAttachmentMeta(
    val partId: Long,
    val mimeType: String,
    val uniqueIdentifier: String,
)

data class SmsWireMessage(
    val id: Long,
    val threadId: Long,
    val addresses: List<String>,
    val body: String,
    val dateMs: Long,
    val type: Int,
    val read: Int = 1,
    val attachments: List<SmsAttachmentMeta> = emptyList(),
)

/**
 * Pure Kotlin SMS/MMS ve Telephony KDE Connect protokol kodlayıcısı.
 * CachyOS/COSMIC masaüstü uygulamasındaki `src/network.rs` ile birebir alan eşleşmesi sağlar.
 */
object SmsAndTelephonyCodec {
    fun buildSmsMessagesPacket(messages: List<SmsWireMessage>): NetworkPacket {
        return NetworkPacket(
            type = "kdeconnect.sms.messages",
            body = buildJsonObject {
                put(
                    "messages",
                    buildJsonArray {
                        messages.forEach { msg ->
                            add(
                                buildJsonObject {
                                    put("_id", msg.id)
                                    put("thread_id", msg.threadId)
                                    put(
                                        "addresses",
                                        buildJsonArray {
                                            msg.addresses.forEach { addr ->
                                                add(buildJsonObject { put("address", addr) })
                                            }
                                        },
                                    )
                                    put("body", msg.body)
                                    put("date", msg.dateMs)
                                    put("type", msg.type)
                                    put("read", msg.read)
                                    put("event", if (msg.attachments.isNotEmpty()) 3 else 1)
                                    if (msg.attachments.isNotEmpty()) {
                                        put(
                                            "attachments",
                                            buildJsonArray {
                                                msg.attachments.forEach { att ->
                                                    add(
                                                        buildJsonObject {
                                                            put("part_id", att.partId)
                                                            put("mime_type", att.mimeType)
                                                            put("unique_identifier", att.uniqueIdentifier)
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            },
        )
    }

    fun buildSmsAttachmentPacket(
        filename: String,
        payloadSize: Long,
        port: Int,
    ): NetworkPacket {
        return NetworkPacket(
            type = "kdeconnect.sms.attachment_file",
            body = buildJsonObject {
                put("filename", filename)
            },
            payloadSize = payloadSize,
            payloadTransferInfo = buildJsonObject {
                put("port", port)
            },
        )
    }

    fun extractTargetPhoneNumber(packet: NetworkPacket): String? {
        val direct = packet.bodyString("phoneNumber")?.trim()
        if (!direct.isNullOrEmpty()) return direct
        val addresses = packet.body["addresses"] as? JsonArray ?: return null
        val firstObj = addresses.firstOrNull() as? JsonObject ?: return null
        return (firstObj["address"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun buildTelephonyPacket(
        event: String,
        phoneNumber: String? = null,
        contactName: String? = null,
        isCancel: Boolean = false,
    ): NetworkPacket {
        return NetworkPacket(
            type = "kdeconnect.telephony",
            body = buildJsonObject {
                put("event", event)
                if (!phoneNumber.isNullOrBlank()) {
                    put("phoneNumber", phoneNumber)
                }
                if (!contactName.isNullOrBlank()) {
                    put("contactName", contactName)
                }
                if (isCancel) {
                    put("isCancel", true)
                }
            },
        )
    }
}
