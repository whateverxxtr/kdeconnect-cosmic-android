package com.cosmic.kdeconnect.core.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@Serializable
data class NetworkPacket(
    val id: JsonElement = JsonPrimitive(System.currentTimeMillis()),
    @SerialName("type")
    val type: String,
    val body: JsonObject = JsonObject(emptyMap()),
    val payloadSize: Long? = null,
    val payloadTransferInfo: JsonObject? = null,
) {
    fun toWire(): String = wireJson.encodeToString(this) + "\n"

    fun bodyString(key: String): String? =
        (body[key] as? JsonPrimitive)?.contentOrNull

    fun bodyInt(key: String): Int? =
        (body[key] as? JsonPrimitive)?.intOrNull

    fun bodyLong(key: String): Long? =
        (body[key] as? JsonPrimitive)?.longOrNull

    fun bodyBool(key: String): Boolean? =
        (body[key] as? JsonPrimitive)?.booleanOrNull

    fun payloadTransferPort(): Int? =
        (payloadTransferInfo?.get("port") as? JsonPrimitive)?.intOrNull

    companion object {
        const val PROTOCOL_VERSION = 8
        const val DEFAULT_PORT = 1716
        const val MIN_TCP_PORT = 1716
        const val MAX_TCP_PORT = 1764
        const val MIN_TRANSFER_PORT = 1739

        val wireJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        private val FORBIDDEN_NAME_CHARS = setOf(
            '"', '\'', ',', ';', ':', '.', '!', '?', '(', ')', '[', ']', '<', '>',
        )

        /**
         * KDE Connect protokol kuralına uygun cihaz adı temizleme (1..32 karakter, yasak noktalama yok).
         */
        fun sanitizeDeviceName(raw: String): String {
            val clean = raw
                .trim()
                .filter { ch -> ch !in FORBIDDEN_NAME_CHARS && !ch.isISOControl() }
                .take(32)
                .trim()
            return clean.ifEmpty { "Android-COSMIC" }
        }

        /**
         * Android telefonun kabul ettiği (incoming) KDE Connect paket tipleri.
         */
        val phoneIncomingCapabilities: List<String> = listOf(
            "kdeconnect.ping",
            "kdeconnect.battery.request",
            "kdeconnect.connectivity_report.request",
            "kdeconnect.findmyphone.request",
            "kdeconnect.clipboard",
            "kdeconnect.clipboard.connect",
            "kdeconnect.share.request",
            "kdeconnect.notification.request",
            "kdeconnect.notification.reply",
            "kdeconnect.notification.action",
            "kdeconnect.sms.request",
            "kdeconnect.sms.request_conversations",
            "kdeconnect.sms.request_conversation",
            "kdeconnect.sms.request_attachment",
            "kdeconnect.contacts.request_all_uids_timestamps",
            "kdeconnect.contacts.request_vcards_by_uid",
            "kdeconnect.telephony.request_mute",
            "kdeconnect.mpris",
            "kdeconnect.mpris.request",
            "kdeconnect.systemvolume",
            "kdeconnect.runcommand",
            "kdeconnect.lock",
            "kdeconnect.sftp.request",
            "kdeconnect.photo.request",
            "kdeconnect.mousepad.echo",
            "kdeconnect.mousepad.keyboardstate",
        )

        /**
         * Android telefonun ürettiği (outgoing) KDE Connect paket tipleri.
         */
        val phoneOutgoingCapabilities: List<String> = listOf(
            "kdeconnect.ping",
            "kdeconnect.battery",
            "kdeconnect.connectivity_report",
            "kdeconnect.clipboard",
            "kdeconnect.clipboard.connect",
            "kdeconnect.share.request",
            "kdeconnect.notification",
            "kdeconnect.sms.messages",
            "kdeconnect.sms.attachment_file",
            "kdeconnect.contacts.response_uids_timestamps",
            "kdeconnect.contacts.response_vcards",
            "kdeconnect.telephony",
            "kdeconnect.mpris",
            "kdeconnect.mpris.request",
            "kdeconnect.systemvolume.request",
            "kdeconnect.runcommand.request",
            "kdeconnect.mousepad.request",
            "kdeconnect.presenter",
            "kdeconnect.lock.request",
            "kdeconnect.sftp",
            "kdeconnect.photo",
        )

        fun parseLine(line: String): NetworkPacket? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            return runCatching { wireJson.decodeFromString<NetworkPacket>(trimmed) }.getOrNull()
        }

        fun identity(
            deviceId: String,
            deviceName: String,
            tcpPort: Int,
            deviceType: String = "phone",
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.identity",
            body = buildJsonObject {
                put("deviceId", deviceId)
                put("deviceName", sanitizeDeviceName(deviceName))
                put("deviceType", deviceType)
                put("protocolVersion", PROTOCOL_VERSION)
                put("tcpPort", tcpPort)
                put("incomingCapabilities", capabilityArray(phoneIncomingCapabilities))
                put("outgoingCapabilities", capabilityArray(phoneOutgoingCapabilities))
            },
        )

        fun connectionIdentity(
            deviceId: String,
            deviceName: String,
            tcpPort: Int,
            targetDeviceId: String? = null,
            targetProtocolVersion: Int? = null,
            deviceType: String = "phone",
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.identity",
            body = buildJsonObject {
                put("deviceId", deviceId)
                put("deviceName", sanitizeDeviceName(deviceName))
                put("deviceType", deviceType)
                put("protocolVersion", PROTOCOL_VERSION)
                put("tcpPort", tcpPort)
                put("incomingCapabilities", capabilityArray(phoneIncomingCapabilities))
                put("outgoingCapabilities", capabilityArray(phoneOutgoingCapabilities))
                if (!targetDeviceId.isNullOrBlank()) {
                    put("targetDeviceId", targetDeviceId)
                }
                if (targetProtocolVersion != null && targetProtocolVersion >= 7) {
                    put("targetProtocolVersion", targetProtocolVersion)
                }
            },
        )

        fun encryptedIdentity(
            deviceId: String,
            deviceName: String,
            deviceType: String = "phone",
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.identity",
            body = buildJsonObject {
                put("deviceId", deviceId)
                put("deviceName", sanitizeDeviceName(deviceName))
                put("deviceType", deviceType)
                put("protocolVersion", PROTOCOL_VERSION)
                put("incomingCapabilities", capabilityArray(phoneIncomingCapabilities))
                put("outgoingCapabilities", capabilityArray(phoneOutgoingCapabilities))
            },
        )

        fun pairRequest(timestampSeconds: Long = System.currentTimeMillis() / 1000L): NetworkPacket =
            NetworkPacket(
                type = "kdeconnect.pair",
                body = buildJsonObject {
                    put("pair", true)
                    put("timestamp", timestampSeconds)
                },
            )

        fun pairResponse(accept: Boolean): NetworkPacket =
            NetworkPacket(
                type = "kdeconnect.pair",
                body = buildJsonObject {
                    put("pair", accept)
                },
            )

        fun ping(message: String = "COSMIC Android'den selam!"): NetworkPacket =
            NetworkPacket(
                type = "kdeconnect.ping",
                body = buildJsonObject {
                    put("message", message)
                },
            )

        fun battery(
            currentCharge: Int,
            isCharging: Boolean,
            thresholdEvent: Int = if (!isCharging && currentCharge in 0..15) 1 else 0,
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.battery",
            body = buildJsonObject {
                put("currentCharge", currentCharge.coerceIn(0, 100))
                put("isCharging", isCharging)
                put("thresholdEvent", thresholdEvent)
            },
        )

        fun connectivityReport(
            signals: Map<String, Pair<String, Int>>,
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.connectivity_report",
            body = buildJsonObject {
                put(
                    "signalStrengths",
                    buildJsonObject {
                        signals.forEach { (subId, info) ->
                            put(
                                subId,
                                buildJsonObject {
                                    put("networkType", info.first)
                                    put("signalStrength", info.second.coerceIn(0, 4))
                                },
                            )
                        }
                    },
                )
            },
        )

        fun clipboard(content: String): NetworkPacket = NetworkPacket(
            type = "kdeconnect.clipboard",
            body = buildJsonObject {
                put("content", content)
            },
        )

        fun clipboardConnect(
            content: String,
            timestampMs: Long = System.currentTimeMillis(),
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.clipboard.connect",
            body = buildJsonObject {
                put("content", content)
                put("timestamp", timestampMs)
            },
        )

        fun shareUrl(url: String): NetworkPacket = NetworkPacket(
            type = "kdeconnect.share.request",
            body = buildJsonObject {
                put("url", url)
            },
        )

        fun shareText(text: String): NetworkPacket = NetworkPacket(
            type = "kdeconnect.share.request",
            body = buildJsonObject {
                put("text", text)
            },
        )

        fun shareFile(
            filename: String,
            payloadSize: Long,
            port: Int,
            numberOfFiles: Int = 1,
            totalPayloadSize: Long = payloadSize,
            mtimeMs: Long = System.currentTimeMillis(),
        ): NetworkPacket = NetworkPacket(
            type = "kdeconnect.share.request",
            body = buildJsonObject {
                put("filename", filename)
                put("creationTime", mtimeMs)
                put("lastModified", mtimeMs)
                put("numberOfFiles", numberOfFiles)
                put("totalPayloadSize", totalPayloadSize)
            },
            payloadSize = payloadSize,
            payloadTransferInfo = buildJsonObject {
                put("port", port)
            },
        )

        private fun capabilityArray(caps: List<String>): JsonArray = buildJsonArray {
            caps.forEach { add(JsonPrimitive(it)) }
        }
    }
}
