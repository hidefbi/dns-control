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

import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.service.TorRunner
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.UnknownHostException

/**
 * Sends the app's own requests (blocklist downloads, update checks) through built-in Tor.
 * Only active while built-in Tor is enabled; with Tor off, clients are left as they are.
 *
 * Hostnames are resolved by Tor (SOCKS5 RESOLVE) instead of the local resolver, so a lookup
 * never leaves the device outside the tor circuit. Connections fail when Tor is not running.
 */
object TorRoute : KoinComponent {

    private val appConfig by inject<AppConfig>()

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val IO_TIMEOUT_MS = 30_000
    private const val SOCKS_VERSION = 0x05
    private const val CMD_RESOLVE = 0xF0
    private const val ATYP_IPV4 = 0x01
    private const val ATYP_DOMAIN = 0x03
    private const val ATYP_IPV6 = 0x04

    fun isActive(): Boolean {
        return appConfig.isTorProxyEnabled()
    }

    fun applyTo(b: OkHttpClient.Builder) {
        if (!isActive()) return
        b.proxy(
            Proxy(
                Proxy.Type.SOCKS,
                InetSocketAddress(TorRunner.SOCKS_HOST, TorRunner.SOCKS_PORT)
            )
        )
        b.dns(TorDns)
    }

    private object TorDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isIpLiteral(hostname)) return InetAddress.getAllByName(hostname).toList()
            return listOf(resolve(hostname))
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        return host.contains(':') || host.all { it.isDigit() || it == '.' }
    }

    /** Asks tor to resolve [host] over its SOCKS port; the answer never comes from local DNS. */
    private fun resolve(host: String): InetAddress {
        val name = host.toByteArray(Charsets.US_ASCII)
        if (name.isEmpty() || name.size > 255) throw UnknownHostException(host)

        Socket().use { s ->
            s.soTimeout = IO_TIMEOUT_MS
            s.connect(
                InetSocketAddress(TorRunner.SOCKS_HOST, TorRunner.SOCKS_PORT),
                CONNECT_TIMEOUT_MS
            )
            val out = s.getOutputStream()
            val inp = DataInputStream(s.getInputStream())

            // no authentication
            out.write(byteArrayOf(SOCKS_VERSION.toByte(), 1, 0))
            out.flush()
            val greeting = ByteArray(2).also { inp.readFully(it) }
            if (greeting[0].toInt() != SOCKS_VERSION || greeting[1].toInt() != 0) {
                throw IOException("socks greeting refused")
            }

            val request = byteArrayOf(
                SOCKS_VERSION.toByte(),
                CMD_RESOLVE.toByte(),
                0,
                ATYP_DOMAIN.toByte(),
                name.size.toByte()
            ) + name + byteArrayOf(0, 0)
            out.write(request)
            out.flush()

            val head = ByteArray(4).also { inp.readFully(it) }
            if (head[1].toInt() != 0) throw UnknownHostException(host)
            val addrLen = when (head[3].toInt()) {
                ATYP_IPV4 -> 4
                ATYP_IPV6 -> 16
                else -> throw IOException("socks reply type unexpected")
            }
            val addr = ByteArray(addrLen).also { inp.readFully(it) }
            // bound port, not used
            ByteArray(2).also { inp.readFully(it) }
            // keep the hostname so TLS and the Host header still use it
            return InetAddress.getByAddress(host, addr)
        }
    }
}
