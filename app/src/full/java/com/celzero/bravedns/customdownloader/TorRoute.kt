/*
 *  * Copyright 2026 hidefbi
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
package com.celzero.bravedns.customdownloader

import android.content.Context
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.service.TorRunner
import com.celzero.bravedns.service.TorSocksGate
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

// app requests go through built-in tor only while tor is on, names are sent to tor unresolved
object TorRoute : KoinComponent {

    private val appConfig by inject<AppConfig>()
    private val context by inject<Context>()

    private const val SOCKS_VER = 5
    private const val AUTH_USERPASS = 2
    private const val CMD_CONNECT = 1
    private const val ATYP_IPV4 = 1
    private const val ATYP_DOMAIN = 3
    private const val ATYP_IPV6 = 4

    fun isActive(): Boolean {
        return appConfig.isTorProxyEnabled()
    }

    fun applyTo(b: OkHttpClient.Builder) {
        if (!isActive()) return
        val gate = TorSocksGate.shared.endpoint(TorRunner.socketFile(context))
        b.proxy(Proxy.NO_PROXY)
        b.dns(NoLocalDns)
        b.socketFactory(TorSocketFactory(gate))
    }

    // hands the hostname back as is, so nothing is looked up locally
    private object NoLocalDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return listOf(InetAddress.getByAddress(hostname, ByteArray(4)))
        }
    }

    private class TorSocketFactory(private val gate: TorSocksGate.Endpoint?) : SocketFactory() {
        override fun createSocket(): Socket {
            val ep = gate ?: throw IOException("tor gate unavailable")
            return TorSocket(ep)
        }

        override fun createSocket(host: String, port: Int): Socket {
            throw UnsupportedOperationException()
        }

        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress?,
            localPort: Int
        ): Socket {
            throw UnsupportedOperationException()
        }

        override fun createSocket(host: InetAddress, port: Int): Socket {
            throw UnsupportedOperationException()
        }

        override fun createSocket(
            host: InetAddress,
            port: Int,
            localHost: InetAddress?,
            localPort: Int
        ): Socket {
            throw UnsupportedOperationException()
        }
    }

    private class TorSocket(private val gate: TorSocksGate.Endpoint) : Socket() {

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            val target = endpoint as? InetSocketAddress ?: throw IOException("unsupported address")
            super.connect(InetSocketAddress(gate.host, gate.port), timeout)
            try {
                if (timeout > 0) soTimeout = timeout
                handshake(target.hostString, target.port)
                soTimeout = 0
            } catch (e: IOException) {
                close()
                throw e
            }
        }

        private fun handshake(host: String, port: Int) {
            val inp = DataInputStream(getInputStream())
            val out = getOutputStream()

            out.write(byteArrayOf(SOCKS_VER.toByte(), 1, AUTH_USERPASS.toByte()))
            out.flush()
            val method = ByteArray(2)
            inp.readFully(method)
            if (method[1].toInt() != AUTH_USERPASS) throw IOException("gate refused login")

            val user = gate.user.toByteArray()
            val pass = gate.password.toByteArray()
            out.write(
                byteArrayOf(1, user.size.toByte()) + user + byteArrayOf(pass.size.toByte()) + pass
            )
            out.flush()
            val auth = ByteArray(2)
            inp.readFully(auth)
            if (auth[1].toInt() != 0) throw IOException("gate refused login")

            val (atyp, addr) = addressOf(host)
            out.write(
                byteArrayOf(SOCKS_VER.toByte(), CMD_CONNECT.toByte(), 0, atyp.toByte()) +
                    addr +
                    byteArrayOf((port shr 8).toByte(), port.toByte())
            )
            out.flush()
            val head = ByteArray(4)
            inp.readFully(head)
            if (head[1].toInt() != 0) throw IOException("tor could not connect")
            val bound =
                when (head[3].toInt()) {
                    ATYP_IPV4 -> 4
                    ATYP_IPV6 -> 16
                    ATYP_DOMAIN -> inp.readUnsignedByte()
                    else -> throw IOException("bad reply from tor")
                }
            inp.readFully(ByteArray(bound + 2))
        }

        private fun addressOf(host: String): Pair<Int, ByteArray> {
            if (host.isNotEmpty() && (host.contains(':') || host.all { it.isDigit() || it == '.' })) {
                val ip = InetAddress.getByName(host).address
                return Pair(if (ip.size == 4) ATYP_IPV4 else ATYP_IPV6, ip)
            }
            val name = host.toByteArray(Charsets.US_ASCII)
            if (name.isEmpty() || name.size > 255) throw IOException("bad host name")
            return Pair(ATYP_DOMAIN, byteArrayOf(name.size.toByte()) + name)
        }
    }
}
