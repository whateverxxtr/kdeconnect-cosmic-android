package com.cosmic.kdeconnect.core.qr

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI

sealed interface CosmicQrResult {
    data class ConnectTarget(
        val host: String,
        val port: Int = NetworkPacket.DEFAULT_PORT,
        val deviceId: String? = null,
        val deviceName: String? = null,
    ) : CosmicQrResult {
        val isTailscale: Boolean
            get() = host.startsWith("100.")

        val formattedAddress: String
            get() = if (port == NetworkPacket.DEFAULT_PORT) host else "$host:$port"
    }

    data class WebShareUrl(
        val url: String,
        val host: String,
    ) : CosmicQrResult

    data class Unsupported(val raw: String) : CosmicQrResult
}

object CosmicQrParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val ipv4Regex = Regex(
        """^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""",
    )
    private val hostNameRegex = Regex("""^[A-Za-z0-9][A-Za-z0-9.-]{1,252}$""")

    /**
     * CachyOS / COSMIC PC uygulamasının ürettiği QR kodlarını (yalın LAN/Tailscale IPv4,
     * `host:port`, `kdeconnect://`, `cosmic-connect://`, JSON veya Misafir HTTP URL) çözümler.
     */
    fun parse(rawInput: String): CosmicQrResult {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return CosmicQrResult.Unsupported(rawInput)

        // 1. JSON formatı: {"host":"192.168.1.42","port":1716,"deviceId":"...","deviceName":"..."}
        if (raw.startsWith("{") && raw.endsWith("}")) {
            parseJson(raw)?.let { return it }
        }

        // 2. HTTP / HTTPS (ör. PC uygulamasındaki Misafir Dosya Paylaşımı QR kodu)
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            val host = runCatching { URI(raw).host }.getOrNull().orEmpty()
            if (host.isNotBlank()) {
                return CosmicQrResult.WebShareUrl(url = raw, host = host)
            }
        }

        // 3. kdeconnect:// veya cosmic-connect:// URI şeması
        if (
            raw.startsWith("kdeconnect://", ignoreCase = true) ||
            raw.startsWith("cosmic-connect://", ignoreCase = true)
        ) {
            parseSchemeUri(raw)?.let { return it }
        }

        // 4. Yalın IPv4 (PC uygulamasının QR modalı tam olarak bunu üretir: "192.168.1.42" / "100.x.x.x")
        if (ipv4Regex.matches(raw)) {
            return CosmicQrResult.ConnectTarget(host = raw, port = NetworkPacket.DEFAULT_PORT)
        }

        // 5. host:port biçimi (IPv4:port veya hostname.local:port)
        val colonIdx = raw.lastIndexOf(':')
        if (colonIdx > 0 && raw.indexOf(':') == colonIdx) {
            val hostPart = raw.substring(0, colonIdx).trim()
            val portPart = raw.substring(colonIdx + 1).trim().toIntOrNull()
            if (portPart != null && portPart in 1..65535 && isValidHost(hostPart)) {
                return CosmicQrResult.ConnectTarget(host = hostPart, port = portPart)
            }
        }

        // 6. Yalın yerel makine adı (örn. cachyos.local veya tailscale-pc.ts.net)
        if (raw.contains('.') && isValidHost(raw)) {
            return CosmicQrResult.ConnectTarget(host = raw, port = NetworkPacket.DEFAULT_PORT)
        }

        return CosmicQrResult.Unsupported(raw)
    }

    private fun parseJson(raw: String): CosmicQrResult.ConnectTarget? {
        val obj = runCatching { json.decodeFromString<JsonObject>(raw) }.getOrNull() ?: return null
        fun str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            (obj[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }
        val host = str("host", "ip", "address") ?: return null
        if (!isValidHost(host)) return null
        val port = (obj["port"] as? JsonPrimitive)?.intOrNull
            ?: (obj["tcpPort"] as? JsonPrimitive)?.intOrNull
            ?: NetworkPacket.DEFAULT_PORT
        return CosmicQrResult.ConnectTarget(
            host = host,
            port = port.takeIf { it in 1..65535 } ?: NetworkPacket.DEFAULT_PORT,
            deviceId = str("deviceId", "id"),
            deviceName = str("deviceName", "name"),
        )
    }

    private fun parseSchemeUri(raw: String): CosmicQrResult.ConnectTarget? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.trim().orEmpty()
        if (!isValidHost(host)) return null
        val port = uri.port.takeIf { it in 1..65535 } ?: NetworkPacket.DEFAULT_PORT
        val params = parseQueryParams(uri.rawQuery)
        return CosmicQrResult.ConnectTarget(
            host = host,
            port = port,
            deviceId = params["id"] ?: params["deviceId"],
            deviceName = params["name"] ?: params["deviceName"],
        )
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).trim()
                val value = java.net.URLDecoder.decode(pair.substring(eq + 1), Charsets.UTF_8.name()).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    out[key] = value
                }
            }
        }
        return out
    }

    fun isValidHost(host: String): Boolean {
        if (host.isBlank() || host.contains(' ')) return false
        return ipv4Regex.matches(host) || hostNameRegex.matches(host)
    }
}
