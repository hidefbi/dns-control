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

import java.io.DataInputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TorSocksGateTest {

    private fun authFrame(user: String, pass: String): ByteArray {
        val u = user.toByteArray()
        val p = pass.toByteArray()
        return byteArrayOf(1, u.size.toByte()) + u + byteArrayOf(p.size.toByte()) + p
    }

    @Test
    fun wrongPasswordIsRefused() {
        val gate = TorSocksGate { error("tor must not be reached") }
        val ep = gate.endpoint(File("unused"))!!
        Socket(InetAddress.getByName(ep.host), ep.port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write(byteArrayOf(5, 1, 2))
            val din = DataInputStream(s.getInputStream())
            val method = ByteArray(2)
            din.readFully(method)
            assertArrayEquals(byteArrayOf(5, 2), method)

            s.getOutputStream().write(authFrame(ep.user, "wrong"))
            val status = ByteArray(2)
            din.readFully(status)
            assertEquals(1, status[1].toInt())
        }
    }

    @Test
    fun rightPasswordReachesTor() {
        val gateOut = PipedOutputStream()
        val torIn = PipedInputStream(gateOut, 8192)
        val torOut = PipedOutputStream()
        val gateIn = PipedInputStream(torOut, 8192)
        val gate = TorSocksGate { TorSocksGate.Duplex(gateIn, gateOut) {} }

        thread(isDaemon = true) {
            DataInputStream(torIn).readFully(ByteArray(3))
            torOut.write(byteArrayOf(5, 0))
            torOut.flush()
            val buf = ByteArray(64)
            while (true) {
                val n = torIn.read(buf)
                if (n < 0) break
                torOut.write(buf, 0, n)
                torOut.flush()
            }
        }

        val ep = gate.endpoint(File("unused"))!!
        Socket(InetAddress.getByName(ep.host), ep.port).use { s ->
            s.soTimeout = 5000
            val out = s.getOutputStream()
            val din = DataInputStream(s.getInputStream())
            out.write(byteArrayOf(5, 1, 2))
            val method = ByteArray(2)
            din.readFully(method)
            assertArrayEquals(byteArrayOf(5, 2), method)

            out.write(authFrame(ep.user, ep.password))
            val status = ByteArray(2)
            din.readFully(status)
            assertEquals(0, status[1].toInt())

            out.write("ping".toByteArray())
            val echo = ByteArray(4)
            din.readFully(echo)
            assertArrayEquals("ping".toByteArray(), echo)
        }
    }
}
