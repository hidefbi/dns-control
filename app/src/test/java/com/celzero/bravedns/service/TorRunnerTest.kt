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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorRunnerTest {

    @Test
    fun bootstrapPercentIsParsed() {
        assertEquals(100, TorRunner.parseBootstrap("Bootstrapped 100% (done): Done"))
        assertEquals(5, TorRunner.parseBootstrap("Bootstrapped 5% (conn): Connecting to a relay"))
        assertNull(TorRunner.parseBootstrap("Opening Socks listener on unix:/data/tor/tor.sock"))
    }

    @Test
    fun torrcAddsBridgesAndTransportsWhenSet() {
        val bridge = "obfs4 192.0.2.20:443 ABCDEF0123456789ABCDEF0123456789ABCDEF01 cert=AAAA iat-mode=0"
        val rc =
            TorRunner.torrc(
                "/data/tor",
                listOf(bridge),
                mapOf("obfs4" to "/lib/libobfs4proxy.so")
            )
        assertTrue(rc.contains("UseBridges 1"))
        assertTrue(rc.contains("ClientTransportPlugin obfs4 exec /lib/libobfs4proxy.so"))
        assertTrue(rc.contains("Bridge $bridge"))
    }

    @Test
    fun torrcHasNoBridgesByDefault() {
        val rc = TorRunner.torrc("/data/tor")
        assertFalse(rc.contains("UseBridges"))
        assertFalse(rc.contains("Bridge "))
    }

    @Test
    fun torrcListensOnUnixSocketOnly() {
        val rc = TorRunner.torrc("/data/tor")
        assertTrue(rc.contains("SocksPort unix:/data/tor/tor.sock"))
        assertFalse(rc.contains("SocksPort 127"))
        assertTrue(rc.contains("Schedulers KISTLite,Vanilla"))
        assertTrue(rc.contains("DataDirectory /data/tor"))
        assertFalse(rc.contains("ControlPort"))
    }
}
