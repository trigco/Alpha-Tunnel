package com.alphatunnel.app.vpn

import com.alphatunnel.app.data.Profile
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.Security
import javax.net.SocketFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.bouncycastle.jce.provider.BouncyCastleProvider

/**
 * SSH engine (sshj): authenticates, then serves the shared local SOCKS port
 * itself — each SOCKS CONNECT becomes an SSH direct-tcpip channel, and DNS
 * (UDP/53) is relayed as DNS-over-TCP through a channel, since SSH cannot
 * forward UDP.
 *
 * Transports (profile.sshPayload.connectionType): direct, proxy (HTTP
 * proxy), stunnel (TLS wrap with SNI), proxy_stunnel. The custom payload is
 * rendered ([host], [port], [host_port], [crlf], [cr], [lf], [ua]) and sent
 * over the connected socket before SSH starts — sshj accepts an
 * already-connected socket from the SocketFactory and skips its own connect.
 * Payload modes: direct (send), split (two parts), inject (send + consume
 * the HTTP response headers first, e.g. a WebSocket 101 or proxy 200).
 */
object SshEngine {

    @Volatile
    private var client: SSHClient? = null

    @Volatile
    private var running = false

    @Volatile
    private var socksServer: ServerSocket? = null

    private fun ensureBouncyCastle() {
        // Android's built-in "BC" provider is stripped down; sshj needs the
        // full BouncyCastle. Replace it once (standard sshj-on-Android step).
        runCatching {
            val current = Security.getProvider("BC")
            if (current !is BouncyCastleProvider) {
                Security.removeProvider("BC")
                Security.insertProviderAt(BouncyCastleProvider(), 1)
            }
        }
    }

    /** A SocketFactory that hands sshj an already-connected, payload-primed socket. */
    private fun primingFactory(
        profile: Profile,
        chained: Boolean,
        protectSocket: (Socket) -> Boolean
    ): SocketFactory =
        object : SocketFactory() {
            override fun createSocket(): Socket = primeSocket(profile, chained, protectSocket)

            override fun createSocket(host: String, port: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(host: InetAddress, port: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")
        }

    private fun renderPayload(profile: Profile): ByteArray {
        val userAgent = "Mozilla/5.0 (Linux; Android 8.1.0) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        val text = profile.sshPayload.payload
            .replace("[host_port]", "${profile.address}:${profile.port}")
            .replace("[host]", profile.address)
            .replace("[port]", profile.port.toString())
            .replace("[sni]", profile.stream.sni.ifBlank { profile.address })
            .replace("[ua]", userAgent)
            .replace("[crlf]", "\r\n")
            .replace("[cr]", "\r")
            .replace("[lf]", "\n")
        return text.toByteArray(Charsets.UTF_8)
    }

    /** Consume an HTTP response header block byte-by-byte (never buffers into the SSH banner). Returns the status line. */
    private fun readHttpResponse(input: InputStream): String {
        val status = StringBuilder()
        var statusDone = false
        var matched = 0 // progress through "\r\n\r\n"
        var total = 0
        val terminator = intArrayOf('\r'.code, '\n'.code, '\r'.code, '\n'.code)
        while (total < 16384) {
            val b = input.read()
            if (b < 0) break
            total++
            if (!statusDone) {
                if (b == '\n'.code) statusDone = true
                else if (b != '\r'.code && status.length < 200) status.append(b.toChar())
            }
            matched = if (b == terminator[matched]) matched + 1 else if (b == terminator[0]) 1 else 0
            if (matched == 4) break
        }
        return status.toString()
    }

    /**
     * Connect (directly, via HTTP proxy, and/or TLS-wrapped), then apply the
     * payload per its mode. Returns the socket ready for the SSH handshake.
     */
    private fun primeSocket(profile: Profile, chained: Boolean, protectSocket: (Socket) -> Boolean): Socket {
        if (chained) {
            val socket = Socket()
            protectSocket(socket)
            socket.connect(InetSocketAddress("127.0.0.1", XrayConfig.DNSTT_PORT), 20000)
            return socket
        }
        val settings = profile.sshPayload
        val useProxy = settings.connectionType == "proxy" || settings.connectionType == "proxy_stunnel"
        val useTls = settings.connectionType == "stunnel" || settings.connectionType == "proxy_stunnel"
        val connectHost = if (useProxy) settings.proxyHost.ifBlank { profile.address } else profile.address
        val connectPort = if (useProxy) {
            if (settings.proxyPort > 0) settings.proxyPort else 8080
        } else {
            profile.port
        }

        var socket = Socket()
        protectSocket(socket)
        socket.connect(InetSocketAddress(connectHost, connectPort), 20000)
        socket.soTimeout = 15000
        LogStore.log("SSH", "TCP connected to $connectHost:$connectPort (${settings.connectionType})")

        if (useTls) {
            val sni = profile.stream.sni.ifBlank { profile.address }
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(socket, sni, connectPort, true) as SSLSocket
            tls.sslParameters = tls.sslParameters.apply {
                serverNames = listOf(SNIHostName(sni))
            }
            tls.startHandshake()
            socket = tls
            LogStore.log("SSH", "TLS wrap up (SNI: $sni)")
        }

        if (settings.payload.isNotBlank()) {
            val bytes = renderPayload(profile)
            val output = socket.getOutputStream()
            when (settings.mode) {
                "split" -> {
                    val text = String(bytes, Charsets.UTF_8)
                    val cut = text.indexOf("\r\n")
                    if (cut > 0) {
                        val head = text.substring(0, cut + 2).toByteArray(Charsets.UTF_8)
                        output.write(head)
                        output.flush()
                        Thread.sleep(300)
                        output.write(bytes, head.size, bytes.size - head.size)
                    } else {
                        output.write(bytes)
                    }
                    output.flush()
                    LogStore.log("SSH", "Payload sent (split)")
                }
                "inject" -> {
                    output.write(bytes)
                    output.flush()
                    val status = readHttpResponse(socket.getInputStream())
                    LogStore.log("SSH", "Payload sent (inject), response: $status")
                }
                else -> {
                    output.write(bytes)
                    output.flush()
                    LogStore.log("SSH", "Payload sent")
                }
            }
        }
        socket.soTimeout = 0
        return socket
    }

    fun start(profile: Profile, protectSocket: (Socket) -> Boolean) {
        ensureBouncyCastle()
        val chained = XrayConfig.needsTunnel(profile)
        val host = if (chained) "127.0.0.1" else profile.address
        val port = if (chained) XrayConfig.DNSTT_PORT else profile.port

        if (chained && (profile.sshPayload.payload.isNotBlank() || profile.sshPayload.connectionType != "direct")) {
            LogStore.log("SSH", "Chained over DNSTT — payload/proxy settings do not apply to the pipe")
        }

        val ssh = SSHClient()
        ssh.addHostKeyVerifier(PromiscuousVerifier())
        ssh.connectTimeout = 30000
        ssh.socketFactory = primingFactory(profile, chained, protectSocket)
        ssh.connect(host, port)
        if (profile.password.isNotBlank()) {
            ssh.authPassword(profile.username, profile.password)
        } else {
            ssh.authPublickey(profile.username)
        }
        client = ssh
        running = true
        LogStore.log("SSH", "Authenticated as ${profile.username}@${profile.address}:${profile.port}")

        val server = ServerSocket()
        server.bind(java.net.InetSocketAddress("127.0.0.1", XrayConfig.SOCKS_PORT))
        socksServer = server
        thread(name = "ssh-socks-server", isDaemon = true) {
            while (running) {
                val accepted = try {
                    server.accept()
                } catch (e: Exception) {
                    break
                }
                thread(isDaemon = true) { handleSocks(accepted, ssh) }
            }
        }
        LogStore.log("SSH", "SOCKS server on 127.0.0.1:${XrayConfig.SOCKS_PORT}")
    }

    fun stop() {
        running = false
        runCatching { socksServer?.close() }
        socksServer = null
        runCatching { client?.disconnect() }
        client = null
    }

    // ---- minimal SOCKS5 server backed by SSH direct-tcpip channels ----

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val n = input.read(buffer, offset, buffer.size - offset)
            if (n < 0) throw java.io.EOFException("stream closed")
            offset += n
        }
    }

    private fun relay(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16384)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                output.flush()
            }
        } catch (e: Exception) {
            // peer closed
        }
    }

    private fun handleSocks(socket: Socket, ssh: SSHClient) {
        try {
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val greeting = ByteArray(2)
            readFully(input, greeting)
            if (greeting[0].toInt() != 5) return
            val methods = ByteArray(greeting[1].toInt() and 0xFF)
            readFully(input, methods)
            output.write(byteArrayOf(5, 0))
            output.flush()

            val request = ByteArray(4)
            readFully(input, request)
            when (request[1].toInt()) {
                1 -> handleConnect(socket, input, output, ssh, request[3])
                3 -> handleUdpAssociate(socket, input, output, ssh, request[3])
                else -> {
                    output.write(byteArrayOf(5, 7, 0, 1, 0, 0, 0, 0, 0, 0))
                    output.flush()
                }
            }
        } catch (e: Exception) {
            LogStore.log("SSH", "SOCKS session error: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readTarget(input: InputStream, atyp: Byte): Pair<String, Int> {
        val host = when (atyp.toInt()) {
            1 -> {
                val bytes = ByteArray(4)
                readFully(input, bytes)
                bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
            }
            3 -> {
                val length = input.read()
                val bytes = ByteArray(length)
                readFully(input, bytes)
                String(bytes, Charsets.UTF_8)
            }
            4 -> {
                val bytes = ByteArray(16)
                readFully(input, bytes)
                InetAddress.getByAddress(bytes).hostAddress ?: ""
            }
            else -> throw IllegalArgumentException("bad address type $atyp")
        }
        val portBytes = ByteArray(2)
        readFully(input, portBytes)
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        return host to port
    }

    private fun handleConnect(socket: Socket, input: InputStream, output: OutputStream, ssh: SSHClient, atyp: Byte) {
        val (host, port) = readTarget(input, atyp)
        val channel = ssh.newDirectConnection(host, port)
        runCatching { channel.open() }
        output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        output.flush()
        val upstream = thread(isDaemon = true) { relay(input, channel.getOutputStream()) }
        relay(channel.getInputStream(), output)
        runCatching { channel.close() }
        upstream.interrupt()
        if (!socket.isClosed) runCatching { socket.close() }
    }

    /**
     * UDP ASSOCIATE, DNS only: each datagram to port 53 is sent as a
     * DNS-over-TCP exchange through an SSH channel. Other UDP is dropped —
     * SSH has no UDP forwarding.
     */
    private fun handleUdpAssociate(socket: Socket, input: InputStream, output: OutputStream, ssh: SSHClient, atyp: Byte) {
        readTarget(input, atyp) // consume the requested bind target (unused)
        val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val port = udp.localPort
        output.write(
            byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, ((port shr 8) and 0xFF).toByte(), (port and 0xFF).toByte())
        )
        output.flush()
        thread(isDaemon = true) {
            val buffer = ByteArray(65535)
            while (running && !udp.isClosed) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    udp.receive(packet)
                } catch (e: Exception) {
                    break
                }
                val data = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                thread(isDaemon = true) { relayDnsUdp(udp, packet.address, packet.port, data, ssh) }
            }
        }
        // Keep the control connection open until the client closes it.
        try {
            while (input.read() >= 0) { /* wait */ }
        } catch (e: Exception) {
            // closed
        }
        runCatching { udp.close() }
    }

    private fun relayDnsUdp(udp: DatagramSocket, from: InetAddress, fromPort: Int, datagram: ByteArray, ssh: SSHClient) {
        try {
            if (datagram.size < 4 || datagram[2].toInt() != 0) return // fragmented/RSV != 0
            var offset = 3
            val atyp = datagram[offset++]
            val hostBytes: ByteArray
            val host: String
            when (atyp.toInt()) {
                1 -> {
                    hostBytes = datagram.copyOfRange(offset, offset + 4)
                    host = hostBytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                    offset += 4
                }
                3 -> {
                    val length = datagram[offset].toInt() and 0xFF
                    hostBytes = datagram.copyOfRange(offset, offset + 1 + length)
                    host = String(datagram, offset + 1, length, Charsets.UTF_8)
                    offset += 1 + length
                }
                else -> return
            }
            val destPort = ((datagram[offset].toInt() and 0xFF) shl 8) or (datagram[offset + 1].toInt() and 0xFF)
            offset += 2
            if (destPort != 53) return // only DNS is relayed
            val query = datagram.copyOfRange(offset, datagram.size)

            val channel = ssh.newDirectConnection(host, 53)
            runCatching { channel.open() }
            val channelOut = channel.getOutputStream()
            val channelIn = channel.getInputStream()
            channelOut.write(byteArrayOf(((query.size shr 8) and 0xFF).toByte(), (query.size and 0xFF).toByte()))
            channelOut.write(query)
            channelOut.flush()
            val lengthBytes = ByteArray(2)
            readFully(channelIn, lengthBytes)
            val responseLength = ((lengthBytes[0].toInt() and 0xFF) shl 8) or (lengthBytes[1].toInt() and 0xFF)
            val response = ByteArray(responseLength)
            readFully(channelIn, response)
            runCatching { channel.close() }

            val header = byteArrayOf(0, 0, 0, atyp) + hostBytes +
                byteArrayOf(0, 53)
            val reply = DatagramPacket(header + response, header.size + response.size, from, fromPort)
            udp.send(reply)
        } catch (e: Exception) {
            // drop the datagram
        }
    }
}
