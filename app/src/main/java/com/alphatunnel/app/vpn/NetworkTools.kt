package com.alphatunnel.app.vpn

import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Real network tools behind the Tools screen: MTU finder, resolver scanner, speed test. */
object NetworkTools {

    data class ResolverResult(val label: String, val endpoint: String, val latencyMs: Long?)

    data class SpeedResult(val downloadMbps: Double?, val uploadMbps: Double?)

    // ---- MTU finder (ping with Don't-Fragment, binary search) ----

    private fun pingOnce(host: String, payloadSize: Int): Boolean {
        return try {
            val process = ProcessBuilder(
                "/system/bin/ping", "-c", "1", "-W", "2", "-M", "do",
                "-s", payloadSize.toString(), host
            ).redirectErrorStream(true).start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).readText()
            process.waitFor()
            output.contains("bytes from") || output.contains("1 received")
        } catch (e: Exception) {
            false
        }
    }

    /** Returns the path MTU (payload + 28 header bytes), or null when ping is unusable. */
    suspend fun findMtu(host: String = "8.8.8.8"): Int? = withContext(Dispatchers.IO) {
        if (!pingOnce(host, 100)) return@withContext null
        var low = 100 // known good
        var high = 1472 // 1500 MTU payload; may fail
        if (pingOnce(host, high)) return@withContext high + 28
        while (high - low > 1) {
            val mid = (low + high) / 2
            if (pingOnce(host, mid)) low = mid else high = mid
        }
        low + 28
    }

    // ---- Resolver scanner ----

    private fun dnsQueryPacket(): ByteArray {
        val id = Random.nextInt(0, 65536)
        val packet = mutableListOf<Byte>()
        packet += ((id shr 8) and 0xFF).toByte()
        packet += (id and 0xFF).toByte()
        packet += 0x01.toByte() // RD
        packet += 0x00.toByte()
        packet += 0x00.toByte(); packet += 0x01.toByte() // QDCOUNT 1
        packet += 0x00.toByte(); packet += 0x00.toByte() // ANCOUNT
        packet += 0x00.toByte(); packet += 0x00.toByte() // NSCOUNT
        packet += 0x00.toByte(); packet += 0x00.toByte() // ARCOUNT
        for (label in "google.com".split(".")) {
            packet += label.length.toByte()
            label.forEach { packet += it.code.toByte() }
        }
        packet += 0x00.toByte()
        packet += 0x00.toByte(); packet += 0x01.toByte() // A
        packet += 0x00.toByte(); packet += 0x01.toByte() // IN
        return packet.toByteArray()
    }

    private fun udpProbe(host: String, port: Int): Long? {
        return try {
            val socket = DatagramSocket()
            socket.soTimeout = 2500
            val query = dnsQueryPacket()
            val address = InetAddress.getByName(host)
            val started = System.nanoTime()
            socket.send(DatagramPacket(query, query.size, address, port))
            val buffer = ByteArray(1500)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            val elapsed = (System.nanoTime() - started) / 1_000_000
            socket.close()
            if (response.length >= 2 && buffer[0] == query[0] && buffer[1] == query[1]) elapsed else null
        } catch (e: Exception) {
            null
        }
    }

    private fun dohProbe(url: String): Long? {
        return try {
            val query = dnsQueryPacket()
            val encoded = Base64.encodeToString(query, Base64.URL_SAFE or Base64.NO_WRAP).trimEnd('=')
            val conn = URL("$url?dns=$encoded").openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept", "application/dns-message")
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            val started = System.nanoTime()
            val code = conn.responseCode
            if (code == 200) conn.inputStream.readBytes()
            conn.disconnect()
            if (code == 200) (System.nanoTime() - started) / 1_000_000 else null
        } catch (e: Exception) {
            null
        }
    }

    suspend fun scanResolvers(): List<ResolverResult> = coroutineScope {
        val udpTargets = listOf(
            Triple("Google", "8.8.8.8", 53),
            Triple("Google", "8.8.4.4", 53),
            Triple("Cloudflare", "1.1.1.1", 53),
            Triple("Cloudflare", "1.0.0.1", 53),
            Triple("Quad9", "9.9.9.9", 53),
            Triple("OpenDNS", "208.67.222.222", 53),
            Triple("OpenDNS", "208.67.220.220", 53),
            Triple("AdGuard", "94.140.14.14", 53),
            Triple("OpenDNS (alt port)", "208.67.222.222", 443)
        )
        val dohTargets = listOf(
            "Google DoH" to "https://dns.google/dns-query",
            "Cloudflare DoH" to "https://cloudflare-dns.com/dns-query",
            "Quad9 DoH" to "https://dns.quad9.net/dns-query"
        )
        val udpJobs = udpTargets.map { (label, host, port) ->
            async(Dispatchers.IO) { ResolverResult(label, "$host:$port", udpProbe(host, port)) }
        }
        val dohJobs = dohTargets.map { (label, url) ->
            async(Dispatchers.IO) { ResolverResult(label, url, dohProbe(url)) }
        }
        (udpJobs.awaitAll() + dohJobs.awaitAll())
            .sortedBy { it.latencyMs ?: Long.MAX_VALUE }
    }

    // ---- Speed test (Cloudflare) ----

    suspend fun speedTest(): SpeedResult = withContext(Dispatchers.IO) {
        var download: Double? = null
        var upload: Double? = null
        try {
            val conn = URL("https://speed.cloudflare.com/__down?bytes=10000000").openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 20000
            val started = System.nanoTime()
            var total = 0L
            val buffer = ByteArray(65536)
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if ((System.nanoTime() - started) / 1_000_000 > 15000) break
                }
            }
            val seconds = (System.nanoTime() - started) / 1e9
            conn.disconnect()
            if (total > 0 && seconds > 0) download = total * 8.0 / seconds / 1_000_000.0
        } catch (e: Exception) {
            // leave null
        }
        try {
            val body = ByteArray(1_000_000) { 0x61 }
            val conn = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 8000
            conn.readTimeout = 20000
            val started = System.nanoTime()
            conn.outputStream.use { it.write(body) }
            conn.inputStream.readBytes()
            val seconds = (System.nanoTime() - started) / 1e9
            conn.disconnect()
            if (seconds > 0) upload = body.size * 8.0 / seconds / 1_000_000.0
        } catch (e: Exception) {
            // leave null
        }
        SpeedResult(download, upload)
    }
}
