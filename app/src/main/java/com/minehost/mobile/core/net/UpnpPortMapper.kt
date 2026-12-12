package com.minehost.mobile.core.net

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

data class UpnpResult(
    val success: Boolean,
    val externalIp: String? = null,
    val message: String,
)

/**
 * Minimal UPnP IGD control point. It discovers a router on the local network
 * and asks it to forward one TCP port to this phone. Many routers disable
 * UPnP, and carrier-grade NAT makes port forwarding impossible; callers must
 * treat failure as expected rather than exceptional.
 */
class UpnpPortMapper(private val context: Context) {
    private data class Gateway(val controlUrl: String, val serviceType: String)

    suspend fun map(port: Int, internalClient: String): UpnpResult = withContext(Dispatchers.IO) {
        val gateways = discover()
        if (gateways.isEmpty()) {
            return@withContext UpnpResult(
                success = false,
                message = "No UPnP router responded. Forward TCP $port to $internalClient manually in your router settings, or use a tunnel.",
            )
        }
        var lastError = "The router rejected the port mapping"
        for (gateway in gateways) {
            val body = buildString {
                append("<NewRemoteHost></NewRemoteHost>")
                append("<NewExternalPort>$port</NewExternalPort>")
                append("<NewProtocol>TCP</NewProtocol>")
                append("<NewInternalPort>$port</NewInternalPort>")
                append("<NewInternalClient>${xmlEscape(internalClient)}</NewInternalClient>")
                append("<NewEnabled>1</NewEnabled>")
                append("<NewPortMappingDescription>MineHost</NewPortMappingDescription>")
                append("<NewLeaseDuration>0</NewLeaseDuration>")
            }
            var response = soap(gateway, "AddPortMapping", body)
            if (!response.success && response.message.contains("718")) {
                deleteMapping(gateway, port)
                response = soap(gateway, "AddPortMapping", body)
            }
            if (response.success) {
                val external = externalAddress(gateway)
                return@withContext UpnpResult(
                    success = true,
                    externalIp = external,
                    message = "Router mapped TCP $port to $internalClient:$port via UPnP.",
                )
            }
            lastError = response.message
        }
        UpnpResult(success = false, message = lastError)
    }

    suspend fun unmap(port: Int): UpnpResult = withContext(Dispatchers.IO) {
        val gateways = discover()
        if (gateways.isEmpty()) {
            return@withContext UpnpResult(false, message = "No UPnP router responded; remove the mapping in your router settings.")
        }
        var lastError = "The router did not remove the mapping"
        for (gateway in gateways) {
            val response = deleteMapping(gateway, port)
            if (response.success) return@withContext UpnpResult(true, message = "UPnP mapping for TCP $port removed.")
            lastError = response.message
        }
        UpnpResult(false, message = lastError)
    }

    suspend fun externalAddress(): String? = withContext(Dispatchers.IO) {
        discover().firstNotNullOfOrNull { externalAddress(it) }
    }

    /**
     * Android filters unsolicited multicast traffic unless a multicast lock is
     * held. SSDP replies are usually unicast, but the lock also makes discovery
     * work on devices and routers that answer by multicast.
     */
    private suspend fun discover(): List<Gateway> {
        val wifi = runCatching {
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull()
        val lock = runCatching {
            wifi?.createMulticastLock("MineHost::upnp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        return try {
            discoverInternal()
        } finally {
            runCatching { lock?.release() }
        }
    }

    private suspend fun discoverInternal(): List<Gateway> {
        val locations = mutableListOf<String>()
        val searchTargets = listOf(
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
            "ssdp:all",
        )
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 900
                val address = InetAddress.getByName("239.255.255.250")
                for (target in searchTargets) {
                    val message = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: 239.255.255.250:1900\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 2\r\n")
                        append("ST: $target\r\n")
                        append("\r\n")
                    }.toByteArray()
                    repeat(2) { socket.send(DatagramPacket(message, message.size, address, 1900)) }
                }
                val deadline = System.currentTimeMillis() + 4_000
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val location = Regex("(?im)^location:\\s*(\\S+)").find(text)?.groupValues?.get(1)
                        if (location != null && location !in locations) locations += location
                        if (locations.size >= 6) break
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
            }
        }
        val gateways = mutableListOf<Gateway>()
        for (location in locations) gateways += gatewaysFromDescription(location)
        return gateways.distinctBy { it.controlUrl }
    }

    private suspend fun gatewaysFromDescription(location: String): List<Gateway> {
        val xml = runCatching { Network.getText(location) }.getOrNull() ?: return emptyList()
        val document = parseXml(xml) ?: return emptyList()
        val base = document.documentElement?.getAttribute("URLBase")?.takeIf { it.isNotBlank() } ?: location
        val services = document.getElementsByTagName("service")
        val result = mutableListOf<Gateway>()
        for (index in 0 until services.length) {
            val service = services.item(index) as? Element ?: continue
            val type = childText(service, "serviceType") ?: continue
            if (!type.contains("WANIPConnection") && !type.contains("WANPPPConnection")) continue
            val control = childText(service, "controlURL") ?: continue
            val url = resolve(base, control) ?: continue
            result += Gateway(url, type)
        }
        return result
    }

    private fun childText(parent: Element, tag: String): String? {
        val children = parent.getElementsByTagName(tag)
        return if (children.length > 0) children.item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() } else null
    }

    private fun parseXml(xml: String): Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    }.getOrNull()

    private fun resolve(base: String, control: String): String? = runCatching {
        if (control.startsWith("http://") || control.startsWith("https://")) control
        else URI(base).resolve(control).toString()
    }.getOrNull()

    private data class SoapResponse(val success: Boolean, val body: String, val message: String)

    private fun soap(gateway: Gateway, action: String, innerBody: String): SoapResponse {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>
            |<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            |<s:Body><u:$action xmlns:u="${gateway.serviceType}">$innerBody</u:$action></s:Body>
            |</s:Envelope>""".trimMargin()
        return runCatching {
            val request = Request.Builder()
                .url(gateway.controlUrl)
                .header("SOAPAction", "\"${gateway.serviceType}#$action\"")
                .header("Content-Type", "text/xml; charset=\"utf-8\"")
                .header("User-Agent", "MineHost-Mobile/1.0 UPnP/1.1")
                .post(envelope.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
                .build()
            Network.client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code !in 200..299) {
                    SoapResponse(false, body, "Router returned HTTP ${response.code}")
                } else {
                    val errorCode = Regex("<errorCode>(\\d+)</errorCode>").find(body)?.groupValues?.get(1)
                    val errorDescription = Regex("<errorDescription>([^<]*)</errorDescription>").find(body)?.groupValues?.get(1)
                    if (errorCode != null) {
                        SoapResponse(false, body, "${errorCode}: ${errorDescription ?: "UPnP error"}")
                    } else {
                        SoapResponse(true, body, "OK")
                    }
                }
            }
        }.getOrElse { error ->
            SoapResponse(false, "", error.message ?: "UPnP request failed")
        }
    }

    private fun deleteMapping(gateway: Gateway, port: Int): SoapResponse {
        val body = "<NewRemoteHost></NewRemoteHost><NewExternalPort>$port</NewExternalPort><NewProtocol>TCP</NewProtocol>"
        return soap(gateway, "DeletePortMapping", body)
    }

    private fun externalAddress(gateway: Gateway): String? {
        val response = soap(gateway, "GetExternalIPAddress", "")
        if (!response.success) return null
        return Regex("<NewExternalIPAddress>([^<]+)</NewExternalIPAddress>").find(response.body)
            ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
