package com.alphatunnel.app.vpn

import com.alphatunnel.app.data.Profile
import java.net.InetAddress
import java.net.Socket
import java.security.Security
import javax.net.SocketFactory
import kotlin.concurrent.thread
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.bouncycastle.jce.provider.BouncyCastleProvider

/**
 * Plain SSH engine (sshj): authenticates, then opens a dynamic SOCKS
 * forwarder on the shared local SOCKS port, so TUN traffic flows exactly
 * like the Xray path. When the profile is chained over a DNS tunnel, sshj
 * simply connects to the DNSTT pipe on 127.0.0.1 — the pipe carries the SSH
 * session to the server. Custom payload injection is not applied yet.
 */
object SshEngine {

    @Volatile
    private var client: SSHClient? = null

    @Volatile
    private var running = false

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

    /** A SocketFactory whose sockets are VPN-protected before connecting. */
    private fun protectedFactory(protectSocket: (Socket) -> Boolean): SocketFactory =
        object : SocketFactory() {
            override fun createSocket(): Socket {
                val socket = Socket()
                protectSocket(socket)
                return socket
            }

            override fun createSocket(host: String, port: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(host: InetAddress, port: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")

            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
                throw UnsupportedOperationException("sshj uses createSocket() + connect")
        }

    fun start(profile: Profile, protectSocket: (Socket) -> Boolean) {
        ensureBouncyCastle()
        val chained = XrayConfig.needsTunnel(profile)
        val host = if (chained) "127.0.0.1" else profile.address
        val port = if (chained) XrayConfig.DNSTT_PORT else profile.port

        if (profile.sshPayload.payload.isNotBlank()) {
            LogStore.log("SSH", "Custom payload is set but not applied yet — connecting with plain SSH")
        }

        val ssh = SSHClient()
        ssh.addHostKeyVerifier(PromiscuousVerifier())
        ssh.connectTimeout = 20000
        ssh.socketFactory = protectedFactory(protectSocket)
        ssh.connect(host, port)
        if (profile.password.isNotBlank()) {
            ssh.authPassword(profile.username, profile.password)
        } else {
            ssh.authPublickey(profile.username)
        }
        client = ssh
        running = true
        LogStore.log("SSH", "Authenticated as ${profile.username}@${profile.address}:${profile.port}")

        thread(name = "ssh-socks-forwarder", isDaemon = true) {
            try {
                val params = LocalPortForwarder.Parameters("127.0.0.1", XrayConfig.SOCKS_PORT)
                ssh.newDynamicPortForwarder(params).listen()
            } catch (e: Exception) {
                if (running) LogStore.log("SSH", "Forwarder stopped: ${e.message}")
            }
        }
        LogStore.log("SSH", "SOCKS forwarder on 127.0.0.1:${XrayConfig.SOCKS_PORT}")
    }

    fun stop() {
        running = false
        runCatching { client?.disconnect() }
        client = null
    }
}
