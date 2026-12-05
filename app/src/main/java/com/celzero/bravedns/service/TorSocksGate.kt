/*
 * Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import android.net.LocalSocket
import android.net.LocalSocketAddress
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.concurrent.thread

private const val GATE_HOST = "127.0.0.1"
private const val SOCKS_VER = 5
private const val AUTH_USERPASS = 2
private const val NO_ACCEPTABLE = 0xFF
private const val TOKEN_BYTES = 24
private const val HANDSHAKE_MS = 10_000
private const val BUF_SIZE = 16 * 1024

// tor listens on a unix socket only, this is the loopback entry in front of it
class TorSocksGate(private val upstream: (File) -> Duplex) {

    class Endpoint(val host: String, val port: Int, val user: String, val password: String)

    class Duplex(
        val input: InputStream,
        val output: OutputStream,
        private val closer: () -> Unit
    ) : Closeable {
        override fun close() {
            runCatching { closer() }
        }
    }

    private val random = SecureRandom()
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "tor-gate").apply { isDaemon = true }
    }
    private var server: ServerSocket? = null
    private var current: Endpoint? = null

    // one login per process, kept in memory; tor restarts keep the same endpoint
    @Synchronized
    fun endpoint(socket: File): Endpoint? {
        val known = current
        if (known != null && server?.isClosed == false) return known
        return try {
            val ss = ServerSocket(0, 50, InetAddress.getByName(GATE_HOST))
            val ep = Endpoint(GATE_HOST, ss.localPort, token(), token())
            server = ss
            current = ep
            thread(isDaemon = true, name = "tor-gate-accept") { acceptLoop(ss, socket, ep) }
            ep
        } catch (e: IOException) {
            Logger.w(LOG_TAG_PROXY, "tor gate not started: ${e.message}")
            null
        }
    }

    private fun acceptLoop(ss: ServerSocket, socket: File, ep: Endpoint) {
        while (!ss.isClosed) {
            val client =
                try {
                    ss.accept()
                } catch (e: IOException) {
                    break
                }
            pool.execute { serve(client, socket, ep) }
        }
    }

    private fun serve(client: Socket, socket: File, ep: Endpoint) {
        var tor: Duplex? = null
        try {
            client.soTimeout = HANDSHAKE_MS
            val clientIn = DataInputStream(BufferedInputStream(client.getInputStream()))
            val clientOut = client.getOutputStream()
            if (!authenticate(clientIn, clientOut, ep)) return

            val up = upstream(socket)
            tor = up
            up.output.write(byteArrayOf(SOCKS_VER.toByte(), 1, 0))
            up.output.flush()
            val reply = ByteArray(2)
            DataInputStream(up.input).readFully(reply)
            if (reply[0].toInt() != SOCKS_VER || reply[1].toInt() != 0) return

            client.soTimeout = 0
            pool.execute {
                relay(up.input, clientOut)
                closeBoth(client, up)
            }
            relay(clientIn, up.output)
        } catch (e: IOException) {
            // bad handshake or upstream error, the finally closes both ends
        } finally {
            closeBoth(client, tor)
        }
    }

    // rfc 1929 username and password only
    private fun authenticate(inp: DataInputStream, out: OutputStream, ep: Endpoint): Boolean {
        if (inp.readUnsignedByte() != SOCKS_VER) return false
        val methods = ByteArray(inp.readUnsignedByte())
        inp.readFully(methods)
        if (methods.none { it.toInt() == AUTH_USERPASS }) {
            out.write(byteArrayOf(SOCKS_VER.toByte(), NO_ACCEPTABLE.toByte()))
            out.flush()
            return false
        }
        out.write(byteArrayOf(SOCKS_VER.toByte(), AUTH_USERPASS.toByte()))
        out.flush()

        if (inp.readUnsignedByte() != 1) return false
        val user = ByteArray(inp.readUnsignedByte())
        inp.readFully(user)
        val pass = ByteArray(inp.readUnsignedByte())
        inp.readFully(pass)
        val ok =
            MessageDigest.isEqual(user, ep.user.toByteArray()) and
                MessageDigest.isEqual(pass, ep.password.toByteArray())
        out.write(byteArrayOf(1, (if (ok) 0 else 1).toByte()))
        out.flush()
        return ok
    }

    private fun relay(from: InputStream, to: OutputStream) {
        try {
            val buf = ByteArray(BUF_SIZE)
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                to.write(buf, 0, n)
                to.flush()
            }
        } catch (e: IOException) {
            // one side went away
        }
    }

    private fun closeBoth(client: Socket, tor: Duplex?) {
        runCatching { client.close() }
        tor?.close()
    }

    private fun token(): String {
        val raw = ByteArray(TOKEN_BYTES)
        random.nextBytes(raw)
        return raw.joinToString("") { "%02x".format(it) }
    }

    companion object {
        val shared: TorSocksGate by lazy { TorSocksGate(::localUpstream) }

        private fun localUpstream(socket: File): Duplex {
            val ls = LocalSocket()
            try {
                ls.connect(
                    LocalSocketAddress(socket.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM)
                )
            } catch (e: IOException) {
                ls.close()
                throw e
            }
            return Duplex(ls.inputStream, ls.outputStream) { ls.close() }
        }
    }
}
