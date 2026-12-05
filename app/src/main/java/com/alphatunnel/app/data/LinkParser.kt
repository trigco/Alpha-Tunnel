package com.alphatunnel.app.data

import android.util.Base64
import java.net.URLDecoder
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.json.JSONObject

/**
 * Import/export for the standard share-link formats (vless, vmess, trojan,
 * ss, socks, ssh) plus Alpha Tunnel's own full-profile JSON, which is the
 * only export that carries everything — including the profile note.
 */
object LinkParser {

    private val json = Json { ignoreUnknownKeys = true }
    private val linkRegex = Regex("""(vless|vmess|trojan|ss|socks|ssh)://[^\s]+""")

    /** Parse any pasted text: our JSON, one link, or many links in a blob. */
    fun parse(text: String): List<Profile> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("{")) {
            runCatching { return listOf(json.decodeFromString(Profile.serializer(), trimmed)) }
        }
        if (trimmed.startsWith("[")) {
            runCatching { return json.decodeFromString(ListSerializer(Profile.serializer()), trimmed) }
        }
        return linkRegex.findAll(trimmed).mapNotNull { match ->
            runCatching { parseLink(match.value.trim()) }.getOrNull()
        }.toList()
    }

    private fun parseLink(link: String): Profile? {
        val scheme = link.substringBefore("://").lowercase()
        return when (scheme) {
            "vless" -> parseVlessTrojan(link, Protocol.VLESS)
            "trojan" -> parseVlessTrojan(link, Protocol.TROJAN)
            "vmess" -> parseVmess(link)
            "ss" -> parseShadowsocks(link)
            "socks" -> parseSocks(link)
            "ssh" -> parseSsh(link)
            else -> null
        }
    }

    private fun decode64(value: String): String {
        val cleaned = value.trim().replace("-", "+").replace("_", "/")
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun urlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    /** Split "scheme://userinfo@host:port?query#name" into its parts. */
    private data class LinkParts(
        val userInfo: String,
        val host: String,
        val port: Int,
        val query: Map<String, String>,
        val name: String
    )

    private fun splitLink(link: String): LinkParts {
        val noScheme = link.substringAfter("://")
        val name = urlDecode(noScheme.substringAfter("#", ""))
        val noFragment = noScheme.substringBefore("#")
        val queryString = noFragment.substringAfter("?", "")
        val beforeQuery = noFragment.substringBefore("?")
        val userInfo = urlDecode(beforeQuery.substringBeforeLast("@", ""))
        val hostPort = beforeQuery.substringAfterLast("@", beforeQuery)
        val host = hostPort.substringBeforeLast(":").trim('[', ']')
        val port = hostPort.substringAfterLast(":", "443").toIntOrNull() ?: 443
        val query = queryString.split("&").filter { it.contains("=") }.associate {
            urlDecode(it.substringBefore("=")).lowercase() to urlDecode(it.substringAfter("="))
        }
        return LinkParts(userInfo, host, port, query, name)
    }

    private fun transportOf(value: String?): Transport = when (value?.lowercase()) {
        "ws" -> Transport.WEBSOCKET
        "grpc" -> Transport.GRPC
        "httpupgrade" -> Transport.HTTP_UPGRADE
        "xhttp", "splithttp" -> Transport.XHTTP
        "kcp" -> Transport.KCP
        "quic" -> Transport.QUIC
        else -> Transport.TCP
    }

    private fun streamFrom(query: Map<String, String>, defaultSecurity: StreamSecurity): StreamSettings {
        val security = when (query["security"]?.lowercase()) {
            "tls" -> StreamSecurity.TLS
            "reality" -> StreamSecurity.REALITY
            "none" -> StreamSecurity.NONE
            else -> defaultSecurity
        }
        return StreamSettings(
            transport = transportOf(query["type"]),
            security = security,
            sni = query["sni"] ?: query["peer"] ?: "",
            hostHeader = query["host"] ?: "",
            path = query["path"] ?: query["servicename"] ?: "",
            alpn = query["alpn"] ?: "",
            fingerprint = query["fp"] ?: query["fingerprint"] ?: "chrome",
            allowInsecure = query["allowinsecure"] == "1" || query["allowinsecure"] == "true" ||
                query["insecure"] == "1" || query["insecure"] == "true",
            realityPublicKey = query["pbk"] ?: "",
            realityShortId = query["sid"] ?: "",
            realitySpiderX = query["spx"] ?: "",
            tcpHeaderType = query["headertype"] ?: "none"
        )
    }

    private fun parseVlessTrojan(link: String, protocol: Protocol): Profile {
        val parts = splitLink(link)
        val defaultSecurity = if (protocol == Protocol.TROJAN) StreamSecurity.TLS else StreamSecurity.NONE
        val stream = streamFrom(parts.query, defaultSecurity).let { parsed ->
            val packetEncoding = parts.query["packetencoding"] ?: ""
            if (packetEncoding.isNotBlank()) parsed.copy(packetEncoding = packetEncoding) else parsed
        }
        return Profile(
            id = UUID.randomUUID().toString(),
            name = parts.name.ifBlank { "${parts.host}:${parts.port}" },
            protocol = protocol,
            address = parts.host,
            port = parts.port,
            uuid = if (protocol == Protocol.VLESS) parts.userInfo else "",
            vlessEncryption = if (protocol == Protocol.VLESS) {
                (parts.query["encryption"] ?: "").takeIf { it.isNotBlank() && it != "none" } ?: ""
            } else {
                ""
            },
            password = if (protocol == Protocol.TROJAN) parts.userInfo else "",
            method = parts.query["flow"] ?: "",
            stream = stream
        )
    }

    private fun parseVmess(link: String): Profile {
        val obj = JSONObject(decode64(link.substringAfter("://").substringBefore("#")))
        val transport = transportOf(obj.optString("net", "tcp"))
        val tls = obj.optString("tls", "")
        val stream = StreamSettings(
            transport = transport,
            security = if (tls == "tls") StreamSecurity.TLS else StreamSecurity.NONE,
            sni = obj.optString("sni", ""),
            hostHeader = obj.optString("host", ""),
            path = obj.optString("path", ""),
            alpn = obj.optString("alpn", ""),
            fingerprint = obj.optString("fp", "chrome"),
            tcpHeaderType = obj.optString("type", "none")
        )
        return Profile(
            id = UUID.randomUUID().toString(),
            name = obj.optString("ps", "").ifBlank { "${obj.optString("add")}:${obj.optInt("port", 443)}" },
            protocol = Protocol.VMESS,
            address = obj.optString("add", ""),
            port = obj.optInt("port", 443),
            uuid = obj.optString("id", ""),
            method = obj.optString("scy", "auto"),
            stream = stream
        )
    }

    private fun parseShadowsocks(link: String): Profile {
        val noScheme = link.substringAfter("://")
        val name = urlDecode(noScheme.substringAfter("#", ""))
        val body = noScheme.substringBefore("#").substringBefore("?")
        var method = ""
        var password = ""
        var host = ""
        var port = 8388
        if (body.contains("@")) {
            // SIP002: base64(method:password)@host:port, or plain method:password@host:port
            val userInfo = body.substringBeforeLast("@")
            val hostPort = body.substringAfterLast("@")
            val credentials = runCatching { decode64(userInfo) }.getOrDefault(userInfo)
            method = credentials.substringBefore(":")
            password = urlDecode(credentials.substringAfter(":", ""))
            host = hostPort.substringBeforeLast(":").trim('[', ']')
            port = hostPort.substringAfterLast(":", "8388").toIntOrNull() ?: 8388
        } else {
            // Legacy: base64(method:password@host:port)
            val decoded = decode64(body)
            val credentials = decoded.substringBeforeLast("@")
            val hostPort = decoded.substringAfterLast("@")
            method = credentials.substringBefore(":")
            password = credentials.substringAfter(":", "")
            host = hostPort.substringBeforeLast(":").trim('[', ']')
            port = hostPort.substringAfterLast(":", "8388").toIntOrNull() ?: 8388
        }
        return Profile(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "$host:$port" },
            protocol = Protocol.SHADOWSOCKS,
            address = host,
            port = port,
            password = password,
            method = method
        )
    }

    private fun parseSocks(link: String): Profile {
        val parts = splitLink(link)
        val credentials = if (parts.userInfo.contains(":")) parts.userInfo else
            runCatching { decode64(parts.userInfo) }.getOrDefault(parts.userInfo)
        return Profile(
            id = UUID.randomUUID().toString(),
            name = parts.name.ifBlank { "${parts.host}:${parts.port}" },
            protocol = Protocol.SOCKS5,
            address = parts.host,
            port = parts.port,
            username = credentials.substringBefore(":"),
            password = credentials.substringAfter(":", "")
        )
    }

    private fun parseSsh(link: String): Profile {
        val parts = splitLink(link)
        return Profile(
            id = UUID.randomUUID().toString(),
            name = parts.name.ifBlank { "${parts.host}:${parts.port}" },
            protocol = Protocol.SSH,
            address = parts.host,
            port = if (parts.port == 443) 22 else parts.port,
            username = parts.userInfo.substringBefore(":"),
            password = parts.userInfo.substringAfter(":", "")
        )
    }

    // ---- Export ----

    /** Full-profile JSON — carries everything, including the note. */
    fun toJson(profile: Profile): String =
        json.encodeToString(Profile.serializer(), profile)

    private fun encode64(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
            .trimEnd('=')

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Standard share link for the Xray-family protocols; null when N/A. */
    fun toUri(profile: Profile): String? {
        val s = profile.stream
        val typeName = when (s.transport) {
            Transport.TCP -> "tcp"
            Transport.WEBSOCKET -> "ws"
            Transport.GRPC -> "grpc"
            Transport.HTTP_UPGRADE -> "httpupgrade"
            Transport.XHTTP -> "xhttp"
            Transport.KCP -> "kcp"
            Transport.QUIC -> "quic"
        }
        val params = mutableListOf<String>()
        params += "type=$typeName"
        when (s.security) {
            StreamSecurity.TLS -> params += "security=tls"
            StreamSecurity.REALITY -> {
                params += "security=reality"
                if (s.realityPublicKey.isNotBlank()) params += "pbk=${urlEncode(s.realityPublicKey)}"
                if (s.realityShortId.isNotBlank()) params += "sid=${urlEncode(s.realityShortId)}"
                if (s.realitySpiderX.isNotBlank()) params += "spx=${urlEncode(s.realitySpiderX)}"
            }
            StreamSecurity.NONE -> params += "security=none"
        }
        if (s.sni.isNotBlank()) params += "sni=${urlEncode(s.sni)}"
        if (s.fingerprint.isNotBlank()) params += "fp=${urlEncode(s.fingerprint)}"
        if (s.alpn.isNotBlank()) params += "alpn=${urlEncode(s.alpn)}"
        if (s.allowInsecure) params += "allowInsecure=1"
        if (s.hostHeader.isNotBlank()) params += "host=${urlEncode(s.hostHeader)}"
        if (s.path.isNotBlank()) {
            if (s.transport == Transport.GRPC) params += "serviceName=${urlEncode(s.path)}"
            else params += "path=${urlEncode(s.path)}"
        }
        if (s.tcpHeaderType.isNotBlank() && s.tcpHeaderType != "none") params += "headerType=${s.tcpHeaderType}"
        val query = params.joinToString("&")
        val fragment = urlEncode(profile.name)
        return when (profile.protocol) {
            Protocol.VLESS -> {
                val flow = if (profile.method.isNotBlank()) "&flow=${profile.method}" else ""
                val encryption = profile.vlessEncryption.ifBlank { "none" }
                "vless://${profile.uuid}@${profile.address}:${profile.port}?encryption=${urlEncode(encryption)}&$query$flow#$fragment"
            }
            Protocol.TROJAN ->
                "trojan://${urlEncode(profile.password)}@${profile.address}:${profile.port}?$query#$fragment"
            Protocol.VMESS -> {
                val obj = JSONObject()
                    .put("v", "2")
                    .put("ps", profile.name)
                    .put("add", profile.address)
                    .put("port", profile.port.toString())
                    .put("id", profile.uuid)
                    .put("aid", "0")
                    .put("scy", profile.method.ifBlank { "auto" })
                    .put("net", typeName)
                    .put("type", s.tcpHeaderType)
                    .put("host", s.hostHeader)
                    .put("path", s.path)
                    .put("tls", if (s.security == StreamSecurity.TLS) "tls" else "")
                    .put("sni", s.sni)
                    .put("alpn", s.alpn)
                    .put("fp", s.fingerprint)
                "vmess://" + encode64(obj.toString())
            }
            Protocol.SHADOWSOCKS ->
                "ss://${encode64("${profile.method}:${profile.password}")}@${profile.address}:${profile.port}#$fragment"
            Protocol.SOCKS5 -> {
                val auth = if (profile.username.isNotBlank()) "${urlEncode(profile.username)}:${urlEncode(profile.password)}@" else ""
                "socks://$auth${profile.address}:${profile.port}#$fragment"
            }
            else -> null
        }
    }
}
